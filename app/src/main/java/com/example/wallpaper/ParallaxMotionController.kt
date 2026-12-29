package com.example.wallpaper

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Combines hardware rotation vector / gyroscope tilt + accelerometer shake impulses
 * with critically-damped spring physics and a deliberate shake-to-toggle detector
 * (so users can toggle the lamp even on lockscreens where SystemUI blocks taps).
 */
class ParallaxMotionController(context: Context) : SensorEventListener {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val displayManager = appContext.getSystemService(DisplayManager::class.java)

    private val rotationSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gyroSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accelSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    val hasHardwareSensor: Boolean
        get() = rotationSensor != null || gyroSensor != null || accelSensor != null

    /** Callback fired when a firm deliberate shake is detected (used to toggle lamp on lockscreen). */
    var onShakeToggleDetected: (() -> Unit)? = null

    private var active = false
    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    private var baselinePitch = 0f
    private var baselineRoll = 0f
    private var baselineInitialized = false

    private var targetX = 0f
    private var targetY = 0f
    private var manualOffsetX = 0f
    private var manualOffsetY = 0f

    var offsetX: Float = 0f
        private set
    var offsetY: Float = 0f
        private set

    private var velX = 0f
    private var velY = 0f
    private var shakeEnergy = 0f
    private var lastGyroTs = 0L
    private var lastGravityMag = SensorManager.GRAVITY_EARTH
    private var lastShakeImpulseTimeNs = 0L
    private var lastToggleShakeTimeNs = 0L

    private var gyroAngleX = 0f
    private var gyroAngleY = 0f

    fun start() {
        if (active || sensorManager == null) return
        active = true
        baselineInitialized = false
        lastGyroTs = 0L

        if (rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
        } else if (gyroSensor != null) {
            sensorManager.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_GAME)
        }
        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        if (!active || sensorManager == null) return
        active = false
        sensorManager.unregisterListener(this)
    }

    fun setManualDragOffset(dxNorm: Float, dyNorm: Float) {
        manualOffsetX = dxNorm.coerceIn(-1f, 1f)
        manualOffsetY = dyNorm.coerceIn(-1f, 1f)
    }

    fun clearManualDragOffset() {
        manualOffsetX = 0f
        manualOffsetY = 0f
    }

    fun injectShakeImpulse(impulseX: Float, impulseY: Float, energy: Float = 1.0f) {
        velX += impulseX * 9.0f
        velY += impulseY * 7.2f
        shakeEnergy = (shakeEnergy + energy).coerceAtMost(1.6f)
    }

    fun recenterBaseline() {
        baselineInitialized = false
        gyroAngleX = 0f
        gyroAngleY = 0f
        manualOffsetX = 0f
        manualOffsetY = 0f
        velX = 0f
        velY = 0f
    }

    fun step(dtSeconds: Float, timeSeconds: Float, shakeBounceStrength: Float) {
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)

        val idleX = sin(timeSeconds * 0.55f) * 0.05f
        val idleY = sin(timeSeconds * 0.37f + 1.1f) * 0.032f

        val combinedTargetX = (targetX + manualOffsetX + idleX).coerceIn(-1.1f, 1.1f)
        val combinedTargetY = (targetY + manualOffsetY + idleY).coerceIn(-1.1f, 1.1f)

        val stiffness = 62f + (1f - shakeBounceStrength) * 32f
        val damping = 11.2f + (1f - shakeBounceStrength) * 8.5f

        val ax = (combinedTargetX - offsetX) * stiffness - velX * damping
        val ay = (combinedTargetY - offsetY) * stiffness - velY * damping
        velX += ax * dt
        velY += ay * dt
        offsetX = (offsetX + velX * dt).coerceIn(-1.25f, 1.25f)
        offsetY = (offsetY + velY * dt).coerceIn(-1.25f, 1.25f)

        shakeEnergy = (shakeEnergy - dt * 2.4f).coerceAtLeast(0f)
    }

    fun currentShakeEnergy(): Float = shakeEnergy

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> handleRotationVector(event.values)
            Sensor.TYPE_GYROSCOPE -> handleGyroscope(event.values, event.timestamp)
            Sensor.TYPE_ACCELEROMETER -> handleAccelerometer(event.values, event.timestamp)
        }
    }

    private fun handleRotationVector(values: FloatArray) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
        val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val (axisX, axisY) = when (rotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)
        SensorManager.getOrientation(remappedMatrix, orientation)

        val pitch = orientation[1]
        val roll = orientation[2]

        if (!baselineInitialized) {
            baselinePitch = pitch
            baselineRoll = roll
            baselineInitialized = true
        } else {
            baselinePitch += (pitch - baselinePitch) * 0.01f
            baselineRoll += (roll - baselineRoll) * 0.01f
        }

        val deltaRoll = wrapAngle(roll - baselineRoll)
        val deltaPitch = wrapAngle(pitch - baselinePitch)

        // Smooth responsive saturation at ~24 degrees tilt
        targetX = (deltaRoll / 0.42f).coerceIn(-1f, 1f)
        targetY = (-deltaPitch / 0.42f).coerceIn(-1f, 1f)
    }

    private fun handleGyroscope(values: FloatArray, timestampNs: Long) {
        if (lastGyroTs == 0L) {
            lastGyroTs = timestampNs
            return
        }
        val dt = ((timestampNs - lastGyroTs) * 1e-9f).coerceIn(0f, 0.1f)
        lastGyroTs = timestampNs

        val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val (gx, gy) = when (rotation) {
            Surface.ROTATION_90 -> -values[1] to values[0]
            Surface.ROTATION_180 -> -values[0] to -values[1]
            Surface.ROTATION_270 -> values[1] to -values[0]
            else -> values[0] to values[1]
        }

        gyroAngleX = (gyroAngleX + gy * dt * 1.15f) * 0.965f
        gyroAngleY = (gyroAngleY + gx * dt * 1.15f) * 0.965f

        targetX = gyroAngleX.coerceIn(-1f, 1f)
        targetY = gyroAngleY.coerceIn(-1f, 1f)

        val spinMag = sqrt(gx * gx + gy * gy)
        if (spinMag > 2.6f) {
            injectShakeImpulse(gy * 0.16f, gx * 0.14f, energy = 0.25f)
        }
    }

    private fun handleAccelerometer(values: FloatArray, timestampNs: Long) {
        val x = values[0]
        val y = values[1]
        val z = values[2]
        val mag = sqrt(x * x + y * y + z * z)
        val delta = abs(mag - lastGravityMag)
        lastGravityMag = lastGravityMag * 0.80f + mag * 0.20f

        // Gentle bump wobble impulse
        if (delta > 3.2f && (timestampNs - lastShakeImpulseTimeNs) > 150_000_000L) {
            lastShakeImpulseTimeNs = timestampNs
            val normX = (x / 9.8f).coerceIn(-1.1f, 1.1f)
            val normY = ((y - 6.0f) / 9.8f).coerceIn(-1.1f, 1.1f)
            val strength = ((delta - 2.8f) / 8f).coerceIn(0.32f, 1.1f)
            injectShakeImpulse(normX * strength, normY * strength, energy = strength)
        }

        // Firm deliberate shake toggles the lamp (works on lockscreens where taps are blocked!)
        if (delta > 11.2f && (timestampNs - lastToggleShakeTimeNs) > 950_000_000L) {
            lastToggleShakeTimeNs = timestampNs
            onShakeToggleDetected?.invoke()
        }
    }

    private fun wrapAngle(angle: Float): Float {
        var a = angle
        while (a > Math.PI) a -= (2.0 * Math.PI).toFloat()
        while (a < -Math.PI) a += (2.0 * Math.PI).toFloat()
        return a
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
