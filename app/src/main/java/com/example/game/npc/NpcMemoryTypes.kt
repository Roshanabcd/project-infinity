package com.example.game.npc

/**
 * Phase 3.3.4 Derived social relationship tier for an individual NPC.
 * Computed deterministically from the 4 clamped relationship axes + interaction history.
 */
enum class NpcRelationshipTier(val displayLabel: String) {
    HOSTILE("Hostile"),
    WARY("Wary"),
    STRANGER("Stranger"),
    ACQUAINTANCE("Acquaintance"),
    FRIENDLY("Friendly"),
    TRUSTED_ALLY("Trusted Ally");

    fun isNegative(): Boolean = this == HOSTILE || this == WARY
    fun isPositive(): Boolean = this == FRIENDLY || this == TRUSTED_ALLY
}

/**
 * Bounded semantic memory event types remembered per NPC identity across gameplay & restarts.
 */
enum class NpcMemoryEventType(
    val shortLabel: String,
    val isNegativeIncident: Boolean = false,
    val topicBit: Int = 0
) {
    CONVERSATION_GREETED("Talked"),
    SHARED_INTRODUCTION("Introduced", topicBit = NpcMemoryTopics.INTRO),
    DISCUSSED_WORK("Talked Work", topicBit = NpcMemoryTopics.WORK),
    DISCUSSED_DISTRICT("Talked District", topicBit = NpcMemoryTopics.DISTRICT),
    GAVE_DIRECTIONS("Shared Directions", topicBit = NpcMemoryTopics.DIRECTIONS),
    WARM_EXCHANGE("Warm Chat"),
    DIRECT_EXCHANGE("Direct Exchange"),
    APOLOGY_ACCEPTED("Accepted Apology"),
    IMPATIENT_CUTOFF("Cut Short", isNegativeIncident = true),
    BRUSQUE_FRICTION("Tense Words", isNegativeIncident = true),
    PLAYER_CALM_GREETING("Calm Greeting"),
    PLAYER_SPRINT_STARTLE("Startled by Sprint", isNegativeIncident = true),
    VEHICLE_HORN_STARTLE("Honked At", isNegativeIncident = true),
    VEHICLE_NEAR_MISS("Reckless Near-Miss", isNegativeIncident = true),
    VEHICLE_IMPACT("Vehicle Bump", isNegativeIncident = true);

    companion object {
        fun fromNameOrNull(raw: String): NpcMemoryEventType? =
            entries.firstOrNull { it.name == raw }
    }
}

/**
 * Compact topic bitmask so NPCs remember what subjects the player already explored
 * without storing unbounded dialogue logs.
 */
object NpcMemoryTopics {
    const val INTRO = 1 shl 0
    const val WORK = 1 shl 1
    const val DISTRICT = 1 shl 2
    const val DIRECTIONS = 1 shl 3
}

/**
 * Compact remembered interaction entry stored in an NPC's bounded recent-event ring buffer.
 */
data class NpcMemoryEvent(
    val type: NpcMemoryEventType,
    val districtName: String,
    val sequenceNumber: Int
)

/**
 * Four independent, strictly bounded [0..100] relationship axes tracked per NPC identity.
 */
data class NpcRelationshipMetrics(
    val friendship: Float = 20f,
    val trust: Float = 25f,
    val respect: Float = 25f,
    val hostility: Float = 0f
) {
    fun normalized(): NpcRelationshipMetrics = NpcRelationshipMetrics(
        friendship = if (friendship.isFinite()) friendship.coerceIn(0f, 100f) else 20f,
        trust = if (trust.isFinite()) trust.coerceIn(0f, 100f) else 25f,
        respect = if (respect.isFinite()) respect.coerceIn(0f, 100f) else 25f,
        hostility = if (hostility.isFinite()) hostility.coerceIn(0f, 100f) else 0f
    )

    fun deriveTier(totalInteractions: Int): NpcRelationshipTier {
        val m = normalized()
        return when {
            m.hostility >= 56f -> NpcRelationshipTier.HOSTILE
            m.hostility >= 28f || (totalInteractions > 0 && m.trust < 14f) -> NpcRelationshipTier.WARY
            totalInteractions <= 0 -> NpcRelationshipTier.STRANGER
            m.friendship >= 62f && m.trust >= 56f && m.hostility < 15f -> NpcRelationshipTier.TRUSTED_ALLY
            (m.friendship >= 40f || (m.respect >= 48f && m.trust >= 36f)) && m.hostility < 22f -> NpcRelationshipTier.FRIENDLY
            else -> NpcRelationshipTier.ACQUAINTANCE
        }
    }

    companion object {
        val NEUTRAL = NpcRelationshipMetrics(
            friendship = 20f,
            trust = 25f,
            respect = 25f,
            hostility = 0f
        )

        /**
         * Computes a deterministic starting baseline subtly shaped by the NPC's 4-axis personality
         * before the player has interacted with them.
         */
        fun baselineFor(personality: NpcPersonalityTraits): NpcRelationshipMetrics {
            val p = personality.normalized()
            val f = 14f + p.friendliness * 14f - p.aggression * 6f
            val t = 16f + p.friendliness * 8f + p.confidence * 6f - p.aggression * 5f
            val r = 18f + p.confidence * 10f
            val h = (p.aggression * 8f - p.friendliness * 4f).coerceIn(0f, 8f)
            return NpcRelationshipMetrics(f, t, r, h).normalized()
        }
    }
}

/**
 * Persisted & in-memory bounded record for a single NPC identity.
 * Recent events are strictly capped at [MAX_RECENT_EVENTS] to guarantee bounded mobile memory.
 */
data class NpcMemoryRecord(
    val identityId: String,
    val isImportant: Boolean,
    val displayName: String,
    val metrics: NpcRelationshipMetrics,
    val conversationCount: Int = 0,
    val totalInteractions: Int = 0,
    val lastDistrictName: String = "",
    val discussedTopicsMask: Int = 0,
    val recentEvents: List<NpcMemoryEvent> = emptyList(),
    val lastTouchedOrder: Long = 0L,
    val unresolvedIncident: Boolean = false
) {
    companion object {
        const val MAX_RECENT_EVENTS = 6
    }

    fun toSnapshot(): NpcMemorySnapshot {
        val norm = metrics.normalized()
        val tier = norm.deriveTier(totalInteractions)
        val lastEvent = recentEvents.lastOrNull()
        val lastNeg = recentEvents.lastOrNull { it.type.isNegativeIncident }
        val recognized = totalInteractions > 0 || conversationCount > 0
        return NpcMemorySnapshot(
            identityId = identityId,
            recognizedPlayer = recognized,
            tier = tier,
            metrics = norm,
            conversationCount = conversationCount,
            totalInteractions = totalInteractions,
            lastDistrictName = lastDistrictName,
            discussedTopicsMask = discussedTopicsMask,
            lastEvent = lastEvent,
            lastNegativeIncident = lastNeg,
            hasUnresolvedIncident = unresolvedIncident && (tier.isNegative() || lastNeg != null)
        )
    }
}

/**
 * Lightweight immutable memory & relationship view passed to dialogue, emotions, ambient behavior & HUD.
 */
data class NpcMemorySnapshot(
    val identityId: String = "",
    val recognizedPlayer: Boolean = false,
    val tier: NpcRelationshipTier = NpcRelationshipTier.STRANGER,
    val metrics: NpcRelationshipMetrics = NpcRelationshipMetrics.NEUTRAL,
    val conversationCount: Int = 0,
    val totalInteractions: Int = 0,
    val lastDistrictName: String = "",
    val discussedTopicsMask: Int = 0,
    val lastEvent: NpcMemoryEvent? = null,
    val lastNegativeIncident: NpcMemoryEvent? = null,
    val hasUnresolvedIncident: Boolean = false
) {
    fun hasDiscussed(topicBit: Int): Boolean = (discussedTopicsMask and topicBit) != 0

    fun memoryCueLabel(): String {
        if (!recognizedPlayer) return ""
        if (hasUnresolvedIncident && lastNegativeIncident != null) {
            return "Remembers: ${lastNegativeIncident.type.shortLabel}"
        }
        val visits = if (conversationCount > 1) "Spoke ${conversationCount}×" else if (conversationCount == 1) "Met before" else "Recognizes you"
        val lastLabel = lastEvent?.type?.shortLabel
        return if (!lastLabel.isNullOrEmpty() && lastEvent.type != NpcMemoryEventType.CONVERSATION_GREETED) {
            "$visits · $lastLabel"
        } else {
            visits
        }
    }
}
