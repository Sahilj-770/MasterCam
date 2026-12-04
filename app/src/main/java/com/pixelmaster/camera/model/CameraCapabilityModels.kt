package com.pixelmaster.camera.model

enum class CapabilityStatus(val label: String) {
    SUPPORTED("Supported"),
    UNSUPPORTED("Unsupported"),
    UNKNOWN("Unknown"),
    REQUIRES_RUNTIME_TESTING("Requires runtime testing")
}

data class CapabilityItem(
    val name: String,
    val status: CapabilityStatus,
    val detail: String? = null
)

data class CameraIdentification(
    val cameraId: String,
    val lensFacing: String,
    val hardwareLevel: String,
    val hardwareLevelStatus: CapabilityStatus,
    val availableCapabilities: List<String>,
    val physicalCameraIds: List<String>,
    val sensorOrientationDegrees: Int?,
    val activeArraySize: String?,
    val maxResolutionActiveArraySize: String?,
    val pixelArraySize: String?,
    val maxResolutionPixelArraySize: String?,
    val sensorPhysicalSizeMm: String?
)

data class ManualControlCapabilities(
    val manualSensor: CapabilityItem,
    val manualPostProcessing: CapabilityItem,
    val readSensorSettings: CapabilityItem,
    val exposureTimeRange: String?,
    val isoSensitivityRange: String?,
    val maxAnalogSensitivity: Int?,
    val maxFrameDurationNs: Long?,
    val observedFrameDurationRange: String?,
    val minimumFocusDistance: String?,
    val hyperfocalDistance: String?,
    val focusCalibration: String,
    val availableAfModes: List<String>,
    val availableAeModes: List<String>,
    val availableAwbModes: List<String>,
    val aeCompensationRange: String?,
    val aeCompensationStep: String?,
    val aeLockAvailable: CapabilityStatus,
    val awbLockAvailable: CapabilityStatus
)

data class LensCapabilities(
    val availableApertures: List<Float>,
    val availableFocalLengthsMm: List<Float>,
    val opticalStabilizationModes: List<String>,
    val videoStabilizationModes: List<String>,
    val distortionCoefficients: List<Float>?,
    val distortionSourceKey: String?,
    val distortionCorrectionModes: List<String>,
    val intrinsicCalibration: List<Float>?
)

data class RawCapabilities(
    val rawSensorSupport: CapabilityItem,
    val rawFormatsPresent: List<String>,
    val rawOutputResolutions: List<String>,
    val maxResolutionRawOutputResolutions: List<String>,
    val maxRawOutputSize: String?,
    val colorFilterArrangement: String?,
    val whiteLevel: Int?,
    val dngCaptureFeasibility: CapabilityItem,
    val rawPlusJpegSimultaneousFeasibility: CapabilityItem
)

data class JpegAndPreviewCapabilities(
    val jpegResolutions: List<String>,
    val highResJpegResolutions: List<String>,
    val maxResolutionJpegResolutions: List<String>,
    val yuv420888Resolutions: List<String>,
    val privateOutputResolutions: List<String>,
    val maxPrivateResolution: String?,
    val maxPreviewResolution: String,
    val highResolutionCapture: CapabilityItem,
    val extraImageFormats: List<String>,
    val supportedStreamCombinations: List<String>
)

data class ColourAndProcessingCapabilities(
    val colorCorrectionModes: List<String>,
    val colorTemperatureRangeKelvin: String?,
    val colorAberrationModes: List<String>,
    val noiseReductionModes: List<String>,
    val edgeEnhancementModes: List<String>,
    val toneMapModes: List<String>,
    val toneMapMaxCurvePoints: Int?,
    val dynamicRangeProfilesStatus: CapabilityStatus,
    val dynamicRangeProfiles: List<String>,
    val colorSpaceProfilesStatus: CapabilityStatus,
    val colorSpaceProfiles: List<String>,
    val supportedExtensions: List<String> = emptyList(),
    val availableRequestKeys: List<String>,
    val availableResultKeys: List<String>
)

data class CameraInspectionResult(
    val cameraId: String,
    val queryError: String? = null,
    val isPhysicalSubCamera: Boolean = false,
    val parentLogicalCameraId: String? = null,
    val keysNeedingPermission: List<String> = emptyList(),
    val identification: CameraIdentification? = null,
    val manualControls: ManualControlCapabilities? = null,
    val lensInfo: LensCapabilities? = null,
    val rawCapabilities: RawCapabilities? = null,
    val jpegAndPreview: JpegAndPreviewCapabilities? = null,
    val colourAndProcessing: ColourAndProcessingCapabilities? = null,
    val physicalSubCameras: List<CameraInspectionResult> = emptyList(),
    val unknownOrInaccessibleFields: List<String> = emptyList(),
    val limitations: List<String> = emptyList()
)

data class DeviceInspectionReport(
    val manufacturer: String,
    val model: String,
    val device: String,
    val hardware: String,
    val androidVersion: String,
    val sdkVersion: Int,
    val securityPatch: String,
    val hasCameraPermission: Boolean,
    val inspectedAtEpochMs: Long,
    val cameraCount: Int,
    val concurrentCameraSets: List<List<String>>,
    val cameras: List<CameraInspectionResult>,
    val globalError: String? = null,
    val identifiedPixel: ResolvedPixelDevice? = null,
    val unknownOrInaccessibleNotes: List<String> = emptyList(),
    val implementationLimitations: List<String> = emptyList()
)
