package com.pixelmaster.camera.inspector

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.StreamConfigurationMap
import android.os.Build
import android.util.Log
import android.util.Range
import android.util.Rational
import android.util.Size
import com.pixelmaster.camera.camera.MasterColorMath
import com.pixelmaster.camera.model.LensChoice
import com.pixelmaster.camera.model.PixelDeviceCatalog
import com.pixelmaster.camera.model.PixelFormFactor
import com.pixelmaster.camera.model.RuntimeCameraProfile
import com.pixelmaster.camera.model.SensorColorCalibration
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class CameraProfileResolver(private val context: Context) {

    companion object {
        private const val TAG = "CameraProfileResolver"
    }

    fun discoverLenses(): List<LensChoice> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return emptyList()
        val ids = try {
            manager.cameraIdList.toList()
        } catch (e: Exception) {
            Log.e(TAG, "Failed listing camera IDs", e)
            return emptyList()
        }

        val backChoices = mutableListOf<LensChoice>()
        val frontChoices = mutableListOf<LensChoice>()
        val otherChoices = mutableListOf<LensChoice>()

        val primaryBackId = ids.firstOrNull { id ->
            safeChars(manager, id)?.get(CameraCharacteristics.LENS_FACING) == CameraMetadata.LENS_FACING_BACK
        }

        val deviceSpec = PixelDeviceCatalog.identifyCurrentDevice().spec
        val primaryBackFocal = primaryBackId
            ?.let { safeChars(manager, it)?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() }

        ids.forEach { id ->
            val chars = safeChars(manager, id) ?: return@forEach
            val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraMetadata.LENS_FACING_BACK
            val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
            val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            } else null
            val maxDigitalZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f
            val maxZoom = zoomRange?.upper ?: maxDigitalZoom

            when (facing) {
                CameraMetadata.LENS_FACING_BACK -> {
                    if (id == primaryBackId && (zoomRange != null || maxZoom > 1.2f)) {
                        discoverLogicalBackLenses(
                            manager = manager,
                            logicalId = id,
                            logicalChars = chars,
                            primaryFocal = focal,
                            zoomLower = zoomRange?.lower,
                            zoomUpper = maxZoom,
                            out = backChoices
                        )
                    } else {
                        val ratioLabel = if (focal != null && primaryBackFocal != null && primaryBackFocal > 0f) {
                            String.format(Locale.US, "%.1fx", focal / primaryBackFocal)
                        } else {
                            "Cam $id"
                        }
                        backChoices += LensChoice(
                            id = id,
                            cameraId = id,
                            physicalCameraId = null,
                            zoomRatio = 1.0f,
                            label = ratioLabel,
                            lensFacing = facing,
                            focalLengthMm = focal
                        )
                    }
                }
                CameraMetadata.LENS_FACING_FRONT -> {
                    val label = when {
                        frontChoices.isEmpty() -> "Front"
                        deviceSpec.formFactor == PixelFormFactor.FOLDABLE -> "Inner"
                        else -> "Front ${frontChoices.size + 1}"
                    }
                    frontChoices += LensChoice(
                        id = id,
                        cameraId = id,
                        physicalCameraId = null,
                        zoomRatio = 1.0f,
                        label = label,
                        lensFacing = facing,
                        focalLengthMm = focal
                    )
                }
                else -> {
                    otherChoices += LensChoice(
                        id = id,
                        cameraId = id,
                        physicalCameraId = null,
                        zoomRatio = 1.0f,
                        label = "Ext $id",
                        lensFacing = facing,
                        focalLengthMm = focal
                    )
                }
            }
        }

        return backChoices + frontChoices + otherChoices
    }

    private fun discoverLogicalBackLenses(
        manager: CameraManager,
        logicalId: String,
        logicalChars: CameraCharacteristics,
        primaryFocal: Float?,
        zoomLower: Float?,
        zoomUpper: Float,
        out: MutableList<LensChoice>
    ) {
        val physicalIds = logicalChars.physicalCameraIds.sorted()
        val physMeta = physicalIds.mapNotNull { pid ->
            val pChars = safeChars(manager, pid) ?: return@mapNotNull null
            val pFocal = pChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
            val pWidthMm = pChars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width
            Triple(pid, pFocal, pWidthMm)
        }

        val mainPhys = if (primaryFocal != null) {
            physMeta.minByOrNull { (_, f, _) -> abs((f ?: primaryFocal) - primaryFocal) }
        } else {
            physMeta.firstOrNull()
        }
        val mainPid = mainPhys?.first
        val mainFocal = mainPhys?.second ?: primaryFocal ?: 4.5f
        val mainWidthMm = mainPhys?.third
            ?: logicalChars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width

        val auxLenses = physMeta.filter { it.first != mainPid }.map { (pid, pFocal, pW) ->
            val equiv = MasterColorMath.computeEquivalentZoomRatio(
                subFocalMm = pFocal ?: mainFocal,
                mainFocalMm = mainFocal,
                subSensorWidthMm = pW,
                mainSensorWidthMm = mainWidthMm
            )
            Triple(pid, pFocal, equiv)
        }.sortedBy { it.third }

        // Ultrawide physical sensor(s)
        val uw = auxLenses.firstOrNull { it.third < 0.85f }
        if (uw != null) {
            val z = (zoomLower ?: uw.third).coerceIn(0.45f, 0.85f)
            out += LensChoice(
                id = "${logicalId}_uw_${uw.first}",
                cameraId = logicalId,
                physicalCameraId = uw.first,
                zoomRatio = z,
                label = String.format(Locale.US, "%.1fx", z),
                lensFacing = CameraMetadata.LENS_FACING_BACK,
                focalLengthMm = uw.second
            )
        } else if (zoomLower != null && zoomLower <= 0.75f) {
            val z = zoomLower.coerceAtLeast(0.5f)
            out += LensChoice(
                id = "${logicalId}_uw",
                cameraId = logicalId,
                physicalCameraId = null,
                zoomRatio = z,
                label = String.format(Locale.US, "%.1fx", z),
                lensFacing = CameraMetadata.LENS_FACING_BACK,
                focalLengthMm = primaryFocal
            )
        }

        // Primary 1x main wide lens
        out += LensChoice(
            id = "${logicalId}_1x",
            cameraId = logicalId,
            physicalCameraId = mainPid,
            zoomRatio = 1.0f,
            label = "1x",
            lensFacing = CameraMetadata.LENS_FACING_BACK,
            focalLengthMm = mainFocal
        )

        // Telephoto physical sensor(s) + 2x in-sensor lossless crop when no native ~2x lens exists
        val teleLenses = auxLenses.filter { it.third >= 1.45f }
        val hasNear2xPhysical = teleLenses.any { it.third in 1.6f..2.5f }
        if (!hasNear2xPhysical && zoomUpper >= 2.0f) {
            out += LensChoice(
                id = "${logicalId}_2x",
                cameraId = logicalId,
                physicalCameraId = mainPid,
                zoomRatio = 2.0f,
                label = "2x",
                lensFacing = CameraMetadata.LENS_FACING_BACK,
                focalLengthMm = mainFocal
            )
        }

        teleLenses.forEach { (pid, pFocal, equiv) ->
            val snappedZoom = when {
                equiv in 1.6f..2.4f -> 2.0f
                equiv in 3.6f..4.4f -> 4.0f
                equiv >= 4.4f -> 5.0f
                else -> (equiv * 2f).roundToInt() / 2f
            }.coerceAtMost(zoomUpper)
            if (snappedZoom >= 1.5f) {
                val label = if (abs(snappedZoom - snappedZoom.roundToInt()) < 0.08f) {
                    "${snappedZoom.roundToInt()}x"
                } else {
                    String.format(Locale.US, "%.1fx", snappedZoom)
                }
                out += LensChoice(
                    id = "${logicalId}_tele_${pid}",
                    cameraId = logicalId,
                    physicalCameraId = pid,
                    zoomRatio = snappedZoom,
                    label = label,
                    lensFacing = CameraMetadata.LENS_FACING_BACK,
                    focalLengthMm = pFocal
                )
            }
        }
        if (teleLenses.isEmpty() && zoomUpper >= 5.0f) {
            out += LensChoice(
                id = "${logicalId}_5x",
                cameraId = logicalId,
                physicalCameraId = mainPid,
                zoomRatio = 5.0f,
                label = "5x",
                lensFacing = CameraMetadata.LENS_FACING_BACK,
                focalLengthMm = mainFocal
            )
        }
    }

    fun resolveProfile(cameraId: String, physicalCameraId: String? = null): RuntimeCameraProfile? {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
        val chars = safeChars(manager, cameraId) ?: return null
        val sensorChars = physicalCameraId?.let { safeChars(manager, it) } ?: chars

        val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet() ?: emptySet()
        val sensorCaps = sensorChars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet() ?: caps
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
        val sensorMap = sensorChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: map

        val jpegSizes = (map.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty() +
            safeHighResOutputSizes(map, ImageFormat.JPEG))
            .distinctBy { it.width to it.height }
            .sortedByDescending { it.width.toLong() * it.height.toLong() }
        val bestJpeg = jpegSizes.firstOrNull() ?: Size(1920, 1080)
        val targetRatio = bestJpeg.width.toDouble() / bestJpeg.height.toDouble()

        val privSizes = (map.getOutputSizes(SurfaceTexture::class.java) ?: map.getOutputSizes(ImageFormat.PRIVATE))
            ?.toList()
            ?.distinctBy { it.width to it.height }
            ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
            .orEmpty()
        val previewCandidates = privSizes.filter { it.width <= 1920 && it.height <= 1080 }
            .ifEmpty { privSizes }
        val bestPreview = previewCandidates.minWithOrNull(
            compareBy<Size> { abs((it.width.toDouble() / it.height.toDouble()) - targetRatio) }
                .thenByDescending { it.width.toLong() * it.height.toLong() }
        ) ?: Size(1440, 1080)

        val rawSizes = (sensorMap.getOutputSizes(ImageFormat.RAW_SENSOR)
            ?: map.getOutputSizes(ImageFormat.RAW_SENSOR))
            ?.toList()
            ?.distinctBy { it.width to it.height }
            ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
            .orEmpty()
        val bestRaw = rawSizes.firstOrNull()
        val supportsRaw = (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW in sensorCaps ||
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps) && bestRaw != null

        val maxResMap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            sensorChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
                ?: chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
        } else null
        val maxResJpegSizes = maxResMap?.let {
            (it.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty() +
                safeHighResOutputSizes(it, ImageFormat.JPEG))
                .distinctBy { s -> s.width to s.height }
                .sortedByDescending { s -> s.width.toLong() * s.height.toLong() }
        }.orEmpty()
        val maxResRawSizes = maxResMap?.let {
            (it.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList().orEmpty() +
                safeHighResOutputSizes(it, ImageFormat.RAW_SENSOR))
                .distinctBy { s -> s.width to s.height }
                .sortedByDescending { s -> s.width.toLong() * s.height.toLong() }
        }.orEmpty()
        val supportsUltraHighRes = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR in sensorCaps ||
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR in caps) &&
            (maxResJpegSizes.isNotEmpty() || maxResRawSizes.isNotEmpty())
        val supportsHardwareJpegR = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { ImageFormat.JPEG_R in map.outputFormats }.getOrDefault(false)
        } else false

        val yuvSizes = map.getOutputSizes(ImageFormat.YUV_420_888)
            ?.toList()
            ?.distinctBy { it.width to it.height }
            ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
            .orEmpty()
        val bestAnalysis = yuvSizes
            .filter { it.width in 240..720 && it.height in 180..720 }
            .minByOrNull { abs((it.width.toDouble() / it.height.toDouble()) - targetRatio) }
            ?: yuvSizes.minByOrNull { it.width.toLong() * it.height.toLong() }

        val activeRect = sensorChars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            ?: chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toSet() ?: emptySet()
        val aeModes = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES)?.toSet() ?: emptySet()
        val awbModes = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.toSet() ?: emptySet()
        val oisModes = sensorChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.toSet()
            ?: chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.toSet()
            ?: emptySet()
        val nrModes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)?.toSet() ?: emptySet()
        val edgeModes = chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)?.toSet() ?: emptySet()
        val shadingModes = (sensorChars.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES)
            ?: chars.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES))
            ?.toSet() ?: emptySet()

        val supportsCctKelvin = if (Build.VERSION.SDK_INT >= 36) {
            val ccModes = chars.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_MODES)?.toSet() ?: emptySet()
            CameraMetadata.COLOR_CORRECTION_MODE_CCT in ccModes
        } else false

        val cctRange: Range<Int>? = if (Build.VERSION.SDK_INT >= 36) {
            chars.get(CameraCharacteristics.COLOR_CORRECTION_COLOR_TEMPERATURE_RANGE)
        } else null

        val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else null
        val maxDigitalZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f

        val isoRange = sensorChars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            ?: chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange = sensorChars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            ?: chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)

        return RuntimeCameraProfile(
            cameraId = cameraId,
            physicalCameraId = physicalCameraId,
            lensFacing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraMetadata.LENS_FACING_BACK,
            sensorOrientation = sensorChars.get(CameraCharacteristics.SENSOR_ORIENTATION)
                ?: chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
            hardwareLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                ?: CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            supportsManualSensor = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps &&
                isoRange != null && expRange != null,
            supportsManualPostProcessing = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING in caps,
            supportsRaw = supportsRaw,
            supportsOis = CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON in oisModes,
            hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
            isoRange = isoRange,
            exposureRangeNs = expRange,
            maxFrameDurationNs = sensorChars.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION)
                ?: chars.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION),
            minFocusDistance = sensorChars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
                ?: chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
            focusCalibrated = (sensorChars.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION)
                ?: chars.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION)) ==
                CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED,
            aeCompRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE),
            aeCompStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP),
            zoomRatioRange = zoomRange,
            supportsCctKelvin = supportsCctKelvin,
            cctRange = cctRange,
            availableAfModes = afModes,
            availableAeModes = aeModes,
            availableAwbModes = awbModes,
            availableOisModes = oisModes,
            previewSize = bestPreview,
            jpegSize = bestJpeg,
            rawSize = bestRaw,
            analysisSize = bestAnalysis,
            activeArrayWidth = activeRect?.width() ?: bestJpeg.width,
            activeArrayHeight = activeRect?.height() ?: bestJpeg.height,
            availableJpegSizes = jpegSizes.ifEmpty { listOf(bestJpeg) },
            availablePreviewSizes = privSizes.ifEmpty { listOf(bestPreview) },
            availableRawSizes = rawSizes,
            availableAnalysisSizes = yuvSizes,
            colorCalibration = extractColorCalibration(manager, sensorChars, fallbackLogical = chars),
            maxAnalogIso = sensorChars.get(CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY)
                ?: chars.get(CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY),
            colorFilterArrangement = sensorChars.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)
                ?: chars.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)
                ?: CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG,
            whiteLevel = sensorChars.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL)
                ?: chars.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL) ?: 1023,
            supportsLensShadingMap = CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON in shadingModes,
            availableNoiseReductionModes = nrModes,
            availableEdgeModes = edgeModes,
            maxDigitalZoom = maxDigitalZoom,
            supportsUltraHighRes = supportsUltraHighRes && maxResJpegSizes.isNotEmpty(),
            maxResJpegSizes = maxResJpegSizes,
            maxResRawSizes = maxResRawSizes,
            supportsHardwareJpegR = supportsHardwareJpegR
        )
    }

    private fun extractColorCalibration(
        manager: CameraManager,
        primaryChars: CameraCharacteristics,
        fallbackLogical: CameraCharacteristics? = null
    ): SensorColorCalibration? {
        val sources = buildList {
            add(primaryChars)
            if (fallbackLogical != null && fallbackLogical !== primaryChars) {
                add(fallbackLogical)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                primaryChars.physicalCameraIds.forEach { pid ->
                    safeChars(manager, pid)?.let { add(it) }
                }
            }
        }
        for (src in sources) {
            val cm1 = src.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1)?.toFloatArray() ?: continue
            val ill1 = src.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1)
                ?: CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_DAYLIGHT
            val cal1 = src.get(CameraCharacteristics.SENSOR_CALIBRATION_TRANSFORM1)?.toFloatArray()
            val cm2 = src.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM2)?.toFloatArray()
            val ill2 = src.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2)?.toInt()
            val cal2 = src.get(CameraCharacteristics.SENSOR_CALIBRATION_TRANSFORM2)?.toFloatArray()
            return SensorColorCalibration(
                illuminant1 = ill1,
                colorTransform1 = cm1,
                calibrationTransform1 = cal1,
                illuminant2 = ill2,
                colorTransform2 = cm2,
                calibrationTransform2 = cal2
            )
        }
        return null
    }

    private fun ColorSpaceTransform.toFloatArray(): FloatArray {
        val elems = Array(9) { Rational(0, 1) }
        copyElements(elems, 0)
        return FloatArray(9) { i -> elems[i].toFloat() }
    }

    private fun safeHighResOutputSizes(map: StreamConfigurationMap, format: Int): List<Size> {
        return runCatching { map.getHighResolutionOutputSizes(format)?.toList() }
            .getOrNull().orEmpty()
    }

    private fun safeChars(manager: CameraManager, id: String): CameraCharacteristics? {
        return try {
            manager.getCameraCharacteristics(id)
        } catch (e: CameraAccessException) {
            Log.w(TAG, "Cannot access characteristics for $id", e)
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Error reading characteristics for $id", e)
            null
        }
    }
}
