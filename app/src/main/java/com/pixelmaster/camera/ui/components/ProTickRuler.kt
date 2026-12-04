package com.pixelmaster.camera.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.pixelmaster.camera.ui.theme.PixelColors
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Precision horizontal tick ruler with Apple-smooth spring snap and subtle mechanical detents.
 */
@Composable
fun ProTickRuler(
    valueFraction: Float,
    tickCount: Int,
    onFractionChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    majorEvery: Int = 4,
    accentColor: Color = PixelColors.ProAmber
) {
    val safeTicks = tickCount.coerceAtLeast(2)
    val clampedFraction = valueFraction.coerceIn(0f, 1f)
    val latestFraction by rememberUpdatedState(clampedFraction)
    val latestCallback by rememberUpdatedState(onFractionChange)
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val animFraction = remember { Animatable(clampedFraction) }
    var isDragging by remember { mutableStateOf(false) }
    var dragAccumulated by remember { mutableFloatStateOf(clampedFraction) }
    var lastHapticTick by remember { mutableIntStateOf((clampedFraction * (safeTicks - 1)).roundToInt()) }

    LaunchedEffect(clampedFraction) {
        if (!isDragging && abs(animFraction.targetValue - clampedFraction) > 0.0005f) {
            animFraction.animateTo(
                targetValue = clampedFraction,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = 480f)
            )
        }
        lastHapticTick = (clampedFraction * (safeTicks - 1)).roundToInt()
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerInput(safeTicks) {
                detectTapGestures { offset ->
                    val centerX = size.width / 2f
                    val spanPx = size.width * 0.72f
                    val delta = (offset.x - centerX) / spanPx
                    val next = (latestFraction + delta).coerceIn(0f, 1f)
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    latestCallback(next)
                }
            }
            .pointerInput(safeTicks) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        dragAccumulated = animFraction.value
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val sensitivity = size.width * 0.85f
                        dragAccumulated = (dragAccumulated - dragAmount / sensitivity).coerceIn(0f, 1f)
                        scope.launch { animFraction.snapTo(dragAccumulated) }
                        val tick = (dragAccumulated * (safeTicks - 1)).roundToInt()
                        if (tick != lastHapticTick) {
                            lastHapticTick = tick
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                        latestCallback(dragAccumulated)
                    },
                    onDragEnd = {
                        isDragging = false
                        scope.launch {
                            animFraction.animateTo(
                                targetValue = latestFraction,
                                animationSpec = spring(dampingRatio = 0.84f, stiffness = 520f)
                            )
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                        scope.launch {
                            animFraction.animateTo(
                                targetValue = latestFraction,
                                animationSpec = spring(dampingRatio = 0.84f, stiffness = 520f)
                            )
                        }
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val centerX = w / 2f
        val rulerSpan = w * 0.78f
        val spacing = rulerSpan / (safeTicks - 1).coerceAtLeast(1)
        val activeTickPos = animFraction.value.coerceIn(0f, 1f) * (safeTicks - 1)

        for (i in 0 until safeTicks) {
            val dx = (i - activeTickPos) * spacing
            val x = centerX + dx
            if (x < 6f || x > w - 6f) continue

            val edgeFade = (1f - (abs(dx) / (w * 0.52f))).coerceIn(0f, 1f)
            val isMajor = (i % majorEvery == 0) || i == 0 || i == safeTicks - 1
            val tickTop = if (isMajor) h * 0.24f else h * 0.42f
            val tickBottom = h * 0.78f
            val nearCenter = abs(dx) < spacing * 0.45f

            drawLine(
                color = if (nearCenter) accentColor else Color.White.copy(alpha = (if (isMajor) 0.72f else 0.34f) * edgeFade),
                start = Offset(x, tickTop),
                end = Offset(x, tickBottom),
                strokeWidth = if (isMajor) 1.7.dp.toPx() else 1.1.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        drawLine(
            color = accentColor,
            start = Offset(centerX, h * 0.10f),
            end = Offset(centerX, h * 0.88f),
            strokeWidth = 2.4.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun ProDiscreteRuler(
    selectedIndex: Int,
    itemCount: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    majorEvery: Int = 3,
    accentColor: Color = PixelColors.ProAmber
) {
    val count = itemCount.coerceAtLeast(1)
    val fraction = if (count <= 1) 0f else selectedIndex.coerceIn(0, count - 1) / (count - 1).toFloat()
    ProTickRuler(
        valueFraction = fraction,
        tickCount = count.coerceAtLeast(2),
        majorEvery = majorEvery,
        accentColor = accentColor,
        modifier = modifier,
        onFractionChange = { f ->
            val idx = if (count <= 1) 0 else (f * (count - 1)).roundToInt().coerceIn(0, count - 1)
            onSelectIndex(idx)
        }
    )
}
