package com.example.game.save

import com.example.game.math.Vec3
import com.example.game.settings.parseFlatJsonObject
import com.example.game.world.Waypoint
import com.example.game.world.WorldManager
import java.io.File

data class GameSaveData(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val savedAtEpochMs: Long = System.currentTimeMillis(),
    val playerPosition: Vec3 = Vec3(10.4f, 0.14f, 18f),
    val playerYawDeg: Float = 180f,
    val cameraYawDeg: Float = 180f,
    val cameraPitchDeg: Float = 18f,
    val health: Float = 100f,
    val stamina: Float = 100f,
    val isCrouching: Boolean = false,
    val playtimeSeconds: Float = 0f,
    val distanceTraveledMeters: Float = 0f,
    val districtName: String = "Central Intersection",
    val worldRegionId: String = WorldManager.OFFLINE_REGION_ID,
    val waypoint: Waypoint? = null,
    val vehicleStateEncoded: String? = null
) {
    fun toJsonString(): String {
        val safeDistrict = escapeJson(districtName)
        val safeRegion = escapeJson(worldRegionId)
        val safeWpLabel = waypoint?.label?.let(::escapeJson)
        val safeVehicleState = vehicleStateEncoded?.takeIf { it.isNotBlank() }?.let(::escapeJson)
        return buildString {
            appendLine("{")
            appendLine("  \"schemaVersion\": $schemaVersion,")
            appendLine("  \"savedAtEpochMs\": $savedAtEpochMs,")
            appendLine("  \"worldRegionId\": \"$safeRegion\",")
            appendLine("  \"posX\": ${playerPosition.x},")
            appendLine("  \"posY\": ${playerPosition.y},")
            appendLine("  \"posZ\": ${playerPosition.z},")
            appendLine("  \"playerYawDeg\": $playerYawDeg,")
            appendLine("  \"cameraYawDeg\": $cameraYawDeg,")
            appendLine("  \"cameraPitchDeg\": $cameraPitchDeg,")
            appendLine("  \"health\": $health,")
            appendLine("  \"stamina\": $stamina,")
            appendLine("  \"isCrouching\": $isCrouching,")
            appendLine("  \"playtimeSeconds\": $playtimeSeconds,")
            appendLine("  \"distanceTraveledMeters\": $distanceTraveledMeters,")
            if (waypoint != null && safeWpLabel != null) {
                appendLine("  \"waypointX\": ${waypoint.x},")
                appendLine("  \"waypointZ\": ${waypoint.z},")
                appendLine("  \"waypointLabel\": \"$safeWpLabel\",")
            }
            if (safeVehicleState != null) {
                appendLine("  \"vehicleState\": \"$safeVehicleState\",")
            }
            appendLine("  \"districtName\": \"$safeDistrict\"")
            append("}")
        }
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")

    companion object {
        const val CURRENT_SCHEMA_VERSION = 3
        const val MIN_SUPPORTED_SCHEMA_VERSION = 1

        fun fromJsonString(raw: String): GameSaveData? {
            val map = parseFlatJsonObject(raw) ?: return null
            val version = map["schemaVersion"]?.toIntOrNull() ?: return null
            if (version < MIN_SUPPORTED_SCHEMA_VERSION || version > CURRENT_SCHEMA_VERSION) return null

            val px = map["posX"]?.toFloatOrNull() ?: return null
            val py = map["posY"]?.toFloatOrNull() ?: return null
            val pz = map["posZ"]?.toFloatOrNull() ?: return null
            if (!px.isFinite() || !py.isFinite() || !pz.isFinite()) return null

            val health = map["health"]?.toFloatOrNull() ?: return null
            val stamina = map["stamina"]?.toFloatOrNull() ?: return null
            if (!health.isFinite() || !stamina.isFinite()) return null

            val maxExtent = WorldManager.WORLD_HALF_EXTENT - 2f
            val wpX = map["waypointX"]?.toFloatOrNull()?.takeIf { it.isFinite() }
            val wpZ = map["waypointZ"]?.toFloatOrNull()?.takeIf { it.isFinite() }
            val wp = if (wpX != null && wpZ != null) {
                Waypoint(
                    x = wpX.coerceIn(-maxExtent, maxExtent),
                    z = wpZ.coerceIn(-maxExtent, maxExtent),
                    label = map["waypointLabel"]?.takeIf { it.isNotBlank() } ?: "Custom Waypoint"
                )
            } else {
                null
            }

            return GameSaveData(
                schemaVersion = version,
                savedAtEpochMs = map["savedAtEpochMs"]?.toLongOrNull() ?: 0L,
                playerPosition = Vec3(
                    px.coerceIn(-maxExtent, maxExtent),
                    py.coerceIn(-2f, 60f),
                    pz.coerceIn(-maxExtent, maxExtent)
                ),
                playerYawDeg = map["playerYawDeg"]?.toFloatOrNull() ?: 180f,
                cameraYawDeg = map["cameraYawDeg"]?.toFloatOrNull() ?: 180f,
                cameraPitchDeg = (map["cameraPitchDeg"]?.toFloatOrNull() ?: 18f).coerceIn(-12f, 65f),
                health = health.coerceIn(1f, 100f),
                stamina = stamina.coerceIn(0f, 100f),
                isCrouching = map["isCrouching"]?.toBooleanStrictOrNull() ?: false,
                playtimeSeconds = (map["playtimeSeconds"]?.toFloatOrNull() ?: 0f).coerceAtLeast(0f),
                distanceTraveledMeters = (map["distanceTraveledMeters"]?.toFloatOrNull() ?: 0f).coerceAtLeast(0f),
                districtName = map["districtName"]?.takeIf { it.isNotBlank() } ?: "Central Intersection",
                worldRegionId = map["worldRegionId"]?.takeIf { it.isNotBlank() } ?: WorldManager.OFFLINE_REGION_ID,
                waypoint = wp,
                vehicleStateEncoded = map["vehicleState"]?.takeIf { it.isNotBlank() }
            )
        }
    }
}

sealed interface SaveLoadResult {
    data class Success(
        val data: GameSaveData,
        val recoveredFromBackup: Boolean = false,
        val migratedFromVersion: Int? = null
    ) : SaveLoadResult
    data object NotFound : SaveLoadResult
    data class Corrupted(val reason: String) : SaveLoadResult
}

/**
 * Offline local save system with atomic writes, automatic backup recovery,
 * and automatic Phase 1 / Phase 2.1 (v1) & Phase 2.2 (v2) -> Phase 2.3 (v3) save migration.
 */
class SaveManager(storageRoot: File) {
    private val savesDir = File(storageRoot, "saves")
    private val primaryFile = File(savesDir, "slot_0.json")
    private val backupFile = File(savesDir, "slot_0.json.bak")
    private val tempFile = File(savesDir, "slot_0.json.tmp")

    fun hasValidSave(): Boolean = loadSave() is SaveLoadResult.Success

    fun saveGame(data: GameSaveData): Boolean {
        val stamped = data.copy(schemaVersion = GameSaveData.CURRENT_SCHEMA_VERSION)
        return runCatching {
            savesDir.mkdirs()
            val serialized = stamped.toJsonString()
            tempFile.writeText(serialized, Charsets.UTF_8)

            if (primaryFile.exists()) {
                val primaryText = runCatching { primaryFile.readText(Charsets.UTF_8) }.getOrNull()
                if (primaryText != null && GameSaveData.fromJsonString(primaryText) != null) {
                    backupFile.writeText(primaryText, Charsets.UTF_8)
                }
                primaryFile.delete()
            }

            if (!tempFile.renameTo(primaryFile)) {
                primaryFile.writeText(serialized, Charsets.UTF_8)
                tempFile.delete()
            }
            true
        }.getOrDefault(false)
    }

    fun loadSave(): SaveLoadResult {
        val primaryExists = primaryFile.exists()
        val backupExists = backupFile.exists()
        if (!primaryExists && !backupExists) {
            return SaveLoadResult.NotFound
        }

        if (primaryExists) {
            val primaryData = runCatching {
                GameSaveData.fromJsonString(primaryFile.readText(Charsets.UTF_8))
            }.getOrNull()
            if (primaryData != null) {
                val migratedFrom = if (primaryData.schemaVersion < GameSaveData.CURRENT_SCHEMA_VERSION) {
                    primaryData.schemaVersion
                } else {
                    null
                }
                val upgraded = if (migratedFrom != null) {
                    primaryData.copy(schemaVersion = GameSaveData.CURRENT_SCHEMA_VERSION)
                } else {
                    primaryData
                }
                return SaveLoadResult.Success(
                    data = upgraded,
                    recoveredFromBackup = false,
                    migratedFromVersion = migratedFrom
                )
            }
        }

        if (backupExists) {
            val backupData = runCatching {
                GameSaveData.fromJsonString(backupFile.readText(Charsets.UTF_8))
            }.getOrNull()
            if (backupData != null) {
                val migratedFrom = if (backupData.schemaVersion < GameSaveData.CURRENT_SCHEMA_VERSION) {
                    backupData.schemaVersion
                } else {
                    null
                }
                val upgraded = backupData.copy(schemaVersion = GameSaveData.CURRENT_SCHEMA_VERSION)
                runCatching { primaryFile.writeText(upgraded.toJsonString(), Charsets.UTF_8) }
                return SaveLoadResult.Success(
                    data = upgraded,
                    recoveredFromBackup = true,
                    migratedFromVersion = migratedFrom
                )
            }
        }

        return SaveLoadResult.Corrupted("Save file is damaged or incompatible.")
    }

    fun clearSave() {
        runCatching {
            if (primaryFile.exists()) primaryFile.delete()
            if (backupFile.exists()) backupFile.delete()
            if (tempFile.exists()) tempFile.delete()
        }
    }
}
