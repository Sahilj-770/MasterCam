package com.pixelmaster.camera.model

import android.net.Uri
import android.util.Range
import android.util.Rational
import android.util.Size

enum class CaptureFormat(val label: String, val shortLabel: String) {
    JPEG("JPEG", "JPG"),
    RAW_DNG("RAW (DNG)", "RAW"),
    RAW_PLUS_JPEG("RAW + JPEG", "RAW+J")
}

enum class CapturePipelineMode(val label: String, val shortLabel: String, val badge: String) {
    SINGLE("Single Frame", "Single", "1F"),
    RAW_STACK("Multi-Frame RAW Stack (NR)", "RAW Stack", "4F NR"),
    HDR_BRACKET("HDR Exposure Bracket (±2 EV)", "HDR Bracket", "3F HDR")
}

enum class IspProcessingMode(val label: String, val shortLabel: String, val subtitle: String) {
    STANDARD_HQ("Hardware HQ", "HQ ISP", "Hardware noise reduction & edge sharpening"),
    PURE_OPTICAL("Pure Optical Detail", "Pure", "Disables hardware NR & edge sharpening on stills")
}

enum class WhiteBalanceMode(val label: String) {
    AUTO("AWB"),
    KELVIN("CCT"),
    DAYLIGHT("Day"),
    CLOUDY("Cloudy"),
    TUNGSTEN("3200K"),
    FLUORESCENT("4000K")
}

enum class FlashMode(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    TORCH("Torch")
}

enum class GridOverlayMode(val label: String) {
    OFF("Off"),
    THIRDS("3x3"),
    GOLDEN("Phi")
}

enum class MasterColorProfile(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val baseContrast: Float,
    val baseSaturation: Float,
    val baseWarmth: Float,
    val baseTint: Float,
    val shadowLift: Float,
    val highlightRolloff: Float,
    val vignette: Float,
    val monochrome: Boolean = false
) {
    PIXEL_NATURAL(
        id = "pixel_natural",
        displayName = "Natural",
        subtitle = "True ISP balance",
        baseContrast = 1.0f,
        baseSaturation = 1.0f,
        baseWarmth = 0.0f,
        baseTint = 0.0f,
        shadowLift = 0.0f,
        highlightRolloff = 0.0f,
        vignette = 0.0f
    ),
    MASTER_FILM(
        id = "master_film",
        displayName = "Master Film",
        subtitle = "Soft highlights · rich skin",
        baseContrast = 1.08f,
        baseSaturation = 0.94f,
        baseWarmth = 0.06f,
        baseTint = 0.01f,
        shadowLift = 0.025f,
        highlightRolloff = 0.16f,
        vignette = 0.14f
    ),
    MASTER_RICH(
        id = "master_rich",
        displayName = "Master Rich",
        subtitle = "Deep tonal separation",
        baseContrast = 1.15f,
        baseSaturation = 1.10f,
        baseWarmth = 0.02f,
        baseTint = -0.01f,
        shadowLift = -0.01f,
        highlightRolloff = 0.12f,
        vignette = 0.18f
    ),
    CINEMA_WARM(
        id = "cinema_warm",
        displayName = "Cinema Warm",
        subtitle = "Amber highlights · cool shadows",
        baseContrast = 1.11f,
        baseSaturation = 0.90f,
        baseWarmth = 0.11f,
        baseTint = 0.02f,
        shadowLift = 0.03f,
        highlightRolloff = 0.22f,
        vignette = 0.20f
    ),
    MONO_CLASSIC(
        id = "mono_classic",
        displayName = "Mono Classic",
        subtitle = "Silver halide contrast",
        baseContrast = 1.22f,
        baseSaturation = 0.0f,
        baseWarmth = 0.0f,
        baseTint = 0.0f,
        shadowLift = 0.015f,
        highlightRolloff = 0.18f,
        vignette = 0.22f,
        monochrome = true
    );

    fun isNeutralWith(adj: ColorGradingAdjustment): Boolean =
        this == PIXEL_NATURAL && adj.isZero()
}

data class ColorGradingAdjustment(
    val contrastOffset: Float = 0f,     // -0.25 .. +0.25
    val saturationOffset: Float = 0f,   // -0.35 .. +0.35
    val warmthOffset: Float = 0f,       // -0.20 .. +0.20
    val vignetteOffset: Float = 0f      // 0.00 .. +0.35
) {
    fun isZero(): Boolean =
        contrastOffset == 0f && saturationOffset == 0f && warmthOffset == 0f && vignetteOffset == 0f
}

enum class ActiveDialTab(val label: String) {
    NONE(""),
    ISO("ISO"),
    SHUTTER("Shutter"),
    FOCUS("Focus"),
    WB("WB"),
    EV("EV"),
    STYLE("Master Style")
}

data class LensChoice(
    val id: String,
    val cameraId: String,
    val physicalCameraId: String? = null,
    val zoomRatio: Float,
    val label: String,
    val lensFacing: Int,
    val focalLengthMm: Float?
)

const val ASPECT_OPEN_GATE = "open_gate"

data class AspectRatioChoice(
    val id: String,
    val label: String,
    val isOpenGate: Boolean = false
)

data class ResolvedStreamPlan(
    val aspectChoice: AspectRatioChoice,
    val availableAspects: List<AspectRatioChoice>,
    val jpegChoicesForAspect: List<Size>,
    val jpegSize: Size,
    val previewSize: Size,
    val rawSize: Size?,
    val analysisSize: Size?
)

data class SensorColorCalibration(
    val illuminant1: Int,
    val colorTransform1: FloatArray,
    val calibrationTransform1: FloatArray?,
    val illuminant2: Int?,
    val colorTransform2: FloatArray?,
    val calibrationTransform2: FloatArray?
)

data class RuntimeCameraProfile(
    val cameraId: String,
    val physicalCameraId: String? = null,
    val lensFacing: Int,
    val sensorOrientation: Int,
    val hardwareLevel: Int,
    val supportsManualSensor: Boolean,
    val supportsManualPostProcessing: Boolean,
    val supportsRaw: Boolean,
    val supportsOis: Boolean,
    val hasFlash: Boolean,
    val isoRange: Range<Int>?,
    val exposureRangeNs: Range<Long>?,
    val maxFrameDurationNs: Long?,
    val minFocusDistance: Float,
    val focusCalibrated: Boolean,
    val aeCompRange: Range<Int>?,
    val aeCompStep: Rational?,
    val zoomRatioRange: Range<Float>?,
    val supportsCctKelvin: Boolean,
    val cctRange: Range<Int>?,
    val availableAfModes: Set<Int>,
    val availableAeModes: Set<Int>,
    val availableAwbModes: Set<Int>,
    val availableOisModes: Set<Int>,
    val previewSize: Size,
    val jpegSize: Size,
    val rawSize: Size?,
    val analysisSize: Size?,
    val activeArrayWidth: Int,
    val activeArrayHeight: Int,
    val availableJpegSizes: List<Size> = listOf(jpegSize),
    val availablePreviewSizes: List<Size> = listOf(previewSize),
    val availableRawSizes: List<Size> = listOfNotNull(rawSize),
    val availableAnalysisSizes: List<Size> = listOfNotNull(analysisSize),
    val colorCalibration: SensorColorCalibration? = null,
    val maxAnalogIso: Int? = null,
    val colorFilterArrangement: Int = 1, // GRBG fallback
    val whiteLevel: Int = 1023,
    val supportsLensShadingMap: Boolean = false,
    val availableNoiseReductionModes: Set<Int> = emptySet(),
    val availableEdgeModes: Set<Int> = emptySet(),
    val maxDigitalZoom: Float = 1.0f,
    val supportsUltraHighRes: Boolean = false,
    val maxResJpegSizes: List<Size> = emptyList(),
    val maxResRawSizes: List<Size> = emptyList(),
    val supportsHardwareJpegR: Boolean = false
)

data class ManualCameraSettings(
    val captureFormat: CaptureFormat = CaptureFormat.JPEG,
    val capturePipeline: CapturePipelineMode = CapturePipelineMode.SINGLE,
    val ispMode: IspProcessingMode = IspProcessingMode.STANDARD_HQ,
    val ultraHdrEnabled: Boolean = false,
    val highResModeEnabled: Boolean = false,
    val aspectRatioId: String = ASPECT_OPEN_GATE,
    val jpegSize: Size? = null,
    val rawSize: Size? = null,
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val focusDistanceDiopters: Float? = null,
    val evCompensationSteps: Int = 0,
    val wbMode: WhiteBalanceMode = WhiteBalanceMode.AUTO,
    val wbKelvin: Int = 5500,
    val flashMode: FlashMode = FlashMode.OFF,
    val colorProfile: MasterColorProfile = MasterColorProfile.PIXEL_NATURAL,
    val grading: ColorGradingAdjustment = ColorGradingAdjustment(),
    val gridMode: GridOverlayMode = GridOverlayMode.THIRDS,
    val showHistogram: Boolean = true,
    val zebrasEnabled: Boolean = false,
    val focusPeakingEnabled: Boolean = false,
    val levelIndicatorEnabled: Boolean = true
) {
    fun isFullyAutoExposure(): Boolean = iso == null && exposureTimeNs == null
}

data class HistogramData(
    val lumaBins: FloatArray = FloatArray(64),
    val redBins: FloatArray = FloatArray(64),
    val greenBins: FloatArray = FloatArray(64),
    val blueBins: FloatArray = FloatArray(64),
    val highlightClipPercent: Float = 0f,
    val shadowCrushPercent: Float = 0f,
    val meanLuma: Float = 0f
)

data class LiveTelemetry(
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val focusDistanceDiopters: Float? = null,
    val aperture: Float? = null,
    val focalLengthMm: Float? = null,
    val aeState: Int? = null,
    val afState: Int? = null,
    val awbState: Int? = null
)

data class SavedPhotoResult(
    val uri: Uri,
    val displayName: String,
    val formatLabel: String,
    val isRaw: Boolean
)
