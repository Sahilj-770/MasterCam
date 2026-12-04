package com.pixelmaster.camera.camera

import com.pixelmaster.camera.model.ColorGradingAdjustment
import com.pixelmaster.camera.model.MasterColorProfile
import com.pixelmaster.camera.model.SensorColorCalibration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterColorMathTest {

    @Test
    fun buildIsoStops_clampsToHardwareRangeAndIncludesEndpoints() {
        val stops = MasterColorMath.buildIsoStops(55, 3200)
        assertEquals(55, stops.first())
        assertEquals(3200, stops.last())
        assertTrue(100 in stops)
        assertTrue(1600 in stops)
        assertFalse(50 in stops)
    }

    @Test
    fun buildShutterStops_clampsAndFormatsCleanly() {
        val stops = MasterColorMath.buildShutterStopsNs(200_000L, 4_000_000_000L)
        assertEquals(200_000L, stops.first())
        assertEquals(4_000_000_000L, stops.last())
        assertEquals("Auto", MasterColorMath.formatShutterShort(null))
        assertEquals("1/1000s", MasterColorMath.formatShutterShort(1_000_000L))
        assertEquals("2s", MasterColorMath.formatShutterShort(2_000_000_000L))
    }

    @Test
    fun kelvinToRggbGains_adjustsBlueAndRedChannelsCorrectly() {
        val warm = MasterColorMath.kelvinToRggbGains(2600)
        val cool = MasterColorMath.kelvinToRggbGains(7500)
        assertEquals(1.0f, warm[1], 0.001f)
        assertEquals(1.0f, warm[2], 0.001f)
        // Warm tungsten light needs higher blue gain vs cool daylight/shade
        assertTrue(warm[3] > cool[3])
        assertTrue(cool[0] > warm[0])

        // Calibrated Bayer sensor baseline scales R and B cleanly above 1.0 around D55/D65
        val identityCalib = SensorColorCalibration(
            illuminant1 = 21, // D65
            colorTransform1 = floatArrayOf(
                0.50f, 0f, 0f,
                0f, 1.0f, 0f,
                0f, 0f, 0.55f
            ),
            calibrationTransform1 = null,
            illuminant2 = null,
            colorTransform2 = null,
            calibrationTransform2 = null
        )
        val calWarm = MasterColorMath.kelvinToRggbGains(2800, identityCalib)
        val calDay = MasterColorMath.kelvinToRggbGains(5500, identityCalib)
        val calShade = MasterColorMath.kelvinToRggbGains(8000, identityCalib)
        assertTrue(calDay[0] > 1.5f && calDay[3] > 1.3f)
        assertTrue(calWarm[3] > calDay[3] && calShade[0] > calDay[0])
    }

    @Test
    fun resolveGrade_keepsMonoZeroSaturationAndClampsOffsets() {
        val mono = MasterColorMath.resolveGrade(
            MasterColorProfile.MONO_CLASSIC,
            ColorGradingAdjustment(contrastOffset = 0.5f, saturationOffset = 0.35f, vignetteOffset = 1.0f)
        )
        assertTrue(mono.monochrome)
        assertEquals(0f, mono.saturation, 0.0001f)
        assertTrue(mono.contrast <= 1.5f)
        assertTrue(mono.vignette <= 0.6f)

        val natural = MasterColorProfile.PIXEL_NATURAL.isNeutralWith(ColorGradingAdjustment())
        assertTrue(natural)
    }

    @Test
    fun computeJpegOrientation_matchesAndroidSpecAcrossBackAndFrontOrientations() {
        // Back camera (sensorOrientation = 90)
        assertEquals(90, MasterColorMath.computeJpegOrientation(90, 0, isFrontFacing = false))
        assertEquals(180, MasterColorMath.computeJpegOrientation(90, 90, isFrontFacing = false))
        assertEquals(270, MasterColorMath.computeJpegOrientation(90, 180, isFrontFacing = false))
        assertEquals(0, MasterColorMath.computeJpegOrientation(90, 270, isFrontFacing = false))

        // Front camera (sensorOrientation = 270)
        assertEquals(270, MasterColorMath.computeJpegOrientation(270, 0, isFrontFacing = true))
        assertEquals(180, MasterColorMath.computeJpegOrientation(270, 90, isFrontFacing = true))
        assertEquals(90, MasterColorMath.computeJpegOrientation(270, 180, isFrontFacing = true))
        assertEquals(0, MasterColorMath.computeJpegOrientation(270, 270, isFrontFacing = true))
    }

    @Test
    fun aspectRatiosAndResolutions_discoversAllRatiosAndOpenGateCleanly() {
        val rearJpegs = listOf(
            4000 to 3000, 3840 to 2160, 4000 to 2000,
            3264 to 2448, 3264 to 1836, 1920 to 1920, 2560 to 1280
        )
        val ratios = MasterColorMath.discoverAspectRatios(rearJpegs, activeW = 4000, activeH = 3000)
        assertEquals(listOf("open_gate", "4:3", "16:9", "2:1", "1:1"), ratios.map { it.id })

        val openGate = MasterColorMath.filterDimensionsForAspect("open_gate", rearJpegs, 4000, 3000)
        assertEquals(listOf(4000 to 3000), openGate)

        val fourByThree = MasterColorMath.filterDimensionsForAspect("4:3", rearJpegs, 4000, 3000)
        assertEquals(listOf(4000 to 3000, 3264 to 2448), fourByThree)

        // Front camera has 4208x3072 (~1.37:1) full active sensor + 4:3 cropped options
        val frontJpegs = listOf(4208 to 3072, 4032 to 3024, 4000 to 3000, 3840 to 2160)
        val frontRatios = MasterColorMath.discoverAspectRatios(frontJpegs, activeW = 4208, activeH = 3072)
        assertEquals(listOf("open_gate", "4:3", "16:9"), frontRatios.map { it.id })
        assertEquals(listOf(4208 to 3072), MasterColorMath.filterDimensionsForAspect("open_gate", frontJpegs, 4208, 3072))

        // Preview matching keeps <=1920x1080 bound while matching 2:1, 1:1, 16:9, 4:3
        val privSizes = listOf(4000 to 3000, 1920 to 1440, 1920 to 1080, 1440 to 1080, 1920 to 960, 1080 to 1080)
        assertEquals(1440 to 1080, MasterColorMath.pickClosestRatioDimension(4f / 3f, privSizes, 1920, 1080))
        assertEquals(1920 to 1080, MasterColorMath.pickClosestRatioDimension(16f / 9f, privSizes, 1920, 1080))
        assertEquals(1920 to 960, MasterColorMath.pickClosestRatioDimension(2f, privSizes, 1920, 1080))
        assertEquals(1080 to 1080, MasterColorMath.pickClosestRatioDimension(1f, privSizes, 1920, 1080))
    }

    @Test
    fun computeEquivalentZoomRatio_matchesUltrawideAndTeleSensorsAcrossPixels() {
        // Ultrawide vs Main (1.88mm on 3.59mm vs 4.95mm on 6.40mm -> ~0.68x)
        val uwRatio = MasterColorMath.computeEquivalentZoomRatio(1.88f, 4.95f, 3.59f, 6.40f)
        assertEquals(0.68f, uwRatio, 0.04f)

        // Telephoto vs Main (18.0mm on 5.6mm vs 6.9mm on 9.8mm -> ~4.57x ~ 5x)
        val teleRatio = MasterColorMath.computeEquivalentZoomRatio(18.0f, 6.9f, 5.6f, 9.8f)
        assertEquals(4.57f, teleRatio, 0.1f)
    }

    @Test
    fun shouldUseMaxResolution_and50MpDimensionsBehaveCorrectly() {
        assertTrue(
            MasterColorMath.shouldUseMaxResolution(
                supportsUltraHighRes = true,
                highResModeEnabled = true,
                pipeline = com.pixelmaster.camera.model.CapturePipelineMode.SINGLE,
                hasMaxResOutputs = true
            )
        )
        assertFalse(
            MasterColorMath.shouldUseMaxResolution(
                supportsUltraHighRes = true,
                highResModeEnabled = true,
                pipeline = com.pixelmaster.camera.model.CapturePipelineMode.RAW_STACK,
                hasMaxResOutputs = true
            )
        )
        assertFalse(
            MasterColorMath.shouldUseMaxResolution(
                supportsUltraHighRes = false,
                highResModeEnabled = true,
                pipeline = com.pixelmaster.camera.model.CapturePipelineMode.SINGLE,
                hasMaxResOutputs = true
            )
        )

        val proJpegs = listOf(8160 to 6144, 4080 to 3072, 3840 to 2160)
        val openGate = MasterColorMath.filterDimensionsForAspect("open_gate", proJpegs, 4080, 3072)
        assertEquals(listOf(8160 to 6144), openGate)
        val fourByThree = MasterColorMath.filterDimensionsForAspect("4:3", proJpegs, 4080, 3072)
        assertEquals(listOf(8160 to 6144, 4080 to 3072), fourByThree)
    }
}
