package com.example

import com.example.game.core.GameManager
import com.example.game.math.Vec3
import com.example.game.physics.DynamicCapsuleCollider
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.PedestrianCollisionSolver
import com.example.game.physics.PhysicsSystem
import com.example.game.physics.VehicleCollisionSpecs
import com.example.game.settings.GameSettings
import com.example.game.traffic.TrafficManager
import com.example.game.vehicle.EngineIgnitionOutcome
import com.example.game.vehicle.VehicleAudioManager
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleControlCommand
import com.example.game.vehicle.VehicleDamageSystem
import com.example.game.vehicle.VehicleDamageTier
import com.example.game.vehicle.VehicleEngineState
import com.example.game.vehicle.VehicleHealthRecoverySpec
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleManager
import com.example.game.vehicle.VehicleOccupancyState
import com.example.game.vehicle.VehiclePaintColor
import com.example.game.vehicle.VehiclePhysicsSystem
import com.example.game.vehicle.VehicleSoundSynthesizer
import com.example.game.vehicle.VehicleWheelFinish
import com.example.game.world.SpatialColliderGrid
import com.example.game.world.TerrainSystem
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.math.abs

class Phase334R5VehicleEngineAndRecoveryTest {

    private fun resolveRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File("../..", relativePath)
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not resolve project file '$relativePath' from ${File(".").absolutePath}")
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun createVehicle(
        id: String,
        category: VehicleCategory,
        x: Float = 0f,
        z: Float = 0f,
        yawDeg: Float = 0f,
        health: Float = 100f
    ): VehicleInstance = VehicleInstance(
        id = id,
        category = category,
        spawnPosition = Vec3(x, 0f, z),
        spawnYawDeg = yawDeg,
        spawnDistrictName = "Sunset District"
    ).apply {
        this.health = health
    }

    @Test
    fun engineStateIgnitionAndHealthSynchronizedAcrossAllEightCategories() {
        val damage = VehicleDamageSystem()

        for (category in VehicleCategory.entries) {
            val v = createVehicle("sync_${category.id}", category)
            val profile = VehicleHealthRecoverySpec.profileFor(category)

            damage.synchronizeVehicleState(v)
            if (category.hasEngine) {
                assertEquals("${category.id} starts OFF", VehicleEngineState.OFF, v.engineState)
                assertFalse(v.engineRunning)
                assertFalse(v.isEngineDisabled)

                assertEquals(EngineIgnitionOutcome.STARTED, damage.tryStartEngine(v))
                assertEquals(VehicleEngineState.RUNNING, v.engineState)
                assertTrue(v.engineRunning)
                assertTrue(v.canAccelerate)
                assertTrue(v.engineRpm >= profile.idleRpm)

                assertEquals(EngineIgnitionOutcome.STOPPED, damage.toggleIgnition(v))
                assertEquals(VehicleEngineState.OFF, v.engineState)
                assertFalse(v.engineRunning)
                assertFalse(v.canAccelerate)

                assertEquals(EngineIgnitionOutcome.STARTED, damage.toggleIgnition(v))
                assertEquals(VehicleEngineState.RUNNING, v.engineState)

                // Drop health to exact failure threshold -> must force DISABLED & block restart
                v.health = profile.engineFailureHealth
                damage.synchronizeVehicleState(v)
                assertEquals(VehicleDamageTier.ENGINE_DISABLED, v.damageTier)
                assertEquals(VehicleEngineState.DISABLED, v.engineState)
                assertTrue(v.isEngineDisabled)
                assertFalse(v.engineRunning)
                assertFalse(v.canAccelerate)
                assertEquals(0f, v.engineRpm, 0.001f)
                assertEquals(VehicleOccupancyState.DISABLED_DAMAGED, v.occupancyState)

                // Guarded setter must refuse contradictory engineRunning = true while disabled
                v.engineRunning = true
                assertFalse("${category.id} engineRunning must stay false when disabled", v.engineRunning)
                assertEquals(VehicleEngineState.DISABLED, v.engineState)

                assertEquals(EngineIgnitionOutcome.FAILED_DISABLED, damage.tryStartEngine(v))
                assertEquals(EngineIgnitionOutcome.FAILED_DISABLED, damage.toggleIgnition(v))
                assertEquals(VehicleEngineState.DISABLED, v.engineState)
            } else {
                // Bicycle is always HUMAN_POWERED and never engine-disabled
                assertEquals(VehicleEngineState.HUMAN_POWERED, v.engineState)
                assertFalse(v.engineRunning)
                assertFalse(v.isEngineDisabled)
                assertTrue(v.canAccelerate)
                assertEquals(EngineIgnitionOutcome.NOT_APPLICABLE_BICYCLE, damage.toggleIgnition(v))

                v.health = 0f
                damage.synchronizeVehicleState(v)
                assertEquals(VehicleDamageTier.SEVERE, v.damageTier)
                assertEquals(VehicleEngineState.HUMAN_POWERED, v.engineState)
                assertFalse(v.isEngineDisabled)
                assertTrue(v.canAccelerate)
            }
        }
    }

    @Test
    fun enteringDisabledVehicleNeverShowsContradictoryEngineOnMessage() {
        val world = WorldManager()
        val physics = PhysicsSystem(solidColliders = world.solidColliders, walkableSurfaces = world.walkableSurfaces)
        val settings = GameSettings()

        // Test every motorized category in disabled condition + healthy + bicycle
        for (category in VehicleCategory.entries) {
            val vm = VehicleManager(worldManager = world, enableAudioHardware = false)
            val vehicle = vm.vehicles.first { it.category == category }

            if (category.hasEngine) {
                val threshold = VehicleHealthRecoverySpec.profileFor(category).engineFailureHealth
                vehicle.health = (threshold - 2f).coerceAtLeast(1f)
                vm.damageSystem.synchronizeVehicleState(vehicle)
                assertTrue(vehicle.isEngineDisabled)

                val entered = vm.tryEnterNearestVehicle(vehicle.position)
                assertEquals(vehicle.id, entered?.id)

                val banners = mutableListOf<String>()
                repeat(45) {
                    val step = vm.step(vehicle.position, settings, physics, null, 1f / 30f)
                    step.bannerMessage?.let { banners.add(it) }
                }
                vm.publishTelemetry(vehicle.position, settings, null)

                assertTrue("${category.id} should be seated", vm.isSeatedDriving())
                assertTrue(
                    "${category.id} must emit Engine Disabled banner on entry, got $banners",
                    banners.any { it.contains("Engine Disabled", ignoreCase = true) }
                )
                assertFalse(
                    "${category.id} must NEVER emit contradictory Engine On banner when disabled, got $banners",
                    banners.any { it.contains("Engine On", ignoreCase = true) }
                )
                assertEquals(VehicleEngineState.DISABLED, vehicle.engineState)
                assertFalse(vehicle.engineRunning)
                assertFalse(vm.audioManager.isEngineLoopPlaying)
                assertEquals("starter_fail", vm.audioManager.lastTriggeredEvent)
                assertEquals(VehicleEngineState.DISABLED, vm.telemetry.value.engineState)
                assertFalse(vm.telemetry.value.engineRunning)
                assertEquals(VehicleDamageTier.ENGINE_DISABLED, vm.telemetry.value.damageTier)

                // Exiting a disabled vehicle must NOT trigger running-engine shutdown sound
                vm.requestExitActiveVehicle()
                repeat(40) {
                    vm.step(vehicle.position, settings, physics, null, 1f / 30f)
                }
                assertFalse("Should not play shutdown for already-disabled engine", vm.audioManager.lastTriggeredEvent == "shutdown")
                assertEquals(VehicleOccupancyState.DISABLED_DAMAGED, vehicle.occupancyState)
            } else {
                // Bicycle entry shows Ready to Ride and HUMAN_POWERED
                val entered = vm.tryEnterNearestVehicle(vehicle.position)
                assertEquals(vehicle.id, entered?.id)
                val banners = mutableListOf<String>()
                repeat(45) {
                    val step = vm.step(vehicle.position, settings, physics, null, 1f / 30f)
                    step.bannerMessage?.let { banners.add(it) }
                }
                assertTrue(banners.any { it.contains("Ready to Ride", ignoreCase = true) })
                assertEquals(VehicleEngineState.HUMAN_POWERED, vehicle.engineState)
            }
            vm.release()
        }

        // Also confirm healthy motorized vehicle entry DOES say Engine On & starts engine loop
        val healthyVm = VehicleManager(worldManager = world, enableAudioHardware = false)
        val healthyCar = healthyVm.vehicles.first { it.category == VehicleCategory.SPORTS_CAR }
        assertNotNull(healthyVm.tryEnterNearestVehicle(healthyCar.position))
        val healthyBanners = mutableListOf<String>()
        repeat(45) {
            healthyVm.step(healthyCar.position, settings, physics, null, 1f / 30f).bannerMessage?.let { healthyBanners.add(it) }
        }
        assertTrue(healthyBanners.any { it.contains("Engine On") })
        assertFalse(healthyBanners.any { it.contains("Engine Disabled") })
        assertEquals(VehicleEngineState.RUNNING, healthyCar.engineState)
        assertTrue(healthyCar.engineRunning)
        assertTrue(healthyVm.audioManager.isEngineLoopPlaying)
        healthyVm.release()
    }

    @Test
    fun realisticConditionBasedEngineFailureAcrossAllMotorizedCategories() {
        val damage = VehicleDamageSystem()

        for (category in VehicleCategory.entries) {
            if (!category.hasEngine) continue
            val profile = VehicleHealthRecoverySpec.profileFor(category)
            val v = createVehicle("fail_${category.id}", category, health = profile.engineFailureHealth + 6f)
            v.isOccupiedByPlayer = true
            v.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
            damage.tryStartEngine(v)
            assertEquals(VehicleEngineState.RUNNING, v.engineState)
            assertFalse(v.hazardsOn)

            // Impact hard enough to cross the category-specific failure threshold
            val evt = damage.applyImpact(v, impactSpeedMps = 14f)
            assertNotNull("${category.id} impact event expected", evt)
            assertTrue("${category.id} engineJustFailed must trigger", evt!!.engineJustFailed)
            assertEquals(VehicleDamageTier.ENGINE_DISABLED, evt.newTier)
            assertEquals(VehicleEngineState.DISABLED, v.engineState)
            assertFalse(v.engineRunning)
            assertTrue(v.isEngineDisabled)
            assertTrue("${category.id} hazards should auto-enable on failure", v.hazardsOn)
            assertEquals(0f, v.engineRpm, 0.001f)
            assertEquals(0f, v.throttleInput, 0.001f)
            assertEquals(0f, v.smoothedThrottle, 0.001f)
        }
    }

    @Test
    fun disabledAndEngineOffVehiclesCannotAccelerateAcrossAllMotorizedCategories() {
        val terrain = TerrainSystem()
        val grid = SpatialColliderGrid(emptyList(), emptyList())
        val physics = VehiclePhysicsSystem(terrain, grid, WorldManager.WORLD_HALF_EXTENT)
        val damage = VehicleDamageSystem()

        for (category in VehicleCategory.entries) {
            if (!category.hasEngine) continue
            val profile = VehicleHealthRecoverySpec.profileFor(category)

            // 1. Disabled engine must block forward and reverse acceleration completely
            val disabledVeh = createVehicle("dis_${category.id}", category, x = 0f, z = 0f, health = profile.engineFailureHealth - 1f)
            disabledVeh.isOccupiedByPlayer = true
            disabledVeh.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
            damage.synchronizeVehicleState(disabledVeh)

            repeat(120) {
                physics.stepVehicle(disabledVeh, VehicleControlCommand(throttle = 1f), listOf(disabledVeh), false, 1f / 60f)
            }
            assertEquals("${category.id} disabled forward speed must remain 0", 0f, disabledVeh.forwardSpeedMps, 0.01f)
            assertTrue("${category.id} disabled must not move forward", disabledVeh.position.lengthXZ() < 0.02f)
            assertEquals(0f, disabledVeh.engineRpm, 0.01f)
            assertEquals(0f, disabledVeh.throttleInput, 0.001f)

            repeat(60) {
                physics.stepVehicle(disabledVeh, VehicleControlCommand(brakeReverse = 1f), listOf(disabledVeh), false, 1f / 60f)
            }
            assertEquals("${category.id} disabled reverse speed must remain 0", 0f, disabledVeh.forwardSpeedMps, 0.01f)

            // 2. Rolling disabled vehicle must still decelerate (never accelerate under gas) and stop cleanly under brakes
            disabledVeh.forwardSpeedMps = 8f
            disabledVeh.velocity = Vec3(0f, 0f, 8f)
            repeat(60) {
                physics.stepVehicle(disabledVeh, VehicleControlCommand(throttle = 1f), listOf(disabledVeh), false, 1f / 60f)
            }
            assertTrue(
                "${category.id} rolling disabled car must slow down, not accelerate (v=${disabledVeh.forwardSpeedMps})",
                disabledVeh.forwardSpeedMps < 7.90f
            )
            repeat(90) {
                physics.stepVehicle(disabledVeh, VehicleControlCommand(brakeReverse = 1f), listOf(disabledVeh), false, 1f / 60f)
            }
            assertTrue(
                "${category.id} braking must still stop a rolling disabled vehicle (v=${disabledVeh.forwardSpeedMps})",
                disabledVeh.forwardSpeedMps < 1.0f
            )

            // 3. Healthy vehicle with ignition manually OFF must also refuse to accelerate
            val offVeh = createVehicle("off_${category.id}", category, x = 20f, z = 0f, health = 95f)
            offVeh.isOccupiedByPlayer = true
            offVeh.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
            damage.stopEngine(offVeh)
            repeat(90) {
                physics.stepVehicle(offVeh, VehicleControlCommand(throttle = 1f), listOf(offVeh), false, 1f / 60f)
            }
            assertEquals("${category.id} engine-off speed must remain 0", 0f, offVeh.forwardSpeedMps, 0.01f)
            assertEquals(0f, offVeh.engineRpm, 0.01f)
        }

        // 4. Autonomous TrafficManager must never turn on or accelerate a disabled traffic vehicle
        val world = WorldManager()
        val vm = VehicleManager(worldManager = world, enableAudioHardware = false)
        val trafficMgr = TrafficManager(world = world, physicsSystem = vm.physicsSystem)
        repeat(10) {
            trafficMgr.update(dt = 1f / 30f, playerPosition = WorldManager.DEFAULT_SPAWN_POS)
        }
        val trafficVeh = trafficMgr.activeTrafficVehicles.firstOrNull { it.category.hasEngine }
        assertNotNull("TrafficManager should spawn at least one motorized vehicle", trafficVeh)
        trafficVeh!!.health = 2f
        trafficVeh.forwardSpeedMps = 0f
        trafficVeh.velocity = Vec3.ZERO
        vm.damageSystem.synchronizeVehicleState(trafficVeh)
        repeat(30) {
            trafficMgr.update(dt = 1f / 30f, playerPosition = trafficVeh.position)
        }
        assertEquals(VehicleEngineState.DISABLED, trafficVeh.engineState)
        assertFalse(trafficVeh.engineRunning)
        assertEquals(0f, trafficVeh.forwardSpeedMps, 0.1f)
        vm.release()
    }

    @Test
    fun functionalRoadsideRecoveryAndGarageFullRepair() {
        val world = WorldManager()
        val physics = PhysicsSystem(solidColliders = world.solidColliders, walkableSurfaces = world.walkableSurfaces)
        val settings = GameSettings()
        val vm = VehicleManager(worldManager = world, enableAudioHardware = false)

        val car = vm.vehicles.first { it.category == VehicleCategory.SUV }
        val blocker = vm.vehicles.first { it.category == VehicleCategory.PICKUP_TRUCK && it.id != car.id }

        // Place SUV on an open boulevard, park blocker right on top of it, and disable + flip SUV
        car.position = Vec3(0f, world.getTerrainHeight(0f, -60f), -60f)
        car.yawDeg = 0f
        car.health = 4f
        car.pitchDeg = 42f
        car.rollDeg = 85f
        car.hazardsOn = true
        vm.damageSystem.synchronizeVehicleState(car)
        blocker.position = Vec3(car.position.x + 0.5f, car.position.y, car.position.z + 0.5f)

        assertNotNull(vm.tryEnterNearestVehicle(car.position))
        repeat(45) { vm.step(car.position, settings, physics, null, 1f / 30f) }
        assertEquals(VehicleEngineState.DISABLED, car.engineState)
        assertFalse(vm.audioManager.isEngineLoopPlaying)

        // Trigger roadside recovery
        vm.inputManager.triggerRecoverVehicle()
        val recoveryStep = vm.step(car.position, settings, physics, null, 1f / 30f)
        assertTrue(
            "Recovery banner should clearly confirm engine restart, got: ${recoveryStep.bannerMessage}",
            recoveryStep.bannerMessage?.contains("Engine restarted") == true
        )
        assertEquals(VehicleHealthRecoverySpec.DEFAULT.roadsideRecoveryTargetHealth, car.health, 0.01f)
        assertEquals(VehicleDamageTier.MODERATE, car.damageTier)
        assertEquals(VehicleEngineState.RUNNING, car.engineState)
        assertTrue(car.engineRunning)
        assertFalse(car.isEngineDisabled)
        assertFalse(car.hazardsOn)
        assertEquals(0f, car.pitchDeg, 0.01f)
        assertEquals(0f, car.rollDeg, 0.01f)
        assertTrue("Engine audio loop must resume after recovery", vm.audioManager.isEngineLoopPlaying)

        // Ensure recovered spot is clear of the blocker vehicle
        val distToBlocker = (car.position - blocker.position).lengthXZ()
        assertTrue("Recovered SUV should relocate clear of blocker vehicle (dist=$distToBlocker)", distToBlocker > 3.5f)

        // Confirm recovered vehicle actually accelerates again!
        vm.inputManager.setThrottle(1f)
        repeat(45) { vm.step(car.position, settings, physics, null, 1f / 30f) }
        assertTrue("Recovered vehicle must accelerate under throttle (v=${car.forwardSpeedMps})", car.forwardSpeedMps > 3.5f)
        vm.inputManager.setThrottle(0f)

        // Garage full repair (keeps custom paint/rims) vs Repair & Reset Stock
        vm.customizeVehicle(car, paint = VehiclePaintColor.COBALT_BLUE, wheelFinish = VehicleWheelFinish.MATTE_BLACK, headlights = true)
        car.health = 3f
        car.hazardsOn = true
        vm.damageSystem.synchronizeVehicleState(car)
        assertEquals(VehicleEngineState.DISABLED, car.engineState)

        vm.repairVehicleOnly(car)
        assertEquals(100f, car.health, 0.01f)
        assertEquals(VehicleDamageTier.PRISTINE, car.damageTier)
        assertEquals(VehicleEngineState.RUNNING, car.engineState)
        assertFalse(car.hazardsOn)
        assertEquals(VehiclePaintColor.COBALT_BLUE, car.appearance.paintColor)
        assertEquals(VehicleWheelFinish.MATTE_BLACK, car.appearance.wheelFinish)

        vm.repairAndResetAppearance(car)
        assertEquals(100f, car.health, 0.01f)
        assertEquals(car.category.defaultPaint, car.appearance.paintColor)
        assertEquals(VehicleWheelFinish.ALLOY_SILVER, car.appearance.wheelFinish)

        vm.release()
    }

    @Test
    fun engineAudioSynchronizedWithActualEngineStateAndMute() {
        val failWave = VehicleSoundSynthesizer.synthesizeEngineFail()
        val starterFailWave = VehicleSoundSynthesizer.synthesizeStarterFail()
        assertTrue(failWave.size > 4000)
        assertTrue(starterFailWave.size > 3000)
        assertTrue(failWave.any { abs(it.toInt()) > 1000 })
        assertTrue(starterFailWave.any { abs(it.toInt()) > 1000 })

        val audio = VehicleAudioManager(enableHardwarePlayback = false)
        val car = createVehicle("aud_car", VehicleCategory.SPORTS_CAR, health = 95f)
        val damage = VehicleDamageSystem()

        // Muted settings must never flip isEngineLoopPlaying to true
        audio.applySettings(GameSettings(sfxVolume = 0f))
        damage.tryStartEngine(car)
        audio.startEngineLoop(car.category.soundProfile)
        assertFalse("Muted startEngineLoop must not report playing", audio.isEngineLoopPlaying)
        audio.updateEngineLoop(car)
        assertFalse("Muted updateEngineLoop must stay stopped", audio.isEngineLoopPlaying)

        // Unmuted running vehicle starts loop
        audio.applySettings(GameSettings(sfxVolume = 0.8f))
        audio.updateEngineLoop(car)
        assertTrue(audio.isEngineLoopPlaying)

        // Engine manually turned OFF stops loop immediately
        damage.stopEngine(car)
        audio.updateEngineLoop(car)
        assertFalse(audio.isEngineLoopPlaying)

        // Engine restarted resumes loop
        damage.tryStartEngine(car)
        audio.updateEngineLoop(car)
        assertTrue(audio.isEngineLoopPlaying)

        // Engine failure stops loop immediately and triggers engine_fail
        car.health = 5f
        damage.synchronizeVehicleState(car)
        audio.playEngineFail()
        assertFalse(audio.isEngineLoopPlaying)
        assertEquals("engine_fail", audio.lastTriggeredEvent)

        // Calling updateEngineLoop on disabled vehicle keeps audio stopped
        audio.updateEngineLoop(car)
        assertFalse(audio.isEngineLoopPlaying)

        // VehicleManager.onResume must respect disabled / off state
        val world = WorldManager()
        val physics = PhysicsSystem(solidColliders = world.solidColliders, walkableSurfaces = world.walkableSurfaces)
        val vm = VehicleManager(worldManager = world, enableAudioHardware = false)
        val sedan = vm.vehicles.first { it.category == VehicleCategory.LUXURY_SEDAN }
        sedan.health = 5f
        vm.damageSystem.synchronizeVehicleState(sedan)
        vm.tryEnterNearestVehicle(sedan.position)
        repeat(45) { vm.step(sedan.position, GameSettings(), physics, null, 1f / 30f) }
        vm.onPause()
        vm.onResume()
        assertFalse("onResume must NOT start engine loop for disabled vehicle", vm.audioManager.isEngineLoopPlaying)
        vm.release()
    }

    @Test
    fun vehicleConditionAndEngineStatePersistedAcrossSaveAndLoadAndLegacyCompatible() {
        val tempDir = Files.createTempDirectory("infinity_r5_save").toFile()
        try {
            // Case A: Seated in disabled sedan + parked disabled SUV + parked moderately damaged motorcycle
            val gm1 = GameManager(storageDir = tempDir, enableAudioHardware = false)
            gm1.startNewGame()
            val sedan = gm1.vehicleManager.vehicles.first { it.category == VehicleCategory.LUXURY_SEDAN }
            val suv = gm1.vehicleManager.vehicles.first { it.category == VehicleCategory.SUV }
            val moto = gm1.vehicleManager.vehicles.first { it.category == VehicleCategory.MOTORCYCLE }

            suv.health = 5f
            suv.hazardsOn = true
            suv.hasBeenModifiedByPlayer = true
            gm1.vehicleManager.damageSystem.synchronizeVehicleState(suv)

            moto.health = 42f
            moto.hasBeenModifiedByPlayer = true
            gm1.vehicleManager.damageSystem.synchronizeVehicleState(moto)

            sedan.health = 6f
            sedan.hazardsOn = true
            sedan.hasBeenModifiedByPlayer = true
            gm1.vehicleManager.damageSystem.synchronizeVehicleState(sedan)

            gm1.vehicleManager.tryEnterNearestVehicle(sedan.position)
            repeat(45) { gm1.stepSimulation(1f / 30f) }
            assertEquals(VehicleEngineState.DISABLED, sedan.engineState)
            assertTrue(gm1.saveCurrentGame())
            gm1.release()

            // Cold restart & continueGame()
            val gm2 = GameManager(storageDir = tempDir, enableAudioHardware = false)
            assertTrue(gm2.continueGame())
            val restoredSedan = gm2.vehicleManager.activeVehicle()
            assertNotNull(restoredSedan)
            assertEquals(sedan.id, restoredSedan!!.id)
            assertEquals(6f, restoredSedan.health, 0.2f)
            assertEquals(VehicleDamageTier.ENGINE_DISABLED, restoredSedan.damageTier)
            assertEquals(VehicleEngineState.DISABLED, restoredSedan.engineState)
            assertFalse(restoredSedan.engineRunning)
            assertTrue(restoredSedan.hazardsOn)
            assertFalse(gm2.vehicleManager.audioManager.isEngineLoopPlaying)
            val resumeBanner = gm2.uiState.value.statusBanner.orEmpty()
            assertTrue("Resume banner must report Engine Disabled, got '$resumeBanner'", resumeBanner.contains("Engine Disabled"))
            assertFalse("Resume banner must not claim Engine On, got '$resumeBanner'", resumeBanner.contains("Engine On"))

            val restoredSuv = gm2.vehicleManager.vehicles.first { it.id == suv.id }
            assertEquals(5f, restoredSuv.health, 0.2f)
            assertEquals(VehicleDamageTier.ENGINE_DISABLED, restoredSuv.damageTier)
            assertEquals(VehicleEngineState.DISABLED, restoredSuv.engineState)
            assertEquals(VehicleOccupancyState.DISABLED_DAMAGED, restoredSuv.occupancyState)

            val restoredMoto = gm2.vehicleManager.vehicles.first { it.id == moto.id }
            assertEquals(42f, restoredMoto.health, 0.2f)
            assertEquals(VehicleDamageTier.MODERATE, restoredMoto.damageTier)
            assertEquals(VehicleEngineState.OFF, restoredMoto.engineState)

            // Case B: Repair seated sedan, turn ignition OFF, save, cold restart -> must restore Engine Off
            gm2.vehicleManager.repairVehicleOnly(restoredSedan)
            gm2.vehicleManager.inputManager.triggerToggleIgnition()
            gm2.stepSimulation(1f / 30f)
            assertEquals(VehicleEngineState.OFF, restoredSedan.engineState)
            assertTrue(gm2.saveCurrentGame())
            gm2.release()

            val gm3 = GameManager(storageDir = tempDir, enableAudioHardware = false)
            assertTrue(gm3.continueGame())
            val offRestored = gm3.vehicleManager.activeVehicle()!!
            assertEquals(100f, offRestored.health, 0.2f)
            assertEquals(VehicleEngineState.OFF, offRestored.engineState)
            assertFalse(offRestored.engineRunning)
            assertFalse(gm3.vehicleManager.audioManager.isEngineLoopPlaying)
            assertTrue(gm3.uiState.value.statusBanner.orEmpty().contains("Engine Off"))
            gm3.release()

            // Case C: Backward compatibility with legacy 9-field V3| records (no engineStateName field)
            val world = WorldManager()
            val legacyVm = VehicleManager(worldManager = world, enableAudioHardware = false)
            val legacyTarget = legacyVm.vehicles.first { it.category == VehicleCategory.PICKUP_TRUCK }
            val legacyEncoded = "V3|1|${legacyTarget.id}|${legacyTarget.id},10.000,0.000,20.000,90.000,4.000,CRIMSON_RED,ALLOY_SILVER,0"
            val legacyRestored = legacyVm.restoreFromSaveSection(legacyEncoded)
            assertNotNull(legacyRestored)
            assertEquals(4f, legacyRestored!!.health, 0.1f)
            assertEquals(VehicleDamageTier.ENGINE_DISABLED, legacyRestored.damageTier)
            assertEquals(VehicleEngineState.DISABLED, legacyRestored.engineState)
            assertFalse(legacyRestored.engineRunning)
            legacyVm.release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun portableSpecParityPriorRepairsMeshOptimizerAndBuildRevisionPreserved() {
        // 1. Build revision (forward-compatible for Phase 3.3.4-R5+)
        assertTrue(BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3.4-R"))
        assertTrue(BuildConfig.VERSION_NAME.startsWith("3.3.4-R"))
        assertTrue(BuildConfig.VERSION_CODE >= 18)

        // 2. Portable JSON & Markdown spec 1:1 parity across all 8 vehicle categories
        val jsonText = resolveRootFile("app/src/main/assets/specs/vehicle_health_recovery_specs.json").readText()
        val spec = VehicleHealthRecoverySpec.DEFAULT
        assertTrue(jsonText.contains("\"specId\": \"${spec.specId}\""))
        assertTrue(jsonText.contains("\"revision\": \"PHASE-3.3.4-R5\""))
        assertTrue(jsonText.contains("\"pristineMinHealth\": ${spec.pristineMinHealth}"))
        assertTrue(jsonText.contains("\"lightMinHealth\": ${spec.lightMinHealth}"))
        assertTrue(jsonText.contains("\"moderateMinHealth\": ${spec.moderateMinHealth}"))
        assertTrue(jsonText.contains("\"roadsideRecoveryTargetHealth\": ${spec.roadsideRecoveryTargetHealth}"))
        assertTrue(jsonText.contains("\"fullGarageRepairHealth\": ${spec.fullGarageRepairHealth}"))
        assertTrue(jsonText.contains("\"recoveryVehicleClearanceMeters\": ${spec.recoveryVehicleClearanceMeters}"))
        for (cat in VehicleCategory.entries) {
            val p = VehicleHealthRecoverySpec.profileFor(cat)
            assertTrue("JSON missing category ${cat.id}", jsonText.contains("\"${cat.id}\""))
            assertTrue("JSON missing failure threshold for ${cat.id}", jsonText.contains("\"engineFailureHealth\": ${p.engineFailureHealth}"))
            assertTrue("JSON missing redlineRpm for ${cat.id}", jsonText.contains("\"redlineRpm\": ${p.redlineRpm}"))
        }

        val mdText = resolveRootFile("VEHICLE_HEALTH_RECOVERY_SPEC.md").readText()
        assertTrue(mdText.contains("PHASE-3.3.4-R5"))
        assertTrue(mdText.contains("Android"))
        assertTrue(mdText.contains("Linux"))
        assertTrue(mdText.contains("Windows"))
        assertTrue(mdText.contains("Godot"))

        // 3. Preserve Phase 3.3.4-R1 player-to-vehicle OBB blocking
        val sedanObb = OrientedBoxCollider().apply {
            setFromVehicle("sedan", 0f, 0f, 0f, 0f, VehicleCollisionSpecs.forCategory(VehicleCategory.LUXURY_SEDAN))
        }
        val charPhysics = PhysicsSystem(solidColliders = emptyList(), walkableSurfaces = emptyList())
        val pushed = charPhysics.resolveDynamicBoxOverlapXZ(Vec3(0.4f, 0f, 0f), 0.38f, listOf(sedanObb), 1.78f)
        assertTrue("R1 player-to-vehicle collision preserved", abs(pushed.x) >= 0.97f + 0.38f - 0.01f)

        // 4. Preserve Phase 3.3.4-R2 motorcycle acceleration tuning (v(0.95s) << 47 km/h)
        val vehPhysics = VehiclePhysicsSystem(
            terrain = TerrainSystem(),
            spatialGrid = SpatialColliderGrid(emptyList(), emptyList()),
            worldHalfExtent = WorldManager.WORLD_HALF_EXTENT
        )
        val moto = createVehicle("moto_r2", VehicleCategory.MOTORCYCLE)
        moto.isOccupiedByPlayer = true
        moto.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
        VehicleDamageSystem().tryStartEngine(moto)
        repeat(57) {
            vehPhysics.stepVehicle(moto, VehicleControlCommand(throttle = 1f), listOf(moto), false, 1f / 60f)
        }
        assertTrue("R2 motorcycle 0.95s speed must stay controlled (${moto.speedKmh} km/h)", moto.speedKmh in 10f..28f)

        // 5. Preserve Phase 3.3.4-R4 pedestrian-to-player capsule push-out
        val world = WorldManager()
        val pedSolver = PedestrianCollisionSolver(world)
        val npcCapsule = DynamicCapsuleCollider(
            id = 42,
            x = 0.25f,
            y = 0f,
            z = 0f,
            radius = pedSolver.spec.pedestrianRadiusMeters,
            height = pedSolver.spec.pedestrianHeightMeters
        )
        val moveRes = charPhysics.moveCharacter(
            currentPos = Vec3.ZERO,
            horizontalVelocity = Vec3(3.0f, 0f, 0f),
            currentVelocityY = 0f,
            radius = 0.38f,
            height = 1.78f,
            dt = 1f / 30f,
            dynamicCapsules = listOf(npcCapsule)
        )
        assertTrue("R4 player-to-NPC separation preserved", abs(moveRes.position.x - npcCapsule.x) >= 0.72f)
        assertTrue("R4 pedestrian spec present", pedSolver.spec.pedestrianRadiusMeters > 0.30f)

        // 6. Preserve MeshOptimizer GLBs untouched & offline-only manifest
        assertEquals(
            "4429f0b57ac2919fce83a3a54e3b136f7bd5a0e02283999e3025383bd09e69fe",
            sha256Hex(resolveRootFile("app/src/main/assets/models/environment/env_infinity_fountain.glb"))
        )
        assertEquals(
            "6acf0f163409d9ebf2cace9b205083f6c332636b0a836135207f51f8da04bc29",
            sha256Hex(resolveRootFile("app/src/main/assets/models/vehicles/vehicle_sports_car.glb"))
        )
        val manifest = resolveRootFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse("Offline-only app must have zero INTERNET permission", manifest.contains("android.permission.INTERNET"))
    }
}
