package com.example.game.vehicle

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

data class VehicleFrameInput(
    val command: VehicleControlCommand = VehicleControlCommand(),
    val hornHeld: Boolean = false,
    val hornJustPressed: Boolean = false,
    val toggleHeadlightsPressed: Boolean = false,
    val toggleHazardsPressed: Boolean = false,
    val switchCameraPressed: Boolean = false,
    val shiftUpPressed: Boolean = false,
    val shiftDownPressed: Boolean = false,
    val exitVehiclePressed: Boolean = false,
    val recoverVehiclePressed: Boolean = false,
    val toggleIgnitionPressed: Boolean = false,
    val cameraLookYawDelta: Float = 0f,
    val cameraLookPitchDelta: Float = 0f
)

/**
 * Dedicated multi-touch, hardware keyboard, and optional device-tilt input controller for driving.
 * Completely thread-safe between Android UI / Sensor threads and the GL simulation thread.
 */
class VehicleInputManager {
    private val lock = Any()

    // Touch controls
    private var touchSteerAxis = 0f       // -1 right .. +1 left
    private var touchSteerLeftHeld = false
    private var touchSteerRightHeld = false
    private var touchThrottle = 0f
    private var touchBrakeReverse = 0f
    private var touchHandbrake = false
    private var touchHorn = false

    // Hardware keyboard controls
    private var keyLeft = false
    private var keyRight = false
    private var keyAccel = false
    private var keyBrake = false
    private var keyHandbrake = false
    private var keyHorn = false

    // Optional accelerometer tilt roll (-1..+1)
    private var tiltSteerAxis = 0f
    private var tiltEnabled = false

    // One-shot latches
    private var prevHornHeld = false
    private val toggleHeadlightsLatch = AtomicBoolean(false)
    private val toggleHazardsLatch = AtomicBoolean(false)
    private val switchCameraLatch = AtomicBoolean(false)
    private val shiftUpLatch = AtomicBoolean(false)
    private val shiftDownLatch = AtomicBoolean(false)
    private val exitLatch = AtomicBoolean(false)
    private val recoverLatch = AtomicBoolean(false)
    private val toggleIgnitionLatch = AtomicBoolean(false)

    // Camera orbit look delta accumulator
    private var lookDeltaX = 0f
    private var lookDeltaY = 0f

    fun setSteerAxis(axis: Float) = synchronized(lock) {
        touchSteerAxis = axis.coerceIn(-1f, 1f)
    }

    fun setSteerLeftHeld(held: Boolean) = synchronized(lock) {
        touchSteerLeftHeld = held
    }

    fun setSteerRightHeld(held: Boolean) = synchronized(lock) {
        touchSteerRightHeld = held
    }

    fun setThrottle(value: Float) = synchronized(lock) {
        touchThrottle = value.coerceIn(0f, 1f)
    }

    fun setBrakeReverse(value: Float) = synchronized(lock) {
        touchBrakeReverse = value.coerceIn(0f, 1f)
    }

    fun setHandbrake(held: Boolean) = synchronized(lock) {
        touchHandbrake = held
    }

    fun setHornHeld(held: Boolean) = synchronized(lock) {
        touchHorn = held
    }

    fun setTiltEnabled(enabled: Boolean) = synchronized(lock) {
        tiltEnabled = enabled
        if (!enabled) tiltSteerAxis = 0f
    }

    fun setTiltSteerAxis(axis: Float) = synchronized(lock) {
        val deadzone = 0.08f
        tiltSteerAxis = if (abs(axis) < deadzone) 0f else axis.coerceIn(-1f, 1f)
    }

    fun setKeyboardState(
        left: Boolean = keyLeft,
        right: Boolean = keyRight,
        accel: Boolean = keyAccel,
        brake: Boolean = keyBrake,
        handbrake: Boolean = keyHandbrake,
        horn: Boolean = keyHorn
    ) = synchronized(lock) {
        keyLeft = left
        keyRight = right
        keyAccel = accel
        keyBrake = brake
        keyHandbrake = handbrake
        keyHorn = horn
    }

    fun triggerToggleHeadlights() { toggleHeadlightsLatch.set(true) }
    fun triggerToggleHazards() { toggleHazardsLatch.set(true) }
    fun triggerCameraSwitch() { switchCameraLatch.set(true) }
    fun triggerShiftUp() { shiftUpLatch.set(true) }
    fun triggerShiftDown() { shiftDownLatch.set(true) }
    fun triggerExitVehicle() { exitLatch.set(true) }
    fun triggerRecoverVehicle() { recoverLatch.set(true) }
    fun triggerToggleIgnition() { toggleIgnitionLatch.set(true) }

    fun addCameraLookDelta(dx: Float, dy: Float) = synchronized(lock) {
        lookDeltaX += dx
        lookDeltaY += dy
    }

    fun consumeFrameInput(steerSensitivity: Float = 1.0f): VehicleFrameInput = synchronized(lock) {
        val buttonSteer = (if (touchSteerLeftHeld || keyLeft) 1f else 0f) -
            (if (touchSteerRightHeld || keyRight) 1f else 0f)

        val rawSteer = when {
            abs(buttonSteer) > 0.01f -> buttonSteer
            abs(touchSteerAxis) > 0.02f -> touchSteerAxis
            tiltEnabled -> tiltSteerAxis
            else -> 0f
        }
        val finalSteer = (rawSteer * steerSensitivity.coerceIn(0.5f, 1.8f)).coerceIn(-1f, 1f)
        val finalThrottle = maxOf(touchThrottle, if (keyAccel) 1f else 0f)
        val finalBrake = maxOf(touchBrakeReverse, if (keyBrake) 1f else 0f)
        val finalHandbrake = touchHandbrake || keyHandbrake
        val hornNow = touchHorn || keyHorn
        val hornEdge = hornNow && !prevHornHeld
        prevHornHeld = hornNow

        val dx = lookDeltaX
        val dy = lookDeltaY
        lookDeltaX = 0f
        lookDeltaY = 0f

        VehicleFrameInput(
            command = VehicleControlCommand(
                throttle = finalThrottle,
                brakeReverse = finalBrake,
                steer = finalSteer,
                handbrake = finalHandbrake
            ),
            hornHeld = hornNow,
            hornJustPressed = hornEdge,
            toggleHeadlightsPressed = toggleHeadlightsLatch.getAndSet(false),
            toggleHazardsPressed = toggleHazardsLatch.getAndSet(false),
            switchCameraPressed = switchCameraLatch.getAndSet(false),
            shiftUpPressed = shiftUpLatch.getAndSet(false),
            shiftDownPressed = shiftDownLatch.getAndSet(false),
            exitVehiclePressed = exitLatch.getAndSet(false),
            recoverVehiclePressed = recoverLatch.getAndSet(false),
            toggleIgnitionPressed = toggleIgnitionLatch.getAndSet(false),
            cameraLookYawDelta = dx,
            cameraLookPitchDelta = dy
        )
    }

    fun resetAll() = synchronized(lock) {
        touchSteerAxis = 0f
        touchSteerLeftHeld = false
        touchSteerRightHeld = false
        touchThrottle = 0f
        touchBrakeReverse = 0f
        touchHandbrake = false
        touchHorn = false
        keyLeft = false
        keyRight = false
        keyAccel = false
        keyBrake = false
        keyHandbrake = false
        keyHorn = false
        tiltSteerAxis = 0f
        prevHornHeld = false
        lookDeltaX = 0f
        lookDeltaY = 0f
        toggleHeadlightsLatch.set(false)
        toggleHazardsLatch.set(false)
        switchCameraLatch.set(false)
        shiftUpLatch.set(false)
        shiftDownLatch.set(false)
        exitLatch.set(false)
        recoverLatch.set(false)
        toggleIgnitionLatch.set(false)
    }
}
