package com.example.game.input

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

data class InputSnapshot(
    val moveX: Float,
    val moveY: Float,
    val lookDeltaX: Float,
    val lookDeltaY: Float,
    val zoomDelta: Float,
    val sprintHeld: Boolean,
    val jumpPressed: Boolean,
    val crouchToggled: Boolean,
    val cameraResetRequested: Boolean
)

/**
 * Thread-safe simultaneous input aggregator supporting:
 * - Independent multi-touch virtual joystick + camera pad + action buttons
 * - Hardware keyboard (WASD / Arrows, Space, Shift, C/Ctrl, R) & Mouse drag/scroll
 */
class InputManager {
    private val lock = Any()

    // Touch joystick (-1..1 on each axis, +Y = forward)
    private var touchMoveX = 0f
    private var touchMoveY = 0f

    // Keyboard directional flags
    private var keyForward = false
    private var keyBackward = false
    private var keyLeft = false
    private var keyRight = false
    private var keySprint = false

    // Touch action states
    private var touchSprintHeld = false
    private var touchSprintToggle = false

    // Accumulated look & zoom deltas consumed once per simulation step
    private var pendingLookX = 0f
    private var pendingLookY = 0f
    private var pendingZoom = 0f

    // Edge-triggered actions
    private val pendingJump = AtomicBoolean(false)
    private val pendingCrouchToggle = AtomicBoolean(false)
    private val pendingCameraReset = AtomicBoolean(false)

    fun setTouchMove(x: Float, y: Float) {
        synchronized(lock) {
            touchMoveX = x.coerceIn(-1f, 1f)
            touchMoveY = y.coerceIn(-1f, 1f)
        }
    }

    fun addCameraLookDelta(dx: Float, dy: Float) {
        synchronized(lock) {
            pendingLookX += dx
            pendingLookY += dy
        }
    }

    fun addCameraZoomDelta(dz: Float) {
        synchronized(lock) {
            pendingZoom += dz
        }
    }

    fun triggerJump() {
        pendingJump.set(true)
    }

    fun toggleCrouch() {
        pendingCrouchToggle.set(true)
    }

    fun requestCameraReset() {
        pendingCameraReset.set(true)
    }

    fun setTouchSprintHeld(held: Boolean) {
        synchronized(lock) {
            touchSprintHeld = held
        }
    }

    fun toggleTouchSprint() {
        synchronized(lock) {
            touchSprintToggle = !touchSprintToggle
        }
    }

    fun clearSprintToggle() {
        synchronized(lock) {
            touchSprintToggle = false
        }
    }

    fun isSprintToggled(): Boolean = synchronized(lock) { touchSprintToggle }

    fun setKeyMovement(forward: Boolean? = null, backward: Boolean? = null, left: Boolean? = null, right: Boolean? = null, sprint: Boolean? = null) {
        synchronized(lock) {
            forward?.let { keyForward = it }
            backward?.let { keyBackward = it }
            left?.let { keyLeft = it }
            right?.let { keyRight = it }
            sprint?.let { keySprint = it }
        }
    }

    fun resetAll() {
        synchronized(lock) {
            touchMoveX = 0f
            touchMoveY = 0f
            keyForward = false
            keyBackward = false
            keyLeft = false
            keyRight = false
            keySprint = false
            touchSprintHeld = false
            touchSprintToggle = false
            pendingLookX = 0f
            pendingLookY = 0f
            pendingZoom = 0f
        }
        pendingJump.set(false)
        pendingCrouchToggle.set(false)
        pendingCameraReset.set(false)
    }

    fun consumeFrameInput(): InputSnapshot {
        val mx: Float
        val my: Float
        val lx: Float
        val ly: Float
        val zd: Float
        val sprint: Boolean

        synchronized(lock) {
            val kbX = (if (keyRight) 1f else 0f) - (if (keyLeft) 1f else 0f)
            val kbY = (if (keyForward) 1f else 0f) - (if (keyBackward) 1f else 0f)

            var combinedX = touchMoveX + kbX
            var combinedY = touchMoveY + kbY
            val mag = sqrt(combinedX * combinedX + combinedY * combinedY)
            if (mag > 1f) {
                combinedX /= mag
                combinedY /= mag
            }
            mx = combinedX
            my = combinedY

            lx = pendingLookX
            ly = pendingLookY
            zd = pendingZoom
            pendingLookX = 0f
            pendingLookY = 0f
            pendingZoom = 0f

            // Auto-clear sprint toggle if player stops moving
            if (mag < 0.08f && touchSprintToggle) {
                touchSprintToggle = false
            }
            sprint = keySprint || touchSprintHeld || touchSprintToggle
        }

        return InputSnapshot(
            moveX = mx,
            moveY = my,
            lookDeltaX = lx,
            lookDeltaY = ly,
            zoomDelta = zd,
            sprintHeld = sprint,
            jumpPressed = pendingJump.getAndSet(false),
            crouchToggled = pendingCrouchToggle.getAndSet(false),
            cameraResetRequested = pendingCameraReset.getAndSet(false)
        )
    }
}
