package com.example.game.npc

/**
 * Phase 3.3.4 / 3.3.6 Persistent Offline NPC Memory & 5-Axis Relationship Manager.
 *
 * Responsibilities:
 * - Tracks per-NPC friendship, trust, respect, fear, and hostility (each strictly clamped to 0..100)
 * - Records bounded player conversation choices and gameplay interactions (calm approach, sprint
 *   startle, horn, near-miss, impact, apology, reassurance, local assistance, topics discussed)
 * - Applies personality-dependent gradual relationship progression with monotonic diminishing returns
 *   on repeated identical positive actions and gradual calm-time recovery for transient fear/mild hostility
 * - Exposes a lightweight [mutationVersion] stamp so active NPCs cache their 5-axis relationship state
 *   in O(1) with zero per-frame heap allocations on low-end devices
 * - Enforces strict mobile memory bounds:
 *     * Up to 16 persistent important district residents (never evicted by ambient traffic)
 *     * Bounded LRU cache of at most 32 ambient pedestrians (evicts oldest ambient record on overflow)
 *     * Bounded ring buffer of at most 6 recent events per NPC
 * - Exports/imports compact records seamlessly via [NpcPersistenceManager] Schema v4 (backward compatible v1–v3)
 */
class NpcMemoryManager {

    companion object {
        const val MAX_IMPORTANT_MEMORIES = NpcRelationshipSocialSpec.MAX_IMPORTANT_MEMORY_RECORDS
        const val MAX_AMBIENT_MEMORIES = NpcRelationshipSocialSpec.MAX_AMBIENT_MEMORY_RECORDS
        const val MAX_RECENT_EVENTS_PER_NPC = NpcMemoryRecord.MAX_RECENT_EVENTS
    }

    private val importantMemories = LinkedHashMap<String, NpcMemoryRecord>(MAX_IMPORTANT_MEMORIES)
    // accessOrder = true implements genuine O(1) LRU eviction for bounded ambient memory
    private val ambientMemories = LinkedHashMap<String, NpcMemoryRecord>(MAX_AMBIENT_MEMORIES + 4, 0.75f, true)

    private var touchOrderCounter: Long = 0L
    private var recoveryAccumulatorSec: Float = 0f

    /**
     * Monotonically incremented whenever any memory record changes, recovers, imports, or clears.
     * Pooled NPCs compare `npc.cachedMemoryVersion != memoryManager.mutationVersion` to achieve
     * O(1) zero-allocation hot-path social lookups on low-end mobile CPUs.
     */
    @Volatile
    var mutationVersion: Long = 1L
        private set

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
        recoveryAccumulatorSec = 0f
        mutationVersion++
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
        if (rec != null) return rec.toSnapshot(identity.personality)
        val baseline = NpcRelationshipMetrics.baselineFor(identity.personality)
        return NpcMemorySnapshot(
            identityId = identity.identityId,
            recognizedPlayer = false,
            tier = NpcRelationshipTier.STRANGER,
            socialStance = baseline.deriveSocialStance(0, identity.personality),
            metrics = baseline,
            canOfferAssistance = baseline.canOfferAssistance(),
            shouldAvoidPlayer = baseline.shouldAvoidPlayer()
        )
    }

    fun getSnapshotById(identityId: String): NpcMemorySnapshot? =
        getRecord(identityId)?.toSnapshot()

    /**
     * Zero-allocation cache sync directly into a pooled [NpcInstance]'s primitive fields.
     * Only reads map entries when [mutationVersion] changed since this NPC's last sync.
     */
    fun syncCachedSocialState(npc: NpcInstance) {
        val ver = mutationVersion
        if (npc.cachedMemoryVersion == ver && npc.cachedIdentityId == npc.identity.identityId) {
            return
        }
        val rec = getRecord(npc.identity.identityId)
        if (rec != null) {
            val m = rec.metrics.normalized()
            npc.cachedFriendship = m.friendship
            npc.cachedTrust = m.trust
            npc.cachedRespect = m.respect
            npc.cachedFear = m.fear
            npc.cachedHostility = m.hostility
            npc.cachedRecognizedPlayer = rec.totalInteractions > 0 || rec.conversationCount > 0
            npc.cachedTier = m.deriveTier(rec.totalInteractions)
            npc.cachedSocialStance = m.deriveSocialStance(rec.totalInteractions, npc.identity.personality)
            npc.cachedCanOfferAssistance = m.canOfferAssistance()
            npc.cachedShouldAvoidPlayer = m.shouldAvoidPlayer()
        } else {
            val p = npc.identity.personality.normalized()
            val f = (14f + p.friendliness * 14f - p.aggression * 6f).coerceIn(0f, 100f)
            val t = (16f + p.friendliness * 8f + p.confidence * 6f - p.aggression * 5f).coerceIn(0f, 100f)
            val r = (18f + p.confidence * 10f).coerceIn(0f, 100f)
            val h = (p.aggression * 8f - p.friendliness * 4f).coerceIn(0f, 8f)
            val fe = ((1f - p.confidence) * 12f + (1f - p.friendliness) * 2f).coerceIn(0f, 14f)
            npc.cachedFriendship = f
            npc.cachedTrust = t
            npc.cachedRespect = r
            npc.cachedFear = fe
            npc.cachedHostility = h
            npc.cachedRecognizedPlayer = false
            npc.cachedTier = NpcRelationshipTier.STRANGER
            npc.cachedSocialStance = NpcRelationshipSocialSpec.resolveSocialStance(
                friendship = f,
                trust = t,
                respect = r,
                fear = fe,
                hostility = h,
                totalInteractions = 0,
                personality = p
            )
            npc.cachedCanOfferAssistance = NpcRelationshipSocialSpec.canOfferAssistance(f, t, r, fe, h)
            npc.cachedShouldAvoidPlayer = NpcRelationshipSocialSpec.shouldAvoidPlayer(fe, h)
        }
        npc.cachedIdentityId = npc.identity.identityId
        npc.cachedMemoryVersion = ver
    }

    /**
     * Records a player conversation or gameplay interaction with [identity], updating all 5
     * relationship dimensions according to the NPC's personality traits, gradual diminishing returns
     * on repeated identical positive actions, and bounded memory rules.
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

        // Gradual diminishing returns when repeating the exact same positive action consecutively
        val nextRepeatStreak = when {
            eventType.isPositiveSocialEvent && existing?.lastPositiveEventType == eventType ->
                (existing.repeatPositiveStreak + 1).coerceAtMost(8)
            eventType.isPositiveSocialEvent -> 0
            else -> 0
        }
        val diminishingScale = if (eventType.isPositiveSocialEvent) {
            NpcRelationshipSocialSpec.diminishingReturnsMultiplier(nextRepeatStreak)
        } else {
            1.0f
        }

        val updatedMetrics = applyPersonalityDelta(
            current = baseMetrics,
            personality = identity.personality.normalized(),
            eventType = eventType,
            intensity = safeIntensity,
            diminishingScale = diminishingScale
        )

        val nextOrder = ++touchOrderCounter
        val nextTotalInteractions = (existing?.totalInteractions ?: 0) + 1
        val nextConversationCount = (existing?.conversationCount ?: 0) + if (incrementConversationCount) 1 else 0
        val nextTopicsMask = (existing?.discussedTopicsMask ?: 0) or eventType.topicBit
        val nextAssistanceCount = (existing?.assistanceCount ?: 0) +
            if (eventType == NpcMemoryEventType.OFFERED_ASSISTANCE || eventType == NpcMemoryEventType.ACCEPTED_ASSISTANCE) 1 else 0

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
            eventType == NpcMemoryEventType.APOLOGY_ACCEPTED ->
                updatedMetrics.hostility >= 28f || updatedMetrics.fear >= 42f
            eventType == NpcMemoryEventType.REASSURED_CALM ->
                updatedMetrics.hostility >= 28f || updatedMetrics.fear >= 38f
            updatedMetrics.hostility < 16f && updatedMetrics.fear < 24f &&
                (eventType == NpcMemoryEventType.WARM_EXCHANGE || eventType == NpcMemoryEventType.DIRECT_EXCHANGE) -> false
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
            unresolvedIncident = unresolvedIncident,
            assistanceCount = nextAssistanceCount,
            lastPositiveEventType = if (eventType.isPositiveSocialEvent) eventType else null,
            repeatPositiveStreak = nextRepeatStreak
        )

        putBoundedRecord(updatedRecord)
        mutationVersion++
        return updatedRecord.toSnapshot(identity.personality)
    }

    /**
     * Low-frequency gradual emotional cooling step called from [NpcManager.stepSimulation].
     * Accumulates dt and executes at most once per [NpcRelationshipSocialSpec.RECOVERY_STEP_INTERVAL_SEC]
     * so low-end devices pay near-zero CPU overhead.
     *
     * Behavior:
     * - Slowly calms transient fear over gameplay time (slower if an unresolved negative incident persists)
     * - Gently softens mild hostility (< 56) over calm time without erasing severe unresolved impacts
     *   below [NpcRelationshipSocialSpec.SEVERE_UNRESOLVED_HOSTILITY_FLOOR]
     */
    fun stepGradualRecovery(dtSec: Float) {
        if (!dtSec.isFinite() || dtSec <= 0f) return
        recoveryAccumulatorSec += dtSec
        val interval = NpcRelationshipSocialSpec.RECOVERY_STEP_INTERVAL_SEC
        if (recoveryAccumulatorSec < interval) return

        val elapsed = recoveryAccumulatorSec
        recoveryAccumulatorSec = 0f

        var anyChanged = false
        anyChanged = decayMap(importantMemories, elapsed) || anyChanged
        anyChanged = decayMap(ambientMemories, elapsed) || anyChanged
        if (anyChanged) {
            mutationVersion++
        }
    }

    private fun decayMap(
        map: LinkedHashMap<String, NpcMemoryRecord>,
        elapsedSec: Float
    ): Boolean {
        if (map.isEmpty()) return false
        var changed = false
        val entries = map.entries
        for (entry in entries) {
            val rec = entry.value
            val m = rec.metrics
            var newFear = m.fear
            var newHostility = m.hostility

            if (newFear > 0.5f) {
                val fearScale = if (rec.unresolvedIncident) {
                    NpcRelationshipSocialSpec.FEAR_UNRESOLVED_INCIDENT_DECAY_SCALE
                } else {
                    1.0f
                }
                val fearFloor = if (rec.unresolvedIncident) 16f else 0f
                newFear = (newFear - NpcRelationshipSocialSpec.FEAR_CALM_DECAY_PER_SEC * fearScale * elapsedSec)
                    .coerceAtLeast(fearFloor)
            }

            if (newHostility > 0.5f && newHostility < 56f) {
                val hostFloor = if (rec.unresolvedIncident) {
                    NpcRelationshipSocialSpec.SEVERE_UNRESOLVED_HOSTILITY_FLOOR.coerceAtMost(m.hostility)
                } else {
                    0f
                }
                newHostility = (newHostility - NpcRelationshipSocialSpec.MILD_HOSTILITY_DECAY_PER_SEC * elapsedSec)
                    .coerceAtLeast(hostFloor)
            }

            if (kotlin.math.abs(newFear - m.fear) > 0.01f || kotlin.math.abs(newHostility - m.hostility) > 0.01f) {
                entry.setValue(
                    rec.copy(
                        metrics = m.copy(fear = newFear, hostility = newHostility).normalized()
                    )
                )
                changed = true
            }
        }
        return changed
    }

    /**
     * Computes personality-modulated changes to all 5 axes:
     * (friendship, trust, respect, fear, hostility).
     * Distinct personalities react meaningfully differently to identical player behavior:
     * - Warm/friendly NPCs gain friendship & trust quickly from warm/empathetic exchanges.
     * - Blunt/assertive NPCs gain strong respect from concise/direct choices and spike hostility
     *   faster when honked at, bumped, or delayed.
     * - Cautious/low-confidence NPCs accumulate fear & lose trust sharply from startling sprints,
     *   horns, near-misses, or impacts, and calm down meaningfully when reassured.
     * - Patient NPCs forgive faster after genuine apologies.
     */
    internal fun applyPersonalityDelta(
        current: NpcRelationshipMetrics,
        personality: NpcPersonalityTraits,
        eventType: NpcMemoryEventType,
        intensity: Float = 1.0f,
        diminishingScale: Float = 1.0f
    ): NpcRelationshipMetrics {
        val f = personality.clampedFriendliness
        val c = personality.clampedConfidence
        val pa = personality.clampedPatience
        val ag = personality.clampedAggression

        var dFriend = 0f
        var dTrust = 0f
        var dRespect = 0f
        var dHostility = 0f
        var dFear = 0f

        when (eventType) {
            NpcMemoryEventType.CONVERSATION_GREETED -> {
                dFriend = 1.8f + f * 3.0f - ag * 1.0f
                dTrust = 1.4f + f * 2.0f + pa * 1.2f
                dRespect = 0.8f + c * 1.2f
                dHostility = -(1.2f + f * 2.0f)
                dFear = -(2.0f + f * 2.5f + pa * 1.2f)
            }

            NpcMemoryEventType.SHARED_INTRODUCTION -> {
                dFriend = 3.2f + f * 4.2f
                dTrust = 3.0f + f * 3.0f + pa * 1.8f
                dRespect = 2.0f + c * 1.8f
                dHostility = -(2.0f + f * 2.5f)
                dFear = -(3.5f + f * 3.0f)
            }

            NpcMemoryEventType.DISCUSSED_WORK -> {
                dFriend = 2.5f + f * 3.5f
                dTrust = 2.6f + pa * 2.4f
                dRespect = 3.6f + c * 3.4f + ag * 1.5f
                dHostility = -(2.2f + pa * 2.0f)
                dFear = -(2.8f + pa * 2.0f)
            }

            NpcMemoryEventType.DISCUSSED_DISTRICT -> {
                dFriend = 3.0f + f * 4.0f
                dTrust = 2.4f + f * 2.2f + pa * 1.4f
                dRespect = 1.8f + c * 1.5f
                dHostility = -(1.8f + f * 2.0f)
                dFear = -(2.5f + f * 2.2f)
            }

            NpcMemoryEventType.GAVE_DIRECTIONS -> {
                dFriend = 2.0f + f * 2.8f
                dTrust = 2.8f + pa * 2.2f
                dRespect = 2.2f + c * 2.0f
                dHostility = -(1.5f + pa * 1.5f)
                dFear = -(2.4f + c * 1.5f)
            }

            NpcMemoryEventType.OFFERED_ASSISTANCE,
            NpcMemoryEventType.ACCEPTED_ASSISTANCE -> {
                dFriend = 3.6f + f * 4.4f
                dTrust = 3.8f + pa * 3.2f + f * 2.0f
                dRespect = 2.8f + c * 2.4f
                dHostility = -(2.5f + f * 2.5f)
                dFear = -(4.0f + f * 3.0f)
            }

            NpcMemoryEventType.WARM_EXCHANGE -> {
                // Warm NPCs flourish here; very blunt/aggressive NPCs respond more coolly to small talk
                dFriend = (4.5f + f * 8.5f) * (1.05f - ag * 0.45f)
                dTrust = 3.0f + f * 5.0f + pa * 2.0f
                dRespect = 1.6f + f * 2.6f - ag * 1.8f
                dHostility = -(3.5f + f * 5.5f)
                dFear = -(4.5f + f * 4.5f + pa * 2.0f)
            }

            NpcMemoryEventType.DIRECT_EXCHANGE -> {
                // Blunt/assertive/hurried NPCs strongly respect direct, concise communication
                dRespect = 4.2f + ag * 7.5f + (1f - pa) * 5.2f + c * 2.4f
                dTrust = 2.4f + c * 4.0f + (1f - pa) * 2.0f
                dFriend = if (f >= 0.70f && ag < 0.35f) 0.5f else 2.0f + (1f - f) * 3.2f
                dHostility = -(2.5f + c * 3.0f + ag * 1.5f)
                dFear = if (c < 0.35f) 1.5f else -(2.0f + c * 2.5f)
            }

            NpcMemoryEventType.APOLOGY_ACCEPTED -> {
                // Genuine apology repairs hostility, calms fear, and rebuilds trust
                val forgiveScale = (16f + pa * 16f + f * 12f - ag * 7f).coerceIn(10f, 40f)
                dHostility = -forgiveScale
                dFear = -(14f + pa * 14f + f * 10f).coerceIn(12f, 36f)
                dTrust = 6.5f + pa * 6.5f + f * 5.0f
                dRespect = 4.5f + c * 4.0f
                dFriend = 4.0f + f * 6.0f
            }

            NpcMemoryEventType.REASSURED_CALM -> {
                // Dedicated calm reassurance eases fear rapidly and restores trust steadily
                dFear = -(20f + pa * 14f + f * 10f).coerceIn(18f, 42f)
                dHostility = -(6.0f + pa * 6.0f + f * 4.0f)
                dTrust = 5.5f + pa * 5.5f + f * 4.0f
                dFriend = 3.2f + f * 4.5f
                dRespect = 2.0f + pa * 2.0f
            }

            NpcMemoryEventType.IMPATIENT_CUTOFF -> {
                dHostility = 6.5f + (1f - pa) * 10.0f + ag * 7.5f
                dFear = 2.0f + (1f - c) * 5.0f
                dFriend = -(4.0f + (1f - pa) * 4.5f)
                dTrust = -(2.5f + (1f - pa) * 3.5f)
                dRespect = -(2.0f + (1f - pa) * 3.0f)
            }

            NpcMemoryEventType.BRUSQUE_FRICTION -> {
                dHostility = 8.0f + ag * 11.0f + (1f - pa) * 8.0f
                dFear = 3.5f + (1f - c) * 7.5f
                dFriend = -(5.5f + (1f - f) * 4.5f)
                dTrust = -(4.0f + (1f - c) * 4.0f)
                dRespect = -(2.5f + ag * 3.0f)
            }

            NpcMemoryEventType.PLAYER_CALM_GREETING -> {
                dFriend = 1.6f + f * 2.8f
                dTrust = 1.2f + f * 1.8f
                dRespect = 0.8f + pa * 1.0f
                dHostility = -(1.5f + f * 2.0f)
                dFear = -(3.0f + f * 2.5f + pa * 1.5f)
            }

            NpcMemoryEventType.PLAYER_AVOIDED -> {
                // Mild reinforcement when a fearful/hostile NPC has to step aside
                dFear = 1.2f + (1f - c) * 2.0f
                dTrust = -(1.0f + (1f - c) * 1.5f)
            }

            NpcMemoryEventType.PLAYER_SPRINT_STARTLE -> {
                dHostility = 5.0f + ag * 9.5f + (1f - pa) * 6.0f
                dFear = 10.0f + (1f - c) * 16.0f + (1f - pa) * 4.0f
                dTrust = -(4.0f + (1f - c) * 7.0f)
                dFriend = -(3.0f + (1f - f) * 3.5f)
                dRespect = -(2.0f + (1f - pa) * 2.5f)
            }

            NpcMemoryEventType.VEHICLE_HORN_STARTLE -> {
                dHostility = 9.0f + ag * 13.5f + (1f - pa) * 8.5f
                dFear = 14.0f + (1f - c) * 20.0f + (1f - ag) * 5.0f
                dTrust = -(6.0f + (1f - c) * 9.0f)
                dFriend = -(5.0f + (1f - pa) * 4.5f)
                dRespect = -(3.5f + ag * 4.0f)
            }

            NpcMemoryEventType.VEHICLE_NEAR_MISS -> {
                dHostility = 18.0f + ag * 17.0f + (1f - pa) * 10.0f
                dFear = 26.0f + (1f - c) * 26.0f + (1f - ag) * 8.0f
                dTrust = -(14.5f + (1f - c) * 14.0f)
                dFriend = -(11.5f + (1f - f) * 6.5f)
                dRespect = -(9.5f + c * 6.0f)
            }

            NpcMemoryEventType.VEHICLE_IMPACT -> {
                dHostility = 34.0f + ag * 22.0f + (1f - pa) * 12.0f
                dFear = 32.0f + (1f - c) * 30.0f + (1f - ag) * 10.0f
                dTrust = -(24.0f + (1f - c) * 18.0f)
                dFriend = -(18.0f + (1f - f) * 8.0f)
                dRespect = -(16.0f + c * 8.0f)
            }
        }

        // High existing hostility or high fear damps passive positive gains until the player repairs/reassures
        val isRepairAction = eventType == NpcMemoryEventType.APOLOGY_ACCEPTED ||
            eventType == NpcMemoryEventType.REASSURED_CALM
        val tensionDamping = when {
            isRepairAction -> 1.0f
            current.hostility >= 40f || current.fear >= 48f -> 0.55f
            else -> 1.0f
        }

        val posScale = diminishingScale * intensity * tensionDamping
        val maxPos = NpcRelationshipSocialSpec.MAX_SINGLE_EVENT_POSITIVE_DELTA
        val rawFriendDelta = if (dFriend > 0f) (dFriend * posScale).coerceAtMost(maxPos) else dFriend * intensity
        val rawTrustDelta = if (dTrust > 0f) (dTrust * posScale).coerceAtMost(maxPos) else dTrust * intensity
        val rawRespectDelta = if (dRespect > 0f) (dRespect * diminishingScale * intensity).coerceAtMost(maxPos) else dRespect * intensity
        val rawHostilityDelta = dHostility * intensity
        val rawFearDelta = dFear * intensity

        return NpcRelationshipMetrics(
            friendship = current.friendship + rawFriendDelta,
            trust = current.trust + rawTrustDelta,
            respect = current.respect + rawRespectDelta,
            hostility = current.hostility + rawHostilityDelta,
            fear = current.fear + rawFearDelta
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
                assistanceCount = rec.assistanceCount.coerceAtLeast(0),
                recentEvents = rec.recentEvents.takeLast(MAX_RECENT_EVENTS_PER_NPC)
            )
            putBoundedRecord(sanitized)
            if (sanitized.lastTouchedOrder > touchOrderCounter) {
                touchOrderCounter = sanitized.lastTouchedOrder
            }
        }
        mutationVersion++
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
