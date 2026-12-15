package com.example.game.vehicle

/**
 * Authoritative engine / powertrain runtime state shared across all 8 vehicle categories,
 * HUD status readouts, audio playback, physics acceleration gating, and save/load persistence.
 *
 * Mirrors `app/src/main/assets/specs/vehicle_health_recovery_specs.json` (`PHASE-3.3.4-R5`).
 */
enum class VehicleEngineState(val displayLabel: String) {
    OFF("Engine Off"),
    RUNNING("Engine On"),
    DISABLED("Engine Disabled"),
    HUMAN_POWERED("Pedal Drive");

    companion object {
        fun fromName(name: String?): VehicleEngineState? =
            entries.firstOrNull { it.name == name }
    }
}

/**
 * Per-category powertrain durability, RPM range, and static-impact scaling profile
 * synchronized 1:1 with `app/src/main/assets/specs/vehicle_health_recovery_specs.json`.
 */
data class VehicleCategoryHealthProfile(
    val id: String,
    val hasEngine: Boolean,
    val engineFailureHealth: Float,
    val idleRpm: Float,
    val redlineRpm: Float,
    val staticDamageMassFactor: Float
)

/**
 * Engine-independent vehicle health, engine failure, and recovery specification (Phase 3.3.4-R5).
 * Reusable across Android (`InfinityEngine`), Linux (Godot 4), and Windows (Godot 4).
 */
data class VehicleHealthRecoverySpec(
    val schemaVersion: Int = SPEC_SCHEMA_VERSION,
    val specId: String = SPEC_ID,
    val minHealth: Float = 0f,
    val maxHealth: Float = 100f,
    val pristineMinHealth: Float = 88f,
    val lightMinHealth: Float = 65f,
    val moderateMinHealth: Float = 35f,
    val minDamageImpactSpeedMps: Float = 4.2f,
    val staticDamagePerMps: Float = 2.65f,
    val minAppliedStaticDamage: Float = 1.5f,
    val maxSingleStaticImpactDamage: Float = 38f,
    val roadsideRecoveryTargetHealth: Float = 55f,
    val fullGarageRepairHealth: Float = 100f,
    val recoveryVehicleClearanceMeters: Float = 0.85f,
    val disabledAccelFeedbackCooldownSec: Float = 2.4f
) {
    fun resolveDamageTier(health: Float, category: VehicleCategory): VehicleDamageTier {
        val hp = health.coerceIn(minHealth, maxHealth)
        val profile = profileFor(category)
        return when {
            profile.hasEngine && hp <= profile.engineFailureHealth -> VehicleDamageTier.ENGINE_DISABLED
            hp < moderateMinHealth -> VehicleDamageTier.SEVERE
            hp < lightMinHealth -> VehicleDamageTier.MODERATE
            hp < pristineMinHealth -> VehicleDamageTier.LIGHT
            else -> VehicleDamageTier.PRISTINE
        }
    }

    fun resolveDamageTier(health: Float, hasEngine: Boolean): VehicleDamageTier {
        val hp = health.coerceIn(minHealth, maxHealth)
        return when {
            hasEngine && hp <= DEFAULT_ENGINE_FAILURE_HEALTH -> VehicleDamageTier.ENGINE_DISABLED
            hp < moderateMinHealth -> VehicleDamageTier.SEVERE
            hp < lightMinHealth -> VehicleDamageTier.MODERATE
            hp < pristineMinHealth -> VehicleDamageTier.LIGHT
            else -> VehicleDamageTier.PRISTINE
        }
    }

    fun isEngineFailed(health: Float, category: VehicleCategory): Boolean {
        val profile = profileFor(category)
        return profile.hasEngine && health.coerceIn(minHealth, maxHealth) <= profile.engineFailureHealth
    }

    companion object {
        const val SPEC_SCHEMA_VERSION = 1
        const val SPEC_ID = "vehicle_health_recovery_v1"
        const val DEFAULT_ENGINE_FAILURE_HEALTH = 10.0f

        val DEFAULT = VehicleHealthRecoverySpec()

        val RECOVERY_SEARCH_RADII_METERS = floatArrayOf(0f, 2.8f, 5.2f, 8.0f, 11.5f)

        private val categoryProfiles: Map<VehicleCategory, VehicleCategoryHealthProfile> = mapOf(
            VehicleCategory.SPORTS_CAR to VehicleCategoryHealthProfile(
                id = VehicleCategory.SPORTS_CAR.id,
                hasEngine = true,
                engineFailureHealth = 12.0f,
                idleRpm = 920f,
                redlineRpm = 7600f,
                staticDamageMassFactor = 1.04f
            ),
            VehicleCategory.LUXURY_SEDAN to VehicleCategoryHealthProfile(
                id = VehicleCategory.LUXURY_SEDAN.id,
                hasEngine = true,
                engineFailureHealth = 10.0f,
                idleRpm = 780f,
                redlineRpm = 6800f,
                staticDamageMassFactor = 0.91f
            ),
            VehicleCategory.COMPACT_HATCHBACK to VehicleCategoryHealthProfile(
                id = VehicleCategory.COMPACT_HATCHBACK.id,
                hasEngine = true,
                engineFailureHealth = 10.0f,
                idleRpm = 850f,
                redlineRpm = 6600f,
                staticDamageMassFactor = 1.12f
            ),
            VehicleCategory.SUV to VehicleCategoryHealthProfile(
                id = VehicleCategory.SUV.id,
                hasEngine = true,
                engineFailureHealth = 9.0f,
                idleRpm = 760f,
                redlineRpm = 6200f,
                staticDamageMassFactor = 0.78f
            ),
            VehicleCategory.PICKUP_TRUCK to VehicleCategoryHealthProfile(
                id = VehicleCategory.PICKUP_TRUCK.id,
                hasEngine = true,
                engineFailureHealth = 8.0f,
                idleRpm = 700f,
                redlineRpm = 5400f,
                staticDamageMassFactor = 0.72f
            ),
            VehicleCategory.DELIVERY_VAN to VehicleCategoryHealthProfile(
                id = VehicleCategory.DELIVERY_VAN.id,
                hasEngine = true,
                engineFailureHealth = 8.0f,
                idleRpm = 680f,
                redlineRpm = 5000f,
                staticDamageMassFactor = 0.68f
            ),
            VehicleCategory.MOTORCYCLE to VehicleCategoryHealthProfile(
                id = VehicleCategory.MOTORCYCLE.id,
                hasEngine = true,
                engineFailureHealth = 14.0f,
                idleRpm = 1100f,
                redlineRpm = 7400f,
                staticDamageMassFactor = 0.85f
            ),
            VehicleCategory.BICYCLE to VehicleCategoryHealthProfile(
                id = VehicleCategory.BICYCLE.id,
                hasEngine = false,
                engineFailureHealth = 0.0f,
                idleRpm = 0f,
                redlineRpm = 120f,
                staticDamageMassFactor = 0.55f
            )
        )

        fun profileFor(category: VehicleCategory): VehicleCategoryHealthProfile =
            categoryProfiles.getValue(category)

        fun allProfiles(): Collection<VehicleCategoryHealthProfile> = categoryProfiles.values
    }
}
