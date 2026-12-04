package com.pixelmaster.camera.camera

import com.pixelmaster.camera.model.CapturePipelineMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.sqrt

class ComputationalRawProcessorTest {

    private fun makeTestFrame(
        w: Int,
        h: Int,
        cfa: Int,
        expNs: Long = 10_000_000L,
        iso: Int = 100,
        blackLevel: Float = 64f,
        whiteLevel: Int = 1023,
        lsm: LensShadingGrid? = null,
        pixelFn: (x: Int, y: Int, color: Int) -> Int
    ): CapturedRawFrame {
        val pixels = ShortArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val color = ComputationalRawProcessor.cfaColorAt(cfa, x, y)
                val v = pixelFn(x, y, color).coerceIn(0, whiteLevel)
                pixels[y * w + x] = v.toShort()
            }
        }
        return CapturedRawFrame(
            width = w,
            height = h,
            pixels = pixels,
            dynamicBlackLevel = floatArrayOf(blackLevel, blackLevel, blackLevel, blackLevel),
            whiteLevel = whiteLevel,
            cfaPattern = cfa,
            awbGains = floatArrayOf(1f, 1f, 1f, 1f),
            colorMatrix = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
            exposureTimeNs = expNs,
            sensitivity = iso,
            noiseScale = 1.5e-4f,
            noiseOffset = 4.4e-4f, // calibrated to sigma = 20 DN / 959
            lensShadingMap = lsm
        )
    }

    @Test
    fun malvarDemosaic_recoversNeutralGrayAndPureColorsAcrossAllCfas() {
        val w = 32
        val h = 32
        val rgb = FloatArray(3)
        for (cfa in 0..3) {
            // Flat neutral gray field (0.4f) must reconstruct exact 0.4 across R, G, B
            val flat = FloatArray(w * h) { 0.4f }
            ComputationalRawProcessor.malvarDemosaicPixel(flat, w, h, cfa, 15, 16, rgb)
            assertEquals(0.4f, rgb[0], 1e-4f)
            assertEquals(0.4f, rgb[1], 1e-4f)
            assertEquals(0.4f, rgb[2], 1e-4f)

            // Pure red region (R=0.8, G=0.1, B=0.1) must reconstruct high Red vs Green/Blue
            val redBayer = FloatArray(w * h) { idx ->
                val x = idx % w
                val y = idx / w
                when (ComputationalRawProcessor.cfaColorAt(cfa, x, y)) {
                    ComputationalRawProcessor.CH_R -> 0.8f
                    else -> 0.1f
                }
            }
            ComputationalRawProcessor.malvarDemosaicPixel(redBayer, w, h, cfa, 16, 16, rgb)
            assertEquals(0.8f, rgb[0], 0.02f)
            assertEquals(0.1f, rgb[1], 0.02f)
            assertEquals(0.1f, rgb[2], 0.02f)
        }
    }

    @Test
    fun rawStack_alignsEvenShiftedFramesReducesNoiseAndRejectsMovingObject() = runTest {
        val w = 96
        val h = 96
        val rng = Random(42L)
        val shifts = listOf(0 to 0, 4 to 0, -2 to 4, 2 to -2) // Bayer even steps

        fun basePattern(x: Int, y: Int): Double {
            val grad = 0.25 + 0.35 * (x.toDouble() / w)
            val wave = if (((x / 8) + (y / 8)) % 2 == 0) 0.12 else 0.0
            return grad + wave
        }

        val frames = shifts.mapIndexed { frameIdx, (sx, sy) ->
            makeTestFrame(w, h, cfa = 1) { x, y, _ ->
                // Sample texture shifted in quad/even coordinates to simulate handshake
                val srcX = (x - sx).coerceIn(0, w - 1)
                val srcY = (y - sy).coerceIn(0, h - 1)
                var lin = basePattern(srcX, srcY)
                // Inject fast moving bright square ONLY in frame 2 (must be ghost-rejected)
                if (frameIdx == 2 && x in 40..55 && y in 40..55) {
                    lin = 0.92
                }
                val dn = 64.0 + lin * (1023.0 - 64.0) + rng.nextGaussian() * 20.0
                dn.toInt()
            }
        }

        val cleanFrame = makeTestFrame(w, h, cfa = 1) { x, y, _ ->
            (64.0 + basePattern(x, y) * (1023.0 - 64.0)).toInt()
        }
        val cleanOut = ComputationalRawProcessor.processBurstForTest(
            frames = mutableListOf(cleanFrame),
            mode = CapturePipelineMode.SINGLE
        )
        val singleOut = ComputationalRawProcessor.processBurstForTest(
            frames = mutableListOf(frames[0]),
            mode = CapturePipelineMode.SINGLE
        )
        val stackedOut = ComputationalRawProcessor.processBurstForTest(
            frames = frames.toMutableList(),
            mode = CapturePipelineMode.RAW_STACK
        )

        // Compare RMSE against noiseless ground truth across textured gradient + checkerboard steps
        var singleErrSum = 0.0
        var stackErrSum = 0.0
        var n = 0
        for (y in 16..34) {
            for (x in 16..76) {
                val c = (cleanOut.argbPixels[y * w + x] ushr 8) and 0xFF
                val p0 = (singleOut.argbPixels[y * w + x] ushr 8) and 0xFF
                val s0 = (stackedOut.argbPixels[y * w + x] ushr 8) and 0xFF
                val dSingle = (p0 - c).toDouble()
                val dStack = (s0 - c).toDouble()
                singleErrSum += dSingle * dSingle
                stackErrSum += dStack * dStack
                n++
            }
        }
        val singleRmse = sqrt(singleErrSum / n)
        val stackRmse = sqrt(stackErrSum / n)
        assertTrue("Expected stacked RMSE ($stackRmse) < 0.72 * single RMSE ($singleRmse)", stackRmse < singleRmse * 0.72)

        // Ensure moving bright object (frame 2) did NOT ghost into the output at (48, 48)
        val ghostCenterClean = (cleanOut.argbPixels[48 * w + 48] ushr 8) and 0xFF
        val ghostCenterStack = (stackedOut.argbPixels[48 * w + 48] ushr 8) and 0xFF
        assertTrue(
            "Expected moving square rejected cleanly (clean=$ghostCenterClean, stack=$ghostCenterStack)",
            kotlin.math.abs(ghostCenterStack - ghostCenterClean) < 16
        )
    }

    @Test
    fun hdrBracket_recoversClippedHighlightsViaMinus2EvAndEncodesGainmap() = runTest {
        val w = 64
        val h = 64

        // Scene radiance:
        //   x in 0..20  -> deep shadow (0.04)
        //   x in 21..42 -> clipped moderate highlight (1.30, saturated in 0 EV & +2 EV)
        //   x in 43..63 -> brighter highlight (3.20, saturated in 0 EV & +2 EV, distinct in -2 EV)
        fun sceneVal(x: Int): Double = when {
            x < 21 -> 0.04
            x < 43 -> 1.30
            else -> 3.20
        }

        // Order: [-2 EV (2.5ms), 0 EV (10ms), +2 EV (40ms)]
        val minus2 = makeTestFrame(w, h, cfa = 1, expNs = 2_500_000L, iso = 100) { x, _, _ ->
            (64.0 + sceneVal(x) * 0.25 * (1023.0 - 64.0)).toInt()
        }
        val zeroEv = makeTestFrame(w, h, cfa = 1, expNs = 10_000_000L, iso = 100) { x, _, _ ->
            (64.0 + sceneVal(x) * 1.00 * (1023.0 - 64.0)).toInt()
        }
        val plus2 = makeTestFrame(w, h, cfa = 1, expNs = 40_000_000L, iso = 100) { x, _, _ ->
            (64.0 + sceneVal(x) * 4.00 * (1023.0 - 64.0)).toInt()
        }

        val result = ComputationalRawProcessor.processBurstForTest(
            frames = mutableListOf(minus2, zeroEv, plus2),
            mode = CapturePipelineMode.HDR_BRACKET,
            computeGainmap = true
        )

        val lumaShadow = (result.argbPixels[32 * w + 10] ushr 8) and 0xFF
        val lumaHlMid = (result.argbPixels[32 * w + 32] ushr 8) and 0xFF
        val lumaHlBright = (result.argbPixels[32 * w + 54] ushr 8) and 0xFF

        assertTrue("Shadow ($lumaShadow) < highlight ($lumaHlMid)", lumaShadow < lumaHlMid)
        assertTrue(
            "Both regions clip in 0 EV, so recovered 3.20 highlight ($lumaHlBright) must exceed 1.30 ($lumaHlMid)",
            lumaHlBright > lumaHlMid
        )

        val gainBytes = result.gainBytes
        assertNotNull(gainBytes)
        val gw = result.gainW
        val gy = 32 / 2
        val gmShadow = gainBytes!![gy * gw + (10 / 2)].toInt() and 0xFF
        val gmBright = gainBytes[gy * gw + (54 / 2)].toInt() and 0xFF
        assertEquals(0, gmShadow)
        assertTrue("Expected bright HDR region Gainmap ($gmBright) well above 150", gmBright > 150)
        assertTrue("Expected maxHeadroom > 2.0, got ${result.maxHeadroom}", result.maxHeadroom > 2.0f)
    }

    @Test
    fun lensShadingAndRotation_boostsCornersAndRotates90CwCleanly() = runTest {
        val w = 32
        val h = 24
        // Grid with center gain 1.0 and corner gain 2.0
        val gains = FloatArray(3 * 3 * 4) { idx ->
            val cell = idx / 4
            val r = cell / 3
            val c = cell % 3
            if (r == 1 && c == 1) 1.0f else 2.0f
        }
        val lsm = LensShadingGrid(rows = 3, cols = 3, gains = gains)
        val frame = makeTestFrame(w, h, cfa = 1, lsm = lsm) { x, y, _ ->
            // Place a bright 4x4 marker at top-left sensor (0..3, 0..3)
            val norm = if (x < 4 && y < 4) 0.4 else 0.15
            (64.0 + norm * (1023.0 - 64.0)).toInt()
        }

        val out = ComputationalRawProcessor.processBurstForTest(
            frames = mutableListOf(frame),
            mode = CapturePipelineMode.SINGLE,
            rotDeg = 90
        )

        assertEquals(h, out.width)
        assertEquals(w, out.height)
        // Sensor (0, 0) rotated 90 deg CW lands at (outW - 1, 0) = (23, 0)
        val markerPixel = (out.argbPixels[0 * out.width + (out.width - 2)] ushr 8) and 0xFF
        val cornerRegular = (out.argbPixels[(out.height - 2) * out.width + (out.width - 2)] ushr 8) and 0xFF
        val centerPixel = (out.argbPixels[(out.height / 2) * out.width + (out.width / 2)] ushr 8) and 0xFF
        assertTrue("Top-right rotated marker ($markerPixel) > center ($centerPixel)", markerPixel > centerPixel + 50)
        assertTrue("Lens shading 2x corner ($cornerRegular) > 1x center ($centerPixel)", cornerRegular > centerPixel + 30)
    }
}
