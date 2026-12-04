package com.pixelmaster.camera.data

import com.pixelmaster.camera.model.CameraInspectionResult
import com.pixelmaster.camera.model.CapabilityItem
import com.pixelmaster.camera.model.DeviceInspectionReport
import com.pixelmaster.camera.model.PixelDeviceCatalog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReportFormatter {

    const val REPORT_FILE_NAME = "pixel10a_camera_capability_report.txt"

    fun reportFileNameFor(report: DeviceInspectionReport? = null): String =
        report?.identifiedPixel?.reportFileName
            ?: PixelDeviceCatalog.identifyCurrentDevice().reportFileName

    fun format(report: DeviceInspectionReport): String = buildString {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
            .format(Date(report.inspectedAtEpochMs))

        appendLine("================================================================================")
        appendLine("PIXEL MASTER CAMERA - HARDWARE CAPABILITY REPORT")
        appendLine("================================================================================")
        appendLine()
        appendLine("1. DEVICE INFORMATION")
        appendLine("---------------------")
        report.identifiedPixel?.let { px ->
            appendLine("Identified Pixel   : ${px.summaryBadge}")
            appendLine("Optical Layout     : ${px.spec.rearOpticalSetup} (${px.spec.formFactor.label})")
        }
        appendLine("Manufacturer       : ${report.manufacturer}")
        appendLine("Model              : ${report.model}")
        appendLine("Device / Hardware  : ${report.device} / ${report.hardware}")
        appendLine("Android Version    : ${report.androidVersion}")
        appendLine("SDK Version        : ${report.sdkVersion}")
        appendLine("Security Patch     : ${report.securityPatch}")
        appendLine("Camera Permission  : ${if (report.hasCameraPermission) "Granted" else "Denied (metadata may be incomplete)"}")
        appendLine("Camera Count       : ${report.cameraCount}")
        appendLine("Concurrent Sets    : ${if (report.concurrentCameraSets.isEmpty()) "None reported / API < 30" else report.concurrentCameraSets.joinToString("; ") { it.joinToString("+") }}")
        appendLine("Inspected At       : $timestamp")
        report.globalError?.let { appendLine("Global Error       : $it") }
        appendLine()

        appendLine("2. INDIVIDUAL CAMERA REPORTS")
        appendLine("----------------------------")
        if (report.cameras.isEmpty()) {
            appendLine("No cameras reported by CameraManager.cameraIdList.")
            appendLine()
        } else {
            report.cameras.forEach { camera ->
                appendCamera(camera, indent = "")
            }
        }

        appendLine("3. UNKNOWN OR INACCESSIBLE VALUES")
        appendLine("---------------------------------")
        if (report.unknownOrInaccessibleNotes.isEmpty()) {
            appendLine("None reported.")
        } else {
            report.unknownOrInaccessibleNotes.forEach { note ->
                appendLine("- $note")
            }
        }
        appendLine()

        appendLine("4. POTENTIAL IMPLEMENTATION LIMITATIONS")
        appendLine("---------------------------------------")
        if (report.implementationLimitations.isEmpty()) {
            appendLine("None identified from static characteristics (runtime testing still required for capture pipelines).")
        } else {
            report.implementationLimitations.forEach { lim ->
                appendLine("- $lim")
            }
        }
    }

    private fun StringBuilder.appendCamera(camera: CameraInspectionResult, indent: String) {
        val header = if (camera.isPhysicalSubCamera) {
            "${indent}--- PHYSICAL SUB-CAMERA ID: ${camera.cameraId} (Parent Logical: ${camera.parentLogicalCameraId}) ---"
        } else {
            "${indent}=== CAMERA ID: ${camera.cameraId} ==="
        }
        appendLine(header)

        if (camera.queryError != null) {
            appendLine("${indent}Query Error        : ${camera.queryError}")
            appendLine()
            return
        }

        camera.identification?.let { id ->
            appendLine("${indent}[Identification]")
            appendLine("${indent}  Lens Facing              : ${id.lensFacing}")
            appendLine("${indent}  Hardware Support Level   : ${id.hardwareLevel} [${id.hardwareLevelStatus.label}]")
            appendLine("${indent}  Available Capabilities   : ${formatList(id.availableCapabilities)}")
            appendLine("${indent}  Physical Camera IDs      : ${if (id.physicalCameraIds.isEmpty()) "None" else id.physicalCameraIds.joinToString(", ")}")
            appendLine("${indent}  Sensor Orientation       : ${id.sensorOrientationDegrees?.let { "$it deg" } ?: "Unknown"}")
            appendLine("${indent}  Active Array Size        : ${id.activeArraySize ?: "Unknown"}")
            id.maxResolutionActiveArraySize?.let {
                appendLine("${indent}  Max-Res Active Array     : $it")
            }
            appendLine("${indent}  Pixel Array Size         : ${id.pixelArraySize ?: "Unknown"}")
            id.maxResolutionPixelArraySize?.let {
                appendLine("${indent}  Max-Res Pixel Array      : $it")
            }
            id.sensorPhysicalSizeMm?.let {
                appendLine("${indent}  Sensor Physical Size     : $it")
            }
            if (camera.keysNeedingPermission.isNotEmpty()) {
                appendLine("${indent}  Permission-Gated Keys    : ${camera.keysNeedingPermission.size} key(s)")
            }
        }

        camera.manualControls?.let { mc ->
            appendLine("${indent}[Manual Controls]")
            appendLine("${indent}  MANUAL_SENSOR            : ${formatCap(mc.manualSensor)}")
            appendLine("${indent}  MANUAL_POST_PROCESSING   : ${formatCap(mc.manualPostProcessing)}")
            appendLine("${indent}  READ_SENSOR_SETTINGS     : ${formatCap(mc.readSensorSettings)}")
            appendLine("${indent}  Exposure Time Range      : ${mc.exposureTimeRange ?: "Unknown"}")
            appendLine("${indent}  ISO Sensitivity Range    : ${mc.isoSensitivityRange ?: "Unknown"}")
            mc.maxAnalogSensitivity?.let {
                appendLine("${indent}  Max Analog Sensitivity   : $it")
            }
            appendLine("${indent}  Max Frame Duration       : ${mc.maxFrameDurationNs?.let { "$it ns" } ?: "Unknown"}")
            appendLine("${indent}  Frame Duration Range     : ${mc.observedFrameDurationRange ?: "Unknown"}")
            appendLine("${indent}  Minimum Focus Distance   : ${mc.minimumFocusDistance ?: "Unknown"}")
            mc.hyperfocalDistance?.let {
                appendLine("${indent}  Hyperfocal Distance      : $it")
            }
            appendLine("${indent}  Focus Calibration        : ${mc.focusCalibration}")
            appendLine("${indent}  AF Modes                 : ${formatList(mc.availableAfModes)}")
            appendLine("${indent}  AE Modes                 : ${formatList(mc.availableAeModes)}")
            appendLine("${indent}  AWB Modes                : ${formatList(mc.availableAwbModes)}")
            appendLine("${indent}  AE Compensation Range    : ${mc.aeCompensationRange ?: "Unknown"}")
            appendLine("${indent}  AE Compensation Step     : ${mc.aeCompensationStep ?: "Unknown"}")
            appendLine("${indent}  AE Lock Available        : ${mc.aeLockAvailable.label}")
            appendLine("${indent}  AWB Lock Available       : ${mc.awbLockAvailable.label}")
        }

        camera.lensInfo?.let { lens ->
            appendLine("${indent}[Lens & Stabilization]")
            appendLine("${indent}  Available Apertures      : ${if (lens.availableApertures.isEmpty()) "Unknown" else lens.availableApertures.joinToString(", ") { "f/$it" }}")
            appendLine("${indent}  Available Focal Lengths  : ${if (lens.availableFocalLengthsMm.isEmpty()) "Unknown" else lens.availableFocalLengthsMm.joinToString(", ") { "$it mm" }}")
            appendLine("${indent}  Optical Stabilization    : ${formatList(lens.opticalStabilizationModes)}")
            appendLine("${indent}  Video Stabilization      : ${formatList(lens.videoStabilizationModes)}")
            appendLine("${indent}  Lens Distortion          : ${lens.distortionCoefficients?.let { "${lens.distortionSourceKey}: ${it.joinToString(", ")}" } ?: "Not exposed"}")
            if (lens.distortionCorrectionModes.isNotEmpty()) {
                appendLine("${indent}  Distortion Correction    : ${lens.distortionCorrectionModes.joinToString(", ")}")
            }
            lens.intrinsicCalibration?.let {
                appendLine("${indent}  Intrinsic Calibration    : ${it.joinToString(", ")}")
            }
        }

        camera.rawCapabilities?.let { raw ->
            appendLine("${indent}[RAW Capabilities]")
            appendLine("${indent}  RAW_SENSOR Support       : ${formatCap(raw.rawSensorSupport)}")
            appendLine("${indent}  RAW Formats Exposed      : ${if (raw.rawFormatsPresent.isEmpty()) "None" else raw.rawFormatsPresent.joinToString(", ")}")
            appendLine("${indent}  Maximum RAW Output Size  : ${raw.maxRawOutputSize ?: "None / Unknown"}")
            appendLine("${indent}  RAW Output Resolutions   : ${if (raw.rawOutputResolutions.isEmpty()) "None" else raw.rawOutputResolutions.joinToString(", ")}")
            if (raw.maxResolutionRawOutputResolutions.isNotEmpty()) {
                appendLine("${indent}  Max-Res RAW Resolutions  : ${raw.maxResolutionRawOutputResolutions.joinToString(", ")}")
            }
            appendLine("${indent}  Color Filter Arrangement : ${raw.colorFilterArrangement ?: "Unknown"}")
            appendLine("${indent}  Sensor White Level       : ${raw.whiteLevel?.toString() ?: "Unknown"}")
            appendLine("${indent}  DNG Capture Feasibility  : ${formatCap(raw.dngCaptureFeasibility)}")
            appendLine("${indent}  RAW + JPEG Simultaneous  : ${formatCap(raw.rawPlusJpegSimultaneousFeasibility)}")
        }

        camera.jpegAndPreview?.let { jp ->
            appendLine("${indent}[JPEG & Preview Capabilities]")
            appendLine("${indent}  Max Preview Resolution   : ${jp.maxPreviewResolution}")
            appendLine("${indent}  Max PRIVATE Resolution   : ${jp.maxPrivateResolution ?: "Unknown"}")
            appendLine("${indent}  High-Res Capture         : ${formatCap(jp.highResolutionCapture)}")
            appendLine("${indent}  JPEG Resolutions (${jp.jpegResolutions.size})    : ${formatList(jp.jpegResolutions)}")
            if (jp.highResJpegResolutions.isNotEmpty()) {
                appendLine("${indent}  High-Res JPEG (${jp.highResJpegResolutions.size})       : ${jp.highResJpegResolutions.joinToString(", ")}")
            }
            if (jp.maxResolutionJpegResolutions.isNotEmpty()) {
                appendLine("${indent}  Max-Res JPEG (${jp.maxResolutionJpegResolutions.size})        : ${jp.maxResolutionJpegResolutions.joinToString(", ")}")
            }
            appendLine("${indent}  YUV_420_888 (${jp.yuv420888Resolutions.size})         : ${formatList(jp.yuv420888Resolutions)}")
            appendLine("${indent}  PRIVATE (${jp.privateOutputResolutions.size})             : ${formatList(jp.privateOutputResolutions)}")
            if (jp.extraImageFormats.isNotEmpty()) {
                appendLine("${indent}  Other Output Formats     : ${jp.extraImageFormats.joinToString(", ")}")
            }
            appendLine("${indent}  Stream Combinations (${jp.supportedStreamCombinations.size}) :")
            if (jp.supportedStreamCombinations.isEmpty()) {
                appendLine("${indent}    None reported")
            } else {
                jp.supportedStreamCombinations.forEach { combo ->
                    appendLine("${indent}    - $combo")
                }
            }
        }

        camera.colourAndProcessing?.let { cp ->
            appendLine("${indent}[Colour & Processing]")
            appendLine("${indent}  Colour Correction Modes  : ${formatList(cp.colorCorrectionModes)}")
            cp.colorTemperatureRangeKelvin?.let {
                appendLine("${indent}  CCT Range                : $it")
            }
            appendLine("${indent}  Aberration Modes         : ${formatList(cp.colorAberrationModes)}")
            appendLine("${indent}  Noise Reduction Modes    : ${formatList(cp.noiseReductionModes)}")
            appendLine("${indent}  Edge Enhancement Modes   : ${formatList(cp.edgeEnhancementModes)}")
            appendLine("${indent}  Tone-Map Modes           : ${formatList(cp.toneMapModes)}")
            cp.toneMapMaxCurvePoints?.let {
                appendLine("${indent}  Tone-Map Max Curve Pts   : $it")
            }
            appendLine("${indent}  Dynamic Range Profiles   : [${cp.dynamicRangeProfilesStatus.label}] ${if (cp.dynamicRangeProfiles.isEmpty()) "None" else cp.dynamicRangeProfiles.joinToString(", ")}")
            appendLine("${indent}  Colour Space Profiles    : [${cp.colorSpaceProfilesStatus.label}]")
            if (cp.colorSpaceProfiles.isEmpty()) {
                appendLine("${indent}    None")
            } else {
                cp.colorSpaceProfiles.forEach { line ->
                    appendLine("${indent}    - $line")
                }
            }
            if (cp.supportedExtensions.isNotEmpty()) {
                appendLine("${indent}  Camera2 Extensions       : ${cp.supportedExtensions.joinToString(", ")}")
            }
            appendLine("${indent}  Request Keys (${cp.availableRequestKeys.size})       : ${formatList(cp.availableRequestKeys)}")
            appendLine("${indent}  Result Keys (${cp.availableResultKeys.size})        : ${formatList(cp.availableResultKeys)}")
        }

        if (camera.unknownOrInaccessibleFields.isNotEmpty()) {
            appendLine("${indent}[Unknown / Inaccessible on Camera ${camera.cameraId}]")
            camera.unknownOrInaccessibleFields.forEach { appendLine("${indent}  - $it") }
        }
        if (camera.limitations.isNotEmpty()) {
            appendLine("${indent}[Limitations on Camera ${camera.cameraId}]")
            camera.limitations.forEach { appendLine("${indent}  - $it") }
        }
        appendLine()

        camera.physicalSubCameras.forEach { sub ->
            appendCamera(sub, indent = "$indent  ")
        }
    }

    private fun formatCap(item: CapabilityItem): String =
        if (item.detail.isNullOrBlank()) item.status.label
        else "${item.status.label} (${item.detail})"

    private fun formatList(items: List<String>): String =
        if (items.isEmpty()) "Unknown / None" else items.joinToString(", ")
}
