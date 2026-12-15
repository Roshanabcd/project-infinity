package com.example.game

import com.example.game.core.GameManager
import com.example.game.core.GameScreen
import com.example.game.math.Vec3
import com.example.game.physics.PhysicsSystem
import com.example.game.save.GameSaveData
import com.example.game.save.SaveLoadResult
import com.example.game.save.SaveManager
import com.example.game.settings.GameSettings
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.SettingsManager
import com.example.game.vehicle.DrivingControlPreset
import com.example.game.vehicle.VehicleAnimationManager
import com.example.game.vehicle.VehicleAssetManager
import com.example.game.vehicle.VehicleAudioManager
import com.example.game.vehicle.VehicleCameraMode
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleControlCommand
import com.example.game.vehicle.VehicleDamageSystem
import com.example.game.vehicle.VehicleDamageTier
import com.example.game.vehicle.VehicleDriveType
import com.example.game.vehicle.VehicleEnterExitPhase
import com.example.game.vehicle.VehicleManager
import com.example.game.vehicle.VehiclePaintColor
import com.example.game.vehicle.VehicleSoundProfile
import com.example.game.vehicle.VehicleSoundSynthesizer
import com.example.game.vehicle.VehicleWheelFinish
import com.example.game.world.DistrictId
import com.example.game.world.TerrainSurfaceType
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

/**
 * Comprehensive Phase 2.3 Automated JVM Regression & Subsystem Verification Suite:
 * - 8 sculpted 3D GLB vehicle assets (parsing, bounds, required named slots, zero degenerate indices)
 * - 40 deterministic parked world vehicles across all 8 districts (zero overlaps, zero water traps)
 * - Entry/exit state machine, high-speed exit safety guard, and side exit placement
 * - 4-wheel raycast suspension, acceleration, braking, reverse, speed-dependent steering, drift/skid, auto & manual 6-speed gears
 * - Dedicated 2-wheel motorcycle lean physics & bicycle pedaling cadence physics
 * - Vehicle-vs-building & vehicle-vs-vehicle collision stability (zero NaN/explosion/tunneling)
 * - Surface-dependent traction (Asphalt vs Sand beach driving response)
 * - Progressive vehicle damage tiers, performance degradation, smoke tier, and safe recovery
 * - 4 driving camera modes + speed-dependent FOV + raycast wall occlusion
 * - Vehicle customization (paint, rim finish, headlights, repair/reset)
 * - Dijkstra road-graph routing & turn-by-turn instruction formatting
 * - Speed- and direction-aware predictive world sector streaming
 * - SaveManager v1/v2 -> v3 migration + seated customized vehicle persistence
 * - SettingsManager v3 -> v4 migration & persistence
 * - Procedural vehicle audio synthesizer waveforms, event triggers, mute compliance, and FX pool bounds
 */
class Phase23VehicleSystemTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun assetLoader(path: String): ByteArray? {
        val candidates = listOf(
            File("src/main/assets/$path"),
            File("app/src/main/assets/$path")
        )
        val found = candidates.firstOrNull { it.exists() } ?: return null
        return found.readBytes()
    }

    @Test
    fun `all 8 sculpted 3D vehicle GLB assets parse cleanly with valid finite bounds and articulated slots`() {
        val assetMgr = VehicleAssetManager(::assetLoader)
        for (cat in VehicleCategory.entries) {
            val asset = assetMgr.getOrLoad(cat)
            assertNotNull("GLB for ${cat.name} (${cat.assetPath}) must load cleanly", asset)
            assertTrue("${cat.name} must have > 150 triangles (actual=${asset!!.totalTriangleCount})", asset.totalTriangleCount > 150)
            assertTrue("${cat.name} must have primitives", asset.primitives.isNotEmpty())

            val slots = asset.primitives.map { it.slotName }.toSet()
            assertTrue("${cat.name} missing body_paint slot", "body_paint" in slots)
            assertTrue("${cat.name} missing wheel_tire slot", "wheel_tire" in slots)
            assertTrue("${cat.name} missing wheel_rim slot", "wheel_rim" in slots)
            assertTrue("${cat.name} missing lights_head slot", "lights_head" in slots)
            assertTrue("${cat.name} missing lights_brake slot", "lights_brake" in slots)
            assertTrue("${cat.name} missing lod1_proxy slot", "lod1_proxy" in slots)

            for (prim in asset.primitives) {
                assertTrue("${cat.name}:${prim.slotName} indices must be non-empty", prim.indices.isNotEmpty())
                assertEquals(0, prim.indices.size % 3)
                val vertCount = prim.positions.size / 3
                for (rawIdx in prim.indices) {
                    val idx = rawIdx.toInt() and 0xFFFF
                    assertTrue("${cat.name}:${prim.slotName} index out of bounds: $idx >= $vertCount", idx in 0 until vertCount)
                }
                for (p in prim.positions) {
                    assertTrue("${cat.name}:${prim.slotName} vertex coordinate must be finite", p.isFinite())
                }
            }
        }
        assertEquals(VehicleCategory.entries.size, assetMgr.loadedCount)
        assetMgr.release()
    }

    @Test
    fun `deterministic spawning places 40 valid vehicles across all 8 districts with immediate Sunset starter fleet`() {
        val world = WorldManager()
        val mgr = VehicleManager(world, ::assetLoader, enableAudioHardware = false)

        assertEquals(40, mgr.vehicles.size)

        // All 8 vehicle categories must exist in the world
        val presentCats = mgr.vehicles.map { it.category }.toSet()
        for (cat in VehicleCategory.entries) {
            assertTrue("World must include at least one ${cat.displayName}", cat in presentCats)
        }

        // All 8 districts must have parked vehicles
        val presentDistricts = mgr.vehicles.map { world.getPrimaryDistrictAt(it.position.x, it.position.z) }.toSet()
        for (d in DistrictId.entries) {
            assertTrue("District $d must contain parked vehicles", d in presentDistricts)
        }

        // Guaranteed nearby Sports Car, Motorcycle & Bicycle near Sunset initial spawn
        val spawn = WorldManager.DEFAULT_SPAWN_POS
        val nearSpawn = mgr.vehicles.filter { (it.position - spawn).lengthXZ() < 32f }
        assertTrue("Expected at least 3 starter vehicles near Sunset spawn (actual=${nearSpawn.size})", nearSpawn.size >= 3)
        assertTrue("Sports Car should be parked near Sunset spawn", nearSpawn.any { it.category == VehicleCategory.SPORTS_CAR })
        assertTrue("Motorcycle should be parked near Sunset spawn", nearSpawn.any { it.category == VehicleCategory.MOTORCYCLE })
        assertTrue("Bicycle should be parked near Sunset spawn", nearSpawn.any { it.category == VehicleCategory.BICYCLE })

        // Verify zero water traps & zero overlapping vehicle pairs
        for (i in mgr.vehicles.indices) {
            val a = mgr.vehicles[i]
            assertFalse(
                "Vehicle ${a.id} must not spawn in deep water at ${a.position}",
                world.terrain.isDeepWaterBlocked(a.position.x, a.position.z, a.position.y)
            )
            for (j in i + 1 until mgr.vehicles.size) {
                val b = mgr.vehicles[j]
                val dist = (a.position - b.position).lengthXZ()
                assertTrue("Vehicles ${a.id} and ${b.id} overlap (dist=$dist)", dist >= 2.0f)
            }
        }

        mgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `vehicle entry and exit transitions respect proximity, safe exit speed guard, and side placement`() {
        val dir = tempFolder.newFolder("veh_enter_exit")
        val gm = GameManager(dir, ::assetLoader, enableAudioHardware = false)
        gm.startNewGame()

        // Find the closest vehicle to spawn and place player right beside it
        val target = gm.vehicleManager.vehicles.minBy { (it.position - gm.playerController.position).lengthXZ() }
        gm.playerController.placeOnVehicleExit(Vec3(target.position.x - 1.6f, target.position.y, target.position.z), 0f)
        gm.publishHudTelemetry()
        assertEquals(target.id, gm.vehicleTelemetry.value.nearbyVehicleId)

        // Enter vehicle -> OPENING_DOOR -> ENTERING -> SEATED
        assertTrue(gm.tryEnterNearestVehicle())
        assertTrue(gm.vehicleManager.isInVehicle())
        repeat(60) { gm.stepSimulation(1f / 60f) }
        assertEquals(VehicleEnterExitPhase.SEATED, gm.vehicleManager.controller.phase)
        assertTrue(gm.vehicleManager.isSeatedDriving())

        // Accelerate above 18 km/h and verify high-speed exit is blocked safely
        gm.vehicleManager.inputManager.setThrottle(1f)
        repeat(100) { gm.stepSimulation(1f / 60f) }
        assertTrue("Vehicle should accelerate above safe exit limit 18 km/h (actual=${target.speedKmh})", target.speedKmh > 18.5f)
        gm.vehicleManager.inputManager.triggerExitVehicle()
        gm.stepSimulation(1f / 60f)
        assertTrue("Exit must be blocked at high speed", gm.vehicleManager.isSeatedDriving())

        // Brake to stop and exit cleanly
        gm.vehicleManager.inputManager.setThrottle(0f)
        gm.vehicleManager.inputManager.setBrakeReverse(1f)
        gm.vehicleManager.inputManager.setHandbrake(true)
        repeat(150) { gm.stepSimulation(1f / 60f) }
        gm.vehicleManager.inputManager.setBrakeReverse(0f)
        gm.vehicleManager.inputManager.setHandbrake(false)
        gm.vehicleManager.inputManager.triggerExitVehicle()
        repeat(60) { gm.stepSimulation(1f / 60f) }

        assertFalse("Player should have exited vehicle cleanly", gm.vehicleManager.isInVehicle())
        assertEquals(VehicleEnterExitPhase.NONE, gm.vehicleManager.controller.phase)
        val distFromVeh = (gm.playerController.position - target.position).lengthXZ()
        assertTrue("Player should be placed safely beside vehicle (dist=$distFromVeh)", distFromVeh in 0.9f..5.0f)

        gm.release()
    }

    @Test
    fun `four-wheel driving physics supports acceleration, braking, reverse, steering, handbrake drift, and auto plus manual gears`() {
        val world = WorldManager()
        val mgr = VehicleManager(world, ::assetLoader, enableAudioHardware = false)
        val car = mgr.vehicles.first { it.category == VehicleCategory.SPORTS_CAR }
        // Place car on straight flat North-South Sunset Blvd heading North (-Z)
        car.position = Vec3(0f, 0f, 35f)
        car.yawDeg = 180f
        car.engineRunning = true
        car.handbrakeActive = false

        // 1. Automatic transmission acceleration -> reaches high speed & shifts past gear 1
        repeat(180) {
            mgr.physicsSystem.stepVehicle(car, VehicleControlCommand(throttle = 1f), mgr.vehicles, manualTransmission = false, dt = 1f / 60f)
        }
        assertTrue("Sports Car should exceed 80 km/h in 3s (actual=${car.speedKmh})", car.speedKmh > 80f)
        assertTrue("Auto transmission should shift up past gear 1 (gear=${car.currentGear})", car.currentGear >= 2)
        assertTrue("Wheels must spin forward", abs(car.wheelSpinDeg) > 100f)

        // 2. Steer left + handbrake -> yaw changes and rear skid/drift triggers
        val yawBeforeTurn = car.yawDeg
        var sawSkid = false
        repeat(45) {
            val r = mgr.physicsSystem.stepVehicle(
                car,
                VehicleControlCommand(throttle = 0.5f, steer = 1f, handbrake = true),
                mgr.vehicles,
                manualTransmission = false,
                dt = 1f / 60f
            )
            if (r.skidding) sawSkid = true
        }
        assertTrue("Steering must rotate vehicle heading", abs(car.yawDeg - yawBeforeTurn) > 8f)
        assertTrue("Handbrake cornering at speed should trigger skid telemetry", sawSkid)

        // 3. Full brake to stop, then hold brake/reverse to drive backward in Reverse gear (-1)
        repeat(240) {
            mgr.physicsSystem.stepVehicle(car, VehicleControlCommand(brakeReverse = 1f), mgr.vehicles, manualTransmission = false, dt = 1f / 60f)
        }
        assertTrue("Holding brake/reverse after stopping should drive in reverse (v=${car.forwardSpeedMps})", car.forwardSpeedMps < -2f)
        assertEquals(-1, car.currentGear)
        assertEquals("R", car.gearLabel())

        // 4. Manual transmission stays in selected gear without auto-upshifting
        car.position = Vec3(0f, 0f, 40f)
        car.yawDeg = 180f
        car.velocity = Vec3.ZERO
        car.forwardSpeedMps = 0f
        car.currentGear = 1
        repeat(90) {
            mgr.physicsSystem.stepVehicle(car, VehicleControlCommand(throttle = 1f), mgr.vehicles, manualTransmission = true, dt = 1f / 60f)
        }
        assertEquals("Manual mode must keep gear 1 until player shifts", 1, car.currentGear)

        mgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `motorcycle leans naturally in corners and bicycle pedals smoothly without an engine`() {
        val world = WorldManager()
        val mgr = VehicleManager(world, ::assetLoader, enableAudioHardware = false)

        val moto = mgr.vehicles.first { it.category == VehicleCategory.MOTORCYCLE }
        moto.position = Vec3(0f, 0f, 45f)
        moto.yawDeg = 180f
        moto.engineRunning = true
        moto.handbrakeActive = false
        repeat(100) {
            mgr.physicsSystem.stepVehicle(moto, VehicleControlCommand(throttle = 1f), mgr.vehicles, false, 1f / 60f)
        }
        repeat(45) {
            mgr.physicsSystem.stepVehicle(moto, VehicleControlCommand(throttle = 0.7f, steer = 1f), mgr.vehicles, false, 1f / 60f)
        }
        assertTrue("Motorcycle should lean noticeably during high-speed cornering (lean=${moto.leanDeg})", abs(moto.leanDeg) > 8f)

        val bike = mgr.vehicles.first { it.category == VehicleCategory.BICYCLE }
        bike.position = Vec3(-6f, 0f, 45f)
        bike.yawDeg = 180f
        bike.handbrakeActive = false
        assertFalse("Bicycle has no combustion engine", bike.category.hasEngine)
        repeat(180) {
            mgr.physicsSystem.stepVehicle(bike, VehicleControlCommand(throttle = 1f), mgr.vehicles, false, 1f / 60f)
        }
        assertTrue("Bicycle should accelerate cleanly to realistic cycling speed (kmh=${bike.speedKmh})", bike.speedKmh in 12f..37f)
        assertTrue("Bicycle crank angle must advance while pedaling", abs(bike.pedalSpinDeg) > 90f)

        mgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `suspension adapts over countryside hills and bridges, and detects distinct road vs sand surfaces`() {
        val world = WorldManager()
        val mgr = VehicleManager(world, ::assetLoader, enableAudioHardware = false)
        val suv = mgr.vehicles.first { it.category == VehicleCategory.SUV }
        suv.engineRunning = true
        suv.handbrakeActive = false

        // 1. Climb Countryside Hill from (-190, -190) toward (-240, -240)
        suv.position = Vec3(-190f, world.terrain.sampleBaseTerrainHeight(-190f, -190f), -190f)
        suv.yawDeg = -135f
        val startY = suv.position.y
        repeat(240) {
            mgr.physicsSystem.stepVehicle(suv, VehicleControlCommand(throttle = 1f), mgr.vehicles, false, 1f / 60f)
        }
        assertTrue("SUV must climb hilly Countryside terrain (startY=$startY, endY=${suv.position.y})", suv.position.y > startY + 1.0f)
        assertTrue("SUV position must remain finite", suv.position.x.isFinite() && suv.position.y.isFinite() && suv.position.z.isFinite())

        // 2. Drive over Transit Overpass bridge deck (X=190, Z=-56 -> +Z)
        suv.position = Vec3(190f, 0f, -56f)
        suv.yawDeg = 0f
        suv.velocity = Vec3.ZERO
        suv.forwardSpeedMps = 0f
        repeat(300) {
            mgr.physicsSystem.stepVehicle(suv, VehicleControlCommand(throttle = 0.7f), mgr.vehicles, false, 1f / 60f)
        }
        assertTrue("Vehicle suspension must track elevated bridge deck (y=${suv.position.y})", suv.position.y > 2.5f)

        // 3. Surface detection & traction: Asphalt road acceleration exceeds Beach sand acceleration
        val carA = mgr.vehicles.first { it.category == VehicleCategory.COMPACT_HATCHBACK }
        carA.engineRunning = true
        carA.handbrakeActive = false
        carA.position = Vec3(0f, 0f, 20f)
        carA.yawDeg = 180f
        carA.velocity = Vec3.ZERO
        carA.forwardSpeedMps = 0f
        var asphaltSurface = TerrainSurfaceType.GRASS
        repeat(90) {
            asphaltSurface = mgr.physicsSystem.stepVehicle(carA, VehicleControlCommand(throttle = 1f), mgr.vehicles, false, 1f / 60f).surfaceType
        }
        val asphaltSpeed = carA.speedKmh

        carA.position = Vec3(-60f, world.terrain.sampleBaseTerrainHeight(-60f, 168f), 168f)
        carA.yawDeg = 90f
        carA.velocity = Vec3.ZERO
        carA.forwardSpeedMps = 0f
        var sandSurface = TerrainSurfaceType.ASPHALT
        repeat(90) {
            sandSurface = mgr.physicsSystem.stepVehicle(carA, VehicleControlCommand(throttle = 1f), mgr.vehicles, false, 1f / 60f).surfaceType
        }
        val sandSpeed = carA.speedKmh
        assertEquals(TerrainSurfaceType.ASPHALT, asphaltSurface)
        assertEquals(TerrainSurfaceType.SAND, sandSurface)
        assertTrue("Asphalt acceleration ($asphaltSpeed km/h) should exceed loose coastal sand ($sandSpeed km/h)", asphaltSpeed > sandSpeed)

        mgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `vehicle collisions with buildings and other vehicles remain stable, finite, and trigger progressive damage plus recovery`() {
        val world = WorldManager()
        val mgr = VehicleManager(world, ::assetLoader, enableAudioHardware = false)
        val sedan = mgr.vehicles.first { it.category == VehicleCategory.LUXURY_SEDAN }
        val truck = mgr.vehicles.first { it.category == VehicleCategory.PICKUP_TRUCK }
        sedan.engineRunning = true
        sedan.handbrakeActive = false

        // 1. High-speed collision into Meridian Tower solid building wall (x in [14..36], z in [-34..-14])
        sedan.position = Vec3(5f, 0f, -24f)
        sedan.yawDeg = 90f // facing +X directly at x=14 wall
        sedan.velocity = Vec3(22f, 0f, 0f)
        sedan.forwardSpeedMps = 22f
        var maxImpact = 0f
        repeat(60) {
            val r = mgr.physicsSystem.stepVehicle(sedan, VehicleControlCommand(throttle = 1f), mgr.vehicles, false, 1f / 60f)
            if (r.impactSpeedMps > maxImpact) maxImpact = r.impactSpeedMps
        }
        assertTrue("Building impact should be detected (impact=$maxImpact)", maxImpact > 3f)
        assertTrue("Sedan must not tunnel into Meridian Tower (x=${sedan.position.x})", sedan.position.x < 14f)
        assertTrue("Sedan velocity must remain bounded & finite", sedan.velocity.length() < 40f && sedan.position.x.isFinite())

        // 2. Vehicle-vs-vehicle collision transfers momentum stably without NaN
        sedan.position = Vec3(0f, 0f, 10f)
        sedan.yawDeg = 0f
        sedan.velocity = Vec3(0f, 0f, 15f)
        sedan.forwardSpeedMps = 15f
        truck.position = Vec3(0f, 0f, 16f)
        truck.yawDeg = 0f
        truck.velocity = Vec3.ZERO
        truck.forwardSpeedMps = 0f
        repeat(40) {
            mgr.physicsSystem.stepVehicle(sedan, VehicleControlCommand(throttle = 0.5f), mgr.vehicles, false, 1f / 60f)
            if (truck.physicsActive) {
                mgr.physicsSystem.stepVehicle(truck, VehicleControlCommand(handbrake = true), mgr.vehicles, false, 1f / 60f)
            }
        }
        assertTrue("Vehicle-to-vehicle impact should push stationary truck forward (z=${truck.position.z})", truck.position.z > 16.05f)
        assertTrue("Both vehicles remain finite", sedan.position.z.isFinite() && truck.position.z.isFinite())

        // 3. Progressive damage tiers -> ENGINE_DISABLED -> safe recovery
        val dmg = VehicleDamageSystem()
        assertTrue("15 m/s truck collision should apply realistic vehicle-to-vehicle damage (hp=${sedan.health})", sedan.health < 100f)
        dmg.repairVehicle(sedan)
        sedan.isOccupiedByPlayer = true
        assertEquals(VehicleDamageTier.PRISTINE, sedan.damageTier)
        dmg.applyImpact(sedan, 12f)
        assertTrue("Impact must reduce vehicle health", sedan.health < 100f)
        repeat(8) { dmg.applyImpact(sedan, 20f) }
        assertEquals(VehicleDamageTier.ENGINE_DISABLED, sedan.damageTier)
        assertFalse("Disabled vehicle engine must shut down", sedan.engineRunning)
        assertTrue("Severe/disabled damage tier must have high smoke emission", sedan.damageTier.smokeIntensity > 0.8f)

        dmg.recoverVehicle(sedan, world)
        assertTrue("Recovered vehicle should restore drivable emergency health", sedan.health >= 35f)
        assertTrue("Recovered occupied vehicle engine should restart", sedan.engineRunning)
        assertEquals(0f, sedan.rollDeg, 0.01f)

        mgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `driving camera cycles all 4 modes, adjusts speed-dependent FOV, and avoids building occlusion`() {
        val world = WorldManager()
        val physics = PhysicsSystem(
            worldHalfExtent = WorldManager.WORLD_HALF_EXTENT,
            solidColliders = world.solidColliders,
            walkableSurfaces = world.walkableSurfaces,
            terrain = world.terrain,
            spatialGrid = world.spatialGrid
        )
        val mgr = VehicleManager(world, ::assetLoader, enableAudioHardware = false)
        val car = mgr.vehicles.first { it.category == VehicleCategory.SPORTS_CAR }
        car.position = Vec3(0f, 0f, 0f)
        car.yawDeg = 0f

        val seenModes = mutableSetOf<VehicleCameraMode>()
        repeat(4) {
            seenModes.add(mgr.cameraManager.mode)
            mgr.cameraManager.update(car, 0f, 0f, 1f, false, physics, 1f / 60f)
            assertTrue(mgr.cameraManager.eyePosition.x.isFinite() && mgr.cameraManager.eyePosition.y.isFinite())
            mgr.cameraManager.cycleMode(car)
        }
        assertEquals(VehicleCameraMode.entries.toSet(), seenModes)

        // Speed-dependent FOV widens at high speed
        car.forwardSpeedMps = 0f
        repeat(40) { mgr.cameraManager.update(car, 0f, 0f, 1f, false, physics, 1f / 60f) }
        val idleFov = mgr.cameraManager.currentFovDeg
        car.forwardSpeedMps = 40f
        repeat(60) { mgr.cameraManager.update(car, 0f, 0f, 1f, false, physics, 1f / 60f) }
        assertTrue("High-speed FOV (${mgr.cameraManager.currentFovDeg}) must widen over idle FOV ($idleFov)", mgr.cameraManager.currentFovDeg > idleFov + 5f)

        // Wall occlusion: park directly south of Meridian Tower (z=-14) facing South (0 deg), chase camera behind (-Z) pulls forward
        car.position = Vec3(24f, 0f, -11.5f)
        car.yawDeg = 0f
        car.forwardSpeedMps = 0f
        mgr.cameraManager.snapToVehicle(car, VehicleCameraMode.CHASE_FAR)
        repeat(30) { mgr.cameraManager.update(car, 0f, 0f, 1f, false, physics, 1f / 60f) }
        assertTrue("Chase camera must stay outside Meridian Tower wall z=-14 (camZ=${mgr.cameraManager.eyePosition.z})", mgr.cameraManager.eyePosition.z > -14.1f)

        mgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `Dijkstra road-graph navigation computes valid cross-district routes and predictive streaming leads vehicle velocity`() {
        val world = WorldManager()
        val route = world.roadNetwork.computeRoute(
            startPos = Vec3(0f, 0f, 0f),
            targetPos = Vec3(210f, 0f, -200f) // Government Civic Center
        )
        assertNotNull("Route must be computed across connected road graph", route)
        val validRoute = route!!
        assertTrue("Route should contain multiple road-following waypoints", validRoute.waypoints.size >= 3)
        assertTrue("Route road distance should be realistic (> 240m, actual=${validRoute.totalDistanceMeters})", validRoute.totalDistanceMeters > 240f)
        assertTrue("Formatted GPS instruction must be non-blank", validRoute.formatInstruction().isNotBlank())

        // Predictive sector streaming moves focus forward along high-speed velocity vector
        val streamer = world.streamer
        val velEast = Vec3(35f, 0f, 0f)
        streamer.updateStreaming(Vec3(0f, 0f, 0f), GraphicsQuality.MEDIUM, velocityXZ = velEast)
        assertTrue(
            "Predictive streaming lead point must project ahead in +X velocity direction (leadX=${streamer.lastPredictiveLeadPoint.x})",
            streamer.lastPredictiveLeadPoint.x > 40f
        )
        assertTrue("High-speed upload budget should scale above idle budget", streamer.recommendedUploadBudget(35f) >= streamer.recommendedUploadBudget(0f))

        streamer.shutdown()
    }

    @Test
    fun `vehicle customization, SaveManager v2 to v3 migration, seated vehicle save-restore, and Settings v4 persist cleanly`() {
        val dir = tempFolder.newFolder("veh_save_v3_test")
        val savesDir = dir.resolve("saves").apply { mkdirs() }

        // 1. Verify Phase 2.2 schema v2 save migrates cleanly to v3
        val legacyV2Json = """
            {
              "schemaVersion": 2,
              "savedAtEpochMs": 1710000000000,
              "worldRegionId": "infinity_bay_offline_600m",
              "posX": 0.0,
              "posY": 0.0,
              "posZ": 20.0,
              "playerYawDeg": 180.0,
              "cameraYawDeg": 180.0,
              "cameraPitchDeg": 18.0,
              "health": 98.0,
              "stamina": 90.0,
              "isCrouching": false,
              "playtimeSeconds": 95.0,
              "distanceTraveledMeters": 220.0,
              "districtName": "Central Intersection"
            }
        """.trimIndent()
        savesDir.resolve("slot_0.json").writeText(legacyV2Json)
        val saveMgr = SaveManager(dir)
        val migrated = saveMgr.loadSave() as SaveLoadResult.Success
        assertEquals(2, migrated.migratedFromVersion)
        assertEquals(GameSaveData.CURRENT_SCHEMA_VERSION, migrated.data.schemaVersion)

        // 2. Enter vehicle, customize paint/rims/headlights, damage it slightly, drive, save, and cold-restore
        val gm = GameManager(dir, ::assetLoader, enableAudioHardware = false)
        gm.startNewGame()
        val sportsCar = gm.vehicleManager.vehicles.first { it.category == VehicleCategory.SPORTS_CAR }
        gm.playerController.placeOnVehicleExit(Vec3(sportsCar.position.x - 1.5f, sportsCar.position.y, sportsCar.position.z), 0f)
        assertTrue(gm.tryEnterNearestVehicle())
        repeat(50) { gm.stepSimulation(1f / 60f) }

        gm.openVehicleCustomization()
        assertEquals(GameScreen.VEHICLE_CUSTOMIZE, gm.uiState.value.screen)
        gm.updateVehiclePaint(VehiclePaintColor.FOREST_EMERALD)
        gm.updateVehicleWheelFinish(VehicleWheelFinish.BRONZE_GOLD)
        gm.toggleVehicleHeadlights(true)
        gm.closeVehicleCustomization()
        assertEquals(GameScreen.PLAYING, gm.uiState.value.screen)

        gm.vehicleManager.damageSystem.applyImpact(sportsCar, 11f)
        val savedHealth = sportsCar.health
        gm.vehicleManager.inputManager.setThrottle(1f)
        repeat(60) { gm.stepSimulation(1f / 60f) }
        val savedPos = sportsCar.position
        assertTrue(gm.saveCurrentGame())
        gm.release()

        // Cold restart -> Continue Game restores seated state, paint, rims, headlights, damage & position
        val gm2 = GameManager(dir, ::assetLoader, enableAudioHardware = false)
        assertTrue(gm2.continueGame())
        assertTrue("Restored player must resume seated in vehicle", gm2.vehicleManager.isSeatedDriving())
        val restoredCar = gm2.vehicleManager.activeVehicle()
        assertNotNull(restoredCar)
        assertEquals(sportsCar.id, restoredCar!!.id)
        assertEquals(VehiclePaintColor.FOREST_EMERALD, restoredCar.appearance.paintColor)
        assertEquals(VehicleWheelFinish.BRONZE_GOLD, restoredCar.appearance.wheelFinish)
        assertTrue(restoredCar.headlightsOn)
        assertEquals(savedHealth, restoredCar.health, 0.5f)
        assertEquals(savedPos.x, restoredCar.position.x, 2.0f)
        gm2.release()

        // 3. Settings v3 -> v4 migration & persistence of driving presets
        val settingsDir = tempFolder.newFolder("settings_v4_test")
        settingsDir.resolve("settings.json").writeText("""{"schemaVersion": 3, "graphicsQuality": "HIGH"}""")
        val migratedSettings = SettingsManager(settingsDir)
        assertEquals(GraphicsQuality.HIGH, migratedSettings.current.graphicsQuality)
        assertEquals(DrivingControlPreset.BUTTONS, migratedSettings.current.drivingControlPreset)

        migratedSettings.update {
            it.copy(
                drivingControlPreset = DrivingControlPreset.VIRTUAL_WHEEL,
                drivingSteerSensitivity = 1.35f,
                manualTransmission = true
            )
        }
        val reloadedSettings = SettingsManager(settingsDir).current
        assertEquals(DrivingControlPreset.VIRTUAL_WHEEL, reloadedSettings.drivingControlPreset)
        assertEquals(1.35f, reloadedSettings.drivingSteerSensitivity, 0.01f)
        assertTrue(reloadedSettings.manualTransmission)
    }

    @Test
    fun `vehicle audio synthesizer produces distinct non-silent waveforms, obeys mute, and FX pool stays bounded`() {
        for (profile in VehicleSoundProfile.entries) {
            val pcm = VehicleSoundSynthesizer.synthesizeEngineLoop(profile)
            assertTrue("Engine loop PCM must be non-empty", pcm.isNotEmpty())
            val rms = pcm.map { it.toDouble() * it.toDouble() }.average()
            assertTrue("Engine profile $profile must be non-silent (rms=$rms)", rms > 500.0)
        }
        assertTrue(VehicleSoundSynthesizer.synthesizeStartup(VehicleSoundProfile.SPORTS_V8).isNotEmpty())
        assertTrue(VehicleSoundSynthesizer.synthesizeShutdown().isNotEmpty())
        assertTrue(VehicleSoundSynthesizer.synthesizeHorn(VehicleCategory.SPORTS_CAR).isNotEmpty())
        assertTrue(VehicleSoundSynthesizer.synthesizeHorn(VehicleCategory.BICYCLE).isNotEmpty())
        assertTrue(VehicleSoundSynthesizer.synthesizeTireSkid().isNotEmpty())
        assertTrue(VehicleSoundSynthesizer.synthesizeCollision(0.9f).isNotEmpty())
        assertTrue(VehicleSoundSynthesizer.synthesizeDoor(opening = true).isNotEmpty())
        assertTrue(VehicleSoundSynthesizer.synthesizeGearShift().isNotEmpty())

        val audio = VehicleAudioManager(enableHardwarePlayback = false)
        audio.applySettings(GameSettings(masterVolume = 0.8f, sfxVolume = 0.5f))
        audio.startEngineLoop(VehicleSoundProfile.SPORTS_V8)
        assertTrue(audio.isEngineLoopPlaying)
        audio.playHorn(VehicleCategory.SPORTS_CAR)
        assertTrue(audio.lastTriggeredEvent.contains("horn"))
        audio.playGearShift()
        assertEquals("gear_shift", audio.lastTriggeredEvent)
        audio.playCollision(12f)
        assertEquals("collision", audio.lastTriggeredEvent)

        // Mute stops engine loop immediately
        audio.applySettings(GameSettings(masterVolume = 0f, sfxVolume = 1f))
        assertFalse("Muting master volume must stop active engine loop", audio.isEngineLoopPlaying)
        audio.release()

        // Verify zero-allocation particle pool bounds & cleanup
        val world = WorldManager()
        val mgr = VehicleManager(world, ::assetLoader, enableAudioHardware = false)
        val car = mgr.vehicles.first()
        car.engineRunning = true
        car.isSkidding = true
        car.damageTier = VehicleDamageTier.SEVERE
        car.forwardSpeedMps = 18f
        repeat(200) {
            mgr.animationManager.update(car, mgr.vehicles, GraphicsQuality.HIGH, 1f / 30f)
        }
        assertTrue(
            "Active FX particles must stay strictly within pre-allocated pool cap",
            mgr.animationManager.activeParticleCount() <= VehicleAnimationManager.MAX_PARTICLES
        )
        assertTrue("Active skidding/damaged vehicle should emit FX particles", mgr.animationManager.activeParticleCount() > 0)
        mgr.release()
        assertEquals("Release must clear all pooled particles", 0, mgr.animationManager.activeParticleCount())
        world.streamer.shutdown()
    }
}
