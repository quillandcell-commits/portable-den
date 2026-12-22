package com.quillandcell.portableden.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import kotlin.math.asin
import kotlin.math.hypot

/**
 * Turns the phone's tilt into the analog stick. The first readings set what "level" means, so it
 * works lying in bed as well as sitting up. Values are smoothed a little to hide hand tremor.
 */
class TiltInput(context: Context, private val fullDegrees: Int, private val onStick: (Int, Int) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val display = (context as android.app.Activity).windowManager
    private var zeroX = 0f
    private var zeroY = 0f
    private var readings = 0
    private var sx = 0f
    private var sy = 0f

    fun start() { sensor?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    fun stop() = manager.unregisterListener(this)

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(e: SensorEvent) {
        val g = hypot(hypot(e.values[0], e.values[1]), e.values[2])
        if (g < 1f) return
        @Suppress("DEPRECATION")
        val rotation = display.defaultDisplay.rotation
        val (x, y) = when (rotation) {
            Surface.ROTATION_90 -> -e.values[1] to e.values[0]
            Surface.ROTATION_180 -> -e.values[0] to -e.values[1]
            Surface.ROTATION_270 -> e.values[1] to -e.values[0]
            else -> e.values[0] to e.values[1]
        }
        val ax = Math.toDegrees(asin((x / g).coerceIn(-1f, 1f).toDouble())).toFloat()
        val ay = Math.toDegrees(asin((y / g).coerceIn(-1f, 1f).toDouble())).toFloat()
        if (readings < CALIBRATION) {
            zeroX += ax / CALIBRATION; zeroY += ay / CALIBRATION; readings++
            return
        }
        sx += (ax - zeroX - sx) * 0.35f
        sy += (ay - zeroY - sy) * 0.35f
        val (px, py) = StickMath.radial(-sx / fullDegrees, sy / fullDegrees, 0.10f)
        onStick(px, py)
    }

    private companion object { const val CALIBRATION = 8 }
}
