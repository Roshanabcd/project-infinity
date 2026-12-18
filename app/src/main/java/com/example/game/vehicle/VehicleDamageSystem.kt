package com.example.game.vehicle

import com.example.game.math.Vec3
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.VehicleCollisionSpecs
import com.example.game.physics.VehicleEnvironmentCollisionSolver
import com.example.game.world.WorldManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class VehicleImpactEvent(
    val impactSpeedMps: Float,
    val damageApplied: Float,
    val newTier: VehicleDamageTier,
    val engineJustFailed: Boolean
)

enum class EngineIgnitionOutcome {
    STARTED,
    STOPPED,
    FAILED_DISABLED,
    NOT_APPLICABLE_BICYCLE
}

data class VehicleRecoveryResult(
    val position: Vec3,
    val wasEngineDisabled: Boolean,
    val engineRestarted: Boolean,
    val healthBefore: Float,
    val healthAfter: Float
)

/**
 * Authoritative vehicle health, engine failure, ignition synchronization, full repair,
 * and collision-safe roadside recovery manager across all 8 vehicle categories (Phase 3.3.4-R5).
 *
 * Backed 1:1 by engine-independent `app/src/main/assets/specs/vehicle_health_recovery_specs.json`.
 */
class VehicleDamageSystem(
    val spec: VehicleHealthRecoverySpec = VehicleHealthRecoverySpec.DEFAULT
) {
    companion object {
        const val MIN_DAMAGE_IMPACT_MPS = 4.2f // Gentle low-speed bumps cause zero damage
        const val MAX_SINGLE_IMPACT_DAMAGE = 38f
        const val ENGINE_FAILURE_HEALTH = VehicleHealthRecoverySpec.DEFAULT_ENGINE_FAILURE_HEALTH
    }

    private val selfObbScratch = OrientedBoxCollider()
    private val otherObbScratch = OrientedBoxCollider()
    private val envCollisionSolver = VehicleEnvironmentCollisionSolver()

    /**
     * Enforces single-source-of-truth synchronization between [VehicleInstance.health],
     * [VehicleInstance.damageTier], [VehicleInstance.engineState], [VehicleInstance.engineRpm],
     * and [VehicleInstance.occupancyState]. Prevents contradictory states across all 8 categories.
     */
    fun synchronizeVehicleState(vehicle: VehicleInstance): VehicleEngineState {
        vehicle.health = vehicle.health.coerceIn(spec.minHealth, spec.maxHealth)
        vehicle.damageTier = resolveTier(vehicle.health, vehicle.category)

        if (!vehicle.category.hasEngine) {
            vehicle.engineState = VehicleEngineState.HUMAN_POWERED
            if (vehicle.occupancyState == VehicleOccupancyState.DISABLED_DAMAGED) {
                vehicle.occupancyState = if (vehicle.isOccupiedByPlayer) {
                    VehicleOccupancyState.PLAYER_CONTROLLED
                } else {
                    VehicleOccupancyState.PARKED
                }
            }
            return vehicle.engineState
        }

        val failed = vehicle.damageTier == VehicleDamageTier.ENGINE_DISABLED
        if (failed) {
            vehicle.engineState = VehicleEngineState.DISABLED
            vehicle.engineRpm = 0f
            vehicle.smoothedThrottle = 0f
            vehicle.throttleInput = 0f
            if (!vehicle.isOccupiedByPlayer && !vehicle.isTrafficVehicle) {
                vehicle.occupancyState = VehicleOccupancyState.DISABLED_DAMAGED
            }
        } else {
            if (vehicle.engineState == VehicleEngineState.DISABLED ||
                vehicle.engineState == VehicleEngineState.HUMAN_POWERED
            ) {
                vehicle.engineState = if (vehicle.isOccupiedByPlayer) {
                    VehicleEngineState.RUNNING
                } else {
                    VehicleEngineState.OFF
                }
            }
            if (vehicle.engineState == VehicleEngineState.OFF) {
                vehicle.smoothedThrottle = 0f
                vehicle.throttleInput = 0f
            }
            if (vehicle.occupancyState == VehicleOccupancyState.DISABLED_DAMAGED) {
                vehicle.occupancyState = if (vehicle.isOccupiedByPlayer) {
                    VehicleOccupancyState.PLAYER_CONTROLLED
                } else {
                    VehicleOccupancyState.PARKED
                }
            }
        }
        return vehicle.engineState
    }

    /**
     * Attempts to start a motorized vehicle's engine. Strictly refuses to start when disabled.
     */
    fun tryStartEngine(vehicle: VehicleInstance): EngineIgnitionOutcome {
        synchronizeVehicleState(vehicle)
        if (!vehicle.category.hasEngine) return EngineIgnitionOutcome.NOT_APPLICABLE_BICYCLE
        if (vehicle.isEngineDisabled) {
            vehicle.engineState = VehicleEngineState.DISABLED
            vehicle.engineRpm = 0f
            return EngineIgnitionOutcome.FAILED_DISABLED
        }
        val profile = VehicleHealthRecoverySpec.profileFor(vehicle.category)
        vehicle.engineState = VehicleEngineState.RUNNING
        if (vehicle.engineRpm < profile.idleRpm) {
            vehicle.engineRpm = profile.idleRpm
        }
        return EngineIgnitionOutcome.STARTED
    }

    /**
     * Cleanly shuts off a running engine without clearing a DISABLED condition.
     */
    fun stopEngine(vehicle: VehicleInstance): EngineIgnitionOutcome {
        synchronizeVehicleState(vehicle)
        if (!vehicle.category.hasEngine) return EngineIgnitionOutcome.NOT_APPLICABLE_BICYCLE
        if (vehicle.isEngineDisabled) {
            vehicle.engineState = VehicleEngineState.DISABLED
            vehicle.engineRpm = 0f
            return EngineIgnitionOutcome.FAILED_DISABLED
        }
        vehicle.engineState = VehicleEngineState.OFF
        vehicle.smoothedThrottle = 0f
        vehicle.throttleInput = 0f
        return EngineIgnitionOutcome.STOPPED
    }

    /**
     * Toggles ignition between RUNNING and OFF for operational motorized vehicles, or reports
     * FAILED_DISABLED when health is at or below the category failure threshold.
     */
    fun toggleIgnition(vehicle: VehicleInstance): EngineIgnitionOutcome {
        synchronizeVehicleState(vehicle)
        if (!vehicle.category.hasEngine) return EngineIgnitionOutcome.NOT_APPLICABLE_BICYCLE
        if (vehicle.isEngineDisabled) return EngineIgnitionOutcome.FAILED_DISABLED
        return if (vehicle.engineState == VehicleEngineState.RUNNING) {
            stopEngine(vehicle)
        } else {
            tryStartEngine(vehicle)
        }
    }

    fun applyImpact(vehicle: VehicleInstance, impactSpeedMps: Float): VehicleImpactEvent? {
        val speed = abs(impactSpeedMps)
        if (speed < spec.minDamageImpactSpeedMps) return null

        val profile = VehicleHealthRecoverySpec.profileFor(vehicle.category)
        val rawDamage = ((speed - spec.minDamageImpactSpeedMps) * spec.staticDamagePerMps * profile.staticDamageMassFactor)
            .coerceIn(spec.minAppliedStaticDamage, spec.maxSingleStaticImpactDamage)

        return applyDamageAmount(vehicle, rawDamage, speed)
    }

    /**
     * Applies direction-, mass-ratio-, and structural-toughness-weighted damage for a
     * vehicle-to-vehicle impact (Phase 3.3.4-R3) matching `vehicle_impact_specs.json`.
     */
    fun applyVehicleCollisionImpact(
        vehicle: VehicleInstance,
        normalClosingSpeedMps: Float,
        otherMassKg: Float,
        direction: com.example.game.physics.VehicleImpactDirection,
        spec: com.example.game.physics.VehicleImpactSpec = com.example.game.physics.VehicleImpactSpec.DEFAULT
    ): VehicleImpactEvent? {
        val damage = spec.computeVehicleCollisionDamage(
            selfCategory = vehicle.category,
            otherMassKg = otherMassKg,
            normalClosingSpeedMps = normalClosingSpeedMps,
            direction = direction
        )
        if (damage <= 0f) return null

        return applyDamageAmount(vehicle, damage, abs(normalClosingSpeedMps))
    }

    private fun applyDamageAmount(
        vehicle: VehicleInstance,
        damage: Float,
        impactSpeedMps: Float
    ): VehicleImpactEvent {
        val wasDisabled = vehicle.isEngineDisabled
        vehicle.health = (vehicle.health - damage).coerceIn(spec.minHealth, spec.maxHealth)
        if (!vehicle.isTrafficVehicle) {
            vehicle.hasBeenModifiedByPlayer = true
        }
        synchronizeVehicleState(vehicle)

        val justFailed = !wasDisabled && vehicle.isEngineDisabled
        if (justFailed) {
            vehicle.engineState = VehicleEngineState.DISABLED
            vehicle.engineRpm = 0f
            vehicle.smoothedThrottle = 0f
            vehicle.throttleInput = 0f
            vehicle.hazardsOn = true
        }

        return VehicleImpactEvent(
            impactSpeedMps = impactSpeedMps,
            damageApplied = damage,
            newTier = vehicle.damageTier,
            engineJustFailed = justFailed
        )
    }

    fun resolveTier(health: Float, category: VehicleCategory): VehicleDamageTier =
        spec.resolveDamageTier(health, category)

    fun resolveTier(health: Float, hasEngine: Boolean): VehicleDamageTier =
        spec.resolveDamageTier(health, hasEngine)

    /**
     * Full mechanical restoration (Garage repair): restores 100% health, PRISTINE tier,
     * clears hazards and DISABLED_DAMAGED state, and synchronizes engine state cleanly.
     */
    fun repairVehicle(vehicle: VehicleInstance) {
        vehicle.health = spec.fullGarageRepairHealth
        vehicle.damageTier = VehicleDamageTier.PRISTINE
        vehicle.hazardsOn = false
        vehicle.smoothedThrottle = 0f
        vehicle.smoothedBrake = 0f
        vehicle.throttleInput = 0f
        vehicle.brakeInput = 0f
        vehicle.currentGear = 1
        vehicle.hasBeenModifiedByPlayer = true

        if (vehicle.category.hasEngine) {
            if (vehicle.isOccupiedByPlayer) {
                val profile = VehicleHealthRecoverySpec.profileFor(vehicle.category)
                vehicle.engineState = VehicleEngineState.RUNNING
                vehicle.engineRpm = profile.idleRpm
                vehicle.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
            } else {
                vehicle.engineState = VehicleEngineState.OFF
                vehicle.engineRpm = 0f
                if (!vehicle.isTrafficVehicle) {
                    vehicle.occupancyState = VehicleOccupancyState.PARKED
                }
            }
        } else {
            vehicle.engineState = VehicleEngineState.HUMAN_POWERED
            vehicle.engineRpm = 0f
            if (!vehicle.isOccupiedByPlayer && !vehicle.isTrafficVehicle) {
                vehicle.occupancyState = VehicleOccupancyState.PARKED
            }
        }
    }

    /**
     * Backward-compatible entry point returning the recovered world position.
     */
    fun recoverVehicle(
        vehicle: VehicleInstance,
        world: WorldManager,
        otherVehicles: List<VehicleInstance> = emptyList()
    ): Vec3 = recoverVehicleDetailed(vehicle, world, otherVehicles).position

    /**
     * Safely uprights and relocates a stuck, overturned, water-trapped, or engine-disabled
     * vehicle onto the nearest unobstructed road/ground spot clear of static colliders,
     * deep water, AND other vehicles, restoring operational condition and restarting the engine
     * if the player is seated.
     */
    fun recoverVehicleDetailed(
        vehicle: VehicleInstance,
        world: WorldManager,
        otherVehicles: List<VehicleInstance> = emptyList()
    ): VehicleRecoveryResult {
        val healthBefore = vehicle.health
        val wasDisabled = vehicle.isEngineDisabled

        val safePos = findVehicleSafeRecoveryPosition(vehicle, world, otherVehicles)
        vehicle.position = Vec3(safePos.x, safePos.y + 0.08f, safePos.z)
        vehicle.velocity = Vec3.ZERO
        vehicle.forwardSpeedMps = 0f
        vehicle.lateralSpeedMps = 0f
        vehicle.yawRateDegPerSec = 0f
        vehicle.pitchDeg = 0f
        vehicle.rollDeg = 0f
        vehicle.leanDeg = 0f
        vehicle.leanRateDegPerSec = 0f
        vehicle.steerAngleDeg = 0f
        vehicle.smoothedThrottle = 0f
        vehicle.smoothedBrake = 0f
        vehicle.filteredLongAccelMps2 = 0f
        vehicle.postCollisionStabilizeTimerSec = 0f
        for (i in 0 until 4) vehicle.wheelCompression[i] = 0f
        vehicle.throttleInput = 0f
        vehicle.brakeInput = 0f
        vehicle.currentGear = 1
        vehicle.hazardsOn = false
        vehicle.handbrakeActive = !vehicle.isOccupiedByPlayer
        vehicle.hasBeenModifiedByPlayer = true

        if (vehicle.health < spec.roadsideRecoveryTargetHealth) {
            vehicle.health = spec.roadsideRecoveryTargetHealth
        }
        synchronizeVehicleState(vehicle)

        var engineRestarted = false
        if (vehicle.category.hasEngine && vehicle.isOccupiedByPlayer) {
            val startOutcome = tryStartEngine(vehicle)
            engineRestarted = startOutcome == EngineIgnitionOutcome.STARTED
        } else if (!vehicle.isOccupiedByPlayer && !vehicle.isTrafficVehicle) {
            vehicle.occupancyState = VehicleOccupancyState.PARKED
        }
        vehicle.snapRenderPoseToPhysics()

        return VehicleRecoveryResult(
            position = vehicle.position,
            wasEngineDisabled = wasDisabled,
            engineRestarted = engineRestarted,
            healthBefore = healthBefore,
            healthAfter = vehicle.health
        )
    }

    private fun findVehicleSafeRecoveryPosition(
        vehicle: VehicleInstance,
        world: WorldManager,
        otherVehicles: List<VehicleInstance>
    ): Vec3 {
        val cat = vehicle.category
        val profile = VehicleCollisionSpecs.forCategory(cat)
        val worldRadius = maxOf(profile.halfWidth, profile.halfLength) + 0.60f
        val clearance = spec.recoveryVehicleClearanceMeters

        fun isClearOfOtherVehicles(cand: Vec3): Boolean {
            if (otherVehicles.isEmpty()) return true
            selfObbScratch.setFromVehicle(vehicle.id, cand.x, cand.y, cand.z, vehicle.yawDeg, profile)
            val selfMaxR = kotlin.math.sqrt(
                (selfObbScratch.halfWidth + clearance) * (selfObbScratch.halfWidth + clearance) +
                    (selfObbScratch.halfLength + clearance) * (selfObbScratch.halfLength + clearance)
            )
            for (i in otherVehicles.indices) {
                val other = otherVehicles[i]
                if (other === vehicle || other.id == vehicle.id) continue
                VehicleCollisionSpecs.buildCollider(other, otherObbScratch)
                val dx = selfObbScratch.centerX - otherObbScratch.centerX
                val dz = selfObbScratch.centerZ - otherObbScratch.centerZ
                val otherMaxR = kotlin.math.sqrt(
                    otherObbScratch.halfWidth * otherObbScratch.halfWidth +
                        otherObbScratch.halfLength * otherObbScratch.halfLength
                )
                val minDist = selfMaxR + otherMaxR
                if (dx * dx + dz * dz < minDist * minDist) {
                    return false
                }
            }
            return true
        }

        // Probe concentric rings around the vehicle's current position for a spot clear of static world + water + other vehicles
        for (ringRadius in VehicleHealthRecoverySpec.RECOVERY_SEARCH_RADII_METERS) {
            val angleCount = if (ringRadius <= 0.01f) 1 else 8
            for (a in 0 until angleCount) {
                val rad = (a * 2.0 * PI) / angleCount
                val probe = Vec3(
                    vehicle.position.x + cos(rad).toFloat() * ringRadius,
                    vehicle.position.y,
                    vehicle.position.z + sin(rad).toFloat() * ringRadius
                )
                val safe = world.findNearestSafePosition(probe, radius = worldRadius)
                val clearOfStaticProps = envCollisionSolver.maxPenetrationIntoSolidWorld(
                    vehicleId = vehicle.id,
                    category = cat,
                    x = safe.x,
                    y = safe.y,
                    z = safe.z,
                    yawDeg = vehicle.yawDeg,
                    spatialGrid = world.spatialGrid,
                    extraPaddingMeters = 0.15f
                ) <= 0f
                if (!world.terrain.isDeepWaterBlocked(safe.x, safe.z, safe.y) &&
                    clearOfStaticProps &&
                    isClearOfOtherVehicles(safe)
                ) {
                    return safe
                }
            }
        }

        // Guaranteed fallback to world safe spot
        return world.findNearestSafePosition(vehicle.position, radius = worldRadius)
    }
}
