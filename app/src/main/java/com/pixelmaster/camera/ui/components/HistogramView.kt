package com.pixelmaster.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelmaster.camera.model.HistogramData
import com.pixelmaster.camera.ui.theme.PixelColors

@Composable
fun HistogramOverlay(
    histogram: HistogramData,
    modifier: Modifier = Modifier
) {
    val lumaPath = remember { Path() }
    val redPath = remember { Path() }
    val greenPath = remember { Path() }
    val bluePath = remember { Path() }

    Column(
        modifier = modifier
            .width(118.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x6E0B0D11))
            .border(0.75.dp, PixelColors.GlassBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
        ) {
            val w = size.width
            val h = size.height

            fun buildCurve(bins: FloatArray, path: Path, fill: Boolean) {
                path.reset()
                if (bins.isEmpty()) return
                val stepX = w / (bins.size - 1).coerceAtLeast(1)
                if (fill) path.moveTo(0f, h) else path.moveTo(0f, h * (1f - bins[0]))
                for (i in bins.indices) {
                    val x = i * stepX
                    val y = h * (1f - bins[i].coerceIn(0f, 1f))
                    if (fill || i > 0) path.lineTo(x, y)
                }
                if (fill) {
                    path.lineTo(w, h)
                    path.close()
                }
            }

            buildCurve(histogram.redBins, redPath, fill = false)
            buildCurve(histogram.greenBins, greenPath, fill = false)
            buildCurve(histogram.blueBins, bluePath, fill = false)
            buildCurve(histogram.lumaBins, lumaPath, fill = true)

            drawPath(lumaPath, color = Color.White.copy(alpha = 0.22f))
            drawPath(redPath, color = Color(0xFFF28B82).copy(alpha = 0.78f), style = Stroke(1.3f))
            drawPath(greenPath, color = Color(0xFF81C995).copy(alpha = 0.78f), style = Stroke(1.3f))
            drawPath(bluePath, color = Color(0xFF8AB4F8).copy(alpha = 0.78f), style = Stroke(1.3f))
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (histogram.shadowCrushPercent > 2f) PixelColors.Primary else Color.White.copy(alpha = 0.25f)
                        )
                )
                Text(
                    text = "S:${histogram.shadowCrushPercent.toInt()}%",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    color = PixelColors.TextSecondary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "H:${histogram.highlightClipPercent.toInt()}%",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    color = if (histogram.highlightClipPercent > 1.5f) PixelColors.RuntimeTestFg else PixelColors.TextSecondary
                )
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (histogram.highlightClipPercent > 1.5f) PixelColors.RuntimeTestFg else Color.White.copy(alpha = 0.25f)
                        )
                )
            }
        }
    }
}
