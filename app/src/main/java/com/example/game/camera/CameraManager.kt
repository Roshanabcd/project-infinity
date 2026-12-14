package com.example.game.camera

import com.example.game.input.InputSnapshot
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.physics.PhysicsSystem
import com.example.game.settings.CameraShoulderOffset
import kotlin.math.abs

/**
 * Upgraded Phase 2.1 third-person open-world camera:
 * - Comfortable over-the-shoulder character framing (optional Left / Center / Right shoulder offset)
 * - Smooth spring-damped following with subtle sprint pull-back
 * - Horizontal yaw & improved vertical pitch bounds (-10 deg to +60 deg)
 * - Two-stage raycast collision prevention (spine -> shoulder offset, then shoulder -> eye)
 *   so camera never clips into buildings or inside the character's head
 * - Smooth recovery after obstruction clears
 * - Optional gentle camera auto-centering behind player movement
 */
class CameraManager {
    companion object {
        const val MIN_PITCH_DEG = -10f
        const val MAX_PITCH_DEG = 60f
        const val MIN_DISTANCE = 2.8f
        const val MAX_DISTANCE = 8.2f
        const val DEFAULT_PITCH_DEG = 14f
        const val AUTO_CENTER_IDLE_DELAY = 1.6f
    }

    var yawDeg: Float = 180f
        private set
    var pitchDeg: Float = DEFAULT_PITCH_DEG
        private set
    var desiredDistance: Float = 4.6f
        private set
    var actualDistance: Float = 4.6f
        private set

    var eyePosition: Vec3 = Vec3(9.5f, 2.3f, 22.6f)
        private set
    var lookTarget: Vec3 = Vec3(9.5f, 1.45f, 16.5f)
        private set

    private var smoothedPivot: Vec3 = Vec3(9.5f, 1.45f, 18f)
    private var smoothedShoulderOffset: Float = CameraShoulderOffset.RIGHT.lateralMeters
    private var resettingCamera: Boolean = false
    private var resetTargetYawDeg: Float = 180f
    private var timeSinceManualLook: Float = 0f

    fun snapBehind(
        playerPos: Vec3,
        playerYawDeg: Float,
        distance: Float = 4.6f,
        pitch: Float = DEFAULT_PITCH_DEG,
        shoulderOffset: CameraShoulderOffset = CameraShoulderOffset.RIGHT
    ) {
        yawDeg = MathUtil.normalizeAngleDeg(playerYawDeg)
        pitchDeg = pitch.coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG)
        desiredDistance = distance.coerceIn(MIN_DISTANCE, MAX_DISTANCE)
        actualDistance = desiredDistance
        smoothedShoulderOffset = shoulderOffset.lateralMeters
        resettingCamera = false
        timeSinceManualLook = 0f
        smoothedPivot = Vec3(playerPos.x, playerPos.y + 1.44f, playerPos.z)
        recomputeEyeAndTarget(physics = null, dt = 1f, instant = true)
    }

    fun restore(
        yaw: Float,
        pitch: Float,
        playerPos: Vec3,
        distance: Float,
        shoulderOffset: CameraShoulderOffset = CameraShoulderOffset.RIGHT
    ) {
        yawDeg = MathUtil.normalizeAngleDeg(yaw)
        pitchDeg = pitch.coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG)
        desiredDistance = distance.coerceIn(MIN_DISTANCE, MAX_DISTANCE)
        actualDistance = desiredDistance
        smoothedShoulderOffset = shoulderOffset.lateralMeters
        resettingCamera = false
        timeSinceManualLook = 0f
        smoothedPivot = Vec3(playerPos.x, playerPos.y + 1.44f, playerPos.z)
        recomputeEyeAndTarget(physics = null, dt = 1f, instant = true)
    }

    fun update(
        input: InputSnapshot,
        playerPos: Vec3,
        playerYawDeg: Float,
        isCrouching: Boolean,
        isSprinting: Boolean = false,
        playerSpeed: Float = 0f,
        sensitivity: Float,
        settingsDistance: Float,
        shoulderOffset: CameraShoulderOffset = CameraShoulderOffset.RIGHT,
        autoCenterEnabled: Boolean = true,
        invertY: Boolean,
        physics: PhysicsSystem,
        dt: Float
    ) {
        val safeDt = dt.coerceIn(0f, 0.05f)
        val sprintBonus = if (isSprinting && playerSpeed > 5.2f) 0.55f else 0f
        desiredDistance = (settingsDistance + sprintBonus + input.zoomDelta * 0.45f)
            .coerceIn(MIN_DISTANCE, MAX_DISTANCE)

        smoothedShoulderOffset = MathUtil.damp(smoothedShoulderOffset, shoulderOffset.lateralMeters, 8f, safeDt)

        if (input.cameraResetRequested) {
            resettingCamera = true
            resetTargetYawDeg = playerYawDeg
        }

        val hasManualLook = abs(input.lookDeltaX) > 0.01f || abs(input.lookDeltaY) > 0.01f
        if (hasManualLook) {
            resettingCamera = false
            timeSinceManualLook = 0f
            val yawScale = 0.23f * sensitivity
            val pitchScale = 0.17f * sensitivity * (if (invertY) -1f else 1f)
            yawDeg = MathUtil.normalizeAngleDeg(yawDeg - input.lookDeltaX * yawScale)
            pitchDeg = (pitchDeg + input.lookDeltaY * pitchScale).coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG)
        } else {
            timeSinceManualLook += safeDt
            if (resettingCamera) {
                yawDeg = MathUtil.dampAngleDeg(yawDeg, resetTargetYawDeg, 10f, safeDt)
                pitchDeg = MathUtil.damp(pitchDeg, DEFAULT_PITCH_DEG, 10f, safeDt)
                if (abs(MathUtil.normalizeAngleDeg(yawDeg - resetTargetYawDeg)) < 0.8f &&
                    abs(pitchDeg - DEFAULT_PITCH_DEG) < 0.8f
                ) {
                    resettingCamera = false
                }
            } else if (autoCenterEnabled && timeSinceManualLook > AUTO_CENTER_IDLE_DELAY && playerSpeed > 1.8f) {
                // Gentle open-world auto-centering behind player movement direction
                yawDeg = MathUtil.dampAngleDeg(yawDeg, playerYawDeg, 1.65f, safeDt)
                pitchDeg = MathUtil.damp(pitchDeg, DEFAULT_PITCH_DEG, 1.2f, safeDt)
            }
        }

        val pivotHeight = if (isCrouching) 1.04f else 1.44f
        val targetPivot = Vec3(playerPos.x, playerPos.y + pivotHeight, playerPos.z)
        smoothedPivot = Vec3(
            x = MathUtil.damp(smoothedPivot.x, targetPivot.x, 15f, safeDt),
            y = MathUtil.damp(smoothedPivot.y, targetPivot.y, 13f, safeDt),
            z = MathUtil.damp(smoothedPivot.z, targetPivot.z, 15f, safeDt)
        )

        recomputeEyeAndTarget(physics, safeDt, instant = false)
    }

    private fun recomputeEyeAndTarget(physics: PhysicsSystem?, dt: Float, instant: Boolean) {
        val cosP = MathUtil.cosDeg(pitchDeg)
        val sinP = MathUtil.sinDeg(pitchDeg)
        val sinY = MathUtil.sinDeg(yawDeg)
        val cosY = MathUtil.cosDeg(yawDeg)

        // Camera right vector on XZ plane: forward=(sinY, 0, cosY), right=(-cosY, 0, sinY)
        val rightDir = Vec3(-cosY, 0f, sinY)

        // Stage 1: Safe lateral shoulder pivot (raycast so shoulder offset never pokes into a wall)
        val safeShoulderDist = if (physics != null && abs(smoothedShoulderOffset) > 0.02f) {
            val sDir = if (smoothedShoulderOffset >= 0f) rightDir else rightDir * -1f
            val hit = physics.raycastCameraDistance(smoothedPivot, sDir, abs(smoothedShoulderOffset) + 0.25f, wallMargin = 0.25f)
            (hit - 0.25f).coerceIn(0f, abs(smoothedShoulderOffset)) * (if (smoothedShoulderOffset >= 0f) 1f else -1f)
        } else {
            smoothedShoulderOffset
        }
        val shoulderPivot = smoothedPivot + rightDir * safeShoulderDist

        // Stage 2: Raycast backward from shoulderPivot to desired eye position
        val offsetDir = Vec3(
            x = -sinY * cosP,
            y = sinP,
            z = -cosY * cosP
        ).normalized()

        val safeDist = physics?.raycastCameraDistance(shoulderPivot, offsetDir, desiredDistance, wallMargin = 0.42f)
            ?: desiredDistance
        actualDistance = if (instant) {
            safeDist
        } else {
            // Pull in immediately on wall obstruction; recover smoothly once clear
            val sharpness = if (safeDist < actualDistance) 28f else 6.5f
            MathUtil.damp(actualDistance, safeDist, sharpness, dt)
        }

        val rawEye = shoulderPivot + offsetDir * actualDistance
        eyePosition = Vec3(rawEye.x, rawEye.y.coerceAtLeast(0.45f), rawEye.z)
        lookTarget = Vec3(
            shoulderPivot.x + sinY * 1.8f,
            shoulderPivot.y + 0.04f,
            shoulderPivot.z + cosY * 1.8f
        )
    }
}
