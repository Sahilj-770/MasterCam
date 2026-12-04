package com.pixelmaster.camera.camera

import android.graphics.Bitmap
import android.util.Size
import com.pixelmaster.camera.model.ASPECT_OPEN_GATE
import com.pixelmaster.camera.model.AspectRatioChoice
import com.pixelmaster.camera.model.CaptureFormat
import com.pixelmaster.camera.model.CapturePipelineMode
import com.pixelmaster.camera.model.ColorGradingAdjustment
import com.pixelmaster.camera.model.ManualCameraSettings
import com.pixelmaster.camera.model.MasterColorProfile
import com.pixelmaster.camera.model.ResolvedStreamPlan
import com.pixelmaster.camera.model.RuntimeCameraProfile
import com.pixelmaster.camera.model.SensorColorCalibration
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

data class EffectiveGradeParams(
    val contrast: Float,
    val saturation: Float,
    val warmth: Float,
    val tint: Float,
    val shadowLift: Float,
    val highlightRolloff: Float,
    val vignette: Float,
    val monochrome: Boolean
)

object MasterColorMath {

    private val STANDARD_ISOS = listOf(
        25, 32, 40, 50, 64, 80, 100, 125, 160, 200, 250, 320, 400,
        500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000,
        5000, 6400, 8000, 10000, 12800, 16000, 25600, 51200
    )

    private val STANDARD_SHUTTERS_NS = listOf(
        125_000L,       // 1/8000
        250_000L,       // 1/4000
        500_000L,       // 1/2000
        1_000_000L,     // 1/1000
        2_000_000L,     // 1/500
        4_000_000L,     // 1/250
        8_000_000L,     // 1/125
        16_666_667L,    // 1/60
        33_333_333L,    // 1/30
        66_666_667L,    // 1/15
        125_000_000L,   // 1/8
        250_000_000L,   // 1/4
        500_000_000L,   // 1/2
        1_000_000_000L, // 1s
        2_000_000_000L, // 2s
        4_000_000_000L, // 4s
        8_000_000_000L, // 8s
        15_000_000_000L,// 15s
        30_000_000_000L // 30s
    )

    fun buildIsoStops(minIso: Int, maxIso: Int): List<Int> {
        if (maxIso < minIso) return emptyList()
        val stops = STANDARD_ISOS.filter { it in minIso..maxIso }.toMutableList()
        if (stops.isEmpty() || stops.first() > minIso) stops.add(0, minIso)
        if (stops.last() < maxIso) stops.add(maxIso)
        return stops.distinct()
    }

    fun buildShutterStopsNs(minNs: Long, maxNs: Long): List<Long> {
        if (maxNs < minNs) return emptyList()
        val stops = STANDARD_SHUTTERS_NS.filter { it in minNs..maxNs }.toMutableList()
        if (stops.isEmpty() || stops.first() > minNs) stops.add(0, minNs)
        if (stops.last() < maxNs) stops.add(maxNs)
        return stops.distinct()
    }

    fun formatShutterShort(ns: Long?): String {
        if (ns == null) return "Auto"
        return when {
            ns >= 1_000_000_000L -> {
                val sec = ns / 1_000_000_000.0
                if (sec % 1.0 < 0.05) "${sec.roundToInt()}s" else String.format(Locale.US, "%.1fs", sec)
            }
            ns >= 400_000_000L -> String.format(Locale.US, "%.1fs", ns / 1_000_000_000.0)
            else -> {
                val denom = (1_000_000_000.0 / ns).roundToInt().coerceAtLeast(1)
                "1/${denom}s"
            }
        }
    }

    fun formatFocusShort(diopters: Float?): String {
        if (diopters == null) return "AF"
        if (diopters <= 0.05f) return "Inf"
        val meters = 1f / diopters
        return if (meters < 1f) {
            String.format(Locale.US, "%.0fcm", meters * 100f)
        } else {
            String.format(Locale.US, "%.1fm", meters)
        }
    }

    /**
     * Canonical Android Camera2 JPEG_ORIENTATION / DngCreator orientation calculation.
     * deviceOrientationDeg follows OrientationEventListener convention:
     * 0 = upright portrait, 90 = left side at top, 180 = upside-down, 270 = right side at top.
     */
    fun computeJpegOrientation(
        sensorOrientation: Int,
        deviceOrientationDeg: Int,
        isFrontFacing: Boolean
    ): Int {
        if (deviceOrientationDeg < 0) return 0
        val rounded = ((deviceOrientationDeg + 45) / 90 * 90) % 360
        val signedDevice = if (isFrontFacing) -rounded else rounded
        return (sensorOrientation + signedDevice + 360) % 360
    }

    /**
     * Converts correlated color temperature (Kelvin) to Camera2 RGGB channel gains
     * (Red, GreenEven, GreenOdd, Blue). Uses calibrated DNG XYZ->Sensor matrices when
     * provided, falling back to scaled neutral gains or normalized sRGB Planckian ratios.
     */
    fun kelvinToRggbGains(
        kelvin: Int,
        calibration: SensorColorCalibration? = null,
        fallbackNeutralGains: FloatArray? = null
    ): FloatArray {
        val clampedK = kelvin.coerceIn(2000, 10000)
        if (calibration != null) {
            val xyz = kelvinToCieXyz(clampedK)
            val m1 = mulMat3(calibration.calibrationTransform1, calibration.colorTransform1)
            val mat = if (calibration.colorTransform2 != null && calibration.illuminant2 != null) {
                val m2 = mulMat3(calibration.calibrationTransform2, calibration.colorTransform2)
                val t1 = illuminantToKelvin(calibration.illuminant1)
                val t2 = illuminantToKelvin(calibration.illuminant2)
                val miredTarget = 1_000_000f / clampedK
                val mired1 = 1_000_000f / t1
                val mired2 = 1_000_000f / t2
                val denom = mired2 - mired1
                val w = if (abs(denom) > 1e-3f) ((miredTarget - mired1) / denom).coerceIn(0f, 1f) else 0f
                FloatArray(9) { i -> m1[i] * (1f - w) + m2[i] * w }
            } else {
                m1
            }

            val sR = mat[0] * xyz[0] + mat[1] * xyz[1] + mat[2] * xyz[2]
            val sG = mat[3] * xyz[0] + mat[4] * xyz[1] + mat[5] * xyz[2]
            val sB = mat[6] * xyz[0] + mat[7] * xyz[1] + mat[8] * xyz[2]
            if (sR > 0.001f && sG > 0.001f && sB > 0.001f) {
                val rGain = (sG / sR).coerceIn(0.8f, 4.5f)
                val bGain = (sG / sB).coerceIn(0.8f, 4.5f)
                return floatArrayOf(rGain, 1.0f, 1.0f, bGain)
            }
        }

        val (relR, relB) = planckianRelativeGains(clampedK)
        if (fallbackNeutralGains != null && fallbackNeutralGains.size >= 4) {
            val gMid = ((fallbackNeutralGains[1] + fallbackNeutralGains[2]) * 0.5f).coerceAtLeast(0.5f)
            val baseR = (fallbackNeutralGains[0] / gMid).coerceIn(0.8f, 3.5f)
            val baseB = (fallbackNeutralGains[3] / gMid).coerceIn(0.8f, 3.5f)
            val (refR, refB) = planckianRelativeGains(5500)
            val rGain = (baseR * (relR / refR)).coerceIn(0.8f, 4.5f)
            val bGain = (baseB * (relB / refB)).coerceIn(0.8f, 4.5f)
            return floatArrayOf(rGain, 1.0f, 1.0f, bGain)
        }

        return floatArrayOf(relR.coerceIn(0.6f, 3.5f), 1.0f, 1.0f, relB.coerceIn(0.6f, 3.5f))
    }

    private fun planckianRelativeGains(kelvin: Int): Pair<Float, Float> {
        val temp = kelvin.coerceIn(2000, 10000) / 100.0
        val red = if (temp <= 66.0) {
            255.0
        } else {
            (329.698727446 * (temp - 60.0).pow(-0.1332047592)).coerceIn(0.0, 255.0)
        }
        val green = if (temp <= 66.0) {
            (99.4708025861 * ln(temp) - 161.1195681661).coerceIn(0.0, 255.0)
        } else {
            (288.1221695283 * (temp - 60.0).pow(-0.0755148492)).coerceIn(0.0, 255.0)
        }
        val blue = when {
            temp >= 66.0 -> 255.0
            temp <= 19.0 -> 0.0
            else -> (138.5177312231 * ln(temp - 10.0) - 305.0447927307).coerceIn(0.0, 255.0)
        }
        // Boost the inverse of the illuminant tint (warm tungsten -> higher B gain, lower R gain)
        val rGain = (green / red.coerceAtLeast(1.0)).toFloat()
        val bGain = (green / blue.coerceAtLeast(1.0)).toFloat()
        return rGain to bGain
    }

    private fun kelvinToCieXyz(kelvin: Int): FloatArray {
        val t = kelvin.coerceIn(2000, 10000).toDouble()
        val x = if (t <= 4000.0) {
            -0.2661239e9 / (t * t * t) - 0.2343589e6 / (t * t) + 0.8776956e3 / t + 0.179910
        } else {
            -3.0258469e9 / (t * t * t) + 2.1070379e6 / (t * t) + 0.2226347e3 / t + 0.240390
        }
        val y = when {
            t <= 2222.0 -> -1.1063814 * x * x * x - 1.34811020 * x * x + 2.18555832 * x - 0.20219683
            t <= 4000.0 -> -0.9549476 * x * x * x - 1.37418593 * x * x + 2.09137015 * x - 0.16748867
            else -> 3.0817580 * x * x * x - 5.87338670 * x * x + 3.75112997 * x - 0.37001483
        }.coerceAtLeast(0.05)
        return floatArrayOf((x / y).toFloat(), 1.0f, ((1.0 - x - y) / y).toFloat())
    }

    private fun mulMat3(left: FloatArray?, right: FloatArray): FloatArray {
        if (left == null || left.size < 9) return right
        val out = FloatArray(9)
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                out[r * 3 + c] = left[r * 3] * right[c] +
                    left[r * 3 + 1] * right[3 + c] +
                    left[r * 3 + 2] * right[6 + c]
            }
        }
        return out
    }

    private fun illuminantToKelvin(illuminant: Int): Float = when (illuminant) {
        1, 4, 9 -> 5500f  // Daylight / Flash / Fine weather
        2, 14 -> 4200f    // Fluorescent / Cool white fluorescent
        3, 24 -> 3200f    // Tungsten / ISO studio tungsten
        10 -> 6500f       // Cloudy weather
        11, 22 -> 7504f   // Shade / D75
        12 -> 6430f       // Daylight fluorescent
        13 -> 5000f       // Day white fluorescent
        15 -> 3450f       // White fluorescent
        17 -> 2856f       // Standard illuminant A
        18 -> 4874f       // Standard illuminant B
        19 -> 6774f       // Standard illuminant C
        20 -> 5503f       // D55
        21 -> 6504f       // D65
        23 -> 5003f       // D50
        else -> 5500f
    }

    fun resolveGrade(profile: MasterColorProfile, adj: ColorGradingAdjustment): EffectiveGradeParams {
        val sat = if (profile.monochrome) 0f else (profile.baseSaturation + adj.saturationOffset).coerceIn(0f, 1.6f)
        return EffectiveGradeParams(
            contrast = (profile.baseContrast + adj.contrastOffset).coerceIn(0.7f, 1.5f),
            saturation = sat,
            warmth = (profile.baseWarmth + adj.warmthOffset).coerceIn(-0.35f, 0.35f),
            tint = profile.baseTint,
            shadowLift = profile.shadowLift,
            highlightRolloff = profile.highlightRolloff,
            vignette = (profile.vignette + adj.vignetteOffset).coerceIn(0f, 0.6f),
            monochrome = profile.monochrome
        )
    }

    /**
     * Applies the exact Master Mode parametric color grade to a mutable ARGB_8888 Bitmap
     * so exported JPEGs match the OpenGL ES viewfinder render.
     */
    fun applyGradeToBitmap(source: Bitmap, grade: EffectiveGradeParams): Bitmap {
        val w = source.width
        val h = source.height
        val out = if (source.isMutable && source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        // Precompute 256-entry per-channel tone + warmth LUT for fast O(N) pass without floating pow per pixel
        val rLut = IntArray(256)
        val gLut = IntArray(256)
        val bLut = IntArray(256)
        for (i in 0..255) {
            val v = i / 255f
            rLut[i] = (gradeChannel(v + grade.warmth * 0.65f, grade) * 255f).roundToInt().coerceIn(0, 255)
            gLut[i] = (gradeChannel(v + grade.tint * 0.45f, grade) * 255f).roundToInt().coerceIn(0, 255)
            bLut[i] = (gradeChannel(v - grade.warmth * 0.65f, grade) * 255f).roundToInt().coerceIn(0, 255)
        }

        val row = IntArray(w)
        val halfW = w * 0.5f
        val halfH = h * 0.5f
        val invMaxR2 = 1f / (halfW * halfW + halfH * halfH).coerceAtLeast(1f)
        val hasVignette = grade.vignette > 0.001f
        val hasSat = kotlin.math.abs(grade.saturation - 1f) > 0.001f || grade.monochrome

        for (y in 0 until h) {
            out.getPixels(row, 0, w, 0, y, w, 1)
            val dy = y - halfH
            val dy2 = dy * dy
            for (x in 0 until w) {
                val px = row[x]
                var r = rLut[(px ushr 16) and 0xFF]
                var g = gLut[(px ushr 8) and 0xFF]
                var b = bLut[px and 0xFF]

                if (hasSat) {
                    val luma = (0.299f * r + 0.587f * g + 0.114f * b)
                    if (grade.monochrome) {
                        val mono = (0.26f * r + 0.62f * g + 0.12f * b).roundToInt().coerceIn(0, 255)
                        r = mono
                        g = mono
                        b = mono
                    } else {
                        val s = grade.saturation
                        r = (luma + (r - luma) * s).roundToInt().coerceIn(0, 255)
                        g = (luma + (g - luma) * s).roundToInt().coerceIn(0, 255)
                        b = (luma + (b - luma) * s).roundToInt().coerceIn(0, 255)
                    }
                }

                if (hasVignette) {
                    val dx = x - halfW
                    val dist2 = (dx * dx + dy2) * invMaxR2
                    val falloff = (1f - grade.vignette * dist2 * 1.15f).coerceIn(0.35f, 1f)
                    r = (r * falloff).roundToInt()
                    g = (g * falloff).roundToInt()
                    b = (b * falloff).roundToInt()
                }

                row[x] = (px and -0x1000000) or (r shl 16) or (g shl 8) or b
            }
            out.setPixels(row, 0, w, 0, y, w, 1)
        }
        return out
    }

    fun gradeRgbNorm(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        dist2: Float,
        grade: EffectiveGradeParams
    ): Int {
        var r = gradeChannel(rIn + grade.warmth * 0.65f, grade)
        var g = gradeChannel(gIn + grade.tint * 0.45f, grade)
        var b = gradeChannel(bIn - grade.warmth * 0.65f, grade)

        if (grade.monochrome) {
            val mono = (0.26f * r + 0.62f * g + 0.12f * b).coerceIn(0f, 1f)
            r = mono
            g = mono
            b = mono
        } else if (abs(grade.saturation - 1f) > 0.001f) {
            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            val s = grade.saturation
            r = (luma + (r - luma) * s).coerceIn(0f, 1f)
            g = (luma + (g - luma) * s).coerceIn(0f, 1f)
            b = (luma + (b - luma) * s).coerceIn(0f, 1f)
        }

        if (grade.vignette > 0.001f) {
            val falloff = (1f - grade.vignette * dist2 * 1.15f).coerceIn(0.35f, 1f)
            r *= falloff
            g *= falloff
            b *= falloff
        }

        val ri = (r * 255f).roundToInt().coerceIn(0, 255)
        val gi = (g * 255f).roundToInt().coerceIn(0, 255)
        val bi = (b * 255f).roundToInt().coerceIn(0, 255)
        return (-0x1000000) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun gradeChannel(xIn: Float, grade: EffectiveGradeParams): Float {
        var x = xIn.coerceIn(0f, 1f)
        // Lift shadows gently
        if (grade.shadowLift != 0f) {
            x = (x + grade.shadowLift * (1f - x) * (1f - x)).coerceIn(0f, 1f)
        }
        // Film highlight rolloff shoulder above 0.65
        if (grade.highlightRolloff > 0f && x > 0.65f) {
            val t = (x - 0.65f) / 0.35f
            x -= grade.highlightRolloff * 0.22f * t * t
        }
        // Contrast pivot around 0.5
        x = ((x - 0.5f) * grade.contrast + 0.5f).coerceIn(0f, 1f)
        return x
    }

    fun classifyAspectRatio(width: Int, height: Int): Pair<String, String> {
        val longSide = maxOf(width, height).coerceAtLeast(1)
        val shortSide = minOf(width, height).coerceAtLeast(1)
        val ratio = longSide.toFloat() / shortSide.toFloat()
        return when {
            abs(ratio - 1f) <= 0.025f -> "1:1" to "1:1"
            abs(ratio - 4f / 3f) <= 0.025f -> "4:3" to "4:3"
            abs(ratio - 3f / 2f) <= 0.025f -> "3:2" to "3:2"
            abs(ratio - 16f / 9f) <= 0.03f -> "16:9" to "16:9"
            abs(ratio - 2f) <= 0.03f -> "2:1" to "2:1"
            abs(ratio - 21f / 9f) <= 0.05f -> "21:9" to "21:9"
            else -> {
                val div = gcdInt(longSide, shortSide)
                val wR = longSide / div
                val hR = shortSide / div
                val tag = if (wR <= 25 && hR <= 25) "$wR:$hR" else String.format(Locale.US, "%.2f:1", ratio)
                tag to tag
            }
        }
    }

    fun discoverAspectRatios(
        jpegDimensions: List<Pair<Int, Int>>,
        activeW: Int,
        activeH: Int
    ): List<AspectRatioChoice> {
        val out = mutableListOf(
            AspectRatioChoice(
                id = ASPECT_OPEN_GATE,
                label = "Open Gate",
                isOpenGate = true
            )
        )
        val nativeMax = pickOpenGateDimension(jpegDimensions, activeW, activeH)
        val seenIds = mutableSetOf<String>()
        val discovered = mutableListOf<AspectRatioChoice>()

        jpegDimensions
            .sortedByDescending { it.first.toLong() * it.second.toLong() }
            .forEach { (w, h) ->
                val (id, label) = classifyAspectRatio(w, h)
                // Avoid creating a redundant one-off custom ratio chip when it's strictly the Open Gate native readout
                val isOnlyNativeNonStandard = id.contains(".") && nativeMax == (w to h) &&
                    jpegDimensions.count { classifyAspectRatio(it.first, it.second).first == id } == 1
                if (!isOnlyNativeNonStandard && seenIds.add(id)) {
                    discovered += AspectRatioChoice(id = id, label = label)
                }
            }

        val order = listOf("4:3", "16:9", "2:1", "3:2", "1:1", "21:9")
        discovered.sortBy { choice ->
            val idx = order.indexOf(choice.id)
            if (idx >= 0) idx else order.size
        }
        return out + discovered
    }

    fun filterDimensionsForAspect(
        aspectId: String,
        jpegDimensions: List<Pair<Int, Int>>,
        activeW: Int,
        activeH: Int
    ): List<Pair<Int, Int>> {
        val sorted = jpegDimensions.sortedByDescending { it.first.toLong() * it.second.toLong() }
        if (sorted.isEmpty()) return emptyList()
        if (aspectId == ASPECT_OPEN_GATE) {
            val openGateMax = pickOpenGateDimension(sorted, activeW, activeH) ?: sorted.first()
            return listOf(openGateMax)
        }
        val filtered = sorted.filter { classifyAspectRatio(it.first, it.second).first == aspectId }
        return filtered.ifEmpty { listOf(sorted.first()) }
    }

    fun pickOpenGateDimension(
        candidates: List<Pair<Int, Int>>,
        activeW: Int,
        activeH: Int
    ): Pair<Int, Int>? {
        if (candidates.isEmpty()) return null
        val targetRatio = maxOf(activeW, activeH).toFloat() / minOf(activeW, activeH).coerceAtLeast(1)
        val maxArea = candidates.maxOf { it.first.toLong() * it.second.toLong() }
        // Prefer native uncropped ratio (largest area within ~3.5% of active array ratio)
        return candidates
            .filter { dim ->
                val r = maxOf(dim.first, dim.second).toFloat() / minOf(dim.first, dim.second).coerceAtLeast(1)
                abs(r - targetRatio) <= 0.04f || dim.first.toLong() * dim.second.toLong() == maxArea
            }
            .minWithOrNull(
                compareByDescending<Pair<Int, Int>> { it.first.toLong() * it.second.toLong() }
                    .thenBy {
                        val r = maxOf(it.first, it.second).toFloat() / minOf(it.first, it.second).coerceAtLeast(1)
                        abs(r - targetRatio)
                    }
            ) ?: candidates.maxByOrNull { it.first.toLong() * it.second.toLong() }
    }

    fun pickClosestRatioDimension(
        targetRatio: Float,
        candidates: List<Pair<Int, Int>>,
        maxW: Int = Int.MAX_VALUE,
        maxH: Int = Int.MAX_VALUE
    ): Pair<Int, Int>? {
        if (candidates.isEmpty()) return null
        val bounded = candidates.filter { maxOf(it.first, it.second) <= maxW && minOf(it.first, it.second) <= maxH }
            .ifEmpty { candidates }
        return bounded.minWithOrNull(
            compareBy<Pair<Int, Int>> {
                val r = maxOf(it.first, it.second).toFloat() / minOf(it.first, it.second).coerceAtLeast(1)
                abs(r - targetRatio)
            }.thenByDescending { it.first.toLong() * it.second.toLong() }
        )
    }

    fun formatMegapixels(width: Int, height: Int): String {
        val mp = (width.toLong() * height.toLong()) / 1_000_000.0
        return String.format(Locale.US, "%.1f MP", mp)
    }

    /**
     * Estimates 35mm-equivalent magnification ratio of an auxiliary sensor relative to the
     * primary 1x sensor using `(f_sub / f_main) * (sensorWidth_main / sensorWidth_sub)`.
     */
    fun computeEquivalentZoomRatio(
        subFocalMm: Float,
        mainFocalMm: Float,
        subSensorWidthMm: Float?,
        mainSensorWidthMm: Float?
    ): Float {
        if (mainFocalMm <= 0.01f || subFocalMm <= 0.01f) return 1.0f
        val focalRatio = subFocalMm / mainFocalMm
        val sensorScale = if (subSensorWidthMm != null && mainSensorWidthMm != null && subSensorWidthMm > 0.1f) {
            mainSensorWidthMm / subSensorWidthMm
        } else {
            1.0f
        }
        return (focalRatio * sensorScale).coerceIn(0.3f, 15.0f)
    }

    fun shouldUseMaxResolution(
        supportsUltraHighRes: Boolean,
        highResModeEnabled: Boolean,
        pipeline: CapturePipelineMode,
        hasMaxResOutputs: Boolean
    ): Boolean = supportsUltraHighRes &&
        highResModeEnabled &&
        pipeline == CapturePipelineMode.SINGLE &&
        hasMaxResOutputs

    fun resolveStreamPlan(
        profile: RuntimeCameraProfile,
        settings: ManualCameraSettings
    ): ResolvedStreamPlan {
        val useMaxRes = shouldUseMaxResolution(
            supportsUltraHighRes = profile.supportsUltraHighRes,
            highResModeEnabled = settings.highResModeEnabled,
            pipeline = settings.capturePipeline,
            hasMaxResOutputs = profile.maxResJpegSizes.isNotEmpty() || profile.maxResRawSizes.isNotEmpty()
        )
        val effectiveJpegs = if (useMaxRes) {
            (profile.maxResJpegSizes + profile.availableJpegSizes)
                .distinctBy { it.width to it.height }
                .sortedByDescending { it.width.toLong() * it.height.toLong() }
        } else {
            profile.availableJpegSizes
        }
        val effectiveRaws = if (useMaxRes && profile.maxResRawSizes.isNotEmpty()) {
            profile.maxResRawSizes
        } else {
            profile.availableRawSizes
        }

        val jpegPairs = effectiveJpegs.map { it.width to it.height }
        val aspects = discoverAspectRatios(jpegPairs, profile.activeArrayWidth, profile.activeArrayHeight)
        val activeAspect = aspects.firstOrNull { it.id == settings.aspectRatioId } ?: aspects.first()

        val aspectPairs = filterDimensionsForAspect(
            aspectId = activeAspect.id,
            jpegDimensions = jpegPairs,
            activeW = profile.activeArrayWidth,
            activeH = profile.activeArrayHeight
        )
        val jpegChoices = aspectPairs.mapNotNull { (w, h) ->
            effectiveJpegs.firstOrNull { it.width == w && it.height == h }
        }.ifEmpty { listOf(profile.jpegSize) }

        val chosenJpeg = settings.jpegSize?.takeIf { sel ->
            jpegChoices.any { it.width == sel.width && it.height == sel.height }
        } ?: jpegChoices.first()

        val targetRatio = maxOf(chosenJpeg.width, chosenJpeg.height).toFloat() /
            minOf(chosenJpeg.width, chosenJpeg.height).coerceAtLeast(1)

        val previewPairs = profile.availablePreviewSizes.map { it.width to it.height }
        val chosenPreviewPair = pickClosestRatioDimension(
            targetRatio = targetRatio,
            candidates = previewPairs,
            maxW = 1920,
            maxH = 1080
        )
        val chosenPreview = chosenPreviewPair?.let { (w, h) ->
            profile.availablePreviewSizes.firstOrNull { it.width == w && it.height == h }
        } ?: profile.previewSize

        val analysisPairs = profile.availableAnalysisSizes.map { it.width to it.height }
            .filter { maxOf(it.first, it.second) in 240..720 && minOf(it.first, it.second) in 180..720 }
            .ifEmpty { profile.availableAnalysisSizes.map { it.width to it.height } }
        val chosenAnalysisPair = pickClosestRatioDimension(targetRatio = targetRatio, candidates = analysisPairs)
        val chosenAnalysis = chosenAnalysisPair?.let { (w, h) ->
            profile.availableAnalysisSizes.firstOrNull { it.width == w && it.height == h }
        } ?: profile.analysisSize

        val chosenRaw = if (!profile.supportsRaw || effectiveRaws.isEmpty()) {
            null
        } else {
            val explicitRaw = settings.rawSize?.let { sel ->
                effectiveRaws.firstOrNull { it.width == sel.width && it.height == sel.height }
            }
            explicitRaw ?: if (activeAspect.isOpenGate) {
                if (useMaxRes) effectiveRaws.first() else (profile.rawSize ?: effectiveRaws.first())
            } else {
                val rawPairs = effectiveRaws.map { it.width to it.height }
                val ratioMatched = rawPairs.filter { (w, h) ->
                    val r = maxOf(w, h).toFloat() / minOf(w, h).coerceAtLeast(1)
                    abs(r - targetRatio) <= 0.05f
                }.maxByOrNull { it.first.toLong() * it.second.toLong() }
                if (ratioMatched != null && settings.captureFormat == CaptureFormat.RAW_DNG) {
                    effectiveRaws.firstOrNull { it.width == ratioMatched.first && it.height == ratioMatched.second }
                } else {
                    if (useMaxRes) effectiveRaws.first() else (profile.rawSize ?: effectiveRaws.first())
                }
            }
        }

        return ResolvedStreamPlan(
            aspectChoice = activeAspect,
            availableAspects = aspects,
            jpegChoicesForAspect = jpegChoices,
            jpegSize = chosenJpeg,
            previewSize = chosenPreview,
            rawSize = chosenRaw,
            analysisSize = chosenAnalysis
        )
    }

    private fun gcdInt(a: Int, b: Int): Int {
        var x = a.coerceAtLeast(1)
        var y = b.coerceAtLeast(1)
        while (y != 0) {
            val t = x % y
            x = y
            y = t
        }
        return x
    }
}
