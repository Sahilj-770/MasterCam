package com.pixelmaster.camera.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.pixelmaster.camera.model.CaptureFormat
import com.pixelmaster.camera.model.CapturePipelineMode
import com.pixelmaster.camera.model.ColorGradingAdjustment
import com.pixelmaster.camera.model.FlashMode
import com.pixelmaster.camera.model.HistogramData
import com.pixelmaster.camera.model.IspProcessingMode
import com.pixelmaster.camera.model.LiveTelemetry
import com.pixelmaster.camera.model.ManualCameraSettings
import com.pixelmaster.camera.model.MasterColorProfile
import com.pixelmaster.camera.model.ResolvedStreamPlan
import com.pixelmaster.camera.model.RuntimeCameraProfile
import com.pixelmaster.camera.model.SavedPhotoResult
import com.pixelmaster.camera.model.WhiteBalanceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.math.roundToLong

interface CameraEventsListener {
    fun onTelemetry(telemetry: LiveTelemetry)
    fun onHistogram(histogram: HistogramData)
    fun onCaptureStarted()
    fun onCaptureSaved(result: SavedPhotoResult)
    fun onCaptureFinished()
    fun onWarning(message: String)
    fun onError(message: String)
}

class Camera2Controller(
    private val context: Context,
    private val photoSaver: PhotoSaver,
    private val listener: CameraEventsListener
) {

    companion object {
        private const val TAG = "Camera2Controller"
        private val IDENTITY_COLOR_TRANSFORM = ColorSpaceTransform(
            intArrayOf(
                1, 1, 0, 1, 0, 1,
                0, 1, 1, 1, 0, 1,
                0, 1, 0, 1, 1, 1
            )
        )
    }

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var openGeneration = 0L

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var analysisThread: HandlerThread? = null
    private var analysisHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var previewSurfaceTexture: SurfaceTexture? = null
    private var jpegReader: ImageReader? = null
    private var rawReader: ImageReader? = null
    private var analysisReader: ImageReader? = null

    private var activeProfile: RuntimeCameraProfile? = null
    @Volatile
    private var activeStreamPlan: ResolvedStreamPlan? = null
    private var activeCharacteristics: CameraCharacteristics? = null
    private var activeSensorCharacteristics: CameraCharacteristics? = null
    private val physicalCharsCache = ConcurrentHashMap<String, CameraCharacteristics>()
    private var currentZoomRatio: Float = 1.0f
    private var currentSettings: ManualCameraSettings = ManualCameraSettings()
    private var lastTelemetry: LiveTelemetry = LiveTelemetry()
    @Volatile
    private var lastColorTransform: ColorSpaceTransform? = null
    @Volatile
    private var lastAwbGains: FloatArray? = null
    private var deviceOrientationDeg: Int = 0
    @Volatile
    private var displayRotationDeg: Int = 0

    private val histogramAnalyzer = HistogramAnalyzer()
    private val analysisLock = Any()
    @Volatile
    private var lastHistogramAtMs = 0L
    @Volatile
    private var lastTelemetryAtMs = 0L
    @Volatile
    private var includeAnalysisStream = true
    @Volatile
    private var includeRawStream = false
    @Volatile
    private var includeJpegStream = true
    @Volatile
    private var allowPhysicalPinning = true
    @Volatile
    private var activeJpegIsHdrR = false

    private class PendingCapture(
        val stem: String,
        val pipelineMode: CapturePipelineMode,
        val expectedBurstCount: Int,
        val baseRequestIndex: Int,
        val expectHalJpeg: Boolean,
        val expectBaseDng: Boolean,
        val expectComputedJpeg: Boolean,
        val isHardwareHdrR: Boolean,
        val jpegOrientation: Int,
        val exifOrientation: Int,
        val colorProfile: MasterColorProfile,
        val grading: ColorGradingAdjustment,
        val ultraHdrEnabled: Boolean,
        val profile: RuntimeCameraProfile,
        val characteristics: CameraCharacteristics
    ) {
        val expectAnyRaw: Boolean = expectBaseDng || expectComputedJpeg
        val burstRequests = mutableListOf<CaptureRequest>()
        val resultsByTimestamp = linkedMapOf<Long, Pair<Int, TotalCaptureResult>>()
        val unmatchedRawImages = linkedMapOf<Long, Image>()
        val extractedFrames: Array<CapturedRawFrame?> = arrayOfNulls(expectedBurstCount.coerceAtLeast(1))
        var rawImage: Image? = null
        var result: TotalCaptureResult? = null
        var jpegBytes: ByteArray? = null
        var jpegDone = !expectHalJpeg
        var dngDone = !expectBaseDng
        var rawDispatched = !expectBaseDng
        var computedJpegDone = !expectComputedJpeg
        var computeDispatched = false
        var extractedCount = 0
        var failedCount = 0

        fun closeOpenBuffers() {
            rawImage?.close()
            rawImage = null
            unmatchedRawImages.values.forEach { img ->
                try {
                    img.close()
                } catch (_: Exception) {
                }
            }
            unmatchedRawImages.clear()
            for (i in extractedFrames.indices) {
                extractedFrames[i] = null
            }
        }
    }

    @Volatile
    private var pendingCapture: PendingCapture? = null
    @Volatile
    private var pendingReconfigure = false
    private val captureLock = Any()
    private val captureTimeoutRunnable = Runnable {
        synchronized(captureLock) {
            if (pendingCapture != null) {
                Log.w(TAG, "Still capture timed out; resetting pending state")
                clearPendingCaptureOnError("Capture timed out waiting for sensor frame or processing")
            }
        }
    }

    fun setDeviceOrientation(degrees: Int) {
        deviceOrientationDeg = degrees
    }

    fun setDisplayRotation(degrees: Int) {
        displayRotationDeg = ((degrees % 360) + 360) % 360
    }

    fun startCamera(
        profile: RuntimeCameraProfile,
        zoomRatio: Float,
        surfaceTexture: SurfaceTexture,
        settings: ManualCameraSettings
    ) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            listener.onError("Camera permission not granted")
            return
        }
        val manager = cameraManager ?: run {
            listener.onError("CameraManager unavailable")
            return
        }

        ensureThreads()
        val handler = cameraHandler ?: return

        handler.post {
            val myGen = ++openGeneration
            pendingReconfigure = false
            closeCameraInternal()

            val plan = MasterColorMath.resolveStreamPlan(profile, settings)
            activeProfile = profile
            activeStreamPlan = plan
            lastColorTransform = null
            lastAwbGains = null
            currentZoomRatio = zoomRatio
            currentSettings = settings
            previewSurfaceTexture = surfaceTexture
            updateStreamFlags(profile, plan, settings)

            activeCharacteristics = try {
                manager.getCameraCharacteristics(profile.cameraId)
            } catch (e: Exception) {
                Log.e(TAG, "Failed reading characteristics for ${profile.cameraId}", e)
                listener.onError("Unable to query camera ${profile.cameraId}: ${e.message}")
                return@post
            }
            cachePhysicalCharacteristics(manager, activeCharacteristics)
            activeSensorCharacteristics = profile.physicalCameraId
                ?.let { getOrCacheChars(manager, it) }
                ?: activeCharacteristics
            allowPhysicalPinning = profile.physicalCameraId != null && !settings.highResModeEnabled

            try {
                manager.openCamera(profile.cameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (myGen != openGeneration) {
                            camera.close()
                            return
                        }
                        cameraDevice = camera
                        createSessionInternal(allowFallback = true)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (cameraDevice === camera) {
                            cameraDevice = null
                        }
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (cameraDevice === camera) {
                            cameraDevice = null
                        }
                        if (myGen == openGeneration) {
                            listener.onError("Camera device error ($error) on camera ${profile.cameraId}")
                        }
                    }
                }, handler)
            } catch (e: SecurityException) {
                listener.onError("SecurityException opening camera: ${e.message}")
            } catch (e: CameraAccessException) {
                listener.onError("CameraAccessException (${e.reason}): ${e.message}")
            } catch (e: Exception) {
                listener.onError("Failed opening camera: ${e.message}")
            }
        }
    }

    fun updateSettings(settings: ManualCameraSettings, zoomRatio: Float) {
        updateActiveProfileAndSettings(newProfile = null, settings = settings, zoomRatio = zoomRatio)
    }

    /**
     * Switches logical/physical sensor metadata smoothly when moving across optical rear lenses
     * on the same open logical camera without reopening the hardware device.
     */
    fun updateActiveProfileAndSettings(
        newProfile: RuntimeCameraProfile?,
        settings: ManualCameraSettings,
        zoomRatio: Float
    ) {
        val handler = cameraHandler
        if (handler == null) {
            if (newProfile != null) activeProfile = newProfile
            currentSettings = settings
            currentZoomRatio = zoomRatio
            return
        }
        handler.post {
            val oldProfile = activeProfile
            val profile = newProfile ?: oldProfile ?: run {
                currentSettings = settings
                currentZoomRatio = zoomRatio
                return@post
            }
            val oldFormat = currentSettings.captureFormat
            val oldPipeline = currentSettings.capturePipeline
            val oldHighRes = currentSettings.highResModeEnabled
            val oldUltraHdr = currentSettings.ultraHdrEnabled
            val oldPlan = activeStreamPlan

            activeProfile = profile
            currentSettings = settings
            currentZoomRatio = zoomRatio

            if (newProfile != null) {
                activeSensorCharacteristics = profile.physicalCameraId
                    ?.let { pid -> cameraManager?.let { getOrCacheChars(it, pid) } }
                    ?: activeCharacteristics
                allowPhysicalPinning = profile.physicalCameraId != null && !settings.highResModeEnabled
            } else if (oldHighRes != settings.highResModeEnabled) {
                allowPhysicalPinning = profile.physicalCameraId != null && !settings.highResModeEnabled
            }

            val newPlan = MasterColorMath.resolveStreamPlan(profile, settings)
            val sizesChanged = oldPlan == null ||
                oldPlan.previewSize != newPlan.previewSize ||
                oldPlan.jpegSize != newPlan.jpegSize ||
                oldPlan.rawSize != newPlan.rawSize ||
                oldPlan.analysisSize != newPlan.analysisSize
            val physicalChanged = newProfile != null && oldProfile?.physicalCameraId != profile.physicalCameraId
            val needsReconfigure = sizesChanged ||
                physicalChanged ||
                oldFormat != settings.captureFormat ||
                oldPipeline != settings.capturePipeline ||
                oldHighRes != settings.highResModeEnabled ||
                (oldUltraHdr != settings.ultraHdrEnabled && profile.supportsHardwareJpegR) ||
                (currentSettings.showHistogram != (analysisReader != null) && newPlan.analysisSize != null)

            activeStreamPlan = newPlan
            val captureInFlight = synchronized(captureLock) { pendingCapture != null }
            if (needsReconfigure && cameraDevice != null && previewSurfaceTexture != null) {
                if (captureInFlight) {
                    // Defer tearing down active session/readers until in-flight RAW/DNG save completes.
                    pendingReconfigure = true
                } else {
                    pendingReconfigure = false
                    updateStreamFlags(profile, newPlan, settings)
                    createSessionInternal(allowFallback = true)
                }
            } else if (!captureInFlight || !pendingReconfigure) {
                pushRepeatingPreview()
            }
        }
    }

    private fun updateStreamFlags(
        profile: RuntimeCameraProfile,
        plan: ResolvedStreamPlan,
        settings: ManualCameraSettings
    ) {
        val burstActive = profile.supportsRaw &&
            plan.rawSize != null &&
            settings.capturePipeline != CapturePipelineMode.SINGLE
        includeAnalysisStream = settings.showHistogram && plan.analysisSize != null
        includeRawStream = profile.supportsRaw &&
            plan.rawSize != null &&
            (burstActive || settings.captureFormat == CaptureFormat.RAW_DNG || settings.captureFormat == CaptureFormat.RAW_PLUS_JPEG)
        includeJpegStream = !burstActive && (!includeRawStream || settings.captureFormat != CaptureFormat.RAW_DNG)
    }

    fun triggerTapToFocus(normX: Float, normY: Float) {
        val session = captureSession ?: return
        val device = cameraDevice ?: return
        val profile = activeProfile ?: return
        val handler = cameraHandler ?: return

        handler.post {
            try {
                val surface = previewSurface ?: return@post
                val rect = mapTouchToSensorRect(normX, normY, profile)
                val metering = MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX - 100)

                val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                builder.addTarget(surface)
                analysisReader?.surface?.let { builder.addTarget(it) }
                applySettingsToBuilder(builder, profile, currentSettings, currentZoomRatio, isCapture = false)
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(metering))
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(metering))
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)

                session.capture(builder.build(), previewCallback, handler)

                // Restore repeating preview with touch regions intact
                val repeat = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                repeat.addTarget(surface)
                analysisReader?.surface?.let { repeat.addTarget(it) }
                applySettingsToBuilder(repeat, profile, currentSettings, currentZoomRatio, isCapture = false)
                repeat.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(metering))
                repeat.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(metering))
                session.setRepeatingRequest(repeat.build(), previewCallback, handler)
            } catch (e: Exception) {
                Log.w(TAG, "Tap to focus failed", e)
            }
        }
    }

    fun captureStill() {
        val session = captureSession ?: return
        val device = cameraDevice ?: return
        val profile = activeProfile ?: return
        val chars = activeCharacteristics ?: return
        val handler = cameraHandler ?: return

        synchronized(captureLock) {
            if (pendingCapture != null || pendingReconfigure) {
                listener.onWarning("Capture already in progress")
                return
            }
            val wantRawStream = includeRawStream && rawReader != null
            val wantHalJpeg = includeJpegStream && jpegReader != null
            if (!wantRawStream && !wantHalJpeg) {
                listener.onError("No still capture output stream active")
                return
            }

            val effectivePipeline = if (wantRawStream) currentSettings.capturePipeline else CapturePipelineMode.SINGLE
            val burstCount = when (effectivePipeline) {
                CapturePipelineMode.SINGLE -> 1
                CapturePipelineMode.RAW_STACK -> 4
                CapturePipelineMode.HDR_BRACKET -> 3
            }
            val baseRequestIndex = if (effectivePipeline == CapturePipelineMode.HDR_BRACKET) 1 else 0
            val expectBaseDng = wantRawStream && (
                effectivePipeline == CapturePipelineMode.SINGLE &&
                    (currentSettings.captureFormat == CaptureFormat.RAW_DNG || currentSettings.captureFormat == CaptureFormat.RAW_PLUS_JPEG) ||
                    effectivePipeline != CapturePipelineMode.SINGLE &&
                    currentSettings.captureFormat != CaptureFormat.JPEG
                )
            val expectComputedJpeg = effectivePipeline != CapturePipelineMode.SINGLE && wantRawStream

            val stem = "PM_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val jpegOrientation = computeJpegOrientation(profile, deviceOrientationDeg)
            val exifOrientation = computeExifOrientation(profile, deviceOrientationDeg)
            val pending = PendingCapture(
                stem = stem,
                pipelineMode = effectivePipeline,
                expectedBurstCount = burstCount,
                baseRequestIndex = baseRequestIndex,
                expectHalJpeg = effectivePipeline == CapturePipelineMode.SINGLE && wantHalJpeg,
                expectBaseDng = expectBaseDng,
                expectComputedJpeg = expectComputedJpeg,
                isHardwareHdrR = effectivePipeline == CapturePipelineMode.SINGLE && wantHalJpeg && activeJpegIsHdrR,
                jpegOrientation = jpegOrientation,
                exifOrientation = exifOrientation,
                colorProfile = currentSettings.colorProfile,
                grading = currentSettings.grading,
                ultraHdrEnabled = currentSettings.ultraHdrEnabled,
                profile = profile,
                characteristics = activeSensorCharacteristics ?: chars
            )
            pendingCapture = pending
            listener.onCaptureStarted()

            handler.post {
                try {
                    val executor = safeHandlerExecutor(handler)
                    if (effectivePipeline == CapturePipelineMode.SINGLE) {
                        val isMaxResCapture = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            MasterColorMath.shouldUseMaxResolution(
                                supportsUltraHighRes = profile.supportsUltraHighRes,
                                highResModeEnabled = currentSettings.highResModeEnabled,
                                pipeline = effectivePipeline,
                                hasMaxResOutputs = profile.maxResJpegSizes.isNotEmpty() || profile.maxResRawSizes.isNotEmpty()
                            )
                        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                        if (pending.expectHalJpeg) {
                            jpegReader?.surface?.let { builder.addTarget(it) }
                            builder.set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                            builder.set(CaptureRequest.JPEG_QUALITY, 96.toByte())
                        }
                        if (wantRawStream) {
                            rawReader?.surface?.let { builder.addTarget(it) }
                        }
                        // Camera2 forbids mixing DEFAULT preview surfaces with MAXIMUM_RESOLUTION streams in one request.
                        if (!isMaxResCapture) {
                            previewSurface?.let { builder.addTarget(it) }
                        }
                        applySettingsToBuilder(
                            builder = builder,
                            profile = profile,
                            settings = currentSettings,
                            zoomRatio = currentZoomRatio,
                            isCapture = true,
                            requestRawMetadata = wantRawStream
                        )
                        val req = builder.build()
                        synchronized(captureLock) { pending.burstRequests += req }
                        handler.removeCallbacks(captureTimeoutRunnable)
                        handler.postDelayed(captureTimeoutRunnable, computeCaptureTimeoutMs(listOf(req)))
                        session.capture(req, stillCaptureCallback, handler)
                    } else {
                        val rawSurface = rawReader?.surface ?: run {
                            clearPendingCaptureOnError("RAW surface unavailable for computational burst")
                            return@post
                        }
                        val exposures = if (effectivePipeline == CapturePipelineMode.HDR_BRACKET) {
                            computeHdrBracketExposures(profile, currentSettings)
                        } else {
                            null
                        }
                        val lockAutoAe = currentSettings.isFullyAutoExposure() && exposures == null
                        val requests = ArrayList<CaptureRequest>(burstCount)
                        for (i in 0 until burstCount) {
                            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                            builder.addTarget(rawSurface)
                            previewSurface?.let { builder.addTarget(it) }
                            val overrideExp = exposures?.getOrNull(i)
                            applySettingsToBuilder(
                                builder = builder,
                                profile = profile,
                                settings = currentSettings,
                                zoomRatio = currentZoomRatio,
                                isCapture = true,
                                requestRawMetadata = true,
                                exposureOverride = overrideExp
                            )
                            if (lockAutoAe) {
                                builder.set(CaptureRequest.CONTROL_AE_LOCK, true)
                            }
                            requests += builder.build()
                        }
                        synchronized(captureLock) { pending.burstRequests.addAll(requests) }
                        handler.removeCallbacks(captureTimeoutRunnable)
                        handler.postDelayed(captureTimeoutRunnable, computeCaptureTimeoutMs(requests))
                        session.captureBurstRequests(requests, executor, stillCaptureCallback)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "captureStill failed", e)
                    clearPendingCaptureOnError("Capture failed: ${e.message}")
                }
            }
        }
    }

    private fun computeCaptureTimeoutMs(requests: List<CaptureRequest>): Long {
        var totalExpMs = 0L
        for (req in requests) {
            val expNs = req.get(CaptureRequest.SENSOR_EXPOSURE_TIME)
                ?: lastTelemetry.exposureTimeNs
                ?: 50_000_000L
            totalExpMs += (expNs / 1_000_000L).coerceAtLeast(33L)
        }
        return totalExpMs + 14_000L
    }

    private fun computeHdrBracketExposures(
        profile: RuntimeCameraProfile,
        settings: ManualCameraSettings
    ): List<Pair<Long, Int>>? {
        if (!profile.supportsManualSensor) return null
        val expRange = profile.exposureRangeNs ?: return null
        val isoRange = profile.isoRange ?: return null

        val baseExp = (settings.exposureTimeNs ?: lastTelemetry.exposureTimeNs ?: 16_666_667L)
            .coerceIn(expRange.lower, expRange.upper)
        val baseIso = (settings.iso ?: lastTelemetry.iso ?: 100)
            .coerceIn(isoRange.lower, isoRange.upper)
        val isAuto = settings.isFullyAutoExposure()
        val factors = doubleArrayOf(0.25, 1.0, 4.0) // -2 EV, 0 EV, +2 EV

        return factors.map { f ->
            if (f == 1.0) {
                baseExp to baseIso
            } else if (f < 1.0) {
                val targetExp = (baseExp * f).roundToLong()
                if (targetExp >= expRange.lower) {
                    targetExp to baseIso
                } else {
                    val clampedExp = expRange.lower
                    val remFactor = (baseExp * f) / clampedExp.toDouble()
                    val scaledIso = (baseIso * remFactor).roundToInt().coerceIn(isoRange.lower, isoRange.upper)
                    clampedExp to scaledIso
                }
            } else {
                val handheldCapNs = maxOf(baseExp, 66_666_667L).coerceAtMost(expRange.upper)
                val maxTargetExp = if (isAuto) handheldCapNs else expRange.upper
                val desiredExp = (baseExp * f).roundToLong()
                if (desiredExp <= maxTargetExp) {
                    desiredExp to baseIso
                } else {
                    val clampedExp = maxTargetExp
                    val remFactor = (baseExp * f) / clampedExp.toDouble()
                    val scaledIso = (baseIso * remFactor).roundToInt().coerceIn(isoRange.lower, isoRange.upper)
                    clampedExp to scaledIso
                }
            }
        }
    }

    fun closeCamera() {
        val handler = cameraHandler
        if (handler != null && Thread.currentThread() !== cameraThread) {
            handler.removeCallbacks(captureTimeoutRunnable)
            handler.post {
                openGeneration++
                closeCameraInternal()
            }
        } else {
            openGeneration++
            closeCameraInternal()
        }
    }

    fun release() {
        val handler = cameraHandler
        if (handler != null) {
            val sem = Semaphore(0)
            handler.removeCallbacksAndMessages(null)
            handler.post {
                openGeneration++
                closeCameraInternal()
                sem.release()
            }
            sem.tryAcquire(1200, TimeUnit.MILLISECONDS)
        } else {
            openGeneration++
            closeCameraInternal()
        }
        stopThreads()
        ioScope.cancel()
    }

    private fun closeCameraInternal() {
        try {
            pendingReconfigure = false
            captureSession?.close()
            captureSession = null
            cameraDevice?.close()
            cameraDevice = null
            previewSurface?.release()
            previewSurface = null
            jpegReader?.close()
            jpegReader = null
            rawReader?.close()
            rawReader = null
            closeAnalysisReaderSafely()
            synchronized(captureLock) {
                pendingCapture?.closeOpenBuffers()
                pendingCapture = null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error closing camera", e)
        }
    }

    private fun closeAnalysisReaderSafely() {
        synchronized(analysisLock) {
            analysisReader?.setOnImageAvailableListener(null, null)
            runCatching { analysisReader?.close() }
            analysisReader = null
        }
    }

    private fun createSessionInternal(allowFallback: Boolean) {
        val device = cameraDevice ?: return
        val profile = activeProfile ?: return
        val st = previewSurfaceTexture ?: return
        val handler = cameraHandler ?: return
        val plan = activeStreamPlan ?: MasterColorMath.resolveStreamPlan(profile, currentSettings).also {
            activeStreamPlan = it
        }

        try {
            captureSession?.close()
            captureSession = null
            previewSurface?.release()
            jpegReader?.close()
            rawReader?.close()
            closeAnalysisReaderSafely()

            st.setDefaultBufferSize(plan.previewSize.width, plan.previewSize.height)
            val prevSurf = Surface(st)
            previewSurface = prevSurf

            val outputs = mutableListOf(OutputConfiguration(prevSurf))

            val wantHdrJpegR = allowFallback &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                profile.supportsHardwareJpegR &&
                currentSettings.ultraHdrEnabled &&
                currentSettings.capturePipeline == CapturePipelineMode.SINGLE &&
                includeJpegStream
            activeJpegIsHdrR = wantHdrJpegR

            if (includeJpegStream) {
                val jpegFmt = if (wantHdrJpegR) ImageFormat.JPEG_R else ImageFormat.JPEG
                val jr = ImageReader.newInstance(
                    plan.jpegSize.width,
                    plan.jpegSize.height,
                    jpegFmt,
                    3
                )
                jr.setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    val bytes = try {
                        val buf = img.planes[0].buffer
                        ByteArray(buf.remaining()).also { buf.get(it) }
                    } finally {
                        img.close()
                    }
                    onJpegAvailable(bytes)
                }, handler)
                jpegReader = jr
                outputs += OutputConfiguration(jr.surface)
            } else {
                jpegReader = null
                activeJpegIsHdrR = false
            }

            val pinnedPhysicalId = if (allowPhysicalPinning &&
                profile.physicalCameraId != null &&
                !currentSettings.highResModeEnabled &&
                profile.physicalCameraId in (activeCharacteristics?.physicalCameraIds ?: emptySet())
            ) profile.physicalCameraId else null

            val rawSize = if (includeRawStream) {
                if (pinnedPhysicalId != null) plan.rawSize else resolveLogicalFallbackRawSize(plan, profile)
            } else null

            var isRawPinned = false
            if (includeRawStream && rawSize != null) {
                val queueDepth = if (currentSettings.capturePipeline == CapturePipelineMode.SINGLE) 2 else 6
                val rr = ImageReader.newInstance(
                    rawSize.width,
                    rawSize.height,
                    ImageFormat.RAW_SENSOR,
                    queueDepth
                )
                rr.setOnImageAvailableListener({ reader ->
                    while (true) {
                        val img = try {
                            reader.acquireNextImage()
                        } catch (_: IllegalStateException) {
                            break
                        } ?: break
                        onRawAvailable(img)
                    }
                }, handler)
                rawReader = rr
                val rawConfig = OutputConfiguration(rr.surface)
                if (pinnedPhysicalId != null) {
                    runCatching {
                        rawConfig.setPhysicalCameraId(pinnedPhysicalId)
                        isRawPinned = true
                    }
                }
                outputs += rawConfig
            } else {
                rawReader = null
            }

            val analysisSize = plan.analysisSize
            if (includeAnalysisStream && analysisSize != null) {
                val ar = ImageReader.newInstance(
                    analysisSize.width,
                    analysisSize.height,
                    ImageFormat.YUV_420_888,
                    2
                )
                synchronized(analysisLock) {
                    analysisReader = ar
                }
                ar.setOnImageAvailableListener({ reader ->
                    synchronized(analysisLock) {
                        if (reader !== analysisReader) return@setOnImageAvailableListener
                        val img = runCatching { reader.acquireLatestImage() }.getOrNull()
                            ?: return@setOnImageAvailableListener
                        try {
                            val now = System.currentTimeMillis()
                            if (now - lastHistogramAtMs >= 80L) {
                                lastHistogramAtMs = now
                                val hist = histogramAnalyzer.analyze(img)
                                listener.onHistogram(hist)
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Histogram frame skipped", e)
                        } finally {
                            runCatching { img.close() }
                        }
                    }
                }, analysisHandler ?: handler)
                outputs += OutputConfiguration(ar.surface)
            } else {
                closeAnalysisReaderSafely()
            }

            val executor = safeHandlerExecutor(handler)
            val sessionConfig = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                outputs,
                executor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        pushRepeatingPreview()
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.w(TAG, "Session configure failed (raw=$includeRawStream, jpeg=$includeJpegStream, analysis=$includeAnalysisStream, pinned=$isRawPinned)")
                        when {
                            allowFallback && isRawPinned -> {
                                allowPhysicalPinning = false
                                createSessionInternal(allowFallback = true)
                            }
                            allowFallback && wantHdrJpegR -> {
                                activeJpegIsHdrR = false
                                createSessionInternal(allowFallback = false)
                            }
                            allowFallback && includeAnalysisStream -> {
                                includeAnalysisStream = false
                                listener.onWarning("Histogram stream dropped to fit HAL stream limits")
                                createSessionInternal(allowFallback = true)
                            }
                            allowFallback && includeRawStream && plan.rawSize != profile.rawSize && profile.rawSize != null -> {
                                activeStreamPlan = plan.copy(rawSize = profile.rawSize)
                                createSessionInternal(allowFallback = true)
                            }
                            allowFallback && includeRawStream -> {
                                includeRawStream = false
                                includeJpegStream = true
                                listener.onWarning("RAW stream not supported on this stream set; switched to JPEG")
                                createSessionInternal(allowFallback = false)
                            }
                            else -> listener.onError("Failed to configure camera session on lens ${profile.cameraId}")
                        }
                    }
                }
            )
            val preCheckOk = runCatching { device.isSessionConfigurationSupported(sessionConfig) }.getOrNull()
            if (preCheckOk == false && allowFallback) {
                when {
                    isRawPinned -> {
                        allowPhysicalPinning = false
                        createSessionInternal(allowFallback = true)
                        return
                    }
                    includeAnalysisStream -> {
                        includeAnalysisStream = false
                        createSessionInternal(allowFallback = true)
                        return
                    }
                    includeRawStream && includeJpegStream -> {
                        includeRawStream = false
                        createSessionInternal(allowFallback = false)
                        return
                    }
                }
            }
            device.createCaptureSession(sessionConfig)
        } catch (e: Exception) {
            Log.e(TAG, "createSessionInternal exception", e)
            listener.onError("Session setup error: ${e.message}")
        }
    }

    private fun pushRepeatingPreview() {
        val session = captureSession ?: return
        val device = cameraDevice ?: return
        val profile = activeProfile ?: return
        val surface = previewSurface ?: return
        val handler = cameraHandler ?: return

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(surface)
            analysisReader?.surface?.let { builder.addTarget(it) }
            applySettingsToBuilder(builder, profile, currentSettings, currentZoomRatio, isCapture = false)
            session.setRepeatingRequest(builder.build(), previewCallback, handler)
        } catch (e: CameraAccessException) {
            Log.w(TAG, "pushRepeatingPreview failed", e)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Session closed during repeating preview", e)
        }
    }

    private fun applySettingsToBuilder(
        builder: CaptureRequest.Builder,
        profile: RuntimeCameraProfile,
        settings: ManualCameraSettings,
        zoomRatio: Float,
        isCapture: Boolean,
        requestRawMetadata: Boolean = false,
        exposureOverride: Pair<Long, Int>? = null
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && profile.zoomRatioRange != null) {
            val clampedZoom = zoomRatio.coerceIn(profile.zoomRatioRange.lower, profile.zoomRatioRange.upper)
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, clampedZoom)
        } else if (zoomRatio > 1.01f && profile.maxDigitalZoom > 1.0f) {
            val z = zoomRatio.coerceIn(1.0f, profile.maxDigitalZoom)
            val w = profile.activeArrayWidth.coerceAtLeast(100)
            val h = profile.activeArrayHeight.coerceAtLeast(100)
            val cropW = (w / z).roundToInt().coerceAtLeast(16)
            val cropH = (h / z).roundToInt().coerceAtLeast(16)
            val left = (w - cropW) / 2
            val top = (h - cropH) / 2
            builder.set(CaptureRequest.SCALER_CROP_REGION, android.graphics.Rect(left, top, left + cropW, top + cropH))
        }

        if (profile.supportsOis) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        }

        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)

        val wantsManualExposure = profile.supportsManualSensor &&
            (exposureOverride != null || settings.iso != null || settings.exposureTimeNs != null)

        if (wantsManualExposure) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val iso = (exposureOverride?.second ?: settings.iso ?: lastTelemetry.iso ?: 100).let {
                profile.isoRange?.let { r -> it.coerceIn(r.lower, r.upper) } ?: it
            }
            val expNs = (exposureOverride?.first ?: settings.exposureTimeNs ?: lastTelemetry.exposureTimeNs ?: 16_666_667L).let {
                profile.exposureRangeNs?.let { r -> it.coerceIn(r.lower, r.upper) } ?: it
            }
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, expNs)
            val maxFrame = profile.maxFrameDurationNs
            if (maxFrame != null) {
                val frameDur = maxOf(expNs, 33_333_333L).coerceAtMost(maxFrame)
                builder.set(CaptureRequest.SENSOR_FRAME_DURATION, frameDur)
            }
            if (profile.hasFlash && settings.flashMode == FlashMode.TORCH) {
                builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH)
            } else {
                builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
            }
        } else {
            val aeMode = when {
                profile.hasFlash && settings.flashMode == FlashMode.TORCH -> CameraMetadata.CONTROL_AE_MODE_ON
                profile.hasFlash && settings.flashMode == FlashMode.AUTO &&
                    CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH in profile.availableAeModes ->
                    CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
                else -> CameraMetadata.CONTROL_AE_MODE_ON
            }
            builder.set(CaptureRequest.CONTROL_AE_MODE, aeMode)
            if (profile.hasFlash && settings.flashMode == FlashMode.TORCH) {
                builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH)
            } else {
                builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
            }
            profile.aeCompRange?.let { r ->
                builder.set(
                    CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
                    settings.evCompensationSteps.coerceIn(r.lower, r.upper)
                )
            }
        }

        // Focus
        if (settings.focusDistanceDiopters != null &&
            profile.minFocusDistance > 0f &&
            CameraMetadata.CONTROL_AF_MODE_OFF in profile.availableAfModes
        ) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            builder.set(
                CaptureRequest.LENS_FOCUS_DISTANCE,
                settings.focusDistanceDiopters.coerceIn(0f, profile.minFocusDistance)
            )
        } else {
            val afMode = when {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE in profile.availableAfModes ->
                    CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                CameraMetadata.CONTROL_AF_MODE_AUTO in profile.availableAfModes ->
                    CameraMetadata.CONTROL_AF_MODE_AUTO
                else -> CameraMetadata.CONTROL_AF_MODE_OFF
            }
            builder.set(CaptureRequest.CONTROL_AF_MODE, afMode)
        }

        // White balance
        applyWhiteBalance(builder, profile, settings, isCapture)

        if (isCapture) {
            val pureOptical = settings.ispMode == IspProcessingMode.PURE_OPTICAL
            val nrMode = pickBestMode(
                available = profile.availableNoiseReductionModes,
                preferred = if (pureOptical) CameraMetadata.NOISE_REDUCTION_MODE_OFF else CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY,
                fallback = CameraMetadata.NOISE_REDUCTION_MODE_FAST
            )
            if (nrMode != null) builder.set(CaptureRequest.NOISE_REDUCTION_MODE, nrMode)

            val edgeMode = pickBestMode(
                available = profile.availableEdgeModes,
                preferred = if (pureOptical) CameraMetadata.EDGE_MODE_OFF else CameraMetadata.EDGE_MODE_HIGH_QUALITY,
                fallback = CameraMetadata.EDGE_MODE_FAST
            )
            if (edgeMode != null) builder.set(CaptureRequest.EDGE_MODE, edgeMode)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && profile.supportsUltraHighRes) {
                val useMaxResRequest = isCapture && MasterColorMath.shouldUseMaxResolution(
                    supportsUltraHighRes = profile.supportsUltraHighRes,
                    highResModeEnabled = settings.highResModeEnabled,
                    pipeline = settings.capturePipeline,
                    hasMaxResOutputs = profile.maxResJpegSizes.isNotEmpty() || profile.maxResRawSizes.isNotEmpty()
                )
                builder.set(
                    CaptureRequest.SENSOR_PIXEL_MODE,
                    if (useMaxResRequest) CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                    else CameraMetadata.SENSOR_PIXEL_MODE_DEFAULT
                )
            }
            if (requestRawMetadata && profile.supportsLensShadingMap) {
                builder.set(
                    CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE,
                    CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON
                )
            }
        }
    }

    private fun pickBestMode(available: Set<Int>, preferred: Int, fallback: Int): Int? {
        if (available.isEmpty()) return preferred
        return when {
            preferred in available -> preferred
            fallback in available -> fallback
            else -> available.firstOrNull()
        }
    }

    private fun resolveLogicalFallbackRawSize(plan: ResolvedStreamPlan, profile: RuntimeCameraProfile): android.util.Size? {
        val useMaxRes = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            MasterColorMath.shouldUseMaxResolution(
                supportsUltraHighRes = profile.supportsUltraHighRes,
                highResModeEnabled = currentSettings.highResModeEnabled,
                pipeline = currentSettings.capturePipeline,
                hasMaxResOutputs = profile.maxResRawSizes.isNotEmpty() || profile.maxResJpegSizes.isNotEmpty()
            )
        val activeMap = if (useMaxRes) {
            activeCharacteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
                ?: activeCharacteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        } else {
            activeCharacteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        }
        val logicalSizes = activeMap
            ?.let { map ->
                val base = map.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList().orEmpty()
                val highRes = runCatching { map.getHighResolutionOutputSizes(ImageFormat.RAW_SENSOR)?.toList() }
                    .getOrNull().orEmpty()
                (base + highRes)
            }
            ?.distinctBy { it.width to it.height }
            ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
            .orEmpty()
        val chosen = plan.rawSize ?: return logicalSizes.firstOrNull()
        return if (logicalSizes.any { it.width == chosen.width && it.height == chosen.height }) {
            chosen
        } else {
            logicalSizes.firstOrNull() ?: profile.rawSize
        }
    }

    private fun cachePhysicalCharacteristics(manager: CameraManager, chars: CameraCharacteristics?) {
        physicalCharsCache.clear()
        if (chars == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        chars.physicalCameraIds.forEach { pid ->
            getOrCacheChars(manager, pid)
        }
    }

    private fun getOrCacheChars(manager: CameraManager, id: String): CameraCharacteristics? {
        physicalCharsCache[id]?.let { return it }
        return try {
            manager.getCameraCharacteristics(id).also { physicalCharsCache[id] = it }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveSensorCharacteristics(result: CaptureResult?, fallback: CameraCharacteristics): CameraCharacteristics {
        val activePid = result?.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)
        if (!activePid.isNullOrBlank()) {
            cameraManager?.let { getOrCacheChars(it, activePid) }?.let { return it }
        }
        return activeSensorCharacteristics ?: fallback
    }

    private fun applyWhiteBalance(
        builder: CaptureRequest.Builder,
        profile: RuntimeCameraProfile,
        settings: ManualCameraSettings,
        isCapture: Boolean
    ) {
        val defaultColorMode = if (isCapture) {
            CameraMetadata.COLOR_CORRECTION_MODE_HIGH_QUALITY
        } else {
            CameraMetadata.COLOR_CORRECTION_MODE_FAST
        }
        when (settings.wbMode) {
            WhiteBalanceMode.AUTO -> {
                builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
                builder.set(CaptureRequest.COLOR_CORRECTION_MODE, defaultColorMode)
            }
            WhiteBalanceMode.DAYLIGHT -> applyHardwareAwbOrKelvin(builder, profile, CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT, 5500, defaultColorMode)
            WhiteBalanceMode.CLOUDY -> applyHardwareAwbOrKelvin(builder, profile, CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, 6500, defaultColorMode)
            WhiteBalanceMode.TUNGSTEN -> applyHardwareAwbOrKelvin(builder, profile, CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT, 3200, defaultColorMode)
            WhiteBalanceMode.FLUORESCENT -> applyHardwareAwbOrKelvin(builder, profile, CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT, 4000, defaultColorMode)
            WhiteBalanceMode.KELVIN -> applyManualKelvin(builder, profile, settings.wbKelvin, defaultColorMode)
        }
    }

    private fun applyHardwareAwbOrKelvin(
        builder: CaptureRequest.Builder,
        profile: RuntimeCameraProfile,
        hwMode: Int,
        fallbackKelvin: Int,
        defaultColorMode: Int
    ) {
        if (hwMode in profile.availableAwbModes) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, hwMode)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, defaultColorMode)
        } else {
            applyManualKelvin(builder, profile, fallbackKelvin, defaultColorMode)
        }
    }

    private fun applyManualKelvin(
        builder: CaptureRequest.Builder,
        profile: RuntimeCameraProfile,
        kelvin: Int,
        defaultColorMode: Int
    ) {
        if (Build.VERSION.SDK_INT >= 36 && profile.supportsCctKelvin) {
            val clamped = profile.cctRange?.let { kelvin.coerceIn(it.lower, it.upper) } ?: kelvin
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_CCT)
            builder.set(CaptureRequest.COLOR_CORRECTION_COLOR_TEMPERATURE, clamped)
        } else if (profile.supportsManualPostProcessing &&
            CameraMetadata.CONTROL_AWB_MODE_OFF in profile.availableAwbModes
        ) {
            val gains = MasterColorMath.kelvinToRggbGains(
                kelvin = kelvin,
                calibration = profile.colorCalibration,
                fallbackNeutralGains = lastAwbGains
            )
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, lastColorTransform ?: IDENTITY_COLOR_TRANSFORM)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(gains[0], gains[1], gains[2], gains[3]))
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, defaultColorMode)
        }
    }

    private val previewCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val awbMode = result.get(CaptureResult.CONTROL_AWB_MODE)
            if (awbMode != null && awbMode != CameraMetadata.CONTROL_AWB_MODE_OFF) {
                result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)?.let { lastColorTransform = it }
                if (lastAwbGains == null || awbMode == CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT) {
                    result.get(CaptureResult.COLOR_CORRECTION_GAINS)?.let { vec ->
                        lastAwbGains = floatArrayOf(vec.red, vec.greenEven, vec.greenOdd, vec.blue)
                    }
                }
            }
            val now = System.currentTimeMillis()
            if (now - lastTelemetryAtMs < 90L) return
            lastTelemetryAtMs = now
            val telemetry = LiveTelemetry(
                iso = result.get(CaptureResult.SENSOR_SENSITIVITY),
                exposureTimeNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                focusDistanceDiopters = result.get(CaptureResult.LENS_FOCUS_DISTANCE),
                aperture = result.get(CaptureResult.LENS_APERTURE),
                focalLengthMm = result.get(CaptureResult.LENS_FOCAL_LENGTH),
                aeState = result.get(CaptureResult.CONTROL_AE_STATE),
                afState = result.get(CaptureResult.CONTROL_AF_STATE),
                awbState = result.get(CaptureResult.CONTROL_AWB_STATE)
            )
            lastTelemetry = telemetry
            listener.onTelemetry(telemetry)
        }
    }

    private val stillCaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            synchronized(captureLock) {
                val pending = pendingCapture ?: return
                if (pending.pipelineMode == CapturePipelineMode.SINGLE) {
                    pending.result = result
                    tryDispatchSingleRaw(pending)
                    return
                }
                val ts = result.get(CaptureResult.SENSOR_TIMESTAMP)
                val reqIdx = pending.burstRequests.indexOfFirst { it === request }.let {
                    if (it >= 0) it else pending.resultsByTimestamp.size.coerceAtMost(pending.expectedBurstCount - 1)
                }
                if (reqIdx == pending.baseRequestIndex) {
                    pending.result = result
                }
                if (ts != null) {
                    pending.resultsByTimestamp[ts] = reqIdx to result
                    val matchedImg = pending.unmatchedRawImages.remove(ts)
                    if (matchedImg != null) {
                        dispatchMatchedBurstRaw(pending, reqIdx, result, matchedImg)
                    }
                } else {
                    pending.failedCount++
                    maybeLaunchComputationalMerge(pending)
                }
            }
        }

        override fun onCaptureFailed(
            session: CameraCaptureSession,
            request: CaptureRequest,
            failure: CaptureFailure
        ) {
            synchronized(captureLock) {
                val pending = pendingCapture ?: return
                if (pending.pipelineMode == CapturePipelineMode.SINGLE || pending.expectedBurstCount <= 1) {
                    clearPendingCaptureOnError("Still capture failed (reason ${failure.reason})")
                    return
                }
                pending.failedCount++
                val reqIdx = pending.burstRequests.indexOfFirst { it === request }
                if (reqIdx == pending.baseRequestIndex && pending.expectBaseDng) {
                    pending.dngDone = true
                    pending.rawDispatched = true
                }
                if (pending.failedCount >= pending.expectedBurstCount) {
                    clearPendingCaptureOnError("Burst capture failed (reason ${failure.reason})")
                } else {
                    maybeLaunchComputationalMerge(pending)
                }
            }
        }

        override fun onCaptureSequenceAborted(session: CameraCaptureSession, sequenceId: Int) {
            synchronized(captureLock) {
                val pending = pendingCapture ?: return
                if (pending.pipelineMode == CapturePipelineMode.SINGLE || pending.expectedBurstCount <= 1) {
                    clearPendingCaptureOnError("Still capture aborted")
                    return
                }
                val remaining = pending.expectedBurstCount - (pending.extractedCount + pending.failedCount)
                if (remaining > 0) {
                    pending.failedCount += remaining
                }
                if (pending.expectBaseDng && !pending.rawDispatched) {
                    pending.rawDispatched = true
                    pending.dngDone = true
                }
                if (pending.extractedCount == 0 && !pending.computeDispatched) {
                    clearPendingCaptureOnError("Burst capture aborted")
                } else {
                    maybeLaunchComputationalMerge(pending)
                    finalizeCaptureIfDone(pending)
                }
            }
        }
    }

    private fun onJpegAvailable(bytes: ByteArray) {
        synchronized(captureLock) {
            val pending = pendingCapture ?: return
            if (!pending.expectHalJpeg) return
            pending.jpegBytes = bytes
            ioScope.launch {
                val saved = runCatching {
                    photoSaver.saveJpeg(
                        jpegBytes = bytes,
                        colorProfile = pending.colorProfile,
                        grading = pending.grading,
                        stem = pending.stem,
                        isHardwareHdrR = pending.isHardwareHdrR
                    )
                }.getOrNull()
                if (saved != null) {
                    listener.onCaptureSaved(saved)
                } else {
                    listener.onError("Failed writing JPEG to MediaStore")
                }
                synchronized(captureLock) {
                    pending.jpegDone = true
                    finalizeCaptureIfDone(pending)
                }
            }
        }
    }

    private fun onRawAvailable(image: Image) {
        synchronized(captureLock) {
            val pending = pendingCapture
            if (pending == null || !pending.expectAnyRaw) {
                image.close()
                return
            }
            if (pending.pipelineMode == CapturePipelineMode.SINGLE) {
                pending.rawImage?.close()
                pending.rawImage = image
                tryDispatchSingleRaw(pending)
                return
            }
            val ts = image.timestamp
            val matched = pending.resultsByTimestamp[ts]
            if (matched != null) {
                dispatchMatchedBurstRaw(pending, matched.first, matched.second, image)
            } else {
                pending.unmatchedRawImages[ts]?.close()
                pending.unmatchedRawImages[ts] = image
            }
        }
    }

    private fun dispatchMatchedBurstRaw(
        pending: PendingCapture,
        frameIdx: Int,
        result: TotalCaptureResult,
        image: Image
    ) {
        val saveAsBaseDng = pending.expectBaseDng && frameIdx == pending.baseRequestIndex
        if (saveAsBaseDng) {
            pending.rawDispatched = true
        }
        ioScope.launch(Dispatchers.Default) {
            val sensorChars = resolveSensorCharacteristics(result, pending.characteristics)
            val extracted = try {
                ComputationalRawProcessor.extractRawFrame(
                    image = image,
                    result = result,
                    characteristics = sensorChars,
                    profile = pending.profile
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed extracting raw frame $frameIdx", e)
                null
            }

            if (saveAsBaseDng) {
                val savedDng = runCatching {
                    photoSaver.saveDng(
                        rawImage = image,
                        characteristics = sensorChars,
                        captureResult = result,
                        exifOrientation = pending.exifOrientation,
                        stem = pending.stem
                    )
                }.getOrNull()
                if (savedDng != null) {
                    listener.onCaptureSaved(savedDng)
                } else {
                    listener.onError("Failed writing base DNG file")
                }
                synchronized(captureLock) {
                    pending.dngDone = true
                }
            } else {
                try {
                    image.close()
                } catch (_: Exception) {
                }
            }

            synchronized(captureLock) {
                if (extracted != null && frameIdx in pending.extractedFrames.indices) {
                    pending.extractedFrames[frameIdx] = extracted
                    pending.extractedCount++
                } else {
                    pending.failedCount++
                }
                maybeLaunchComputationalMerge(pending)
                finalizeCaptureIfDone(pending)
            }
        }
    }

    private fun maybeLaunchComputationalMerge(pending: PendingCapture) {
        if (!pending.expectComputedJpeg || pending.computeDispatched) return
        if (pending.extractedCount + pending.failedCount < pending.expectedBurstCount) return
        pending.computeDispatched = true

        val framesCopy = pending.extractedFrames.toMutableList()
        if (framesCopy.all { it == null }) {
            pending.computedJpegDone = true
            finalizeCaptureIfDone(pending)
            return
        }

        // All sensor frames are in; give CPU merge + Ultra HDR + MediaStore write dedicated headroom.
        rescheduleCaptureTimeout(30_000L)

        ioScope.launch(Dispatchers.Default) {
            val firstValid = framesCopy.firstOrNull { it != null }
            val refExp = pending.result?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: firstValid?.exposureTimeNs
            val refIso = pending.result?.get(CaptureResult.SENSOR_SENSITIVITY) ?: firstValid?.sensitivity
            val focalLen = pending.result?.get(CaptureResult.LENS_FOCAL_LENGTH) ?: lastTelemetry.focalLengthMm
            val aperture = pending.result?.get(CaptureResult.LENS_APERTURE) ?: lastTelemetry.aperture

            val bitmap = try {
                ComputationalRawProcessor.processBurstToBitmap(
                    frames = framesCopy,
                    mode = pending.pipelineMode,
                    colorProfile = pending.colorProfile,
                    grading = pending.grading,
                    rotDeg = pending.jpegOrientation,
                    ultraHdrEnabled = pending.ultraHdrEnabled
                )
            } catch (e: Exception) {
                Log.e(TAG, "Computational RAW processing failed", e)
                null
            }

            if (bitmap != null) {
                val saved = runCatching {
                    photoSaver.saveComputedJpeg(
                        bitmap = bitmap,
                        formatLabel = pending.pipelineMode.badge,
                        exposureTimeNs = refExp,
                        iso = refIso,
                        focalLengthMm = focalLen,
                        aperture = aperture,
                        stem = pending.stem
                    )
                }.getOrNull()
                if (saved != null) {
                    listener.onCaptureSaved(saved)
                } else {
                    listener.onError("Failed writing computational JPEG")
                }
            } else {
                listener.onError("Computational RAW merge produced empty frame")
            }

            synchronized(captureLock) {
                pending.computedJpegDone = true
                finalizeCaptureIfDone(pending)
            }
        }
    }

    private fun tryDispatchSingleRaw(pending: PendingCapture) {
        if (!pending.expectBaseDng || pending.rawDispatched) return
        val res = pending.result ?: return
        val img = pending.rawImage ?: return
        pending.rawDispatched = true
        pending.rawImage = null
        rescheduleCaptureTimeout(20_000L)
        ioScope.launch {
            val sensorChars = resolveSensorCharacteristics(res, pending.characteristics)
            val saved = runCatching {
                photoSaver.saveDng(
                    rawImage = img,
                    characteristics = sensorChars,
                    captureResult = res,
                    exifOrientation = pending.exifOrientation,
                    stem = pending.stem
                )
            }.getOrNull()
            if (saved != null) {
                listener.onCaptureSaved(saved)
            } else {
                listener.onError("Failed writing DNG file")
            }
            synchronized(captureLock) {
                pending.dngDone = true
                finalizeCaptureIfDone(pending)
            }
        }
    }

    private fun finalizeCaptureIfDone(pending: PendingCapture) {
        if (pending.jpegDone && pending.dngDone && pending.computedJpegDone && pendingCapture === pending) {
            cameraHandler?.removeCallbacks(captureTimeoutRunnable)
            pending.closeOpenBuffers()
            pendingCapture = null
            Log.i(TAG, "Capture finished: ${pending.stem}")
            listener.onCaptureFinished()
            flushPendingReconfigure()
        }
    }

    private fun clearPendingCaptureOnError(msg: String) {
        cameraHandler?.removeCallbacks(captureTimeoutRunnable)
        synchronized(captureLock) {
            pendingCapture?.closeOpenBuffers()
            pendingCapture = null
        }
        listener.onError(msg)
        listener.onCaptureFinished()
        flushPendingReconfigure()
    }

    private fun flushPendingReconfigure() {
        if (!pendingReconfigure) return
        val handler = cameraHandler ?: return
        if (!handler.looper.thread.isAlive) return
        handler.post {
            if (!pendingReconfigure) return@post
            if (synchronized(captureLock) { pendingCapture != null }) return@post
            pendingReconfigure = false
            val profile = activeProfile ?: return@post
            val plan = activeStreamPlan ?: return@post
            if (cameraDevice != null && previewSurfaceTexture != null) {
                updateStreamFlags(profile, plan, currentSettings)
                createSessionInternal(allowFallback = true)
            }
        }
    }

    private fun rescheduleCaptureTimeout(delayMs: Long) {
        val handler = cameraHandler ?: return
        if (!handler.looper.thread.isAlive) return
        handler.removeCallbacks(captureTimeoutRunnable)
        handler.postDelayed(captureTimeoutRunnable, delayMs)
    }

    private fun safeHandlerExecutor(handler: Handler): Executor = Executor { cmd ->
        if (handler.looper.thread.isAlive) {
            handler.post(cmd)
        }
    }

    private fun mapTouchToSensorRect(normX: Float, normY: Float, profile: RuntimeCameraProfile): android.graphics.Rect {
        val w = profile.activeArrayWidth.coerceAtLeast(100)
        val h = profile.activeArrayHeight.coerceAtLeast(100)
        val rawX = normX.coerceIn(0f, 1f)
        val rawY = normY.coerceIn(0f, 1f)
        // Undo window/display rotation on Foldables/Tablets before mapping to natural-portrait sensor coords
        val (nx, ny) = when (displayRotationDeg) {
            90 -> rawY to (1f - rawX)
            180 -> (1f - rawX) to (1f - rawY)
            270 -> (1f - rawY) to rawX
            else -> rawX to rawY
        }
        val adjustedX = if (profile.lensFacing == CameraMetadata.LENS_FACING_FRONT) 1f - nx else nx

        val (sx, sy) = when (profile.sensorOrientation) {
            90 -> ny to (1f - adjustedX)
            270 -> (1f - ny) to adjustedX
            180 -> (1f - adjustedX) to (1f - ny)
            else -> adjustedX to ny
        }
        val cx = (sx * w).toInt().coerceIn(0, w - 1)
        val cy = (sy * h).toInt().coerceIn(0, h - 1)
        val half = (minOf(w, h) * 0.08f).toInt().coerceAtLeast(40)
        return android.graphics.Rect(
            (cx - half).coerceAtLeast(0),
            (cy - half).coerceAtLeast(0),
            (cx + half).coerceAtMost(w),
            (cy + half).coerceAtMost(h)
        )
    }

    private fun computeJpegOrientation(profile: RuntimeCameraProfile, deviceRotDeg: Int): Int {
        return MasterColorMath.computeJpegOrientation(
            sensorOrientation = profile.sensorOrientation,
            deviceOrientationDeg = deviceRotDeg,
            isFrontFacing = profile.lensFacing == CameraMetadata.LENS_FACING_FRONT
        )
    }

    private fun computeExifOrientation(profile: RuntimeCameraProfile, deviceRotDeg: Int): Int {
        return when (computeJpegOrientation(profile, deviceRotDeg)) {
            90 -> ExifInterface.ORIENTATION_ROTATE_90
            180 -> ExifInterface.ORIENTATION_ROTATE_180
            270 -> ExifInterface.ORIENTATION_ROTATE_270
            else -> ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun ensureThreads() {
        if (cameraThread == null) {
            cameraThread = HandlerThread("Camera2ControlThread").apply {
                start()
                cameraHandler = Handler(looper)
            }
        }
        if (analysisThread == null) {
            analysisThread = HandlerThread("HistogramAnalysisThread").apply {
                start()
                analysisHandler = Handler(looper)
            }
        }
    }

    private fun stopThreads() {
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
        analysisThread?.quitSafely()
        analysisThread = null
        analysisHandler = null
    }
}
