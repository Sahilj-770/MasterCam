package com.pixelmaster.camera.camera

import android.media.Image
import com.pixelmaster.camera.model.HistogramData
import kotlin.math.roundToInt

class HistogramAnalyzer {

    private val lumaCounts = IntArray(64)
    private val redCounts = IntArray(64)
    private val greenCounts = IntArray(64)
    private val blueCounts = IntArray(64)

    fun analyze(image: Image): HistogramData {
        lumaCounts.fill(0)
        redCounts.fill(0)
        greenCounts.fill(0)
        blueCounts.fill(0)

        val width = image.width
        val height = image.height
        val planes = image.planes
        if (planes.size < 3 || width <= 0 || height <= 0) {
            return HistogramData()
        }

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixStride = vPlane.pixelStride

        // Subsample by 4x4 so 640x480 processes ~19,200 pixels in <0.4ms
        val step = 4
        var totalSamples = 0
        var highlightClips = 0
        var shadowCrushes = 0
        var lumaSum = 0L

        var yRow = 0
        while (yRow < height) {
            val uvRow = yRow ushr 1
            val yBase = yRow * yRowStride
            val uBase = uvRow * uRowStride
            val vBase = uvRow * vRowStride

            var x = 0
            while (x < width) {
                val yIdx = yBase + x * yPixStride
                val uvCol = x ushr 1
                val uIdx = uBase + uvCol * uPixStride
                val vIdx = vBase + uvCol * vPixStride

                if (yIdx < yBuf.limit() && uIdx < uBuf.limit() && vIdx < vBuf.limit()) {
                    val yVal = yBuf.get(yIdx).toInt() and 0xFF
                    val uVal = (uBuf.get(uIdx).toInt() and 0xFF) - 128
                    val vVal = (vBuf.get(vIdx).toInt() and 0xFF) - 128

                    val r = (yVal + ((1436 * vVal) shr 10)).coerceIn(0, 255)
                    val g = (yVal - ((352 * uVal + 731 * vVal) shr 10)).coerceIn(0, 255)
                    val b = (yVal + ((1815 * uVal) shr 10)).coerceIn(0, 255)

                    lumaCounts[yVal ushr 2]++
                    redCounts[r ushr 2]++
                    greenCounts[g ushr 2]++
                    blueCounts[b ushr 2]++

                    if (yVal >= 246) highlightClips++
                    if (yVal <= 10) shadowCrushes++
                    lumaSum += yVal
                    totalSamples++
                }
                x += step
            }
            yRow += step
        }

        if (totalSamples == 0) return HistogramData()

        val lumaNorm = FloatArray(64)
        val redNorm = FloatArray(64)
        val greenNorm = FloatArray(64)
        val blueNorm = FloatArray(64)

        val maxCount = maxOf(
            lumaCounts.max(),
            redCounts.max(),
            greenCounts.max(),
            blueCounts.max(),
            1
        ).toFloat()

        for (i in 0 until 64) {
            lumaNorm[i] = (lumaCounts[i] / maxCount).coerceIn(0f, 1f)
            redNorm[i] = (redCounts[i] / maxCount).coerceIn(0f, 1f)
            greenNorm[i] = (greenCounts[i] / maxCount).coerceIn(0f, 1f)
            blueNorm[i] = (blueCounts[i] / maxCount).coerceIn(0f, 1f)
        }

        return HistogramData(
            lumaBins = lumaNorm,
            redBins = redNorm,
            greenBins = greenNorm,
            blueBins = blueNorm,
            highlightClipPercent = ((highlightClips * 1000f) / totalSamples).roundToInt() / 10f,
            shadowCrushPercent = ((shadowCrushes * 1000f) / totalSamples).roundToInt() / 10f,
            meanLuma = lumaSum.toFloat() / (totalSamples * 255f)
        )
    }
}
