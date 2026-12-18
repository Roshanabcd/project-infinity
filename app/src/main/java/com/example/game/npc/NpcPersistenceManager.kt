package com.example.game.npc

import java.io.File

data class PersistedNpcSeed(
    val presetId: String,
    val seed: Int,
    val x: Float,
    val z: Float,
    val yawDeg: Float,
    val greetedCount: Int,
    val identityId: String? = null,
    val homeDistrictName: String? = null
)

data class PersistedNpcStateBundle(
    val schemaVersion: Int,
    val importantNpcs: List<PersistedImportantNpcRecord>,
    val notableNpcs: List<PersistedNpcSeed>,
    val memories: List<NpcMemoryRecord> = emptyList()
)

/**
 * Phase 3.1 + 3.3.1 + 3.3.4 + 3.3.6 Lightweight Offline NPC State Persistence (Pure-Kotlin JSON — JVM & Android identical):
 * - Schema v4 (100% backward compatible reading Schema v1, v2, and v3 files!)
 * - Persists bounded state for:
 *     * Important district residents (max 16)
 *     * Notable greeted ambient seeds (max 10)
 *     * Bounded 5-axis NPC memory & relationship records (max 16 important + 32 ambient = 48 total, <= 6 recent events each)
 * - Never bloats save files by serializing transient unencountered pedestrians
 * - Completely separate from SaveSystem v1–v3 so all existing saves remain 100% backward compatible
 */
class NpcPersistenceManager(private val filesDir: File?) {
    companion object {
        const val SCHEMA_VERSION = NpcRelationshipSocialSpec.PERSISTENCE_SCHEMA_VERSION
        const val MAX_PERSISTED_NPCS = 10
        const val MAX_PERSISTED_IMPORTANT = 16
        const val MAX_PERSISTED_MEMORIES =
            NpcMemoryManager.MAX_IMPORTANT_MEMORIES + NpcMemoryManager.MAX_AMBIENT_MEMORIES
        private const val FILE_NAME = "npc_state.json"
    }

    /**
     * Saves persistent important residents, notable greeted ambient NPCs, and bounded
     * Phase 3.3.4 NPC relationship/memory records atomically via temporary file rename.
     */
    fun saveNotableNpcs(
        pool: List<NpcInstance>,
        identityManager: NpcIdentityManager? = null,
        memoryManager: NpcMemoryManager? = null
    ): Boolean {
        val dir = filesDir ?: return false
        return try {
            val importantRecords = identityManager
                ?.collectImportantRecordsForPersistence(pool)
                ?.take(MAX_PERSISTED_IMPORTANT)
                ?: pool
                    .filter { it.active && it.identity.isImportant }
                    .take(MAX_PERSISTED_IMPORTANT)
                    .map { npc ->
                        PersistedImportantNpcRecord(
                            identityId = npc.identity.identityId,
                            presetId = npc.preset.presetId,
                            x = npc.x,
                            z = npc.z,
                            yawDeg = npc.yawDeg,
                            greetedCount = npc.greetedPlayerCount,
                            personality = npc.identity.personality.normalized()
                        )
                    }

            val notable = pool
                .filter { it.active && it.greetedPlayerCount > 0 }
                .sortedByDescending { it.greetedPlayerCount }
                .take(MAX_PERSISTED_NPCS)

            val memoryRecords = memoryManager
                ?.exportRecordsForPersistence()
                ?.take(MAX_PERSISTED_MEMORIES)
                .orEmpty()

            val json = buildString {
                appendLine("{")
                appendLine("  \"schemaVersion\": $SCHEMA_VERSION,")
                appendLine("  \"savedAtEpochMs\": ${System.currentTimeMillis()},")
                appendLine("  \"importantNpcs\": [")
                importantRecords.forEachIndexed { idx, rec ->
                    val comma = if (idx < importantRecords.lastIndex) "," else ""
                    val p = rec.personality.normalized()
                    appendLine(
                        "    {\"identityId\":\"${escapeJson(rec.identityId)}\"," +
                            "\"presetId\":\"${escapeJson(rec.presetId)}\"," +
                            "\"x\":${rec.x},\"z\":${rec.z},\"yawDeg\":${rec.yawDeg}," +
                            "\"greetedCount\":${rec.greetedCount}," +
                            "\"friendliness\":${p.friendliness}," +
                            "\"confidence\":${p.confidence}," +
                            "\"patience\":${p.patience}," +
                            "\"aggression\":${p.aggression}}$comma"
                    )
                }
                appendLine("  ],")
                appendLine("  \"notableNpcs\": [")
                notable.forEachIndexed { idx, npc ->
                    val comma = if (idx < notable.lastIndex) "," else ""
                    appendLine(
                        "    {\"presetId\":\"${escapeJson(npc.preset.presetId)}\",\"seed\":${npc.seed}," +
                            "\"x\":${npc.x},\"z\":${npc.z},\"yawDeg\":${npc.yawDeg}," +
                            "\"greetedCount\":${npc.greetedPlayerCount}," +
                            "\"identityId\":\"${escapeJson(npc.identity.identityId)}\"," +
                            "\"homeDistrict\":\"${escapeJson(npc.homeDistrict.name)}\"}$comma"
                    )
                }
                appendLine("  ],")
                appendLine("  \"memories\": [")
                memoryRecords.forEachIndexed { idx, rec ->
                    val comma = if (idx < memoryRecords.lastIndex) "," else ""
                    val m = rec.metrics.normalized()
                    val encodedEvents = encodeRecentEvents(rec.recentEvents)
                    appendLine(
                        "    {\"identityId\":\"${escapeJson(rec.identityId)}\"," +
                            "\"isImportant\":${rec.isImportant}," +
                            "\"displayName\":\"${escapeJson(rec.displayName)}\"," +
                            "\"friendship\":${m.friendship}," +
                            "\"trust\":${m.trust}," +
                            "\"respect\":${m.respect}," +
                            "\"hostility\":${m.hostility}," +
                            "\"fear\":${m.fear}," +
                            "\"convCount\":${rec.conversationCount}," +
                            "\"totalInt\":${rec.totalInteractions}," +
                            "\"lastDistrict\":\"${escapeJson(rec.lastDistrictName)}\"," +
                            "\"topicsMask\":${rec.discussedTopicsMask}," +
                            "\"lastOrder\":${rec.lastTouchedOrder}," +
                            "\"unresolved\":${rec.unresolvedIncident}," +
                            "\"assistCount\":${rec.assistanceCount}," +
                            "\"events\":\"${escapeJson(encodedEvents)}\"}$comma"
                    )
                }
                appendLine("  ]")
                append("}")
            }

            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, "$FILE_NAME.tmp")
            val dst = File(dir, FILE_NAME)
            tmp.writeText(json, Charsets.UTF_8)
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) {
                dst.writeText(json, Charsets.UTF_8)
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Loads the complete Phase 3.3.4 state bundle (seamlessly migrating Schema v1 and v2 files).
     */
    fun loadStateBundle(): PersistedNpcStateBundle {
        val dir = filesDir ?: return PersistedNpcStateBundle(SCHEMA_VERSION, emptyList(), emptyList(), emptyList())
        val file = File(dir, FILE_NAME)
        if (!file.exists()) return PersistedNpcStateBundle(SCHEMA_VERSION, emptyList(), emptyList(), emptyList())
        return try {
            val raw = file.readText(Charsets.UTF_8)
            val version = Regex(""""schemaVersion"\s*:\s*(\d+)""")
                .find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 1

            val importantOut = ArrayList<PersistedImportantNpcRecord>(MAX_PERSISTED_IMPORTANT)
            val impRegex = Regex(
                """\{"identityId":"([^"]+)","presetId":"([^"]+)","x":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"z":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"yawDeg":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"greetedCount":(\d+),"friendliness":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"confidence":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"patience":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"aggression":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)\}"""
            )
            for (m in impRegex.findAll(raw)) {
                if (importantOut.size >= MAX_PERSISTED_IMPORTANT) break
                importantOut.add(
                    PersistedImportantNpcRecord(
                        identityId = m.groupValues[1],
                        presetId = m.groupValues[2],
                        x = m.groupValues[3].toFloatOrNull() ?: 10f,
                        z = m.groupValues[4].toFloatOrNull() ?: 18f,
                        yawDeg = m.groupValues[5].toFloatOrNull() ?: 0f,
                        greetedCount = (m.groupValues[6].toIntOrNull() ?: 0).coerceAtLeast(0),
                        personality = NpcPersonalityTraits(
                            friendliness = m.groupValues[7].toFloatOrNull() ?: 0.55f,
                            confidence = m.groupValues[8].toFloatOrNull() ?: 0.55f,
                            patience = m.groupValues[9].toFloatOrNull() ?: 0.55f,
                            aggression = m.groupValues[10].toFloatOrNull() ?: 0.25f
                        ).normalized()
                    )
                )
            }

            val notableOut = parseNotableNpcs(raw)
            val memoriesOut = parseMemoryRecords(raw)
            PersistedNpcStateBundle(
                schemaVersion = version,
                importantNpcs = importantOut,
                notableNpcs = notableOut,
                memories = memoriesOut
            )
        } catch (_: Exception) {
            PersistedNpcStateBundle(SCHEMA_VERSION, emptyList(), emptyList(), emptyList())
        }
    }

    /**
     * Backward-compatible loaders (work identically for Schema v1, v2, and v3 files).
     */
    fun loadNotableNpcs(): List<PersistedNpcSeed> = loadStateBundle().notableNpcs

    fun loadImportantNpcs(): List<PersistedImportantNpcRecord> = loadStateBundle().importantNpcs

    fun loadMemories(): List<NpcMemoryRecord> = loadStateBundle().memories

    private fun parseNotableNpcs(raw: String): List<PersistedNpcSeed> {
        val out = ArrayList<PersistedNpcSeed>(MAX_PERSISTED_NPCS)
        val entryRegex = Regex(
            """\{"presetId":"([^"]+)","seed":(-?\d+),"x":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"z":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"yawDeg":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"greetedCount":(\d+)(?:,"identityId":"([^"]*)")?(?:,"homeDistrict":"([^"]*)")?\}"""
        )
        for (m in entryRegex.findAll(raw)) {
            if (out.size >= MAX_PERSISTED_NPCS) break
            out.add(
                PersistedNpcSeed(
                    presetId = m.groupValues[1],
                    seed = m.groupValues[2].toIntOrNull() ?: 101,
                    x = m.groupValues[3].toFloatOrNull() ?: 10f,
                    z = m.groupValues[4].toFloatOrNull() ?: 18f,
                    yawDeg = m.groupValues[5].toFloatOrNull() ?: 0f,
                    greetedCount = (m.groupValues[6].toIntOrNull() ?: 1).coerceAtLeast(1),
                    identityId = m.groupValues.getOrNull(7)?.takeIf { it.isNotEmpty() },
                    homeDistrictName = m.groupValues.getOrNull(8)?.takeIf { it.isNotEmpty() }
                )
            )
        }
        return out
    }

    private fun parseMemoryRecords(raw: String): List<NpcMemoryRecord> {
        val out = ArrayList<NpcMemoryRecord>(MAX_PERSISTED_MEMORIES)
        val memRegex = Regex(
            """\{"identityId":"([^"]+)","isImportant":(true|false),"displayName":"([^"]*)","friendship":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"trust":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"respect":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?),"hostility":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)(?:,"fear":(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?))?,"convCount":(\d+),"totalInt":(\d+),"lastDistrict":"([^"]*)","topicsMask":(\d+),"lastOrder":(\d+),"unresolved":(true|false)(?:,"assistCount":(\d+))?,"events":"([^"]*)"\}"""
        )
        for (m in memRegex.findAll(raw)) {
            if (out.size >= MAX_PERSISTED_MEMORIES) break
            val metrics = NpcRelationshipMetrics(
                friendship = m.groupValues[4].toFloatOrNull() ?: 20f,
                trust = m.groupValues[5].toFloatOrNull() ?: 25f,
                respect = m.groupValues[6].toFloatOrNull() ?: 25f,
                hostility = m.groupValues[7].toFloatOrNull() ?: 0f,
                fear = m.groupValues[8].toFloatOrNull() ?: 0f
            ).normalized()
            out.add(
                NpcMemoryRecord(
                    identityId = unescapeJson(m.groupValues[1]),
                    isImportant = m.groupValues[2] == "true",
                    displayName = unescapeJson(m.groupValues[3]),
                    metrics = metrics,
                    conversationCount = (m.groupValues[9].toIntOrNull() ?: 0).coerceAtLeast(0),
                    totalInteractions = (m.groupValues[10].toIntOrNull() ?: 0).coerceAtLeast(0),
                    lastDistrictName = unescapeJson(m.groupValues[11]),
                    discussedTopicsMask = (m.groupValues[12].toIntOrNull() ?: 0).coerceAtLeast(0),
                    recentEvents = decodeRecentEvents(unescapeJson(m.groupValues[16])),
                    lastTouchedOrder = (m.groupValues[13].toLongOrNull() ?: 0L).coerceAtLeast(0L),
                    unresolvedIncident = m.groupValues[14] == "true",
                    assistanceCount = (m.groupValues[15].toIntOrNull() ?: 0).coerceAtLeast(0)
                )
            )
        }
        return out
    }

    private fun encodeRecentEvents(events: List<NpcMemoryEvent>): String =
        events.takeLast(NpcMemoryRecord.MAX_RECENT_EVENTS).joinToString("|") { ev ->
            val cleanDistrict = ev.districtName.replace("|", " ").replace("@", " ")
            "${ev.type.name}@$cleanDistrict@${ev.sequenceNumber}"
        }

    private fun decodeRecentEvents(encoded: String): List<NpcMemoryEvent> {
        if (encoded.isBlank()) return emptyList()
        val out = ArrayList<NpcMemoryEvent>(NpcMemoryRecord.MAX_RECENT_EVENTS)
        for (token in encoded.split("|")) {
            if (out.size >= NpcMemoryRecord.MAX_RECENT_EVENTS) break
            val parts = token.split("@")
            if (parts.size < 3) continue
            val type = NpcMemoryEventType.fromNameOrNull(parts[0]) ?: continue
            val seq = parts[2].toIntOrNull() ?: 1
            out.add(NpcMemoryEvent(type = type, districtName = parts[1], sequenceNumber = seq))
        }
        return out
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun unescapeJson(s: String): String =
        s.replace("\\\"", "\"").replace("\\\\", "\\")

    fun clear() {
        val dir = filesDir ?: return
        try {
            File(dir, FILE_NAME).delete()
        } catch (_: Exception) {
        }
    }
}
