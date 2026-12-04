package com.pixelmaster.camera.utils

import android.hardware.camera2.CameraMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraFormattersTest {

    @Test
    fun formatDurationNs_formatsNanosecondsMicrosecondsMillisecondsAndSeconds() {
        assertEquals("500 ns", CameraFormatters.formatDurationNs(500L))
        assertEquals("100.0 us (1/10000 s)", CameraFormatters.formatDurationNs(100_000L))
        assertEquals("10.00 ms (~1/100 s)", CameraFormatters.formatDurationNs(10_000_000L))
        assertEquals("30.00 s", CameraFormatters.formatDurationNs(30_000_000_000L))
    }

    @Test
    fun formatFocusDistance_handlesFixedAndMacroDistances() {
        assertEquals("0.00 D (Fixed / infinity)", CameraFormatters.formatFocusDistance(0f))
        assertEquals("10.00 D (10.0 cm)", CameraFormatters.formatFocusDistance(10f))
        assertEquals("0.50 D (2.00 m)", CameraFormatters.formatFocusDistance(0.5f))
    }

    @Test
    fun aeCompensationValues_computesEvRangeAndGuardsZeroDenominator() {
        val valid = CameraFormatters.formatAeCompensationValues(-12, 12, 1, 3)
        assertEquals("[-12, 12]", valid.first)
        assertEquals("1/3 (0.333 EV), range [-4.00 .. +4.00 EV]", valid.second)

        val zeroDen = CameraFormatters.formatAeCompensationValues(-12, 12, 1, 0)
        assertEquals("[-12, 12]", zeroDen.first)
        assertEquals("1/0", zeroDen.second)

        val missing = CameraFormatters.formatAeCompensation(null, null)
        assertNull(missing.first)
        assertNull(missing.second)
    }

    @Test
    fun hardwareLevel_mapsKnownAndNullValues() {
        assertEquals("LEVEL_3", CameraFormatters.hardwareLevel(CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3))
        assertEquals("FULL", CameraFormatters.hardwareLevel(CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL))
        assertEquals("Unknown", CameraFormatters.hardwareLevel(null))
    }
}
