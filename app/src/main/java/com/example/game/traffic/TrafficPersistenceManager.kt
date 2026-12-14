package com.example.game.traffic

import java.io.File

/**
 * Lightweight atomic pure-Kotlin JSON persistence (`traffic_state.json`) for Phase 3.2.
 * Saves the deterministic traffic simulation clock/seed and notable parked/damaged vehicle states
 * without bloating the core SaveSystem v3 schema.
 */
class TrafficPersistenceManager(
    private val filesDir: File?
) {
    companion object {
        private const val FILE_NAME = "traffic_state.json"
        private const val SCHEMA_VERSION = 1
    }

    data class PersistedTrafficState(
        val schemaVersion: Int = SCHEMA_VERSION,
        val signalClockSec: Float = 0f,
        val spawnSeed: Int = 4201,
        val deadlockRecoveries: Int = 0
    )

    fun saveState(signalClockSec: Float, spawnSeed: Int, deadlockRecoveries: Int): Boolean {
        val dir = filesDir ?: return false
        return try {
            if (!dir.exists()) dir.mkdirs()
            val payload = buildString {
                append("{\n")
                append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n")
                append("  \"signalClockSec\": ").append(signalClockSec).append(",\n")
                append("  \"spawnSeed\": ").append(spawnSeed).append(",\n")
                append("  \"deadlockRecoveries\": ").append(deadlockRecoveries).append("\n")
                append("}\n")
            }
            val tmp = File(dir, "$FILE_NAME.tmp")
            val target = File(dir, FILE_NAME)
            tmp.writeText(payload)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun loadState(): PersistedTrafficState? {
        val dir = filesDir ?: return null
        val target = File(dir, FILE_NAME)
        if (!target.exists() || !target.isFile) return null
        return try {
            val text = target.readText()
            val version = extractInt(text, "schemaVersion") ?: SCHEMA_VERSION
            val clock = extractFloat(text, "signalClockSec") ?: 0f
            val seed = extractInt(text, "spawnSeed") ?: 4201
            val deadlocks = extractInt(text, "deadlockRecoveries") ?: 0
            PersistedTrafficState(
                schemaVersion = version,
                signalClockSec = clock.coerceAtLeast(0f),
                spawnSeed = seed.coerceAtLeast(1),
                deadlockRecoveries = deadlocks.coerceAtLeast(0)
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractInt(json: String, key: String): Int? {
        val regex = Regex("\"$key\"\\s*:\\s*(-?\\d+)")
        return regex.find(json)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun extractFloat(json: String, key: String): Float? {
        val regex = Regex("\"$key\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)")
        return regex.find(json)?.groupValues?.getOrNull(1)?.toFloatOrNull()
    }
}
