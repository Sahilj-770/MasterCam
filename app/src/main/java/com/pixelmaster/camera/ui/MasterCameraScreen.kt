package com.pixelmaster.camera.ui

import android.os.Build
import android.util.Size
import android.view.HapticFeedbackConstants
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.pixelmaster.camera.camera.GlViewfinderRenderer
import com.pixelmaster.camera.camera.MasterColorMath
import com.pixelmaster.camera.model.ActiveDialTab
import com.pixelmaster.camera.model.CaptureFormat
import com.pixelmaster.camera.model.CapturePipelineMode
import com.pixelmaster.camera.model.ColorGradingAdjustment
import com.pixelmaster.camera.model.FlashMode
import com.pixelmaster.camera.model.GridOverlayMode
import com.pixelmaster.camera.model.IspProcessingMode
import com.pixelmaster.camera.model.LensChoice
import com.pixelmaster.camera.model.LiveTelemetry
import com.pixelmaster.camera.model.ManualCameraSettings
import com.pixelmaster.camera.model.MasterColorProfile
import com.pixelmaster.camera.model.WhiteBalanceMode
import com.pixelmaster.camera.ui.components.CompositionGridOverlay
import com.pixelmaster.camera.ui.components.FlashBoltIcon
import com.pixelmaster.camera.ui.components.FlipCameraIcon
import com.pixelmaster.camera.ui.components.FocusReticleOverlay
import com.pixelmaster.camera.ui.components.HistogramOverlay
import com.pixelmaster.camera.ui.components.HorizonLevelOverlay
import com.pixelmaster.camera.ui.components.ProControlPanelCard
import com.pixelmaster.camera.ui.components.ProControlsStrip
import com.pixelmaster.camera.ui.components.SettingsGearIcon
import com.pixelmaster.camera.ui.components.StyleApertureIcon
import com.pixelmaster.camera.ui.theme.PixelColors
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun MasterCameraScreen(
    uiState: MasterCameraUiState,
    diagnosticState: DiagnosticUiState,
    glRenderer: GlViewfinderRenderer,
    snackbarHostState: SnackbarHostState,
    diagnosticSnackbarState: SnackbarHostState,
    onRequestPermission: () -> Unit,
    onOpenSettingsApp: () -> Unit,
    onCycleFormat: () -> Unit,
    onCyclePipeline: () -> Unit,
    onSetCaptureFormat: (CaptureFormat) -> Unit,
    onSetCapturePipeline: (CapturePipelineMode) -> Unit,
    onSetIspMode: (IspProcessingMode) -> Unit,
    onToggleUltraHdr: () -> Unit,
    onToggleHighRes: () -> Unit,
    onSetAspectRatio: (String) -> Unit,
    onSetJpegSize: (Size) -> Unit,
    onSetRawSize: (Size?) -> Unit,
    onCycleFlash: () -> Unit,
    onSetFlashMode: (FlashMode) -> Unit,
    onSetGridMode: (GridOverlayMode) -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleZebras: () -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleLevel: () -> Unit,
    onSelectLens: (LensChoice) -> Unit,
    onFlipCamera: () -> Unit,
    onSelectDialTab: (ActiveDialTab) -> Unit,
    onSetIso: (Int?) -> Unit,
    onSetShutter: (Long?) -> Unit,
    onSetFocus: (Float?) -> Unit,
    onSetEvSteps: (Int) -> Unit,
    onSetWbMode: (WhiteBalanceMode) -> Unit,
    onSetWbKelvin: (Int) -> Unit,
    onSelectColorProfile: (MasterColorProfile) -> Unit,
    onUpdateGrading: (ColorGradingAdjustment) -> Unit,
    onResetManual: () -> Unit,
    onViewfinderTap: (Float, Float) -> Unit,
    onCapture: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettingsPage: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onCloseOverlay: () -> Unit,
    onCloseToCamera: () -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onSaveDiagnosticsAs: () -> Unit
) {
    val overlay = uiState.activeOverlay
    val settingsBlurDp by animateDpAsState(
        targetValue = if (overlay == CameraOverlay.SETTINGS) 26.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.92f, stiffness = 360f),
        label = "settingsBlur"
    )
    val settingsScrimAlpha by animateFloatAsState(
        targetValue = if (overlay == CameraOverlay.SETTINGS) 0.42f else 0f,
        animationSpec = tween(220),
        label = "settingsScrim"
    )

    if (overlay == CameraOverlay.NONE && uiState.activeTab != ActiveDialTab.NONE) {
        BackHandler { onSelectDialTab(uiState.activeTab) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060709))
    ) {
        CameraViewfinderContent(
            uiState = uiState,
            glRenderer = glRenderer,
            snackbarHostState = snackbarHostState,
            backdropBlurDp = settingsBlurDp,
            settingsOpen = overlay == CameraOverlay.SETTINGS,
            onRequestPermission = onRequestPermission,
            onOpenSettingsApp = onOpenSettingsApp,
            onOpenSettingsPage = onOpenSettingsPage,
            onOpenDiagnostics = onOpenDiagnostics,
            onCycleFlash = onCycleFlash,
            onCycleFormat = onCycleFormat,
            onCyclePipeline = onCyclePipeline,
            onToggleHighRes = onToggleHighRes,
            onSelectLens = onSelectLens,
            onFlipCamera = onFlipCamera,
            onSelectDialTab = onSelectDialTab,
            onSetIso = onSetIso,
            onSetShutter = onSetShutter,
            onSetFocus = onSetFocus,
            onSetEvSteps = onSetEvSteps,
            onSetWbMode = onSetWbMode,
            onSetWbKelvin = onSetWbKelvin,
            onSelectColorProfile = onSelectColorProfile,
            onUpdateGrading = onUpdateGrading,
            onViewfinderTap = onViewfinderTap,
            onCapture = onCapture,
            onOpenGallery = onOpenGallery
        )

        if (settingsScrimAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = settingsScrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onCloseOverlay
                    )
            )
        }

        AnimatedVisibility(
            visible = overlay == CameraOverlay.SETTINGS,
            enter = fadeIn(tween(220)) +
                slideInVertically(spring(dampingRatio = 0.88f, stiffness = 380f)) { it / 14 } +
                scaleIn(animationSpec = spring(dampingRatio = 0.88f, stiffness = 380f), initialScale = 0.96f),
            exit = fadeOut(tween(150)) +
                slideOutVertically(tween(160)) { it / 16 } +
                scaleOut(animationSpec = tween(150), targetScale = 0.97f)
        ) {
            SettingsScreen(
                settings = uiState.settings,
                profile = uiState.activeProfile,
                identifiedPixel = uiState.identifiedPixel,
                onBack = onCloseOverlay,
                onSetCaptureFormat = onSetCaptureFormat,
                onSetCapturePipeline = onSetCapturePipeline,
                onSetIspMode = onSetIspMode,
                onToggleUltraHdr = onToggleUltraHdr,
                onToggleHighRes = onToggleHighRes,
                onSetAspectRatio = onSetAspectRatio,
                onSetJpegSize = onSetJpegSize,
                onSetRawSize = onSetRawSize,
                onSetFlashMode = onSetFlashMode,
                onSetGridMode = onSetGridMode,
                onToggleHistogram = onToggleHistogram,
                onToggleZebras = onToggleZebras,
                onTogglePeaking = onTogglePeaking,
                onToggleLevel = onToggleLevel,
                onResetManual = onResetManual,
                onOpenDiagnostics = onOpenDiagnostics
            )
        }

        AnimatedVisibility(
            visible = overlay == CameraOverlay.DIAGNOSTICS,
            enter = fadeIn(tween(200)) +
                slideInVertically(spring(dampingRatio = 0.90f, stiffness = 380f)) { it / 12 },
            exit = fadeOut(tween(150)) +
                slideOutVertically(tween(160)) { it / 12 }
        ) {
            BackHandler(onBack = onCloseOverlay)
            DiagnosticScreen(
                uiState = diagnosticState,
                snackbarHostState = diagnosticSnackbarState,
                onRequestPermission = onRequestPermission,
                onOpenSettings = onOpenSettingsApp,
                onRefresh = onRefreshDiagnostics,
                onExport = onExportDiagnostics,
                onSaveCopyAs = onSaveDiagnosticsAs,
                onClose = onCloseToCamera
            )
        }
    }
}

@Composable
private fun CameraViewfinderContent(
    uiState: MasterCameraUiState,
    glRenderer: GlViewfinderRenderer,
    snackbarHostState: SnackbarHostState,
    backdropBlurDp: Dp,
    settingsOpen: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettingsApp: () -> Unit,
    onOpenSettingsPage: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onCycleFlash: () -> Unit,
    onCycleFormat: () -> Unit,
    onCyclePipeline: () -> Unit,
    onToggleHighRes: () -> Unit,
    onSelectLens: (LensChoice) -> Unit,
    onFlipCamera: () -> Unit,
    onSelectDialTab: (ActiveDialTab) -> Unit,
    onSetIso: (Int?) -> Unit,
    onSetShutter: (Long?) -> Unit,
    onSetFocus: (Float?) -> Unit,
    onSetEvSteps: (Int) -> Unit,
    onSetWbMode: (WhiteBalanceMode) -> Unit,
    onSetWbKelvin: (Int) -> Unit,
    onSelectColorProfile: (MasterColorProfile) -> Unit,
    onUpdateGrading: (ColorGradingAdjustment) -> Unit,
    onViewfinderTap: (Float, Float) -> Unit,
    onCapture: () -> Unit,
    onOpenGallery: () -> Unit
) {
    val density = LocalDensity.current
    val backdropBlurPx = with(density) { backdropBlurDp.toPx() }
    val lensBlurDp by animateDpAsState(
        targetValue = if (uiState.isSwitchingCamera) 12.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.90f, stiffness = 400f),
        label = "lensBlur"
    )
    val lensBlurPx = with(density) { lensBlurDp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdropBlurPx > 0.5f) {
                    BlurEffect(backdropBlurPx, backdropBlurPx, TileMode.Clamp)
                } else {
                    null
                }
            }
            .background(Color(0xFF060709))
            .safeDrawingPadding()
    ) {
        if (!uiState.hasCameraPermission) {
            CameraPermissionGate(
                permissionRequestedOnce = uiState.permissionRequestedOnce,
                onRequestPermission = onRequestPermission,
                onOpenSettings = onOpenSettingsApp,
                onOpenDiagnostics = onOpenDiagnostics
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                val activeProfile = uiState.activeProfile
                val maxResChipLabel = activeProfile?.maxResJpegSizes?.firstOrNull()
                    ?: activeProfile?.maxResRawSizes?.firstOrNull()
                MinimalTopBar(
                    settings = uiState.settings,
                    supportsRaw = activeProfile?.supportsRaw == true,
                    hasFlash = activeProfile?.hasFlash == true,
                    supportsUltraHighRes = activeProfile?.supportsUltraHighRes == true,
                    maxResBadge = maxResChipLabel?.let {
                        val mp = ((it.width.toLong() * it.height.toLong()) / 1_000_000.0).toInt().coerceAtLeast(1)
                        "${mp}MP"
                    } ?: "MAX",
                    styleSelected = uiState.activeTab == ActiveDialTab.STYLE,
                    settingsOpen = settingsOpen,
                    onOpenSettings = onOpenSettingsPage,
                    onCycleFlash = onCycleFlash,
                    onCycleFormat = onCycleFormat,
                    onCyclePipeline = onCyclePipeline,
                    onToggleHighRes = onToggleHighRes,
                    onToggleStyle = { onSelectDialTab(ActiveDialTab.STYLE) }
                )

                // Steady crisp camera stage; floating Pro panel overlays the bottom without shrinking the preview
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val streamPlan = remember(uiState.activeProfile, uiState.settings) {
                        uiState.activeProfile?.let { MasterColorMath.resolveStreamPlan(it, uiState.settings) }
                    }
                    val previewSize = streamPlan?.previewSize ?: uiState.activeProfile?.previewSize
                    val sensorOri = uiState.activeProfile?.sensorOrientation ?: 90
                    val effectiveOri = (sensorOri + uiState.displayRotationDeg) % 360
                    val ratio = if (previewSize != null && previewSize.width > 0 && previewSize.height > 0) {
                        if (effectiveOri == 90 || effectiveOri == 270) {
                            previewSize.height.toFloat() / previewSize.width.toFloat()
                        } else {
                            previewSize.width.toFloat() / previewSize.height.toFloat()
                        }
                    } else {
                        0.75f
                    }.coerceIn(0.40f, 2.25f)

                    val targetFitW = minOf(maxWidth, maxHeight * ratio)
                    val targetFitH = targetFitW / ratio
                    val fitW by animateDpAsState(
                        targetValue = targetFitW,
                        animationSpec = spring(dampingRatio = 0.88f, stiffness = 400f),
                        label = "viewfinderW"
                    )
                    val fitH by animateDpAsState(
                        targetValue = targetFitH,
                        animationSpec = spring(dampingRatio = 0.88f, stiffness = 400f),
                        label = "viewfinderH"
                    )

                    var vpW by remember { mutableIntStateOf(0) }
                    var vpH by remember { mutableIntStateOf(0) }
                    var tapNorm by remember { mutableStateOf<Offset?>(null) }
                    var reticleVisible by remember { mutableStateOf(false) }
                    val shutterCurtainAlpha = remember { Animatable(0f) }

                    LaunchedEffect(uiState.capturePulseId) {
                        if (uiState.capturePulseId > 0) {
                            shutterCurtainAlpha.snapTo(0.78f)
                            shutterCurtainAlpha.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
                            )
                        }
                    }

                    LaunchedEffect(tapNorm, reticleVisible) {
                        if (reticleVisible) {
                            delay(1500)
                            reticleVisible = false
                        }
                    }

                    Box(
                        modifier = Modifier
                            .width(fitW)
                            .height(fitH)
                            .clipToBounds()
                            .background(Color.Black)
                            .onSizeChanged { sz ->
                                vpW = sz.width
                                vpH = sz.height
                            }
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    if (vpW > 0 && vpH > 0) {
                                        val nx = (offset.x / vpW).coerceIn(0f, 1f)
                                        val ny = (offset.y / vpH).coerceIn(0f, 1f)
                                        tapNorm = Offset(nx, ny)
                                        reticleVisible = true
                                        onViewfinderTap(nx, ny)
                                    }
                                }
                            }
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).apply {
                                    isOpaque = true
                                    surfaceTextureListener = glRenderer
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lensBlurPx > 0.5f) {
                                        BlurEffect(lensBlurPx, lensBlurPx, TileMode.Clamp)
                                    } else {
                                        null
                                    }
                                }
                        )

                        CompositionGridOverlay(mode = uiState.settings.gridMode)

                        if (uiState.settings.levelIndicatorEnabled) {
                            HorizonLevelOverlay(rollDeg = uiState.horizonRollDeg)
                        }

                        FocusReticleOverlay(
                            tapPointNormalized = tapNorm,
                            visible = reticleVisible,
                            viewportWidthPx = vpW,
                            viewportHeightPx = vpH
                        )

                        // Tactile shutter blink curtain
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = shutterCurtainAlpha.value }
                                .background(Color.Black)
                        )

                        // Minimal translucent Telemetry + Histogram HUD
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            TelemetryPill(
                                telemetry = uiState.telemetry,
                                settings = uiState.settings,
                                maxAnalogIso = uiState.activeProfile?.maxAnalogIso,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .padding(end = 8.dp)
                            )
                            AnimatedVisibility(
                                visible = uiState.settings.showHistogram,
                                enter = fadeIn(tween(180)) + scaleIn(animationSpec = spring(0.86f, 440f), initialScale = 0.94f),
                                exit = fadeOut(tween(140)) + scaleOut(animationSpec = tween(140), targetScale = 0.94f)
                            ) {
                                HistogramOverlay(histogram = uiState.histogram)
                            }
                        }

                        // Active-facing zoom pills fade smoothly out when a Pro dial sheet floats in
                        val activeFacing = uiState.selectedLens?.lensFacing
                        val facingLenses = remember(uiState.lenses, activeFacing) {
                            uiState.lenses.filter { it.lensFacing == activeFacing }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = facingLenses.size > 1 && uiState.activeTab == ActiveDialTab.NONE,
                            enter = fadeIn(tween(200)) + scaleIn(animationSpec = spring(0.84f, 440f), initialScale = 0.92f),
                            exit = fadeOut(tween(130)) + scaleOut(animationSpec = tween(130), targetScale = 0.92f),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp)
                        ) {
                            LensStrip(
                                lenses = facingLenses,
                                selectedLens = uiState.selectedLens,
                                onSelectLens = onSelectLens
                            )
                        }

                        if (!uiState.cameraError.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(20.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xDD281416))
                                    .border(0.75.dp, PixelColors.UnsupportedFg.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                    .padding(14.dp)
                            ) {
                                Text(
                                    text = uiState.cameraError,
                                    color = PixelColors.UnsupportedFg,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    // Floating frosted Pro panel slides up over bottom of fixed stage without shrinking the viewfinder
                    androidx.compose.animation.AnimatedVisibility(
                        visible = uiState.activeTab != ActiveDialTab.NONE,
                        enter = fadeIn(tween(180)) +
                            slideInVertically(spring(dampingRatio = 0.84f, stiffness = 420f)) { it / 3 } +
                            scaleIn(animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f), initialScale = 0.96f),
                        exit = fadeOut(tween(140)) +
                            slideOutVertically(tween(160)) { it / 4 } +
                            scaleOut(animationSpec = tween(140), targetScale = 0.97f),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        ProControlPanelCard(
                            profile = uiState.activeProfile,
                            settings = uiState.settings,
                            telemetry = uiState.telemetry,
                            activeTab = uiState.activeTab,
                            onSetIso = onSetIso,
                            onSetShutter = onSetShutter,
                            onSetFocus = onSetFocus,
                            onSetEvSteps = onSetEvSteps,
                            onSetWbMode = onSetWbMode,
                            onSetWbKelvin = onSetWbKelvin,
                            onSelectColorProfile = onSelectColorProfile,
                            onUpdateGrading = onUpdateGrading
                        )
                    }
                }

                // Fixed Pro strip + Bottom Shutter Deck (constant height)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xCC060709))
                            )
                        )
                        .padding(top = 6.dp)
                ) {
                    ProControlsStrip(
                        profile = uiState.activeProfile,
                        settings = uiState.settings,
                        telemetry = uiState.telemetry,
                        activeTab = uiState.activeTab,
                        onSelectTab = onSelectDialTab
                    )

                    val iconRot = when (uiState.deviceOrientationDeg) {
                        90 -> -90f
                        270 -> 90f
                        180 -> 180f
                        else -> 0f
                    }
                    BottomShutterDeck(
                        isCapturing = uiState.isCapturing,
                        capturePulseId = uiState.capturePulseId,
                        captureFormat = uiState.settings.captureFormat,
                        lastThumbnail = uiState.lastThumbnail,
                        hasSavedPhoto = uiState.lastSavedPhoto != null,
                        uiRotationDeg = iconRot,
                        onOpenGallery = onOpenGallery,
                        onCapture = onCapture,
                        onFlipCamera = onFlipCamera
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 56.dp)
        )
    }
}

@Composable
private fun MinimalTopBar(
    settings: ManualCameraSettings,
    supportsRaw: Boolean,
    hasFlash: Boolean,
    supportsUltraHighRes: Boolean,
    maxResBadge: String,
    styleSelected: Boolean,
    settingsOpen: Boolean,
    onOpenSettings: () -> Unit,
    onCycleFlash: () -> Unit,
    onCycleFormat: () -> Unit,
    onCyclePipeline: () -> Unit,
    onToggleHighRes: () -> Unit,
    onToggleStyle: () -> Unit
) {
    val gearAngle by animateFloatAsState(
        targetValue = if (settingsOpen) 45f else 0f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 380f),
        label = "gearSpin"
    )
    val flashBg by animateColorAsState(
        targetValue = if (settings.flashMode != FlashMode.OFF) PixelColors.ProAmber.copy(alpha = 0.22f) else Color.Transparent,
        animationSpec = tween(180),
        label = "flashBg"
    )
    val formatBg by animateColorAsState(
        targetValue = if (settings.captureFormat != CaptureFormat.JPEG) PixelColors.ProAmber.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f),
        animationSpec = tween(180),
        label = "formatBg"
    )
    val formatFg by animateColorAsState(
        targetValue = when {
            settings.captureFormat != CaptureFormat.JPEG -> PixelColors.ProAmber
            !supportsRaw -> PixelColors.TextSecondary.copy(alpha = 0.65f)
            else -> PixelColors.TextPrimary
        },
        animationSpec = tween(180),
        label = "formatFg"
    )
    val hasGrade = !settings.colorProfile.isNeutralWith(settings.grading)
    val styleBg by animateColorAsState(
        targetValue = when {
            styleSelected -> PixelColors.Primary.copy(alpha = 0.25f)
            hasGrade -> PixelColors.ProAmber.copy(alpha = 0.18f)
            else -> PixelColors.GlassBg
        },
        animationSpec = tween(180),
        label = "styleBg"
    )
    val styleBorder by animateColorAsState(
        targetValue = when {
            styleSelected -> PixelColors.Primary
            hasGrade -> PixelColors.ProAmber.copy(alpha = 0.5f)
            else -> PixelColors.GlassBorder
        },
        animationSpec = tween(180),
        label = "styleBorder"
    )
    val styleFg by animateColorAsState(
        targetValue = if (hasGrade) PixelColors.ProAmber else PixelColors.TextPrimary,
        animationSpec = tween(180),
        label = "styleFg"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Settings button
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(PixelColors.GlassBg)
                .border(0.75.dp, PixelColors.GlassBorder, CircleShape)
                .clickable(onClick = onOpenSettings),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.graphicsLayer { rotationZ = gearAngle }) {
                SettingsGearIcon(tint = PixelColors.TextPrimary, size = 18.dp)
            }
        }

        // Center: Flash + File Format compact glass pill
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(PixelColors.GlassBg)
                .border(0.75.dp, PixelColors.GlassBorder, RoundedCornerShape(50))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(flashBg)
                    .clickable(onClick = onCycleFlash),
                contentAlignment = Alignment.Center
            ) {
                FlashBoltIcon(
                    mode = settings.flashMode,
                    tint = when {
                        settings.flashMode != FlashMode.OFF -> PixelColors.ProAmber
                        !hasFlash -> PixelColors.TextSecondary.copy(alpha = 0.5f)
                        else -> PixelColors.TextPrimary
                    },
                    size = 17.dp
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(formatBg)
                    .clickable(onClick = onCycleFormat)
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = settings.captureFormat,
                    transitionSpec = {
                        val slide = spring<IntOffset>(dampingRatio = 0.86f, stiffness = 480f)
                        (fadeIn(tween(160)) + slideInVertically(slide) { it / 2 }) togetherWith
                            (fadeOut(tween(110)) + slideOutVertically(tween(120)) { -it / 2 })
                    },
                    label = "formatFlip"
                ) { fmt ->
                    Text(
                        text = fmt.shortLabel,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = formatFg
                    )
                }
            }
            val pipelineActive = settings.capturePipeline != CapturePipelineMode.SINGLE
            val pipelineBg by animateColorAsState(
                targetValue = if (pipelineActive) PixelColors.Primary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                animationSpec = tween(180),
                label = "pipeBg"
            )
            val pipelineFg by animateColorAsState(
                targetValue = when {
                    pipelineActive -> PixelColors.Primary
                    !supportsRaw -> PixelColors.TextSecondary.copy(alpha = 0.65f)
                    else -> PixelColors.TextPrimary
                },
                animationSpec = tween(180),
                label = "pipeFg"
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(pipelineBg)
                    .clickable(onClick = onCyclePipeline)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = settings.capturePipeline,
                    transitionSpec = {
                        val slide = spring<IntOffset>(dampingRatio = 0.86f, stiffness = 480f)
                        (fadeIn(tween(160)) + slideInVertically(slide) { it / 2 }) togetherWith
                            (fadeOut(tween(110)) + slideOutVertically(tween(120)) { -it / 2 })
                    },
                    label = "pipeFlip"
                ) { pipe ->
                    Text(
                        text = pipe.badge,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = pipelineFg
                    )
                }
            }
            if (supportsUltraHighRes) {
                val hiResActive = settings.highResModeEnabled
                val hiResBg by animateColorAsState(
                    targetValue = if (hiResActive) PixelColors.ProAmber.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                    animationSpec = tween(180),
                    label = "hiResBg"
                )
                val hiResFg by animateColorAsState(
                    targetValue = if (hiResActive) PixelColors.ProAmber else PixelColors.TextPrimary,
                    animationSpec = tween(180),
                    label = "hiResFg"
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(hiResBg)
                        .clickable(onClick = onToggleHighRes)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = maxResBadge,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = hiResFg
                    )
                }
            }
        }

        // Right: Master Style quick pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(styleBg)
                .border(0.75.dp, styleBorder, RoundedCornerShape(50))
                .clickable(onClick = onToggleStyle)
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            StyleApertureIcon(tint = styleFg, size = 15.dp)
            AnimatedContent(
                targetState = settings.colorProfile.displayName.substringAfter("Master ").substringAfter("Cinema "),
                transitionSpec = {
                    val slide = spring<IntOffset>(dampingRatio = 0.86f, stiffness = 480f)
                    (fadeIn(tween(160)) + slideInVertically(slide) { it / 2 }) togetherWith
                        (fadeOut(tween(110)) + slideOutVertically(tween(120)) { -it / 2 })
                },
                label = "styleLabel"
            ) { name ->
                Text(
                    text = name,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = styleFg
                )
            }
        }
    }
}

@Composable
private fun TelemetryPill(
    telemetry: LiveTelemetry,
    settings: ManualCameraSettings,
    maxAnalogIso: Int?,
    modifier: Modifier = Modifier
) {
    val iso = settings.iso ?: telemetry.iso
    val shutter = settings.exposureTimeNs ?: telemetry.exposureTimeNs
    val text = buildString {
        append(
            iso?.let {
                if (maxAnalogIso != null && it > maxAnalogIso) "ISO $it (D)" else "ISO $it"
            } ?: "ISO --"
        )
        append(" · ")
        append(shutter?.let(MasterColorMath::formatShutterShort) ?: "--")
        telemetry.aperture?.let {
            append(String.format(Locale.US, " · f/%.1f", it))
        }
    }
    Text(
        text = text,
        fontFamily = FontFamily.Monospace,
        fontSize = 10.5.sp,
        maxLines = 1,
        color = PixelColors.TextPrimary.copy(alpha = 0.92f),
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x6E0B0D11))
            .border(0.75.dp, PixelColors.GlassBorder, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
private fun LensStrip(
    lenses: List<LensChoice>,
    selectedLens: LensChoice?,
    onSelectLens: (LensChoice) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x880B0D11))
            .border(0.75.dp, PixelColors.GlassBorder, RoundedCornerShape(50))
            .padding(horizontal = 5.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        lenses.forEach { lens ->
            val selected = lens.id == selectedLens?.id
            val pillBg by animateColorAsState(
                targetValue = if (selected) PixelColors.ProAmber else Color.Transparent,
                animationSpec = tween(200),
                label = "lensPillBg"
            )
            val pillFg by animateColorAsState(
                targetValue = if (selected) Color(0xFF101216) else PixelColors.TextPrimary,
                animationSpec = tween(200),
                label = "lensPillFg"
            )
            val pillScale by animateFloatAsState(
                targetValue = if (selected) 1.04f else 1.0f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
                label = "lensPillScale"
            )
            Text(
                text = lens.label,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = pillFg,
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = pillScale
                        scaleY = pillScale
                    }
                    .clip(RoundedCornerShape(50))
                    .background(pillBg)
                    .clickable {
                        if (!selected) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onSelectLens(lens)
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun BottomShutterDeck(
    isCapturing: Boolean,
    capturePulseId: Int,
    captureFormat: CaptureFormat,
    lastThumbnail: android.graphics.Bitmap?,
    hasSavedPhoto: Boolean,
    uiRotationDeg: Float,
    onOpenGallery: () -> Unit,
    onCapture: () -> Unit,
    onFlipCamera: () -> Unit
) {
    val view = LocalView.current
    val rot by animateFloatAsState(
        targetValue = uiRotationDeg,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f),
        label = "uiRot"
    )
    val shutterPulseScale = remember { Animatable(1f) }
    LaunchedEffect(capturePulseId) {
        if (capturePulseId > 0) {
            shutterPulseScale.snapTo(0.84f)
            shutterPulseScale.animateTo(
                targetValue = 1.0f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f)
            )
        }
    }
    val captureScale by animateFloatAsState(
        targetValue = if (isCapturing) 0.92f else 1.0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 460f),
        label = "shutterScale"
    )
    val ringColor by animateColorAsState(
        targetValue = if (captureFormat != CaptureFormat.JPEG) PixelColors.ProAmber else Color.White.copy(alpha = 0.92f),
        animationSpec = tween(200),
        label = "ringColor"
    )
    val coreColor by animateColorAsState(
        targetValue = if (isCapturing) PixelColors.ProAmber else Color.White,
        animationSpec = tween(120),
        label = "coreColor"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Gallery thumbnail
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(PixelColors.GlassBg)
                .border(1.dp, PixelColors.GlassBorder, CircleShape)
                .graphicsLayer { rotationZ = rot }
                .clickable(enabled = hasSavedPhoto, onClick = onOpenGallery),
            contentAlignment = Alignment.Center
        ) {
            Crossfade(
                targetState = lastThumbnail,
                animationSpec = tween(220),
                label = "thumbFade"
            ) { bmp ->
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Last captured photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (hasSavedPhoto) "DNG" else "",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = PixelColors.TextSecondary
                        )
                    }
                }
            }
        }

        // Clean Samsung/Pixel tactile shutter
        Box(
            modifier = Modifier
                .size(70.dp)
                .graphicsLayer {
                    val s = captureScale * shutterPulseScale.value
                    scaleX = s
                    scaleY = s
                }
                .clip(CircleShape)
                .border(2.5.dp, ringColor, CircleShape)
                .padding(5.dp)
                .clip(CircleShape)
                .background(coreColor)
                .clickable(enabled = !isCapturing) {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onCapture()
                },
            contentAlignment = Alignment.Center
        ) {
            if (isCapturing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.4.dp,
                    color = Color(0xFF101216)
                )
            } else if (captureFormat != CaptureFormat.JPEG) {
                Text(
                    text = captureFormat.shortLabel,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF101216)
                )
            }
        }

        // Vector Flip camera icon
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(PixelColors.GlassBg)
                .border(1.dp, PixelColors.GlassBorder, CircleShape)
                .graphicsLayer { rotationZ = rot }
                .clickable(onClick = onFlipCamera),
            contentAlignment = Alignment.Center
        ) {
            FlipCameraIcon(tint = PixelColors.TextPrimary, size = 22.dp)
        }
    }
}

@Composable
private fun CameraPermissionGate(
    permissionRequestedOnce: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("MasterCam", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Camera permission is required to open the Camera2 viewfinder, read full sensor capabilities, and capture RAW/JPEG photos.",
            style = MaterialTheme.typography.bodyMedium,
            color = PixelColors.TextSecondary
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onRequestPermission,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PixelColors.Primary, contentColor = PixelColors.OnPrimary)
        ) {
            Text("Allow camera access")
        }
        if (permissionRequestedOnce) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onOpenSettings, shape = RoundedCornerShape(14.dp)) {
                Text("Open app settings", color = PixelColors.TextPrimary)
            }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onOpenDiagnostics, shape = RoundedCornerShape(14.dp)) {
            Text("Inspect limited hardware info", color = PixelColors.TextSecondary)
        }
    }
}
