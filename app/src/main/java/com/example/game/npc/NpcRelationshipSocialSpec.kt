package com.example.game.npc

/**
 * High-level behavioral stance derived from the 5 dynamic relationship axes
 * (friendship, trust, respect, fear, hostility) + NPC personality traits.
 */
enum class NpcSocialStance(
    val displayLabel: String,
    val greetingRadiusM: Float,
    val personalSpaceRadiusM: Float,
    val offersAssistance: Boolean,
    val avoidsPlayer: Boolean,
    val defaultEmotion: NpcEmotion
) {
    TRUSTED_CONFIDANT(
        displayLabel = "Trusted Confidant",
        greetingRadiusM = 7.5f,
        personalSpaceRadiusM = 1.6f,
        offersAssistance = true,
        avoidsPlayer = false,
        defaultEmotion = NpcEmotion.HAPPINESS
    ),
    HELPFUL_FRIEND(
        displayLabel = "Helpful Friend",
        greetingRadiusM = 6.0f,
        personalSpaceRadiusM = 1.8f,
        offersAssistance = true,
        avoidsPlayer = false,
        defaultEmotion = NpcEmotion.HAPPINESS
    ),
    POLITE_ACQUAINTANCE(
        displayLabel = "Polite Acquaintance",
        greetingRadiusM = 4.4f,
        personalSpaceRadiusM = 2.1f,
        offersAssistance = false,
        avoidsPlayer = false,
        defaultEmotion = NpcEmotion.NEUTRAL
    ),
    GUARDED_STRANGER(
        displayLabel = "Guarded",
        greetingRadiusM = 3.4f,
        personalSpaceRadiusM = 2.6f,
        offersAssistance = false,
        avoidsPlayer = false,
        defaultEmotion = NpcEmotion.SURPRISE
    ),
    FEARFUL_AVOIDANT(
        displayLabel = "Fearful & Avoidant",
        greetingRadiusM = 0.0f,
        personalSpaceRadiusM = 4.8f,
        offersAssistance = false,
        avoidsPlayer = true,
        defaultEmotion = NpcEmotion.FEAR
    ),
    HOSTILE_COLD(
        displayLabel = "Hostile & Distant",
        greetingRadiusM = 0.0f,
        personalSpaceRadiusM = 3.8f,
        offersAssistance = false,
        avoidsPlayer = true,
        defaultEmotion = NpcEmotion.ANGER
    )
}

/**
 * Zero-allocation ambient social decision produced by [NpcSocialBehaviorController] during AI ticks.
 */
enum class NpcSocialReactionType {
    NONE,
    WARM_RECOGNITION_GREET,
    POLITE_NOD_GREET,
    ASSISTANCE_READY_WAVE,
    FEARFUL_AVOID_STEP_BACK,
    FEARFUL_FLEE_SPRINT,
    HOSTILE_AVOID_DISTANCE,
    HOSTILE_GLARE
}

/**
 * Reusable scratch directive populated in-place (zero heap allocations during hot AI ticks).
 */
class NpcSocialDirective {
    var reaction: NpcSocialReactionType = NpcSocialReactionType.NONE
    var emotion: NpcEmotion = NpcEmotion.NEUTRAL
    var emotionIntensity: Float = 0f
    var gesture: NpcBodyGesture = NpcBodyGesture.NONE
    var avoidanceSpeedMps: Float = 0f
    var holdDurationSec: Float = 0f

    fun clear() {
        reaction = NpcSocialReactionType.NONE
        emotion = NpcEmotion.NEUTRAL
        emotionIntensity = 0f
        gesture = NpcBodyGesture.NONE
        avoidanceSpeedMps = 0f
        holdDurationSec = 0f
    }
}

/**
 * Phase 3.3.6 1:1 Kotlin mirror of `app/src/main/assets/specs/npc_relationship_social_specs.json`.
 * Shared deterministic contract across Android (InfinityEngine), Linux (Godot 4), and Windows (Godot 4).
 */
object NpcRelationshipSocialSpec {
    const val SCHEMA_VERSION = 1
    const val SPEC_ID = "npc_relationship_social_v1"
    const val REVISION = "PHASE-3.3.6"
    const val OFFLINE_ONLY = true
    const val PAID_APIS_REQUIRED = false

    const val AXIS_MIN = 0f
    const val AXIS_MAX = 100f

    // Baseline modulation constants (1:1 with JSON)
    const val DEFAULT_FRIENDSHIP = 20f
    const val DEFAULT_TRUST = 25f
    const val DEFAULT_RESPECT = 25f
    const val DEFAULT_FEAR = 0f
    const val DEFAULT_HOSTILITY = 0f

    const val BASELINE_FRIENDSHIP_BASE = 16f
    const val BASELINE_FRIENDSHIP_FRIENDLINESS_WEIGHT = 12f
    const val BASELINE_TRUST_BASE = 18f
    const val BASELINE_TRUST_PATIENCE_WEIGHT = 10f
    const val BASELINE_TRUST_AGGRESSION_PENALTY = 6f
    const val BASELINE_RESPECT_BASE = 20f
    const val BASELINE_RESPECT_CONFIDENCE_WEIGHT = 10f
    const val BASELINE_FEAR_BASE = 2f
    const val BASELINE_FEAR_LOW_CONFIDENCE_WEIGHT = 12f
    const val BASELINE_HOSTILITY_AGGRESSION_THRESHOLD = 0.65f
    const val BASELINE_HOSTILITY_AGGRESSION_SCALE = 14f

    // Gradual dynamics & diminishing returns (1:1 with JSON)
    val DIMINISHING_RETURNS_SCHEDULE: FloatArray = floatArrayOf(1.0f, 0.86f, 0.74f, 0.64f, 0.56f)
    const val DIMINISHING_RETURNS_FLOOR = 0.54f
    const val MAX_SINGLE_EVENT_POSITIVE_DELTA = 14.0f
    const val MAX_SINGLE_EVENT_NEGATIVE_DELTA = 42.0f
    const val POSITIVE_EVENT_REPEAT_COOLDOWN_SEC = 12.0f
    const val AMBIENT_GREETING_COOLDOWN_SEC = 9.5f
    const val SOCIAL_AVOIDANCE_COOLDOWN_SEC = 4.5f
    const val RECOVERY_STEP_INTERVAL_SEC = 1.0f
    const val FEAR_CALM_DECAY_PER_SEC = 0.32f
    const val FEAR_UNRESOLVED_INCIDENT_DECAY_SCALE = 0.35f
    const val MILD_HOSTILITY_DECAY_PER_SEC = 0.18f
    const val SEVERE_UNRESOLVED_HOSTILITY_FLOOR = 38.0f

    // Assistance eligibility rules (1:1 with JSON)
    const val MIN_FRIENDSHIP_FOR_ASSISTANCE = 36.0f
    const val MIN_TRUST_FOR_ASSISTANCE = 40.0f
    const val MIN_RESPECT_FOR_ASSISTANCE = 48.0f
    const val MAX_HOSTILITY_FOR_ASSISTANCE = 22.0f
    const val MAX_FEAR_FOR_ASSISTANCE = 32.0f
    const val DISTRICT_TIP_VARIANTS_PER_DISTRICT = 3

    // Avoidance thresholds & bounds (1:1 with JSON)
    const val FEAR_AVOIDANCE_THRESHOLD = 42.0f
    const val FEAR_FLEE_THRESHOLD = 72.0f
    const val HOSTILITY_AVOIDANCE_THRESHOLD = 50.0f
    const val AVOIDANCE_TRIGGER_RADIUS_M = 6.5f
    const val FEAR_PERSONAL_SPACE_RADIUS_M = 4.8f
    const val HOSTILE_PERSONAL_SPACE_RADIUS_M = 3.8f
    const val MAX_AVOIDANCE_SPEED_MPS = 1.85f
    const val FLEE_SPRINT_PLAYER_SPEED_THRESHOLD_MPS = 4.2f

    // Low-end optimization budgets (1:1 with JSON)
    const val MAX_IMPORTANT_MEMORY_RECORDS = 16
    const val MAX_AMBIENT_MEMORY_RECORDS = 32
    const val MAX_TOTAL_MEMORY_RECORDS = 48
    const val MAX_RECENT_EVENTS_PER_NPC = 6
    const val MAX_DIALOGUE_VARIANT_TRACKERS = 64
    const val PERSISTENCE_SCHEMA_VERSION = 4

    val relationshipAxisNames: List<String> = listOf(
        "friendship",
        "trust",
        "respect",
        "fear",
        "hostility"
    )

    /**
     * Returns the gradual diminishing-returns multiplier for consecutive identical positive actions
     * (`repeatStreak == 0` -> `1.0f`, `1` -> `0.72f`, `2` -> `0.48f`, `3` -> `0.30f`, `4+` -> `0.22f`).
     */
    fun diminishingReturnsMultiplier(repeatStreak: Int): Float {
        if (repeatStreak <= 0) return DIMINISHING_RETURNS_SCHEDULE[0]
        if (repeatStreak >= DIMINISHING_RETURNS_SCHEDULE.size) return DIMINISHING_RETURNS_FLOOR
        return DIMINISHING_RETURNS_SCHEDULE[repeatStreak].coerceAtLeast(DIMINISHING_RETURNS_FLOOR)
    }

    /**
     * Evaluates whether an NPC is willing to proactively offer local assistance/tips to the player.
     */
    fun canOfferAssistance(
        friendship: Float,
        trust: Float,
        respect: Float,
        fear: Float,
        hostility: Float
    ): Boolean {
        if (hostility > MAX_HOSTILITY_FOR_ASSISTANCE) return false
        if (fear > MAX_FEAR_FOR_ASSISTANCE) return false
        return friendship >= MIN_FRIENDSHIP_FOR_ASSISTANCE ||
            trust >= MIN_TRUST_FOR_ASSISTANCE ||
            respect >= MIN_RESPECT_FOR_ASSISTANCE
    }

    /**
     * Evaluates whether an NPC should keep wider personal space or step aside from the player.
     */
    fun shouldAvoidPlayer(fear: Float, hostility: Float): Boolean =
        fear >= FEAR_AVOIDANCE_THRESHOLD || hostility >= HOSTILITY_AVOIDANCE_THRESHOLD

    /**
     * Resolves the NPC's behavioral social stance from the 5 dynamic axes and interaction count.
     */
    fun resolveSocialStance(
        friendship: Float,
        trust: Float,
        respect: Float,
        fear: Float,
        hostility: Float,
        totalInteractions: Int,
        personality: NpcPersonalityTraits = NpcPersonalityTraits.NEUTRAL
    ): NpcSocialStance {
        val timidFearDominates = fear >= FEAR_AVOIDANCE_THRESHOLD &&
            (hostility < 56f || (personality.clampedConfidence < 0.35f && fear > hostility + 10f))
        if (timidFearDominates) {
            return NpcSocialStance.FEARFUL_AVOIDANT
        }
        if (hostility >= HOSTILITY_AVOIDANCE_THRESHOLD) {
            return NpcSocialStance.HOSTILE_COLD
        }
        if (fear >= FEAR_AVOIDANCE_THRESHOLD) {
            return NpcSocialStance.FEARFUL_AVOIDANT
        }
        if (hostility >= 28f || (totalInteractions > 0 && trust < 14f)) {
            return NpcSocialStance.GUARDED_STRANGER
        }
        if (friendship >= 68f && trust >= 62f && fear < 25f) {
            return NpcSocialStance.TRUSTED_CONFIDANT
        }
        if (canOfferAssistance(friendship, trust, respect, fear, hostility) &&
            (friendship >= 42f || trust >= 46f || (respect >= 52f && totalInteractions > 0))
        ) {
            return NpcSocialStance.HELPFUL_FRIEND
        }
        if (totalInteractions > 0) {
            return NpcSocialStance.POLITE_ACQUAINTANCE
        }
        return if (personality.clampedConfidence < 0.35f || personality.clampedAggression >= 0.70f) {
            NpcSocialStance.GUARDED_STRANGER
        } else {
            NpcSocialStance.POLITE_ACQUAINTANCE
        }
    }
}
