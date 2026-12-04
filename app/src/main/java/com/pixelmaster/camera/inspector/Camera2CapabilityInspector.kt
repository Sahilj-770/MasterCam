package com.pixelmaster.camera.inspector

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.ColorSpaceProfiles
import android.hardware.camera2.params.MandatoryStreamCombination
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.StreamConfigurationMap
import android.os.Build
import android.util.Log
import android.util.Size
import com.pixelmaster.camera.model.CameraIdentification
import com.pixelmaster.camera.model.CameraInspectionResult
import com.pixelmaster.camera.model.CapabilityItem
import com.pixelmaster.camera.model.CapabilityStatus
import com.pixelmaster.camera.model.ColourAndProcessingCapabilities
import com.pixelmaster.camera.model.DeviceInspectionReport
import com.pixelmaster.camera.model.JpegAndPreviewCapabilities
import com.pixelmaster.camera.model.LensCapabilities
import com.pixelmaster.camera.model.ManualControlCapabilities
import com.pixelmaster.camera.model.PixelDeviceCatalog
import com.pixelmaster.camera.model.RawCapabilities
import com.pixelmaster.camera.utils.CameraFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Camera2CapabilityInspector(private val context: Context) {

    companion object {
        private const val TAG = "Camera2Inspector"
    }

    suspend fun inspectAll(hasCameraPermission: Boolean): DeviceInspectionReport =
        withContext(Dispatchers.Default) {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            if (cameraManager == null) {
                return@withContext baseReport(
                    hasCameraPermission = hasCameraPermission,
                    cameraCount = 0,
                    concurrentCameraSets = emptyList(),
                    cameras = emptyList(),
                    globalError = "CameraManager system service unavailable",
                    unknownNotes = listOf("CameraManager service returned null"),
                    limitations = listOf("Cannot inspect cameras without CameraManager")
                )
            }

            val cameraIds = try {
                cameraManager.cameraIdList.toList()
            } catch (e: CameraAccessException) {
                Log.e(TAG, "Failed to enumerate cameraIdList", e)
                return@withContext baseReport(
                    hasCameraPermission = hasCameraPermission,
                    cameraCount = 0,
                    concurrentCameraSets = emptyList(),
                    cameras = emptyList(),
                    globalError = "CameraAccessException (${e.reason}): ${e.message}",
                    unknownNotes = listOf("CameraManager.cameraIdList failed: ${e.message}"),
                    limitations = listOf("Camera enumeration blocked by CameraAccessException")
                )
            } catch (e: SecurityException) {
                Log.e(TAG, "SecurityException enumerating cameraIdList", e)
                return@withContext baseReport(
                    hasCameraPermission = hasCameraPermission,
                    cameraCount = 0,
                    concurrentCameraSets = emptyList(),
                    cameras = emptyList(),
                    globalError = "SecurityException: ${e.message}",
                    unknownNotes = listOf("CameraManager.cameraIdList denied by SecurityException"),
                    limitations = listOf("Camera permission or policy prevented enumeration")
                )
            }

            val concurrentSets = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    cameraManager.concurrentCameraIds.map { it.sorted() }
                } catch (e: CameraAccessException) {
                    Log.w(TAG, "Failed to read concurrentCameraIds", e)
                    emptyList()
                }
            } else {
                emptyList()
            }

            val cameraResults = cameraIds.map { id ->
                inspectCamera(
                    cameraManager = cameraManager,
                    cameraId = id,
                    hasCameraPermission = hasCameraPermission,
                    isPhysicalSubCamera = false,
                    parentLogicalId = null,
                    visitedIds = mutableSetOf()
                )
            }

            val globalUnknowns = mutableListOf<String>()
            val globalLimitations = mutableListOf<String>()

            if (!hasCameraPermission) {
                globalUnknowns += "CAMERA runtime permission is denied; characteristics listed in getKeysNeedingPermission() may be omitted by Android."
                globalLimitations += "Runtime CAMERA permission required for full metadata and any Phase 2 session testing."
            }
            if (cameraResults.isEmpty()) {
                globalUnknowns += "CameraManager.cameraIdList returned 0 accessible cameras."
            }
            cameraResults.forEach { cam ->
                cam.unknownOrInaccessibleFields.forEach { field ->
                    globalUnknowns += "Camera ${cam.cameraId}: $field"
                }
                cam.limitations.forEach { lim ->
                    globalLimitations += "Camera ${cam.cameraId}: $lim"
                }
            }

            baseReport(
                hasCameraPermission = hasCameraPermission,
                cameraCount = cameraIds.size,
                concurrentCameraSets = concurrentSets,
                cameras = cameraResults,
                globalError = null,
                unknownNotes = globalUnknowns.distinct(),
                limitations = globalLimitations.distinct()
            )
        }

    private fun baseReport(
        hasCameraPermission: Boolean,
        cameraCount: Int,
        concurrentCameraSets: List<List<String>>,
        cameras: List<CameraInspectionResult>,
        globalError: String?,
        unknownNotes: List<String>,
        limitations: List<String>
    ): DeviceInspectionReport {
        return DeviceInspectionReport(
            manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Unknown" },
            model = Build.MODEL.orEmpty().ifBlank { "Unknown" },
            device = Build.DEVICE.orEmpty().ifBlank { "Unknown" },
            hardware = Build.HARDWARE.orEmpty().ifBlank { "Unknown" },
            androidVersion = Build.VERSION.RELEASE.orEmpty().ifBlank { "Unknown" },
            sdkVersion = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH.orEmpty().ifBlank { "Unknown" },
            hasCameraPermission = hasCameraPermission,
            inspectedAtEpochMs = System.currentTimeMillis(),
            cameraCount = cameraCount,
            concurrentCameraSets = concurrentCameraSets,
            cameras = cameras,
            globalError = globalError,
            identifiedPixel = PixelDeviceCatalog.identifyCurrentDevice(),
            unknownOrInaccessibleNotes = unknownNotes,
            implementationLimitations = limitations
        )
    }

    private fun inspectCamera(
        cameraManager: CameraManager,
        cameraId: String,
        hasCameraPermission: Boolean,
        isPhysicalSubCamera: Boolean,
        parentLogicalId: String?,
        visitedIds: MutableSet<String>
    ): CameraInspectionResult {
        val unknownFields = mutableListOf<String>()
        val limitations = mutableListOf<String>()

        val chars = try {
            cameraManager.getCameraCharacteristics(cameraId)
        } catch (e: CameraAccessException) {
            Log.w(TAG, "CameraAccessException querying camera $cameraId", e)
            return CameraInspectionResult(
                cameraId = cameraId,
                queryError = "CameraAccessException (${e.reason}): ${e.message}",
                isPhysicalSubCamera = isPhysicalSubCamera,
                parentLogicalCameraId = parentLogicalId,
                unknownOrInaccessibleFields = listOf("All characteristics inaccessible (${e.message})"),
                limitations = listOf("Camera $cameraId cannot be queried")
            )
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "IllegalArgumentException querying camera $cameraId", e)
            return CameraInspectionResult(
                cameraId = cameraId,
                queryError = "IllegalArgumentException: ${e.message}",
                isPhysicalSubCamera = isPhysicalSubCamera,
                parentLogicalCameraId = parentLogicalId,
                unknownOrInaccessibleFields = listOf("Camera ID $cameraId rejected by HAL (${e.message})"),
                limitations = listOf("Camera $cameraId cannot be queried")
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException querying camera $cameraId", e)
            return CameraInspectionResult(
                cameraId = cameraId,
                queryError = "SecurityException: ${e.message}",
                isPhysicalSubCamera = isPhysicalSubCamera,
                parentLogicalCameraId = parentLogicalId,
                unknownOrInaccessibleFields = listOf("SecurityException reading camera $cameraId"),
                limitations = listOf("Camera $cameraId restricted by security policy")
            )
        }

        fun <T> readKey(key: CameraCharacteristics.Key<T>, label: String): T? {
            return try {
                val value = chars.get(key)
                if (value == null) unknownFields += "$label is null/not exposed"
                value
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Key read failed for $cameraId/$label", e)
                unknownFields += "$label threw ${e::class.simpleName}: ${e.message}"
                null
            } catch (e: RuntimeException) {
                Log.w(TAG, "RuntimeException reading $cameraId/$label", e)
                unknownFields += "$label threw ${e::class.simpleName}: ${e.message}"
                null
            }
        }

        fun <T> readOptionalKey(key: CameraCharacteristics.Key<T>): T? {
            return try {
                chars.get(key)
            } catch (e: RuntimeException) {
                Log.d(TAG, "Optional key ${key.name} unavailable on $cameraId: ${e.message}")
                null
            }
        }

        val permissionKeys = try {
            chars.keysNeedingPermission.map { it.name }.sorted()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed reading keysNeedingPermission on $cameraId", e)
            emptyList()
        }
        if (!hasCameraPermission && permissionKeys.isNotEmpty()) {
            unknownFields += "${permissionKeys.size} keys require CAMERA permission"
        }

        // 1. Identification
        val lensFacingInt = readKey(CameraCharacteristics.LENS_FACING, "LENS_FACING")
        val hwLevelInt = readKey(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL, "INFO_SUPPORTED_HARDWARE_LEVEL")
        val capabilitiesInts = readKey(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES, "REQUEST_AVAILABLE_CAPABILITIES")
        val capabilitySet = capabilitiesInts?.toSet() ?: emptySet()
        val capabilityNames = capabilitiesInts?.map(CameraFormatters::capabilityName)?.sorted() ?: emptyList()

        val physicalIds = try {
            chars.physicalCameraIds.sorted()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed reading physicalCameraIds on $cameraId", e)
            emptyList()
        }

        val sensorOrientation = readKey(CameraCharacteristics.SENSOR_ORIENTATION, "SENSOR_ORIENTATION")
        val activeArray = readKey(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, "SENSOR_INFO_ACTIVE_ARRAY_SIZE")
        val pixelArray = readKey(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE, "SENSOR_INFO_PIXEL_ARRAY_SIZE")
        val physicalSize = readOptionalKey(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)

        val maxResActiveArray = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            readOptionalKey(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE_MAXIMUM_RESOLUTION)
        } else null
        val maxResPixelArray = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            readOptionalKey(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION)
        } else null

        val identification = CameraIdentification(
            cameraId = cameraId,
            lensFacing = CameraFormatters.lensFacing(lensFacingInt),
            hardwareLevel = CameraFormatters.hardwareLevel(hwLevelInt),
            hardwareLevelStatus = if (hwLevelInt != null) CapabilityStatus.SUPPORTED else CapabilityStatus.UNKNOWN,
            availableCapabilities = capabilityNames,
            physicalCameraIds = physicalIds,
            sensorOrientationDegrees = sensorOrientation,
            activeArraySize = CameraFormatters.formatRect(activeArray),
            maxResolutionActiveArraySize = CameraFormatters.formatRect(maxResActiveArray),
            pixelArraySize = CameraFormatters.formatSize(pixelArray),
            maxResolutionPixelArraySize = CameraFormatters.formatSize(maxResPixelArray),
            sensorPhysicalSizeMm = CameraFormatters.formatSizeF(physicalSize)
        )

        if (hwLevelInt == CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED ||
            hwLevelInt == CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
        ) {
            limitations += "Hardware level is ${CameraFormatters.hardwareLevel(hwLevelInt)}; manual controls and concurrent streams may be restricted."
        }

        // StreamConfigurationMap (also needed for frame durations, RAW, JPEG, preview)
        val streamMap = readKey(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, "SCALER_STREAM_CONFIGURATION_MAP")
        val maxResStreamMap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            readOptionalKey(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
        } else null

        // 2. Manual controls
        val exposureRange = readKey(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE, "SENSOR_INFO_EXPOSURE_TIME_RANGE")
        val isoRange = readKey(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE, "SENSOR_INFO_SENSITIVITY_RANGE")
        val maxAnalogIso = readOptionalKey(CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY)
        val maxFrameDuration = readKey(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION, "SENSOR_INFO_MAX_FRAME_DURATION")
        val minFocusDist = readKey(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, "LENS_INFO_MINIMUM_FOCUS_DISTANCE")
        val hyperfocalDist = readOptionalKey(CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE)
        val focusCal = readKey(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION, "LENS_INFO_FOCUS_DISTANCE_CALIBRATION")
        val afModes = readKey(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, "CONTROL_AF_AVAILABLE_MODES")
            ?.map(CameraFormatters::afMode) ?: emptyList()
        val aeModes = readKey(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES, "CONTROL_AE_AVAILABLE_MODES")
            ?.map(CameraFormatters::aeMode) ?: emptyList()
        val awbModes = readKey(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES, "CONTROL_AWB_AVAILABLE_MODES")
            ?.map(CameraFormatters::awbMode) ?: emptyList()
        val aeCompRange = readKey(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE, "CONTROL_AE_COMPENSATION_RANGE")
        val aeCompStep = readKey(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP, "CONTROL_AE_COMPENSATION_STEP")
        val (aeCompRangeStr, aeCompStepStr) = CameraFormatters.formatAeCompensation(aeCompRange, aeCompStep)
        val aeLock = readOptionalKey(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE)
        val awbLock = readOptionalKey(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE)

        val manualSensorStatus = assessCapability(
            capabilities = capabilitiesInts,
            flag = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
            presentCondition = exposureRange != null && isoRange != null,
            presentDetail = "Exposure & ISO ranges reported",
            missingDetail = "MANUAL_SENSOR flag present, but exposure/ISO range is null"
        )
        val manualPostStatus = assessCapability(
            capabilities = capabilitiesInts,
            flag = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING
        )
        val readSettingsStatus = assessCapability(
            capabilities = capabilitiesInts,
            flag = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS
        )

        if (manualSensorStatus.status == CapabilityStatus.UNSUPPORTED) {
            limitations += "MANUAL_SENSOR capability is unsupported; direct ISO/shutter lock may not be available."
        }
        if (focusCal == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED) {
            limitations += "Focus distance is UNCALIBRATED; diopter values are relative, not metric."
        }

        val observedFrameRange = computeObservedFrameDurationRange(streamMap, maxFrameDuration)

        val manualControls = ManualControlCapabilities(
            manualSensor = CapabilityItem("MANUAL_SENSOR", manualSensorStatus.status, manualSensorStatus.detail),
            manualPostProcessing = CapabilityItem("MANUAL_POST_PROCESSING", manualPostStatus.status, manualPostStatus.detail),
            readSensorSettings = CapabilityItem("READ_SENSOR_SETTINGS", readSettingsStatus.status, readSettingsStatus.detail),
            exposureTimeRange = CameraFormatters.formatExposureRange(exposureRange),
            isoSensitivityRange = isoRange?.let { "${it.lower} .. ${it.upper}" },
            maxAnalogSensitivity = maxAnalogIso,
            maxFrameDurationNs = maxFrameDuration,
            observedFrameDurationRange = observedFrameRange,
            minimumFocusDistance = CameraFormatters.formatFocusDistance(minFocusDist),
            hyperfocalDistance = CameraFormatters.formatFocusDistance(hyperfocalDist),
            focusCalibration = CameraFormatters.focusCalibration(focusCal),
            availableAfModes = afModes,
            availableAeModes = aeModes,
            availableAwbModes = awbModes,
            aeCompensationRange = aeCompRangeStr,
            aeCompensationStep = aeCompStepStr,
            aeLockAvailable = booleanToStatus(aeLock),
            awbLockAvailable = booleanToStatus(awbLock)
        )

        // 3. Lens info
        val apertures = readKey(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES, "LENS_INFO_AVAILABLE_APERTURES")?.toList()
            ?: emptyList()
        val focalLengths = readKey(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, "LENS_INFO_AVAILABLE_FOCAL_LENGTHS")?.toList()
            ?: emptyList()
        val oisModes = readKey(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION, "LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION")
            ?.map(CameraFormatters::oisMode) ?: emptyList()
        val videoStabModes = readKey(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES, "CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES")
            ?.map(CameraFormatters::videoStabilizationMode) ?: emptyList()

        val distortion = readOptionalKey(CameraCharacteristics.LENS_DISTORTION)
        @Suppress("DEPRECATION")
        val radialDistortion = if (distortion == null) readOptionalKey(CameraCharacteristics.LENS_RADIAL_DISTORTION) else null
        val distortionValues = (distortion ?: radialDistortion)?.toList()
        val distortionSource = when {
            distortion != null -> "LENS_DISTORTION"
            radialDistortion != null -> "LENS_RADIAL_DISTORTION"
            else -> null
        }
        val distortionModes = readOptionalKey(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES)
            ?.map(CameraFormatters::distortionCorrectionMode) ?: emptyList()
        val intrinsicCal = readOptionalKey(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)?.toList()

        val lensInfo = LensCapabilities(
            availableApertures = apertures,
            availableFocalLengthsMm = focalLengths,
            opticalStabilizationModes = oisModes,
            videoStabilizationModes = videoStabModes,
            distortionCoefficients = distortionValues,
            distortionSourceKey = distortionSource,
            distortionCorrectionModes = distortionModes,
            intrinsicCalibration = intrinsicCal
        )

        // 4. RAW capabilities
        val rawSizes = safeOutputSizes(streamMap, ImageFormat.RAW_SENSOR)
        val rawHighResSizes = safeHighResSizes(streamMap, ImageFormat.RAW_SENSOR)
        val maxResRawSizes = safeOutputSizes(maxResStreamMap, ImageFormat.RAW_SENSOR)
        val allRawSizes = (rawSizes + rawHighResSizes + maxResRawSizes).distinctBy { "${it.width}x${it.height}" }
        val maxRawSize = allRawSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }

        val outputFormats = try {
            streamMap?.outputFormats?.toSet() ?: emptySet()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed reading outputFormats on $cameraId", e)
            emptySet()
        }
        val rawFormatCandidates = buildList {
            add(ImageFormat.RAW_SENSOR)
            add(ImageFormat.RAW10)
            add(ImageFormat.RAW12)
            if (Build.VERSION.SDK_INT >= 37) {
                add(ImageFormat.RAW14)
            }
            add(ImageFormat.RAW_PRIVATE)
        }
        val rawFormatsPresent = rawFormatCandidates.filter { it in outputFormats }.map(CameraFormatters::imageFormatName)

        val hasRawCap = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW in capabilitySet
        val hasRawStream = ImageFormat.RAW_SENSOR in outputFormats && allRawSizes.isNotEmpty()
        val rawSupportItem = when {
            capabilitiesInts == null || streamMap == null -> CapabilityItem(
                "RAW_SENSOR",
                CapabilityStatus.UNKNOWN,
                "Capabilities or StreamConfigurationMap unavailable"
            )
            hasRawCap && hasRawStream -> CapabilityItem(
                "RAW_SENSOR",
                CapabilityStatus.SUPPORTED,
                "${allRawSizes.size} RAW_SENSOR size(s) exposed"
            )
            !hasRawCap && !hasRawStream -> CapabilityItem(
                "RAW_SENSOR",
                CapabilityStatus.UNSUPPORTED,
                "RAW capability and RAW_SENSOR format absent"
            )
            else -> CapabilityItem(
                "RAW_SENSOR",
                CapabilityStatus.REQUIRES_RUNTIME_TESTING,
                "Capability flag ($hasRawCap) and RAW_SENSOR stream ($hasRawStream) mismatch"
            )
        }

        val cfaInt = readOptionalKey(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)
        val cfaStr = cfaInt?.let { CameraFormatters.colorFilterArrangement(it) }
        val whiteLevel = readOptionalKey(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL)

        val dngFeasibility = when (rawSupportItem.status) {
            CapabilityStatus.UNSUPPORTED -> CapabilityItem(
                "DNG capture feasibility",
                CapabilityStatus.UNSUPPORTED,
                "Requires RAW_SENSOR support"
            )
            CapabilityStatus.UNKNOWN -> CapabilityItem(
                "DNG capture feasibility",
                CapabilityStatus.UNKNOWN,
                "RAW_SENSOR status unknown"
            )
            else -> {
                val hasReadSettings = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS in capabilitySet
                val detail = buildString {
                    append("RAW_SENSOR present")
                    if (hasReadSettings) append(", READ_SENSOR_SETTINGS present")
                    if (cfaStr != null) append(", CFA=$cfaStr")
                    append("; DngCreator requires TotalCaptureResult verification at runtime")
                }
                CapabilityItem("DNG capture feasibility", CapabilityStatus.REQUIRES_RUNTIME_TESTING, detail)
            }
        }

        // 5. JPEG and preview capabilities
        val jpegSizes = safeOutputSizes(streamMap, ImageFormat.JPEG)
        val highResJpegSizes = safeHighResSizes(streamMap, ImageFormat.JPEG)
        val maxResJpegSizes = safeOutputSizes(maxResStreamMap, ImageFormat.JPEG)
        val yuvSizes = safeOutputSizes(streamMap, ImageFormat.YUV_420_888)
        val privateSizes = safeOutputSizes(streamMap, ImageFormat.PRIVATE)
        val surfaceTextureSizes = safeClassSizes(streamMap, SurfaceTexture::class.java)
        val effectivePrivateSizes = if (privateSizes.isNotEmpty()) privateSizes else surfaceTextureSizes

        val maxPrivate = effectivePrivateSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
        val maxPreview1080p = effectivePrivateSizes
            .filter { it.width <= 1920 && it.height <= 1080 }
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
        val maxPreviewStr = when {
            maxPreview1080p != null && maxPrivate != null ->
                "${maxPreview1080p.width}x${maxPreview1080p.height} (Camera2 PREVIEW <=1080p bound; max PRIVATE is ${maxPrivate.width}x${maxPrivate.height})"
            maxPrivate != null ->
                "Max PRIVATE ${maxPrivate.width}x${maxPrivate.height}"
            else -> "Unknown"
        }

        val highResItem = when {
            streamMap == null -> CapabilityItem("High-resolution capture", CapabilityStatus.UNKNOWN, "StreamConfigurationMap null")
            highResJpegSizes.isNotEmpty() || rawHighResSizes.isNotEmpty() || maxResStreamMap != null -> {
                val ultra = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR in capabilitySet
                CapabilityItem(
                    "High-resolution capture",
                    CapabilityStatus.SUPPORTED,
                    buildString {
                        if (highResJpegSizes.isNotEmpty()) append("${highResJpegSizes.size} high-res JPEG size(s)")
                        if (maxResStreamMap != null) {
                            if (isNotEmpty()) append("; ")
                            append("MAXIMUM_RESOLUTION map exposed")
                        }
                        if (ultra) append(" (ULTRA_HIGH_RESOLUTION_SENSOR)")
                    }
                )
            }
            else -> CapabilityItem("High-resolution capture", CapabilityStatus.UNSUPPORTED, "No high-res or max-res streams exposed")
        }

        val extraFormats = outputFormats
            .filter { it !in rawFormatCandidates && it != ImageFormat.JPEG && it != ImageFormat.YUV_420_888 && it != ImageFormat.PRIVATE }
            .sorted()
            .map(CameraFormatters::imageFormatName)

        val mandatoryCombos = collectMandatoryCombinations(chars)
        val rawPlusJpegItem = assessRawPlusJpeg(
            cameraManager = cameraManager,
            cameraId = cameraId,
            isPhysicalSubCamera = isPhysicalSubCamera,
            rawSupport = rawSupportItem.status,
            maxRawSize = maxRawSize,
            jpegSizes = jpegSizes,
            previewSize = maxPreview1080p ?: maxPrivate,
            mandatoryCombos = mandatoryCombos.rawCombos
        )

        val combinedComboDescriptions = buildList {
            addAll(mandatoryCombos.descriptions)
            rawPlusJpegItem.detail?.let { detail ->
                if (detail.contains("CameraDeviceSetup")) {
                    add("CameraDeviceSetup probe (PRIV + JPEG + RAW_SENSOR): ${rawPlusJpegItem.status.label} ($detail)")
                }
            }
        }

        if (rawSupportItem.status == CapabilityStatus.UNSUPPORTED) {
            limitations += "No RAW_SENSOR output exposed; DNG capture unavailable on this camera."
        }
        if (isPhysicalSubCamera) {
            limitations += "Physical sub-camera of logical camera $parentLogicalId; direct opening or independent stream support depends on HAL logical-camera rules."
        }

        val rawCapabilities = RawCapabilities(
            rawSensorSupport = rawSupportItem,
            rawFormatsPresent = rawFormatsPresent,
            rawOutputResolutions = CameraFormatters.formatSizes(rawSizes.toTypedArray()),
            maxResolutionRawOutputResolutions = CameraFormatters.formatSizes(maxResRawSizes.toTypedArray()),
            maxRawOutputSize = CameraFormatters.formatSize(maxRawSize),
            colorFilterArrangement = cfaStr,
            whiteLevel = whiteLevel,
            dngCaptureFeasibility = dngFeasibility,
            rawPlusJpegSimultaneousFeasibility = rawPlusJpegItem
        )

        val jpegAndPreview = JpegAndPreviewCapabilities(
            jpegResolutions = CameraFormatters.formatSizes(jpegSizes.toTypedArray()),
            highResJpegResolutions = CameraFormatters.formatSizes(highResJpegSizes.toTypedArray()),
            maxResolutionJpegResolutions = CameraFormatters.formatSizes(maxResJpegSizes.toTypedArray()),
            yuv420888Resolutions = CameraFormatters.formatSizes(yuvSizes.toTypedArray()),
            privateOutputResolutions = CameraFormatters.formatSizes(effectivePrivateSizes.toTypedArray()),
            maxPrivateResolution = CameraFormatters.formatSize(maxPrivate),
            maxPreviewResolution = maxPreviewStr,
            highResolutionCapture = highResItem,
            extraImageFormats = extraFormats,
            supportedStreamCombinations = combinedComboDescriptions
        )

        // 6. Colour and processing
        val reqKeys = try {
            chars.availableCaptureRequestKeys.map { it.name }.sorted()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed reading availableCaptureRequestKeys on $cameraId", e)
            unknownFields += "availableCaptureRequestKeys threw ${e::class.simpleName}"
            emptyList()
        }
        val resKeys = try {
            chars.availableCaptureResultKeys.map { it.name }.sorted()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed reading availableCaptureResultKeys on $cameraId", e)
            unknownFields += "availableCaptureResultKeys threw ${e::class.simpleName}"
            emptyList()
        }

        val colorCorrectionModes = if (Build.VERSION.SDK_INT >= 36) {
            readKey(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_MODES, "COLOR_CORRECTION_AVAILABLE_MODES")
                ?.map(CameraFormatters::colorCorrectionMode) ?: emptyList()
        } else {
            val hasCcReqKey = "android.colorCorrection.mode" in reqKeys
            if (hasCcReqKey) {
                listOf("COLOR_CORRECTION_AVAILABLE_MODES requires API 36+; android.colorCorrection.mode exposed in Request Keys")
            } else {
                unknownFields += "COLOR_CORRECTION_AVAILABLE_MODES requires API 36+"
                emptyList()
            }
        }
        val colorTempRange = if (Build.VERSION.SDK_INT >= 36) {
            readOptionalKey(CameraCharacteristics.COLOR_CORRECTION_COLOR_TEMPERATURE_RANGE)
                ?.let { "${it.lower} .. ${it.upper} K" }
        } else null
        val aberrationModes = readKey(
            CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES,
            "COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES"
        )?.map(CameraFormatters::aberrationMode) ?: emptyList()
        val nrModes = readKey(
            CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES,
            "NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES"
        )?.map(CameraFormatters::noiseReductionMode) ?: emptyList()
        val edgeModes = readKey(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES, "EDGE_AVAILABLE_EDGE_MODES")
            ?.map(CameraFormatters::edgeMode) ?: emptyList()
        val toneMapModes = readKey(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES, "TONEMAP_AVAILABLE_TONE_MAP_MODES")
            ?.map(CameraFormatters::toneMapMode) ?: emptyList()
        val toneMapMaxPoints = readOptionalKey(CameraCharacteristics.TONEMAP_MAX_CURVE_POINTS)

        val (drStatus, drProfiles) = readDynamicRangeProfiles(chars)
        val (csStatus, csProfiles) = readColorSpaceProfiles(chars)
        val supportedExtensions = if (!isPhysicalSubCamera) {
            readSupportedExtensions(cameraManager, cameraId)
        } else {
            emptyList()
        }

        val colourAndProcessing = ColourAndProcessingCapabilities(
            colorCorrectionModes = colorCorrectionModes,
            colorTemperatureRangeKelvin = colorTempRange,
            colorAberrationModes = aberrationModes,
            noiseReductionModes = nrModes,
            edgeEnhancementModes = edgeModes,
            toneMapModes = toneMapModes,
            toneMapMaxCurvePoints = toneMapMaxPoints,
            dynamicRangeProfilesStatus = drStatus,
            dynamicRangeProfiles = drProfiles,
            colorSpaceProfilesStatus = csStatus,
            colorSpaceProfiles = csProfiles,
            supportedExtensions = supportedExtensions,
            availableRequestKeys = reqKeys,
            availableResultKeys = resKeys
        )

        // Inspect physical sub-cameras only from top-level logical camera
        val physicalSubResults = if (!isPhysicalSubCamera && physicalIds.isNotEmpty()) {
            visitedIds += cameraId
            physicalIds.filter { it !in visitedIds }.map { physId ->
                visitedIds += physId
                inspectCamera(
                    cameraManager = cameraManager,
                    cameraId = physId,
                    hasCameraPermission = hasCameraPermission,
                    isPhysicalSubCamera = true,
                    parentLogicalId = cameraId,
                    visitedIds = visitedIds
                )
            }
        } else {
            emptyList()
        }

        return CameraInspectionResult(
            cameraId = cameraId,
            queryError = null,
            isPhysicalSubCamera = isPhysicalSubCamera,
            parentLogicalCameraId = parentLogicalId,
            keysNeedingPermission = permissionKeys,
            identification = identification,
            manualControls = manualControls,
            lensInfo = lensInfo,
            rawCapabilities = rawCapabilities,
            jpegAndPreview = jpegAndPreview,
            colourAndProcessing = colourAndProcessing,
            physicalSubCameras = physicalSubResults,
            unknownOrInaccessibleFields = unknownFields.distinct(),
            limitations = limitations.distinct()
        )
    }

    private fun assessCapability(
        capabilities: IntArray?,
        flag: Int,
        presentCondition: Boolean = true,
        presentDetail: String? = null,
        missingDetail: String? = null
    ): CapabilityItem {
        if (capabilities == null) {
            return CapabilityItem(CameraFormatters.capabilityName(flag), CapabilityStatus.UNKNOWN, "Capabilities array unavailable")
        }
        if (flag !in capabilities) {
            return CapabilityItem(CameraFormatters.capabilityName(flag), CapabilityStatus.UNSUPPORTED)
        }
        return if (presentCondition) {
            CapabilityItem(CameraFormatters.capabilityName(flag), CapabilityStatus.SUPPORTED, presentDetail)
        } else {
            CapabilityItem(CameraFormatters.capabilityName(flag), CapabilityStatus.UNKNOWN, missingDetail)
        }
    }

    private fun booleanToStatus(value: Boolean?): CapabilityStatus = when (value) {
        true -> CapabilityStatus.SUPPORTED
        false -> CapabilityStatus.UNSUPPORTED
        null -> CapabilityStatus.UNKNOWN
    }

    private fun safeOutputSizes(map: StreamConfigurationMap?, format: Int): List<Size> {
        if (map == null) return emptyList()
        return try {
            map.getOutputSizes(format)?.toList() ?: emptyList()
        } catch (e: RuntimeException) {
            Log.w(TAG, "getOutputSizes($format) failed", e)
            emptyList()
        }
    }

    private fun safeHighResSizes(map: StreamConfigurationMap?, format: Int): List<Size> {
        if (map == null) return emptyList()
        return try {
            map.getHighResolutionOutputSizes(format)?.toList() ?: emptyList()
        } catch (e: RuntimeException) {
            Log.w(TAG, "getHighResolutionOutputSizes($format) failed", e)
            emptyList()
        }
    }

    private fun <T> safeClassSizes(map: StreamConfigurationMap?, klass: Class<T>): List<Size> {
        if (map == null) return emptyList()
        return try {
            map.getOutputSizes(klass)?.toList() ?: emptyList()
        } catch (e: RuntimeException) {
            Log.w(TAG, "getOutputSizes(${klass.simpleName}) failed", e)
            emptyList()
        }
    }

    private fun computeObservedFrameDurationRange(
        map: StreamConfigurationMap?,
        maxDurationNs: Long?
    ): String? {
        if (map == null && maxDurationNs == null) return null
        val minDurations = mutableListOf<Long>()
        if (map != null) {
            listOf(ImageFormat.PRIVATE, ImageFormat.YUV_420_888, ImageFormat.JPEG, ImageFormat.RAW_SENSOR).forEach { fmt ->
                safeOutputSizes(map, fmt).forEach { size ->
                    try {
                        val d = map.getOutputMinFrameDuration(fmt, size)
                        if (d > 0L) minDurations += d
                    } catch (_: RuntimeException) {
                    }
                }
            }
        }
        val minNs = minDurations.minOrNull()
        return when {
            minNs != null && maxDurationNs != null ->
                "${minNs} .. ${maxDurationNs} ns (${CameraFormatters.formatDurationNs(minNs)} .. ${CameraFormatters.formatDurationNs(maxDurationNs)})"
            maxDurationNs != null ->
                "min Unknown .. max $maxDurationNs ns (${CameraFormatters.formatDurationNs(maxDurationNs)})"
            minNs != null ->
                "min $minNs ns (${CameraFormatters.formatDurationNs(minNs)}) .. max Unknown"
            else -> null
        }
    }

    private data class MandatoryCombosResult(
        val descriptions: List<String>,
        val rawCombos: List<MandatoryStreamCombination>
    )

    private fun collectMandatoryCombinations(chars: CameraCharacteristics): MandatoryCombosResult {
        val descriptions = mutableListOf<String>()
        val rawCombos = mutableListOf<MandatoryStreamCombination>()

        fun appendCombos(label: String, combos: Array<MandatoryStreamCombination>?) {
            combos?.forEach { combo ->
                rawCombos += combo
                val streams = combo.streamsInformation.joinToString(" + ") { info ->
                    val fmt = CameraFormatters.imageFormatName(info.format)
                    val topSize = info.availableSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
                    val sizeText = topSize?.let { "${it.width}x${it.height}" } ?: "any"
                    val dir = if (info.isInput) "IN:" else ""
                    "$dir$fmt($sizeText)"
                }
                val repro = if (combo.isReprocessable) " [Reprocessable]" else ""
                descriptions += "[$label] ${combo.description}: $streams$repro"
            }
        }

        try {
            appendCombos("Mandatory", chars.get(CameraCharacteristics.SCALER_MANDATORY_STREAM_COMBINATIONS))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                appendCombos("Concurrent", chars.get(CameraCharacteristics.SCALER_MANDATORY_CONCURRENT_STREAM_COMBINATIONS))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appendCombos("MaxRes", chars.get(CameraCharacteristics.SCALER_MANDATORY_MAXIMUM_RESOLUTION_STREAM_COMBINATIONS))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appendCombos("10-bit", chars.get(CameraCharacteristics.SCALER_MANDATORY_TEN_BIT_OUTPUT_STREAM_COMBINATIONS))
                appendCombos("PreviewStab", chars.get(CameraCharacteristics.SCALER_MANDATORY_PREVIEW_STABILIZATION_OUTPUT_STREAM_COMBINATIONS))
                appendCombos("UseCase", chars.get(CameraCharacteristics.SCALER_MANDATORY_USE_CASE_STREAM_COMBINATIONS))
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Error inspecting mandatory stream combinations", e)
        }

        return MandatoryCombosResult(descriptions, rawCombos)
    }

    private fun assessRawPlusJpeg(
        cameraManager: CameraManager,
        cameraId: String,
        isPhysicalSubCamera: Boolean,
        rawSupport: CapabilityStatus,
        maxRawSize: Size?,
        jpegSizes: List<Size>,
        previewSize: Size?,
        mandatoryCombos: List<MandatoryStreamCombination>
    ): CapabilityItem {
        if (rawSupport == CapabilityStatus.UNSUPPORTED) {
            return CapabilityItem("RAW + JPEG simultaneous", CapabilityStatus.UNSUPPORTED, "RAW_SENSOR unsupported")
        }
        val maxJpeg = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
        if (maxJpeg == null || maxRawSize == null) {
            return CapabilityItem("RAW + JPEG simultaneous", CapabilityStatus.UNKNOWN, "Missing RAW or JPEG output sizes")
        }

        val mandatoryMatch = mandatoryCombos.any { combo ->
            val formats = combo.streamsInformation.filter { !it.isInput }.map { it.format }.toSet()
            ImageFormat.RAW_SENSOR in formats && ImageFormat.JPEG in formats
        }

        var setupProbeResult: Boolean? = null
        var setupProbeNote: String? = null
        if (!isPhysicalSubCamera && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && previewSize != null) {
            try {
                if (cameraManager.isCameraDeviceSetupSupported(cameraId)) {
                    val setup = cameraManager.getCameraDeviceSetup(cameraId)
                    val outputs = listOf(
                        OutputConfiguration(previewSize, SurfaceTexture::class.java),
                        OutputConfiguration(ImageFormat.JPEG, maxJpeg),
                        OutputConfiguration(ImageFormat.RAW_SENSOR, maxRawSize)
                    )
                    val sessionConfig = SessionConfiguration(
                        SessionConfiguration.SESSION_REGULAR,
                        outputs
                    )
                    setupProbeResult = setup.isSessionConfigurationSupported(sessionConfig)
                    setupProbeNote = "CameraDeviceSetup=${setupProbeResult} (${previewSize.width}x${previewSize.height} + JPEG ${maxJpeg.width}x${maxJpeg.height} + RAW ${maxRawSize.width}x${maxRawSize.height})"
                }
            } catch (e: Exception) {
                Log.w(TAG, "CameraDeviceSetup probe failed on $cameraId", e)
                setupProbeNote = "CameraDeviceSetup failed: ${e::class.simpleName}"
            }
        }

        return when {
            setupProbeResult == true -> CapabilityItem(
                "RAW + JPEG simultaneous",
                CapabilityStatus.SUPPORTED,
                setupProbeNote ?: "Verified via CameraDeviceSetup"
            )
            mandatoryMatch && setupProbeResult == null -> CapabilityItem(
                "RAW + JPEG simultaneous",
                CapabilityStatus.SUPPORTED,
                "Present in SCALER_MANDATORY_STREAM_COMBINATIONS (runtime session test still recommended)"
            )
            setupProbeResult == false -> CapabilityItem(
                "RAW + JPEG simultaneous",
                CapabilityStatus.REQUIRES_RUNTIME_TESTING,
                "${setupProbeNote ?: "Max-size PRIV+JPEG+RAW rejected"}; smaller JPEG or app-side encoding from RAW/YUV requires runtime test"
            )
            else -> CapabilityItem(
                "RAW + JPEG simultaneous",
                CapabilityStatus.REQUIRES_RUNTIME_TESTING,
                "RAW and JPEG both exist, but simultaneous stream combo requires CaptureSession testing${setupProbeNote?.let { " ($it)" } ?: ""}"
            )
        }
    }

    private fun readDynamicRangeProfiles(chars: CameraCharacteristics): Pair<CapabilityStatus, List<String>> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return CapabilityStatus.UNSUPPORTED to listOf("Requires Android 13 (API 33+)")
        }
        return try {
            val drp = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
            if (drp == null) {
                CapabilityStatus.UNSUPPORTED to emptyList()
            } else {
                val names = drp.supportedProfiles.sorted().map(CameraFormatters::dynamicRangeProfileName)
                val status = if (names.isNotEmpty()) CapabilityStatus.SUPPORTED else CapabilityStatus.UNSUPPORTED
                status to names
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed reading dynamic range profiles", e)
            CapabilityStatus.UNKNOWN to listOf("Error: ${e.message}")
        }
    }

    private fun readColorSpaceProfiles(chars: CameraCharacteristics): Pair<CapabilityStatus, List<String>> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return CapabilityStatus.UNSUPPORTED to listOf("Requires Android 14 (API 34+)")
        }
        return try {
            val csp = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_COLOR_SPACE_PROFILES)
            if (csp == null) {
                CapabilityStatus.UNSUPPORTED to emptyList()
            } else {
                val formats = listOf(
                    ImageFormat.JPEG,
                    ImageFormat.YUV_420_888,
                    ImageFormat.PRIVATE,
                    ImageFormat.JPEG_R,
                    ColorSpaceProfiles.UNSPECIFIED
                )
                val lines = formats.mapNotNull { fmt ->
                    val spaces = csp.getSupportedColorSpaces(fmt)
                    if (spaces.isEmpty()) null
                    else {
                        val fmtName = if (fmt == ColorSpaceProfiles.UNSPECIFIED) "ANY/UNSPECIFIED" else CameraFormatters.imageFormatName(fmt)
                        "$fmtName: ${spaces.map { it.name }.sorted().joinToString(", ")}"
                    }
                }
                val status = if (lines.isNotEmpty()) CapabilityStatus.SUPPORTED else CapabilityStatus.UNSUPPORTED
                status to lines
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed reading color space profiles", e)
            CapabilityStatus.UNKNOWN to listOf("Error: ${e.message}")
        }
    }

    private fun readSupportedExtensions(cameraManager: CameraManager, cameraId: String): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return listOf("Requires Android 12 (API 31+)")
        }
        return try {
            val extChars = cameraManager.getCameraExtensionCharacteristics(cameraId)
            val exts = extChars.supportedExtensions
            if (exts.isEmpty()) {
                emptyList()
            } else {
                exts.sorted().map { ext ->
                    val name = when (ext) {
                        CameraExtensionCharacteristics.EXTENSION_AUTOMATIC -> "AUTOMATIC"
                        CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH -> "FACE_RETOUCH"
                        CameraExtensionCharacteristics.EXTENSION_BOKEH -> "BOKEH"
                        CameraExtensionCharacteristics.EXTENSION_HDR -> "HDR"
                        CameraExtensionCharacteristics.EXTENSION_NIGHT -> "NIGHT"
                        else -> "EXT_$ext"
                    }
                    val jpegRSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        runCatching { extChars.getExtensionSupportedSizes(ext, ImageFormat.JPEG_R).isNotEmpty() }
                            .getOrDefault(false)
                    } else false
                    if (jpegRSupported) "$name (JPEG_R)" else name
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "CameraExtensionCharacteristics unavailable on $cameraId: ${e.message}")
            emptyList()
        }
    }
}
