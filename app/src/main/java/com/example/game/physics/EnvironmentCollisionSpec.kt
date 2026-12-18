package com.example.game.physics

import com.example.game.vehicle.VehicleCategory
import kotlin.math.ceil

/**
 * Per-category vehicle-to-environment collision tuning synchronized 1:1 with
 * `app/src/main/assets/specs/environment_collision_specs.json` (Phase 3.3.4-R9).
 */
data class VehicleEnvironmentCategoryProfile(
    val category: VehicleCategory,
    val halfWidth: Float,
    val halfLength: Float,
    val height: Float,
    val centerZ: Float,
    val curbClimbMaxMeters: Float,
    val staticRestitutionScale: Float,
    val staticYawDeflectionScale: Float
)

/**
 * Canonical solid world prop collision class synchronized with `environment_collision_specs.json`.
 */
data class SolidPropClassSpec(
    val id: String,
    val solid: Boolean,
    val colliderShape: String,
    val minHeightMeters: Float,
    val godotLayer: Int
)

/**
 * Engine-independent vehicle-to-environment collision parameters shared across
 * Android (`InfinityEngine`), Linux (`Godot 4`), and Windows (`Godot 4`).
 *
 * Synchronized 1:1 with `app/src/main/assets/specs/environment_collision_specs.json`
 * and `ENVIRONMENT_COLLISION_SPEC.md`.
 */
data class EnvironmentCollisionSpec(
    val schemaVersion: Int = 1,
    val specId: String = "vehicle_environment_collision_v1",
    val revision: String = "PHASE-3.3.4-R9",

    // Anti-tunneling sub-stepping
    val maxDisplacementPerSubStepMeters: Float = 0.22f,
    val minSubSteps: Int = 1,
    val maxSubSteps: Int = 14,
    val maxFrameDtSeconds: Float = 0.05f,

    // Exact 2D SAT OBB-vs-AABB static solver
    val maxSolverIterations: Int = 4,
    val positionalSlopMeters: Float = 0.004f,
    val separationPaddingMeters: Float = 0.012f,
    val lowObstacleBlockMinHeightMeters: Float = 0.24f,
    val queryMarginMeters: Float = 2.6f,
    val postVehicleCollisionReclampIterations: Int = 2,
    val maxPenetrationToleranceMeters: Float = 0.02f,

    // Inelastic impact & wall-sliding response (anti-bounce)
    val restitutionLowSpeed: Float = 0.04f,
    val restitutionMidSpeed: Float = 0.08f,
    val restitutionHighSpeed: Float = 0.12f,
    val restitutionLowSpeedThresholdMps: Float = 5.0f,
    val restitutionHighSpeedThresholdMps: Float = 15.0f,
    val wallSlideFriction: Float = 0.24f,
    val minYawDeflectionSpeedMps: Float = 1.6f,
    val maxStaticYawImpulseDegPerSec: Float = 48.0f,
    val postStaticCollisionStabilizeSec: Float = 0.65f,
    val glancingDamageMinWeight: Float = 0.35f,
    val minImpactAudioSpeedMps: Float = 2.4f,
    val staticDamageCooldownSec: Float = 0.25f,

    // Terrain, slope, bridge & curb traversal
    val curbMaxStepUpMeters: Float = 0.24f,
    val bridgeRampMaxStepUpMeters: Float = 0.42f,
    val bridgeDeckFollowMarginMeters: Float = 0.35f,
    val maxWheelGroundPenetrationMeters: Float = 0.0f,
    val maxCornerHeightDeltaMeters: Float = 0.32f,
    val deepWaterStopDamping: Float = 0.18f,

    val solidPropClasses: List<SolidPropClassSpec> = DEFAULT_SOLID_PROP_CLASSES,
    val nonSolidVisualExclusions: List<String> = DEFAULT_NON_SOLID_EXCLUSIONS,
    val categories: Map<VehicleCategory, VehicleEnvironmentCategoryProfile> = DEFAULT_CATEGORIES
) {
    /**
     * Computes the anti-tunneling physics sub-step count so displacement per sub-step never exceeds
     * [maxDisplacementPerSubStepMeters] (0.22 m < narrowest 0.28 m-0.30 m poles & 0.46 m bins).
     */
    fun computeSubSteps(speedMps: Float, frameDt: Float): Int {
        val travel = kotlin.math.abs(speedMps) * frameDt.coerceIn(0f, maxFrameDtSeconds)
        val raw = ceil((travel / maxDisplacementPerSubStepMeters.coerceAtLeast(0.05f)).toDouble()).toInt()
        return raw.coerceIn(minSubSteps, maxSubSteps)
    }

    /**
     * Speed-adaptive inelastic restitution preventing rubbery wall/prop bouncing across all speeds.
     */
    fun restitutionForNormalSpeed(normalApproachSpeedMps: Float, category: VehicleCategory): Float {
        val s = kotlin.math.abs(normalApproachSpeedMps)
        val base = when {
            s <= restitutionLowSpeedThresholdMps -> restitutionLowSpeed
            s >= restitutionHighSpeedThresholdMps -> restitutionHighSpeed
            else -> {
                val t = (s - restitutionLowSpeedThresholdMps) /
                    (restitutionHighSpeedThresholdMps - restitutionLowSpeedThresholdMps).coerceAtLeast(0.1f)
                restitutionLowSpeed + (restitutionMidSpeed - restitutionLowSpeed) * (t * 2f).coerceAtMost(1f) +
                    (restitutionHighSpeed - restitutionMidSpeed) * ((t - 0.5f) * 2f).coerceAtLeast(0f)
            }
        }
        val scale = profileFor(category).staticRestitutionScale
        return (base * scale).coerceIn(0.01f, 0.16f)
    }

    /**
     * Computes direction-weighted effective static impact speed for damage calculation:
     * glancing wall scrapes are attenuated while head-on crashes register full normal speed.
     */
    fun effectiveDamageSpeed(normalApproachSpeedMps: Float, totalPlanarSpeedMps: Float): Float {
        val vn = kotlin.math.abs(normalApproachSpeedMps)
        if (vn <= 0.01f) return 0f
        val alignment = (vn / totalPlanarSpeedMps.coerceAtLeast(vn)).coerceIn(0f, 1f)
        val weight = glancingDamageMinWeight + (1f - glancingDamageMinWeight) * alignment
        return vn * weight
    }

    fun profileFor(category: VehicleCategory): VehicleEnvironmentCategoryProfile =
        categories.getValue(category)

    companion object {
        val DEFAULT_SOLID_PROP_CLASSES: List<SolidPropClassSpec> = listOf(
            SolidPropClassSpec("building_structure", true, "aabb", 2.5f, 1),
            SolidPropClassSpec("perimeter_wall_fence", true, "aabb", 0.95f, 1),
            SolidPropClassSpec("tree_trunk", true, "cylinder_aabb_trunk_only", 2.0f, 1),
            SolidPropClassSpec("streetlight_pole", true, "cylinder_aabb", 5.0f, 1),
            SolidPropClassSpec("traffic_light_post", true, "cylinder_aabb", 4.5f, 1),
            SolidPropClassSpec("flagpole", true, "cylinder_aabb", 6.0f, 1),
            SolidPropClassSpec("trail_milepost", true, "aabb", 1.0f, 1),
            SolidPropClassSpec("street_bench", true, "aabb", 0.45f, 1),
            SolidPropClassSpec("trash_bin", true, "cylinder_aabb", 0.85f, 1),
            SolidPropClassSpec("fire_hydrant", true, "cylinder_aabb", 0.75f, 1),
            SolidPropClassSpec("bus_stop_shelter", true, "aabb", 0.52f, 1),
            SolidPropClassSpec("bridge_guardrail_pier", true, "aabb", 0.95f, 1),
            SolidPropClassSpec("rock_container_prop", true, "aabb", 0.80f, 1)
        )

        val DEFAULT_NON_SOLID_EXCLUSIONS: List<String> = listOf(
            "foliage_canopy",
            "bush_cluster",
            "grass_clump",
            "flower_bed_ornamental",
            "flower_foliage",
            "road_marking",
            "overhead_canopy_awning",
            "overhead_sign_banner",
            "sidewalk_walkable_curb"
        )

        val DEFAULT_CATEGORIES: Map<VehicleCategory, VehicleEnvironmentCategoryProfile> = mapOf(
            VehicleCategory.SPORTS_CAR to VehicleEnvironmentCategoryProfile(
                category = VehicleCategory.SPORTS_CAR,
                halfWidth = 0.99f, halfLength = 2.31f, height = 1.26f, centerZ = 0.023f,
                curbClimbMaxMeters = 0.22f, staticRestitutionScale = 1.0f, staticYawDeflectionScale = 0.95f
            ),
            VehicleCategory.LUXURY_SEDAN to VehicleEnvironmentCategoryProfile(
                category = VehicleCategory.LUXURY_SEDAN,
                halfWidth = 0.97f, halfLength = 2.46f, height = 1.46f, centerZ = 0.032f,
                curbClimbMaxMeters = 0.24f, staticRestitutionScale = 0.95f, staticYawDeflectionScale = 0.88f
            ),
            VehicleCategory.COMPACT_HATCHBACK to VehicleEnvironmentCategoryProfile(
                category = VehicleCategory.COMPACT_HATCHBACK,
                halfWidth = 0.89f, halfLength = 1.95f, height = 1.48f, centerZ = 0.023f,
                curbClimbMaxMeters = 0.24f, staticRestitutionScale = 1.0f, staticYawDeflectionScale = 0.95f
            ),
            VehicleCategory.SUV to VehicleEnvironmentCategoryProfile(
                category = VehicleCategory.SUV,
                halfWidth = 1.04f, halfLength = 2.43f, height = 1.91f, centerZ = 0.022f,
                curbClimbMaxMeters = 0.28f, staticRestitutionScale = 0.88f, staticYawDeflectionScale = 0.78f
            ),
            VehicleCategory.PICKUP_TRUCK to VehicleEnvironmentCategoryProfile(
                category = VehicleCategory.PICKUP_TRUCK,
                halfWidth = 1.06f, halfLength = 2.67f, height = 1.88f, centerZ = 0.022f,
                curbClimbMaxMeters = 0.28f, staticRestitutionScale = 0.85f, staticYawDeflectionScale = 0.75f
            ),
            VehicleCategory.DELIVERY_VAN to VehicleEnvironmentCategoryProfile(
                category = VehicleCategory.DELIVERY_VAN,
                halfWidth = 1.04f, halfLength = 2.64f, height = 2.26f, centerZ = -0.028f,
                curbClimbMaxMeters = 0.25f, staticRestitutionScale = 0.82f, staticYawDeflectionScale = 0.70f
            ),
            VehicleCategory.MOTORCYCLE to VehicleEnvironmentCategoryProfile(
                category = VehicleCategory.MOTORCYCLE,
                halfWidth = 0.42f, halfLength = 1.08f, height = 1.20f, centerZ = 0.0f,
                curbClimbMaxMeters = 0.24f, staticRestitutionScale = 0.80f, staticYawDeflectionScale = 0.65f
            ),
            VehicleCategory.BICYCLE to VehicleEnvironmentCategoryProfile(
                category = VehicleCategory.BICYCLE,
                halfWidth = 0.34f, halfLength = 0.94f, height = 1.06f, centerZ = 0.0f,
                curbClimbMaxMeters = 0.24f, staticRestitutionScale = 0.75f, staticYawDeflectionScale = 0.60f
            )
        )

        val DEFAULT = EnvironmentCollisionSpec()

        fun profileFor(category: VehicleCategory): VehicleEnvironmentCategoryProfile =
            DEFAULT.profileFor(category)
    }
}
