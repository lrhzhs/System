package dev.cascade.launcher.scene

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler

/**
 * Turns the direction of gravity into a small, calm camera movement (-1..1). However the phone
 * is held becomes the new middle after a few seconds, so only movement counts.
 */
class TiltFilter {
    var x = 0f
        private set
    var y = 0f
        private set

    private var started = false
    private var fastX = 0f
    private var fastY = 0f
    private var restX = 0f
    private var restY = 0f

    /** Gravity in m/s², about 50 times a second. */
    fun add(gx: Float, gy: Float) {
        val nx = gx / GRAVITY
        val ny = gy / GRAVITY
        if (!started) {
            started = true
            fastX = nx; restX = nx
            fastY = ny; restY = ny
        }
        fastX += (nx - fastX) * SMOOTH
        fastY += (ny - fastY) * SMOOTH
        restX += (fastX - restX) * SETTLE
        restY += (fastY - restY) * SETTLE
        x = ((fastX - restX) * GAIN).coerceIn(-1f, 1f)
        y = ((fastY - restY) * GAIN).coerceIn(-1f, 1f)
    }

    private companion object {
        const val GRAVITY = 9.81f
        const val SMOOTH = 0.14f
        const val SETTLE = 0.006f
        const val GAIN = 2.6f
    }
}

/** Reads the motion sensor (no permission needed) while started. Phones without one: no tilt. */
class TiltSensor(context: Context) {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var listener: SensorEventListener? = null

    fun start(handler: Handler, onTilt: (Float, Float) -> Unit) {
        if (listener != null || sensor == null) return
        val filter = TiltFilter()
        listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                filter.add(event.values[0], event.values[1])
                onTilt(filter.x, filter.y)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }.also { manager?.registerListener(it, sensor, SensorManager.SENSOR_DELAY_GAME, handler) }
    }

    fun stop() {
        listener?.let { manager?.unregisterListener(it) }
        listener = null
    }
}
