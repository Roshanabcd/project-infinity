package com.example.game.player

import com.example.game.input.InputSnapshot
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.physics.DynamicCapsuleCollider
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.PhysicsSystem
import com.example.game.world.WorldManager
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Legacy diagnostic fallback colors (only used if glTF asset fails validation).
 */
data class CharacterLoadout(
    val jacketColor: Triple<Float, Float, Float> = Triple(0.14f, 0.34f, 0.56f),
    val accentColor: Triple<Float, Float, Float> = Triple(0.95f, 0.62f, 0.18f),
    val pantsColor: Triple<Float, Float, Float> = Triple(0.16f, 0.18f, 0.22f),
    val skinColor: Triple<Float, Float, Float> = Triple(0.84f, 0.66f, 0.54f),
    val hairColor: Triple<Float, Float, Float> = Triple(0.15f, 0.12f, 0.11f),
    val shoesColor: Triple<Float, Float, Float> = Triple(0.88f, 0.88f, 0.90f),
    val rightHandAttachmentId: String? = null,
    val backAttachmentId: String? = null
)

data class PlayerStepEvents(
    val jumped: Boolean = false,
    val landed: Boolean = false,
    val landedHard: Boolean = false,
    val landedImpactSpeed: Float = 0f
)

data class PlayerSnapshot(
    val position: Vec3,
    val yawDeg: Float,
    val horizontalSpeed: Float,
    val velocityY: Float,
    val grounded: Boolean,
    val isCrouching: Boolean,
    val isSprinting: Boolean,
    val health: Float,
    val stamina: Float,
    val isExhausted: Boolean,
    val animationState: AnimationState,
    val playtimeSeconds: Float,
    val distanceTraveledMeters: Float
)

/**
 * Controllable third-person humanoid controller handling:
 * - Camera-relative omnidirectional movement (walk, walk backward/sideways, jog, run, sprint, crouch)
 * - Smooth acceleration, deceleration, and natural movement-facing yaw turning
 * - Jump preparation, takeoff, midair, falling, and cushioned landing
 * - Working health and stamina consumption / recovery with exhaustion hysteresis
 */
class PlayerController(
    val loadout: CharacterLoadout = CharacterLoadout()
) {
    companion object {
        const val RADIUS = 0.38f
        const val STAND_HEIGHT = 1.78f
        const val CROUCH_HEIGHT = 1.18f

        const val WALK_SPEED = 2.3f
        const val JOG_SPEED = 3.7f
        const val RUN_SPEED = 5.3f
        const val SPRINT_SPEED = 8.4f
        const val CROUCH_SPEED = 2.0f
        const val JUMP_IMPULSE = 8.2f

        const val MAX_HEALTH = 100f
        const val MAX_STAMINA = 100f
        const val SPRINT_STAMINA_DRAIN_PER_SEC = 24f
        const val JUMP_STAMINA_COST = 10f
        const val STAMINA_REGEN_IDLE = 24f
        const val STAMINA_REGEN_MOVING = 13f
        const val STAMINA_REGEN_DELAY = 0.75f
        const val EXHAUSTION_RECOVERY_THRESHOLD = 16f
    }

    var position: Vec3 = WorldManager.DEFAULT_SPAWN_POS
        private set
    var yawDeg: Float = WorldManager.DEFAULT_SPAWN_YAW
        private set
    var velocityY: Float = 0f
        private set
    var horizontalVelocity: Vec3 = Vec3.ZERO
        private set
    var horizontalSpeed: Float = 0f
        private set
    var grounded: Boolean = true
        private set
    var isCrouching: Boolean = false
        private set
    var isSprinting: Boolean = false
        private set
    var health: Float = MAX_HEALTH
        private set
    var stamina: Float = MAX_STAMINA
        private set
    var isExhausted: Boolean = false
        private set
    var playtimeSeconds: Float = 0f
        private set
    var distanceTraveledMeters: Float = 0f
        private set

    private var staminaRegenCooldown: Float = 0f
    private var landingRecoveryTimer: Float = 0f
    private var airborneTime: Float = 0f
    private var lastAngularVelDegPerSec: Float = 0f
    private var lastLocalMoveX: Float = 0f
    private var lastLocalMoveY: Float = 0f

    val currentHeight: Float get() = if (isCrouching) CROUCH_HEIGHT else STAND_HEIGHT

    fun resetToNewGame() {
        position = WorldManager.DEFAULT_SPAWN_POS
        yawDeg = WorldManager.DEFAULT_SPAWN_YAW
        velocityY = 0f
        horizontalVelocity = Vec3.ZERO
        horizontalSpeed = 0f
        grounded = true
        isCrouching = false
        isSprinting = false
        health = MAX_HEALTH
        stamina = MAX_STAMINA
        isExhausted = false
        staminaRegenCooldown = 0f
        landingRecoveryTimer = 0f
        airborneTime = 0f
        lastAngularVelDegPerSec = 0f
        lastLocalMoveX = 0f
        lastLocalMoveY = 0f
        playtimeSeconds = 0f
        distanceTraveledMeters = 0f
    }

    fun restoreState(
        pos: Vec3,
        yaw: Float,
        savedHealth: Float,
        savedStamina: Float,
        savedCrouch: Boolean,
        savedPlaytime: Float,
        savedDistance: Float
    ) {
        position = pos
        yawDeg = MathUtil.normalizeAngleDeg(yaw)
        velocityY = 0f
        horizontalVelocity = Vec3.ZERO
        horizontalSpeed = 0f
        grounded = true
        isCrouching = savedCrouch
        isSprinting = false
        health = savedHealth.coerceIn(1f, MAX_HEALTH)
        stamina = savedStamina.coerceIn(0f, MAX_STAMINA)
        isExhausted = stamina < EXHAUSTION_RECOVERY_THRESHOLD && stamina <= 1f
        staminaRegenCooldown = 0f
        landingRecoveryTimer = 0f
        airborneTime = 0f
        lastAngularVelDegPerSec = 0f
        lastLocalMoveX = 0f
        lastLocalMoveY = 0f
        playtimeSeconds = savedPlaytime.coerceAtLeast(0f)
        distanceTraveledMeters = savedDistance.coerceAtLeast(0f)
    }

    /**
     * Synchronizes the player's world coordinates, yaw, stamina recovery, and travel stats
     * while seated inside or transitioning with an active vehicle.
     */
    fun syncExternalVehiclePose(pos: Vec3, yaw: Float, dt: Float, distanceDeltaMeters: Float) {
        val safeDt = dt.coerceIn(0f, 0.05f)
        position = pos
        yawDeg = MathUtil.normalizeAngleDeg(yaw)
        velocityY = 0f
        horizontalVelocity = Vec3.ZERO
        horizontalSpeed = 0f
        grounded = true
        isSprinting = false
        isCrouching = true
        airborneTime = 0f
        playtimeSeconds += safeDt
        distanceTraveledMeters += distanceDeltaMeters.coerceAtLeast(0f)
        if (stamina < MAX_STAMINA) {
            stamina = (stamina + STAMINA_REGEN_IDLE * safeDt).coerceAtMost(MAX_STAMINA)
            if (isExhausted && stamina >= EXHAUSTION_RECOVERY_THRESHOLD) {
                isExhausted = false
            }
        }
    }

    /**
     * Places the player safely on foot beside the vehicle upon completing exit.
     */
    fun placeOnVehicleExit(pos: Vec3, yaw: Float) {
        position = pos
        yawDeg = MathUtil.normalizeAngleDeg(yaw)
        velocityY = 0f
        horizontalVelocity = Vec3.ZERO
        horizontalSpeed = 0f
        grounded = true
        isCrouching = false
        isSprinting = false
        airborneTime = 0f
        landingRecoveryTimer = 0f
    }

    /**
     * Applies a horizontal collision separation adjustment (e.g., mutual player-vs-NPC separation)
     * without altering vertical velocity, stamina, or animation state.
     */
    fun applyExternalPositionCorrection(correctedPos: Vec3) {
        if (correctedPos.x.isFinite() && correctedPos.y.isFinite() && correctedPos.z.isFinite()) {
            position = correctedPos
        }
    }

    fun update(
        input: InputSnapshot,
        cameraYawDeg: Float,
        controlSensitivity: Float,
        physics: PhysicsSystem,
        dt: Float,
        vehicleColliders: List<OrientedBoxCollider> = emptyList(),
        npcColliders: List<DynamicCapsuleCollider> = emptyList()
    ): PlayerStepEvents {
        val safeDt = dt.coerceIn(0f, 0.05f)
        playtimeSeconds += safeDt

        if (landingRecoveryTimer > 0f) {
            landingRecoveryTimer = (landingRecoveryTimer - safeDt).coerceAtLeast(0f)
        }

        if (input.crouchToggled && grounded) {
            isCrouching = !isCrouching
            if (isCrouching) isSprinting = false
        }

        val rawMag = sqrt(input.moveX * input.moveX + input.moveY * input.moveY)
        val inputMag = (rawMag * controlSensitivity).coerceIn(0f, 1f)
        lastLocalMoveX = input.moveX
        lastLocalMoveY = input.moveY

        // Camera forward on XZ plane (+Y up, +Z at yaw 0, -Z at yaw 180)
        val camForwardX = MathUtil.sinDeg(cameraYawDeg)
        val camForwardZ = MathUtil.cosDeg(cameraYawDeg)
        val camRightX = -camForwardZ
        val camRightZ = camForwardX

        var wishX = camForwardX * input.moveY + camRightX * input.moveX
        var wishZ = camForwardZ * input.moveY + camRightZ * input.moveX
        val wishLen = sqrt(wishX * wishX + wishZ * wishZ)
        if (wishLen > 1e-4f) {
            wishX /= wishLen
            wishZ /= wishLen
        } else {
            wishX = 0f
            wishZ = 0f
        }

        // Sprint eligibility & stamina
        val wantsSprint = input.sprintHeld && inputMag > 0.25f && grounded
        if (wantsSprint && isCrouching) {
            isCrouching = false
        }
        val canSprint = wantsSprint && !isExhausted && stamina > 0.5f
        isSprinting = canSprint

        if (isSprinting) {
            stamina = (stamina - SPRINT_STAMINA_DRAIN_PER_SEC * safeDt).coerceAtLeast(0f)
            staminaRegenCooldown = STAMINA_REGEN_DELAY
            if (stamina <= 0.1f) {
                isExhausted = true
                isSprinting = false
            }
        } else {
            if (staminaRegenCooldown > 0f) {
                staminaRegenCooldown = (staminaRegenCooldown - safeDt).coerceAtLeast(0f)
            } else if (stamina < MAX_STAMINA) {
                val regenRate = if (inputMag < 0.1f || isCrouching) STAMINA_REGEN_IDLE else STAMINA_REGEN_MOVING
                stamina = (stamina + regenRate * safeDt).coerceAtMost(MAX_STAMINA)
            }
            if (isExhausted && stamina >= EXHAUSTION_RECOVERY_THRESHOLD) {
                isExhausted = false
            }
        }

        // Smooth speed curve: Walk (0.08..0.45) -> Jog (0.45..0.78) -> Run (0.78..1.0) -> Sprint
        val targetSpeed = when {
            inputMag < 0.06f -> 0f
            isCrouching -> CROUCH_SPEED * inputMag
            isSprinting -> SPRINT_SPEED
            inputMag < 0.45f -> MathUtil.lerp(0.6f, WALK_SPEED, inputMag / 0.45f)
            inputMag < 0.78f -> MathUtil.lerp(WALK_SPEED, JOG_SPEED, (inputMag - 0.45f) / 0.33f)
            else -> MathUtil.lerp(JOG_SPEED, RUN_SPEED, (inputMag - 0.78f) / 0.22f)
        }

        val targetVx = wishX * targetSpeed
        val targetVz = wishZ * targetSpeed
        // Crisp acceleration & natural deceleration without sliding while stopped
        val accelSharpness = when {
            !grounded -> 4.5f
            inputMag < 0.06f -> 18f
            else -> 13.5f
        }
        horizontalVelocity = Vec3(
            x = MathUtil.damp(horizontalVelocity.x, targetVx, accelSharpness, safeDt),
            y = 0f,
            z = MathUtil.damp(horizontalVelocity.z, targetVz, accelSharpness, safeDt)
        )
        if (inputMag < 0.06f && horizontalVelocity.lengthXZ() < 0.06f) {
            horizontalVelocity = Vec3.ZERO
        }

        // Smooth character rotation toward movement direction
        val prevYaw = yawDeg
        if (inputMag > 0.08f && wishLen > 1e-4f) {
            val targetYaw = MathUtil.atan2Deg(wishX, wishZ)
            val turnRate = if (isSprinting) 10.5f else 12.5f
            yawDeg = MathUtil.dampAngleDeg(yawDeg, targetYaw, turnRate, safeDt)
        }
        val deltaYaw = MathUtil.normalizeAngleDeg(yawDeg - prevYaw)
        lastAngularVelDegPerSec = if (safeDt > 1e-5f) deltaYaw / safeDt else 0f

        // Jump impulse
        var jumped = false
        if (input.jumpPressed && grounded && stamina >= 4f) {
            isCrouching = false
            velocityY = JUMP_IMPULSE
            grounded = false
            airborneTime = 0f
            stamina = (stamina - JUMP_STAMINA_COST).coerceAtLeast(0f)
            staminaRegenCooldown = STAMINA_REGEN_DELAY
            jumped = true
        }

        val prevPos = position
        val moveResult = physics.moveCharacter(
            currentPos = position,
            horizontalVelocity = horizontalVelocity,
            currentVelocityY = velocityY,
            radius = RADIUS,
            height = currentHeight,
            dt = safeDt,
            dynamicBoxes = vehicleColliders,
            dynamicCapsules = npcColliders
        )
        position = moveResult.position
        velocityY = moveResult.velocityY
        grounded = moveResult.grounded

        if (!grounded) {
            airborneTime += safeDt
        } else {
            airborneTime = 0f
        }

        val dx = position.x - prevPos.x
        val dz = position.z - prevPos.z
        val stepDist = sqrt(dx * dx + dz * dz)
        distanceTraveledMeters += stepDist
        horizontalSpeed = if (safeDt > 1e-5f) stepDist / safeDt else 0f
        if (moveResult.hitWall && horizontalSpeed < 0.22f) {
            horizontalVelocity = Vec3(horizontalVelocity.x * 0.35f, 0f, horizontalVelocity.z * 0.35f)
        }

        val landed = moveResult.landedImpactSpeed > 2.5f
        var landedHard = false
        if (landed) {
            landingRecoveryTimer = 0.24f
            if (moveResult.landedImpactSpeed > 13.5f) {
                val damage = ((moveResult.landedImpactSpeed - 13.5f) * 4.5f).coerceAtMost(45f)
                health = (health - damage).coerceAtLeast(10f)
                landedHard = true
            }
        } else if (grounded && health < MAX_HEALTH && horizontalSpeed < 0.4f) {
            health = (health + 2.5f * safeDt).coerceAtMost(MAX_HEALTH)
        }

        return PlayerStepEvents(
            jumped = jumped,
            landed = landed,
            landedHard = landedHard,
            landedImpactSpeed = if (landed) moveResult.landedImpactSpeed else 0f
        )
    }

    fun resolveAnimationState(): AnimationState {
        return when {
            !grounded && velocityY > 2.0f -> AnimationState.JUMP_START
            !grounded && velocityY > -1.5f -> AnimationState.MIDAIR
            !grounded -> AnimationState.FALLING
            landingRecoveryTimer > 0f && horizontalSpeed < 1.5f -> AnimationState.LANDING
            isCrouching && horizontalSpeed > 0.22f -> AnimationState.CROUCH_WALK
            isCrouching -> AnimationState.CROUCH_IDLE
            isSprinting && horizontalSpeed > 5.8f -> AnimationState.SPRINT
            horizontalSpeed > 4.2f -> AnimationState.RUN
            horizontalSpeed > 2.7f -> AnimationState.JOG
            horizontalSpeed > 0.20f -> {
                // Distinguish gentle directional walk clips when slowly moving
                val absX = abs(lastLocalMoveX)
                val absY = abs(lastLocalMoveY)
                when {
                    lastLocalMoveY < -0.25f && absY >= absX && horizontalSpeed < 1.6f -> AnimationState.WALK_BACKWARD
                    absX > absY * 1.4f && horizontalSpeed < 1.5f -> {
                        if (lastLocalMoveX < 0f) AnimationState.WALK_LEFT else AnimationState.WALK_RIGHT
                    }
                    else -> AnimationState.WALK
                }
            }
            lastAngularVelDegPerSec > 45f -> AnimationState.TURN_LEFT
            lastAngularVelDegPerSec < -45f -> AnimationState.TURN_RIGHT
            else -> AnimationState.IDLE
        }
    }

    fun snapshot(): PlayerSnapshot = PlayerSnapshot(
        position = position,
        yawDeg = yawDeg,
        horizontalSpeed = horizontalSpeed,
        velocityY = velocityY,
        grounded = grounded,
        isCrouching = isCrouching,
        isSprinting = isSprinting,
        health = health,
        stamina = stamina,
        isExhausted = isExhausted,
        animationState = resolveAnimationState(),
        playtimeSeconds = playtimeSeconds,
        distanceTraveledMeters = distanceTraveledMeters
    )

    fun isMoving(): Boolean = abs(horizontalSpeed) > 0.2f
}
