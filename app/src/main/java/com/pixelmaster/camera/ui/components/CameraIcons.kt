package com.pixelmaster.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixelmaster.camera.model.FlashMode
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SettingsGearIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val rOuter = this.size.minDimension * 0.36f
        val rInner = this.size.minDimension * 0.16f
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(color = tint, radius = rOuter * 0.78f, center = c, style = stroke)
        drawCircle(color = tint, radius = rInner, center = c, style = stroke)
        for (i in 0 until 8) {
            val angle = Math.toRadians(i * 45.0)
            val p1 = Offset(
                c.x + (rOuter * 0.78f * cos(angle)).toFloat(),
                c.y + (rOuter * 0.78f * sin(angle)).toFloat()
            )
            val p2 = Offset(
                c.x + (rOuter * 1.12f * cos(angle)).toFloat(),
                c.y + (rOuter * 1.12f * sin(angle)).toFloat()
            )
            drawLine(color = tint, start = p1, end = p2, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

@Composable
fun FlashBoltIcon(
    mode: FlashMode,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 19.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val bolt = Path().apply {
            moveTo(w * 0.56f, h * 0.12f)
            lineTo(w * 0.28f, h * 0.54f)
            lineTo(w * 0.50f, h * 0.54f)
            lineTo(w * 0.42f, h * 0.88f)
            lineTo(w * 0.74f, h * 0.44f)
            lineTo(w * 0.52f, h * 0.44f)
            close()
        }
        if (mode == FlashMode.TORCH) {
            drawPath(bolt, color = tint)
        } else {
            drawPath(bolt, color = tint, style = Stroke(1.7.dp.toPx(), join = StrokeJoin.Round))
        }
        if (mode == FlashMode.OFF) {
            drawLine(
                color = tint,
                start = Offset(w * 0.18f, h * 0.20f),
                end = Offset(w * 0.82f, h * 0.82f),
                strokeWidth = 1.8.dp.toPx(),
                cap = StrokeCap.Round
            )
        } else if (mode == FlashMode.AUTO) {
            drawCircle(
                color = tint,
                radius = 2.2.dp.toPx(),
                center = Offset(w * 0.80f, h * 0.24f)
            )
        }
    }
}

@Composable
fun FlipCameraIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Outer sync arcs
        drawArc(
            color = tint,
            startAngle = -145f,
            sweepAngle = 115f,
            useCenter = false,
            topLeft = Offset(w * 0.12f, h * 0.12f),
            size = Size(w * 0.76f, h * 0.76f),
            style = stroke
        )
        drawArc(
            color = tint,
            startAngle = 35f,
            sweepAngle = 115f,
            useCenter = false,
            topLeft = Offset(w * 0.12f, h * 0.12f),
            size = Size(w * 0.76f, h * 0.76f),
            style = stroke
        )
        // Center mini lens frame
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.34f, h * 0.38f),
            size = Size(w * 0.32f, h * 0.24f),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = Stroke(1.5.dp.toPx())
        )
        drawCircle(color = tint, radius = 2.dp.toPx(), center = Offset(w * 0.50f, h * 0.50f))
    }
}

@Composable
fun StyleApertureIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.36f
        val stroke = Stroke(1.6.dp.toPx())
        drawCircle(tint, radius = r, center = c, style = stroke)
        drawCircle(tint, radius = r * 0.38f, center = c)
    }
}

@Composable
fun BackArrowIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(w * 0.62f, h * 0.22f)
            lineTo(w * 0.30f, h * 0.50f)
            lineTo(w * 0.62f, h * 0.78f)
        }
        drawPath(p, color = tint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(
            color = tint,
            start = Offset(w * 0.32f, h * 0.50f),
            end = Offset(w * 0.78f, h * 0.50f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}
