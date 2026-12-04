package com.pixelmaster.camera.data

import com.pixelmaster.camera.model.CameraIdentification
import com.pixelmaster.camera.model.CameraInspectionResult
import com.pixelmaster.camera.model.CapabilityItem
import com.pixelmaster.camera.model.CapabilityStatus
import com.pixelmaster.camera.model.ColourAndProcessingCapabilities
import com.pixelmaster.camera.model.DeviceInspectionReport
import com.pixelmaster.camera.model.JpegAndPreviewCapabilities
import com.pixelmaster.camera.model.LensCapabilities
import com.pixelmaster.camera.model.ManualControlCapabilities
import com.pixelmaster.camera.model.RawCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportFormatterTest {

    @Test
    fun reportFileName_matchesRequiredName() {
        assertEquals("pixel10a_camera_capability_report.txt", ReportFormatter.REPORT_FILE_NAME)
    }

    @Test
    fun format_includesAllRequiredSectionsAndPreservesErrors() {
        val sampleCamera = CameraInspectionResult(
            cameraId = "0",
            identification = CameraIdentification(
                cameraId = "0",
                lensFacing = "BACK",
                hardwareLevel = "LEVEL_3",
                hardwareLevelStatus = CapabilityStatus.SUPPORTED,
                availableCapabilities = listOf("MANUAL_SENSOR", "RAW"),
                physicalCameraIds = listOf("2"),
                sensorOrientationDegrees = 90,
                activeArraySize = "4080x3072 [0, 0, 4080, 3072]",
                maxResolutionActiveArraySize = null,
                pixelArraySize = "4080x3072 (12.53 MP)",
                maxResolutionPixelArraySize = null,
                sensorPhysicalSizeMm = "6.40 x 4.80 mm"
            ),
            manualControls = ManualControlCapabilities(
                manualSensor = CapabilityItem("MANUAL_SENSOR", CapabilityStatus.SUPPORTED),
                manualPostProcessing = CapabilityItem("MANUAL_POST_PROCESSING", CapabilityStatus.SUPPORTED),
                readSensorSettings = CapabilityItem("READ_SENSOR_SETTINGS", CapabilityStatus.SUPPORTED),
                exposureTimeRange = "100000 .. 1000000000 ns",
                isoSensitivityRange = "50 .. 6400",
                maxAnalogSensitivity = 1600,
                maxFrameDurationNs = 1_000_000_000L,
                observedFrameDurationRange = "33333333 .. 1000000000 ns",
                minimumFocusDistance = "10.00 D (10.0 cm)",
                hyperfocalDistance = "0.25 D (4.00 m)",
                focusCalibration = "CALIBRATED",
                availableAfModes = listOf("AUTO", "OFF"),
                availableAeModes = listOf("ON", "OFF"),
                availableAwbModes = listOf("AUTO", "OFF"),
                aeCompensationRange = "[-12, 12]",
                aeCompensationStep = "1/3",
                aeLockAvailable = CapabilityStatus.SUPPORTED,
                awbLockAvailable = CapabilityStatus.SUPPORTED
            ),
            lensInfo = LensCapabilities(
                availableApertures = listOf(1.7f),
                availableFocalLengthsMm = listOf(5.43f),
                opticalStabilizationModes = listOf("ON"),
                videoStabilizationModes = listOf("ON", "PREVIEW_STABILIZATION"),
                distortionCoefficients = null,
                distortionSourceKey = null,
                distortionCorrectionModes = listOf("HIGH_QUALITY"),
                intrinsicCalibration = null
            ),
            rawCapabilities = RawCapabilities(
                rawSensorSupport = CapabilityItem("RAW_SENSOR", CapabilityStatus.SUPPORTED),
                rawFormatsPresent = listOf("RAW_SENSOR"),
                rawOutputResolutions = listOf("4080x3072"),
                maxResolutionRawOutputResolutions = emptyList(),
                maxRawOutputSize = "4080x3072 (12.53 MP)",
                colorFilterArrangement = "RGGB",
                whiteLevel = 1023,
                dngCaptureFeasibility = CapabilityItem("DNG capture feasibility", CapabilityStatus.REQUIRES_RUNTIME_TESTING),
                rawPlusJpegSimultaneousFeasibility = CapabilityItem("RAW + JPEG simultaneous", CapabilityStatus.SUPPORTED)
            ),
            jpegAndPreview = JpegAndPreviewCapabilities(
                jpegResolutions = listOf("4080x3072"),
                highResJpegResolutions = emptyList(),
                maxResolutionJpegResolutions = emptyList(),
                yuv420888Resolutions = listOf("1920x1080"),
                privateOutputResolutions = listOf("1920x1080"),
                maxPrivateResolution = "1920x1080 (2.07 MP)",
                maxPreviewResolution = "1920x1080",
                highResolutionCapture = CapabilityItem("High-resolution capture", CapabilityStatus.UNSUPPORTED),
                extraImageFormats = listOf("JPEG_R"),
                supportedStreamCombinations = listOf("[Mandatory] Preview, JPEG, RAW")
            ),
            colourAndProcessing = ColourAndProcessingCapabilities(
                colorCorrectionModes = listOf("TRANSFORM_MATRIX"),
                colorTemperatureRangeKelvin = "2000 .. 10000 K",
                colorAberrationModes = listOf("HIGH_QUALITY"),
                noiseReductionModes = listOf("HIGH_QUALITY", "OFF"),
                edgeEnhancementModes = listOf("HIGH_QUALITY", "OFF"),
                toneMapModes = listOf("CONTRAST_CURVE"),
                toneMapMaxCurvePoints = 64,
                dynamicRangeProfilesStatus = CapabilityStatus.SUPPORTED,
                dynamicRangeProfiles = listOf("STANDARD", "HLG10"),
                colorSpaceProfilesStatus = CapabilityStatus.SUPPORTED,
                colorSpaceProfiles = listOf("JPEG: SRGB, DISPLAY_P3"),
                availableRequestKeys = listOf("android.control.aeMode"),
                availableResultKeys = listOf("android.sensor.exposureTime")
            ),
            physicalSubCameras = listOf(
                CameraInspectionResult(
                    cameraId = "2",
                    queryError = "CameraAccessException: restricted",
                    isPhysicalSubCamera = true,
                    parentLogicalCameraId = "0"
                )
            ),
            unknownOrInaccessibleFields = listOf("LENS_DISTORTION not exposed"),
            limitations = listOf("Requires capture test for DNG")
        )

        val report = DeviceInspectionReport(
            manufacturer = "Google",
            model = "Pixel 10a",
            device = "test-device",
            hardware = "tensor",
            androidVersion = "17",
            sdkVersion = 37,
            securityPatch = "2026-12-01",
            hasCameraPermission = true,
            inspectedAtEpochMs = 1_700_000_000_000L,
            cameraCount = 1,
            concurrentCameraSets = listOf(listOf("0", "1")),
            cameras = listOf(sampleCamera),
            unknownOrInaccessibleNotes = listOf("Camera 0: LENS_DISTORTION not exposed"),
            implementationLimitations = listOf("Camera 0: Requires capture test for DNG")
        )

        val text = ReportFormatter.format(report)
        assertTrue(text.contains("Manufacturer       : Google"))
        assertTrue(text.contains("Model              : Pixel 10a"))
        assertTrue(text.contains("SDK Version        : 37"))
        assertTrue(text.contains("Camera Count       : 1"))
        assertTrue(text.contains("CAMERA ID: 0"))
        assertTrue(text.contains("PHYSICAL SUB-CAMERA ID: 2"))
        assertTrue(text.contains("Query Error        : CameraAccessException: restricted"))
        assertTrue(text.contains("3. UNKNOWN OR INACCESSIBLE VALUES"))
        assertTrue(text.contains("4. POTENTIAL IMPLEMENTATION LIMITATIONS"))
        assertTrue(text.contains("Requires runtime testing"))
    }
}
