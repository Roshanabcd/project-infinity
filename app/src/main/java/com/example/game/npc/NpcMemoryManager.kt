package com.example.game.npc

/**
 * Phase 3.3.4 Persistent Offline NPC Memory & Relationship Manager.
 *
 * Responsibilities:
 * - Tracks per-NPC friendship, trust, respect, and hostility (each strictly clamped to 0..100)
 * - Records bounded player conversation choices and gameplay interactions (calm approach, sprint
 *   startle, horn, near-miss, impact, apology, topics discussed)
 * - Applies personality-dependent relationship progression using each NPC's 4-axis traits
 *   (friendliness, confidence, patience, aggression)
 * - Enforces strict mobile memory bounds:
 *     * Up to 16 persistent important district residents (never evicted by ambient traffic)
 *     * Bounded LRU cache of at most 32 ambient pedestrians (evicts oldest ambient record on overflow)
 *     * Bounded ring buffer of at most 6 recent events per NPC
 * - Exports/imports compact records seamlessly via [NpcPersistenceManager] Schema v3
 */
class NpcMemoryManager {

    companion object {
        const val MAX_IMPORTANT_MEMORIES = 16
        const val MAX_AMBIENT_MEMORIES = 32
        const val MAX_RECENT_EVENTS_PER_NPC = NpcMemoryRecord.MAX_RECENT_EVENTS
    }

    private val importantMemories = LinkedHashMap<String, NpcMemoryRecord>(MAX_IMPORTANT_MEMORIES)
    // accessOrder = true implements genuine O(1) LRU eviction for bounded ambient memory
    private val ambientMemories = LinkedHashMap<String, NpcMemoryRecord>(MAX_AMBIENT_MEMORIES + 4, 0.75f, true)

    private var touchOrderCounter: Long = 0L

    val importantMemoryCount: Int
        get() = importantMemories.size

    val ambientMemoryCount: Int
        get() = ambientMemories.size

    val totalMemoryCount: Int
        get() = importantMemories.size + ambientMemories.size

    fun clearAll() {
        importantMemories.clear()
        ambientMemories.clear()
        touchOrderCounter = 0L
    }

    fun getRecord(identityId: String): NpcMemoryRecord? =
        importantMemories[identityId] ?: ambientMemories[identityId]

    fun recognizesPlayer(identityId: String): Boolean {
        val rec = getRecord(identityId) ?: return false
        return rec.totalInteractions > 0 || rec.conversationCount > 0
    }

    /**
     * Returns a lightweight immutable memory & relationship snapshot for [identity].
     * For unencountered strangers, returns a baseline snapshot without allocating a stored record.
     */
    fun getSnapshot(identity: NpcIdentityProfile): NpcMemorySnapshot {
        val rec = getRecord(identity.identityId)
        if (rec != null) return rec.toSnapshot()
        val baseline = NpcRelationshipMetrics.baselineFor(identity.personality)
        return NpcMemorySnapshot(
            identityId = identity.identityId,
            recognizedPlayer = false,
            tier = NpcRelationshipTier.STRANGER,
            metrics = baseline
        )
    }

    fun getSnapshotById(identityId: String): NpcMemorySnapshot? =
        getRecord(identityId)?.toSnapshot()

    /**
     * Records a player conversation or gameplay interaction with [identity], updating all 4
     * relationship dimensions according to the NPC's personality traits and bounded memory rules.
     */
    fun recordInteraction(
        identity: NpcIdentityProfile,
        eventType: NpcMemoryEventType,
        districtName: String,
        intensity: Float = 1.0f,
        incrementConversationCount: Boolean = false
    ): NpcMemorySnapshot {
        val safeIntensity = if (intensity.isFinite()) intensity.coerceIn(0.25f, 1.5f) else 1.0f
        val existing = getRecord(identity.identityId)
        val baseMetrics = existing?.metrics ?: NpcRelationshipMetrics.baselineFor(identity.personality)
        val updatedMetrics = applyPersonalityDelta(
            current = baseMetrics,
            personality = identity.personality.normalized(),
            eventType = eventType,
            intensity = safeIntensity
        )

        val nextOrder = ++touchOrderCounter
        val nextTotalInteractions = (existing?.totalInteractions ?: 0) + 1
        val nextConversationCount = (existing?.conversationCount ?: 0) + if (incrementConversationCount) 1 else 0
        val nextTopicsMask = (existing?.discussedTopicsMask ?: 0) or eventType.topicBit

        val updatedEvents = ArrayList<NpcMemoryEvent>(MAX_RECENT_EVENTS_PER_NPC + 1)
        if (existing != null) {
            updatedEvents.addAll(existing.recentEvents)
        }
        updatedEvents.add(
            NpcMemoryEvent(
                type = eventType,
                districtName = districtName,
                sequenceNumber = nextTotalInteractions
            )
        )
        while (updatedEvents.size > MAX_RECENT_EVENTS_PER_NPC) {
            updatedEvents.removeAt(0)
        }

        val unresolvedIncident = when {
            eventType.isNegativeIncident -> true
            eventType == NpcMemoryEventType.APOLOGY_ACCEPTED -> updatedMetrics.hostility >= 28f
            updatedMetrics.hostility < 16f && (eventType == NpcMemoryEventType.WARM_EXCHANGE || eventType == NpcMemoryEventType.DIRECT_EXCHANGE) -> false
            else -> existing?.unresolvedIncident ?: false
        }

        val updatedRecord = NpcMemoryRecord(
            identityId = identity.identityId,
            isImportant = identity.isImportant,
            displayName = identity.fullName,
            metrics = updatedMetrics,
            conversationCount = nextConversationCount,
            totalInteractions = nextTotalInteractions,
            lastDistrictName = districtName.ifBlank { existing?.lastDistrictName ?: identity.homeDistrict.displayName },
            discussedTopicsMask = nextTopicsMask,
            recentEvents = updatedEvents.toList(),
            lastTouchedOrder = nextOrder,
            unresolvedIncident = unresolvedIncident
        )

        putBoundedRecord(updatedRecord)
        return updatedRecord.toSnapshot()
    }

    /**
     * Computes personality-modulated changes to (friendship, trust, respect, hostility).
     * Distinct personalities react meaningfully differently to identical player behavior:
     * - Warm/friendly NPCs gain friendship & trust quickly from warm/empathetic exchanges.
     * - Blunt/assertive NPCs gain strong respect from concise/direct choices and spike hostility
     *   faster when honked at, bumped, or delayed.
     * - Cautious/low-confidence NPCs lose trust sharply from startling sprints, horns, or near-misses.
     * - Patient NPCs forgive faster after genuine apologies.
     */
    internal fun applyPersonalityDelta(
        current: NpcRelationshipMetrics,
        personality: NpcPersonalityTraits,
        eventType: NpcMemoryEventType,
        intensity: Float = 1.0f
    ): NpcRelationshipMetrics {
        val f = personality.clampedFriendliness
        val c = personality.clampedConfidence
        val pa = personality.clampedPatience
        val ag = personality.clampedAggression

        var dFriend = 0f
        var dTrust = 0f
        var dRespect = 0f
        var dHostility = 0f

        when (eventType) {
            NpcMemoryEventType.CONVERSATION_GREETED -> {
                dFriend = 1.8f + f * 3.0f - ag * 1.0f
                dTrust = 1.4f + f * 2.0f + pa * 1.2f
                dRespect = 0.8f + c * 1.2f
                dHostility = -(1.2f + f * 2.0f)
            }

            NpcMemoryEventType.SHARED_INTRODUCTION -> {
                dFriend = 3.2f + f * 4.2f
                dTrust = 3.0f + f * 3.0f + pa * 1.8f
                dRespect = 2.0f + c * 1.8f
                dHostility = -(2.0f + f * 2.5f)
            }

            NpcMemoryEventType.DISCUSSED_WORK -> {
                dFriend = 2.5f + f * 3.5f
                dTrust = 2.6f + pa * 2.4f
                dRespect = 3.6f + c * 3.4f + ag * 1.5f
                dHostility = -(2.2f + pa * 2.0f)
            }

            NpcMemoryEventType.DISCUSSED_DISTRICT -> {
                dFriend = 3.0f + f * 4.0f
                dTrust = 2.4f + f * 2.2f + pa * 1.4f
                dRespect = 1.8f + c * 1.5f
                dHostility = -(1.8f + f * 2.0f)
            }

            NpcMemoryEventType.GAVE_DIRECTIONS -> {
                dFriend = 2.0f + f * 2.8f
                dTrust = 2.8f + pa * 2.2f
                dRespect = 2.2f + c * 2.0f
                dHostility = -(1.5f + pa * 1.5f)
            }

            NpcMemoryEventType.WARM_EXCHANGE -> {
                // Warm NPCs flourish here; very blunt/aggressive NPCs respond more coolly to small talk
                dFriend = (4.5f + f * 8.5f) * (1.05f - ag * 0.45f)
                dTrust = 3.0f + f * 5.0f + pa * 2.0f
                dRespect = 1.6f + f * 2.6f - ag * 1.8f
                dHostility = -(3.5f + f * 5.5f)
            }

            NpcMemoryEventType.DIRECT_EXCHANGE -> {
                // Blunt/assertive/hurried NPCs strongly respect direct, concise communication
                dRespect = 4.2f + ag * 7.5f + (1f - pa) * 5.2f + c * 2.4f
                dTrust = 2.4f + c * 4.0f + (1f - pa) * 2.0f
                dFriend = if (f >= 0.70f && ag < 0.35f) 0.5f else 2.0f + (1f - f) * 3.2f
                dHostility = -(2.5f + c * 3.0f + ag * 1.5f)
            }

            NpcMemoryEventType.APOLOGY_ACCEPTED -> {
                // Genuine apology repairs hostility and rebuilds trust (faster for patient/friendly NPCs)
                val forgiveScale = (16f + pa * 16f + f * 12f - ag * 7f).coerceIn(10f, 40f)
                dHostility = -forgiveScale
                dTrust = 6.5f + pa * 6.5f + f * 5.0f
                dRespect = 4.5f + c * 4.0f
                dFriend = 4.0f + f * 6.0f
            }

            NpcMemoryEventType.IMPATIENT_CUTOFF -> {
                dHostility = 6.5f + (1f - pa) * 10.0f + ag * 7.5f
                dFriend = -(4.0f + (1f - pa) * 4.5f)
                dTrust = -(2.5f + (1f - pa) * 3.5f)
                dRespect = -(2.0f + (1f - pa) * 3.0f)
            }

            NpcMemoryEventType.BRUSQUE_FRICTION -> {
                dHostility = 8.0f + ag * 11.0f + (1f - pa) * 8.0f
                dFriend = -(5.5f + (1f - f) * 4.5f)
                dTrust = -(4.0f + (1f - c) * 4.0f)
                dRespect = -(2.5f + ag * 3.0f)
            }

            NpcMemoryEventType.PLAYER_CALM_GREETING -> {
                dFriend = 1.6f + f * 2.8f
                dTrust = 1.2f + f * 1.8f
                dRespect = 0.8f + pa * 1.0f
                dHostility = -(1.5f + f * 2.0f)
            }

            NpcMemoryEventType.PLAYER_SPRINT_STARTLE -> {
                dHostility = 5.0f + ag * 9.5f + (1f - pa) * 6.0f
                dTrust = -(4.0f + (1f - c) * 7.0f)
                dFriend = -(3.0f + (1f - f) * 3.5f)
                dRespect = -(2.0f + (1f - pa) * 2.5f)
            }

            NpcMemoryEventType.VEHICLE_HORN_STARTLE -> {
                dHostility = 9.0f + ag * 13.5f + (1f - pa) * 8.5f
                dTrust = -(6.0f + (1f - c) * 9.0f)
                dFriend = -(5.0f + (1f - pa) * 4.5f)
                dRespect = -(3.5f + ag * 4.0f)
            }

            NpcMemoryEventType.VEHICLE_NEAR_MISS -> {
                dHostility = 18.0f + ag * 17.0f + (1f - pa) * 10.0f
                dTrust = -(14.5f + (1f - c) * 14.0f)
                dFriend = -(11.5f + (1f - f) * 6.5f)
                dRespect = -(9.5f + c * 6.0f)
            }

            NpcMemoryEventType.VEHICLE_IMPACT -> {
                dHostility = 34.0f + ag * 22.0f + (1f - pa) * 12.0f
                dTrust = -(24.0f + (1f - c) * 18.0f)
                dFriend = -(18.0f + (1f - f) * 8.0f)
                dRespect = -(16.0f + c * 8.0f)
            }
        }

        // High existing hostility damps passive positive gains slightly until the player makes amends
        val hostilityDamping = if (current.hostility >= 40f &&
            dFriend > 0f &&
            eventType != NpcMemoryEventType.APOLOGY_ACCEPTED
        ) 0.55f else 1.0f

        return NpcRelationshipMetrics(
            friendship = current.friendship + dFriend * intensity * hostilityDamping,
            trust = current.trust + dTrust * intensity * hostilityDamping,
            respect = current.respect + dRespect * intensity,
            hostility = current.hostility + dHostility * intensity
        ).normalized()
    }

    /**
     * Returns a deterministic bounded list of all persisted memory records (important first,
     * followed by most recently touched ambient memories up to [MAX_AMBIENT_MEMORIES]).
     */
    fun exportRecordsForPersistence(): List<NpcMemoryRecord> {
        val out = ArrayList<NpcMemoryRecord>(MAX_IMPORTANT_MEMORIES + MAX_AMBIENT_MEMORIES)
        importantMemories.values
            .sortedByDescending { it.lastTouchedOrder }
            .take(MAX_IMPORTANT_MEMORIES)
            .forEach { out.add(it) }
        ambientMemories.values
            .sortedByDescending { it.lastTouchedOrder }
            .take(MAX_AMBIENT_MEMORIES)
            .forEach { out.add(it) }
        return out
    }

    /**
     * Imports persisted memory records on game load while strictly enforcing storage bounds.
     */
    fun importPersistedRecords(records: List<NpcMemoryRecord>) {
        clearAll()
        // Replay in ascending touch order so LRU recency matches persisted history
        val ordered = records.sortedBy { it.lastTouchedOrder }
        for (rec in ordered) {
            val sanitized = rec.copy(
                metrics = rec.metrics.normalized(),
                conversationCount = rec.conversationCount.coerceAtLeast(0),
                totalInteractions = rec.totalInteractions.coerceAtLeast(0),
                recentEvents = rec.recentEvents.takeLast(MAX_RECENT_EVENTS_PER_NPC)
            )
            putBoundedRecord(sanitized)
            if (sanitized.lastTouchedOrder > touchOrderCounter) {
                touchOrderCounter = sanitized.lastTouchedOrder
            }
        }
    }

    private fun putBoundedRecord(record: NpcMemoryRecord) {
        if (record.isImportant) {
            if (!importantMemories.containsKey(record.identityId) &&
                importantMemories.size >= MAX_IMPORTANT_MEMORIES
            ) {
                val oldestKey = importantMemories.entries.minByOrNull { it.value.lastTouchedOrder }?.key
                if (oldestKey != null) importantMemories.remove(oldestKey)
            }
            importantMemories[record.identityId] = record
        } else {
            ambientMemories[record.identityId] = record
            while (ambientMemories.size > MAX_AMBIENT_MEMORIES) {
                val oldestKey = ambientMemories.keys.firstOrNull() ?: break
                ambientMemories.remove(oldestKey)
            }
        }
    }
}
