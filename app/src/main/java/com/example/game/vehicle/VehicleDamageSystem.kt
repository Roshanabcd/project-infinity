package com.example.game.vehicle

import com.example.game.math.Vec3
import com.example.game.world.WorldManager
import kotlin.math.abs

data class VehicleImpactEvent(
    val impactSpeedMps: Float,
    val damageApplied: Float,
    val newTier: VehicleDamageTier,
    val engineJustFailed: Boolean
)

/**
 * Manages vehicle health, impact damage scaling, damage tiers, performance degradation,
 * smoke emission intensity, and safe vehicle recovery for stuck or overturned vehicles.
 */
class VehicleDamageSystem {
    companion object {
        const val MIN_DAMAGE_IMPACT_MPS = 4.2f // Gentle low-speed bumps cause zero damage
        const val MAX_SINGLE_IMPACT_DAMAGE = 38f
        const val ENGINE_FAILURE_HEALTH = 10f
    }

    fun applyImpact(vehicle: VehicleInstance, impactSpeedMps: Float): VehicleImpactEvent? {
        val speed = abs(impactSpeedMps)
        if (speed < MIN_DAMAGE_IMPACT_MPS) return null

        // Heavier vehicles absorb slightly more impact per m/s; light bikes take slightly less structure damage
        val massFactor = when (vehicle.category.driveType) {
            VehicleDriveType.BICYCLE -> 0.55f
            VehicleDriveType.MOTORCYCLE -> 0.85f
            VehicleDriveType.FOUR_WHEEL -> (1600f / vehicle.category.massKg).coerceIn(0.68f, 1.15f)
        }
        val rawDamage = ((speed - MIN_DAMAGE_IMPACT_MPS) * 2.65f * massFactor)
            .coerceIn(1.5f, MAX_SINGLE_IMPACT_DAMAGE)

        val wasDisabled = vehicle.damageTier == VehicleDamageTier.ENGINE_DISABLED
        vehicle.health = (vehicle.health - rawDamage).coerceIn(0f, 100f)
        vehicle.damageTier = resolveTier(vehicle.health, vehicle.category.hasEngine)
        vehicle.hasBeenModifiedByPlayer = true

        val justFailed = !wasDisabled && vehicle.damageTier == VehicleDamageTier.ENGINE_DISABLED
        if (justFailed) {
            vehicle.engineRunning = false
        }

        return VehicleImpactEvent(
            impactSpeedMps = speed,
            damageApplied = rawDamage,
            newTier = vehicle.damageTier,
            engineJustFailed = justFailed
        )
    }

    fun resolveTier(health: Float, hasEngine: Boolean): VehicleDamageTier = when {
        health <= ENGINE_FAILURE_HEALTH && hasEngine -> VehicleDamageTier.ENGINE_DISABLED
        health < 35f -> VehicleDamageTier.SEVERE
        health < 65f -> VehicleDamageTier.MODERATE
        health < 88f -> VehicleDamageTier.LIGHT
        else -> VehicleDamageTier.PRISTINE
    }

    fun repairVehicle(vehicle: VehicleInstance) {
        vehicle.health = 100f
        vehicle.damageTier = VehicleDamageTier.PRISTINE
        if (vehicle.isOccupiedByPlayer && vehicle.category.hasEngine) {
            vehicle.engineRunning = true
        }
    }

    /**
     * Safely uprights and relocates a stuck, overturned, or water-trapped vehicle onto
     * the nearest unobstructed flat road/ground surface without extreme physics impulses.
     */
    fun recoverVehicle(vehicle: VehicleInstance, world: WorldManager): Vec3 {
        val radius = maxOf(vehicle.category.halfWidth, vehicle.category.halfLength) + 0.6f
        val safe = world.findNearestSafePosition(vehicle.position, radius = radius)
        vehicle.position = Vec3(safe.x, safe.y + 0.08f, safe.z)
        vehicle.velocity = Vec3.ZERO
        vehicle.forwardSpeedMps = 0f
        vehicle.lateralSpeedMps = 0f
        vehicle.yawRateDegPerSec = 0f
        vehicle.pitchDeg = 0f
        vehicle.rollDeg = 0f
        vehicle.leanDeg = 0f
        // If engine was disabled during a crash, grant emergency limp-mode repair to 35% so player isn't stranded
        if (vehicle.health < 35f) {
            vehicle.health = 35f
            vehicle.damageTier = resolveTier(vehicle.health, vehicle.category.hasEngine)
            if (vehicle.isOccupiedByPlayer && vehicle.category.hasEngine) {
                vehicle.engineRunning = true
            }
        }
        return vehicle.position
    }
}
