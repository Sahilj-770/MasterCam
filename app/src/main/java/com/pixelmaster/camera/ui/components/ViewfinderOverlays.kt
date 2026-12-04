package com.pixelmaster.camera.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pixelmaster.camera.model.GridOverlayMode
import com.pixelmaster.camera.ui.theme.PixelColors
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CompositionGridOverlay(
    mode: GridOverlayMode,
    modifier: Modifier = Modifier
) {
    var activeMode by remember { mutableStateOf(mode) }
    if (mode != GridOverlayMode.OFF) activeMode = mode
    val gridAlpha by animateFloatAsState(
        targetValue = if (mode == GridOverlayMode.OFF) 0f else 0.24f,
        animationSpec = tween(220),
        label = "gridAlpha"
    )
    if (gridAlpha <= 0.005f || activeMode == GridOverlayMode.OFF) return
    Canvas(modifier = modifier.fillMaxSize()) {
        val lineColor = Color.White.copy(alpha = gridAlpha)
        val stroke = 1.dp.toPx()
        val (r1, r2) = if (activeMode == GridOverlayMode.GOLDEN) 0.382f to 0.618f else 0.3333f to 0.6667f

        drawLine(lineColor, Offset(size.width * r1, 0f), Offset(size.width * r1, size.height), stroke)
        drawLine(lineColor, Offset(size.width * r2, 0f), Offset(size.width * r2, size.height), stroke)
        drawLine(lineColor, Offset(0f, size.height * r1), Offset(size.width, size.height * r1), stroke)
        drawLine(lineColor, Offset(0f, size.height * r2), Offset(size.width, size.height * r2), stroke)
    }
}

@Composable
fun HorizonLevelOverlay(
    rollDeg: Float,
    modifier: Modifier = Modifier
) {
    val smoothRoll by animateFloatAsState(
        targetValue = rollDeg.coerceIn(-45f, 45f),
        animationSpec = spring(dampingRatio = 0.90f, stiffness = 420f),
        label = "horizonRoll"
    )
    val isLevel = abs(smoothRoll) <= 1.0f
    val color by animateColorAsState(
        targetValue = if (isLevel) PixelColors.SupportedFg else Color.White.copy(alpha = 0.72f),
        animationSpec = tween(180),
        label = "horizonColor"
    )
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(width = 110.dp, height = 24.dp)
                .graphicsLayer { rotationZ = smoothRoll }
        ) {
            val midY = size.height / 2f
            val center = size.width / 2f
            val stroke = if (isLevel) 2.dp.toPx() else 1.4.dp.toPx()
            drawLine(color, Offset(0f, midY), Offset(center - 14.dp.toPx(), midY), stroke)
            drawLine(color, Offset(center + 14.dp.toPx(), midY), Offset(size.width, midY), stroke)
            drawCircle(color, radius = 2.5.dp.toPx(), center = Offset(center, midY))
        }
    }
}

@Composable
fun FocusReticleOverlay(
    tapPointNormalized: Offset?,
    visible: Boolean,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    modifier: Modifier = Modifier
) {
    val active = visible && tapPointNormalized != null
    val alpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(220),
        label = "reticleAlpha"
    )
    val scale by animateFloatAsState(
        targetValue = if (active) 1.0f else 1.24f,
        animationSpec = spring(dampingRatio = 0.76f, stiffness = 460f),
        label = "reticleScale"
    )
    if (alpha <= 0.01f || tapPointNormalized == null || viewportWidthPx <= 0 || viewportHeightPx <= 0) return

    val reticleSizePx = with(LocalDensity.current) { 64.dp.toPx() }
    val xPx = (tapPointNormalized.x * viewportWidthPx - reticleSizePx / 2f).roundToInt()
    val yPx = (tapPointNormalized.y * viewportHeightPx - reticleSizePx / 2f).roundToInt()

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .offset { IntOffset(xPx, yPx) }
                .size(64.dp)
                .graphicsLayer {
                    this.alpha = alpha
                    scaleX = scale
                    scaleY = scale
                }
        ) {
            val r = size.minDimension / 2f
            drawCircle(
                color = PixelColors.RuntimeTestFg,
                radius = r - 2.dp.toPx(),
                style = Stroke(width = 1.6.dp.toPx())
            )
            drawCircle(
                color = PixelColors.RuntimeTestFg.copy(alpha = 0.7f),
                radius = 2.5.dp.toPx()
            )
        }
    }
}
