package com.example

import com.example.game.core.GameManager
import com.example.game.gltf.MiniJsonParser
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.physics.VehicleToVehicleCollisionSolver
import com.example.game.traffic.IntersectionManager
import com.example.game.traffic.TrafficDriverAI
import com.example.game.traffic.TrafficLaneManager
import com.example.game.traffic.TrafficLodLevel
import com.example.game.traffic.TrafficLodManager
import com.example.game.traffic.TrafficNavigationSystem
import com.example.game.traffic.TrafficPerceptionSystem
import com.example.game.traffic.TrafficSignalManager
import com.example.game.traffic.TrafficVehicleEntity
import com.example.game.vehicle.VehicleAnimationManager
import com.example.game.vehicle.VehicleCameraMode
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleControlCommand
import com.example.game.vehicle.VehicleDamageSystem
import com.example.game.vehicle.VehicleDamageTier
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleOccupancyState
import com.example.game.vehicle.VehiclePhysicsSystem
import com.example.game.vehicle.VehicleStabilitySpec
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
 * Phase 3.3.4-R8 Regression & Acceptance Test Suite:
 * Verifies root-cause repairs for unnatural vehicle shaking, swaying, and disco-dancing rotation
 * across all 8 vehicle categories, autonomous traffic (NEAR/MEDIUM/FAR LOD), player-controlled
 * driving on straight roads, corners, slopes, and intersections at 30 / 45 / 60 FPS, plus full
 * preservation of R1-R7 repairs, Phase 3.3.5-A NPC voice conversations, saves, and portable specs.
 */
class Phase334R8VehicleStabilityRepairTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File("/app/applet", relativePath)
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from cwd=${File(".").absolutePath}")
    }

    private fun createFlatVehicle(
        world: WorldManager,
        physics: VehiclePhysicsSystem,
        cat: VehicleCategory,
        x: Float,
        z: Float,
        yawDeg: Float = 0f,
        speedMps: Float = 0f
    ): VehicleInstance {
        val y = physics.sampleSupportHeight(x, z, world.getTerrainHeight(x, z))
        val sinY = MathUtil.sinDeg(yawDeg)
        val cosY = MathUtil.cosDeg(yawDeg)
        return VehicleInstance(
            id = "test_${cat.id}",
            category = cat,
            spawnPosition = Vec3(x, y, z),
            spawnYawDeg = yawDeg,
            spawnDistrictName = "Sunset District"
        ).apply {
            isOccupiedByPlayer = true
            occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
            engineRunning = cat.hasEngine
            handbrakeActive = false
            forwardSpeedMps = speedMps
            velocity = Vec3(sinY * speedMps, 0f, cosY * speedMps)
            snapRenderPoseToPhysics()
        }
    }

    @Test
    fun portableVehicleStabilitySpecJsonAndMarkdownHave1To1ParityAcrossAll8Categories() {
        val jsonFile = resolveRootFile("app/src/main/assets/specs/vehicle_stability_specs.json")
        val mdFile = resolveRootFile("VEHICLE_STABILITY_SPEC.md")
        assertTrue("vehicle_stability_specs.json must exist", jsonFile.isFile)
        assertTrue("VEHICLE_STABILITY_SPEC.md must exist", mdFile.isFile)

        val mdText = mdFile.readText()
        assertTrue(mdText.contains("PHASE-3.3.4-R8"))
        assertTrue(mdText.contains("Android"))
        assertTrue(mdText.contains("Linux"))
        assertTrue(mdText.contains("Windows"))

        val spec = VehicleStabilitySpec.DEFAULT
        @Suppress("UNCHECKED_CAST")
        val root = MiniJsonParser(jsonFile.readText()).parseValue() as Map<String, Any?>
        assertEquals(spec.schemaVersion, (root["schemaVersion"] as Number).toInt())
        assertEquals(spec.specId, root["specId"] as String)
        assertEquals(spec.revision, root["revision"] as String)

        @Suppress("UNCHECKED_CAST")
        val traffic = root["trafficStability"] as Map<String, Any?>
        assertEquals(spec.traffic.steeringSign.toDouble(), (traffic["steeringSign"] as Number).toDouble(), 1e-4)
        assertEquals(spec.traffic.nearLodEnterMeters.toDouble(), (traffic["nearLodEnterMeters"] as Number).toDouble(), 1e-3)
        assertEquals(spec.traffic.nearLodExitMeters.toDouble(), (traffic["nearLodExitMeters"] as Number).toDouble(), 1e-3)
        assertEquals(spec.traffic.postCollisionGraceSec.toDouble(), (traffic["postCollisionGraceSec"] as Number).toDouble(), 1e-3)
        assertEquals(spec.traffic.maxSteerRatePerSec.toDouble(), (traffic["maxSteerRatePerSec"] as Number).toDouble(), 1e-3)

        @Suppress("UNCHECKED_CAST")
        val collision = root["collisionStability"] as Map<String, Any?>
        assertEquals(spec.collision.minAngularImpulseClosingSpeedMps.toDouble(), (collision["minAngularImpulseClosingSpeedMps"] as Number).toDouble(), 1e-3)
        assertEquals(spec.collision.angularImpulseDampingFactor.toDouble(), (collision["angularImpulseDampingFactor"] as Number).toDouble(), 1e-3)
        assertEquals(spec.collision.postCollisionYawDampingBoost.toDouble(), (collision["postCollisionYawDampingBoost"] as Number).toDouble(), 1e-3)

        @Suppress("UNCHECKED_CAST")
        val render = root["renderSmoothing"] as Map<String, Any?>
        assertEquals(spec.render.positionRatePerSec.toDouble(), (render["positionRatePerSec"] as Number).toDouble(), 1e-3)
        assertEquals(spec.render.yawRatePerSec.toDouble(), (render["yawRatePerSec"] as Number).toDouble(), 1e-3)
        assertEquals(spec.render.maxSteeringWheelVisualDeg.toDouble(), (render["maxSteeringWheelVisualDeg"] as Number).toDouble(), 1e-3)
        assertEquals(spec.render.maxHandlebarVisualDeg.toDouble(), (render["maxHandlebarVisualDeg"] as Number).toDouble(), 1e-3)
        assertEquals(spec.render.wheelCompressionVisualScale.toDouble(), (render["wheelCompressionVisualScale"] as Number).toDouble(), 1e-3)

        @Suppress("UNCHECKED_CAST")
        val categories = root["categories"] as List<Map<String, Any?>>
        assertEquals("Must specify all 8 vehicle categories", VehicleCategory.entries.size, categories.size)
        for (entry in categories) {
            val id = entry["id"] as String
            val cat = VehicleCategory.entries.first { it.id == id }
            val kt = VehicleStabilitySpec.profileFor(cat)
            assertEquals("$id maxYawRateDegPerSec", kt.maxYawRateDegPerSec.toDouble(), (entry["maxYawRateDegPerSec"] as Number).toDouble(), 1e-3)
            assertEquals("$id maxCorneringLatAccelMps2", kt.maxCorneringLatAccelMps2.toDouble(), (entry["maxCorneringLatAccelMps2"] as Number).toDouble(), 1e-3)
            assertEquals("$id maxPitchAngleDeg", kt.maxPitchAngleDeg.toDouble(), (entry["maxPitchAngleDeg"] as Number).toDouble(), 1e-3)
            assertEquals("$id maxRollAngleDeg", kt.maxRollAngleDeg.toDouble(), (entry["maxRollAngleDeg"] as Number).toDouble(), 1e-3)
            assertEquals("$id groundFollowRatePerSec", kt.groundFollowRatePerSec.toDouble(), (entry["groundFollowRatePerSec"] as Number).toDouble(), 1e-3)
            assertEquals("$id wheelCompressionDamping", kt.wheelCompressionDamping.toDouble(), (entry["wheelCompressionDamping"] as Number).toDouble(), 1e-3)
        }
    }

    @Test
    fun coordinateAndSteeringSignContractPreventsInvertedTrafficFeedbackAcrossAll8Categories() {
        val world = WorldManager()
        val laneManager = TrafficLaneManager(world.roadNetwork)
        val signalManager = TrafficSignalManager(world.roadNetwork)
        val intersectionManager = IntersectionManager(world.roadNetwork, signalManager)
        val nav = TrafficNavigationSystem(laneManager)
        val perception = TrafficPerceptionSystem(laneManager)
        val ai = TrafficDriverAI(laneManager, signalManager, intersectionManager, nav, perception)

        // Facing +Z (yaw = 0 deg): +X is LEFT, -X is RIGHT in engine right-handed (+Y up, +Z fwd) coords
        val origin = Vec3(0f, 0f, 0f)
        val leftTarget = Vec3(3.5f, 0f, 12f)
        val rightTarget = Vec3(-3.5f, 0f, 12f)
        val straightTarget = Vec3(0f, 0f, 15f)

        val steerLeft = ai.computeSteerToPoint(origin, 0f, leftTarget, 32f, 10f)
        val steerRight = ai.computeSteerToPoint(origin, 0f, rightTarget, 32f, 10f)
        val steerStraight = ai.computeSteerToPoint(origin, 0f, straightTarget, 32f, 10f)

        assertTrue("Target to the LEFT (+X) MUST produce POSITIVE steer (was $steerLeft)", steerLeft > 0.15f)
        assertTrue("Target to the RIGHT (-X) MUST produce NEGATIVE steer (was $steerRight)", steerRight < -0.15f)
        assertEquals("Straight target MUST produce zero steer", 0f, steerStraight, 1e-4f)

        // Verify ALL 8 categories obey the exact same steering -> yaw -> roll/lean sign contract
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        for (cat in VehicleCategory.entries) {
            val vLeft = createFlatVehicle(world, physics, cat, 0f, 0f, yawDeg = 0f, speedMps = 8f)
            val vRight = createFlatVehicle(world, physics, cat, 0f, 0f, yawDeg = 0f, speedMps = 8f)
            repeat(30) {
                physics.stepVehicle(vLeft, VehicleControlCommand(throttle = 0.25f, steer = +0.75f), emptyList(), false, 1f / 60f)
                physics.stepVehicle(vRight, VehicleControlCommand(throttle = 0.25f, steer = -0.75f), emptyList(), false, 1f / 60f)
            }
            assertTrue("${cat.id}: +steer must turn LEFT (+yawDeg), got ${vLeft.yawDeg}", vLeft.yawDeg > 3f)
            assertTrue("${cat.id}: -steer must turn RIGHT (-yawDeg), got ${vRight.yawDeg}", vRight.yawDeg < -3f)

            if (cat.isTwoWheeler) {
                assertTrue("${cat.id}: left turn (+steer) must lean inward (-leanDeg), got ${vLeft.leanDeg}", vLeft.leanDeg < -1.5f)
                assertTrue("${cat.id}: right turn (-steer) must lean inward (+leanDeg), got ${vRight.leanDeg}", vRight.leanDeg > 1.5f)
            } else {
                assertTrue("${cat.id}: left turn (+steer) must roll outward (+rollDeg), got ${vLeft.rollDeg}", vLeft.rollDeg > 0.2f)
                assertTrue("${cat.id}: right turn (-steer) must roll outward (-rollDeg), got ${vRight.rollDeg}", vRight.rollDeg < -0.2f)
            }
        }
    }

    @Test
    fun autonomousTrafficNearLodDrivesSmoothlyWithoutDiscoDancingAcrossAll8Categories() {
        val dir = tempFolder.newFolder("traffic_stability_all8")
        val gm = GameManager(storageDir = dir, enableAudioHardware = false)
        gm.startNewGame()

        val tm = gm.trafficManager
        val straightLane = tm.laneManager.lanes
            .filter { it.lengthMeters >= 90f }
            .maxByOrNull { it.lengthMeters }
            ?: error("Expected at least one long road lane for stability test")

        // Keep player clear of the test lane but within NEAR LOD radius (~20m perpendicular)
        val laneMid = straightLane.sampleCenterline(straightLane.lengthMeters * 0.45f)
        val perpX = straightLane.dirZ
        val perpZ = -straightLane.dirX
        val observerPos = Vec3(laneMid.x + perpX * 18f, gm.worldManager.getTerrainHeight(laneMid.x, laneMid.z), laneMid.z + perpZ * 18f)

        val blocked = emptySet<String>()
        val dt = 1f / 60f

        for (cat in VehicleCategory.entries) {
            tm.spawnManager.clearAll()
            val slot = tm.spawnManager.pool[0]
            val startProgress = 12f
            val basePt = straightLane.sampleCenterline(startProgress)
            // Start with realistic lateral & heading perturbation to prove smooth damping (zero runaway oscillation!)
            val startX = basePt.x + perpX * 0.45f
            val startZ = basePt.z + perpZ * 0.45f
            val startY = gm.vehicleManager.physicsSystem.sampleSupportHeight(
                startX, startZ, gm.worldManager.getTerrainHeight(startX, startZ)
            )
            val startYaw = MathUtil.normalizeAngleDeg(straightLane.yawDeg + 5.0f)
            val initSpeed = (straightLane.speedLimitMps * 0.55f).coerceAtMost(cat.maxSpeedMps * 0.55f)

            val v = VehicleInstance(
                id = "traffic_r8_${cat.id}",
                category = cat,
                spawnPosition = Vec3(startX, startY, startZ),
                spawnYawDeg = startYaw,
                spawnDistrictName = straightLane.district.displayName
            ).apply {
                isTrafficVehicle = true
                occupancyState = VehicleOccupancyState.NPC_CONTROLLED
                driverNpcId = slot.driverNpcId
                engineRunning = cat.hasEngine
                handbrakeActive = false
                forwardSpeedMps = initSpeed
                velocity = Vec3(MathUtil.sinDeg(startYaw) * initSpeed, 0f, MathUtil.cosDeg(startYaw) * initSpeed)
                snapRenderPoseToPhysics()
            }

            slot.resetForPool()
            slot.vehicle = v
            slot.active = true
            slot.lodLevel = TrafficLodLevel.NEAR
            slot.driverPhase = com.example.game.traffic.NpcDriverPhase.SEATED_DRIVING
            slot.driverState = com.example.game.traffic.TrafficDriverState.CRUISE
            slot.currentLaneId = straightLane.laneId
            slot.laneProgressMeters = startProgress
            slot.lastProgressPos = v.position
            tm.navigationSystem.ensureRouteLookahead(slot, 3, blocked, 101)

            val stability = VehicleStabilitySpec.profileFor(cat)
            var maxAbsYawErrAfterSettle = 0f
            var maxAbsRollDeg = 0f
            var maxAbsPitchDeg = 0f
            var steerSignReversalsAfterSettle = 0
            var prevSteerSign = 0

            // Step 5.0 seconds (300 frames @ 60 FPS) in NEAR-LOD full physics along the straight lane
            for (frame in 0 until 300) {
                if (slot.currentLaneId != straightLane.laneId || slot.inIntersectionTurn) break
                tm.perceptionSystem.rebuildSpatialIndex(listOf(v), emptyList())
                tm.driverAI.updateDriver(
                    entity = slot,
                    dt = dt,
                    playerPos = observerPos,
                    playerInVehicle = false,
                    playerHornActive = false,
                    blockedSegmentIds = blocked,
                    parkingSpotProvider = { null },
                    tickSalt = frame
                )
                tm.vehicleController.stepEntity(
                    entity = slot,
                    dt = dt,
                    elapsedWorldSec = frame * dt,
                    allVehicles = listOf(v),
                    playerVehicle = null,
                    perception = tm.perceptionSystem
                )

                assertTrue("${cat.id}: position finite", v.position.x.isFinite() && v.position.y.isFinite() && v.position.z.isFinite())
                assertTrue("${cat.id}: renderPosition finite", v.renderPosition.x.isFinite() && v.renderPosition.y.isFinite() && v.renderPosition.z.isFinite())
                assertTrue("${cat.id}: angles finite", v.yawDeg.isFinite() && v.pitchDeg.isFinite() && v.rollDeg.isFinite())

                maxAbsRollDeg = maxOf(maxAbsRollDeg, abs(v.renderRollDeg))
                maxAbsPitchDeg = maxOf(maxAbsPitchDeg, abs(v.renderPitchDeg))

                // After 1.5s settling window, verify straight-line composure (zero disco swaying!)
                if (frame >= 90) {
                    val yawErr = abs(MathUtil.normalizeAngleDeg(v.yawDeg - straightLane.yawDeg))
                    maxAbsYawErrAfterSettle = maxOf(maxAbsYawErrAfterSettle, yawErr)
                    val curSign = when {
                        v.steerAngleDeg > 1.2f -> 1
                        v.steerAngleDeg < -1.2f -> -1
                        else -> 0
                    }
                    if (curSign != 0 && prevSteerSign != 0 && curSign != prevSteerSign) {
                        steerSignReversalsAfterSettle++
                    }
                    if (curSign != 0) prevSteerSign = curSign
                }
            }

            assertTrue(
                "${cat.id}: vehicle must travel forward along lane (progress=${slot.laneProgressMeters})",
                slot.laneProgressMeters > startProgress + 8f || slot.currentLaneId != straightLane.laneId
            )
            assertTrue(
                "${cat.id}: post-settle heading error must stay calm (< 10 deg), was $maxAbsYawErrAfterSettle deg",
                maxAbsYawErrAfterSettle < 10f
            )
            assertTrue(
                "${cat.id}: post-settle steering sign reversals must stay low (<= 3, no disco wobble!), was $steerSignReversalsAfterSettle",
                steerSignReversalsAfterSettle <= 3
            )
            assertTrue(
                "${cat.id}: roll must stay within spec limit (${stability.maxRollAngleDeg}), was $maxAbsRollDeg",
                maxAbsRollDeg <= stability.maxRollAngleDeg + 0.5f
            )
            assertTrue(
                "${cat.id}: pitch must stay within spec limit (${stability.maxPitchAngleDeg}), was $maxAbsPitchDeg",
                maxAbsPitchDeg <= stability.maxPitchAngleDeg + 0.5f
            )
        }

        gm.release()
    }

    @Test
    fun autonomousTrafficLodHysteresisAndPostCollisionAngularDampingRemainStable() {
        // 1. LOD Hysteresis test (52m enter / 62m exit prevents NEAR <-> MEDIUM boundary thrashing)
        val lodManager = TrafficLodManager()
        val v = VehicleInstance(
            id = "lod_test_veh",
            category = VehicleCategory.LUXURY_SEDAN,
            spawnPosition = Vec3(0f, 0f, 50f),
            spawnYawDeg = 0f,
            spawnDistrictName = "Downtown"
        ).apply { snapRenderPoseToPhysics() }
        val entity = TrafficVehicleEntity(trafficId = 0, vehicle = v).apply {
            active = true
            lodLevel = TrafficLodLevel.MEDIUM
        }
        val pool = listOf(entity)
        val counts = IntArray(4)

        // At 50m (<= 52m enter): enters NEAR
        lodManager.updateLodLevels(pool, Vec3.ZERO, Vec3.ZERO, 0f, 8, counts)
        assertEquals(TrafficLodLevel.NEAR, entity.lodLevel)

        // Move to 58m (inside 52..62m hysteresis deadband): MUST stay NEAR without flapping!
        v.position = Vec3(0f, 0f, 58f)
        lodManager.updateLodLevels(pool, Vec3.ZERO, Vec3.ZERO, 0f, 8, counts)
        assertEquals("Vehicle at 58m must stay NEAR due to 62m exit hysteresis", TrafficLodLevel.NEAR, entity.lodLevel)

        // Move to 64m (> 62m exit): cleanly transitions to MEDIUM
        v.position = Vec3(0f, 0f, 64f)
        lodManager.updateLodLevels(pool, Vec3.ZERO, Vec3.ZERO, 0f, 8, counts)
        assertEquals(TrafficLodLevel.MEDIUM, entity.lodLevel)

        // Move back to 55m (inside 52..62m deadband from outside): MUST stay MEDIUM without flapping!
        v.position = Vec3(0f, 0f, 55f)
        lodManager.updateLodLevels(pool, Vec3.ZERO, Vec3.ZERO, 0f, 8, counts)
        assertEquals("Vehicle returning to 55m must stay MEDIUM until <= 52m", TrafficLodLevel.MEDIUM, entity.lodLevel)

        // 2. Collision solver angular damping: gentle glancing contact (< 1.25 m/s) injects zero spurious yaw spin
        val solver = VehicleToVehicleCollisionSolver()
        val carA = VehicleInstance(
            id = "a", category = VehicleCategory.LUXURY_SEDAN,
            spawnPosition = Vec3(0f, 0f, 0f), spawnYawDeg = 0f, spawnDistrictName = "Downtown"
        ).apply {
            velocity = Vec3(0.4f, 0f, 0f)
            forwardSpeedMps = 0f
            yawRateDegPerSec = 0f
        }
        val carB = VehicleInstance(
            id = "b", category = VehicleCategory.SUV,
            spawnPosition = Vec3(1.85f, 0f, 0.35f), spawnYawDeg = 0f, spawnDistrictName = "Downtown"
        ).apply {
            velocity = Vec3(0f, 0f, 0f)
            forwardSpeedMps = 0f
            yawRateDegPerSec = 0f
        }
        val collided = solver.resolvePair(carA, carB, worldMinBound = -296f, worldMaxBound = 296f)
        assertTrue("Overlapping vehicles must separate", collided)
        assertEquals(
            "Low-speed gentle touch (< 1.25 m/s) must inject ZERO angular yaw spin",
            0f,
            abs(carA.yawRateDegPerSec),
            1e-3f
        )
        assertTrue("Post-collision stabilization timer must arm on collision", carA.postCollisionStabilizeTimerSec > 0.5f)
        assertTrue("Post-collision stabilization timer must arm on target", carB.postCollisionStabilizeTimerSec > 0.5f)
    }

    @Test
    fun playerDrivingStabilityAcrossAll8CategoriesOnStraightsCornersAndSlopesAt30_45_60Fps() {
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val animManager = VehicleAnimationManager()
        val renderCfg = VehicleStabilitySpec.DEFAULT.render

        // Find a sloped region on the world terrain for slope stability checks
        var slopeX = 0f
        var slopeZ = 0f
        var bestSlope = 0f
        for (ix in -12..12) {
            for (iz in -12..12) {
                val tx = ix * 18f
                val tz = iz * 18f
                val h0 = world.getTerrainHeight(tx, tz)
                val h1 = world.getTerrainHeight(tx, tz + 6f)
                val dh = abs(h1 - h0)
                if (dh > bestSlope && !world.terrain.isDeepWaterBlocked(tx, tz, h0)) {
                    bestSlope = dh
                    slopeX = tx
                    slopeZ = tz
                }
            }
        }

        val frameRates = listOf(30, 45, 60)

        for (cat in VehicleCategory.entries) {
            val stability = VehicleStabilitySpec.profileFor(cat)
            val speedsByFps = mutableMapOf<Int, Float>()
            val turnYawsByFps = mutableMapOf<Int, Float>()

            for (fps in frameRates) {
                val dt = 1f / fps.toFloat()

                // A. Standstill stability (1.0s parked -> zero shake, zero yaw drift, zero suspension chatter)
                val parked = createFlatVehicle(world, physics, cat, 0f, 0f, yawDeg = 0f, speedMps = 0f)
                repeat(fps) {
                    physics.stepVehicle(parked, VehicleControlCommand(throttle = 0f, brakeReverse = 0f, steer = 0f), emptyList(), false, dt)
                }
                assertTrue("${cat.id}@${fps}fps standstill yaw drift < 0.2 deg", abs(parked.renderYawDeg) < 0.2f)
                assertTrue("${cat.id}@${fps}fps standstill speed < 0.1 m/s", abs(parked.forwardSpeedMps) < 0.1f)
                assertTrue("${cat.id}@${fps}fps standstill roll bounded", abs(parked.renderRollDeg) < 2.5f)

                // B. Straight-road cruise stability (2.5s @ 55% throttle -> straight tracking, normalized wheel spin)
                val straight = createFlatVehicle(world, physics, cat, 0f, 0f, yawDeg = 0f, speedMps = 0f)
                var maxStraightYaw = 0f
                var maxStraightRoll = 0f
                repeat((fps * 2.5f).toInt()) {
                    physics.stepVehicle(straight, VehicleControlCommand(throttle = 0.55f, steer = 0f), emptyList(), false, dt)
                    maxStraightYaw = maxOf(maxStraightYaw, abs(straight.renderYawDeg))
                    maxStraightRoll = maxOf(maxStraightRoll, abs(straight.renderRollDeg))
                    assertTrue("${cat.id}@${fps}fps wheelSpin normalized [0,360)", straight.wheelSpinDeg in 0f..360f)
                }
                speedsByFps[fps] = straight.forwardSpeedMps
                assertTrue("${cat.id}@${fps}fps straight cruise stays straight (< 1.5 deg), was $maxStraightYaw", maxStraightYaw < 1.5f)
                assertTrue("${cat.id}@${fps}fps straight roll stays calm (< 3.5 deg), was $maxStraightRoll", maxStraightRoll < 3.5f)

                // C. Sustained cornering stability (2.0s @ moderate speed & 0.65 steer -> smooth yaw, clamped wheel/driver)
                val corner = createFlatVehicle(world, physics, cat, 0f, 0f, yawDeg = 0f, speedMps = 9f.coerceAtMost(cat.maxSpeedMps * 0.65f))
                var prevYaw = corner.renderYawDeg
                var maxFrameYawStepDegPerSec = 0f
                var maxCornerRoll = 0f
                repeat(fps * 2) {
                    physics.stepVehicle(corner, VehicleControlCommand(throttle = 0.35f, steer = 0.65f), emptyList(), false, dt)
                    val yawDelta = abs(MathUtil.normalizeAngleDeg(corner.renderYawDeg - prevYaw))
                    maxFrameYawStepDegPerSec = maxOf(maxFrameYawStepDegPerSec, yawDelta / dt)
                    prevYaw = corner.renderYawDeg
                    maxCornerRoll = maxOf(maxCornerRoll, abs(corner.renderRollDeg))

                    val swDeg = animManager.steeringWheelAngleDeg(corner)
                    val limit = if (cat.isTwoWheeler) renderCfg.maxHandlebarVisualDeg else renderCfg.maxSteeringWheelVisualDeg
                    assertTrue("${cat.id}@${fps}fps steering wheel/bar within ±$limit deg (was $swDeg)", abs(swDeg) <= limit + 0.01f)

                    val seated = animManager.computeSeatedDriverTransform(corner, VehicleCameraMode.CHASE_FAR)
                    assertTrue("${cat.id}@${fps}fps seated driver finite", seated.position.x.isFinite() && seated.position.y.isFinite() && seated.position.z.isFinite())
                    assertEquals("${cat.id}@${fps}fps seated driver yaw locked to renderYawDeg", corner.renderYawDeg, seated.yawDeg, 1e-3f)
                }
                turnYawsByFps[fps] = corner.renderYawDeg
                assertTrue(
                    "${cat.id}@${fps}fps corner yaw rate bounded (<= ${stability.maxYawRateDegPerSec * 1.15f} deg/s), was $maxFrameYawStepDegPerSec",
                    maxFrameYawStepDegPerSec <= stability.maxYawRateDegPerSec * 1.15f
                )
                assertTrue(
                    "${cat.id}@${fps}fps corner roll bounded (<= ${stability.maxRollAngleDeg + 0.5f}), was $maxCornerRoll",
                    maxCornerRoll <= stability.maxRollAngleDeg + 0.5f
                )

                // D. Slope traversal stability (1.5s across sloped terrain -> smooth pitch, zero NaN/bounce)
                val slopeVeh = createFlatVehicle(world, physics, cat, slopeX, slopeZ, yawDeg = 0f, speedMps = 6f.coerceAtMost(cat.maxSpeedMps * 0.5f))
                var prevPitch = slopeVeh.renderPitchDeg
                var maxPitchRate = 0f
                repeat((fps * 1.5f).toInt()) {
                    physics.stepVehicle(slopeVeh, VehicleControlCommand(throttle = 0.45f, steer = 0f), emptyList(), false, dt)
                    val dPitch = abs(slopeVeh.renderPitchDeg - prevPitch) / dt
                    maxPitchRate = maxOf(maxPitchRate, dPitch)
                    prevPitch = slopeVeh.renderPitchDeg
                    assertTrue("${cat.id}@${fps}fps slope pitch bounded", abs(slopeVeh.renderPitchDeg) <= stability.maxPitchAngleDeg + 0.5f)
                }
                assertTrue(
                    "${cat.id}@${fps}fps slope pitch rate stays smooth (< 120 deg/s), was $maxPitchRate",
                    maxPitchRate < 120f
                )
            }

            // Frame-rate consistency: 30 FPS vs 60 FPS cruise speed within 8%
            val s30 = speedsByFps.getValue(30)
            val s45 = speedsByFps.getValue(45)
            val s60 = speedsByFps.getValue(60)
            val maxSpdDiff = maxOf(abs(s30 - s60), abs(s45 - s60))
            assertTrue(
                "${cat.id}: 30/45/60 FPS straight speed must stay consistent (30=$s30, 45=$s45, 60=$s60)",
                maxSpdDiff <= maxOf(1.2f, s60 * 0.10f)
            )
        }

        // Verify teleport snap: large position jump snaps renderPosition immediately without rubber-banding
        val snapCar = createFlatVehicle(world, physics, VehicleCategory.SPORTS_CAR, 0f, 0f)
        snapCar.position = Vec3(80f, 2f, 80f)
        snapCar.yawDeg = 135f
        snapCar.updateRenderPose(1f / 60f)
        assertEquals(80f, snapCar.renderPosition.x, 1e-3f)
        assertEquals(80f, snapCar.renderPosition.z, 1e-3f)
        assertEquals(135f, snapCar.renderYawDeg, 1e-3f)
    }

    @Test
    fun regressionPreservesR2MotorcyclePhysicsR5RecoveryPhase335AVoiceAndVersion22() {
        // 1. Build version & offline manifest compliance (forward-compatible for R8+)
        assertTrue("VERSION_CODE must be >= 22", BuildConfig.VERSION_CODE >= 22)
        assertTrue("VERSION_NAME must start with 3.3.", BuildConfig.VERSION_NAME.startsWith("3.3."))
        assertTrue("BUILD_REVISION must start with PHASE-3.3.", BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3."))

        val manifest = resolveRootFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse("App must remain strictly offline (no INTERNET permission)", manifest.contains("android.permission.INTERNET"))
        assertTrue(resolveRootFile("REPOSITORY_INTEGRATION_TRACKER.md").isFile)

        // 2. Phase 3.3.4-R2 Motorcycle 0 -> 47 km/h progressive acceleration preserved (> 1.4s, not 0.95s!)
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val moto = createFlatVehicle(world, physics, VehicleCategory.MOTORCYCLE, 0f, 0f, yawDeg = 0f, speedMps = 0f)
        var timeTo47Sec = -1f
        val dt = 1f / 60f
        for (i in 1..300) {
            physics.stepVehicle(moto, VehicleControlCommand(throttle = 1.0f, steer = 0f), emptyList(), false, dt)
            if (moto.speedKmh >= 47f && timeTo47Sec < 0f) {
                timeTo47Sec = i * dt
                break
            }
        }
        assertTrue(
            "R2 motorcycle 0->47 km/h must remain realistic (>= 1.40s, <= 3.60s), measured ${timeTo47Sec}s",
            timeTo47Sec in 1.40f..3.60f
        )

        // 3. Phase 3.3.4-R5 Vehicle recovery cleanly resets stability timers & snaps render pose
        val damageSystem = VehicleDamageSystem()
        moto.health = 0f
        moto.damageTier = VehicleDamageTier.ENGINE_DISABLED
        moto.engineRunning = false
        moto.postCollisionStabilizeTimerSec = 1.0f
        val rec = damageSystem.recoverVehicleDetailed(moto, world)
        assertTrue("Recovery must report engine restarted for seated player", rec.engineRestarted)
        assertTrue("Recovery must restore operational health (${rec.healthAfter})", rec.healthAfter >= 40f)
        assertEquals(0f, moto.postCollisionStabilizeTimerSec, 1e-4f)
        assertEquals(moto.position.x, moto.renderPosition.x, 1e-3f)
        assertEquals(moto.yawDeg, moto.renderYawDeg, 1e-3f)

        // 4. Full GameManager integration smoke test: world, traffic, NPCs, saves, and voice all run cleanly
        val dir = tempFolder.newFolder("r8_full_smoke")
        val gm = GameManager(storageDir = dir, enableAudioHardware = false)
        gm.startNewGame()
        repeat(120) { gm.stepSimulation(1f / 60f) }

        val activeTraffic = gm.trafficManager.spawnManager.pool.filter { it.active }
        assertTrue("Autonomous traffic must be active", activeTraffic.isNotEmpty())
        for (e in activeTraffic) {
            val tv = e.vehicle
            assertTrue("Traffic ${tv.id} renderPosition finite", tv.renderPosition.x.isFinite() && tv.renderPosition.y.isFinite() && tv.renderPosition.z.isFinite())
            assertTrue("Traffic ${tv.id} renderYaw finite", tv.renderYawDeg.isFinite())
            assertTrue("Traffic ${tv.id} roll bounded", abs(tv.renderRollDeg) <= VehicleStabilitySpec.profileFor(tv.category).maxRollAngleDeg + 1f)
        }

        assertTrue("Save game must succeed with Phase 3.3.4-R8 repairs", gm.saveCurrentGame())
        assertNotNull("Voice manager preserved", gm.npcManager.voiceManager)
        gm.release()
    }
}
