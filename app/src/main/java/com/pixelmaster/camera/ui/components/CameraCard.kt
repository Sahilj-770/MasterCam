package com.pixelmaster.camera.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelmaster.camera.model.CameraInspectionResult
import com.pixelmaster.camera.model.CapabilityItem
import com.pixelmaster.camera.model.CapabilityStatus
import com.pixelmaster.camera.ui.theme.PixelColors

@Composable
fun CameraCard(
    camera: CameraInspectionResult,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false
) {
    var expanded by rememberSaveable(camera.cameraId, camera.isPhysicalSubCamera) {
        mutableStateOf(initiallyExpanded)
    }

    val containerColor = if (camera.isPhysicalSubCamera) {
        PixelColors.SurfaceVariant.copy(alpha = 0.7f)
    } else {
        PixelColors.Surface
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(containerColor)
            .border(1.dp, PixelColors.Outline, RoundedCornerShape(22.dp))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                val title = if (camera.isPhysicalSubCamera) {
                    "Physical Sensor ${camera.cameraId}"
                } else {
                    "Camera ${camera.cameraId}"
                }
                val facing = camera.identification?.lensFacing ?: "Unknown"
                val level = camera.identification?.hardwareLevel ?: "Error"
                Text(
                    text = "$title · $facing",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(2.dp))
                val focalSummary = camera.lensInfo?.availableFocalLengthsMm
                    ?.takeIf { it.isNotEmpty() }
                    ?.joinToString(", ") { "${it}mm" } ?: "focal ?"
                Text(
                    text = "$level · $focalSummary",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = PixelColors.TextSecondary
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                val rawStatus = camera.rawCapabilities?.rawSensorSupport?.status ?: CapabilityStatus.UNKNOWN
                StatusPill(status = rawStatus)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (expanded) "Collapse ▲" else "Inspect ▼",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = PixelColors.Primary
                )
            }
        }

        // Quick at-a-glance status row
        if (camera.queryError == null && camera.manualControls != null && camera.rawCapabilities != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MiniBadge("MANUAL", camera.manualControls.manualSensor.status)
                MiniBadge("POST", camera.manualControls.manualPostProcessing.status)
                MiniBadge("RAW", camera.rawCapabilities.rawSensorSupport.status)
                if (camera.identification?.physicalCameraIds?.isNotEmpty() == true) {
                    MiniBadge("MULTI (${camera.identification.physicalCameraIds.size})", CapabilityStatus.SUPPORTED)
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (camera.queryError != null) {
                    DiagnosticSection(title = "Query Error") {
                        TechRow("Error", camera.queryError)
                    }
                    return@AnimatedVisibility
                }

                camera.identification?.let { id ->
                    DiagnosticSection(title = "Camera Identification") {
                        TechRow("Camera ID", id.cameraId)
                        TechRow("Lens Facing", id.lensFacing)
                        CapabilityStatusRow(CapabilityItem("Hardware Level: ${id.hardwareLevel}", id.hardwareLevelStatus))
                        TechRow("Physical Camera IDs", if (id.physicalCameraIds.isEmpty()) "None" else id.physicalCameraIds.joinToString(", "))
                        TechRow("Sensor Orientation", id.sensorOrientationDegrees?.let { "$it deg" } ?: "Unknown")
                        TechRow("Active Array Size", id.activeArraySize ?: "Unknown")
                        id.maxResolutionActiveArraySize?.let { TechRow("Max-Res Active Array", it) }
                        TechRow("Pixel Array Size", id.pixelArraySize ?: "Unknown")
                        id.maxResolutionPixelArraySize?.let { TechRow("Max-Res Pixel Array", it) }
                        id.sensorPhysicalSizeMm?.let { TechRow("Sensor Physical Size", it) }
                        ExpandableMonospaceList("Available Capabilities", id.availableCapabilities, previewCount = 10)
                    }
                }

                camera.manualControls?.let { mc ->
                    DiagnosticSection(title = "Manual Controls") {
                        CapabilityStatusRow(mc.manualSensor)
                        CapabilityStatusRow(mc.manualPostProcessing)
                        CapabilityStatusRow(mc.readSensorSettings)
                        TechRow("Exposure Time Range", mc.exposureTimeRange ?: "Unknown")
                        TechRow("ISO Sensitivity Range", mc.isoSensitivityRange ?: "Unknown")
                        mc.maxAnalogSensitivity?.let { TechRow("Max Analog Sensitivity", it.toString()) }
                        TechRow("Max Frame Duration", mc.maxFrameDurationNs?.let { "$it ns" } ?: "Unknown")
                        TechRow("Observed Frame Duration Range", mc.observedFrameDurationRange ?: "Unknown")
                        TechRow("Minimum Focus Distance", mc.minimumFocusDistance ?: "Unknown")
                        mc.hyperfocalDistance?.let { TechRow("Hyperfocal Distance", it) }
                        TechRow("Focus Calibration", mc.focusCalibration)
                        TechRow("AF Modes", mc.availableAfModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        TechRow("AE Modes", mc.availableAeModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        TechRow("AWB Modes", mc.availableAwbModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        TechRow("AE Compensation Range", mc.aeCompensationRange ?: "Unknown")
                        TechRow("AE Compensation Step", mc.aeCompensationStep ?: "Unknown")
                        CapabilityStatusRow(CapabilityItem("AE Lock Available", mc.aeLockAvailable))
                        CapabilityStatusRow(CapabilityItem("AWB Lock Available", mc.awbLockAvailable))
                    }
                }

                camera.lensInfo?.let { lens ->
                    DiagnosticSection(title = "Lens & Stabilization") {
                        TechRow("Available Apertures", if (lens.availableApertures.isEmpty()) "Unknown" else lens.availableApertures.joinToString(", ") { "f/$it" })
                        TechRow("Available Focal Lengths", if (lens.availableFocalLengthsMm.isEmpty()) "Unknown" else lens.availableFocalLengthsMm.joinToString(", ") { "$it mm" })
                        TechRow("Optical Stabilization (OIS)", lens.opticalStabilizationModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        TechRow("Video Stabilization", lens.videoStabilizationModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        TechRow(
                            "Lens Distortion",
                            lens.distortionCoefficients?.let { "${lens.distortionSourceKey}: ${it.joinToString(", ")}" }
                                ?: "Not exposed"
                        )
                        if (lens.distortionCorrectionModes.isNotEmpty()) {
                            TechRow("Distortion Correction Modes", lens.distortionCorrectionModes.joinToString(", "))
                        }
                        lens.intrinsicCalibration?.let {
                            TechRow("Intrinsic Calibration", it.joinToString(", "))
                        }
                    }
                }

                camera.rawCapabilities?.let { raw ->
                    DiagnosticSection(title = "RAW Capabilities") {
                        CapabilityStatusRow(raw.rawSensorSupport)
                        TechRow("RAW Formats Present", raw.rawFormatsPresent.ifEmpty { listOf("None") }.joinToString(", "))
                        TechRow("Maximum RAW Output Size", raw.maxRawOutputSize ?: "None / Unknown")
                        ExpandableMonospaceList("RAW Output Resolutions", raw.rawOutputResolutions, previewCount = 6)
                        if (raw.maxResolutionRawOutputResolutions.isNotEmpty()) {
                            ExpandableMonospaceList("Max-Res RAW Resolutions", raw.maxResolutionRawOutputResolutions, previewCount = 6)
                        }
                        TechRow("Color Filter Arrangement", raw.colorFilterArrangement ?: "Unknown")
                        TechRow("Sensor White Level", raw.whiteLevel?.toString() ?: "Unknown")
                        CapabilityStatusRow(raw.dngCaptureFeasibility)
                        CapabilityStatusRow(raw.rawPlusJpegSimultaneousFeasibility)
                    }
                }

                camera.jpegAndPreview?.let { jp ->
                    DiagnosticSection(title = "JPEG & Preview Capabilities", initiallyExpanded = false) {
                        TechRow("Max Preview Resolution", jp.maxPreviewResolution)
                        TechRow("Max PRIVATE Resolution", jp.maxPrivateResolution ?: "Unknown")
                        CapabilityStatusRow(jp.highResolutionCapture)
                        ExpandableMonospaceList("JPEG Resolutions", jp.jpegResolutions, previewCount = 6)
                        if (jp.highResJpegResolutions.isNotEmpty()) {
                            ExpandableMonospaceList("High-Res JPEG Resolutions", jp.highResJpegResolutions, previewCount = 6)
                        }
                        if (jp.maxResolutionJpegResolutions.isNotEmpty()) {
                            ExpandableMonospaceList("Max-Res JPEG Resolutions", jp.maxResolutionJpegResolutions, previewCount = 6)
                        }
                        ExpandableMonospaceList("YUV_420_888 Resolutions", jp.yuv420888Resolutions, previewCount = 6)
                        ExpandableMonospaceList("PRIVATE Resolutions", jp.privateOutputResolutions, previewCount = 6)
                        if (jp.extraImageFormats.isNotEmpty()) {
                            TechRow("Other Output Formats", jp.extraImageFormats.joinToString(", "))
                        }
                        ExpandableMonospaceList("Supported Stream Combinations", jp.supportedStreamCombinations, previewCount = 5)
                    }
                }

                camera.colourAndProcessing?.let { cp ->
                    DiagnosticSection(title = "Colour & Processing", initiallyExpanded = false) {
                        TechRow("Colour Correction Modes", cp.colorCorrectionModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        cp.colorTemperatureRangeKelvin?.let { TechRow("CCT Range", it) }
                        TechRow("Aberration Correction Modes", cp.colorAberrationModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        TechRow("Noise Reduction Modes", cp.noiseReductionModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        TechRow("Edge Enhancement Modes", cp.edgeEnhancementModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        TechRow("Tone-Map Modes", cp.toneMapModes.ifEmpty { listOf("Unknown / None") }.joinToString(", "))
                        cp.toneMapMaxCurvePoints?.let { TechRow("Tone-Map Max Curve Points", it.toString()) }
                        CapabilityStatusRow(
                            CapabilityItem(
                                "Dynamic Range Profiles",
                                cp.dynamicRangeProfilesStatus,
                                cp.dynamicRangeProfiles.takeIf { it.isNotEmpty() }?.joinToString(", ")
                            )
                        )
                        CapabilityStatusRow(
                            CapabilityItem(
                                "Colour Space Profiles",
                                cp.colorSpaceProfilesStatus,
                                cp.colorSpaceProfiles.takeIf { it.isNotEmpty() }?.joinToString("\n")
                            )
                        )
                        if (cp.supportedExtensions.isNotEmpty()) {
                            TechRow("Camera2 Extensions", cp.supportedExtensions.joinToString(", "))
                        }
                        ExpandableMonospaceList("Available Request Keys", cp.availableRequestKeys, previewCount = 8)
                        ExpandableMonospaceList("Available Result Keys", cp.availableResultKeys, previewCount = 8)
                    }
                }

                if (camera.unknownOrInaccessibleFields.isNotEmpty() || camera.limitations.isNotEmpty()) {
                    DiagnosticSection(title = "Unknowns & Limitations", initiallyExpanded = false) {
                        if (camera.unknownOrInaccessibleFields.isNotEmpty()) {
                            ExpandableMonospaceList("Unknown / Inaccessible", camera.unknownOrInaccessibleFields, previewCount = 6)
                        }
                        if (camera.limitations.isNotEmpty()) {
                            ExpandableMonospaceList("Limitations", camera.limitations, previewCount = 6)
                        }
                    }
                }

                if (camera.physicalSubCameras.isNotEmpty()) {
                    Text(
                        text = "Physical Sub-Cameras (${camera.physicalSubCameras.size})",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    camera.physicalSubCameras.forEach { sub ->
                        CameraCard(camera = sub, initiallyExpanded = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniBadge(label: String, status: CapabilityStatus) {
    val (fg, bg) = when (status) {
        CapabilityStatus.SUPPORTED -> PixelColors.SupportedFg to PixelColors.SupportedBg
        CapabilityStatus.UNSUPPORTED -> PixelColors.UnsupportedFg to PixelColors.UnsupportedBg
        CapabilityStatus.UNKNOWN -> PixelColors.UnknownFg to PixelColors.UnknownBg
        CapabilityStatus.REQUIRES_RUNTIME_TESTING -> PixelColors.RuntimeTestFg to PixelColors.RuntimeTestBg
    }
    Text(
        text = label,
        color = fg,
        fontFamily = FontFamily.Monospace,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}
