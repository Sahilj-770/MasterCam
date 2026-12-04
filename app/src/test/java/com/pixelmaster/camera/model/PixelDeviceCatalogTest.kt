package com.pixelmaster.camera.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelDeviceCatalogTest {

    @Test
    fun identify_matchesKnownPixelGenerationsAndFormFactors() {
        val px10a = PixelDeviceCatalog.identify("Google", "google", "stallion", "stallion", "stallion", "Pixel 10a", "Tensor G4")
        assertTrue(px10a.isGooglePixel)
        assertTrue(px10a.isExactMatch)
        assertEquals("Pixel 10a", px10a.spec.marketName)
        assertEquals(PixelSocFamily.TENSOR_G4, px10a.spec.soc)
        assertEquals("pixel_10a_camera_capability_report.txt", px10a.reportFileName)

        val px8Pro = PixelDeviceCatalog.identify("Google", "google", "husky", "husky", "husky", "Pixel 8 Pro", "Tensor G3")
        assertTrue(px8Pro.isGooglePixel)
        assertEquals(PixelSocFamily.TENSOR_G3, px8Pro.spec.soc)
        assertEquals("pixel_8_pro_camera_capability_report.txt", px8Pro.reportFileName)

        val fold9 = PixelDeviceCatalog.identify("Google", "google", "comet", "comet", "aosp_comet", "Pixel 9 Pro Fold")
        assertEquals(PixelFormFactor.FOLDABLE, fold9.spec.formFactor)
        assertEquals("pixel_9_pro_fold_camera_capability_report.txt", fold9.reportFileName)

        val tablet = PixelDeviceCatalog.identify("Google", "google", "tangorpro", "tangorpro", "tangorpro", "Pixel Tablet")
        assertEquals(PixelFormFactor.TABLET, tablet.spec.formFactor)

        val px4 = PixelDeviceCatalog.identify("Google", "google", "flame", "flame", "flame", "Pixel 4")
        assertEquals(PixelSocFamily.SNAPDRAGON_MID_HIGH, px4.spec.soc)
        assertFalse(px4.spec.expectsExtensionServices)
    }

    @Test
    fun identify_handlesFuturePixelHeuristicAndNonPixelFallback() {
        val px11 = PixelDeviceCatalog.identify("Google", "google", "unknown11", "unknown11", "unknown11", "Pixel 11 Pro", "Tensor G6")
        assertTrue(px11.isGooglePixel)
        assertFalse(px11.isExactMatch)
        assertEquals(11, px11.spec.generation)
        assertEquals("pixel_11_pro_camera_capability_report.txt", px11.reportFileName)

        val other = PixelDeviceCatalog.identify("OEM", "oem", "emulator_arm64", "ranchu", "sdk_phone", "sdk_gphone64")
        assertFalse(other.isGooglePixel)
        assertFalse(other.isExactMatch)
    }
}
