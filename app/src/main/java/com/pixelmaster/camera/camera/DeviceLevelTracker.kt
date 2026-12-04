package com.pixelmaster.camera.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

class DeviceLevelTracker(
    context: Context,
    private val onOrientationChanged: (deviceOrientationDeg: Int, horizonRollDeg: Float) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gravitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var smoothedRoll = 0f
    private var lastOrientationDeg = 0

    fun start() {
        val sensor = gravitySensor ?: return
        sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        // Ignore near-flat table orientation where roll is ill-defined
        val planarMag = kotlin.math.sqrt(x * x + y * y)
        if (planarMag < 2.0f && abs(z) > 8.5f) return

        val rawAngleDeg = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
        val snappedOrientation = when {
            rawAngleDeg in -45f..45f -> 0
            rawAngleDeg in 45f..135f -> 270
            rawAngleDeg in -135f..-45f -> 90
            else -> 180
        }
        lastOrientationDeg = snappedOrientation

        // Compute tilt relative to nearest 90-degree horizon axis for smooth horizon bar
        val nearestAxis = when (snappedOrientation) {
            0 -> 0f
            90 -> -90f
            270 -> 90f
            else -> if (rawAngleDeg >= 0f) 180f else -180f
        }
        val deltaRoll = rawAngleDeg - nearestAxis
        smoothedRoll = smoothedRoll * 0.78f + deltaRoll * 0.22f
        val cleanRoll = if (abs(smoothedRoll) < 0.1f) 0f else (smoothedRoll * 10f).roundToInt() / 10f
        onOrientationChanged(lastOrientationDeg, cleanRoll)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
