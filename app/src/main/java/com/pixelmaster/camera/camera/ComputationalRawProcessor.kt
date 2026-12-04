package com.pixelmaster.camera.camera

import android.graphics.Bitmap
import android.graphics.Gainmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.os.Build
import com.pixelmaster.camera.model.CapturePipelineMode
import com.pixelmaster.camera.model.ColorGradingAdjustment
import com.pixelmaster.camera.model.MasterColorProfile
import com.pixelmaster.camera.model.RuntimeCameraProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class LensShadingGrid(
    val rows: Int,
    val cols: Int,
    /** Interleaved [rows * cols * 4]: channels R=0, Ge=1, Go=2, B=3. */
    val gains: FloatArray
) {
    fun sampleBilinear(x: Int, y: Int, width: Int, height: Int, channel: Int): Float {
        if (rows <= 0 || cols <= 0 || gains.size < rows * cols * 4) return 1f
        val u = if (width > 1) (x.toFloat() / (width - 1)) * (cols - 1) else 0f
        val v = if (height > 1) (y.toFloat() / (height - 1)) * (rows - 1) else 0f
        val c0 = u.toInt().coerceIn(0, cols - 1)
        val r0 = v.toInt().coerceIn(0, rows - 1)
        val c1 = (c0 + 1).coerceAtMost(cols - 1)
        val r1 = (r0 + 1).coerceAtMost(rows - 1)
        val fc = u - c0
        val fr = v - r0
        val g00 = gains[(r0 * cols + c0) * 4 + channel]
        val g10 = gains[(r0 * cols + c1) * 4 + channel]
        val g01 = gains[(r1 * cols + c0) * 4 + channel]
        val g11 = gains[(r1 * cols + c1) * 4 + channel]
        val top = g00 + (g10 - g00) * fc
        val bot = g01 + (g11 - g01) * fc
        return (top + (bot - top) * fr).coerceAtLeast(1f)
    }
}

data class CapturedRawFrame(
    val width: Int,
    val height: Int,
    val pixels: ShortArray,
    val dynamicBlackLevel: FloatArray,
    val whiteLevel: Int,
    val cfaPattern: Int,
    /** [R, Ge, Go, B] */
    val awbGains: FloatArray,
    /** Row-major 3x3 sensor RGB -> linear sRGB matrix */
    val colorMatrix: FloatArray,
    val exposureTimeNs: Long,
    val sensitivity: Int,
    val noiseScale: Float,
    val noiseOffset: Float,
    val lensShadingMap: LensShadingGrid? = null
)

data class ProcessedRawBuffer(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
    val gainW: Int,
    val gainH: Int,
    val gainBytes: ByteArray?,
    val maxHeadroom: Float,
    val referenceFrameIndex: Int
)

object ComputationalRawProcessor {

    const val CH_R = 0
    const val CH_G = 1
    const val CH_B = 2
    private const val GAINMAP_EPS = 0.015625f // 1/64
    private const val TILE_QUAD_SIZE = 32     // 64x64 Bayer pixels per local alignment tile
    private const val STRIP_ROWS = 128        // Must remain even for half-res Gainmap row ownership

    private val IDENTITY_CCM = floatArrayOf(
        1f, 0f, 0f,
        0f, 1f, 0f,
        0f, 0f, 1f
    )

    // 4096-entry sqrt-indexed linear [0..1] -> 8-bit sRGB [0..255] LUT for high shadow precision
    private val SRGB_SQRT_LUT = IntArray(4096) { idx ->
        val root = idx / 4095f
        val lin = root * root
        val srgb = if (lin <= 0.0031308f) {
            12.92f * lin
        } else {
            1.055f * lin.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f
        }
        (srgb * 255f).roundToInt().coerceIn(0, 255)
    }

    /**
     * Copies raw plane data from a Camera2 [Image] without modifying its underlying buffer position,
     * so base frames can still be handed intact to [android.hardware.camera2.DngCreator].
     */
    fun extractRawFrame(
        image: Image,
        result: TotalCaptureResult,
        characteristics: CameraCharacteristics,
        profile: RuntimeCameraProfile
    ): CapturedRawFrame {
        val w = image.width
        val h = image.height
        val plane = image.planes[0]
        val buf = plane.buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        buf.rewind()
        val rowStrideShorts = plane.rowStride / 2
        val pixels = ShortArray(w * h)
        val shortBuf = buf.asShortBuffer()
        if (rowStrideShorts == w) {
            shortBuf.get(pixels, 0, w * h)
        } else {
            for (y in 0 until h) {
                shortBuf.position(y * rowStrideShorts)
                shortBuf.get(pixels, y * w, w)
            }
        }

        val dynBl = result.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)
        val blackLevel = if (dynBl != null && dynBl.size >= 4) {
            dynBl.copyOf(4)
        } else {
            val pat = characteristics.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN)
            if (pat != null) {
                val arr = IntArray(4)
                pat.copyTo(arr, 0)
                FloatArray(4) { idx -> arr[idx].toFloat() }
            } else {
                floatArrayOf(64f, 64f, 64f, 64f)
            }
        }

        val gainsVec = result.get(CaptureResult.COLOR_CORRECTION_GAINS)
        val awbGains = if (gainsVec != null) {
            floatArrayOf(gainsVec.red, gainsVec.greenEven, gainsVec.greenOdd, gainsVec.blue)
        } else {
            floatArrayOf(1.8f, 1f, 1f, 1.8f)
        }

        val ccmObj = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)
        val colorMatrix = if (ccmObj != null) {
            FloatArray(9) { i -> ccmObj.getElement(i % 3, i / 3).toFloat() }
        } else {
            IDENTITY_CCM
        }

        val noisePairs = result.get(CaptureResult.SENSOR_NOISE_PROFILE)
        val noiseScale = noisePairs?.firstOrNull()?.first?.toFloat()?.coerceAtLeast(1e-6f) ?: 1.2e-4f
        val noiseOffset = noisePairs?.firstOrNull()?.second?.toFloat()?.coerceAtLeast(1e-7f) ?: 2e-6f

        val lsm = result.get(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP)?.let { map ->
            val rows = map.rowCount
            val cols = map.columnCount
            if (rows > 0 && cols > 0) {
                val arr = FloatArray(rows * cols * 4)
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val base = (r * cols + c) * 4
                        arr[base + 0] = map.getGainFactor(0, c, r)
                        arr[base + 1] = map.getGainFactor(1, c, r)
                        arr[base + 2] = map.getGainFactor(2, c, r)
                        arr[base + 3] = map.getGainFactor(3, c, r)
                    }
                }
                LensShadingGrid(rows, cols, arr)
            } else null
        }

        val sensorWhiteLevel = characteristics.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL)
            ?: profile.whiteLevel
        val sensorCfa = characteristics.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)
            ?: profile.colorFilterArrangement

        return CapturedRawFrame(
            width = w,
            height = h,
            pixels = pixels,
            dynamicBlackLevel = blackLevel,
            whiteLevel = sensorWhiteLevel.coerceAtLeast(255),
            cfaPattern = sensorCfa,
            awbGains = awbGains,
            colorMatrix = colorMatrix,
            exposureTimeNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 16_666_667L,
            sensitivity = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 100,
            noiseScale = noiseScale,
            noiseOffset = noiseOffset,
            lensShadingMap = lsm
        )
    }

    /**
     * Runs multi-frame Bayer alignment + merge/HDR fusion, Malvar-He-Cutler 5x5 demosaicing,
     * 3x3 CCM, filmic highlight compression, Master Mode grading, and optional API 34+ Gainmap.
     * Drops each non-reference input [CapturedRawFrame] pixel array immediately after merging
     * to constrain peak RAM usage on full-resolution mobile sensors.
     */
    suspend fun processBurstToBitmap(
        frames: MutableList<CapturedRawFrame?>,
        mode: CapturePipelineMode,
        colorProfile: MasterColorProfile,
        grading: ColorGradingAdjustment,
        rotDeg: Int,
        ultraHdrEnabled: Boolean
    ): Bitmap? {
        val validFrames = frames.filterNotNull()
        if (validFrames.isEmpty()) return null
        val ref = validFrames.first()
        val w = ref.width
        val h = ref.height
        val outW = if (rotDeg == 90 || rotDeg == 270) h else w
        val outH = if (rotDeg == 90 || rotDeg == 270) w else h

        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val bmpLock = Any()
        val wantGain = ultraHdrEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

        val resultMeta = processCore(
            frames = frames,
            mode = mode,
            colorProfile = colorProfile,
            grading = grading,
            rotDeg = rotDeg,
            computeGainmap = wantGain,
            onStrip = { yStart, count, strip ->
                synchronized(bmpLock) {
                    bmp.setPixels(strip, 0, outW, 0, yStart, outW, count)
                }
            }
        )

        if (wantGain && resultMeta.gainBytes != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val gainBmp = Bitmap.createBitmap(resultMeta.gainW, resultMeta.gainH, Bitmap.Config.ALPHA_8)
            gainBmp.copyPixelsFromBuffer(ByteBuffer.wrap(resultMeta.gainBytes))
            val headroom = resultMeta.maxHeadroom.coerceIn(1.25f, 4.5f)
            val gainmap = Gainmap(gainBmp).apply {
                setRatioMin(1f, 1f, 1f)
                setRatioMax(headroom, headroom, headroom)
                setGamma(1f, 1f, 1f)
                setEpsilonSdr(GAINMAP_EPS, GAINMAP_EPS, GAINMAP_EPS)
                setEpsilonHdr(GAINMAP_EPS, GAINMAP_EPS, GAINMAP_EPS)
                setDisplayRatioForFullHdr(headroom)
                setMinDisplayRatioForHdrTransition(1f)
            }
            bmp.setGainmap(gainmap)
        }
        return bmp
    }

    /**
     * Pure JVM-testable full computational RAW pipeline returning ARGB pixels + optional gainmap bytes.
     */
    suspend fun processBurstForTest(
        frames: MutableList<CapturedRawFrame?>,
        mode: CapturePipelineMode,
        colorProfile: MasterColorProfile = MasterColorProfile.PIXEL_NATURAL,
        grading: ColorGradingAdjustment = ColorGradingAdjustment(),
        rotDeg: Int = 0,
        computeGainmap: Boolean = false
    ): ProcessedRawBuffer {
        val valid = frames.filterNotNull()
        val ref = valid.first()
        val outW = if (rotDeg == 90 || rotDeg == 270) ref.height else ref.width
        val outH = if (rotDeg == 90 || rotDeg == 270) ref.width else ref.height
        val outPixels = IntArray(outW * outH)
        val meta = processCore(
            frames = frames,
            mode = mode,
            colorProfile = colorProfile,
            grading = grading,
            rotDeg = rotDeg,
            computeGainmap = computeGainmap,
            onStrip = { yStart, count, strip ->
                System.arraycopy(strip, 0, outPixels, yStart * outW, count * outW)
            }
        )
        return ProcessedRawBuffer(
            width = outW,
            height = outH,
            argbPixels = outPixels,
            gainW = meta.gainW,
            gainH = meta.gainH,
            gainBytes = meta.gainBytes,
            maxHeadroom = meta.maxHeadroom,
            referenceFrameIndex = meta.refIndex
        )
    }

    private data class CoreResult(
        val refIndex: Int,
        val gainW: Int,
        val gainH: Int,
        val gainBytes: ByteArray?,
        val maxHeadroom: Float
    )

    private suspend fun processCore(
        frames: MutableList<CapturedRawFrame?>,
        mode: CapturePipelineMode,
        colorProfile: MasterColorProfile,
        grading: ColorGradingAdjustment,
        rotDeg: Int,
        computeGainmap: Boolean,
        onStrip: (yStart: Int, count: Int, stripPixels: IntArray) -> Unit
    ): CoreResult = coroutineScope {
        val nonNullIndices = frames.indices.filter { frames[it] != null }
        val refIdx = when {
            nonNullIndices.size <= 1 -> nonNullIndices.first()
            mode == CapturePipelineMode.HDR_BRACKET -> selectMiddleExposureIndex(frames)
            else -> nonNullIndices.first()
        }
        val refFrame = frames[refIdx]!!
        val w = refFrame.width
        val h = refFrame.height
        val mergedBayer = mergeBayerFrames(frames, refIdx, mode)

        // Release raw frame buffers immediately once merged before rendering output
        for (i in frames.indices) {
            frames[i] = null
        }

        val outW = if (rotDeg == 90 || rotDeg == 270) h else w
        val outH = if (rotDeg == 90 || rotDeg == 270) w else h
        val gainW = (outW + 1) / 2
        val gainH = (outH + 1) / 2
        val gainRatios = if (computeGainmap) FloatArray(gainW * gainH) { 1f } else null

        val greenNorm = ((refFrame.awbGains[1] + refFrame.awbGains[2]) * 0.5f).coerceAtLeast(0.25f)
        val rGain = (refFrame.awbGains[0] / greenNorm).coerceIn(0.4f, 6.0f)
        val gGain = 1.0f
        val bGain = (refFrame.awbGains[3] / greenNorm).coerceIn(0.4f, 6.0f)
        val ccm = if (refFrame.colorMatrix.size >= 9) refFrame.colorMatrix else IDENTITY_CCM

        val hasGrade = !colorProfile.isNeutralWith(grading)
        val effectiveGrade = if (hasGrade) MasterColorMath.resolveGrade(colorProfile, grading) else null
        val halfOutW = outW * 0.5f
        val halfOutH = outH * 0.5f
        val invMaxR2 = 1f / (halfOutW * halfOutW + halfOutH * halfOutH).coerceAtLeast(1f)

        val stripJobs = (0 until outH step STRIP_ROWS).map { yStart ->
            async(Dispatchers.Default) {
                val count = min(STRIP_ROWS, outH - yStart)
                val strip = IntArray(count * outW)
                val demosaicOut = FloatArray(3)
                var localMaxRatio = 1.0f

                for (ly in 0 until count) {
                    val oy = yStart + ly
                    val rowOffset = ly * outW
                    val dy = oy - halfOutH
                    val dy2 = dy * dy
                    val canWriteGainY = computeGainmap && (oy and 1 == 0)
                    val gy = oy ushr 1

                    for (ox in 0 until outW) {
                        val sx: Int
                        val sy: Int
                        when (rotDeg) {
                            90 -> {
                                sx = oy
                                sy = h - 1 - ox
                            }
                            180 -> {
                                sx = w - 1 - ox
                                sy = h - 1 - oy
                            }
                            270 -> {
                                sx = w - 1 - oy
                                sy = ox
                            }
                            else -> {
                                sx = ox
                                sy = oy
                            }
                        }

                        malvarDemosaicPixel(mergedBayer, w, h, refFrame.cfaPattern, sx, sy, demosaicOut)
                        val rWb = max(0f, demosaicOut[0]) * rGain
                        val gWb = max(0f, demosaicOut[1]) * gGain
                        val bWb = max(0f, demosaicOut[2]) * bGain

                        val rHdr = max(0f, ccm[0] * rWb + ccm[1] * gWb + ccm[2] * bWb)
                        val gHdr = max(0f, ccm[3] * rWb + ccm[4] * gWb + ccm[5] * bWb)
                        val bHdr = max(0f, ccm[6] * rWb + ccm[7] * gWb + ccm[8] * bWb)

                        val rSdr = compressHdrHighlightToSdrLinear(rHdr)
                        val gSdr = compressHdrHighlightToSdrLinear(gHdr)
                        val bSdr = compressHdrHighlightToSdrLinear(bHdr)

                        if (canWriteGainY && (ox and 1 == 0) && gainRatios != null) {
                            val hdrPeak = max(rHdr, max(gHdr, bHdr))
                            val sdrPeak = max(rSdr, max(gSdr, bSdr))
                            val ratio = ((hdrPeak + GAINMAP_EPS) / (sdrPeak + GAINMAP_EPS)).coerceIn(1f, 8f)
                            gainRatios[gy * gainW + (ox ushr 1)] = ratio
                            if (ratio > localMaxRatio) localMaxRatio = ratio
                        }

                        if (effectiveGrade != null) {
                            val rN = linearToSrgbFloat(rSdr)
                            val gN = linearToSrgbFloat(gSdr)
                            val bN = linearToSrgbFloat(bSdr)
                            val dx = ox - halfOutW
                            val dist2 = (dx * dx + dy2) * invMaxR2
                            strip[rowOffset + ox] = MasterColorMath.gradeRgbNorm(rN, gN, bN, dist2, effectiveGrade)
                        } else {
                            val rB = linearToSrgbByte(rSdr)
                            val gB = linearToSrgbByte(gSdr)
                            val bB = linearToSrgbByte(bSdr)
                            strip[rowOffset + ox] = (-0x1000000) or (rB shl 16) or (gB shl 8) or bB
                        }
                    }
                }
                onStrip(yStart, count, strip)
                localMaxRatio
            }
        }

        val maxObserved = stripJobs.awaitAll().maxOrNull() ?: 1.0f
        val maxHeadroom = maxObserved.coerceIn(1.25f, 4.5f)
        val gainBytes = if (computeGainmap && gainRatios != null) {
            encodeGainmapBytes(gainRatios, maxHeadroom)
        } else null

        CoreResult(
            refIndex = refIdx,
            gainW = gainW,
            gainH = gainH,
            gainBytes = gainBytes,
            maxHeadroom = maxHeadroom
        )
    }

    /**
     * Aligns each frame in even integer Bayer steps (`2 * dx`, `2 * dy`) preserving CFA phase
     * and merges temporally (using `SENSOR_NOISE_PROFILE` weights) or across HDR exposures.
     */
    internal suspend fun mergeBayerFrames(
        frames: MutableList<CapturedRawFrame?>,
        refIndex: Int,
        mode: CapturePipelineMode
    ): FloatArray = coroutineScope {
        val ref = frames[refIndex]!!
        val w = ref.width
        val h = ref.height
        val count = w * h

        val refNorm = normalizeFrameToFloat(ref)
        val nonRefIndices = frames.indices.filter { it != refIndex && frames[it] != null }
        if (nonRefIndices.isEmpty()) {
            frames[refIndex] = null
            return@coroutineScope refNorm
        }

        val refExp = max(ref.exposureTimeNs.toDouble() * ref.sensitivity.toDouble(), 1.0)
        val accumNum = FloatArray(count)
        val accumDen = FloatArray(count)
        // Shortest-exposure fallback only needed for HDR pixels saturated in all frames
        val refShortest = if (mode == CapturePipelineMode.HDR_BRACKET) FloatArray(count) else null
        var minExpSeen = refExp

        // Populate initial reference weights & normalized fallback
        val rowJobsInit = (0 until h step STRIP_ROWS).map { yStart ->
            async(Dispatchers.Default) {
                val endY = min(h, yStart + STRIP_ROWS)
                for (y in yStart until endY) {
                    val base = y * w
                    for (x in 0 until w) {
                        val idx = base + x
                        val v0 = refNorm[idx]
                        refShortest?.set(idx, v0)
                        val sigma2 = (ref.noiseScale * max(v0, 0f) + ref.noiseOffset).coerceAtLeast(1e-6f)
                        val hlW = if (mode == CapturePipelineMode.HDR_BRACKET) highlightConfidenceWeight(v0) else 1f
                        val w0 = (hlW / sigma2).coerceIn(0f, 1e9f)
                        accumNum[idx] = v0 * w0
                        accumDen[idx] = w0
                    }
                }
            }
        }
        rowJobsInit.awaitAll()

        val qw = w / 2
        val qh = h / 2
        val refQuads = extractQuadLuma(refNorm, w, h)
        // Reference raw ShortArray is no longer needed once refNorm is populated
        frames[refIndex] = null

        for (idx in nonRefIndices) {
            val alt = frames[idx] ?: continue
            frames[idx] = null
            if (alt.width != w || alt.height != h) continue

            val altExp = max(alt.exposureTimeNs.toDouble() * alt.sensitivity.toDouble(), 1.0)
            val expRatio = (refExp / altExp).toFloat().coerceIn(0.05f, 20.0f)
            val altNorm = normalizeFrameToFloat(alt)
            val altQuads = extractQuadLuma(altNorm, w, h)

            val (gx, gy) = estimateGlobalQuadShift(refQuads, altQuads, qw, qh, expRatio)
            val tilesX = ((qw + TILE_QUAD_SIZE - 1) / TILE_QUAD_SIZE).coerceAtLeast(1)
            val tilesY = ((qh + TILE_QUAD_SIZE - 1) / TILE_QUAD_SIZE).coerceAtLeast(1)
            val tileDx = IntArray(tilesX * tilesY)
            val tileDy = IntArray(tilesX * tilesY)
            refineLocalTileShifts(
                refQuads = refQuads,
                altQuads = altQuads,
                qw = qw,
                qh = qh,
                gx = gx,
                gy = gy,
                expRatio = expRatio,
                tilesX = tilesX,
                tilesY = tilesY,
                outDx = tileDx,
                outDy = tileDy
            )

            val trackShortest = altExp < minExpSeen
            if (trackShortest) minExpSeen = altExp

            val mergeJobs = (0 until h step STRIP_ROWS).map { yStart ->
                async(Dispatchers.Default) {
                    val endY = min(h, yStart + STRIP_ROWS)
                    for (y in yStart until endY) {
                        val qy = (y ushr 1).coerceIn(0, qh - 1)
                        val ty = (qy / TILE_QUAD_SIZE).coerceIn(0, tilesY - 1)
                        val rowBase = y * w
                        for (x in 0 until w) {
                            val qx = (x ushr 1).coerceIn(0, qw - 1)
                            val tIdx = ty * tilesX + (qx / TILE_QUAD_SIZE).coerceIn(0, tilesX - 1)
                            val dxQuad = tileDx[tIdx]
                            val dyQuad = tileDy[tIdx]
                            val sx = x + (dxQuad shl 1)
                            val sy = y + (dyQuad shl 1)
                            if (sx !in 0 until w || sy !in 0 until h) continue

                            val pIdx = rowBase + x
                            val v0Raw = refNorm[pIdx]
                            val vAltRaw = altNorm[sy * w + sx]
                            val vAltLin = vAltRaw * expRatio
                            if (trackShortest && refShortest != null && vAltLin > refShortest[pIdx]) {
                                refShortest[pIdx] = vAltLin
                            }

                            val sqx = (qx + dxQuad).coerceIn(0, qw - 1)
                            val sqy = (qy + dyQuad).coerceIn(0, qh - 1)
                            val qRef = refQuads[qy * qw + qx]
                            val qAltLin = altQuads[sqy * qw + sqx] * expRatio

                            val sigma2Ref = (ref.noiseScale * max(v0Raw, 0f) + ref.noiseOffset).coerceAtLeast(1e-6f)
                            val sigma2Alt = (alt.noiseScale * max(vAltRaw, 0f) + alt.noiseOffset).coerceAtLeast(1e-6f) *
                                (expRatio * expRatio)

                            val wMotion: Float
                            if (mode == CapturePipelineMode.HDR_BRACKET) {
                                val hlAltW = highlightConfidenceWeight(vAltRaw)
                                if (hlAltW <= 0f) {
                                    wMotion = 0f
                                } else if (v0Raw >= 0.88f && expRatio > 1.2f) {
                                    // 0 EV clipped highlight recovery from -2 EV frame: accept unless dark moving occluder
                                    wMotion = if (vAltLin >= 0.72f) hlAltW else 0f
                                } else if (vAltRaw <= 0.015f && expRatio < 0.85f) {
                                    // Deep shadow from +2 EV: allow clean merge within relaxed shadow sigma
                                    val diff = vAltLin - v0Raw
                                    wMotion = hlAltW * exp(-(diff * diff) / (12f * sigma2Ref)).coerceIn(0f, 1f)
                                } else {
                                    val qDiff = qAltLin - qRef
                                    val tol2 = 6f * (sigma2Ref + sigma2Alt)
                                    wMotion = if (qDiff * qDiff > tol2 * 3f) 0f
                                    else hlAltW * exp(-(qDiff * qDiff) / tol2)
                                }
                            } else {
                                val diffVar = (sigma2Ref + sigma2Alt).coerceAtLeast(1e-6f)
                                val qDiff = qAltLin - qRef
                                val pixDiff = vAltLin - v0Raw
                                val quadVar = diffVar * 0.25f
                                wMotion = if (qDiff * qDiff > 16f * quadVar) {
                                    0f
                                } else {
                                    exp(-(pixDiff * pixDiff) / (4f * diffVar))
                                }
                            }

                            if (wMotion > 1e-4f) {
                                val wAlt = (wMotion / sigma2Alt).coerceIn(0f, 1e9f)
                                accumNum[pIdx] += vAltLin * wAlt
                                accumDen[pIdx] += wAlt
                            }
                        }
                    }
                }
            }
            mergeJobs.awaitAll()
        }

        val divJobs = (0 until h step STRIP_ROWS).map { yStart ->
            async(Dispatchers.Default) {
                val endY = min(h, yStart + STRIP_ROWS)
                for (y in yStart until endY) {
                    val base = y * w
                    for (x in 0 until w) {
                        val i = base + x
                        val den = accumDen[i]
                        accumNum[i] = if (den > 1e-6f) accumNum[i] / den else (refShortest?.get(i) ?: refNorm[i])
                    }
                }
            }
        }
        divJobs.awaitAll()
        accumNum
    }

    internal suspend fun normalizeFrameToFloat(frame: CapturedRawFrame): FloatArray = coroutineScope {
        val w = frame.width
        val h = frame.height
        val out = FloatArray(w * h)
        val shading = frame.lensShadingMap
        val cfa = frame.cfaPattern
        val wl = frame.whiteLevel.toFloat()
        val bl0 = frame.dynamicBlackLevel.getOrElse(0) { 64f }
        val bl1 = frame.dynamicBlackLevel.getOrElse(1) { 64f }
        val bl2 = frame.dynamicBlackLevel.getOrElse(2) { 64f }
        val bl3 = frame.dynamicBlackLevel.getOrElse(3) { 64f }
        val inv0 = 1f / (wl - bl0).coerceAtLeast(1f)
        val inv1 = 1f / (wl - bl1).coerceAtLeast(1f)
        val inv2 = 1f / (wl - bl2).coerceAtLeast(1f)
        val inv3 = 1f / (wl - bl3).coerceAtLeast(1f)

        val jobs = (0 until h step STRIP_ROWS).map { yStart ->
            async(Dispatchers.Default) {
                val endY = min(h, yStart + STRIP_ROWS)
                for (y in yStart until endY) {
                    val evenY = (y and 1) == 0
                    val rowBase = y * w
                    for (x in 0 until w) {
                        val evenX = (x and 1) == 0
                        val quad = ((y and 1) shl 1) or (x and 1)
                        val bl = when (quad) {
                            0 -> bl0
                            1 -> bl1
                            2 -> bl2
                            else -> bl3
                        }
                        val inv = when (quad) {
                            0 -> inv0
                            1 -> inv1
                            2 -> inv2
                            else -> inv3
                        }
                        val rawVal = frame.pixels[rowBase + x].toInt() and 0xFFFF
                        var norm = (rawVal - bl) * inv
                        if (norm < 0f) norm = 0f
                        if (shading != null) {
                            val shCh = cfaShadingChannel(cfa, evenX, evenY)
                            norm *= shading.sampleBilinear(x, y, w, h, shCh)
                        }
                        out[rowBase + x] = norm
                    }
                }
            }
        }
        jobs.awaitAll()
        out
    }

    internal fun extractQuadLuma(normBayer: FloatArray, width: Int, height: Int): FloatArray {
        val qw = width / 2
        val qh = height / 2
        val quads = FloatArray(qw * qh)
        for (qy in 0 until qh) {
            val y0 = qy shl 1
            val r0 = y0 * width
            val r1 = (y0 + 1) * width
            val qBase = qy * qw
            for (qx in 0 until qw) {
                val x0 = qx shl 1
                quads[qBase + qx] = 0.25f * (
                    normBayer[r0 + x0] + normBayer[r0 + x0 + 1] +
                        normBayer[r1 + x0] + normBayer[r1 + x0 + 1]
                    )
            }
        }
        return quads
    }

    internal fun estimateGlobalQuadShift(
        refQuads: FloatArray,
        altQuads: FloatArray,
        qw: Int,
        qh: Int,
        expRatio: Float
    ): Pair<Int, Int> {
        if (qw < 32 || qh < 32) return 0 to 0
        val marginX = qw / 6
        val marginY = qh / 6
        val xStart = marginX
        val xEnd = qw - marginX
        val yStart = marginY
        val yEnd = qh - marginY
        val maxRange = 20

        var bestDx = 0
        var bestDy = 0
        var bestCost = quadSad(refQuads, altQuads, qw, qh, xStart, xEnd, yStart, yEnd, 0, 0, step = 4, expRatio)
        if (bestCost == Float.MAX_VALUE) return 0 to 0

        // Coarse search step 4 over subsampled interior grid with tiny zero-shift tie-breaker
        for (dy in -maxRange..maxRange step 4) {
            for (dx in -maxRange..maxRange step 4) {
                val sad = quadSad(refQuads, altQuads, qw, qh, xStart, xEnd, yStart, yEnd, dx, dy, step = 4, expRatio)
                if (sad < Float.MAX_VALUE) {
                    val cost = sad + 1e-6f * (dx * dx + dy * dy)
                    if (cost < bestCost) {
                        bestCost = cost
                        bestDx = dx
                        bestDy = dy
                    }
                }
            }
        }

        // Fine search step 1 around best coarse offset
        val fineCenterX = bestDx
        val fineCenterY = bestDy
        bestCost = quadSad(refQuads, altQuads, qw, qh, xStart, xEnd, yStart, yEnd, fineCenterX, fineCenterY, step = 3, expRatio) +
            1e-6f * (fineCenterX * fineCenterX + fineCenterY * fineCenterY)
        for (dy in (fineCenterY - 3)..(fineCenterY + 3)) {
            for (dx in (fineCenterX - 3)..(fineCenterX + 3)) {
                val sad = quadSad(refQuads, altQuads, qw, qh, xStart, xEnd, yStart, yEnd, dx, dy, step = 3, expRatio)
                if (sad < Float.MAX_VALUE) {
                    val cost = sad + 1e-6f * (dx * dx + dy * dy)
                    if (cost < bestCost) {
                        bestCost = cost
                        bestDx = dx
                        bestDy = dy
                    }
                }
            }
        }
        return bestDx to bestDy
    }

    private fun refineLocalTileShifts(
        refQuads: FloatArray,
        altQuads: FloatArray,
        qw: Int,
        qh: Int,
        gx: Int,
        gy: Int,
        expRatio: Float,
        tilesX: Int,
        tilesY: Int,
        outDx: IntArray,
        outDy: IntArray
    ) {
        for (ty in 0 until tilesY) {
            val yStart = (ty * TILE_QUAD_SIZE).coerceIn(8, (qh - 9).coerceAtLeast(8))
            val yEnd = ((ty + 1) * TILE_QUAD_SIZE).coerceIn(yStart + 1, (qh - 8).coerceAtLeast(yStart + 1))
            for (tx in 0 until tilesX) {
                val xStart = (tx * TILE_QUAD_SIZE).coerceIn(8, (qw - 9).coerceAtLeast(8))
                val xEnd = ((tx + 1) * TILE_QUAD_SIZE).coerceIn(xStart + 1, (qw - 8).coerceAtLeast(xStart + 1))
                var bestDx = gx
                var bestDy = gy
                var bestCost = quadSad(refQuads, altQuads, qw, qh, xStart, xEnd, yStart, yEnd, gx, gy, step = 2, expRatio)
                if (bestCost < Float.MAX_VALUE) {
                    for (ody in -4..4 step 2) {
                        for (odx in -4..4 step 2) {
                            if (odx == 0 && ody == 0) continue
                            val dx = gx + odx
                            val dy = gy + ody
                            val sad = quadSad(refQuads, altQuads, qw, qh, xStart, xEnd, yStart, yEnd, dx, dy, step = 2, expRatio)
                            if (sad < Float.MAX_VALUE) {
                                val c = sad + 1e-6f * (odx * odx + ody * ody)
                                if (c < bestCost) {
                                    bestCost = c
                                    bestDx = dx
                                    bestDy = dy
                                }
                            }
                        }
                    }
                    val cdx = bestDx
                    val cdy = bestDy
                    for (ody in -1..1) {
                        for (odx in -1..1) {
                            if (odx == 0 && ody == 0) continue
                            val dx = cdx + odx
                            val dy = cdy + ody
                            val sad = quadSad(refQuads, altQuads, qw, qh, xStart, xEnd, yStart, yEnd, dx, dy, step = 2, expRatio)
                            if (sad < Float.MAX_VALUE) {
                                val c = sad + 1e-6f * ((dx - gx) * (dx - gx) + (dy - gy) * (dy - gy))
                                if (c < bestCost) {
                                    bestCost = c
                                    bestDx = dx
                                    bestDy = dy
                                }
                            }
                        }
                    }
                }
                val idx = ty * tilesX + tx
                outDx[idx] = bestDx
                outDy[idx] = bestDy
            }
        }
    }

    private fun quadSad(
        refQuads: FloatArray,
        altQuads: FloatArray,
        qw: Int,
        qh: Int,
        xStart: Int,
        xEnd: Int,
        yStart: Int,
        yEnd: Int,
        dx: Int,
        dy: Int,
        step: Int,
        expRatio: Float
    ): Float {
        var sum = 0f
        var samples = 0
        var y = yStart
        while (y < yEnd) {
            val ay = y + dy
            if (ay in 0 until qh) {
                val refRow = y * qw
                val altRow = ay * qw
                var x = xStart
                while (x < xEnd) {
                    val ax = x + dx
                    if (ax in 0 until qw) {
                        val r = refQuads[refRow + x]
                        val aRaw = altQuads[altRow + ax]
                        // Ignore pixels saturated in either exposure during HDR matching
                        if (r < 0.92f && aRaw < 0.92f) {
                            sum += abs(r - aRaw * expRatio)
                            samples++
                        }
                    }
                    x += step
                }
            }
            y += step
        }
        return if (samples > 0) sum / samples else Float.MAX_VALUE
    }

    internal fun selectSharpestFrameIndex(frames: List<CapturedRawFrame?>): Int {
        var bestIdx = frames.indexOfFirst { it != null }.coerceAtLeast(0)
        var bestScore = -1.0
        for (i in frames.indices) {
            val f = frames[i] ?: continue
            val w = f.width
            val h = f.height
            val cx0 = (w / 4).coerceAtLeast(2)
            val cx1 = (w * 3 / 4).coerceAtMost(w - 3)
            val cy0 = (h / 4).coerceAtLeast(2)
            val cy1 = (h * 3 / 4).coerceAtMost(h - 3)
            var energy = 0.0
            var y = cy0
            while (y < cy1) {
                val row = y * w
                var x = cx0
                while (x < cx1) {
                    val c = f.pixels[row + x].toInt() and 0xFFFF
                    val r = f.pixels[row + x + 2].toInt() and 0xFFFF
                    val b = f.pixels[(y + 2) * w + x].toInt() and 0xFFFF
                    energy += abs(r - c) + abs(b - c)
                    x += 6
                }
                y += 6
            }
            if (energy > bestScore) {
                bestScore = energy
                bestIdx = i
            }
        }
        return bestIdx
    }

    internal fun selectMiddleExposureIndex(frames: List<CapturedRawFrame?>): Int {
        val ranked = frames.mapIndexedNotNull { index, f ->
            f?.let { index to (it.exposureTimeNs.toDouble() * it.sensitivity.toDouble()) }
        }.sortedBy { it.second }
        if (ranked.isEmpty()) return 0
        return ranked[ranked.size / 2].first
    }

    /**
     * Malvar-He-Cutler (ICASSP 2004) 5x5 linear edge-directed Bayer demosaicing.
     * Supports RGGB(0), GRBG(1), GBRG(2), BGGR(3) uniformly.
     */
    internal fun malvarDemosaicPixel(
        bayer: FloatArray,
        w: Int,
        h: Int,
        cfa: Int,
        x: Int,
        y: Int,
        outRgb: FloatArray
    ) {
        fun at(px: Int, py: Int): Float {
            val cx = if (px < 0) 0 else if (px >= w) w - 1 else px
            val cy = if (py < 0) 0 else if (py >= h) h - 1 else py
            return bayer[cy * w + cx]
        }

        val c = at(x, y)
        val color = cfaColorAt(cfa, x, y)
        val xm1 = at(x - 1, y)
        val xp1 = at(x + 1, y)
        val ym1 = at(x, y - 1)
        val yp1 = at(x, y + 1)
        val xm2 = at(x - 2, y)
        val xp2 = at(x + 2, y)
        val ym2 = at(x, y - 2)
        val yp2 = at(x, y + 2)

        if (color == CH_G) {
            val ul = at(x - 1, y - 1)
            val ur = at(x + 1, y - 1)
            val dl = at(x - 1, y + 1)
            val dr = at(x + 1, y + 1)
            val diagSum = ul + ur + dl + dr

            // At Green: horizontal neighbors belong to same chroma (R or B), vertical to the other
            val hVal = (5f * c + 4f * (xm1 + xp1) - (xm2 + xp2 + diagSum) + 0.5f * (ym2 + yp2)) * 0.125f
            val vVal = (5f * c + 4f * (ym1 + yp1) - (ym2 + yp2 + diagSum) + 0.5f * (xm2 + xp2)) * 0.125f
            val horizColor = cfaColorAt(cfa, x - 1, y)
            outRgb[1] = c
            if (horizColor == CH_R) {
                outRgb[0] = hVal
                outRgb[2] = vVal
            } else {
                outRgb[0] = vVal
                outRgb[2] = hVal
            }
        } else {
            val ul = at(x - 1, y - 1)
            val ur = at(x + 1, y - 1)
            val dl = at(x - 1, y + 1)
            val dr = at(x + 1, y + 1)
            val gAtSame = (4f * c + 2f * (xm1 + xp1 + ym1 + yp1) - (xm2 + xp2 + ym2 + yp2)) * 0.125f
            val oppAtSame = (6f * c + 2f * (ul + ur + dl + dr) - 1.5f * (xm2 + xp2 + ym2 + yp2)) * 0.125f
            outRgb[1] = gAtSame
            if (color == CH_R) {
                outRgb[0] = c
                outRgb[2] = oppAtSame
            } else {
                outRgb[0] = oppAtSame
                outRgb[2] = c
            }
        }
    }

    internal fun cfaColorAt(cfa: Int, x: Int, y: Int): Int {
        val quad = ((y and 1) shl 1) or (x and 1)
        return when (cfa) {
            CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB -> when (quad) {
                0 -> CH_R; 3 -> CH_B; else -> CH_G
            }
            CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG -> when (quad) {
                1 -> CH_R; 2 -> CH_B; else -> CH_G
            }
            CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG -> when (quad) {
                2 -> CH_R; 1 -> CH_B; else -> CH_G
            }
            else -> when (quad) { // BGGR
                3 -> CH_R; 0 -> CH_B; else -> CH_G
            }
        }
    }

    private fun cfaShadingChannel(cfa: Int, evenX: Boolean, evenY: Boolean): Int {
        val color = cfaColorAt(cfa, if (evenX) 0 else 1, if (evenY) 0 else 1)
        return when (color) {
            CH_R -> 0
            CH_B -> 3
            else -> if (evenY) 1 else 2
        }
    }

    /** C1-continuous soft highlight knee mapping [0..+inf) -> [0..1), exact identity below 0.50. */
    internal fun compressHdrHighlightToSdrLinear(x: Float): Float {
        if (x <= 0f) return 0f
        val knee = 0.50f
        if (x <= knee) return x
        val d = x - knee
        return knee + (1f - knee) * (d / (d + (1f - knee)))
    }

    internal fun highlightConfidenceWeight(vRawNorm: Float): Float {
        if (vRawNorm >= 0.94f) return 0f
        if (vRawNorm <= 0.80f) return 1f
        return ((0.94f - vRawNorm) / 0.14f).coerceIn(0f, 1f)
    }

    internal fun linearToSrgbByte(lin: Float): Int {
        if (lin <= 0f) return 0
        if (lin >= 1f) return 255
        val idx = (sqrt(lin) * 4095f).toInt().coerceIn(0, 4095)
        return SRGB_SQRT_LUT[idx]
    }

    private fun linearToSrgbFloat(lin: Float): Float = linearToSrgbByte(lin) / 255f

    internal fun encodeGainmapBytes(ratios: FloatArray, maxHeadroom: Float): ByteArray {
        val logMax = ln(maxHeadroom.coerceAtLeast(1.01f))
        return ByteArray(ratios.size) { i ->
            val r = ratios[i].coerceIn(1f, maxHeadroom)
            val norm = (ln(r) / logMax).coerceIn(0f, 1f)
            (norm * 255f).roundToInt().coerceIn(0, 255).toByte()
        }
    }
}
