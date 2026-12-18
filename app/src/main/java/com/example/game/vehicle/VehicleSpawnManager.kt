package com.example.game.vehicle

import com.example.game.math.AABB
import com.example.game.math.Vec3
import com.example.game.physics.VehicleEnvironmentCollisionSolver
import com.example.game.world.WorldManager
import kotlin.math.abs

/**
 * Deterministic offline Vehicle Spawn Manager placing 38 parked vehicles across all 8 districts:
 * - Guaranteed drivable sports car, motorcycle, and bicycle right near Sunset initial spawn
 * - Residential driveways, public & commercial parking lots, Apex Auto Dealership apron,
 *   Infinity Fuel Station bays, Harbor Industrial loading docks, Civic Center plaza,
 *   Coastal Waterfront boardwalk parking, Pinecrest Hills village, and East Transit Hub.
 *
 * Every spawn location is strictly validated against solid colliders, deep water, and
 * inter-vehicle overlap, and snapped cleanly onto exact terrain/sidewalk elevation.
 */
class VehicleSpawnManager {
    private data class SpawnSpec(
        val id: String,
        val category: VehicleCategory,
        val x: Float,
        val z: Float,
        val yawDeg: Float,
        val paint: VehiclePaintColor? = null
    )

    fun createDeterministicWorldVehicles(world: WorldManager): List<VehicleInstance> {
        val specs = listOf(
            // === 1. SUNSET DISTRICT (Near initial player spawn at (10.4, 18) + Sunset Parking & Park) ===
            SpawnSpec("veh_sunset_spawn_gt", VehicleCategory.SPORTS_CAR, 5.2f, 16.5f, 180f, VehiclePaintColor.CRIMSON_RED),
            SpawnSpec("veh_sunset_spawn_moto", VehicleCategory.MOTORCYCLE, 15.2f, 14.8f, 180f, VehiclePaintColor.SOLAR_YELLOW),
            SpawnSpec("veh_sunset_spawn_bike", VehicleCategory.BICYCLE, 14.5f, 21.5f, 180f, VehiclePaintColor.TEAL_MINT),
            SpawnSpec("veh_sunset_market_suv", VehicleCategory.SUV, 38f, 44f, 0f, VehiclePaintColor.FOREST_EMERALD),
            SpawnSpec("veh_sunset_market_hatch", VehicleCategory.COMPACT_HATCHBACK, 45f, 44f, 0f, VehiclePaintColor.COBALT_BLUE),
            SpawnSpec("veh_sunset_market_van", VehicleCategory.DELIVERY_VAN, 52f, 44f, 180f, VehiclePaintColor.PEARL_WHITE),
            SpawnSpec("veh_sunset_res_sedan", VehicleCategory.LUXURY_SEDAN, -26f, 22f, 90f, VehiclePaintColor.MIDNIGHT_NAVY),
            SpawnSpec("veh_sunset_park_bike", VehicleCategory.BICYCLE, -24f, -14f, 90f, VehiclePaintColor.CRIMSON_RED),

            // === 2. APEX AUTO DEALERSHIP & INFINITY FUEL STATION (East Transit Hub) ===
            SpawnSpec("veh_dealer_gt_1", VehicleCategory.SPORTS_CAR, 118f, 25f, 180f, VehiclePaintColor.SOLAR_YELLOW),
            SpawnSpec("veh_dealer_sedan_2", VehicleCategory.LUXURY_SEDAN, 128f, 25f, 180f, VehiclePaintColor.OBSIDIAN_BLACK),
            SpawnSpec("veh_dealer_suv_3", VehicleCategory.SUV, 138f, 25f, 180f, VehiclePaintColor.TITANIUM_SILVER),
            SpawnSpec("veh_dealer_pickup_4", VehicleCategory.PICKUP_TRUCK, 148f, 25f, 180f, VehiclePaintColor.SUNSET_COPPER),
            SpawnSpec("veh_dealer_moto_5", VehicleCategory.MOTORCYCLE, 156f, 25f, 200f, VehiclePaintColor.CRIMSON_RED),
            SpawnSpec("veh_fuel_pickup", VehicleCategory.PICKUP_TRUCK, 116f, -34f, 90f, VehiclePaintColor.COBALT_BLUE),
            SpawnSpec("veh_fuel_hatch", VehicleCategory.COMPACT_HATCHBACK, 148f, -34f, 270f, VehiclePaintColor.PEARL_WHITE),
            SpawnSpec("veh_transit_bus_van", VehicleCategory.DELIVERY_VAN, 232f, 34f, 0f, VehiclePaintColor.TITANIUM_SILVER),
            SpawnSpec("veh_transit_commute_sedan", VehicleCategory.LUXURY_SEDAN, 246f, 34f, 0f, VehiclePaintColor.MIDNIGHT_NAVY),
            SpawnSpec("veh_transit_commute_hatch", VehicleCategory.COMPACT_HATCHBACK, 260f, 34f, 180f, VehiclePaintColor.TEAL_MINT),

            // === 3. DOWNTOWN FINANCIAL DISTRICT (North) ===
            SpawnSpec("veh_dt_exec_sedan_1", VehicleCategory.LUXURY_SEDAN, -12f, -162f, 0f, VehiclePaintColor.OBSIDIAN_BLACK),
            SpawnSpec("veh_dt_exec_gt_2", VehicleCategory.SPORTS_CAR, 12f, -162f, 180f, VehiclePaintColor.TITANIUM_SILVER),
            SpawnSpec("veh_dt_plaza_suv", VehicleCategory.SUV, -42f, -186f, 90f, VehiclePaintColor.MIDNIGHT_NAVY),
            SpawnSpec("veh_dt_courier_moto", VehicleCategory.MOTORCYCLE, 44f, -186f, 270f, VehiclePaintColor.COBALT_BLUE),
            SpawnSpec("veh_dt_van", VehicleCategory.DELIVERY_VAN, 48f, -240f, 180f, VehiclePaintColor.PEARL_WHITE),

            // === 4. RESIDENTIAL HEIGHTS & OAKWOOD VILLAGE (West) ===
            SpawnSpec("veh_res_driveway_hatch", VehicleCategory.COMPACT_HATCHBACK, -148f, -34f, 90f, VehiclePaintColor.SUNSET_COPPER),
            SpawnSpec("veh_res_driveway_suv", VehicleCategory.SUV, -148f, 32f, 90f, VehiclePaintColor.PEARL_WHITE),
            SpawnSpec("veh_res_driveway_sedan", VehicleCategory.LUXURY_SEDAN, -218f, -34f, 270f, VehiclePaintColor.FOREST_EMERALD),
            SpawnSpec("veh_res_driveway_pickup", VehicleCategory.PICKUP_TRUCK, -218f, 44f, 270f, VehiclePaintColor.CRIMSON_RED),
            SpawnSpec("veh_res_park_bike", VehicleCategory.BICYCLE, -182f, 66f, 0f, VehiclePaintColor.SOLAR_YELLOW),

            // === 5. HARBOR INDUSTRIAL DISTRICT (Southeast) ===
            SpawnSpec("veh_ind_van_1", VehicleCategory.DELIVERY_VAN, 146f, 148f, 90f, VehiclePaintColor.PEARL_WHITE),
            SpawnSpec("veh_ind_pickup_1", VehicleCategory.PICKUP_TRUCK, 158f, 168f, 0f, VehiclePaintColor.SOLAR_YELLOW),
            SpawnSpec("veh_ind_van_2", VehicleCategory.DELIVERY_VAN, 224f, 162f, 180f, VehiclePaintColor.TITANIUM_SILVER),
            SpawnSpec("veh_ind_pickup_2", VehicleCategory.PICKUP_TRUCK, 228f, 232f, 270f, VehiclePaintColor.SUNSET_COPPER),

            // === 6. COASTAL WATERFRONT & BOARDWALK (South) ===
            SpawnSpec("veh_coast_gt", VehicleCategory.SPORTS_CAR, -56f, 142f, 90f, VehiclePaintColor.TEAL_MINT),
            SpawnSpec("veh_coast_moto", VehicleCategory.MOTORCYCLE, -36f, 142f, 90f, VehiclePaintColor.PEARL_WHITE),
            SpawnSpec("veh_coast_bike", VehicleCategory.BICYCLE, -12f, 144f, 180f, VehiclePaintColor.COBALT_BLUE),

            // === 7. GOVERNMENT & CIVIC CENTER (Northeast) ===
            SpawnSpec("veh_civic_sedan", VehicleCategory.LUXURY_SEDAN, 156f, -158f, 90f, VehiclePaintColor.OBSIDIAN_BLACK),
            SpawnSpec("veh_civic_suv", VehicleCategory.SUV, 238f, -148f, 270f, VehiclePaintColor.PEARL_WHITE),

            // === 8. PINECREST HILLS COUNTRYSIDE (Northwest) ===
            SpawnSpec("veh_hills_pickup", VehicleCategory.PICKUP_TRUCK, -172f, -168f, 225f, VehiclePaintColor.FOREST_EMERALD),
            SpawnSpec("veh_hills_suv", VehicleCategory.SUV, -206f, -184f, 135f, VehiclePaintColor.SUNSET_COPPER),
            SpawnSpec("veh_hills_bike", VehicleCategory.BICYCLE, -222f, -224f, 45f, VehiclePaintColor.CRIMSON_RED)
        )

        val placed = ArrayList<VehicleInstance>(specs.size)
        val envSolver = VehicleEnvironmentCollisionSolver()

        for (s in specs) {
            val safe = findSafeVehicleSpawn(world, s.id, s.x, s.z, s.yawDeg, s.category, placed, envSolver)
            val district = world.getDistrictAt(safe.x, safe.z)
            val appearance = VehicleAppearance(paintColor = s.paint ?: s.category.defaultPaint)
            placed.add(
                VehicleInstance(
                    id = s.id,
                    category = s.category,
                    spawnPosition = safe,
                    spawnYawDeg = s.yawDeg,
                    spawnDistrictName = district,
                    appearance = appearance
                )
            )
        }
        return placed
    }

    private fun findSafeVehicleSpawn(
        world: WorldManager,
        vehicleId: String,
        targetX: Float,
        targetZ: Float,
        yawDeg: Float,
        category: VehicleCategory,
        existing: List<VehicleInstance>,
        envSolver: VehicleEnvironmentCollisionSolver
    ): Vec3 {
        val radius = maxOf(category.halfWidth, category.halfLength) * 0.96f
        val baseCandidate = Vec3(targetX, 0f, targetZ)
        if (isVehicleSpotClear(world, vehicleId, targetX, targetZ, yawDeg, category, radius, existing, envSolver)) {
            return Vec3(targetX, sampleExactGroundY(world, targetX, targetZ), targetZ)
        }
        // Fallback: spiral outward in 2.5m rings via exact OBB-vs-AABB + vehicle spacing check
        for (ring in 1..16) {
            val dist = ring * 2.5f
            for (k in 0 until 12) {
                val a = (2.0 * Math.PI * k / 12.0).toFloat()
                val tx = (targetX + kotlin.math.cos(a) * dist).coerceIn(-WorldManager.WORLD_HALF_EXTENT + 4f, WorldManager.WORLD_HALF_EXTENT - 4f)
                val tz = (targetZ + kotlin.math.sin(a) * dist).coerceIn(-WorldManager.WORLD_HALF_EXTENT + 4f, WorldManager.WORLD_HALF_EXTENT - 4f)
                if (isVehicleSpotClear(world, vehicleId, tx, tz, yawDeg, category, radius, existing, envSolver)) {
                    return Vec3(tx, sampleExactGroundY(world, tx, tz), tz)
                }
            }
        }
        val fallback = world.findNearestSafePosition(baseCandidate, radius)
        return Vec3(fallback.x, sampleExactGroundY(world, fallback.x, fallback.z), fallback.z)
    }

    private fun isVehicleSpotClear(
        world: WorldManager,
        vehicleId: String,
        x: Float,
        z: Float,
        yawDeg: Float,
        category: VehicleCategory,
        radius: Float,
        existing: List<VehicleInstance>,
        envSolver: VehicleEnvironmentCollisionSolver
    ): Boolean {
        val y = sampleExactGroundY(world, x, z)
        if (world.terrain.isDeepWaterBlocked(x, z, y)) return false
        val pen = envSolver.maxPenetrationIntoSolidWorld(
            vehicleId = vehicleId,
            category = category,
            x = x,
            y = y,
            z = z,
            yawDeg = yawDeg,
            spatialGrid = world.spatialGrid,
            extraPaddingMeters = 0.20f
        )
        if (pen > 0f) return false
        for (i in existing.indices) {
            val other = existing[i]
            val dx = x - other.position.x
            val dz = z - other.position.z
            val minGap = radius + maxOf(other.category.halfWidth, other.category.halfLength) + 1.0f
            if (dx * dx + dz * dz < minGap * minGap) return false
        }
        return true
    }

    private fun sampleExactGroundY(world: WorldManager, x: Float, z: Float): Float {
        var y = world.terrain.sampleGroundHeight(x, z, 2f)
        val walkables = world.spatialGrid.queryWalkableAt(x, z)
        for (i in walkables.indices) {
            val w = walkables[i]
            if (x in w.minX..w.maxX && z in w.minZ..w.maxZ && w.maxY > y && w.maxY < 6f) {
                y = w.maxY
            }
        }
        return abs(y).let { if (it < 0.001f) 0f else y }
    }
}
