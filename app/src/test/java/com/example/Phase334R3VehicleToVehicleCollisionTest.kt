package com.example

import com.example.game.math.Vec3
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.PhysicsSystem
import com.example.game.physics.VehicleCollisionSpecs
import com.example.game.physics.VehicleImpactDirection
import com.example.game.physics.VehicleImpactSpec
import com.example.game.physics.VehicleToVehicleCollisionSolver
import com.example.game.traffic.TrafficDriverState
import com.example.game.traffic.TrafficLodLevel
import com.example.game.traffic.TrafficManager
import com.example.game.vehicle.MotorcyclePhysicsSpec
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleControlCommand
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleOccupancyState
import com.example.game.vehicle.VehiclePhysicsSystem
import com.example.game.world.SpatialColliderGrid
import com.example.game.world.TerrainSystem
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

/**
 * Phase 3.3.4-R3 Regression Suite: Vehicle-to-Vehicle Collision Repair
 *
 * Verifies:
 * 1. Exact 2D SAT OBB boundaries across all 8 vehicle categories (head-on, rear-end, rotated T-bone)
 *    with zero nose/trunk or side interpenetration.
 * 2. High-speed anti-tunneling protection (210 km/h Sports Car @ 20 FPS dt=0.05s vs 0.68m Bicycle & 0.84m Motorcycle).
 * 3. Mass-dependent momentum transfer & deceleration (Delivery Van 2720 kg vs Hatchback 1140 kg vs Motorcycle 285 kg).
 * 4. Direction-dependent response & damage (HEAD_ON > T_BONE > REAR_END > SIDESWIPE; gentle taps deal zero damage).
 * 5. Low-speed and high-speed collision stability (no rubbery bouncing, zero NaN/infinity, clean settling).
 * 6. Parked fleet chain collisions & autonomous traffic integration (NEAR-LOD physics + kinematic Bezier turns).
 * 7. Portable JSON (`assets/specs/vehicle_impact_specs.json`) and Markdown (`VEHICLE_IMPACT_SPEC.md`) 1:1 parity.
 * 8. Full preservation of Phase 3.3.4-R1, Phase 3.3.4-R2, MeshOptimizer GLBs, offline integrity, and PHASE-3.3.4-R3 revision.
 */
class Phase334R3VehicleToVehicleCollisionTest {

    private fun createFlatPhysics(): VehiclePhysicsSystem {
        val terrain = TerrainSystem()
        val spatialGrid = SpatialColliderGrid(
            solidColliders = emptyList(),
            walkableSurfaces = emptyList()
        )
        return VehiclePhysicsSystem(
            terrain = terrain,
            spatialGrid = spatialGrid,
            worldHalfExtent = WorldManager.WORLD_HALF_EXTENT
        )
    }

    private fun spawnVehicle(
        id: String,
        category: VehicleCategory,
        x: Float,
        z: Float,
        yawDeg: Float = 0f,
        speedMps: Float = 0f,
        playerDriven: Boolean = false
    ): VehicleInstance {
        val v = VehicleInstance(
            id = id,
            category = category,
            spawnPosition = Vec3(x, 0f, z),
            spawnYawDeg = yawDeg,
            spawnDistrictName = "TestTrack"
        )
        val rad = Math.toRadians(yawDeg.toDouble())
        val sinY = kotlin.math.sin(rad).toFloat()
        val cosY = kotlin.math.cos(rad).toFloat()
        v.forwardSpeedMps = speedMps
        v.velocity = Vec3(sinY * speedMps, 0f, cosY * speedMps)
        v.isOccupiedByPlayer = playerDriven
        v.occupancyState = if (playerDriven) VehicleOccupancyState.PLAYER_CONTROLLED else VehicleOccupancyState.PARKED
        v.engineRunning = playerDriven && category.hasEngine
        v.handbrakeActive = !playerDriven
        v.physicsActive = playerDriven
        return v
    }

    private fun resolveAssetFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativePath"),
            File("app/src/main/assets/$relativePath")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Asset file not found: $relativePath")
    }

    private fun resolveRootFile(filename: String): File {
        val candidates = listOf(File(filename), File("../$filename"))
        return candidates.firstOrNull { it.isFile }
            ?: error("Root file not found: $filename")
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun allEightCategoriesEnforceAccurateObbBoundariesWithZeroOverlap() {
        val physics = createFlatPhysics()
        val solver = physics.vehicleCollisionSolver

        for (cat in VehicleCategory.entries) {
            val profile = VehicleCollisionSpecs.forCategory(cat)

            // 1. Nose-to-tail collision: mover drives directly into parked same-category vehicle
            val parkedZ = profile.halfLength * 2f + 1.8f
            val mover = spawnVehicle("mover_${cat.id}", cat, x = 0f, z = 0f, yawDeg = 0f, speedMps = 12f, playerDriven = true)
            val parked = spawnVehicle("parked_${cat.id}", cat, x = 0f, z = parkedZ, yawDeg = 0f, speedMps = 0f, playerDriven = false)
            val fleet = listOf(mover, parked)

            var maxImpact = 0f
            for (step in 0 until 45) {
                val res = physics.stepVehicle(mover, VehicleControlCommand(throttle = 0.25f), fleet, false, 1f / 60f)
                if (res.vehicleImpactSpeedMps > maxImpact) maxImpact = res.vehicleImpactSpeedMps
                if (parked.physicsActive) {
                    physics.stepVehicle(parked, VehicleControlCommand(handbrake = true), fleet, false, 1f / 60f)
                }
                val pen = solver.measurePenetration(mover, parked)
                assertTrue(
                    "${cat.id} nose-to-tail penetration must stay <= 0.02 m (step=$step, pen=$pen)",
                    pen <= 0.02f
                )
            }
            assertTrue("${cat.id} must register a real nose-to-tail impact (maxImpact=$maxImpact)", maxImpact > 4.0f)

            // Verify actual bumper-to-bumper separation (old circle bug allowed > 2.5m overlap on sedans/vans!)
            val expectedMinCenterDist = profile.halfLength * 2f - 0.05f
            val actualCenterDist = abs(parked.position.z - mover.position.z)
            assertTrue(
                "${cat.id} center-to-center distance ($actualCenterDist m) must honor full hull length (>= $expectedMinCenterDist m)",
                actualCenterDist >= expectedMinCenterDist
            )

            // 2. Rotated T-bone collision (parked broadside at 90 deg)
            val broadsideZ = profile.halfLength + profile.halfWidth + 1.6f
            val striker = spawnVehicle("striker_${cat.id}", cat, x = 0f, z = 0f, yawDeg = 0f, speedMps = 11f, playerDriven = true)
            val broadside = spawnVehicle("broadside_${cat.id}", cat, x = 0f, z = broadsideZ, yawDeg = 90f, speedMps = 0f, playerDriven = false)
            val tboneFleet = listOf(striker, broadside)
            var tboneImpact = 0f
            for (step in 0 until 35) {
                val res = physics.stepVehicle(striker, VehicleControlCommand(), tboneFleet, false, 1f / 60f)
                if (res.vehicleImpactSpeedMps > tboneImpact) tboneImpact = res.vehicleImpactSpeedMps
                val pen = solver.measurePenetration(striker, broadside)
                assertTrue("${cat.id} T-bone penetration must stay <= 0.02 m (pen=$pen)", pen <= 0.02f)
            }
            assertTrue("${cat.id} rotated T-bone must trigger impact (tboneImpact=$tboneImpact)", tboneImpact > 3.5f)
        }
    }

    @Test
    fun highSpeedAntiTunnelingPreventsPassingThroughNarrowTwoWheelersAt20Fps() {
        val physics = createFlatPhysics()
        val solver = physics.vehicleCollisionSolver

        for (targetCat in listOf(VehicleCategory.BICYCLE, VehicleCategory.MOTORCYCLE)) {
            val car = spawnVehicle(
                id = "sports_fast_${targetCat.id}",
                category = VehicleCategory.SPORTS_CAR,
                x = 0f,
                z = 0f,
                yawDeg = 0f,
                speedMps = 58.3f, // 210 km/h top speed!
                playerDriven = true
            )
            // Place narrow target sideways across path at z = 4.6 m (width is only 0.68 m for bicycle / 0.84 m for motorcycle)
            val target = spawnVehicle(
                id = "narrow_${targetCat.id}",
                category = targetCat,
                x = 0f,
                z = 4.6f,
                yawDeg = 90f,
                speedMps = 0f,
                playerDriven = false
            )
            val fleet = listOf(car, target)

            // Worst-case 20 FPS frame time (dt = 0.05 s -> 2.92 m per frame, requiring dynamic sub-stepping!)
            assertEquals(
                "210 km/h @ 0.05 s must use 10 anti-tunneling sub-steps",
                10,
                solver.spec.computeSubSteps(58.3f, 0.05f)
            )

            var detectedImpact = 0f
            for (frame in 0 until 6) {
                val res = physics.stepVehicle(car, VehicleControlCommand(throttle = 1f), fleet, false, 0.05f)
                if (res.vehicleImpactSpeedMps > detectedImpact) detectedImpact = res.vehicleImpactSpeedMps
                if (target.physicsActive) {
                    physics.stepVehicle(target, VehicleControlCommand(handbrake = true), fleet, false, 0.05f)
                }
                assertTrue(
                    "High-speed car vs ${targetCat.id} must not remain overlapped (pen=${solver.measurePenetration(car, target)})",
                    solver.measurePenetration(car, target) <= 0.03f
                )
            }

            assertTrue(
                "Sports car at 210 km/h must collide with narrow ${targetCat.id} without tunneling (impact=$detectedImpact)",
                detectedImpact > 20f
            )
            assertTrue(
                "Struck ${targetCat.id} must be pushed forward ahead of sports car (targetZ=${target.position.z}, carZ=${car.position.z})",
                target.position.z > car.position.z
            )
            assertTrue("Struck ${targetCat.id} must take damage (health=${target.health})", target.health < 90f)
        }
    }

    @Test
    fun momentumTransferDecelerationAndDamageScaleRealisticallyWithMass() {
        val solver = VehicleToVehicleCollisionSolver()
        val impactSpeed = 14.0f // ~50.4 km/h

        // Scenario A: Heavy Delivery Van (2720 kg) hits parked Compact Hatchback (1140 kg)
        val van = spawnVehicle("van_a", VehicleCategory.DELIVERY_VAN, 0f, 0f, yawDeg = 0f, speedMps = impactSpeed, playerDriven = true)
        val hatch = spawnVehicle("hatch_a", VehicleCategory.COMPACT_HATCHBACK, 0f, 4.45f, yawDeg = 0f, speedMps = 0f, playerDriven = false)
        assertTrue("Van vs Hatchback must collide", solver.resolvePair(van, hatch, -400f, 400f))

        // Scenario B: Light Motorcycle (285 kg) hits parked Delivery Van (2720 kg) at identical 50.4 km/h
        val moto = spawnVehicle("moto_b", VehicleCategory.MOTORCYCLE, 0f, 0f, yawDeg = 0f, speedMps = impactSpeed, playerDriven = true)
        val parkedVan = spawnVehicle("van_b", VehicleCategory.DELIVERY_VAN, 0f, 3.60f, yawDeg = 0f, speedMps = 0f, playerDriven = false)
        assertTrue("Motorcycle vs Van must collide", solver.resolvePair(moto, parkedVan, -400f, 400f))

        // Heavy Van retains substantial forward momentum while shoving Hatchback hard forward
        assertTrue(
            "Heavy van should retain > 45% of its speed after hitting lighter hatchback (vanFwd=${van.forwardSpeedMps})",
            van.forwardSpeedMps > impactSpeed * 0.45f
        )
        assertTrue(
            "Parked hatchback must be pushed forward strongly by heavy van (hatchFwd=${hatch.forwardSpeedMps})",
            hatch.forwardSpeedMps > 6.5f
        )
        assertTrue(
            "Lighter hatchback must suffer more damage than heavier van (hatchHP=${hatch.health}, vanHP=${van.health})",
            hatch.health < van.health
        )

        // Motorcycle hitting parked 2720 kg Van decelerates drastically while Van barely budges
        assertTrue(
            "Light motorcycle hitting heavy parked van must lose nearly all forward speed (motoFwd=${moto.forwardSpeedMps})",
            moto.forwardSpeedMps < 1.0f
        )
        assertTrue(
            "Heavy parked van struck by motorcycle must barely move (parkedVanFwd=${parkedVan.forwardSpeedMps})",
            parkedVan.forwardSpeedMps < 2.2f
        )
        assertTrue(
            "Light motorcycle must take much more damage than heavy van (motoHP=${moto.health}, vanHP=${parkedVan.health})",
            moto.health < parkedVan.health - 15f
        )
    }

    @Test
    fun collisionDirectionControlsResponseAndDamageAcrossHeadOnTBoneAndSideswipe() {
        val solver = VehicleToVehicleCollisionSolver()

        // 1. Head-on: two Luxury Sedans approaching each other at 10 m/s each (closing speed 20 m/s)
        val headA = spawnVehicle("head_a", VehicleCategory.LUXURY_SEDAN, 0f, 0f, yawDeg = 0f, speedMps = 10f, playerDriven = true)
        val headB = spawnVehicle("head_b", VehicleCategory.LUXURY_SEDAN, 0f, 4.82f, yawDeg = 180f, speedMps = 10f, playerDriven = false)
        val resHead = com.example.game.physics.VehicleCollisionResolution()
        assertTrue(solver.resolvePair(headA, headB, -400f, 400f, out = resHead))
        assertEquals(VehicleImpactDirection.HEAD_ON, resHead.direction)
        assertTrue("Symmetric head-on must produce near-zero spurious yaw spin (${headA.yawRateDegPerSec})", abs(headA.yawRateDegPerSec) < 1.5f)

        // 2. T-bone: Sedan at 14 m/s hitting broadside parked Sedan offset toward rear quarter
        val tStriker = spawnVehicle("t_striker", VehicleCategory.LUXURY_SEDAN, 0f, 0f, yawDeg = 0f, speedMps = 14f, playerDriven = true)
        val tTarget = spawnVehicle("t_target", VehicleCategory.LUXURY_SEDAN, 1.0f, 3.32f, yawDeg = 90f, speedMps = 0f, playerDriven = false)
        val resTBone = com.example.game.physics.VehicleCollisionResolution()
        assertTrue(solver.resolvePair(tStriker, tTarget, -400f, 400f, out = resTBone))
        assertEquals(VehicleImpactDirection.T_BONE, resTBone.direction)
        assertTrue("Off-center T-bone must impart bounded realistic yaw deflection (${tTarget.yawRateDegPerSec})", abs(tTarget.yawRateDegPerSec) in 3f..85f)

        // 3. Glancing Sideswipe: two parallel Sedans moving forward at 18 m/s with gentle 1.8 m/s lateral rub
        val sideA = spawnVehicle("side_a", VehicleCategory.LUXURY_SEDAN, 0f, 0f, yawDeg = 0f, speedMps = 18f, playerDriven = true)
        sideA.velocity = Vec3(1.8f, 0f, 18f)
        sideA.lateralSpeedMps = 1.8f
        val sideB = spawnVehicle("side_b", VehicleCategory.LUXURY_SEDAN, 1.88f, 0.2f, yawDeg = 0f, speedMps = 16f, playerDriven = false)
        val resSide = com.example.game.physics.VehicleCollisionResolution()
        assertTrue(solver.resolvePair(sideA, sideB, -400f, 400f, out = resSide))
        assertEquals(VehicleImpactDirection.SIDESWIPE, resSide.direction)
        assertTrue(
            "Sideswipe must preserve > 85% of forward speed instead of slamming into a brick wall (sideAFwd=${sideA.forwardSpeedMps})",
            sideA.forwardSpeedMps > 15.5f
        )
        assertEquals("Gentle glancing sideswipe (< 3 m/s normal closing) must deal zero damage", 0f, resSide.damageToA, 0.001f)

        // Compare equal-speed damage multiplier ordering: HEAD_ON > T_BONE > REAR_END > SIDESWIPE
        val spec = solver.spec
        val dHead = spec.computeVehicleCollisionDamage(VehicleCategory.LUXURY_SEDAN, 1760f, 12f, VehicleImpactDirection.HEAD_ON)
        val dTBone = spec.computeVehicleCollisionDamage(VehicleCategory.LUXURY_SEDAN, 1760f, 12f, VehicleImpactDirection.T_BONE)
        val dRear = spec.computeVehicleCollisionDamage(VehicleCategory.LUXURY_SEDAN, 1760f, 12f, VehicleImpactDirection.REAR_END)
        val dSide = spec.computeVehicleCollisionDamage(VehicleCategory.LUXURY_SEDAN, 1760f, 12f, VehicleImpactDirection.SIDESWIPE)
        assertTrue("Damage must order HEAD_ON ($dHead) > T_BONE ($dTBone) > REAR_END ($dRear) > SIDESWIPE ($dSide)", dHead > dTBone && dTBone > dRear && dRear > dSide)
    }

    @Test
    fun lowSpeedAndHighSpeedCollisionsRemainStableWithoutUnrealisticBouncing() {
        val physics = createFlatPhysics()
        val solver = physics.vehicleCollisionSolver

        // 1. Low-speed parking tap (2.6 m/s ~ 9.4 km/h): zero damage, near-zero bounce, clean separation
        val tapper = spawnVehicle("tapper", VehicleCategory.SUV, 0f, 0f, yawDeg = 0f, speedMps = 2.6f, playerDriven = true)
        val parkedSuv = spawnVehicle("parked_suv", VehicleCategory.SUV, 0f, 5.10f, yawDeg = 0f, speedMps = 0f, playerDriven = false)
        val lowFleet = listOf(tapper, parkedSuv)
        for (i in 0 until 40) {
            physics.stepVehicle(tapper, VehicleControlCommand(), lowFleet, false, 1f / 60f)
            if (parkedSuv.physicsActive) {
                physics.stepVehicle(parkedSuv, VehicleControlCommand(handbrake = true), lowFleet, false, 1f / 60f)
            }
            assertTrue("No NaN in low-speed collision", tapper.position.x.isFinite() && tapper.forwardSpeedMps.isFinite())
            assertTrue("No rubbery reverse bounce on low-speed tap (${tapper.forwardSpeedMps})", tapper.forwardSpeedMps >= -0.6f)
            assertTrue("Zero overlap on low-speed tap", solver.measurePenetration(tapper, parkedSuv) <= 0.02f)
        }
        assertEquals("Low-speed parking tap (< 3.0 m/s) must cause zero damage to mover", 100f, tapper.health, 0.001f)
        assertEquals("Low-speed parking tap (< 3.0 m/s) must cause zero damage to parked vehicle", 100f, parkedSuv.health, 0.001f)

        // 2. High-speed head-on crash (34 m/s ~ 122 km/h into opposite 20 m/s SUV): strictly inelastic, bounded yaw, finite state
        val fastA = spawnVehicle("fast_a", VehicleCategory.SPORTS_CAR, 0f, 0f, yawDeg = 0f, speedMps = 34f, playerDriven = true)
        val fastB = spawnVehicle("fast_b", VehicleCategory.SUV, 0.25f, 5.50f, yawDeg = 180f, speedMps = 20f, playerDriven = false)
        val highFleet = listOf(fastA, fastB)
        for (i in 0 until 60) {
            physics.stepVehicle(fastA, VehicleControlCommand(), highFleet, false, 1f / 60f)
            physics.stepVehicle(fastB, VehicleControlCommand(handbrake = true), highFleet, false, 1f / 60f)
            assertTrue("All high-speed kinematics must remain finite", fastA.position.z.isFinite() && fastA.velocity.lengthXZ().isFinite())
            assertTrue("Yaw rate must stay strictly capped (${fastA.yawRateDegPerSec})", abs(fastA.yawRateDegPerSec) <= 86f)
            assertTrue("Post-impact speed must never explode (${fastA.velocity.lengthXZ()})", fastA.velocity.lengthXZ() <= 64f)
            assertTrue("No sustained overlap after high-speed crash", solver.measurePenetration(fastA, fastB) <= 0.03f)
        }
        assertTrue("Both vehicles must sustain realistic damage in 122+72 km/h head-on", fastA.health < 75f && fastB.health < 85f)
        // Verify no superball bounce: sports car rebound speed must be far smaller than closing speed (54 m/s)
        assertTrue("No unrealistic rubber rebound (${fastA.velocity.lengthXZ()})", fastA.velocity.lengthXZ() < 22f)
    }

    @Test
    fun parkedChainCollisionAndAutonomousTrafficCollisionsResolveCleanly() {
        val physics = createFlatPhysics()
        val solver = physics.vehicleCollisionSolver

        // 1. Two-car parked chain push: Pickup Truck slams Parked Car A into Parked Car B
        val truck = spawnVehicle("truck_chain", VehicleCategory.PICKUP_TRUCK, 0f, 0f, yawDeg = 0f, speedMps = 18f, playerDriven = true)
        val carA = spawnVehicle("parked_a", VehicleCategory.COMPACT_HATCHBACK, 0f, 5.2f, yawDeg = 0f, speedMps = 0f, playerDriven = false)
        val carB = spawnVehicle("parked_b", VehicleCategory.COMPACT_HATCHBACK, 0f, 9.5f, yawDeg = 0f, speedMps = 0f, playerDriven = false)
        val chainFleet = listOf(truck, carA, carB)

        for (step in 0 until 75) {
            physics.stepVehicle(truck, VehicleControlCommand(), chainFleet, false, 1f / 60f)
            if (carA.physicsActive) physics.stepVehicle(carA, VehicleControlCommand(handbrake = true), chainFleet, false, 1f / 60f)
            if (carB.physicsActive) physics.stepVehicle(carB, VehicleControlCommand(handbrake = true), chainFleet, false, 1f / 60f)
            assertTrue("Truck vs CarA no overlap", solver.measurePenetration(truck, carA) <= 0.03f)
            assertTrue("CarA vs CarB no overlap", solver.measurePenetration(carA, carB) <= 0.03f)
        }
        assertTrue("Chain impact must wake and displace second parked car B (z=${carB.position.z})", carB.position.z > 9.75f)
        assertTrue("First parked car A must sustain damage (hp=${carA.health})", carA.health < 95f)

        // 2. Autonomous Traffic integration (NEAR-LOD physics + kinematic collision & incident recording)
        val world = WorldManager()
        val trafficManager = TrafficManager(world, physics)
        val defaultSettings = com.example.game.settings.GameSettings()
        trafficManager.initializeWorldTraffic(
            playerPos = WorldManager.DEFAULT_SPAWN_POS,
            cameraPos = WorldManager.DEFAULT_SPAWN_POS,
            cameraYawDeg = 0f,
            worldVehicles = emptyList(),
            pedestrians = emptyList(),
            settings = defaultSettings,
            playerAppearance = null,
            restorePersisted = false
        )
        val trafficEntities = trafficManager.activeEntities
        assertTrue("Autonomous traffic must spawn entities", trafficEntities.isNotEmpty())

        val targetTraffic = trafficEntities.first()
        val tv = targetTraffic.vehicle
        targetTraffic.lodLevel = TrafficLodLevel.NEAR
        targetTraffic.inIntersectionTurn = false
        targetTraffic.driverState = TrafficDriverState.CRUISE
        tv.forwardSpeedMps = 8f
        val rad = Math.toRadians(tv.yawDeg.toDouble())
        val fwdX = kotlin.math.sin(rad).toFloat()
        val fwdZ = kotlin.math.cos(rad).toFloat()
        tv.velocity = Vec3(fwdX * 8f, 0f, fwdZ * 8f)

        // Place player SUV directly in front of the oncoming traffic vehicle, driving head-on
        val playerSuv = spawnVehicle(
            id = "player_vs_traffic",
            category = VehicleCategory.SUV,
            x = tv.position.x + fwdX * 6.5f,
            z = tv.position.z + fwdZ * 6.5f,
            yawDeg = (tv.yawDeg + 180f) % 360f,
            speedMps = 12f,
            playerDriven = true
        )
        val combinedFleet = listOf(playerSuv) + trafficManager.activeTrafficVehicles

        for (frame in 0 until 25) {
            physics.stepVehicle(playerSuv, VehicleControlCommand(), combinedFleet, false, 1f / 60f)
            trafficManager.stepSimulation(
                dt = 1f / 60f,
                elapsedWorldSec = frame / 60f,
                playerPos = playerSuv.position,
                playerInVehicle = true,
                playerVehicle = playerSuv,
                cameraPos = playerSuv.position,
                cameraYawDeg = playerSuv.yawDeg,
                worldVehicles = listOf(playerSuv),
                pedestrians = emptyList(),
                settings = defaultSettings,
                adaptiveTrafficMultiplier = 1f,
                playerAppearance = null,
                audioManager = null
            )
            val pen = solver.measurePenetration(playerSuv, tv)
            assertTrue("Player vs autonomous traffic must stay non-overlapping (pen=$pen)", pen <= 0.04f)
        }
        assertTrue("Traffic vehicle must take damage on head-on collision (hp=${tv.health})", tv.health < 98f)
        assertTrue("Traffic incident manager must record collision and activate hazards", tv.hazardsOn || trafficManager.incidentManager.activeIncidents.isNotEmpty())
    }

    @Test
    fun engineIndependentVehicleImpactJsonAndMarkdownSpecMatchCode1To1() {
        val jsonText = resolveAssetFile("specs/vehicle_impact_specs.json").readText()
        val spec = VehicleImpactSpec.DEFAULT

        assertTrue(jsonText.contains("\"schemaVersion\": 1"))
        assertTrue(jsonText.contains("\"specId\": \"vehicle_to_vehicle_impact_v1\""))
        assertTrue(jsonText.contains("\"revision\": \"PHASE-3.3.4-R3\""))
        assertTrue(jsonText.contains("\"maxDisplacementPerSubStepMeters\": 0.30"))
        assertTrue(jsonText.contains("\"maxSubStepsPerFrame\": 10"))
        assertTrue(jsonText.contains("\"lowSpeedRestitution\": 0.04"))
        assertTrue(jsonText.contains("\"highSpeedRestitution\": 0.18"))
        assertTrue(jsonText.contains("\"tangentialFrictionCoeff\": 0.28"))
        assertTrue(jsonText.contains("\"parkedHandbrakeEffectiveMassMult\": 1.35"))
        assertTrue(jsonText.contains("\"maxCollisionYawRateDegPerSec\": 85.0"))
        assertTrue(jsonText.contains("\"minDamageClosingSpeedMps\": 3.0"))

        // Verify all 8 categories match VehicleImpactSpec, VehicleCollisionSpecs, and VehicleCategory masses
        assertEquals(8, VehicleImpactSpec.allProfiles().size)
        for (cat in VehicleCategory.entries) {
            val profile = VehicleImpactSpec.profileFor(cat)
            val col = VehicleCollisionSpecs.forCategory(cat)
            assertEquals(col.halfWidth, profile.halfWidth, 0.0001f)
            assertEquals(col.halfLength, profile.halfLength, 0.0001f)
            assertEquals(col.height, profile.height, 0.0001f)
            assertEquals(col.centerZ, profile.centerZ, 0.0001f)
            assertEquals(cat.massKg, profile.massKg, 0.001f)
            assertTrue("JSON spec must include ${cat.id}", jsonText.contains("\"id\": \"${cat.id}\""))
            assertTrue("JSON spec must match ${cat.id} mass ${cat.massKg}", jsonText.contains("\"massKg\": ${cat.massKg}"))
        }

        // Verify cross-platform markdown spec exists with Android, Linux, and Windows Godot parity docs
        val mdText = resolveRootFile("VEHICLE_IMPACT_SPEC.md").readText()
        assertTrue(mdText.contains("PHASE-3.3.4-R3"))
        assertTrue(mdText.contains("Android"))
        assertTrue(mdText.contains("Linux"))
        assertTrue(mdText.contains("Windows"))
        assertTrue(mdText.contains("Godot"))
    }

    @Test
    fun phase334R1R2MeshOptimizerAndBuildRevisionPreserved() {
        assertTrue(BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3.4"))
        assertTrue(BuildConfig.VERSION_NAME.startsWith("3.3.4"))
        assertTrue(BuildConfig.VERSION_CODE >= 16)

        // Preserve Phase 3.3.4-R1 player-to-vehicle OBB blocking
        val sedanObb = OrientedBoxCollider().apply {
            setFromVehicle("sedan", 0f, 0f, 0f, 0f, VehicleCollisionSpecs.forCategory(VehicleCategory.LUXURY_SEDAN))
        }
        val charPhysics = PhysicsSystem(solidColliders = emptyList(), walkableSurfaces = emptyList())
        val pushed = charPhysics.resolveDynamicBoxOverlapXZ(Vec3(0.4f, 0f, 0f), 0.38f, listOf(sedanObb), 1.78f)
        assertTrue("Phase 3.3.4-R1 player collision must stay intact", abs(pushed.x) >= 0.97f + 0.38f - 0.01f)

        // Preserve Phase 3.3.4-R2 motorcycle acceleration tuning (v(0.95s) << 47 km/h)
        val physics = createFlatPhysics()
        val moto = spawnVehicle("moto_r2", VehicleCategory.MOTORCYCLE, 0f, 0f, yawDeg = 0f, speedMps = 0f, playerDriven = true)
        repeat(57) { // 0.95 s @ 60 Hz
            physics.stepVehicle(moto, VehicleControlCommand(throttle = 1f), listOf(moto), false, 1f / 60f)
        }
        assertTrue(
            "Phase 3.3.4-R2 motorcycle 0.95s speed must remain smooth and <= 26 km/h (actual=${moto.speedKmh})",
            moto.speedKmh in 10f..26f
        )
        assertEquals(285f, MotorcyclePhysicsSpec.DEFAULT.totalMassKg, 0.01f)

        // Preserve Phase 3.3.4-O1 & O2 MeshOptimizer GLBs untouched
        assertEquals(
            "4429f0b57ac2919fce83a3a54e3b136f7bd5a0e02283999e3025383bd09e69fe",
            sha256Hex(resolveAssetFile("models/environment/env_infinity_fountain.glb").readBytes())
        )
        assertEquals(
            "6acf0f163409d9ebf2cace9b205083f6c332636b0a836135207f51f8da04bc29",
            sha256Hex(resolveAssetFile("models/vehicles/vehicle_sports_car.glb").readBytes())
        )

        // Preserve offline-only manifest (zero INTERNET permission)
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .first { it.isFile }
            .readText()
        assertFalse("Offline app must never declare INTERNET permission", manifest.contains("android.permission.INTERNET"))
    }
}
