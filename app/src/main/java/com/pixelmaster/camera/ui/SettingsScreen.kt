package com.pixelmaster.camera.ui

import android.os.Build
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelmaster.camera.camera.MasterColorMath
import com.pixelmaster.camera.data.ReportFormatter
import com.pixelmaster.camera.model.CaptureFormat
import com.pixelmaster.camera.model.CapturePipelineMode
import com.pixelmaster.camera.model.FlashMode
import com.pixelmaster.camera.model.GridOverlayMode
import com.pixelmaster.camera.model.IspProcessingMode
import com.pixelmaster.camera.model.ManualCameraSettings
import com.pixelmaster.camera.model.ResolvedPixelDevice
import com.pixelmaster.camera.model.RuntimeCameraProfile
import com.pixelmaster.camera.ui.components.BackArrowIcon
import com.pixelmaster.camera.ui.theme.PixelColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: ManualCameraSettings,
    profile: RuntimeCameraProfile?,
    identifiedPixel: ResolvedPixelDevice?,
    onBack: () -> Unit,
    onSetCaptureFormat: (CaptureFormat) -> Unit,
    onSetCapturePipeline: (CapturePipelineMode) -> Unit,
    onSetIspMode: (IspProcessingMode) -> Unit,
    onToggleUltraHdr: () -> Unit,
    onToggleHighRes: () -> Unit,
    onSetAspectRatio: (String) -> Unit,
    onSetJpegSize: (Size) -> Unit,
    onSetRawSize: (Size?) -> Unit,
    onSetFlashMode: (FlashMode) -> Unit,
    onSetGridMode: (GridOverlayMode) -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleZebras: () -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleLevel: () -> Unit,
    onResetManual: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    BackHandler(onBack = onBack)
    val streamPlan = remember(profile, settings) {
        profile?.let { MasterColorMath.resolveStreamPlan(it, settings) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = PixelColors.TextPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        BackArrowIcon(tint = PixelColors.TextPrimary)
                    }
                },
                title = {
                    Column {
                        Text("Camera Settings", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = if (profile != null && streamPlan != null) {
                                val modelTag = identifiedPixel?.spec?.marketName ?: "Pixel"
                                val subTag = profile.physicalCameraId?.let { " ($it)" } ?: ""
                                "$modelTag · Lens ${profile.cameraId}$subTag · ${streamPlan.aspectChoice.label} · ${streamPlan.jpegSize.width}×${streamPlan.jpegSize.height}"
                            } else {
                                identifiedPixel?.summaryBadge ?: "MasterCam Pro Preferences"
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "capture", contentType = "card") {
                SettingsGroupCard(title = "Capture & Output") {
                    Text("File format", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    val rawSupported = profile?.supportsRaw ?: false
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        CaptureFormat.entries.forEachIndexed { index, fmt ->
                            val enabled = fmt == CaptureFormat.JPEG || rawSupported
                            SegmentedButton(
                                selected = settings.captureFormat == fmt,
                                enabled = enabled,
                                onClick = { onSetCaptureFormat(fmt) },
                                shape = SegmentedButtonDefaults.itemShape(index, CaptureFormat.entries.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = PixelColors.Primary.copy(alpha = 0.28f),
                                    activeContentColor = PixelColors.Primary,
                                    inactiveContainerColor = Color(0x551F242E),
                                    inactiveContentColor = PixelColors.TextPrimary
                                )
                            ) {
                                Text(fmt.shortLabel, fontSize = 12.sp)
                            }
                        }
                    }
                    if (!rawSupported) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "RAW (DNG) is not exposed on the active lens.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (streamPlan != null) {
                        Spacer(Modifier.height(14.dp))
                        Text("Aspect ratio", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            streamPlan.availableAspects.forEach { aspect ->
                                OptionGlassChip(
                                    text = aspect.label,
                                    selected = aspect.id == streamPlan.aspectChoice.id,
                                    accentColor = if (aspect.isOpenGate) PixelColors.ProAmber else PixelColors.Primary,
                                    onClick = { onSetAspectRatio(aspect.id) }
                                )
                            }
                        }
                        if (streamPlan.aspectChoice.isOpenGate && profile != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Uncropped full active sensor readout (${profile.activeArrayWidth}×${profile.activeArrayHeight})",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        Text("Photo resolution", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            streamPlan.jpegChoicesForAspect.forEach { sz ->
                                val selected = sz.width == streamPlan.jpegSize.width &&
                                    sz.height == streamPlan.jpegSize.height
                                OptionGlassChip(
                                    text = "${sz.width}×${sz.height} · ${MasterColorMath.formatMegapixels(sz.width, sz.height)}",
                                    selected = selected,
                                    accentColor = PixelColors.Primary,
                                    onClick = { onSetJpegSize(sz) }
                                )
                            }
                        }

                        if (rawSupported && settings.captureFormat != CaptureFormat.JPEG &&
                            profile.availableRawSizes.size > 1
                        ) {
                            Spacer(Modifier.height(14.dp))
                            Text("RAW sensor resolution", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OptionGlassChip(
                                    text = "Auto (${streamPlan.rawSize?.let { "${it.width}×${it.height}" } ?: "--"})",
                                    selected = settings.rawSize == null,
                                    accentColor = PixelColors.ProAmber,
                                    onClick = { onSetRawSize(null) }
                                )
                                profile.availableRawSizes.forEach { sz ->
                                    val selected = settings.rawSize?.let {
                                        it.width == sz.width && it.height == sz.height
                                    } == true
                                    OptionGlassChip(
                                        text = "${sz.width}×${sz.height} · ${MasterColorMath.formatMegapixels(sz.width, sz.height)}",
                                        selected = selected,
                                        accentColor = PixelColors.ProAmber,
                                        onClick = { onSetRawSize(sz) }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text("Flash mode", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    val hasFlash = profile?.hasFlash ?: false
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        FlashMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = settings.flashMode == mode,
                                enabled = mode == FlashMode.OFF || hasFlash,
                                onClick = { onSetFlashMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index, FlashMode.entries.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = PixelColors.ProAmber.copy(alpha = 0.24f),
                                    activeContentColor = PixelColors.ProAmber,
                                    inactiveContainerColor = Color(0x551F242E),
                                    inactiveContentColor = PixelColors.TextPrimary
                                )
                            ) {
                                Text(mode.label, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            item(key = "computational", contentType = "card") {
                SettingsGroupCard(title = "Computational & Image Quality") {
                    val rawSupported = profile?.supportsRaw ?: false
                    Text("Capture pipeline", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        CapturePipelineMode.entries.forEachIndexed { index, pipe ->
                            val enabled = pipe == CapturePipelineMode.SINGLE || rawSupported
                            SegmentedButton(
                                selected = settings.capturePipeline == pipe,
                                enabled = enabled,
                                onClick = { onSetCapturePipeline(pipe) },
                                shape = SegmentedButtonDefaults.itemShape(index, CapturePipelineMode.entries.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = PixelColors.Primary.copy(alpha = 0.28f),
                                    activeContentColor = PixelColors.Primary,
                                    inactiveContainerColor = Color(0x551F242E),
                                    inactiveContentColor = PixelColors.TextPrimary
                                )
                            ) {
                                Text(pipe.shortLabel, fontSize = 11.5.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = when (settings.capturePipeline) {
                            CapturePipelineMode.SINGLE ->
                                "Standard single-frame Camera2 still capture."
                            CapturePipelineMode.RAW_STACK ->
                                "4-frame burst aligned in Bayer quads, merged using noise profile + Malvar 5×5 demosaic (0 EV DNG kept when RAW active)."
                            CapturePipelineMode.HDR_BRACKET ->
                                "3-frame -2/0/+2 EV bracket fused in linear light with highlight recovery (0 EV DNG kept when RAW active)."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )

                    GroupDivider()
                    Text("Hardware ISP detail mode", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        IspProcessingMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = settings.ispMode == mode,
                                onClick = { onSetIspMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index, IspProcessingMode.entries.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = PixelColors.ProAmber.copy(alpha = 0.24f),
                                    activeContentColor = PixelColors.ProAmber,
                                    inactiveContainerColor = Color(0x551F242E),
                                    inactiveContentColor = PixelColors.TextPrimary
                                )
                            ) {
                                Text(mode.shortLabel, fontSize = 12.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(settings.ispMode.subtitle, style = MaterialTheme.typography.bodySmall)

                    GroupDivider()
                    val api34Supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                    val hwJpegR = profile?.supportsHardwareJpegR == true
                    val gainmapReady = api34Supported && (hwJpegR || settings.capturePipeline != CapturePipelineMode.SINGLE)
                    SettingsSwitchRow(
                        title = "Ultra HDR Gainmap",
                        subtitle = when {
                            !api34Supported -> "Requires Android 14 (API 34+)"
                            hwJpegR && settings.capturePipeline == CapturePipelineMode.SINGLE ->
                                "Uses native Camera2 JPEG_R Ultra HDR on Single + synthesized Gainmap on bursts"
                            settings.capturePipeline == CapturePipelineMode.SINGLE ->
                                "Active when Capture pipeline is RAW Stack or HDR Bracket"
                            else -> "Embeds HDR headroom map for HDR displays on saved JPEGs"
                        },
                        checked = settings.ultraHdrEnabled,
                        enabled = api34Supported,
                        onToggle = onToggleUltraHdr
                    )
                    if (!gainmapReady && settings.ultraHdrEnabled && api34Supported) {
                        Text(
                            "Switch Capture pipeline to RAW Stack or HDR Bracket to embed Gainmaps.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (profile?.supportsUltraHighRes == true) {
                        GroupDivider()
                        val maxJpegLabel = profile.maxResJpegSizes.firstOrNull()?.let {
                            MasterColorMath.formatMegapixels(it.width, it.height)
                        } ?: "Max Res"
                        SettingsSwitchRow(
                            title = "Unbinned High-Res ($maxJpegLabel)",
                            subtitle = "Switches Capture pipeline to Single and captures unbinned sensor frames",
                            checked = settings.highResModeEnabled,
                            onToggle = onToggleHighRes
                        )
                    }
                }
            }

            item(key = "assists", contentType = "card") {
                SettingsGroupCard(title = "Pro Viewfinder Assists") {
                    SettingsSwitchRow(
                        title = "Live RGB & Luma Histogram",
                        subtitle = "Real-time tonal graph with shadow/highlight clip %",
                        checked = settings.showHistogram,
                        onToggle = onToggleHistogram
                    )
                    GroupDivider()
                    SettingsSwitchRow(
                        title = "Exposure Zebras",
                        subtitle = "Highlight overexposure stripes (>= 94% luminance)",
                        checked = settings.zebrasEnabled,
                        onToggle = onToggleZebras
                    )
                    GroupDivider()
                    SettingsSwitchRow(
                        title = "Focus Peaking",
                        subtitle = "Cyan edge assist for manual focus calibration",
                        checked = settings.focusPeakingEnabled,
                        onToggle = onTogglePeaking
                    )
                    GroupDivider()
                    SettingsSwitchRow(
                        title = "Horizon Level",
                        subtitle = "Gyro-damped pitch & roll balance line",
                        checked = settings.levelIndicatorEnabled,
                        onToggle = onToggleLevel
                    )
                    GroupDivider()
                    Spacer(Modifier.height(6.dp))
                    Text("Composition grid", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        GridOverlayMode.entries.forEachIndexed { index, grid ->
                            SegmentedButton(
                                selected = settings.gridMode == grid,
                                onClick = { onSetGridMode(grid) },
                                shape = SegmentedButtonDefaults.itemShape(index, GridOverlayMode.entries.size),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = PixelColors.Primary.copy(alpha = 0.28f),
                                    activeContentColor = PixelColors.Primary,
                                    inactiveContainerColor = Color(0x551F242E),
                                    inactiveContentColor = PixelColors.TextPrimary
                                )
                            ) {
                                Text(grid.label, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            item(key = "reset", contentType = "card") {
                SettingsGroupCard(title = "Pro Controls & Hardware") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onResetManual)
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Reset manual exposure & focus", style = MaterialTheme.typography.bodyMedium)
                            Text("Return ISO, shutter, focus, EV, and WB to Auto", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            text = "Reset",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PixelColors.ProAmber
                        )
                    }
                    identifiedPixel?.let { px ->
                        GroupDivider()
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Text("Detected Pixel Hardware", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${px.summaryBadge} · ${px.spec.rearOpticalSetup}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    profile?.maxAnalogIso?.let { maxAnalog ->
                        GroupDivider()
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Text("Sensor gain ceiling", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "True analog gain up to ISO $maxAnalog · higher ISOs apply digital amplification.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    GroupDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenDiagnostics)
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Camera2 Hardware Diagnostics", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Inspect capabilities & export ${identifiedPixel?.reportFileName ?: ReportFormatter.REPORT_FILE_NAME}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            text = "Open ›",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = PixelColors.Primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0x9E191E28), Color(0x8C11141B))
                )
            )
            .border(
                0.75.dp,
                Brush.verticalGradient(
                    listOf(Color(0x3DFFFFFF), Color(0x16FFFFFF))
                ),
                RoundedCornerShape(22.dp)
            )
            .padding(16.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) PixelColors.TextPrimary else PixelColors.TextSecondary
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = { if (enabled) onToggle() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = PixelColors.OnPrimary,
                checkedTrackColor = PixelColors.Primary,
                uncheckedThumbColor = PixelColors.TextSecondary,
                uncheckedTrackColor = PixelColors.SurfaceElevated
            )
        )
    }
}

@Composable
private fun OptionGlassChip(
    text: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.24f) else Color(0x551F242E),
        animationSpec = tween(180),
        label = "optChipBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.8f) else PixelColors.GlassBorder,
        animationSpec = tween(180),
        label = "optChipBorder"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) accentColor else PixelColors.TextPrimary,
        animationSpec = tween(180),
        label = "optChipFg"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.02f else 1.0f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "optChipScale"
    )
    Text(
        text = text,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = fg,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(0.75.dp, border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp)
    )
}

@Composable
private fun GroupDivider() {
    Box(modifier = Modifier.padding(vertical = 4.dp)) {
        HorizontalDivider(color = PixelColors.Outline.copy(alpha = 0.5f))
    }
}
