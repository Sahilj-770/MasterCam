package com.pixelmaster.camera.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelmaster.camera.camera.MasterColorMath
import com.pixelmaster.camera.model.ActiveDialTab
import com.pixelmaster.camera.model.ColorGradingAdjustment
import com.pixelmaster.camera.model.LiveTelemetry
import com.pixelmaster.camera.model.ManualCameraSettings
import com.pixelmaster.camera.model.MasterColorProfile
import com.pixelmaster.camera.model.RuntimeCameraProfile
import com.pixelmaster.camera.model.WhiteBalanceMode
import com.pixelmaster.camera.ui.theme.PixelColors
import java.util.Locale
import kotlin.math.roundToInt

private enum class StyleMetric(val label: String) {
    CONTRAST("Contrast"),
    SATURATION("Saturation"),
    WARMTH("Warmth"),
    VIGNETTE("Vignette")
}

/**
 * Floating translucent frosted glass sheet rendered over the lower edge of the steady
 * camera stage when a Pro parameter tab is active (never resizing the viewfinder).
 */
@Composable
fun ProControlPanelCard(
    profile: RuntimeCameraProfile?,
    settings: ManualCameraSettings,
    telemetry: LiveTelemetry,
    activeTab: ActiveDialTab,
    onSetIso: (Int?) -> Unit,
    onSetShutter: (Long?) -> Unit,
    onSetFocus: (Float?) -> Unit,
    onSetEvSteps: (Int) -> Unit,
    onSetWbMode: (WhiteBalanceMode) -> Unit,
    onSetWbKelvin: (Int) -> Unit,
    onSelectColorProfile: (MasterColorProfile) -> Unit,
    onUpdateGrading: (ColorGradingAdjustment) -> Unit,
    modifier: Modifier = Modifier
) {
    val lastVisibleTab = remember { mutableStateOf(ActiveDialTab.ISO) }
    if (activeTab != ActiveDialTab.NONE) {
        lastVisibleTab.value = activeTab
    }
    val shownTab = if (activeTab != ActiveDialTab.NONE) activeTab else lastVisibleTab.value

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xD2151922), Color(0xE20B0E14))
                )
            )
            .border(
                0.75.dp,
                Brush.verticalGradient(
                    listOf(Color(0x42FFFFFF), Color(0x16FFFFFF))
                ),
                RoundedCornerShape(22.dp)
            )
            .pointerInput(Unit) {
                detectTapGestures { /* consume touches so card gaps never trigger tap-to-focus */ }
            }
            .animateContentSize(
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f)
            )
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        AnimatedContent(
            targetState = shownTab,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                val slideSpec = spring<androidx.compose.ui.unit.IntOffset>(
                    dampingRatio = 0.88f,
                    stiffness = 460f
                )
                (fadeIn(tween(180)) + slideInHorizontally(slideSpec) { w -> if (forward) w / 6 else -w / 6 }) togetherWith
                    (fadeOut(tween(130)) + slideOutHorizontally(tween(150)) { w -> if (forward) -w / 6 else w / 6 })
            },
            label = "proDialTab"
        ) { tab ->
            when (tab) {
                ActiveDialTab.ISO -> IsoRulerPanel(profile, settings.iso, telemetry.iso, onSetIso)
                ActiveDialTab.SHUTTER -> ShutterRulerPanel(profile, settings.exposureTimeNs, telemetry.exposureTimeNs, onSetShutter)
                ActiveDialTab.FOCUS -> FocusRulerPanel(profile, settings.focusDistanceDiopters, onSetFocus)
                ActiveDialTab.WB -> WhiteBalanceRulerPanel(profile, settings.wbMode, settings.wbKelvin, onSetWbMode, onSetWbKelvin)
                ActiveDialTab.EV -> EvRulerPanel(profile, settings.evCompensationSteps, !settings.isFullyAutoExposure(), onSetEvSteps)
                ActiveDialTab.STYLE -> StyleStudioPanel(settings.colorProfile, settings.grading, onSelectColorProfile, onUpdateGrading)
                ActiveDialTab.NONE -> Unit
            }
        }
    }
}

@Composable
fun ProControlsStrip(
    profile: RuntimeCameraProfile?,
    settings: ManualCameraSettings,
    telemetry: LiveTelemetry,
    activeTab: ActiveDialTab,
    onSelectTab: (ActiveDialTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProStripItem(
            label = "ISO",
            value = settings.iso?.toString() ?: (telemetry.iso?.toString() ?: "Auto"),
            selected = activeTab == ActiveDialTab.ISO,
            isManual = settings.iso != null,
            onClick = { onSelectTab(ActiveDialTab.ISO) },
            modifier = Modifier.weight(1f)
        )
        ProStripItem(
            label = "SPEED",
            value = settings.exposureTimeNs?.let(MasterColorMath::formatShutterShort)
                ?: (telemetry.exposureTimeNs?.let(MasterColorMath::formatShutterShort) ?: "Auto"),
            selected = activeTab == ActiveDialTab.SHUTTER,
            isManual = settings.exposureTimeNs != null,
            onClick = { onSelectTab(ActiveDialTab.SHUTTER) },
            modifier = Modifier.weight(1f)
        )
        ProStripItem(
            label = "FOCUS",
            value = MasterColorMath.formatFocusShort(settings.focusDistanceDiopters),
            selected = activeTab == ActiveDialTab.FOCUS,
            isManual = settings.focusDistanceDiopters != null,
            onClick = { onSelectTab(ActiveDialTab.FOCUS) },
            modifier = Modifier.weight(1f)
        )
        ProStripItem(
            label = "WB",
            value = if (settings.wbMode == WhiteBalanceMode.KELVIN) "${settings.wbKelvin}K" else settings.wbMode.label,
            selected = activeTab == ActiveDialTab.WB,
            isManual = settings.wbMode != WhiteBalanceMode.AUTO,
            onClick = { onSelectTab(ActiveDialTab.WB) },
            modifier = Modifier.weight(1f)
        )
        ProStripItem(
            label = "EV",
            value = formatEvValue(profile, settings.evCompensationSteps),
            selected = activeTab == ActiveDialTab.EV,
            isManual = settings.evCompensationSteps != 0,
            onClick = { onSelectTab(ActiveDialTab.EV) },
            modifier = Modifier.weight(1f)
        )
        ProStripItem(
            label = "STYLE",
            value = settings.colorProfile.displayName.substringAfter("Master ").substringAfter("Cinema "),
            selected = activeTab == ActiveDialTab.STYLE,
            isManual = !settings.colorProfile.isNeutralWith(settings.grading),
            onClick = { onSelectTab(ActiveDialTab.STYLE) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ProStripItem(
    label: String,
    value: String,
    selected: Boolean,
    isManual: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (selected) PixelColors.ProAmber.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = tween(180),
        label = "stripBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) PixelColors.ProAmber.copy(alpha = 0.65f) else Color.Transparent,
        animationSpec = tween(180),
        label = "stripBorder"
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected || isManual) PixelColors.ProAmber else PixelColors.TextSecondary,
        animationSpec = tween(180),
        label = "stripLabel"
    )
    val valueColor by animateColorAsState(
        targetValue = if (isManual) PixelColors.ProAmber else PixelColors.TextPrimary,
        animationSpec = tween(180),
        label = "stripVal"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 1.0f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "stripScale"
    )
    val dotScale by animateFloatAsState(
        targetValue = if (isManual) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
        label = "dotScale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(0.75.dp, border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (dotScale > 0.05f) {
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .graphicsLayer {
                            scaleX = dotScale
                            scaleY = dotScale
                        }
                        .clip(CircleShape)
                        .background(PixelColors.ProAmber)
                )
            }
            Text(
                text = label,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
                color = labelColor,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = if (isManual || selected) FontWeight.SemiBold else FontWeight.Normal,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun IsoRulerPanel(
    profile: RuntimeCameraProfile?,
    selectedIso: Int?,
    liveIso: Int?,
    onSetIso: (Int?) -> Unit
) {
    val range = profile?.isoRange
    if (profile == null || !profile.supportsManualSensor || range == null) {
        UnsupportedNotice("Manual ISO requires MANUAL_SENSOR (unsupported on this lens).")
        return
    }
    val stops = remember(range) { MasterColorMath.buildIsoStops(range.lower, range.upper) }
    val currentIdx = selectedIso?.let { iso -> stops.indexOfFirst { it >= iso }.takeIf { it >= 0 } ?: stops.lastIndex }
        ?: liveIso?.let { iso -> stops.indexOfFirst { it >= iso }.takeIf { it >= 0 } ?: 0 }
        ?: 0

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RulerHeader(
            title = "ISO",
            value = selectedIso?.toString() ?: "Auto${liveIso?.let { " ($it)" } ?: ""}",
            isManual = selectedIso != null,
            onAuto = { onSetIso(null) }
        )
        ProDiscreteRuler(
            selectedIndex = currentIdx,
            itemCount = stops.size,
            onSelectIndex = { idx -> onSetIso(stops[idx]) }
        )
    }
}

@Composable
private fun ShutterRulerPanel(
    profile: RuntimeCameraProfile?,
    selectedNs: Long?,
    liveNs: Long?,
    onSetShutter: (Long?) -> Unit
) {
    val range = profile?.exposureRangeNs
    if (profile == null || !profile.supportsManualSensor || range == null) {
        UnsupportedNotice("Manual shutter requires MANUAL_SENSOR (unsupported on this lens).")
        return
    }
    val stops = remember(range) { MasterColorMath.buildShutterStopsNs(range.lower, range.upper) }
    val currentIdx = selectedNs?.let { ns -> stops.indexOfFirst { it >= ns }.takeIf { it >= 0 } ?: stops.lastIndex }
        ?: liveNs?.let { ns -> stops.indexOfFirst { it >= ns }.takeIf { it >= 0 } ?: 0 }
        ?: 0

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RulerHeader(
            title = "SHUTTER SPEED",
            value = selectedNs?.let(MasterColorMath::formatShutterShort)
                ?: "Auto${liveNs?.let { " (${MasterColorMath.formatShutterShort(it)})" } ?: ""}",
            isManual = selectedNs != null,
            onAuto = { onSetShutter(null) }
        )
        ProDiscreteRuler(
            selectedIndex = currentIdx,
            itemCount = stops.size,
            onSelectIndex = { idx -> onSetShutter(stops[idx]) }
        )
    }
}

@Composable
private fun FocusRulerPanel(
    profile: RuntimeCameraProfile?,
    focusDiopters: Float?,
    onSetFocus: (Float?) -> Unit
) {
    if (profile == null || profile.minFocusDistance <= 0f) {
        UnsupportedNotice("Fixed-focus lens; manual focus distance unavailable.")
        return
    }
    val maxD = profile.minFocusDistance
    val fraction = ((focusDiopters ?: 0f) / maxD).coerceIn(0f, 1f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RulerHeader(
            title = if (profile.focusCalibrated) "MANUAL FOCUS" else "FOCUS (RELATIVE)",
            value = MasterColorMath.formatFocusShort(focusDiopters),
            isManual = focusDiopters != null,
            autoLabel = "AF",
            onAuto = { onSetFocus(null) }
        )
        ProTickRuler(
            valueFraction = fraction,
            tickCount = 33,
            majorEvery = 8,
            onFractionChange = { f -> onSetFocus((f * maxD).coerceIn(0f, maxD)) }
        )
    }
}

@Composable
private fun WhiteBalanceRulerPanel(
    profile: RuntimeCameraProfile?,
    wbMode: WhiteBalanceMode,
    kelvin: Int,
    onSetWbMode: (WhiteBalanceMode) -> Unit,
    onSetWbKelvin: (Int) -> Unit
) {
    val canKelvin = profile?.supportsCctKelvin == true || profile?.supportsManualPostProcessing == true
    val minK = profile?.cctRange?.lower ?: 2300
    val maxK = profile?.cctRange?.upper ?: 8500
    val displayKelvin = when (wbMode) {
        WhiteBalanceMode.DAYLIGHT -> 5500
        WhiteBalanceMode.CLOUDY -> 6500
        WhiteBalanceMode.FLUORESCENT -> 4000
        WhiteBalanceMode.TUNGSTEN -> 3200
        WhiteBalanceMode.AUTO, WhiteBalanceMode.KELVIN -> kelvin
    }
    val fraction = ((displayKelvin - minK).toFloat() / (maxK - minK).coerceAtLeast(1)).coerceIn(0f, 1f)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RulerHeader(
            title = "WHITE BALANCE",
            value = if (wbMode == WhiteBalanceMode.KELVIN) "${kelvin}K" else wbMode.label,
            isManual = wbMode != WhiteBalanceMode.AUTO,
            onAuto = { onSetWbMode(WhiteBalanceMode.AUTO) }
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                WhiteBalanceMode.AUTO,
                WhiteBalanceMode.DAYLIGHT,
                WhiteBalanceMode.CLOUDY,
                WhiteBalanceMode.FLUORESCENT,
                WhiteBalanceMode.TUNGSTEN
            ).forEach { mode ->
                GlassChip(mode.label, wbMode == mode) { onSetWbMode(mode) }
            }
        }
        if (canKelvin) {
            ProTickRuler(
                valueFraction = fraction,
                tickCount = 32,
                majorEvery = 5,
                onFractionChange = { f ->
                    val raw = minK + f * (maxK - minK)
                    val snapped = ((raw / 100f).roundToInt() * 100).coerceIn(minK, maxK)
                    onSetWbKelvin(snapped)
                }
            )
        }
    }
}

@Composable
private fun EvRulerPanel(
    profile: RuntimeCameraProfile?,
    steps: Int,
    manualAeLocked: Boolean,
    onSetEvSteps: (Int) -> Unit
) {
    val range = profile?.aeCompRange
    if (range == null || range.lower == range.upper) {
        UnsupportedNotice("Exposure compensation unavailable on this lens.")
        return
    }
    val total = (range.upper - range.lower) + 1
    val idx = (steps - range.lower).coerceIn(0, total - 1)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RulerHeader(
            title = "EXPOSURE BIAS",
            value = if (manualAeLocked) "Manual AE" else formatEvValue(profile, steps),
            isManual = steps != 0,
            autoLabel = "0.0",
            onAuto = { onSetEvSteps(0) }
        )
        if (manualAeLocked) {
            UnsupportedNotice("EV bias applies in Auto exposure mode. Reset ISO/Shutter to adjust EV.")
        } else {
            ProDiscreteRuler(
                selectedIndex = idx,
                itemCount = total,
                majorEvery = 3,
                onSelectIndex = { i -> onSetEvSteps(range.lower + i) }
            )
        }
    }
}

@Composable
private fun StyleStudioPanel(
    selectedProfile: MasterColorProfile,
    grading: ColorGradingAdjustment,
    onSelectProfile: (MasterColorProfile) -> Unit,
    onUpdateGrading: (ColorGradingAdjustment) -> Unit
) {
    var activeMetric by rememberSaveable { mutableStateOf(StyleMetric.CONTRAST) }
    val effectiveMetric = if (selectedProfile.monochrome && activeMetric == StyleMetric.SATURATION) {
        StyleMetric.CONTRAST
    } else activeMetric

    val (fraction, displayVal, applyFraction) = when (effectiveMetric) {
        StyleMetric.CONTRAST -> Triple(
            (grading.contrastOffset + 0.25f) / 0.50f,
            String.format(Locale.US, "%+.0f", grading.contrastOffset * 100f),
            { f: Float -> onUpdateGrading(grading.copy(contrastOffset = f * 0.50f - 0.25f)) }
        )
        StyleMetric.SATURATION -> Triple(
            (grading.saturationOffset + 0.35f) / 0.70f,
            String.format(Locale.US, "%+.0f", grading.saturationOffset * 100f),
            { f: Float -> onUpdateGrading(grading.copy(saturationOffset = f * 0.70f - 0.35f)) }
        )
        StyleMetric.WARMTH -> Triple(
            (grading.warmthOffset + 0.20f) / 0.40f,
            String.format(Locale.US, "%+.0f", grading.warmthOffset * 100f),
            { f: Float -> onUpdateGrading(grading.copy(warmthOffset = f * 0.40f - 0.20f)) }
        )
        StyleMetric.VIGNETTE -> Triple(
            grading.vignetteOffset / 0.35f,
            String.format(Locale.US, "+%.0f", grading.vignetteOffset * 100f),
            { f: Float -> onUpdateGrading(grading.copy(vignetteOffset = f * 0.35f)) }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RulerHeader(
            title = "MASTER COLOUR · ${selectedProfile.displayName.uppercase(Locale.US)}",
            value = "${effectiveMetric.label} $displayVal",
            isManual = !selectedProfile.isNeutralWith(grading),
            autoLabel = "Reset",
            onAuto = {
                onSelectProfile(MasterColorProfile.PIXEL_NATURAL)
                onUpdateGrading(ColorGradingAdjustment())
            }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MasterColorProfile.entries.forEach { profile ->
                GlassChip(profile.displayName, profile == selectedProfile) {
                    onSelectProfile(profile)
                }
            }
        }

        // Single-metric selector + one sleek tick ruler (keeps viewfinder huge)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StyleMetric.entries
                .filterNot { selectedProfile.monochrome && it == StyleMetric.SATURATION }
                .forEach { metric ->
                    val selected = metric == effectiveMetric
                    Text(
                        text = metric.label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) PixelColors.ProAmber else PixelColors.TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) PixelColors.ProAmber.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { activeMetric = metric }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
        }

        ProTickRuler(
            valueFraction = fraction.coerceIn(0f, 1f),
            tickCount = 29,
            majorEvery = 7,
            accentColor = PixelColors.Primary,
            onFractionChange = applyFraction
        )
    }
}

@Composable
private fun RulerHeader(
    title: String,
    value: String,
    isManual: Boolean,
    autoLabel: String = "Auto",
    onAuto: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                color = PixelColors.TextSecondary
            )
            if (isManual) {
                Text(
                    text = autoLabel,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PixelColors.ProAmber,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(PixelColors.ProAmber.copy(alpha = 0.15f))
                        .clickable(onClick = onAuto)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isManual) PixelColors.ProAmber else PixelColors.TextPrimary
        )
    }
}

@Composable
private fun GlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (selected) PixelColors.ProAmber else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(180),
        label = "chipBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) PixelColors.ProAmber else PixelColors.GlassBorder,
        animationSpec = tween(180),
        label = "chipBorder"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) Color(0xFF101216) else PixelColors.TextPrimary,
        animationSpec = tween(180),
        label = "chipFg"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 1.0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
        label = "chipScale"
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
            .padding(horizontal = 11.dp, vertical = 5.dp)
    )
}

@Composable
private fun UnsupportedNotice(message: String) {
    Text(
        text = message,
        fontSize = 12.sp,
        color = PixelColors.TextSecondary
    )
}

private fun formatEvValue(profile: RuntimeCameraProfile?, steps: Int): String {
    val step = profile?.aeCompStep
    if (steps == 0) return "0.0"
    return if (step != null && step.denominator != 0) {
        String.format(Locale.US, "%+.1f", steps * step.toDouble())
    } else {
        String.format(Locale.US, "%+d", steps)
    }
}
