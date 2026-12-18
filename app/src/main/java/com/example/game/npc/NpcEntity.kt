package com.example.game.npc

import com.example.game.audio.FootSide
import com.example.game.math.Vec3
import com.example.game.physics.PedestrianImpactSeverity
import com.example.game.player.AnimationState
import com.example.game.world.DistrictId
import com.example.game.world.SectorId

/**
 * Reusable pooled pedestrian entity (zero per-frame heap allocations during simulation).
 * Visual rendering shares the two GPU-resident Character GLBs (Male/Female) via appearance tints & scales.
 */
class NpcInstance(val poolSlot: Int) {
    var npcId: Int = -1
    var active: Boolean = false
    var seed: Int = 0

    // Identity & appearance
    var preset: NpcAppearancePreset = NpcAppearanceCatalog.presets[0]
    var identity: NpcIdentityProfile = NpcIdentityCatalog.importantResidents[0]
    var homeDistrict: DistrictId = DistrictId.SUNSET_DISTRICT
    var currentSector: SectorId = SectorId.fromWorld(0f, 0f)

    // Spatial kinematics
    var x: Float = 0f
    var y: Float = 0f
    var z: Float = 0f
    var vx: Float = 0f
    var vz: Float = 0f
    var yawDeg: Float = 0f
    var targetYawDeg: Float = 0f
    var horizontalSpeed: Float = 0f
    var desiredSpeed: Float = 0f

    // Behavior state machine
    var state: NpcBehaviorState = NpcBehaviorState.IDLE
    var previousState: NpcBehaviorState = NpcBehaviorState.IDLE
    var stateTimerSec: Float = 0f
    var stateDurationSec: Float = 3f
    var ambientSubClip: AnimationState = AnimationState.NPC_STAND_RELAXED
    var wantsToJog: Boolean = false
    var crossingCommitted: Boolean = false
    var waitingCrosswalkAxisNS: Boolean = false
    var waitingCrosswalkLight: Boolean = false
    var crossingLookTimerSec: Float = 0f

    // Navigation & activity state
    val path: ArrayList<PedPathWaypoint> = ArrayList(24)
    var pathIndex: Int = 0
    var waitingForPath: Boolean = false
    var destinationPos: Vec3? = null
    var reservedActivity: NpcActivityPoint? = null
    var lastActivityId: String? = null

    // Stuck detection & smooth recovery
    var lastProgressX: Float = 0f
    var lastProgressZ: Float = 0f
    var stuckAccumulatorSec: Float = 0f
    var stuckRecoveryAttempts: Int = 0
    var recoveryEscapeYawDeg: Float = 0f
    var hasEscapeHeading: Boolean = false

    // Reactions, impact physics & interaction
    var threatSourceX: Float = 0f
    var threatSourceZ: Float = 0f
    var reactionCooldownSec: Float = 0f
    var impactRecoveryTimerSec: Float = 0f
    var knockbackVx: Float = 0f
    var knockbackVz: Float = 0f
    var lastImpactSeverity: PedestrianImpactSeverity = PedestrianImpactSeverity.NONE
    var lastImpactSpeedMps: Float = 0f
    var memoryEventCooldownSec: Float = 0f
    var impactMemoryRecorded: Boolean = false
    var isInteractingWithPlayer: Boolean = false
    var greetedPlayerCount: Int = 0
    var pausedActivitySnapshot: NpcPausedActivitySnapshot? = null
    var interactionTimerSec: Float = 0f
    var interactionGesture: DialogueGesture = DialogueGesture.WAVE

    // Phase 3.3.6 O(1) zero-allocation cached 5-axis relationship & social stance fields
    var cachedMemoryVersion: Long = -1L
    var cachedIdentityId: String = ""
    var cachedTier: NpcRelationshipTier = NpcRelationshipTier.STRANGER
    var cachedSocialStance: NpcSocialStance = NpcSocialStance.POLITE_ACQUAINTANCE
    var cachedFriendship: Float = NpcRelationshipSocialSpec.DEFAULT_FRIENDSHIP
    var cachedTrust: Float = NpcRelationshipSocialSpec.DEFAULT_TRUST
    var cachedRespect: Float = NpcRelationshipSocialSpec.DEFAULT_RESPECT
    var cachedFear: Float = NpcRelationshipSocialSpec.DEFAULT_FEAR
    var cachedHostility: Float = NpcRelationshipSocialSpec.DEFAULT_HOSTILITY
    var cachedRecognizedPlayer: Boolean = false
    var cachedCanOfferAssistance: Boolean = false
    var cachedShouldAvoidPlayer: Boolean = false
    var socialAvoidanceCooldownSec: Float = 0f

    // Procedural gaze, emotion, expression & animation state
    val emotionState: NpcEmotionState = NpcEmotionState()
    var headLookYawDeg: Float = 0f
    var headLookPitchDeg: Float = 0f
    var animState: AnimationState = AnimationState.NPC_STAND_RELAXED
    var animPhaseOffset: Float = 0f
    var animatorPoolIndex: Int = -1
    var footstepPending: Boolean = false
    var footstepSide: FootSide = FootSide.LEFT
    var offscreenStridePhase: Float = 0f
    var lastFootstepAudioTimeSec: Float = -10f

    // LOD & visibility
    var lodLevel: NpcLodLevel = NpcLodLevel.MID_MEDIUM
    var distanceToPlayer: Float = 999f
    var isInCameraFrustum: Boolean = false
    var fadeAlpha: Float = 1f
    var aiTickOffset: Int = poolSlot
    var animTickOffset: Int = poolSlot

    // Deterministic lightweight PRNG per NPC so timers/decisions never synchronize
    private var rngState: Int = 0x517CC1B7

    fun nextRand01(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return ((x ushr 8) and 0xFFFFFF) / 16777216f
    }

    fun nextRandRange(minVal: Float, maxVal: Float): Float =
        minVal + (maxVal - minVal) * nextRand01()

    fun activate(
        id: Int,
        spawnSeed: Int,
        appearance: NpcAppearancePreset,
        spawnPos: Vec3,
        initialYawDeg: Float,
        district: DistrictId,
        identityProfile: NpcIdentityProfile? = null
    ) {
        npcId = id
        active = true
        seed = spawnSeed
        rngState = (spawnSeed * 747796405 + 289133645) or 1

        preset = appearance
        homeDistrict = district
        identity = identityProfile ?: fallbackDeterministicIdentity(spawnSeed, appearance, district)
        currentSector = SectorId.fromWorld(spawnPos.x, spawnPos.z)

        x = spawnPos.x
        y = spawnPos.y
        z = spawnPos.z
        vx = 0f
        vz = 0f
        yawDeg = initialYawDeg
        targetYawDeg = initialYawDeg
        horizontalSpeed = 0f
        desiredSpeed = 0f

        state = NpcBehaviorState.STAND
        previousState = NpcBehaviorState.IDLE
        stateTimerSec = 0f
        stateDurationSec = nextRandRange(0.4f, 2.2f) * identity.personality.activityDurationMultiplier()
        ambientSubClip = AnimationState.NPC_STAND_RELAXED
        val jogBias = appearance.walkingStyle.preferJogChance +
            ((identity.personality.clampedConfidence - 0.5f) * 0.08f).coerceAtLeast(0f)
        wantsToJog = nextRand01() < jogBias.coerceIn(0f, 0.85f)
        crossingCommitted = false
        waitingCrosswalkAxisNS = false
        waitingCrosswalkLight = false
        crossingLookTimerSec = 0f

        path.clear()
        pathIndex = 0
        waitingForPath = false
        destinationPos = null
        reservedActivity = null
        lastActivityId = null

        lastProgressX = spawnPos.x
        lastProgressZ = spawnPos.z
        stuckAccumulatorSec = 0f
        stuckRecoveryAttempts = 0
        recoveryEscapeYawDeg = initialYawDeg
        hasEscapeHeading = false

        threatSourceX = 0f
        threatSourceZ = 0f
        reactionCooldownSec = 0f
        impactRecoveryTimerSec = 0f
        knockbackVx = 0f
        knockbackVz = 0f
        lastImpactSeverity = PedestrianImpactSeverity.NONE
        lastImpactSpeedMps = 0f
        memoryEventCooldownSec = 0f
        impactMemoryRecorded = false
        isInteractingWithPlayer = false
        greetedPlayerCount = 0
        pausedActivitySnapshot = null
        interactionTimerSec = 0f
        interactionGesture = DialogueGesture.WAVE
        cachedMemoryVersion = -1L
        cachedIdentityId = ""
        cachedTier = NpcRelationshipTier.STRANGER
        cachedSocialStance = NpcSocialStance.POLITE_ACQUAINTANCE
        cachedFriendship = NpcRelationshipSocialSpec.DEFAULT_FRIENDSHIP
        cachedTrust = NpcRelationshipSocialSpec.DEFAULT_TRUST
        cachedRespect = NpcRelationshipSocialSpec.DEFAULT_RESPECT
        cachedFear = NpcRelationshipSocialSpec.DEFAULT_FEAR
        cachedHostility = NpcRelationshipSocialSpec.DEFAULT_HOSTILITY
        cachedRecognizedPlayer = false
        cachedCanOfferAssistance = false
        cachedShouldAvoidPlayer = false
        socialAvoidanceCooldownSec = 0f

        headLookYawDeg = 0f
        headLookPitchDeg = 0f
        emotionState.reset(spawnSeed, identity.personality)
        animState = AnimationState.NPC_STAND_RELAXED
        animPhaseOffset = nextRand01()
        animatorPoolIndex = -1
        footstepPending = false
        footstepSide = FootSide.LEFT
        offscreenStridePhase = animPhaseOffset
        lastFootstepAudioTimeSec = -10f

        lodLevel = NpcLodLevel.MID_MEDIUM
        distanceToPlayer = 999f
        isInCameraFrustum = false
        fadeAlpha = 0.05f
    }

    private fun fallbackDeterministicIdentity(
        spawnSeed: Int,
        appearance: NpcAppearancePreset,
        district: DistrictId
    ): NpcIdentityProfile = NpcIdentityProfile(
        identityId = "amb_fallback_${spawnSeed and 0x7FFFFFFF}",
        tier = NpcIdentityTier.AMBIENT_DETERMINISTIC,
        fullName = appearance.displayName,
        occupation = appearance.archetype.displayName,
        backgroundSummary = "Walking around ${district.displayName}.",
        homeDistrict = district,
        archetype = appearance.archetype,
        bodyPreset = appearance.bodyPreset,
        personality = NpcPersonalityTraits.NEUTRAL,
        generationSeed = spawnSeed
    )

    fun deactivate() {
        reservedActivity?.release(npcId)
        reservedActivity = null
        path.clear()
        pathIndex = 0
        waitingForPath = false
        destinationPos = null
        isInteractingWithPlayer = false
        pausedActivitySnapshot = null
        interactionTimerSec = 0f
        memoryEventCooldownSec = 0f
        impactMemoryRecorded = false
        knockbackVx = 0f
        knockbackVz = 0f
        lastImpactSeverity = PedestrianImpactSeverity.NONE
        lastImpactSpeedMps = 0f
        hasEscapeHeading = false
        interactionGesture = DialogueGesture.WAVE
        cachedMemoryVersion = -1L
        cachedIdentityId = ""
        cachedTier = NpcRelationshipTier.STRANGER
        cachedSocialStance = NpcSocialStance.POLITE_ACQUAINTANCE
        cachedFriendship = NpcRelationshipSocialSpec.DEFAULT_FRIENDSHIP
        cachedTrust = NpcRelationshipSocialSpec.DEFAULT_TRUST
        cachedRespect = NpcRelationshipSocialSpec.DEFAULT_RESPECT
        cachedFear = NpcRelationshipSocialSpec.DEFAULT_FEAR
        cachedHostility = NpcRelationshipSocialSpec.DEFAULT_HOSTILITY
        cachedRecognizedPlayer = false
        cachedCanOfferAssistance = false
        cachedShouldAvoidPlayer = false
        socialAvoidanceCooldownSec = 0f
        emotionState.reset(0, NpcPersonalityTraits.NEUTRAL)
        active = false
        npcId = -1
        animatorPoolIndex = -1
        footstepPending = false
        footstepSide = FootSide.LEFT
        offscreenStridePhase = 0f
        lastFootstepAudioTimeSec = -10f
    }

    /**
     * Captures the NPC's current activity/navigation state so they pause cleanly during
     * player conversation and resume their exact route or activity afterward.
     */
    fun pauseActivityForConversation(): NpcPausedActivitySnapshot {
        val existing = pausedActivitySnapshot
        if (existing != null) {
            isInteractingWithPlayer = true
            interactionTimerSec = 0f
            return existing
        }
        val actType = reservedActivity?.activityType
        val snap = NpcPausedActivitySnapshot(
            state = state,
            previousState = previousState,
            stateTimerSec = stateTimerSec,
            stateDurationSec = stateDurationSec,
            ambientSubClip = ambientSubClip,
            targetYawDeg = targetYawDeg,
            wantsToJog = wantsToJog,
            activityType = actType,
            activityLabel = actType?.label ?: if (state == NpcBehaviorState.WALK || state == NpcBehaviorState.JOG) state.label else null
        )
        pausedActivitySnapshot = snap
        isInteractingWithPlayer = true
        interactionTimerSec = 0f
        vx = 0f
        vz = 0f
        horizontalSpeed = 0f
        desiredSpeed = 0f
        return snap
    }

    /**
     * Restores the NPC's paused state, remaining timer, facing yaw, and activity/path cleanly
     * when a player conversation closes.
     */
    fun resumePausedActivity() {
        val snap = pausedActivitySnapshot
        pausedActivitySnapshot = null
        isInteractingWithPlayer = false
        interactionTimerSec = 0f
        if (snap != null && state != NpcBehaviorState.FLEE_DANGER && state != NpcBehaviorState.RECOVER_IMPACT) {
            state = snap.state
            previousState = snap.previousState
            stateTimerSec = snap.stateTimerSec
            stateDurationSec = snap.stateDurationSec
            ambientSubClip = snap.ambientSubClip
            targetYawDeg = snap.targetYawDeg
            wantsToJog = snap.wantsToJog
        }
    }

    fun transitionState(next: NpcBehaviorState, durationSec: Float) {
        if (state != next) {
            previousState = state
            state = next
        }
        stateTimerSec = 0f
        stateDurationSec = durationSec
    }

    fun hasActivePath(): Boolean = pathIndex < path.size

    fun currentWaypoint(): PedPathWaypoint? = if (pathIndex in path.indices) path[pathIndex] else null

    fun setPath(waypoints: List<PedPathWaypoint>) {
        path.clear()
        path.addAll(waypoints)
        pathIndex = 0
        waitingForPath = false
    }

    fun positionVec(): Vec3 = Vec3(x, y, z)
}
