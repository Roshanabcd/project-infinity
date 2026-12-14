package com.example.game.vehicle

import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.world.WorldManager
import kotlin.math.abs
import kotlin.math.sqrt

data class VehicleTransitionOutcome(
    val enteredVehicle: Boolean = false,
    val exitedVehicle: Boolean = false,
    val exitWorldPosition: Vec3? = null,
    val exitYawDeg: Float? = null,
    val bannerMessage: String? = null
)

/**
 * Coordinates the vehicle entry/exit state machine:
 * - Proximity detection to find the closest enterable vehicle within 4.6m
 * - Smooth transition phases: APPROACHING -> OPENING_DOOR -> ENTERING -> SEATED -> EXITING
 * - Driver door swing animation & audio triggers
 * - Safe exit speed guard (< 18 km/h) and collision-free exit side selection
 *   (driver side -> passenger side -> rear -> WorldManager nearest safe spot)
 */
class VehicleController(
    private val audioManager: VehicleAudioManager
) {
    companion object {
        const val INTERACT_RANGE_METERS = 4.6f
        const val MAX_SAFE_EXIT_KMH = 18.0f
    }

    var phase: VehicleEnterExitPhase = VehicleEnterExitPhase.NONE
        private set
    var activeVehicle: VehicleInstance? = null
        private set

    private var phaseTimer: Float = 0f

    val isInOrTransitioningVehicle: Boolean
        get() = activeVehicle != null && phase != VehicleEnterExitPhase.NONE

    val isSeatedDriving: Boolean
        get() = activeVehicle != null && phase == VehicleEnterExitPhase.SEATED

    fun findNearestEnterableVehicle(playerPos: Vec3, vehicles: List<VehicleInstance>): VehicleInstance? {
        var best: VehicleInstance? = null
        var bestDistSq = INTERACT_RANGE_METERS * INTERACT_RANGE_METERS
        for (i in vehicles.indices) {
            val v = vehicles[i]
            if (!v.isEnterableByPlayer) continue
            val dx = v.position.x - playerPos.x
            val dz = v.position.z - playerPos.z
            val dy = abs(v.position.y - playerPos.y)
            if (dy > 2.2f) continue
            val dSq = dx * dx + dz * dz
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                best = v
            }
        }
        return best
    }

    fun requestEnter(vehicle: VehicleInstance): Boolean {
        if (activeVehicle != null && phase != VehicleEnterExitPhase.NONE) return false
        if (!vehicle.isEnterableByPlayer) return false
        activeVehicle = vehicle
        vehicle.isOccupiedByPlayer = true
        vehicle.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
        vehicle.driverNpcId = -1
        vehicle.hasBeenModifiedByPlayer = true
        vehicle.physicsActive = true
        phaseTimer = 0f

        if (vehicle.category.isTwoWheeler) {
            // Motorcycles & bicycles have no door -> quick mount transition
            phase = VehicleEnterExitPhase.ENTERING
        } else {
            phase = VehicleEnterExitPhase.OPENING_DOOR
            audioManager.playDoor(opening = true)
        }
        return true
    }

    /**
     * Immediately seats the player in a restored vehicle during Continue Game (no door animation delay).
     */
    fun restoreSeatedImmediate(vehicle: VehicleInstance) {
        activeVehicle = vehicle
        vehicle.isOccupiedByPlayer = true
        vehicle.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
        vehicle.driverNpcId = -1
        vehicle.physicsActive = true
        vehicle.handbrakeActive = true
        vehicle.doorOpenAmount = 0f
        vehicle.engineRunning = vehicle.category.hasEngine && vehicle.damageTier != VehicleDamageTier.ENGINE_DISABLED
        phase = VehicleEnterExitPhase.SEATED
        phaseTimer = 0f
        if (vehicle.engineRunning) {
            audioManager.startEngineLoop(vehicle.category.soundProfile)
        }
    }

    fun requestExit(world: WorldManager): VehicleTransitionOutcome {
        val v = activeVehicle ?: return VehicleTransitionOutcome()
        if (phase != VehicleEnterExitPhase.SEATED) return VehicleTransitionOutcome()

        if (v.speedKmh > MAX_SAFE_EXIT_KMH) {
            return VehicleTransitionOutcome(
                bannerMessage = "Slow down below ${MAX_SAFE_EXIT_KMH.toInt()} km/h to exit safely"
            )
        }

        // Bring rolling vehicle cleanly to a halt and open driver door
        v.forwardSpeedMps = 0f
        v.lateralSpeedMps = 0f
        v.velocity = Vec3.ZERO
        v.handbrakeActive = true
        if (v.category.hasEngine) {
            v.engineRunning = false
            audioManager.stopEngineLoop()
            audioManager.playShutdown()
        } else {
            audioManager.stopEngineLoop()
        }

        if (!v.category.isTwoWheeler) {
            audioManager.playDoor(opening = true)
        }
        phase = VehicleEnterExitPhase.EXITING
        phaseTimer = 0f
        return VehicleTransitionOutcome()
    }

    fun forceExitImmediate(world: WorldManager): VehicleTransitionOutcome {
        val v = activeVehicle ?: return VehicleTransitionOutcome()
        val exitPos = findSafeExitPosition(v, world)
        val exitYaw = MathUtil.normalizeAngleDeg(v.yawDeg + 90f)
        v.isOccupiedByPlayer = false
        v.occupancyState = if (v.damageTier == VehicleDamageTier.ENGINE_DISABLED) {
            VehicleOccupancyState.DISABLED_DAMAGED
        } else {
            VehicleOccupancyState.PARKED
        }
        v.handbrakeActive = true
        v.engineRunning = false
        v.doorOpenAmount = 0f
        audioManager.stopEngineLoop()
        activeVehicle = null
        phase = VehicleEnterExitPhase.NONE
        phaseTimer = 0f
        return VehicleTransitionOutcome(
            exitedVehicle = true,
            exitWorldPosition = exitPos,
            exitYawDeg = exitYaw
        )
    }

    fun updateTransition(dt: Float, world: WorldManager): VehicleTransitionOutcome {
        val v = activeVehicle ?: return VehicleTransitionOutcome()
        val safeDt = dt.coerceIn(0f, 0.05f)
        phaseTimer += safeDt

        when (phase) {
            VehicleEnterExitPhase.OPENING_DOOR -> {
                v.doorOpenAmount = (phaseTimer / 0.24f).coerceIn(0f, 1f)
                if (phaseTimer >= 0.24f) {
                    phase = VehicleEnterExitPhase.ENTERING
                    phaseTimer = 0f
                }
            }
            VehicleEnterExitPhase.ENTERING -> {
                val enterDuration = if (v.category.isTwoWheeler) 0.22f else 0.26f
                if (!v.category.isTwoWheeler) {
                    v.doorOpenAmount = (1f - (phaseTimer / enterDuration)).coerceIn(0f, 1f)
                }
                if (phaseTimer >= enterDuration) {
                    v.doorOpenAmount = 0f
                    v.handbrakeActive = false
                    phase = VehicleEnterExitPhase.SEATED
                    phaseTimer = 0f
                    if (!v.category.isTwoWheeler) {
                        audioManager.playDoor(opening = false)
                    }
                    if (v.category.hasEngine && v.damageTier != VehicleDamageTier.ENGINE_DISABLED) {
                        v.engineRunning = true
                        audioManager.playStartup(v.category.soundProfile)
                        audioManager.startEngineLoop(v.category.soundProfile)
                    } else if (!v.category.hasEngine) {
                        audioManager.startEngineLoop(v.category.soundProfile)
                    }
                    return VehicleTransitionOutcome(
                        enteredVehicle = true,
                        bannerMessage = "${v.category.displayName} · ${if (v.category.hasEngine) "Engine On" else "Ready to Ride"}"
                    )
                }
            }
            VehicleEnterExitPhase.EXITING -> {
                val exitDuration = if (v.category.isTwoWheeler) 0.18f else 0.24f
                if (!v.category.isTwoWheeler) {
                    v.doorOpenAmount = (phaseTimer / exitDuration).coerceIn(0f, 1f)
                }
                if (phaseTimer >= exitDuration) {
                    val exitPos = findSafeExitPosition(v, world)
                    val exitYaw = MathUtil.normalizeAngleDeg(v.yawDeg + 90f)
                    if (!v.category.isTwoWheeler) {
                        audioManager.playDoor(opening = false)
                    }
                    v.isOccupiedByPlayer = false
                    v.occupancyState = if (v.damageTier == VehicleDamageTier.ENGINE_DISABLED) {
                        VehicleOccupancyState.DISABLED_DAMAGED
                    } else {
                        VehicleOccupancyState.PARKED
                    }
                    v.handbrakeActive = true
                    activeVehicle = null
                    phase = VehicleEnterExitPhase.NONE
                    phaseTimer = 0f
                    return VehicleTransitionOutcome(
                        exitedVehicle = true,
                        exitWorldPosition = exitPos,
                        exitYawDeg = exitYaw,
                        bannerMessage = "Exited ${v.category.displayName}"
                    )
                }
            }
            VehicleEnterExitPhase.SEATED, VehicleEnterExitPhase.NONE, VehicleEnterExitPhase.APPROACHING -> Unit
        }
        return VehicleTransitionOutcome()
    }

    /**
     * Checks driver side (+X), passenger side (-X), rear (-Z), and front (+Z) for an unobstructed
     * walkable exit spot before falling back to WorldManager's nearest safe position.
     */
    fun findSafeExitPosition(vehicle: VehicleInstance, world: WorldManager): Vec3 {
        val cat = vehicle.category
        val sinY = MathUtil.sinDeg(vehicle.yawDeg)
        val cosY = MathUtil.cosDeg(vehicle.yawDeg)
        val leftX = cosY
        val leftZ = -sinY

        val sideDist = cat.halfWidth + 0.85f
        val endDist = cat.halfLength + 1.05f

        val candidates = listOf(
            // 1. Driver side (+X left)
            Vec3(vehicle.position.x + leftX * sideDist, vehicle.position.y, vehicle.position.z + leftZ * sideDist),
            // 2. Passenger side (-X right)
            Vec3(vehicle.position.x - leftX * sideDist, vehicle.position.y, vehicle.position.z - leftZ * sideDist),
            // 3. Behind vehicle (-Z)
            Vec3(vehicle.position.x - sinY * endDist, vehicle.position.y, vehicle.position.z - cosY * endDist),
            // 4. In front of vehicle (+Z)
            Vec3(vehicle.position.x + sinY * endDist, vehicle.position.y, vehicle.position.z + cosY * endDist)
        )

        for (cand in candidates) {
            val resolved = world.findNearestSafePosition(cand, radius = 0.45f)
            val dx = resolved.x - cand.x
            val dz = resolved.z - cand.z
            if (sqrt(dx * dx + dz * dz) < 0.75f && !world.terrain.isDeepWaterBlocked(resolved.x, resolved.z, resolved.y)) {
                return resolved
            }
        }
        return world.findNearestSafePosition(vehicle.position, radius = 0.65f)
    }

    fun reset() {
        activeVehicle?.let {
            it.isOccupiedByPlayer = false
            it.occupancyState = VehicleOccupancyState.PARKED
            it.engineRunning = false
            it.doorOpenAmount = 0f
        }
        activeVehicle = null
        phase = VehicleEnterExitPhase.NONE
        phaseTimer = 0f
        audioManager.stopEngineLoop()
    }
}
