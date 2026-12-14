package com.example.game.npc

import com.example.game.math.Vec3
import com.example.game.player.BodyPreset
import com.example.game.world.DistrictId

/**
 * Distinguishes persistent handcrafted city residents from deterministically generated
 * ambient pedestrians (zero unbounded memory growth as sectors stream in and out).
 */
enum class NpcIdentityTier(val label: String) {
    PERSISTENT_IMPORTANT("Local Resident"),
    AMBIENT_DETERMINISTIC("Citizen")
}

/**
 * Reusable Phase 3.3.1+ four-axis personality vector normalized to [0f, 1f].
 * Drives measurable variations in movement cadence, patience at crosswalks/activities,
 * personal space, horn/vehicle composure, yielding to the player, and interaction tone.
 */
data class NpcPersonalityTraits(
    val friendliness: Float,
    val confidence: Float,
    val patience: Float,
    val aggression: Float
) {
    val clampedFriendliness: Float get() = friendliness.coerceIn(0f, 1f)
    val clampedConfidence: Float get() = confidence.coerceIn(0f, 1f)
    val clampedPatience: Float get() = patience.coerceIn(0f, 1f)
    val clampedAggression: Float get() = aggression.coerceIn(0f, 1f)

    /**
     * Normalized clone guaranteed to lie strictly within [0.0f, 1.0f] on all four axes.
     */
    fun normalized(): NpcPersonalityTraits = NpcPersonalityTraits(
        friendliness = clampedFriendliness,
        confidence = clampedConfidence,
        patience = clampedPatience,
        aggression = clampedAggression
    )

    /**
     * Walk/stroll speed factor (0.88x..1.14x): confident & impatient citizens walk brisker,
     * while calm & patient citizens stroll more leisurely.
     */
    fun walkSpeedMultiplier(): Float {
        val drive = (clampedConfidence - 0.5f) * 0.14f + (0.5f - clampedPatience) * 0.12f
        return (1.0f + drive).coerceIn(0.88f, 1.14f)
    }

    /**
     * Ambient activity dwell multiplier (0.72x..1.34x): patient & friendly NPCs linger longer
     * at benches, viewpoints, and chats; impatient ones move on quickly.
     */
    fun activityDurationMultiplier(): Float {
        val factor = 0.72f + clampedPatience * 0.48f + clampedFriendliness * 0.14f
        return factor.coerceIn(0.72f, 1.34f)
    }

    /**
     * Maximum curb wait tolerance before rerouting around a congested crosswalk (10.5s..21.0s).
     */
    fun crosswalkMaxWaitSec(): Float = 10.5f + clampedPatience * 10.5f

    /**
     * Distance at which a standing pedestrian notices and greets a calm passing player (2.4m..4.3m).
     */
    fun playerGreetingRadiusMeters(): Float =
        (2.4f + clampedFriendliness * 1.55f + clampedConfidence * 0.35f).coerceIn(2.4f, 4.3f)

    /**
     * Likelihood [0.15..0.95] of warmly waving/acknowledging a calm nearby player.
     */
    fun playerGreetingChance(): Float =
        (0.22f + clampedFriendliness * 0.65f - clampedAggression * 0.28f + clampedConfidence * 0.08f)
            .coerceIn(0.15f, 0.95f)

    /**
     * Distance inside which a nearby vehicle horn startles the pedestrian into hurried evasion
     * rather than a composed look (7.0m..14.5m; higher confidence stays calmer).
     */
    fun hornStartleDistanceMeters(): Float =
        (14.0f - clampedConfidence * 6.0f + (0.5f - clampedPatience) * 1.0f).coerceIn(7.0f, 14.5f)

    /**
     * Duration multiplier for evasive flee bursts (0.76x..1.32x; confident NPCs recover sooner).
     */
    fun fleeDurationMultiplier(): Float =
        (1.26f - clampedConfidence * 0.42f - clampedAggression * 0.10f).coerceIn(0.76f, 1.32f)

    /**
     * Preferred personal-space bubble against crowds & passing walkers (1.55m..2.35m).
     */
    fun crowdPersonalSpaceMeters(): Float =
        (1.90f + (0.5f - clampedFriendliness) * 0.45f + clampedAggression * 0.30f - clampedConfidence * 0.12f)
            .coerceIn(1.55f, 2.35f)

    /**
     * Likelihood [0.22..0.96] of stepping aside when the player sprints close past them.
     * Assertive / impatient pedestrians hold their line more firmly (non-violently).
     */
    fun yieldToPlayerChance(): Float =
        (0.55f + clampedFriendliness * 0.25f + clampedPatience * 0.22f - clampedAggression * 0.46f)
            .coerceIn(0.22f, 0.96f)

    /**
     * Cooldown between casual proximity reactions (5.5s..11.0s).
     */
    fun greetingCooldownSec(): Float =
        (10.5f - clampedFriendliness * 4.5f).coerceIn(5.5f, 11.0f)

    /**
     * Concise, human-readable temperament label for HUD inspection and developer diagnostics.
     */
    fun temperamentLabel(): String = when {
        clampedFriendliness >= 0.72f && clampedPatience >= 0.65f -> "Warm & Patient"
        clampedFriendliness >= 0.72f && clampedConfidence >= 0.65f -> "Warm & Outgoing"
        clampedAggression >= 0.68f && clampedPatience <= 0.42f -> "Blunt & Impatient"
        clampedAggression >= 0.65f && clampedConfidence >= 0.65f -> "Bold & Assertive"
        clampedConfidence >= 0.72f && clampedPatience <= 0.42f -> "Driven & Brisk"
        clampedConfidence >= 0.72f && clampedPatience >= 0.60f -> "Poised & Steady"
        clampedConfidence <= 0.38f && clampedFriendliness >= 0.55f -> "Quiet & Polite"
        clampedConfidence <= 0.38f -> "Guarded & Cautious"
        clampedPatience >= 0.72f -> "Calm & Easygoing"
        clampedPatience <= 0.35f -> "Restless & Hurried"
        else -> "Balanced"
    }

    /**
     * High-level dialogue tone bucket used by Phase 3.3.1 interaction responses
     * and reusable by Phase 3.3.2 conversation trees.
     */
    fun interactionTone(): NpcInteractionTone = when {
        clampedAggression >= 0.66f && clampedFriendliness < 0.45f -> NpcInteractionTone.BLUNT
        clampedFriendliness >= 0.68f -> NpcInteractionTone.WARM
        clampedPatience <= 0.36f && clampedConfidence >= 0.55f -> NpcInteractionTone.HURRIED
        clampedConfidence <= 0.40f -> NpcInteractionTone.CAUTIOUS
        else -> NpcInteractionTone.COMPOSED
    }

    companion object {
        val NEUTRAL = NpcPersonalityTraits(
            friendliness = 0.55f,
            confidence = 0.55f,
            patience = 0.55f,
            aggression = 0.25f
        )
    }
}

enum class NpcInteractionTone {
    WARM,
    COMPOSED,
    HURRIED,
    CAUTIOUS,
    BLUNT
}

/**
 * Complete reusable identity record for any pedestrian in Infinity Bay.
 * Designed to be immutable, compact in memory, and forward-compatible with
 * Phase 3.3.2 conversations/memory and Phase 3.4 daily routines.
 */
data class NpcIdentityProfile(
    val identityId: String,
    val tier: NpcIdentityTier,
    val fullName: String,
    val occupation: String,
    val backgroundSummary: String,
    val homeDistrict: DistrictId,
    val archetype: NpcArchetype,
    val bodyPreset: BodyPreset,
    val personality: NpcPersonalityTraits,
    val preferredPresetId: String? = null,
    val anchorPosition: Vec3? = null,
    val generationSeed: Int = 0
) {
    val isImportant: Boolean get() = tier == NpcIdentityTier.PERSISTENT_IMPORTANT
}

/**
 * Compact persisted record for a persistent important NPC (stored in `npc_state.json` schema v2).
 */
data class PersistedImportantNpcRecord(
    val identityId: String,
    val presetId: String,
    val x: Float,
    val z: Float,
    val yawDeg: Float,
    val greetedCount: Int,
    val personality: NpcPersonalityTraits
)
