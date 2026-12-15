package com.example.game.player

import com.example.game.audio.CharacterFootstepAudioSpec
import com.example.game.audio.FootSide
import com.example.game.audio.MovementGait
import com.example.game.gltf.GltfAsset
import com.example.game.gltf.SkeletalAnimator
import com.example.game.math.MathUtil
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class AnimationState(
    val displayLabel: String,
    val clipName: String,
    val nominalSpeed: Float,
    val loop: Boolean
) {
    IDLE("IDLE", "idle", 0f, true),
    WALK("WALKING", "walk_forward", 2.2f, true),
    WALK_BACKWARD("BACKING UP", "walk_backward", 1.8f, true),
    WALK_LEFT("STRAFE LEFT", "walk_left", 1.9f, true),
    WALK_RIGHT("STRAFE RIGHT", "walk_right", 1.9f, true),
    JOG("JOGGING", "jog", 3.6f, true),
    RUN("RUNNING", "run", 5.2f, true),
    SPRINT("SPRINTING", "sprint", 8.2f, true),
    TURN_LEFT("TURNING", "turn_left", 0f, true),
    TURN_RIGHT("TURNING", "turn_right", 0f, true),
    JUMP_PREP("JUMPING", "jump_prep", 0f, false),
    JUMP_START("JUMPING", "jump_takeoff", 0f, false),
    MIDAIR("MIDAIR", "midair", 0f, true),
    FALLING("FALLING", "falling", 0f, true),
    LANDING("LANDING", "landing", 0f, false),
    CROUCH_IDLE("CROUCHING", "crouch_idle", 0f, true),
    CROUCH_WALK("STEALTH WALK", "crouch_walk", 2.0f, true),
    // Phase 2.4 Dedicated Vehicle Skeletal Animations (replacing Phase 2.3 temporary crouch hack)
    VEHICLE_DOOR_OPEN("OPENING DOOR", "veh_door_open", 0f, false),
    VEHICLE_ENTER("ENTERING", "veh_enter", 0f, false),
    VEHICLE_DRIVE_IDLE("DRIVING", "veh_drive_idle", 0f, true),
    VEHICLE_STEER_LEFT("STEERING LEFT", "veh_steer_left", 0f, true),
    VEHICLE_STEER_RIGHT("STEERING RIGHT", "veh_steer_right", 0f, true),
    VEHICLE_EXIT("EXITING", "veh_exit", 0f, false),
    MOTO_MOUNT("MOUNTING", "moto_mount", 0f, false),
    MOTO_RIDE("RIDING", "moto_ride", 0f, true),
    MOTO_DISMOUNT("DISMOUNTING", "moto_dismount", 0f, false),
    BIKE_MOUNT("MOUNTING", "bike_mount", 0f, false),
    BIKE_PEDAL("PEDALING", "bike_pedal", 5.5f, true),
    BIKE_DISMOUNT("DISMOUNTING", "bike_dismount", 0f, false),
    // Phase 3.1 Ambient NPC & Pedestrian Skeletal Animations (14 clips)
    NPC_STAND_RELAXED("STANDING", "npc_stand_relaxed", 0f, true),
    NPC_LOOK_LR("LOOKING", "npc_look_lr", 0f, true),
    NPC_LOOK_AROUND("OBSERVING", "npc_look_around", 0f, true),
    NPC_CHECK_WATCH("CHECKING WATCH", "npc_check_watch", 0f, true),
    NPC_PHONE_LOOK("ON PHONE", "npc_phone_look", 0f, true),
    NPC_PHONE_CALL("CALLING", "npc_phone_call", 0f, true),
    NPC_WAIT("WAITING", "npc_wait", 0f, true),
    NPC_TALK("CHATTING", "npc_talk", 0f, true),
    NPC_WAVE("WAVING", "npc_wave", 0f, false),
    NPC_SIT_IDLE("SITTING", "npc_sit_idle", 0f, true),
    NPC_STAND_UP("STANDING UP", "npc_stand_up", 0f, false),
    NPC_STRETCH("STRETCHING", "npc_stretch", 0f, false),
    NPC_STARTLED("STARTLED", "npc_startled", 0f, false),
    NPC_SIDESTEP("YIELDING", "npc_sidestep", 1.6f, true);

    val isVehicleState: Boolean
        get() = ordinal in VEHICLE_DOOR_OPEN.ordinal..BIKE_DISMOUNT.ordinal

    val isNpcAmbientState: Boolean
        get() = ordinal >= NPC_STAND_RELAXED.ordinal
}

/**
 * Legacy diagnostic fallback pose (retained ONLY if a glTF .glb character asset fails to load).
 */
data class HumanoidPose(
    val pelvisHeight: Float = 0.94f,
    val pelvisRollDeg: Float = 0f,
    val torsoPitchDeg: Float = 0f,
    val torsoTwistDeg: Float = 0f,
    val headPitchDeg: Float = 0f,
    val leftUpperArmPitchDeg: Float = 0f,
    val leftUpperArmRollDeg: Float = 6f,
    val leftForearmPitchDeg: Float = -10f,
    val rightUpperArmPitchDeg: Float = 0f,
    val rightUpperArmRollDeg: Float = -6f,
    val rightForearmPitchDeg: Float = -10f,
    val leftThighPitchDeg: Float = 0f,
    val leftKneePitchDeg: Float = 0f,
    val rightThighPitchDeg: Float = 0f,
    val rightKneePitchDeg: Float = 0f
)

data class AnimationUpdateResult(
    val pose: HumanoidPose,
    val footstepTriggered: Boolean,
    val isHeavyStep: Boolean,
    val footSide: FootSide = FootSide.LEFT,
    val movementGait: MovementGait = MovementGait.WALK
)

/**
 * Phase 2.1–2.4 Advanced Skeletal Animation Manager:
 * - Drives 29 real glTF 2.0 skeletal clips via SkeletalAnimator with Quaternion SLERP & crossfading
 * - Speed-synchronized locomotion & bicycle pedaling cadence (prevents foot sliding)
 * - Procedural steering-wheel, handlebar-lean, pedal & terrain-slope IK overlays
 * - Ground-aware foot alignment for on-foot locomotion (automatically bypassed when seated in vehicles)
 * - Retains procedural HumanoidPose purely as an explicit diagnostic fallback
 */
class AnimationManager {
    var currentState: AnimationState = AnimationState.IDLE
        private set
    var currentPose: HumanoidPose = HumanoidPose()
        private set

    @Volatile
    var skeletalAnimator: SkeletalAnimator? = null
        private set

    private var idleTime: Float = 0f
    private var stridePhase: Float = 0f
    private var fallbackPrevPhaseNorm: Float = 0f
    private var lastFootSide: FootSide = FootSide.LEFT

    fun bindGltfAsset(asset: GltfAsset) {
        val animator = SkeletalAnimator(asset)
        animator.playClip(currentState.clipName, blendTimeSec = 0.01f, loop = currentState.loop)
        skeletalAnimator = animator
    }

    fun reset() {
        currentState = AnimationState.IDLE
        currentPose = HumanoidPose()
        idleTime = 0f
        stridePhase = 0f
        fallbackPrevPhaseNorm = 0f
        lastFootSide = FootSide.LEFT
        skeletalAnimator?.clearVehicleIk()
        skeletalAnimator?.setGroundSlopePitch(0f)
        skeletalAnimator?.playClip("idle", blendTimeSec = 0.05f, loop = true)
    }

    fun setVehicleIk(
        steerNormalized: Float,
        isTwoWheeler: Boolean,
        isBicycle: Boolean,
        leanDeg: Float,
        pedalPhaseRad: Float
    ) {
        skeletalAnimator?.setVehicleIk(
            steerNormalized = steerNormalized,
            isTwoWheeler = isTwoWheeler,
            isBicycle = isBicycle,
            leanDeg = leanDeg,
            pedalPhaseRad = pedalPhaseRad
        )
    }

    fun clearVehicleIk() {
        skeletalAnimator?.clearVehicleIk()
    }

    fun setGroundSlopePitch(slopeDeg: Float) {
        skeletalAnimator?.setGroundSlopePitch(slopeDeg)
    }

    fun update(
        targetState: AnimationState,
        horizontalSpeed: Float,
        grounded: Boolean = true,
        dt: Float
    ): AnimationUpdateResult {
        val safeDt = dt.coerceIn(0f, 0.05f)
        val stateChanged = targetState != currentState
        currentState = targetState
        idleTime += safeDt

        val isHeavyStep = targetState == AnimationState.SPRINT || targetState == AnimationState.RUN
        val movementGait = resolveMovementGait(targetState)
        val isLocomotion = targetState == AnimationState.WALK ||
            targetState == AnimationState.WALK_BACKWARD ||
            targetState == AnimationState.WALK_LEFT ||
            targetState == AnimationState.WALK_RIGHT ||
            targetState == AnimationState.JOG ||
            targetState == AnimationState.RUN ||
            targetState == AnimationState.SPRINT ||
            targetState == AnimationState.CROUCH_WALK

        // Drive real glTF 2.0 SkeletalAnimator when bound
        val animator = skeletalAnimator
        var footstepTriggered = false
        var footSide = lastFootSide
        if (animator != null) {
            if (stateChanged) {
                val blendTime = when (targetState) {
                    AnimationState.JUMP_PREP -> 0.06f
                    AnimationState.JUMP_START, AnimationState.LANDING -> 0.10f
                    AnimationState.SPRINT -> 0.14f
                    AnimationState.VEHICLE_DOOR_OPEN, AnimationState.VEHICLE_ENTER, AnimationState.VEHICLE_EXIT,
                    AnimationState.MOTO_MOUNT, AnimationState.MOTO_DISMOUNT,
                    AnimationState.BIKE_MOUNT, AnimationState.BIKE_DISMOUNT -> 0.10f
                    AnimationState.VEHICLE_STEER_LEFT, AnimationState.VEHICLE_STEER_RIGHT,
                    AnimationState.VEHICLE_DRIVE_IDLE -> 0.14f
                    else -> 0.18f
                }
                animator.playClip(targetState.clipName, blendTimeSec = blendTime, loop = targetState.loop)
            }
            val playbackSpeed = when {
                targetState == AnimationState.BIKE_PEDAL ->
                    if (horizontalSpeed > 0.35f) (horizontalSpeed / 4.2f).coerceIn(0.35f, 1.85f) else 0.05f
                isLocomotion && targetState.nominalSpeed > 0.1f ->
                    (horizontalSpeed / targetState.nominalSpeed).coerceIn(0.45f, 1.55f)
                else -> 1.0f
            }
            val useGroundAlign = grounded && !targetState.isVehicleState
            footstepTriggered = animator.update(
                dt = safeDt,
                playbackSpeed = playbackSpeed,
                isLocomotionStride = isLocomotion && grounded,
                groundAligned = useGroundAlign
            )
            if (footstepTriggered) {
                footSide = animator.lastFootstepSide
                lastFootSide = footSide
            }
        } else {
            // Diagnostic fallback procedural pose evaluation aligned to the same 0.25 (L) / 0.75 (R) heel strikes
            if (isLocomotion && grounded) {
                val clipDurSec = when (targetState) {
                    AnimationState.SPRINT -> 0.46f
                    AnimationState.RUN -> 0.58f
                    AnimationState.JOG -> 0.72f
                    AnimationState.CROUCH_WALK -> 0.95f
                    else -> 1.00f
                }
                val speedScale = if (targetState.nominalSpeed > 0.1f) {
                    (horizontalSpeed / targetState.nominalSpeed).coerceIn(0.45f, 1.55f)
                } else 1.0f
                stridePhase = (stridePhase + (2f * PI.toFloat() * safeDt * speedScale / clipDurSec)) % (2f * PI.toFloat())
                val currNorm = (stridePhase / (2f * PI.toFloat())).coerceIn(0f, 1f)
                if (SkeletalAnimator.crossedPhaseMarker(
                        fallbackPrevPhaseNorm,
                        currNorm,
                        CharacterFootstepAudioSpec.LEFT_HEEL_STRIKE_PHASE
                    )
                ) {
                    footstepTriggered = true
                    footSide = FootSide.LEFT
                    lastFootSide = FootSide.LEFT
                } else if (SkeletalAnimator.crossedPhaseMarker(
                        fallbackPrevPhaseNorm,
                        currNorm,
                        CharacterFootstepAudioSpec.RIGHT_HEEL_STRIKE_PHASE
                    )
                ) {
                    footstepTriggered = true
                    footSide = FootSide.RIGHT
                    lastFootSide = FootSide.RIGHT
                }
                fallbackPrevPhaseNorm = currNorm
            } else {
                fallbackPrevPhaseNorm = (stridePhase / (2f * PI.toFloat())).coerceIn(0f, 1f)
            }
            updateFallbackPose(targetState, horizontalSpeed, safeDt)
        }

        return AnimationUpdateResult(
            pose = currentPose,
            footstepTriggered = footstepTriggered,
            isHeavyStep = isHeavyStep,
            footSide = footSide,
            movementGait = movementGait
        )
    }

    companion object {
        fun resolveMovementGait(state: AnimationState): MovementGait = when (state) {
            AnimationState.CROUCH_WALK, AnimationState.CROUCH_IDLE -> MovementGait.CROUCH
            AnimationState.JOG -> MovementGait.JOG
            AnimationState.RUN -> MovementGait.RUN
            AnimationState.SPRINT -> MovementGait.SPRINT
            else -> MovementGait.WALK
        }
    }

    /**
     * Evaluates idle skeletal animation during live 3D Character Customization preview.
     */
    fun updatePreviewIdle(dt: Float) {
        val animator = skeletalAnimator ?: return
        animator.clearVehicleIk()
        animator.setGroundSlopePitch(0f)
        if (animator.currentClipName != "idle") {
            animator.playClip("idle", blendTimeSec = 0.15f, loop = true)
        }
        animator.update(dt = dt.coerceIn(0f, 0.05f), playbackSpeed = 1.0f, isLocomotionStride = false, groundAligned = true)
    }

    private fun updateFallbackPose(state: AnimationState, speed: Float, dt: Float) {
        val s = sin(stridePhase)
        val c = cos(stridePhase)
        val target = when (state) {
            AnimationState.CROUCH_IDLE, AnimationState.CROUCH_WALK -> HumanoidPose(
                pelvisHeight = 0.64f, torsoPitchDeg = 20f,
                leftThighPitchDeg = -48f, leftKneePitchDeg = 86f,
                rightThighPitchDeg = -48f, rightKneePitchDeg = 86f
            )
            AnimationState.WALK, AnimationState.JOG, AnimationState.RUN, AnimationState.SPRINT -> {
                val amp = (speed / 5f).coerceIn(0.4f, 1.2f)
                HumanoidPose(
                    pelvisHeight = 0.91f + abs(c) * 0.04f,
                    torsoPitchDeg = 10f * amp,
                    leftThighPitchDeg = -s * 36f * amp,
                    leftKneePitchDeg = max(0f, c) * 45f * amp,
                    rightThighPitchDeg = s * 36f * amp,
                    rightKneePitchDeg = max(0f, -c) * 45f * amp
                )
            }
            else -> HumanoidPose()
        }
        currentPose = HumanoidPose(
            pelvisHeight = MathUtil.damp(currentPose.pelvisHeight, target.pelvisHeight, 12f, dt),
            torsoPitchDeg = MathUtil.damp(currentPose.torsoPitchDeg, target.torsoPitchDeg, 12f, dt),
            leftThighPitchDeg = MathUtil.damp(currentPose.leftThighPitchDeg, target.leftThighPitchDeg, 12f, dt),
            leftKneePitchDeg = MathUtil.damp(currentPose.leftKneePitchDeg, target.leftKneePitchDeg, 12f, dt),
            rightThighPitchDeg = MathUtil.damp(currentPose.rightThighPitchDeg, target.rightThighPitchDeg, 12f, dt),
            rightKneePitchDeg = MathUtil.damp(currentPose.rightKneePitchDeg, target.rightKneePitchDeg, 12f, dt)
        )
    }
}
