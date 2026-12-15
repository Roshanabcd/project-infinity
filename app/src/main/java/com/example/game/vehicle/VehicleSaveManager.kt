package com.example.game.vehicle

import com.example.game.math.Vec3

data class SavedVehicleEntry(
    val id: String,
    val posX: Float,
    val posY: Float,
    val posZ: Float,
    val yawDeg: Float,
    val health: Float,
    val paintColorName: String,
    val wheelFinishName: String,
    val headlightsOn: Boolean,
    val engineStateName: String? = null
)

data class VehicleSaveSection(
    val playerInVehicle: Boolean = false,
    val activeVehicleId: String? = null,
    val modifiedVehicles: List<SavedVehicleEntry> = emptyList()
)

/**
 * Pure-Kotlin compact pipe/semicolon record encoder & decoder for vehicle persistence inside SaveManager v3.
 * Backward-compatible with 9-field legacy v3 records and extends cleanly with an optional 10th field
 * (`engineStateName`) to preserve exact vehicle health, damage tier, engine status, and disabled occupancy
 * across game restarts.
 */
object VehicleSaveManager {
    private const val HEADER_PREFIX = "V3|"

    fun encode(
        activeVehicleId: String?,
        playerInVehicle: Boolean,
        vehicles: List<VehicleInstance>
    ): String {
        val sb = StringBuilder()
        sb.append(HEADER_PREFIX)
        sb.append(if (playerInVehicle) "1" else "0")
        sb.append('|')
        sb.append(activeVehicleId ?: "")
        sb.append('|')
        var first = true
        for (v in vehicles) {
            if (!v.hasBeenModifiedByPlayer && v.id != activeVehicleId) continue
            if (!first) sb.append(';')
            first = false
            val canonicalEngineState = when {
                !v.category.hasEngine -> VehicleEngineState.HUMAN_POWERED
                v.isEngineDisabled -> VehicleEngineState.DISABLED
                else -> v.engineState
            }
            sb.append(v.id).append(',')
                .append(formatNum(v.position.x)).append(',')
                .append(formatNum(v.position.y)).append(',')
                .append(formatNum(v.position.z)).append(',')
                .append(formatNum(v.yawDeg)).append(',')
                .append(formatNum(v.health)).append(',')
                .append(v.appearance.paintColor.name).append(',')
                .append(v.appearance.wheelFinish.name).append(',')
                .append(if (v.appearance.headlightsEnabled) "1" else "0").append(',')
                .append(canonicalEngineState.name)
        }
        return sb.toString()
    }

    fun decode(encoded: String?): VehicleSaveSection {
        if (encoded.isNullOrBlank() || !encoded.startsWith(HEADER_PREFIX)) {
            return VehicleSaveSection()
        }
        return try {
            val body = encoded.substring(HEADER_PREFIX.length)
            val p1 = body.indexOf('|')
            if (p1 < 0) return VehicleSaveSection()
            val p2 = body.indexOf('|', p1 + 1)
            if (p2 < 0) return VehicleSaveSection()

            val inVeh = body.substring(0, p1) == "1"
            val activeId = body.substring(p1 + 1, p2).ifBlank { null }
            val recordsRaw = body.substring(p2 + 1)
            val entries = ArrayList<SavedVehicleEntry>()
            if (recordsRaw.isNotBlank()) {
                for (rec in recordsRaw.split(';')) {
                    if (rec.isBlank()) continue
                    val f = rec.split(',')
                    if (f.size < 9) continue
                    val id = f[0].ifBlank { continue }
                    val x = f[1].toFloatOrNull() ?: continue
                    val y = f[2].toFloatOrNull() ?: continue
                    val z = f[3].toFloatOrNull() ?: continue
                    val yaw = f[4].toFloatOrNull() ?: 0f
                    val hp = (f[5].toFloatOrNull() ?: 100f).coerceIn(0f, 100f)
                    val engineStateName = if (f.size >= 10) f[9].ifBlank { null } else null
                    entries.add(
                        SavedVehicleEntry(
                            id = id,
                            posX = x,
                            posY = y,
                            posZ = z,
                            yawDeg = yaw,
                            health = hp,
                            paintColorName = f[6],
                            wheelFinishName = f[7],
                            headlightsOn = f[8] == "1",
                            engineStateName = engineStateName
                        )
                    )
                }
            }
            VehicleSaveSection(
                playerInVehicle = inVeh,
                activeVehicleId = activeId,
                modifiedVehicles = entries
            )
        } catch (_: Throwable) {
            VehicleSaveSection()
        }
    }

    fun applyToVehicles(
        section: VehicleSaveSection,
        vehicles: List<VehicleInstance>,
        damageSystem: VehicleDamageSystem
    ): VehicleInstance? {
        val byId = vehicles.associateBy { it.id }
        for (entry in section.modifiedVehicles) {
            val v = byId[entry.id] ?: continue
            v.position = Vec3(entry.posX, entry.posY, entry.posZ)
            v.yawDeg = entry.yawDeg
            v.velocity = Vec3.ZERO
            v.forwardSpeedMps = 0f
            v.lateralSpeedMps = 0f
            v.smoothedThrottle = 0f
            v.smoothedBrake = 0f
            v.throttleInput = 0f
            v.brakeInput = 0f
            v.health = entry.health
            v.appearance = VehicleAppearance(
                paintColor = VehiclePaintColor.fromName(entry.paintColorName),
                wheelFinish = VehicleWheelFinish.fromName(entry.wheelFinishName),
                headlightsEnabled = entry.headlightsOn
            )
            val parsedEngine = VehicleEngineState.fromName(entry.engineStateName)
            v.engineState = when {
                !v.category.hasEngine -> VehicleEngineState.HUMAN_POWERED
                parsedEngine != null -> parsedEngine
                else -> VehicleEngineState.OFF
            }
            damageSystem.synchronizeVehicleState(v)
            if (v.isEngineDisabled) {
                v.hazardsOn = true
                v.engineRpm = 0f
            } else if (v.engineState != VehicleEngineState.RUNNING) {
                v.engineRpm = 0f
            }
            v.hasBeenModifiedByPlayer = true
        }
        return if (section.playerInVehicle && section.activeVehicleId != null) {
            byId[section.activeVehicleId]
        } else null
    }

    private fun formatNum(v: Float): String =
        if (v.isFinite()) "%.3f".format(java.util.Locale.US, v) else "0.000"
}
