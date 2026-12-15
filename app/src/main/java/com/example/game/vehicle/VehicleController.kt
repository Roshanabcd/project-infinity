package com.example.game.vehicle

import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.VehicleCollisionSpecs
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
    private val audioManager: VehicleAudioManager,
    private val damageSystem: VehicleDamageSystem = VehicleDamageSystem()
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
        damageSystem.synchronizeVehicleState(vehicle)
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
     * Synchronizes health, damage tier, engine state, and audio with zero contradictions.
     */
    fun restoreSeatedImmediate(
        vehicle: VehicleInstance,
        savedEngineState: VehicleEngineState? = null
    ) {
        activeVehicle = vehicle
        vehicle.isOccupiedByPlayer = true
        vehicle.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
        vehicle.driverNpcId = -1
        vehicle.physicsActive = true
        vehicle.handbrakeActive = true
        vehicle.doorOpenAmount = 0f
        if (savedEngineState != null && vehicle.category.hasEngine) {
            vehicle.engineState = savedEngineState
        }
        damageSystem.synchronizeVehicleState(vehicle)

        if (!vehicle.category.hasEngine) {
            vehicle.engineState = VehicleEngineState.HUMAN_POWERED
            audioManager.startEngineLoop(vehicle.category.soundProfile)
        } else if (vehicle.isEngineDisabled) {
            vehicle.engineState = VehicleEngineState.DISABLED
            vehicle.engineRpm = 0f
            audioManager.stopEngineLoop()
        } else if (savedEngineState == VehicleEngineState.OFF) {
            vehicle.engineState = VehicleEngineState.OFF
            vehicle.engineRpm = 0f
            audioManager.stopEngineLoop()
        } else {
            damageSystem.tryStartEngine(vehicle)
            audioManager.startEngineLoop(vehicle.category.soundProfile)
        }
        phase = VehicleEnterExitPhase.SEATED
        phaseTimer = 0f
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
        v.smoothedThrottle = 0f
        v.smoothedBrake = 0f
        v.throttleInput = 0f
        v.brakeInput = 0f
        v.leanRateDegPerSec = 0f
        v.handbrakeActive = true
        if (v.category.hasEngine) {
            val wasRunning = v.engineRunning
            damageSystem.stopEngine(v)
            v.engineRpm = 0f
            audioManager.stopEngineLoop()
            if (wasRunning) {
                audioManager.playShutdown()
            }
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

    fun forceExitImmediate(
        world: WorldManager,
        nearbyVehicles: List<VehicleInstance> = emptyList()
    ): VehicleTransitionOutcome {
        val v = activeVehicle ?: return VehicleTransitionOutcome()
        val exitPos = findSafeExitPosition(v, world, nearbyVehicles)
        val exitYaw = MathUtil.normalizeAngleDeg(v.yawDeg + 90f)
        v.isOccupiedByPlayer = false
        v.smoothedThrottle = 0f
        v.smoothedBrake = 0f
        v.throttleInput = 0f
        v.brakeInput = 0f
        v.leanRateDegPerSec = 0f
        v.handbrakeActive = true
        damageSystem.stopEngine(v)
        v.engineRpm = 0f
        v.occupancyState = if (v.isEngineDisabled) {
            VehicleOccupancyState.DISABLED_DAMAGED
        } else {
            VehicleOccupancyState.PARKED
        }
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

    fun updateTransition(
        dt: Float,
        world: WorldManager,
        nearbyVehicles: List<VehicleInstance> = emptyList()
    ): VehicleTransitionOutcome {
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
                    damageSystem.synchronizeVehicleState(v)
                    val entryBanner: String = if (!v.category.hasEngine) {
                        audioManager.startEngineLoop(v.category.soundProfile)
                        if (v.damageTier == VehicleDamageTier.SEVERE) {
                            "${v.category.displayName} · Frame Damaged (${v.health.toInt()}%)"
                        } else {
                            "${v.category.displayName} · Ready to Ride"
                        }
                    } else if (v.isEngineDisabled) {
                        v.engineState = VehicleEngineState.DISABLED
                        v.engineRpm = 0f
                        audioManager.stopEngineLoop()
                        audioManager.playStarterFail()
                        "${v.category.displayName} · Engine Disabled — Tap Recover or visit Garage"
                    } else {
                        val startOutcome = damageSystem.tryStartEngine(v)
                        if (startOutcome == EngineIgnitionOutcome.STARTED) {
                            audioManager.playStartup(v.category.soundProfile)
                            audioManager.startEngineLoop(v.category.soundProfile)
                            if (v.damageTier == VehicleDamageTier.SEVERE) {
                                "${v.category.displayName} · Engine On (Severe Damage)"
                            } else {
                                "${v.category.displayName} · Engine On"
                            }
                        } else {
                            audioManager.stopEngineLoop()
                            audioManager.playStarterFail()
                            "${v.category.displayName} · Engine Disabled — Tap Recover or visit Garage"
                        }
                    }
                    return VehicleTransitionOutcome(
                        enteredVehicle = true,
                        bannerMessage = entryBanner
                    )
                }
            }
            VehicleEnterExitPhase.EXITING -> {
                val exitDuration = if (v.category.isTwoWheeler) 0.18f else 0.24f
                if (!v.category.isTwoWheeler) {
                    v.doorOpenAmount = (phaseTimer / exitDuration).coerceIn(0f, 1f)
                }
                if (phaseTimer >= exitDuration) {
                    val exitPos = findSafeExitPosition(v, world, nearbyVehicles)
                    val exitYaw = MathUtil.normalizeAngleDeg(v.yawDeg + 90f)
                    if (!v.category.isTwoWheeler) {
                        audioManager.playDoor(opening = false)
                    }
                    v.isOccupiedByPlayer = false
                    damageSystem.synchronizeVehicleState(v)
                    v.occupancyState = if (v.isEngineDisabled) {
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
     * Checks driver side (+X), passenger side (-X), rear (-Z), front (+Z), and diagonal corners
     * for an unobstructed walkable exit spot that is strictly clear of the exited vehicle's exact
     * OBB AND every nearby parked or traffic vehicle before falling back to a pushed-out safe spot.
     */
    fun findSafeExitPosition(
        vehicle: VehicleInstance,
        world: WorldManager,
        nearbyVehicles: List<VehicleInstance> = emptyList()
    ): Vec3 {
        val cat = vehicle.category
        val profile = VehicleCollisionSpecs.forCategory(cat)
        val sinY = MathUtil.sinDeg(vehicle.yawDeg)
        val cosY = MathUtil.cosDeg(vehicle.yawDeg)
        val leftX = cosY
        val leftZ = -sinY

        val sideDist = maxOf(cat.halfWidth + 0.85f, profile.exitSideClearance)
        val endDist = maxOf(cat.halfLength + 1.05f, profile.exitEndClearance)
        val centerX = vehicle.position.x + sinY * profile.centerZ
        val centerZ = vehicle.position.z + cosY * profile.centerZ
        val exitClearRadius = VehicleCollisionSpecs.PLAYER_RADIUS + 0.06f

        val selfBox = VehicleCollisionSpecs.buildCollider(vehicle)
        val otherBox = OrientedBoxCollider()

        fun isClearOfAllVehicles(pos: Vec3): Boolean {
            if (selfBox.intersectsCircleXZ(pos.x, pos.z, exitClearRadius)) return false
            for (i in nearbyVehicles.indices) {
                val other = nearbyVehicles[i]
                if (other === vehicle || other.id == vehicle.id) continue
                val dx = other.position.x - pos.x
                val dz = other.position.z - pos.z
                if (dx * dx + dz * dz > 64f) continue
                VehicleCollisionSpecs.buildCollider(other, otherBox)
                if (otherBox.intersectsCircleXZ(pos.x, pos.z, exitClearRadius)) return false
            }
            return true
        }

        val candidates = listOf(
            // 1. Driver side (+X left)
            Vec3(centerX + leftX * sideDist, vehicle.position.y, centerZ + leftZ * sideDist),
            // 2. Passenger side (-X right)
            Vec3(centerX - leftX * sideDist, vehicle.position.y, centerZ - leftZ * sideDist),
            // 3. Behind vehicle (-Z)
            Vec3(centerX - sinY * endDist, vehicle.position.y, centerZ - cosY * endDist),
            // 4. In front of vehicle (+Z)
            Vec3(centerX + sinY * endDist, vehicle.position.y, centerZ + cosY * endDist),
            // 5-8. Diagonal corners in case another vehicle is parked flush beside doors & bumpers
            Vec3(centerX + leftX * sideDist + sinY * (profile.halfLength + 0.65f), vehicle.position.y, centerZ + leftZ * sideDist + cosY * (profile.halfLength + 0.65f)),
            Vec3(centerX - leftX * sideDist + sinY * (profile.halfLength + 0.65f), vehicle.position.y, centerZ - leftZ * sideDist + cosY * (profile.halfLength + 0.65f)),
            Vec3(centerX + leftX * sideDist - sinY * (profile.halfLength + 0.65f), vehicle.position.y, centerZ + leftZ * sideDist - cosY * (profile.halfLength + 0.65f)),
            Vec3(centerX - leftX * sideDist - sinY * (profile.halfLength + 0.65f), vehicle.position.y, centerZ - leftZ * sideDist - cosY * (profile.halfLength + 0.65f))
        )

        for (cand in candidates) {
            val resolved = world.findNearestSafePosition(cand, radius = 0.45f)
            val dx = resolved.x - cand.x
            val dz = resolved.z - cand.z
            if (sqrt(dx * dx + dz * dz) < 0.75f &&
                !world.terrain.isDeepWaterBlocked(resolved.x, resolved.z, resolved.y) &&
                isClearOfAllVehicles(resolved)
            ) {
                return resolved
            }
        }

        // Guaranteed non-overlapping fallback beside driver side
        val fallbackOrigin = Vec3(
            centerX + leftX * (sideDist + 0.6f),
            vehicle.position.y,
            centerZ + leftZ * (sideDist + 0.6f)
        )
        return world.findNearestSafePosition(fallbackOrigin, radius = 0.65f)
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
