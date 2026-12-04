package com.pixelmaster.camera.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraMetadata
import android.net.Uri
import android.util.Log
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pixelmaster.camera.camera.Camera2Controller
import com.pixelmaster.camera.camera.CameraEventsListener
import com.pixelmaster.camera.camera.DeviceLevelTracker
import com.pixelmaster.camera.camera.GlViewfinderRenderer
import com.pixelmaster.camera.camera.MasterColorMath
import com.pixelmaster.camera.camera.PhotoSaver
import com.pixelmaster.camera.inspector.CameraProfileResolver
import com.pixelmaster.camera.model.ActiveDialTab
import com.pixelmaster.camera.model.CaptureFormat
import com.pixelmaster.camera.model.CapturePipelineMode
import com.pixelmaster.camera.model.ColorGradingAdjustment
import com.pixelmaster.camera.model.FlashMode
import com.pixelmaster.camera.model.GridOverlayMode
import com.pixelmaster.camera.model.HistogramData
import com.pixelmaster.camera.model.IspProcessingMode
import com.pixelmaster.camera.model.LensChoice
import com.pixelmaster.camera.model.LiveTelemetry
import com.pixelmaster.camera.model.ManualCameraSettings
import com.pixelmaster.camera.model.MasterColorProfile
import com.pixelmaster.camera.model.PixelDeviceCatalog
import com.pixelmaster.camera.model.ResolvedPixelDevice
import com.pixelmaster.camera.model.RuntimeCameraProfile
import com.pixelmaster.camera.model.SavedPhotoResult
import com.pixelmaster.camera.model.WhiteBalanceMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CameraOverlay {
    NONE,
    SETTINGS,
    DIAGNOSTICS
}

data class MasterCameraUiState(
    val identifiedPixel: ResolvedPixelDevice = PixelDeviceCatalog.identifyCurrentDevice(),
    val hasCameraPermission: Boolean = false,
    val permissionRequestedOnce: Boolean = false,
    val lenses: List<LensChoice> = emptyList(),
    val selectedLens: LensChoice? = null,
    val activeProfile: RuntimeCameraProfile? = null,
    val settings: ManualCameraSettings = ManualCameraSettings(),
    val activeTab: ActiveDialTab = ActiveDialTab.NONE,
    val isSwitchingCamera: Boolean = false,
    val telemetry: LiveTelemetry = LiveTelemetry(),
    val histogram: HistogramData = HistogramData(),
    val isCapturing: Boolean = false,
    val capturePulseId: Int = 0,
    val lastSavedPhoto: SavedPhotoResult? = null,
    val lastThumbnail: Bitmap? = null,
    val activeOverlay: CameraOverlay = CameraOverlay.NONE,
    val cameraError: String? = null,
    val horizonRollDeg: Float = 0f,
    val deviceOrientationDeg: Int = 0,
    val displayRotationDeg: Int = 0
)

sealed interface CameraUiEvent {
    data class ToastMessage(val message: String) : CameraUiEvent
}

class MasterCameraViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "MasterCameraVM"
    }

    private val profileResolver = CameraProfileResolver(application.applicationContext)
    private val photoSaver = PhotoSaver(application.applicationContext)

    private val _uiState = MutableStateFlow(
        MasterCameraUiState(hasCameraPermission = hasCameraPermission())
    )
    val uiState: StateFlow<MasterCameraUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<CameraUiEvent>(extraBufferCapacity = 6)
    val events: SharedFlow<CameraUiEvent> = _events.asSharedFlow()

    private var surfaceTexture: SurfaceTexture? = null
    private var isForegroundActive = false
    private var startedCameraKey: Pair<String, SurfaceTexture>? = null
    private var currentZoomRatio: Float = 1.0f
    private var zoomAnimJob: Job? = null
    private var switchTimeoutJob: Job? = null

    private val cameraController = Camera2Controller(
        context = application.applicationContext,
        photoSaver = photoSaver,
        listener = object : CameraEventsListener {
            override fun onTelemetry(telemetry: LiveTelemetry) {
                switchTimeoutJob?.cancel()
                _uiState.update {
                    if (it.isSwitchingCamera) it.copy(telemetry = telemetry, isSwitchingCamera = false)
                    else it.copy(telemetry = telemetry)
                }
            }

            override fun onHistogram(histogram: HistogramData) {
                _uiState.update { it.copy(histogram = histogram) }
            }

            override fun onCaptureStarted() {
                _uiState.update { it.copy(isCapturing = true) }
            }

            override fun onCaptureSaved(result: SavedPhotoResult) {
                _uiState.update { state ->
                    val shouldUpdateUri = !result.isRaw || state.lastSavedPhoto == null || state.settings.captureFormat == CaptureFormat.RAW_DNG
                    state.copy(lastSavedPhoto = if (shouldUpdateUri) result else state.lastSavedPhoto)
                }
                if (!result.isRaw) {
                    loadThumbnail(result.uri)
                }
                _events.tryEmit(CameraUiEvent.ToastMessage("Saved ${result.formatLabel}: ${result.displayName}"))
            }

            override fun onCaptureFinished() {
                _uiState.update { it.copy(isCapturing = false) }
            }

            override fun onWarning(message: String) {
                _events.tryEmit(CameraUiEvent.ToastMessage(message))
            }

            override fun onError(message: String) {
                switchTimeoutJob?.cancel()
                _uiState.update { it.copy(cameraError = message, isCapturing = false, isSwitchingCamera = false) }
            }
        }
    )

    val glRenderer = GlViewfinderRenderer(
        onCameraSurfaceReady = { st ->
            surfaceTexture = st
            viewModelScope.launch(Dispatchers.Main.immediate) {
                maybeStartCamera()
            }
        },
        onCameraSurfaceDestroyed = {
            surfaceTexture = null
            startedCameraKey = null
            cameraController.closeCamera()
        }
    )

    private val levelTracker = DeviceLevelTracker(application.applicationContext) { deg, roll ->
        cameraController.setDeviceOrientation(deg)
        _uiState.update { state ->
            if (state.deviceOrientationDeg == deg && kotlin.math.abs(state.horizonRollDeg - roll) < 0.2f) {
                state
            } else {
                state.copy(deviceOrientationDeg = deg, horizonRollDeg = roll)
            }
        }
    }

    fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun onPermissionOutcome(granted: Boolean) {
        _uiState.update {
            it.copy(
                hasCameraPermission = granted,
                permissionRequestedOnce = true,
                cameraError = null
            )
        }
        if (granted) {
            discoverAndStart()
        }
    }

    fun onResumeLifecycle() {
        isForegroundActive = true
        val granted = hasCameraPermission()
        _uiState.update { it.copy(hasCameraPermission = granted) }
        if (granted) {
            levelTracker.start()
            if (_uiState.value.lenses.isEmpty()) {
                discoverAndStart()
            } else {
                maybeStartCamera()
            }
        }
    }

    fun onPauseLifecycle() {
        isForegroundActive = false
        zoomAnimJob?.cancel()
        switchTimeoutJob?.cancel()
        startedCameraKey = null
        levelTracker.stop()
        cameraController.closeCamera()
    }

    private fun discoverAndStart() {
        viewModelScope.launch(Dispatchers.Default) {
            val detected = PixelDeviceCatalog.identifyCurrentDevice()
            val lenses = profileResolver.discoverLenses()
            val defaultLens = lenses.firstOrNull { it.label == "1x" }
                ?: lenses.firstOrNull { it.lensFacing == CameraMetadata.LENS_FACING_BACK }
                ?: lenses.firstOrNull()
            val profile = defaultLens?.let {
                profileResolver.resolveProfile(it.cameraId, it.physicalCameraId)
            }
            val adjustedSettings = clampSettingsForProfile(_uiState.value.settings, profile)

            _uiState.update {
                it.copy(
                    identifiedPixel = detected,
                    lenses = lenses,
                    selectedLens = defaultLens,
                    activeProfile = profile,
                    settings = adjustedSettings,
                    cameraError = if (defaultLens == null) "No accessible camera found" else null
                )
            }
            withContext(Dispatchers.Main.immediate) {
                syncRenderer()
                maybeStartCamera()
            }
        }
    }

    private fun maybeStartCamera() {
        val state = _uiState.value
        val st = surfaceTexture ?: return
        val lens = state.selectedLens ?: return
        val profile = state.activeProfile ?: return
        if (!isForegroundActive || !state.hasCameraPermission || state.activeOverlay == CameraOverlay.DIAGNOSTICS) return

        val key = profile.cameraId to st
        if (startedCameraKey == key) return
        startedCameraKey = key
        currentZoomRatio = lens.zoomRatio

        val plan = MasterColorMath.resolveStreamPlan(profile, state.settings)
        glRenderer.updateCameraBufferSize(plan.previewSize)
        syncRenderer()
        cameraController.startCamera(profile, lens.zoomRatio, st, state.settings)
    }

    fun selectLens(lens: LensChoice) {
        val current = _uiState.value.selectedLens
        if (current?.id == lens.id) return

        val sameCameraId = current?.cameraId == lens.cameraId
        val physicalChanged = current?.physicalCameraId != lens.physicalCameraId
        zoomAnimJob?.cancel()
        if (sameCameraId) {
            val startZoom = currentZoomRatio
            val targetZoom = lens.zoomRatio
            _uiState.update { it.copy(selectedLens = lens) }
            if (physicalChanged) {
                viewModelScope.launch(Dispatchers.Default) {
                    val newProfile = profileResolver.resolveProfile(lens.cameraId, lens.physicalCameraId)
                    val adjusted = clampSettingsForProfile(_uiState.value.settings, newProfile)
                    _uiState.update {
                        it.copy(activeProfile = newProfile, settings = adjusted)
                    }
                    withContext(Dispatchers.Main.immediate) {
                        newProfile?.let {
                            val plan = MasterColorMath.resolveStreamPlan(it, adjusted)
                            glRenderer.updateCameraBufferSize(plan.previewSize)
                        }
                        cameraController.updateActiveProfileAndSettings(newProfile, adjusted, startZoom)
                    }
                }
            }
            zoomAnimJob = viewModelScope.launch(Dispatchers.Main.immediate) {
                val steps = 12
                for (i in 1..steps) {
                    val t = i / steps.toFloat()
                    val eased = t * t * (3f - 2f * t)
                    currentZoomRatio = startZoom + (targetZoom - startZoom) * eased
                    cameraController.updateSettings(_uiState.value.settings, currentZoomRatio)
                    if (i < steps) delay(16L)
                }
            }
        } else {
            switchTimeoutJob?.cancel()
            _uiState.update { it.copy(isSwitchingCamera = true) }
            switchTimeoutJob = viewModelScope.launch(Dispatchers.Main.immediate) {
                delay(450L)
                _uiState.update { it.copy(isSwitchingCamera = false) }
            }
            viewModelScope.launch(Dispatchers.Default) {
                val newProfile = profileResolver.resolveProfile(lens.cameraId, lens.physicalCameraId)
                val adjustedSettings = clampSettingsForProfile(_uiState.value.settings, newProfile)
                _uiState.update {
                    it.copy(
                        selectedLens = lens,
                        activeProfile = newProfile,
                        settings = adjustedSettings,
                        telemetry = LiveTelemetry(),
                        cameraError = null
                    )
                }
                withContext(Dispatchers.Main.immediate) {
                    maybeStartCamera()
                }
            }
        }
    }

    fun flipCamera() {
        val state = _uiState.value
        val currentFacing = state.selectedLens?.lensFacing ?: CameraMetadata.LENS_FACING_BACK
        val target = if (currentFacing == CameraMetadata.LENS_FACING_FRONT) {
            state.lenses.firstOrNull { it.lensFacing == CameraMetadata.LENS_FACING_BACK && it.label == "1x" }
                ?: state.lenses.firstOrNull { it.lensFacing == CameraMetadata.LENS_FACING_BACK }
        } else {
            state.lenses.firstOrNull { it.lensFacing == CameraMetadata.LENS_FACING_FRONT }
        }
        if (target != null) selectLens(target)
    }

    fun selectDialTab(tab: ActiveDialTab) {
        _uiState.update {
            it.copy(activeTab = if (it.activeTab == tab) ActiveDialTab.NONE else tab)
        }
    }

    fun cycleCaptureFormat() {
        val profile = _uiState.value.activeProfile
        if (profile != null && !profile.supportsRaw) {
            _events.tryEmit(CameraUiEvent.ToastMessage("RAW (DNG) not exposed on this camera"))
            return
        }
        val next = when (_uiState.value.settings.captureFormat) {
            CaptureFormat.JPEG -> CaptureFormat.RAW_PLUS_JPEG
            CaptureFormat.RAW_PLUS_JPEG -> CaptureFormat.RAW_DNG
            CaptureFormat.RAW_DNG -> CaptureFormat.JPEG
        }
        updateSettings { it.copy(captureFormat = next) }
    }

    fun setCaptureFormat(format: CaptureFormat) {
        val profile = _uiState.value.activeProfile
        if (profile != null && !profile.supportsRaw && format != CaptureFormat.JPEG) {
            _events.tryEmit(CameraUiEvent.ToastMessage("RAW (DNG) unsupported on this lens"))
            return
        }
        updateSettings { it.copy(captureFormat = format) }
    }

    fun setCapturePipeline(mode: CapturePipelineMode) {
        val profile = _uiState.value.activeProfile
        if (profile != null && !profile.supportsRaw && mode != CapturePipelineMode.SINGLE) {
            _events.tryEmit(CameraUiEvent.ToastMessage("Computational RAW burst unsupported on this lens"))
            return
        }
        updateSettings {
            it.copy(
                capturePipeline = mode,
                highResModeEnabled = if (mode != CapturePipelineMode.SINGLE) false else it.highResModeEnabled
            )
        }
    }

    fun cycleCapturePipeline() {
        val profile = _uiState.value.activeProfile
        if (profile != null && !profile.supportsRaw) {
            _events.tryEmit(CameraUiEvent.ToastMessage("RAW burst pipelines unavailable on this lens"))
            return
        }
        val next = when (_uiState.value.settings.capturePipeline) {
            CapturePipelineMode.SINGLE -> CapturePipelineMode.RAW_STACK
            CapturePipelineMode.RAW_STACK -> CapturePipelineMode.HDR_BRACKET
            CapturePipelineMode.HDR_BRACKET -> CapturePipelineMode.SINGLE
        }
        updateSettings {
            it.copy(
                capturePipeline = next,
                highResModeEnabled = if (next != CapturePipelineMode.SINGLE) false else it.highResModeEnabled
            )
        }
        _events.tryEmit(CameraUiEvent.ToastMessage("Pipeline: ${next.label}"))
    }

    fun setIspMode(mode: IspProcessingMode) = updateSettings { it.copy(ispMode = mode) }

    fun toggleUltraHdr() = updateSettings { it.copy(ultraHdrEnabled = !it.ultraHdrEnabled) }

    fun toggleHighResMode() {
        val profile = _uiState.value.activeProfile
        if (profile == null || !profile.supportsUltraHighRes) {
            _events.tryEmit(CameraUiEvent.ToastMessage("Unbinned max-res sensor mode not exposed on this lens"))
            return
        }
        updateSettings {
            val next = !it.highResModeEnabled
            it.copy(
                highResModeEnabled = next,
                capturePipeline = if (next) CapturePipelineMode.SINGLE else it.capturePipeline,
                jpegSize = null,
                rawSize = null
            )
        }
    }

    fun updateDisplayRotation(surfaceRotation: Int) {
        val deg = when (surfaceRotation) {
            android.view.Surface.ROTATION_90 -> 90
            android.view.Surface.ROTATION_180 -> 180
            android.view.Surface.ROTATION_270 -> 270
            else -> 0
        }
        glRenderer.updateDisplayRotation(deg)
        cameraController.setDisplayRotation(deg)
        _uiState.update { state ->
            if (state.displayRotationDeg == deg) state else state.copy(displayRotationDeg = deg)
        }
    }

    fun setAspectRatio(aspectId: String) = updateSettings {
        it.copy(aspectRatioId = aspectId, jpegSize = null, rawSize = null)
    }

    fun setJpegSize(size: Size) = updateSettings {
        it.copy(jpegSize = size)
    }

    fun setRawSize(size: Size?) = updateSettings {
        it.copy(rawSize = size)
    }

    fun cycleFlash() {
        val profile = _uiState.value.activeProfile
        if (profile?.hasFlash != true) {
            _events.tryEmit(CameraUiEvent.ToastMessage("No flash available on this lens"))
            return
        }
        val next = when (_uiState.value.settings.flashMode) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.TORCH
            FlashMode.TORCH -> FlashMode.OFF
        }
        updateSettings { it.copy(flashMode = next) }
    }

    fun setFlashMode(mode: FlashMode) {
        val profile = _uiState.value.activeProfile
        if (profile?.hasFlash != true && mode != FlashMode.OFF) {
            _events.tryEmit(CameraUiEvent.ToastMessage("No flash available on this lens"))
            return
        }
        updateSettings { it.copy(flashMode = mode) }
    }

    fun setGridMode(mode: GridOverlayMode) = updateSettings { it.copy(gridMode = mode) }

    fun toggleHistogram() = updateSettings { it.copy(showHistogram = !it.showHistogram) }
    fun toggleZebras() = updateSettings { it.copy(zebrasEnabled = !it.zebrasEnabled) }
    fun togglePeaking() = updateSettings { it.copy(focusPeakingEnabled = !it.focusPeakingEnabled) }
    fun toggleLevel() = updateSettings { it.copy(levelIndicatorEnabled = !it.levelIndicatorEnabled) }

    fun setIso(iso: Int?) = updateSettings { it.copy(iso = iso) }
    fun setExposureTimeNs(ns: Long?) = updateSettings { it.copy(exposureTimeNs = ns) }
    fun setFocusDistance(diopters: Float?) = updateSettings { it.copy(focusDistanceDiopters = diopters) }
    fun setEvSteps(steps: Int) = updateSettings { it.copy(evCompensationSteps = steps) }
    fun setWbMode(mode: WhiteBalanceMode) = updateSettings { it.copy(wbMode = mode) }
    fun setWbKelvin(kelvin: Int) = updateSettings { it.copy(wbMode = WhiteBalanceMode.KELVIN, wbKelvin = kelvin) }

    fun selectColorProfile(profile: MasterColorProfile) = updateSettings {
        it.copy(colorProfile = profile)
    }

    fun updateGrading(adjustment: ColorGradingAdjustment) = updateSettings {
        it.copy(grading = adjustment)
    }

    fun resetManualControls() = updateSettings {
        it.copy(
            iso = null,
            exposureTimeNs = null,
            focusDistanceDiopters = null,
            evCompensationSteps = 0,
            wbMode = WhiteBalanceMode.AUTO
        )
    }

    fun onViewfinderTap(normX: Float, normY: Float) {
        if (_uiState.value.settings.focusDistanceDiopters != null) {
            updateSettings { it.copy(focusDistanceDiopters = null) }
        }
        cameraController.triggerTapToFocus(normX, normY)
    }

    fun capturePhoto() {
        if (!_uiState.value.hasCameraPermission || _uiState.value.isCapturing) return
        _uiState.update { it.copy(capturePulseId = it.capturePulseId + 1) }
        cameraController.captureStill()
    }

    fun openSettings() {
        _uiState.update { it.copy(activeOverlay = CameraOverlay.SETTINGS) }
    }

    fun openDiagnostics() {
        zoomAnimJob?.cancel()
        startedCameraKey = null
        cameraController.closeCamera()
        _uiState.update { it.copy(activeOverlay = CameraOverlay.DIAGNOSTICS) }
    }

    fun closeToCamera() {
        _uiState.update { it.copy(activeOverlay = CameraOverlay.NONE) }
        if (isForegroundActive && _uiState.value.hasCameraPermission) {
            maybeStartCamera()
        }
    }

    fun closeOverlay() {
        val prev = _uiState.value.activeOverlay
        val next = if (prev == CameraOverlay.DIAGNOSTICS && _uiState.value.hasCameraPermission) {
            CameraOverlay.SETTINGS
        } else {
            CameraOverlay.NONE
        }
        _uiState.update { it.copy(activeOverlay = next) }
        if (prev == CameraOverlay.DIAGNOSTICS && isForegroundActive && _uiState.value.hasCameraPermission) {
            maybeStartCamera()
        }
    }

    private fun updateSettings(transform: (ManualCameraSettings) -> ManualCameraSettings) {
        val current = _uiState.value
        val profile = current.activeProfile
        val oldPlan = profile?.let { MasterColorMath.resolveStreamPlan(it, current.settings) }
        val updated = clampSettingsForProfile(transform(current.settings), profile)
        _uiState.update { it.copy(settings = updated) }
        syncRenderer()
        val newPlan = profile?.let { MasterColorMath.resolveStreamPlan(it, updated) }
        if (newPlan != null && oldPlan?.previewSize != newPlan.previewSize) {
            glRenderer.updateCameraBufferSize(newPlan.previewSize)
        }
        cameraController.updateSettings(updated, currentZoomRatio)
    }

    private fun syncRenderer() {
        val s = _uiState.value.settings
        val grade = MasterColorMath.resolveGrade(s.colorProfile, s.grading)
        glRenderer.updateGradeAndOverlays(
            grade = grade,
            zebras = s.zebrasEnabled,
            peaking = s.focusPeakingEnabled
        )
    }

    private fun clampSettingsForProfile(
        settings: ManualCameraSettings,
        profile: RuntimeCameraProfile?
    ): ManualCameraSettings {
        if (profile == null) return settings
        val fmt = if (!profile.supportsRaw && settings.captureFormat != CaptureFormat.JPEG) {
            CaptureFormat.JPEG
        } else settings.captureFormat
        val pipeline = if (!profile.supportsRaw) {
            CapturePipelineMode.SINGLE
        } else settings.capturePipeline
        val highRes = profile.supportsUltraHighRes &&
            settings.highResModeEnabled &&
            pipeline == CapturePipelineMode.SINGLE
        val preClamped = settings.copy(
            captureFormat = fmt,
            capturePipeline = pipeline,
            highResModeEnabled = highRes
        )
        val plan = MasterColorMath.resolveStreamPlan(profile, preClamped)
        val clampedJpeg = settings.jpegSize?.takeIf { sel ->
            plan.jpegChoicesForAspect.any { it.width == sel.width && it.height == sel.height }
        }
        val activeRaws = if (highRes && profile.maxResRawSizes.isNotEmpty()) profile.maxResRawSizes else profile.availableRawSizes
        val clampedRaw = settings.rawSize?.takeIf { sel ->
            activeRaws.any { it.width == sel.width && it.height == sel.height }
        }
        val iso = if (profile.supportsManualSensor && settings.iso != null) {
            profile.isoRange?.let { settings.iso.coerceIn(it.lower, it.upper) } ?: settings.iso
        } else null
        val exp = if (profile.supportsManualSensor && settings.exposureTimeNs != null) {
            profile.exposureRangeNs?.let { settings.exposureTimeNs.coerceIn(it.lower, it.upper) } ?: settings.exposureTimeNs
        } else null
        val focus = if (profile.minFocusDistance > 0f && settings.focusDistanceDiopters != null) {
            settings.focusDistanceDiopters.coerceIn(0f, profile.minFocusDistance)
        } else null
        val ev = profile.aeCompRange?.let { settings.evCompensationSteps.coerceIn(it.lower, it.upper) } ?: 0
        val flash = if (profile.hasFlash) settings.flashMode else FlashMode.OFF

        return preClamped.copy(
            aspectRatioId = plan.aspectChoice.id,
            jpegSize = clampedJpeg,
            rawSize = clampedRaw,
            iso = iso,
            exposureTimeNs = exp,
            focusDistanceDiopters = focus,
            evCompensationSteps = ev,
            flashMode = flash
        )
    }

    private fun loadThumbnail(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bmp = getApplication<Application>().contentResolver.loadThumbnail(uri, Size(160, 160), null)
                _uiState.update { it.copy(lastThumbnail = bmp) }
            } catch (e: Exception) {
                Log.w(TAG, "Failed loading saved thumbnail", e)
            }
        }
    }

    override fun onCleared() {
        zoomAnimJob?.cancel()
        switchTimeoutJob?.cancel()
        levelTracker.stop()
        cameraController.release()
        super.onCleared()
    }
}
