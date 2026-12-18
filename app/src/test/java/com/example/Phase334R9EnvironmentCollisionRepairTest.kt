package com.example

import com.example.game.math.AABB
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.physics.EnvironmentCollisionSpec
import com.example.game.physics.StaticEnvironmentCollisionResult
import com.example.game.physics.VehicleCollisionSpecs
import com.example.game.physics.VehicleEnvironmentCollisionSolver
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleControlCommand
import com.example.game.vehicle.VehicleDamageSystem
import com.example.game.vehicle.VehicleEngineState
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleOccupancyState
import com.example.game.vehicle.VehiclePhysicsSystem
import com.example.game.vehicle.VehicleSpawnManager
import com.example.game.world.SpatialColliderGrid
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM regression suite for Phase 3.3.4-R9 (Vehicle-to-Environment Collision Repair):
 * 1. Portable environment_collision_specs.json & ENVIRONMENT_COLLISION_SPEC.md parity
 * 2. Complete world solid prop collider audit (bins, hydrants, poles, benches, trees, walls,
 *    flower beds, flagpoles, mileposts, bridge rails/piers, buildings) & zero spawn overlap
 * 3. Exact Realme 12X 5G repro: Motorcycle vs Sunset District trash bin & fire hydrant at 30/45/60 FPS
 * 4. All 8 vehicle categories vs buildings, walls, trees, thin poles, benches, bins at 30/45/60 FPS
 *    (zero penetration, zero tunneling, anti-bounce, oblique wall slide, realistic damage, post-V2V reclamp)
 * 5. All 8 vehicle categories across slopes, elevated bridges, bridge guardrails, curbs & uneven terrain
 * 6. VersionCode 23 / 3.3.4-R9, offline compliance, and R1-R8 + Phase 3.3.5-A preservation
 */
class Phase334R9EnvironmentCollisionRepairTest {

    private fun resolveRootFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        val parent = File("..", relativePath)
        if (parent.exists()) return parent
        return direct
    }

    private fun createDrivenVehicle(
        world: WorldManager,
        physics: VehiclePhysicsSystem,
        category: VehicleCategory,
        x: Float,
        z: Float,
        yawDeg: Float,
        speedMps: Float = 0f,
        id: String = "r9_${category.id}"
    ): VehicleInstance {
        val y = physics.sampleSupportHeight(x, z, 0.5f, category)
        val v = VehicleInstance(
            id = id,
            category = category,
            spawnPosition = Vec3(x, y, z),
            spawnYawDeg = yawDeg,
            spawnDistrictName = world.getDistrictAt(x, z)
        )
        v.isOccupiedByPlayer = true
        v.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
        v.engineState = if (category.hasEngine) VehicleEngineState.RUNNING else VehicleEngineState.HUMAN_POWERED
        v.handbrakeActive = false
        v.forwardSpeedMps = speedMps
        val sY = MathUtil.sinDeg(yawDeg)
        val cY = MathUtil.cosDeg(yawDeg)
        v.velocity = Vec3(sY * speedMps, 0f, cY * speedMps)
        v.snapRenderPoseToPhysics()
        return v
    }

    @Test
    fun portableEnvironmentCollisionSpecSyncedWithJsonAndDoc() {
        val specFile = resolveRootFile("app/src/main/assets/specs/environment_collision_specs.json")
        val docFile = resolveRootFile("ENVIRONMENT_COLLISION_SPEC.md")
        assertTrue("environment_collision_specs.json must exist", specFile.isFile)
        assertTrue("ENVIRONMENT_COLLISION_SPEC.md must exist", docFile.isFile)

        val json = specFile.readText()
        val spec = EnvironmentCollisionSpec.DEFAULT

        assertTrue(json.contains("\"schemaVersion\": ${spec.schemaVersion}"))
        assertTrue(json.contains("\"specId\": \"${spec.specId}\""))
        assertTrue(json.contains("\"revision\": \"${spec.revision}\""))
        assertTrue(json.contains("\"maxDisplacementPerSubStepMeters\": ${spec.maxDisplacementPerSubStepMeters}"))
        assertTrue(json.contains("\"maxSubSteps\": ${spec.maxSubSteps}"))
        assertTrue(json.contains("\"maxSolverIterations\": ${spec.maxSolverIterations}"))
        assertTrue(json.contains("\"lowObstacleBlockMinHeightMeters\": ${spec.lowObstacleBlockMinHeightMeters}"))
        assertTrue(json.contains("\"wallSlideFriction\": ${spec.wallSlideFriction}"))
        assertTrue(json.contains("\"curbMaxStepUpMeters\": ${spec.curbMaxStepUpMeters}"))
        assertTrue(json.contains("\"bridgeRampMaxStepUpMeters\": ${spec.bridgeRampMaxStepUpMeters}"))

        // Verify all 13 solid prop classes & all 9 non-solid exclusions are synced
        assertEquals(13, spec.solidPropClasses.size)
        for (propClass in spec.solidPropClasses) {
            assertTrue("Missing solid prop class ${propClass.id} in JSON", json.contains("\"${propClass.id}\""))
            assertTrue("Prop class ${propClass.id} must be solid", propClass.solid)
        }
        assertEquals(9, spec.nonSolidVisualExclusions.size)
        for (excl in spec.nonSolidVisualExclusions) {
            assertTrue("Missing non-solid exclusion $excl in JSON", json.contains("\"$excl\""))
        }

        // Verify all 8 categories match canonical VehicleCollisionSpecs OBB dimensions 1:1
        assertEquals(8, spec.categories.size)
        for (cat in VehicleCategory.entries) {
            val envProf = spec.profileFor(cat)
            val colProf = VehicleCollisionSpecs.forCategory(cat)
            assertEquals("${cat.name} halfWidth mismatch", colProf.halfWidth, envProf.halfWidth, 1e-4f)
            assertEquals("${cat.name} halfLength mismatch", colProf.halfLength, envProf.halfLength, 1e-4f)
            assertEquals("${cat.name} height mismatch", colProf.height, envProf.height, 1e-4f)
            assertEquals("${cat.name} centerZ mismatch", colProf.centerZ, envProf.centerZ, 1e-4f)
            assertTrue("JSON missing category ${cat.name}", json.contains("\"${cat.name}\""))
        }
    }

    @Test
    fun allWorldSolidPropsRegisteredAndAllSpawnsClear() {
        val world = WorldManager()
        val solidByTag = world.solidColliders.associateBy { it.tag }

        // 1. Verify every repaired & core solid prop class is present in solidColliders AND spatialGrid
        val requiredSolidTags = listOf(
            "sun_prop_1_bin",
            "sun_prop_1_hydrant",
            "sun_prop_2_bin",
            "sun_prop_2_hydrant",
            "ch_flag_1_pole",
            "ch_flag_2_pole",
            "park_bench_0",
            "sun_bus_1_bench",
            "sun_bus_1_back",
            "pg_slide",
            "hosp_canopy_col_l",
            "hosp_canopy_col_r",
            "overlook_scope",
            "park_tree_0_trunk",
            "sun_lamp_e_24.0_pole",
            "tower_meridian_podium",
            "bound_e",
            "house_0_fence",
            "bridge_transit_overpass_rail_w_7",
            "bridge_transit_overpass_rail_e_7",
            "bridge_coastal_marina_rail_n_7",
            "bridge_coastal_marina_rail_s_7",
            "rock_0"
        )
        val scratch = ArrayList<AABB>(64)
        for (tag in requiredSolidTags) {
            val box = solidByTag[tag]
            assertNotNull("Required solid collider '$tag' missing from WorldManager.solidColliders", box)
            val cx = (box!!.minX + box.maxX) * 0.5f
            val cz = (box.minZ + box.maxZ) * 0.5f
            world.spatialGrid.querySolidNearby(cx, cz, 2.0f, scratch)
            assertTrue(
                "Solid collider '$tag' must be indexed in SpatialColliderGrid",
                scratch.any { it.tag == tag }
            )
        }

        // Verify dirt trail mileposts are solid
        val solidTrailPosts = world.solidColliders.count { it.tag.contains("_post_") }
        assertTrue("Expected solid countryside dirt-trail mileposts, found $solidTrailPosts", solidTrailPosts >= 2)

        // 2. Verify ALL parked vehicles spawned by VehicleSpawnManager have ZERO penetration into any solid prop!
        val envSolver = VehicleEnvironmentCollisionSolver()
        val vehicles = VehicleSpawnManager().createDeterministicWorldVehicles(world)
        assertTrue("Expected full deterministic world fleet (>= 35 vehicles)", vehicles.size >= 35)
        for (v in vehicles) {
            val pen = envSolver.maxPenetrationIntoSolidWorld(
                vehicleId = v.id,
                category = v.category,
                x = v.position.x,
                y = v.position.y,
                z = v.position.z,
                yawDeg = v.yawDeg,
                spatialGrid = world.spatialGrid
            )
            assertTrue(
                "Spawned vehicle ${v.id} (${v.category}) overlaps solid world by ${pen}m at ${v.position}",
                pen <= 0.001f
            )
        }

        // 3. Verify Sunset starter motorcycle is near spawn AND clearly separated from sun_prop_1_bin
        val starterMoto = vehicles.first { it.id == "veh_sunset_spawn_moto" }
        val bin = solidByTag.getValue("sun_prop_1_bin")
        val binCx = (bin.minX + bin.maxX) * 0.5f
        val binCz = (bin.minZ + bin.maxZ) * 0.5f
        val distToBin = sqrt(
            (starterMoto.position.x - binCx) * (starterMoto.position.x - binCx) +
                (starterMoto.position.z - binCz) * (starterMoto.position.z - binCz)
        )
        assertTrue("Starter motorcycle must spawn cleanly away from sun_prop_1_bin (dist=$distToBin)", distToBin >= 1.8f)
        assertTrue(
            "Starter motorcycle must remain close to player spawn",
            starterMoto.position.distanceTo(WorldManager.DEFAULT_SPAWN_POS) <= 10f
        )

        // 4. Verify DEFAULT_SPAWN_POS does not overlap any solid collider
        val spawn = WorldManager.DEFAULT_SPAWN_POS
        world.spatialGrid.querySolidNearby(spawn.x, spawn.z, 2.0f, scratch)
        for (box in scratch) {
            if (box.maxY <= spawn.y + 0.34f || box.minY >= spawn.y + 1.8f) continue
            val cx = spawn.x.coerceIn(box.minX, box.maxX)
            val cz = spawn.z.coerceIn(box.minZ, box.maxZ)
            val d = sqrt((spawn.x - cx) * (spawn.x - cx) + (spawn.z - cz) * (spawn.z - cz))
            assertTrue("Player DEFAULT_SPAWN_POS overlaps solid '${box.tag}' (dist=$d)", d >= 0.38f)
        }
    }

    @Test
    fun realme12xReproMotorcycleNeverEntersTrashBinHydrantOrStreetPropsAcross30_45_60Fps() {
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val envSolver = physics.environmentCollisionSolver
        val damageSystem = VehicleDamageSystem()

        val bin = world.solidColliders.first { it.tag == "sun_prop_1_bin" }
        val binCx = (bin.minX + bin.maxX) * 0.5f
        val binCz = (bin.minZ + bin.maxZ) * 0.5f

        val hydrant = world.solidColliders.first { it.tag == "sun_prop_1_hydrant" }
        val hydCx = (hydrant.minX + hydrant.maxX) * 0.5f
        val hydCz = (hydrant.minZ + hydrant.maxZ) * 0.5f

        val fpsList = listOf(30, 45, 60)
        val speedsKmh = listOf(20f, 60f, 150f)

        for (fps in fpsList) {
            val dt = 1f / fps
            for (speedKmh in speedsKmh) {
                val speedMps = speedKmh / 3.6f

                // Approach sun_prop_1_bin head-on from +Z toward -Z (yaw = 180 deg)
                val startZ = binCz + 4.5f
                val moto = createDrivenVehicle(world, physics, VehicleCategory.MOTORCYCLE, binCx, startZ, yawDeg = 180f, speedMps = speedMps)

                var hitDetected = false
                var maxPen = 0f
                var maxImpactSpeed = 0f
                var maxReboundBackSpeed = 0f
                var damageApplied = 0f
                var dmgCooldown = 0f

                val frames = (fps * 1.4f).toInt()
                for (f in 0 until frames) {
                    dmgCooldown = (dmgCooldown - dt).coerceAtLeast(0f)
                    val res = physics.stepVehicle(
                        vehicle = moto,
                        cmd = VehicleControlCommand(throttle = 1.0f),
                        allVehicles = emptyList(),
                        manualTransmission = false,
                        dt = dt
                    )
                    assertFalse("Motorcycle NaN position at $fps FPS / $speedKmh km/h", moto.position.x.isNaN() || moto.position.z.isNaN())
                    if (res.staticImpactSpeedMps > 0.2f) {
                        hitDetected = true
                        maxImpactSpeed = max(maxImpactSpeed, res.staticImpactSpeedMps)
                    }
                    if (res.staticDamageSpeedMps > 2.4f && dmgCooldown <= 0f) {
                        val ev = damageSystem.applyImpact(moto, res.staticDamageSpeedMps)
                        if (ev != null) {
                            damageApplied += ev.damageApplied
                            dmgCooldown = envSolver.spec.staticDamageCooldownSec
                        }
                    }
                    // After hitting bin moving toward -Z, positive vz is backward rebound
                    if (hitDetected && moto.velocity.z > maxReboundBackSpeed) {
                        maxReboundBackSpeed = moto.velocity.z
                    }

                    val pen = envSolver.maxPenetrationIntoSolidWorld(
                        moto.id, moto.category, moto.position.x, moto.position.y, moto.position.z, moto.yawDeg, world.spatialGrid
                    )
                    if (pen > maxPen) maxPen = pen

                    // Anti-tunneling: motorcycle center must NEVER pass through the bin to the -Z side!
                    assertTrue(
                        "Motorcycle tunneled through trash bin at $fps FPS / $speedKmh km/h (z=${moto.position.z}, binCz=$binCz)",
                        moto.position.z > binCz - 0.1f
                    )
                }

                assertTrue("Motorcycle must detect solid collision with sun_prop_1_bin ($fps FPS / $speedKmh km/h)", hitDetected)
                assertTrue(
                    "Motorcycle penetrated trash bin by ${maxPen}m (> 0.02m) at $fps FPS / $speedKmh km/h",
                    maxPen <= envSolver.spec.maxPenetrationToleranceMeters
                )
                assertTrue(
                    "Unrealistic rubbery bounce off trash bin at $fps FPS / $speedKmh km/h (rebound=$maxReboundBackSpeed m/s vs approach=$maxImpactSpeed m/s)",
                    maxReboundBackSpeed <= max(2.2f, maxImpactSpeed * 0.22f)
                )
                if (speedKmh >= 60f) {
                    assertTrue("High-speed crash ($speedKmh km/h) into bin must apply realistic damage (got $damageApplied)", damageApplied > 0f)
                }
            }

            // Also verify fire hydrant blocks motorcycle cleanly at 60 km/h
            val motoHyd = createDrivenVehicle(world, physics, VehicleCategory.MOTORCYCLE, hydCx, hydCz + 4.0f, yawDeg = 180f, speedMps = 60f / 3.6f)
            var hitHyd = false
            for (f in 0 until fps) {
                val res = physics.stepVehicle(motoHyd, VehicleControlCommand(throttle = 1.0f), emptyList(), false, dt)
                if (res.staticImpactSpeedMps > 1f) hitHyd = true
                val pen = envSolver.maxPenetrationIntoSolidWorld(
                    motoHyd.id, motoHyd.category, motoHyd.position.x, motoHyd.position.y, motoHyd.position.z, motoHyd.yawDeg, world.spatialGrid
                )
                assertTrue("Motorcycle penetrated fire hydrant by ${pen}m at $fps FPS", pen <= envSolver.spec.maxPenetrationToleranceMeters)
                assertTrue("Motorcycle tunneled through fire hydrant at $fps FPS", motoHyd.position.z > hydCz - 0.1f)
            }
            assertTrue("Motorcycle must collide solidly with sun_prop_1_hydrant at $fps FPS", hitHyd)
        }

        // Gentle low-speed parking touch (< 4.2 m/s) causes zero damage
        val gentleMoto = createDrivenVehicle(world, physics, VehicleCategory.MOTORCYCLE, binCx, binCz + 1.9f, yawDeg = 180f, speedMps = 2.0f)
        for (f in 0 until 45) {
            val res = physics.stepVehicle(gentleMoto, VehicleControlCommand(throttle = 0f), emptyList(), false, 1f / 60f)
            if (res.staticDamageSpeedMps > 0f) {
                damageSystem.applyImpact(gentleMoto, res.staticDamageSpeedMps)
            }
        }
        assertEquals("Gentle low-speed touch (< 4.2 m/s) must deal zero damage", 100f, gentleMoto.health, 1e-3f)
    }

    @Test
    fun allEightVehicleCategoriesPreventPenetrationTunnelingAndBouncingAgainstAllPropTypesAt30_45_60Fps() {
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val envSolver = physics.environmentCollisionSolver
        val damageSystem = VehicleDamageSystem()

        // Synthetic isolated obstacle arena using exact real-world prop sizes so every obstacle can be hit cleanly head-on & obliquely
        val testObstacles = listOf(
            AABB(-12f, 0f, 18f, 12f, 16f, 30f, "test_building"),           // Building
            AABB(-12f, 0f, 18f, 12f, 2.4f, 18.6f, "test_wall"),            // Solid wall / fence
            AABB(-0.28f, 0f, 18f, 0.28f, 3.0f, 18.56f, "test_tree_trunk"), // Tree trunk
            AABB(-0.15f, 0f, 18f, 0.15f, 6.2f, 18.30f, "test_thin_pole"),  // 0.30m streetlight pole (tunneling stress test!)
            AABB(-1.1f, 0f, 18f, 1.1f, 0.52f, 18.70f, "test_bench"),       // 0.52m bench
            AABB(-0.23f, 0f, 18f, 0.23f, 0.96f, 18.46f, "test_trash_bin")  // 0.46m trash bin
        )

        val fpsList = listOf(30, 45, 60)

        for (cat in VehicleCategory.entries) {
            val highSpeedMps = (cat.maxSpeedMps * 0.88f).coerceAtLeast(8f)
            for (obs in testObstacles) {
                val localGrid = SpatialColliderGrid(listOf(obs), emptyList())
                val localPhysics = VehiclePhysicsSystem(world.terrain, localGrid)
                val obsFrontZ = obs.minZ
                val obsCenterZ = (obs.minZ + obs.maxZ) * 0.5f

                for (fps in fpsList) {
                    val dt = 1f / fps
                    // Spawn clear in front of obstacle heading +Z at high speed
                    val startZ = obsFrontZ - cat.halfLength - 3.5f
                    val v = createDrivenVehicle(world, localPhysics, cat, 0f, startZ, yawDeg = 0f, speedMps = highSpeedMps)

                    var collided = false
                    var maxPen = 0f
                    var maxRebound = 0f
                    var maxApproach = 0f
                    var dmgTotal = 0f
                    var dmgCd = 0f

                    for (f in 0 until (fps * 0.9f).toInt()) {
                        dmgCd = (dmgCd - dt).coerceAtLeast(0f)
                        val res = localPhysics.stepVehicle(v, VehicleControlCommand(throttle = 1.0f), emptyList(), false, dt)
                        assertFalse("NaN detected for ${cat.id} vs ${obs.tag}", v.position.x.isNaN() || v.position.z.isNaN() || v.yawDeg.isNaN())

                        if (res.staticImpactSpeedMps > 0.5f) {
                            collided = true
                            maxApproach = max(maxApproach, res.staticImpactSpeedMps)
                        }
                        if (res.staticDamageSpeedMps > 2.4f && dmgCd <= 0f) {
                            val ev = damageSystem.applyImpact(v, res.staticDamageSpeedMps)
                            if (ev != null) {
                                dmgTotal += ev.damageApplied
                                dmgCd = envSolver.spec.staticDamageCooldownSec
                            }
                        }
                        if (collided && -v.velocity.z > maxRebound) {
                            maxRebound = -v.velocity.z
                        }

                        val pen = envSolver.maxPenetrationIntoSolidWorld(
                            v.id, cat, v.position.x, v.position.y, v.position.z, v.yawDeg, localGrid
                        )
                        if (pen > maxPen) maxPen = pen

                        // Anti-tunneling guarantee: vehicle center must NEVER cross past the obstacle!
                        assertTrue(
                            "${cat.id} tunneled past ${obs.tag} at $fps FPS (z=${v.position.z}, obsCenterZ=$obsCenterZ)",
                            v.position.z < obsCenterZ + 0.1f
                        )
                    }

                    assertTrue("${cat.id} must collide with ${obs.tag} at $fps FPS", collided)
                    assertTrue(
                        "${cat.id} penetrated ${obs.tag} by ${maxPen}m (> 0.02m) at $fps FPS",
                        maxPen <= envSolver.spec.maxPenetrationToleranceMeters
                    )
                    assertTrue(
                        "${cat.id} bounced excessively off ${obs.tag} at $fps FPS (rebound=$maxRebound vs approach=$maxApproach)",
                        maxRebound <= max(2.2f, maxApproach * 0.22f)
                    )
                    if (highSpeedMps > 10f) {
                        assertTrue("${cat.id} high-speed crash into ${obs.tag} must apply damage (got $dmgTotal)", dmgTotal > 0f)
                    }
                }
            }

            // Oblique wall-scraping test: approach wall at 22 deg -> vehicle slides smoothly along wall instead of sticking or penetrating
            val sideWall = AABB(3.0f, 0f, -40f, 4.0f, 4.0f, 80f, "oblique_wall")
            val wallGrid = SpatialColliderGrid(listOf(sideWall), emptyList())
            val wallPhysics = VehiclePhysicsSystem(world.terrain, wallGrid)
            val glider = createDrivenVehicle(world, wallPhysics, cat, 0.4f, 0f, yawDeg = 22f, speedMps = minOf(14f, cat.maxSpeedMps * 0.65f))
            val startZ = glider.position.z
            for (f in 0 until 60) {
                wallPhysics.stepVehicle(glider, VehicleControlCommand(throttle = 0.6f), emptyList(), false, 1f / 60f)
                val pen = envSolver.maxPenetrationIntoSolidWorld(
                    glider.id, cat, glider.position.x, glider.position.y, glider.position.z, glider.yawDeg, wallGrid
                )
                assertTrue("${cat.id} penetrated oblique wall by ${pen}m", pen <= envSolver.spec.maxPenetrationToleranceMeters)
                assertTrue("${cat.id} passed through oblique wall (x=${glider.position.x})", glider.position.x < sideWall.minX)
            }
            assertTrue(
                "${cat.id} should slide smoothly forward along oblique wall (deltaZ=${glider.position.z - startZ})",
                glider.position.z - startZ > 3.5f
            )
        }

        // Post-V2V static re-clamp test: ramming a parked car right beside a concrete wall must NEVER push it into the wall!
        val wall = AABB(4.0f, 0f, -20f, 6.0f, 5.0f, 20f, "reclamp_wall")
        val reclampGrid = SpatialColliderGrid(listOf(wall), emptyList())
        val reclampPhysics = VehiclePhysicsSystem(world.terrain, reclampGrid)
        val parkedNearWall = createDrivenVehicle(world, reclampPhysics, VehicleCategory.COMPACT_HATCHBACK, 2.85f, 0f, yawDeg = 0f, speedMps = 0f, id = "near_wall")
        val rammer = createDrivenVehicle(world, reclampPhysics, VehicleCategory.PICKUP_TRUCK, -2.5f, 0f, yawDeg = 90f, speedMps = 18f, id = "rammer")
        val pair = listOf(rammer, parkedNearWall)
        for (f in 0 until 45) {
            reclampPhysics.stepVehicle(rammer, VehicleControlCommand(throttle = 0.8f), pair, false, 1f / 60f)
            reclampPhysics.stepVehicle(parkedNearWall, VehicleControlCommand(handbrake = true), pair, false, 1f / 60f)
            for (veh in pair) {
                val pen = envSolver.maxPenetrationIntoSolidWorld(
                    veh.id, veh.category, veh.position.x, veh.position.y, veh.position.z, veh.yawDeg, reclampGrid
                )
                assertTrue(
                    "V2V collision shoved ${veh.id} into static wall (pen=${pen}m)",
                    pen <= envSolver.spec.maxPenetrationToleranceMeters
                )
            }
        }
    }

    @Test
    fun allEightVehicleCategoriesDriveStablyAcrossSlopesBridgesCurbsAndUnevenTerrainAt30_45_60Fps() {
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val envSolver = physics.environmentCollisionSolver
        val fpsList = listOf(30, 45, 60)

        for (cat in VehicleCategory.entries) {
            for (fps in fpsList) {
                val dt = 1f / fps

                // 1. Curb transition: Sunset asphalt road (X=4.5, Y=0.0) -> sidewalk curb (X=11.0, Y=0.14) -> parking apron (Y=0.16)
                val curbVeh = createDrivenVehicle(world, physics, cat, 3.0f, 30.0f, yawDeg = 90f, speedMps = 5.5f)
                var climbedSidewalk = false
                for (f in 0 until (fps * 2.2f).toInt()) {
                    physics.stepVehicle(curbVeh, VehicleControlCommand(throttle = 0.45f), emptyList(), false, dt)
                    val sY = MathUtil.sinDeg(curbVeh.yawDeg)
                    val cY = MathUtil.cosDeg(curbVeh.yawDeg)
                    val frontSupportY = physics.sampleSupportHeight(
                        curbVeh.position.x + sY * cat.wheelFrontZ,
                        curbVeh.position.z + cY * cat.wheelFrontZ,
                        curbVeh.position.y,
                        cat
                    )
                    val rearSupportY = physics.sampleSupportHeight(
                        curbVeh.position.x + sY * cat.wheelRearZ,
                        curbVeh.position.z + cY * cat.wheelRearZ,
                        curbVeh.position.y,
                        cat
                    )
                    val expectedCenterSupportY = (frontSupportY + rearSupportY) * 0.5f
                    assertTrue(
                        "${cat.id} sank below 4-wheel curb support at $fps FPS (y=${curbVeh.position.y}, expected=$expectedCenterSupportY)",
                        curbVeh.position.y >= expectedCenterSupportY - 0.03f
                    )
                    if (curbVeh.position.x > 12.5f && curbVeh.position.y >= 0.12f) {
                        climbedSidewalk = true
                    }
                    assertTrue("${cat.id} excessive curb pitch (${curbVeh.pitchDeg})", abs(curbVeh.pitchDeg) <= 22f)
                    assertTrue("${cat.id} excessive curb roll (${curbVeh.rollDeg})", abs(curbVeh.rollDeg) <= 36f)
                }
                assertTrue("${cat.id} must smoothly climb 0.14m urban curb at $fps FPS (x=${curbVeh.position.x}, y=${curbVeh.position.y})", climbedSidewalk)

                // 2. Elevated Bridge traversal: Transit Overpass (X=190, Z from -64 -> +56, deckHeight=4.2m)
                val bridgeVeh = createDrivenVehicle(world, physics, cat, 190f, -64f, yawDeg = 0f, speedMps = minOf(12f, cat.maxSpeedMps * 0.7f))
                var maxBridgeY = 0f
                for (f in 0 until (fps * 5.0f).toInt()) {
                    physics.stepVehicle(bridgeVeh, VehicleControlCommand(throttle = 0.75f), emptyList(), false, dt)
                    val sY = MathUtil.sinDeg(bridgeVeh.yawDeg)
                    val cY = MathUtil.cosDeg(bridgeVeh.yawDeg)
                    val frontY = physics.sampleSupportHeight(bridgeVeh.position.x + sY * cat.wheelFrontZ, bridgeVeh.position.z + cY * cat.wheelFrontZ, bridgeVeh.position.y, cat)
                    val rearY = physics.sampleSupportHeight(bridgeVeh.position.x + sY * cat.wheelRearZ, bridgeVeh.position.z + cY * cat.wheelRearZ, bridgeVeh.position.y, cat)
                    val avgBridgeSupport = (frontY + rearY) * 0.5f
                    assertTrue(
                        "${cat.id} sank through bridge deck at $fps FPS (y=${bridgeVeh.position.y}, support=$avgBridgeSupport, z=${bridgeVeh.position.z})",
                        bridgeVeh.position.y >= avgBridgeSupport - 0.05f
                    )
                    if (bridgeVeh.position.y > maxBridgeY) maxBridgeY = bridgeVeh.position.y
                    assertFalse("Bridge NaN for ${cat.id}", bridgeVeh.position.y.isNaN() || bridgeVeh.pitchDeg.isNaN())
                }
                assertTrue(
                    "${cat.id} must climb onto Transit Overpass deck (maxY=$maxBridgeY < 2.2m) at $fps FPS",
                    maxBridgeY >= 2.2f
                )

                // 3. Bridge Guardrail containment: steer toward east rail on Transit Overpass -> must stay inside bridge (X < 199.0)
                val railVeh = createDrivenVehicle(world, physics, cat, 194f, -12f, yawDeg = 20f, speedMps = minOf(10f, cat.maxSpeedMps * 0.6f))
                railVeh.position = Vec3(194f, 4.2f, -12f)
                railVeh.snapRenderPoseToPhysics()
                for (f in 0 until (fps * 1.2f).toInt()) {
                    physics.stepVehicle(railVeh, VehicleControlCommand(throttle = 0.55f), emptyList(), false, dt)
                    assertTrue(
                        "${cat.id} drove through bridge east guardrail at $fps FPS (x=${railVeh.position.x})",
                        railVeh.position.x < 198.8f
                    )
                    val pen = envSolver.maxPenetrationIntoSolidWorld(
                        railVeh.id, cat, railVeh.position.x, railVeh.position.y, railVeh.position.z, railVeh.yawDeg, world.spatialGrid
                    )
                    assertTrue("${cat.id} penetrated bridge guardrail by ${pen}m at $fps FPS", pen <= envSolver.spec.maxPenetrationToleranceMeters)
                }

                // 4. Countryside rolling slopes & uneven terrain (Pinecrest Hills along X=-190, Z=-130 -> -185)
                val slopeVeh = createDrivenVehicle(world, physics, cat, -190f, -130f, yawDeg = 180f, speedMps = minOf(9f, cat.maxSpeedMps * 0.6f))
                var minTerrainY = Float.MAX_VALUE
                var maxTerrainY = -Float.MAX_VALUE
                for (f in 0 until (fps * 3.0f).toInt()) {
                    physics.stepVehicle(slopeVeh, VehicleControlCommand(throttle = 0.70f), emptyList(), false, dt)
                    val baseY = world.terrain.sampleBaseTerrainHeight(slopeVeh.position.x, slopeVeh.position.z)
                    assertTrue(
                        "${cat.id} sank below countryside slope at $fps FPS (y=${slopeVeh.position.y}, terrain=$baseY)",
                        slopeVeh.position.y >= baseY - 0.04f
                    )
                    if (slopeVeh.position.y < minTerrainY) minTerrainY = slopeVeh.position.y
                    if (slopeVeh.position.y > maxTerrainY) maxTerrainY = slopeVeh.position.y
                    assertTrue("${cat.id} excessive slope pitch (${slopeVeh.pitchDeg})", abs(slopeVeh.pitchDeg) <= 28f)
                    assertTrue("${cat.id} excessive slope roll (${slopeVeh.rollDeg})", abs(slopeVeh.rollDeg) <= 38f)
                }
                assertTrue(
                    "${cat.id} must traverse rolling countryside elevation change at $fps FPS (span=${maxTerrainY - minTerrainY}m)",
                    maxTerrainY - minTerrainY >= 0.35f
                )
            }
        }
    }

    @Test
    fun buildRevision23OfflineComplianceAndPreservationOfR1ToR8And335A() {
        // 1. Build version & offline manifest compliance
        assertTrue(BuildConfig.VERSION_CODE >= 23)
        assertTrue(BuildConfig.VERSION_NAME.startsWith("3.3."))
        assertTrue(BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3."))

        val manifest = resolveRootFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse("App must remain strictly offline (no INTERNET permission)", manifest.contains("android.permission.INTERNET"))

        // 2. Preserved specs & 11-repo integration tracker (all 10 portable cross-platform specs)
        assertTrue(resolveRootFile("REPOSITORY_INTEGRATION_TRACKER.md").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/vehicle_collision_specs.json").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/motorcycle_physics_spec.json").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/vehicle_impact_specs.json").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/pedestrian_collision_specs.json").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/vehicle_health_recovery_specs.json").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/character_footstep_audio_specs.json").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/performance_stability_specs.json").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/npc_voice_dialogue_specs.json").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/vehicle_stability_specs.json").isFile)
        assertTrue(resolveRootFile("app/src/main/assets/specs/environment_collision_specs.json").isFile)

        // 3. Vehicle recovery near sun_prop_1_bin places motorcycle strictly clear of the bin
        val world = WorldManager()
        val damageSystem = VehicleDamageSystem()
        val envSolver = VehicleEnvironmentCollisionSolver()
        val bin = world.solidColliders.first { it.tag == "sun_prop_1_bin" }
        val binCx = (bin.minX + bin.maxX) * 0.5f
        val binCz = (bin.minZ + bin.maxZ) * 0.5f

        val trappedMoto = VehicleInstance(
            id = "test_recover_moto",
            category = VehicleCategory.MOTORCYCLE,
            spawnPosition = Vec3(binCx, 0.14f, binCz),
            spawnYawDeg = 205f,
            spawnDistrictName = "Sunset District"
        )
        trappedMoto.isOccupiedByPlayer = true
        trappedMoto.health = 0f
        damageSystem.synchronizeVehicleState(trappedMoto)

        val rec = damageSystem.recoverVehicleDetailed(trappedMoto, world)
        assertTrue("Recovery must restart seated motorcycle engine", rec.engineRestarted)
        val penAfter = envSolver.maxPenetrationIntoSolidWorld(
            trappedMoto.id, trappedMoto.category, trappedMoto.position.x, trappedMoto.position.y, trappedMoto.position.z, trappedMoto.yawDeg, world.spatialGrid
        )
        assertTrue("Recovered motorcycle must have zero penetration into solid props (pen=${penAfter}m)", penAfter <= 0.001f)
    }
}
