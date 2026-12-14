package com.example.game

import com.example.game.core.GameManager
import com.example.game.engine.PerformanceMonitor
import com.example.game.future.TrafficIncidentDispatchEvent
import com.example.game.future.TrafficIncidentListener
import com.example.game.math.Vec3
import com.example.game.settings.GameSettings
import com.example.game.settings.QualityTier
import com.example.game.settings.SettingsManager
import com.example.game.traffic.DistrictTrafficProfile
import com.example.game.traffic.IntersectionManager
import com.example.game.traffic.TrafficDriverState
import com.example.game.traffic.TrafficLaneManager
import com.example.game.traffic.TrafficManager
import com.example.game.traffic.TrafficPersistenceManager
import com.example.game.traffic.TrafficSignalColor
import com.example.game.traffic.TrafficSignalManager
import com.example.game.traffic.TrafficSpawnManager
import com.example.game.traffic.TrafficTurnType
import com.example.game.vehicle.VehicleAudioManager
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleController
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleOccupancyState
import com.example.game.vehicle.VehiclePhysicsSystem
import com.example.game.world.DistrictId
import com.example.game.world.IntersectionType
import com.example.game.world.RoadType
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.sqrt

/**
 * Phase 3.2 Automated Verification Suite — Autonomous Vehicles, Intelligent Traffic & Road Simulation:
 * 1. Directed lane graph integrity across all 37 road segments & 8 districts, right-hand separation,
 *    multi-lane adjacency, bicycle/heavy filtering, roundabout arcs & dead-end U-turns
 * 2. Authoritative TrafficSignalManager strict mutual exclusion (NS vs EW) & pedestrian walk sync
 * 3. IntersectionManager box reservations, roundabout circulating priority, anti-gridlock exit checks & deadlock recovery
 * 4. TrafficDriverAI red-light stops, IDM car-following gaps, pedestrian/player emergency braking & lane changes
 * 5. TrafficSpawnManager budgets (6/12/20/30), adaptive scaling, all 8 categories & strict spawn clearance
 * 6. TrafficParkingManager validated spots across districts, exclusive reservation/occupancy & stale cleanup
 * 7. VehicleOccupancyState enforcement: blocks hijacking NPC_CONTROLLED traffic, allows EMPTY/PARKED entry
 * 8. TrafficIncidentManager impact damage, hazards, blocked-segment GPS rerouting & future dispatch hook
 * 9. Integrated GameManager simulation stability, LOD, diagnostics & congestion map overlay
 * 10. Settings v6->v7 migration, traffic_state persistence round-trip & strict offline zero-INTERNET compliance
 */
class Phase32AutonomousTrafficTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun assetLoader(path: String): ByteArray? {
        val candidates = listOf(
            File("src/main/assets/$path"),
            File("app/src/main/assets/$path")
        )
        return candidates.firstOrNull { it.exists() }?.readBytes()
    }

    private fun resolveManifestFile(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate AndroidManifest.xml")
    }

    @Test
    fun `directed lane graph covers all road segments and 8 districts with right-hand separation and valid continuations`() {
        val world = WorldManager()
        val laneMgr = TrafficLaneManager.fromWorld(world)

        assertTrue("Lane graph integrity check must pass", laneMgr.verifyLaneGraphIntegrity())
        assertTrue("Expected rich directed lane set (>= 70 lanes, actual=${laneMgr.lanes.size})", laneMgr.lanes.size >= 70)

        // Every road segment must have both forward and reverse lanes cleanly separated laterally (no head-on overlap)
        for (seg in world.roadNetwork.segments) {
            val segLanes = laneMgr.getLanesForSegment(seg.id)
            assertTrue("Segment ${seg.id} must have >= 2 directional lanes", segLanes.size >= 2)
            val fwd = segLanes.filter { it.laneId.contains("_fwd_") }
            val rev = segLanes.filter { it.laneId.contains("_rev_") }
            assertTrue("Segment ${seg.id} missing forward lane", fwd.isNotEmpty())
            assertTrue("Segment ${seg.id} missing reverse lane", rev.isNotEmpty())

            val fMid = fwd.first().sampleCenterline(fwd.first().lengthMeters * 0.5f)
            val rMid = rev.first().sampleCenterline(rev.first().lengthMeters * 0.5f)
            val sep = sqrt((fMid.x - rMid.x) * (fMid.x - rMid.x) + (fMid.z - rMid.z) * (fMid.z - rMid.z))
            assertTrue("Opposing lanes on ${seg.id} must be laterally separated (sep=$sep)", sep >= 2.0f)
        }

        // All 8 city districts represented
        val laneDistricts = laneMgr.lanes.map { it.district }.toSet()
        assertEquals("All 8 districts must have traffic lanes", DistrictId.entries.size, laneDistricts.size)

        // Multi-lane roads link adjacent left/right lanes for lane changing and overtaking
        val multiLanes = laneMgr.lanes.filter { it.sameDirLaneCount >= 2 }
        assertTrue("City must contain multi-lane arterials/highways", multiLanes.isNotEmpty())
        assertTrue("Multi-lane inner lanes must link adjacent right lane", multiLanes.any { it.adjacentRightLaneId != null })
        assertTrue("Multi-lane outer lanes must link adjacent left lane", multiLanes.any { it.adjacentLeftLaneId != null })

        // Category filtering: bicycles prohibited on highways/ramps; heavy vehicles prohibited on dirt roads
        val highwayLanes = laneMgr.lanes.filter { it.isHighway || it.isRamp }
        assertTrue(highwayLanes.isNotEmpty())
        assertTrue(highwayLanes.all { !it.isCategoryAllowed(VehicleCategory.BICYCLE) })
        val dirtLanes = laneMgr.lanes.filter { it.roadType == RoadType.DIRT_ROAD }
        assertTrue(dirtLanes.isNotEmpty())
        assertTrue(dirtLanes.all { !it.isCategoryAllowed(VehicleCategory.DELIVERY_VAN) })

        // Roundabout turn Bezier evaluation stays finite and swings smoothly
        val rbLane = laneMgr.lanes.firstOrNull { it.isRoundabout && it.connectedLaneIds.isNotEmpty() }
        assertNotNull("World must contain roundabout approach lanes", rbLane)
        val rbNext = laneMgr.getLane(rbLane!!.connectedLaneIds.first())!!
        val ctrl = laneMgr.computeTurnControlPoint(rbLane, rbNext)
        val (midPos, midTan) = laneMgr.evaluateBezierTurn(rbLane.endPos, ctrl, rbNext.startPos, 0.5f)
        assertTrue(midPos.x.isFinite() && midPos.y.isFinite() && midPos.z.isFinite())
        assertTrue(midTan.x.isFinite() && midTan.z.isFinite())

        world.streamer.shutdown()
    }

    @Test
    fun `authoritative traffic signals enforce strict mutual exclusion across full cycles and sync pedestrians`() {
        val world = WorldManager()
        val sigMgr = TrafficSignalManager(world.roadNetwork)

        assertTrue("City must have signalized intersections", sigMgr.controllers.isNotEmpty())

        val seenNs = mutableSetOf<TrafficSignalColor>()
        val seenEw = mutableSetOf<TrafficSignalColor>()
        var sawAllRed = false
        var sawPedWalkNs = false
        var sawPedWalkEw = false

        val centerCtrl = sigMgr.controllers["n_center"] ?: sigMgr.controllers.values.first()
        val totalSweepSteps = ((sigMgr.fullCycleDurationSec * 2f) / 0.1f).toInt()
        for (step in 0..totalSweepSteps) {
            sigMgr.update(0.1f)
            assertTrue(
                "Mutual exclusion violated at t=${sigMgr.elapsedTimeSec}s!",
                sigMgr.verifyMutualExclusionInvariant()
            )
            seenNs.add(centerCtrl.nsColor)
            seenEw.add(centerCtrl.ewColor)
            if (centerCtrl.nsColor == TrafficSignalColor.RED && centerCtrl.ewColor == TrafficSignalColor.RED) {
                sawAllRed = true
            }
            if (centerCtrl.pedWalkNS) {
                sawPedWalkNs = true
                assertFalse("NS and EW pedestrian walk must never be green simultaneously", centerCtrl.pedWalkEW)
                assertEquals(TrafficSignalColor.GREEN, centerCtrl.nsColor)
                assertTrue(sigMgr.isPedestrianWalkGreenAt(centerCtrl.x, centerCtrl.z, walkAxisNS = true))
            }
            if (centerCtrl.pedWalkEW) {
                sawPedWalkEw = true
                assertFalse("NS and EW pedestrian walk must never be green simultaneously", centerCtrl.pedWalkNS)
                assertEquals(TrafficSignalColor.GREEN, centerCtrl.ewColor)
                assertTrue(sigMgr.isPedestrianWalkGreenAt(centerCtrl.x, centerCtrl.z, walkAxisNS = false))
            }
            // Renderer 3D bulb query parity
            assertEquals(
                centerCtrl.nsColor,
                sigMgr.getSignalColorForWorldLight(centerCtrl.x + 2f, centerCtrl.z + 2f, axisNS = true)
            )
            assertEquals(
                centerCtrl.ewColor,
                sigMgr.getSignalColorForWorldLight(centerCtrl.x + 2f, centerCtrl.z + 2f, axisNS = false)
            )
        }

        assertEquals(setOf(TrafficSignalColor.GREEN, TrafficSignalColor.YELLOW, TrafficSignalColor.RED), seenNs)
        assertEquals(setOf(TrafficSignalColor.GREEN, TrafficSignalColor.YELLOW, TrafficSignalColor.RED), seenEw)
        assertTrue("Signal cycle must include ALL_RED clearance phase", sawAllRed)
        assertTrue("Pedestrian NS WALK phase must occur", sawPedWalkNs)
        assertTrue("Pedestrian EW WALK phase must occur", sawPedWalkEw)

        world.streamer.shutdown()
    }

    @Test
    fun `intersection manager enforces red lights, anti-gridlock, roundabout priority and deadlock recovery`() {
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val trafficMgr = TrafficManager(world, physics, filesDir = null)
        val laneMgr = trafficMgr.laneManager
        val sigMgr = trafficMgr.signalManager
        val intMgr = trafficMgr.intersectionManager

        // 1. Signalized intersection: force n_center EW axis to RED while NS is GREEN
        sigMgr.reset(1.0f) // t=1s -> n_center NS GREEN, EW RED
        val ewLaneToCenter = laneMgr.getIncomingLanes("n_center").first { !it.axisNS }
        val ewNext = laneMgr.getLane(ewLaneToCenter.connectedLaneIds.first())!!
        val e1 = trafficMgr.spawnManager.pool[0].apply {
            active = true
            laneProgressMeters = ewLaneToCenter.lengthMeters - 5f
        }
        val redDecision = intMgr.canEnterIntersection(e1, ewLaneToCenter, ewNext, TrafficTurnType.STRAIGHT, false)
        assertEquals(IntersectionManager.EntryDecision.STOP_RED, redDecision)

        // 2. Anti-gridlock: even on GREEN, blocked exit lane prevents blocking the box
        val nsLaneToCenter = laneMgr.getIncomingLanes("n_center").first { it.axisNS }
        val nsNext = laneMgr.getLane(nsLaneToCenter.connectedLaneIds.first())!!
        e1.stuckTimerSec = 0f
        val blockedExitDecision = intMgr.canEnterIntersection(e1, nsLaneToCenter, nsNext, TrafficTurnType.STRAIGHT, exitLaneCongestedNearEntry = true)
        assertEquals(IntersectionManager.EntryDecision.YIELD_EXIT_BLOCKED, blockedExitDecision)

        // 3. Roundabout circulating priority: 2 vehicles inside -> 3rd entering vehicle yields
        val rbNode = world.roadNetwork.nodes.values.first { it.type == IntersectionType.ROUNDABOUT }
        val rbIncoming = laneMgr.getIncomingLanes(rbNode.id)
        assertTrue(rbIncoming.size >= 2)
        val rbA = rbIncoming[0]
        val rbANext = laneMgr.getLane(rbA.connectedLaneIds.first())!!
        val rbB = rbIncoming[1]
        val rbBNext = laneMgr.getLane(rbB.connectedLaneIds.first())!!
        val e2 = trafficMgr.spawnManager.pool[1].apply { active = true }
        val e3 = trafficMgr.spawnManager.pool[2].apply { active = true }
        intMgr.acquireReservation(e1, rbA, rbANext, TrafficTurnType.STRAIGHT)
        intMgr.acquireReservation(e2, rbA, rbANext, TrafficTurnType.STRAIGHT)
        val rbYield = intMgr.canEnterIntersection(e3, rbB, rbBNext, TrafficTurnType.STRAIGHT, false)
        assertEquals(IntersectionManager.EntryDecision.YIELD_TRAFFIC, rbYield)

        // 4. Deterministic deadlock detection & recovery at an unsignalized junction
        val unsigNode = world.roadNetwork.nodes.values.first { !it.hasTrafficLights }
        val waitA = trafficMgr.spawnManager.pool[3].apply {
            active = true
            driverState = TrafficDriverState.YIELD
            intersectionNodeId = unsigNode.id
            stateTimerSec = 5.0f
            vehicle.forwardSpeedMps = 0f
        }
        val waitB = trafficMgr.spawnManager.pool[4].apply {
            active = true
            driverState = TrafficDriverState.YIELD
            intersectionNodeId = unsigNode.id
            stateTimerSec = 4.2f
            vehicle.forwardSpeedMps = 0f
        }
        val beforeRecoveries = intMgr.deadlockRecoveriesTotal
        repeat(30) {
            intMgr.detectAndResolveDeadlocks(0.1f, listOf(waitA, waitB))
        }
        assertTrue("Deadlock recovery must trigger and resolve stuck unsignalized junction", intMgr.deadlockRecoveriesTotal > beforeRecoveries)

        trafficMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `traffic driver AI obeys red lights, yields to pedestrians and players, and changes lanes around slow leaders`() {
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val trafficMgr = TrafficManager(world, physics, filesDir = null)
        val laneMgr = trafficMgr.laneManager
        val sigMgr = trafficMgr.signalManager
        val ai = trafficMgr.driverAI

        // 1. Approaching RED traffic light -> must transition to STOP_FOR_RED_LIGHT with strong braking
        sigMgr.reset(1.0f) // n_center EW is RED
        val ewLane = laneMgr.getIncomingLanes("n_center").first { !it.axisNS }
        val entity = trafficMgr.spawnManager.pool[0].apply {
            resetForPool()
            active = true
            currentLaneId = ewLane.laneId
            laneProgressMeters = (ewLane.lengthMeters - 10f).coerceAtLeast(1f)
            val p = ewLane.sampleCenterline(laneProgressMeters)
            vehicle.position = p
            vehicle.yawDeg = ewLane.yawDeg
            vehicle.forwardSpeedMps = 9.0f
            vehicle.occupancyState = VehicleOccupancyState.NPC_CONTROLLED
        }
        trafficMgr.perceptionSystem.rebuildSpatialIndex(listOf(entity.vehicle), emptyList())
        ai.updateDriver(
            entity = entity,
            dt = 0.05f,
            playerPos = Vec3(250f, 0f, 250f),
            playerInVehicle = false,
            playerHornActive = false,
            blockedSegmentIds = emptySet(),
            parkingSpotProvider = { null },
            tickSalt = 1
        )
        assertEquals(TrafficDriverState.STOP_FOR_RED_LIGHT, entity.driverState)
        assertTrue("Driver must brake for red light (brake=${entity.desiredBrake})", entity.desiredBrake > 0.35f)
        assertEquals(0f, entity.desiredThrottle, 0.01f)

        // 2. Player stepping directly ahead on foot -> REACT_TO_PLAYER emergency stop
        val clearLane = laneMgr.lanes.first { !it.hasTrafficLight && it.lengthMeters > 45f }
        entity.resetForPool()
        entity.active = true
        entity.currentLaneId = clearLane.laneId
        entity.laneProgressMeters = 12f
        val carPos = clearLane.sampleCenterline(12f)
        entity.vehicle.position = carPos
        entity.vehicle.yawDeg = clearLane.yawDeg
        entity.vehicle.forwardSpeedMps = 10f
        val playerAhead = clearLane.sampleCenterline(18.5f)
        trafficMgr.perceptionSystem.rebuildSpatialIndex(listOf(entity.vehicle), emptyList())
        ai.updateDriver(
            entity = entity,
            dt = 0.05f,
            playerPos = playerAhead,
            playerInVehicle = false,
            playerHornActive = false,
            blockedSegmentIds = emptySet(),
            parkingSpotProvider = { null },
            tickSalt = 2
        )
        assertEquals(TrafficDriverState.REACT_TO_PLAYER, entity.driverState)
        assertTrue("Driver must brake strongly for player on road", entity.desiredBrake >= 0.9f)

        // 3. Multi-lane changing / overtaking around a slow leader when adjacent lane is clear
        val multiLane = laneMgr.lanes.first { it.sameDirLaneCount >= 2 && it.adjacentLeftLaneId != null && it.lengthMeters > 60f }
        entity.resetForPool()
        entity.active = true
        entity.currentLaneId = multiLane.laneId
        entity.laneProgressMeters = 18f
        entity.vehicle.position = multiLane.sampleCenterline(18f)
        entity.vehicle.yawDeg = multiLane.yawDeg
        entity.vehicle.forwardSpeedMps = 10f
        entity.driverProfile = entity.driverProfile.copy(laneChangeWillingness = 0.9f)

        val slowLeader = VehicleInstance(
            id = "slow_leader_test",
            category = VehicleCategory.DELIVERY_VAN,
            spawnPosition = multiLane.sampleCenterline(34f),
            spawnYawDeg = multiLane.yawDeg,
            spawnDistrictName = multiLane.district.displayName
        ).apply {
            forwardSpeedMps = 2.0f // much slower than multi-lane limit
        }
        trafficMgr.perceptionSystem.rebuildSpatialIndex(listOf(entity.vehicle, slowLeader), emptyList())
        ai.updateDriver(
            entity = entity,
            dt = 0.05f,
            playerPos = Vec3(250f, 0f, 250f),
            playerInVehicle = false,
            playerHornActive = false,
            blockedSegmentIds = emptySet(),
            parkingSpotProvider = { null },
            tickSalt = 3
        )
        assertTrue(
            "Driver should initiate OVERTAKE or CHANGE_LANE into clear adjacent lane (actual=${entity.driverState})",
            entity.driverState == TrafficDriverState.OVERTAKE || entity.driverState == TrafficDriverState.CHANGE_LANE
        )
        assertNotNull("Target adjacent lane must be selected", entity.targetLaneId)
        assertTrue("Left turn indicator must activate when changing to left lane", entity.wantsLeftIndicator)

        trafficMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `traffic spawn manager respects density budgets, all 8 categories across districts and safe spawn clearance`() {
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val trafficMgr = TrafficManager(world, physics, filesDir = null)
        val spawner = trafficMgr.spawnManager

        // Budget tiers
        assertEquals(6, TrafficSpawnManager.budgetForDensityTier(QualityTier.LOW))
        assertEquals(12, TrafficSpawnManager.budgetForDensityTier(QualityTier.MEDIUM))
        assertEquals(20, TrafficSpawnManager.budgetForDensityTier(QualityTier.HIGH))
        assertEquals(30, TrafficSpawnManager.budgetForDensityTier(QualityTier.ULTRA))

        // Adaptive scaling reduces budget smoothly
        val fullBudget = spawner.computeEffectiveBudget(QualityTier.HIGH, 1.0f, true, DistrictId.SUNSET_DISTRICT)
        val throttledBudget = spawner.computeEffectiveBudget(QualityTier.HIGH, 0.55f, true, DistrictId.SUNSET_DISTRICT)
        assertTrue("Adaptive throttling must lower traffic budget ($throttledBudget < $fullBudget)", throttledBudget < fullBudget)

        // All 8 vehicle categories are selectable across the 8 district traffic profiles
        val allSelectableCategories = mutableSetOf<VehicleCategory>()
        for (district in DistrictId.entries) {
            val profile = DistrictTrafficProfile.forDistrict(district)
            for (i in 0 until 40) {
                allSelectableCategories.add(profile.pickCategory(i / 40f, allowBicycles = true, allowHeavy = true))
            }
        }
        assertEquals("All 8 vehicle categories must appear across districts", VehicleCategory.entries.toSet(), allSelectableCategories)

        // Initial spawn places safe, non-overlapping traffic away from immediate player bubble
        val playerPos = WorldManager.DEFAULT_SPAWN_POS
        trafficMgr.initializeWorldTraffic(
            playerPos = playerPos,
            cameraPos = Vec3(playerPos.x, playerPos.y + 2f, playerPos.z - 6f),
            cameraYawDeg = 0f,
            worldVehicles = emptyList(),
            pedestrians = emptyList(),
            settings = GameSettings(trafficDensity = QualityTier.MEDIUM),
            playerAppearance = null,
            restorePersisted = false
        )
        val active = spawner.pool.filter { it.active }
        assertTrue("Should spawn multiple autonomous vehicles (actual=${active.size})", active.size >= 6)
        assertTrue("Active count must never exceed pool size", active.size <= TrafficSpawnManager.MAX_POOL_SIZE)

        for (i in active.indices) {
            val a = active[i]
            val pDist = sqrt(
                (a.vehicle.position.x - playerPos.x) * (a.vehicle.position.x - playerPos.x) +
                    (a.vehicle.position.z - playerPos.z) * (a.vehicle.position.z - playerPos.z)
            )
            assertTrue("Traffic vehicle spawned too close to player ($pDist m)", pDist >= TrafficSpawnManager.MIN_SPAWN_DIST_FROM_PLAYER - 0.5f)
            assertFalse(
                "Traffic vehicle spawned in deep water",
                world.terrain.isDeepWaterBlocked(a.vehicle.position.x, a.vehicle.position.z, a.vehicle.position.y)
            )
            assertEquals(VehicleOccupancyState.NPC_CONTROLLED, a.vehicle.occupancyState)
            for (j in i + 1 until active.size) {
                val b = active[j]
                val sep = sqrt(
                    (a.vehicle.position.x - b.vehicle.position.x) * (a.vehicle.position.x - b.vehicle.position.x) +
                        (a.vehicle.position.z - b.vehicle.position.z) * (a.vehicle.position.z - b.vehicle.position.z)
                )
                assertTrue("Traffic vehicles ${a.trafficId} & ${b.trafficId} overlap at spawn ($sep m)", sep >= 8.0f)
            }
        }

        trafficMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `validated parking spots cover city districts with exclusive reservation and stale cleanup`() {
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val trafficMgr = TrafficManager(world, physics, filesDir = null)
        val parking = trafficMgr.parkingManager

        assertTrue("City must have validated parking bays (>= 12, actual=${parking.spots.size})", parking.spots.size >= 12)
        val districtsWithParking = parking.spots.map { it.district }.toSet()
        assertTrue("Parking bays must span multiple districts (actual=${districtsWithParking.size})", districtsWithParking.size >= 4)

        for (spot in parking.spots) {
            assertFalse(
                "Parking spot ${spot.spotId} sits in deep water",
                world.terrain.isDeepWaterBlocked(spot.position.x, spot.position.z, spot.position.y)
            )
            assertNotNull("Parking spot ${spot.spotId} must link to valid TrafficLane", trafficMgr.laneManager.getLane(spot.linkedLaneId))
        }

        val spot = parking.spots.first()
        assertTrue(spot.isAvailable)
        spot.reservedByTrafficId = 7
        assertFalse(spot.isAvailable)
        parking.markOccupied(spot.spotId, 7)
        assertEquals(7, spot.occupiedByTrafficId)
        assertEquals(1, parking.countOccupied())

        // Stale cleanup when trafficId 7 is no longer active
        parking.updateReservations(1.0f, activeTrafficIds = emptySet())
        assertTrue("Inactive vehicle occupancy must release cleanly", spot.isAvailable)
        assertEquals(0, parking.countOccupied())

        trafficMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `explicit vehicle occupancy states block hijacking NPC-controlled traffic while allowing parked vehicle entry`() {
        val audio = VehicleAudioManager(enableHardwarePlayback = false)
        val controller = VehicleController(audio)

        val npcDrivenCar = VehicleInstance(
            id = "traffic_npc_driven",
            category = VehicleCategory.LUXURY_SEDAN,
            spawnPosition = Vec3(0f, 0f, 0f),
            spawnYawDeg = 0f,
            spawnDistrictName = DistrictId.SUNSET_DISTRICT.displayName
        ).apply {
            isTrafficVehicle = true
            occupancyState = VehicleOccupancyState.NPC_CONTROLLED
            driverNpcId = 9001
        }
        assertFalse("NPC_CONTROLLED traffic vehicle must not be enterable by player (no hijacking in Phase 3.2)", npcDrivenCar.isEnterableByPlayer)
        assertEquals(null, controller.findNearestEnterableVehicle(Vec3(1.5f, 0f, 0f), listOf(npcDrivenCar)))
        assertFalse("Player must not hijack an NPC-controlled vehicle", controller.requestEnter(npcDrivenCar))

        val parkedCar = VehicleInstance(
            id = "parked_civilian_car",
            category = VehicleCategory.COMPACT_HATCHBACK,
            spawnPosition = Vec3(0f, 0f, 0f),
            spawnYawDeg = 0f,
            spawnDistrictName = DistrictId.SUNSET_DISTRICT.displayName
        ).apply {
            occupancyState = VehicleOccupancyState.PARKED
        }
        assertTrue("PARKED vehicle must be enterable by player", parkedCar.isEnterableByPlayer)
        assertEquals(parkedCar, controller.findNearestEnterableVehicle(Vec3(1.5f, 0f, 0f), listOf(parkedCar)))
        assertTrue("Player must be able to enter a parked vehicle", controller.requestEnter(parkedCar))
        assertEquals(VehicleOccupancyState.PLAYER_CONTROLLED, parkedCar.occupancyState)

        audio.release()
    }

    @Test
    fun `incident manager applies damage, hazard lights, blocked-segment GPS rerouting and future dispatch hooks`() {
        val world = WorldManager()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val trafficMgr = TrafficManager(world, physics, filesDir = null)
        val incMgr = trafficMgr.incidentManager

        val receivedEvents = mutableListOf<TrafficIncidentDispatchEvent>()
        incMgr.addIncidentListener(object : TrafficIncidentListener {
            override fun onTrafficIncident(event: TrafficIncidentDispatchEvent) {
                receivedEvents.add(event)
            }
        })

        val lane = trafficMgr.laneManager.lanes.first { it.lengthMeters > 30f }
        val entity = trafficMgr.spawnManager.pool[0].apply {
            resetForPool()
            active = true
            currentLaneId = lane.laneId
            vehicle.position = lane.sampleCenterline(lane.lengthMeters * 0.5f)
            vehicle.health = 100f
        }

        val recorded = incMgr.recordVehicleImpact(entity, impactSpeedMps = 11.5f, involvedPlayer = true, elapsedWorldSec = 42.5f)
        assertTrue("Impact above threshold must be recorded", recorded)
        assertTrue("Vehicle health must decrease after collision", entity.vehicle.health < 100f)
        assertTrue("Hazard lights must activate on collision", entity.vehicle.hazardsOn)
        assertEquals(TrafficDriverState.HANDLE_COLLISION, entity.driverState)
        assertTrue("Blocked segment ID must be registered", incMgr.getBlockedSegmentIds().contains(lane.roadSegmentId))
        assertEquals("Future emergency dispatch hook must receive event", 1, receivedEvents.size)
        assertTrue(receivedEvents.first().involvedPlayer)

        // Verify RoadNetworkGraph.computeRoute respects congestion/blocked segment weight multipliers
        val origin = Vec3(0f, 0f, -190f)
        val dest = Vec3(0f, 0f, 128f)
        val baseRoute = world.roadNetwork.computeRoute(origin, dest)
        assertNotNull(baseRoute)
        assertTrue(baseRoute!!.waypoints.size >= 2)
        // Heavily penalize central north-south corridor segments so GPS takes a detour around them
        val centralNsSegments = world.roadNetwork.segments
            .filter { kotlin.math.abs(it.start.x) < 12f && kotlin.math.abs(it.end.x) < 12f }
            .associate { it.id to 50.0f }
        assertTrue("Expected central N-S corridor segments", centralNsSegments.isNotEmpty())
        val rerouted = world.roadNetwork.computeRoute(
            startPos = origin,
            targetPos = dest,
            segmentWeightMultipliers = centralNsSegments
        )
        assertNotNull(rerouted)
        assertTrue(
            "GPS routing should detour around heavily congested/blocked central corridor (base=${baseRoute.totalDistanceMeters}m, rerouted=${rerouted!!.totalDistanceMeters}m)",
            rerouted.waypoints != baseRoute.waypoints && rerouted.totalDistanceMeters > baseRoute.totalDistanceMeters
        )

        trafficMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `integrated GameManager simulation runs autonomous traffic, LOD, diagnostics and congestion overlay cleanly`() {
        val dir = tempFolder.newFolder("traffic_sim_test")
        val gm = GameManager(dir, ::assetLoader, enableAudioHardware = false)
        gm.startNewGame()

        val initialPositions = gm.trafficManager.activeEntities
            .filter { it.active }
            .associate { it.trafficId to it.vehicle.position }
        assertTrue("GameManager startNewGame must populate autonomous traffic", initialPositions.isNotEmpty())

        // Step 150 frames (2.5 simulated seconds)
        repeat(150) { gm.stepSimulation(1f / 60f) }

        val activeNow = gm.trafficManager.activeEntities.filter { it.active }
        assertTrue("Autonomous traffic must remain active across simulation", activeNow.isNotEmpty())

        var movedCount = 0
        for (e in activeNow) {
            val p = e.vehicle.position
            assertTrue("Traffic vehicle coords must stay finite", p.x.isFinite() && p.y.isFinite() && p.z.isFinite())
            val groundY = gm.worldManager.getTerrainHeight(p.x, p.z)
            assertTrue("Traffic vehicle must not fall beneath terrain (y=${p.y}, ground=$groundY)", p.y >= groundY - 0.5f)
            val startP = initialPositions[e.trafficId]
            if (startP != null) {
                val moved = sqrt((p.x - startP.x) * (p.x - startP.x) + (p.z - startP.z) * (p.z - startP.z))
                if (moved > 1.0f) movedCount++
            }
        }
        assertTrue("Autonomous traffic vehicles must actually drive along road lanes (moved=$movedCount)", movedCount >= 3)

        val diag = gm.trafficDiagnostics.value
        assertTrue("Diagnostics must report active vehicles", diag.activeVehicles >= 4)
        assertTrue("Diagnostics must report directed lanes", diag.laneCount >= 70)
        assertTrue("Diagnostics must report signalized intersections", diag.signalizedIntersectionCount >= 4)
        assertTrue("Diagnostics must report parking spots", diag.parkingSpotTotal >= 12)

        val overlay = gm.trafficMapOverlay.value
        assertTrue("Map overlay must populate road congestion segments", overlay.segments.isNotEmpty())
        assertTrue("Map overlay must populate live traffic vehicle blips", overlay.vehicles.isNotEmpty())

        val perfMon = PerformanceMonitor()
        assertEquals(1.0f, perfMon.currentBudget.trafficDensityMultiplier, 0.001f)

        gm.release()
    }

    @Test
    fun `settings v6-to-v7 migration, traffic persistence round-trip and strict zero-INTERNET offline compliance`() {
        val dir = tempFolder.newFolder("traffic_persist_v7_test")

        // 1. Settings v6 -> v7 backward-compatible migration
        File(dir, "settings.json").writeText(
            """
            {
              "schemaVersion": 6,
              "graphicsQuality": "HIGH",
              "frameRateLimit": "FPS_60",
              "adaptiveResolution": true,
              "npcPopulationDensity": "HIGH",
              "showNpcDiagnostics": false
            }
            """.trimIndent()
        )
        val settingsMgr = SettingsManager(dir)
        val migrated = settingsMgr.current
        assertEquals(QualityTier.HIGH, migrated.trafficDensity)
        assertTrue("Adaptive traffic density must default to ON", migrated.adaptiveTrafficDensity)
        assertTrue("Traffic audio must default to ON", migrated.trafficAudioEnabled)
        assertTrue("Map traffic congestion overlay must default to ON", migrated.showMapTrafficCongestion)
        assertFalse("Developer traffic diagnostics overlay must default to OFF", migrated.showTrafficDiagnostics)

        settingsMgr.update {
            it.copy(
                trafficDensity = QualityTier.ULTRA,
                adaptiveTrafficDensity = false,
                trafficAudioEnabled = false,
                showMapTrafficCongestion = false,
                showTrafficDiagnostics = true
            )
        }
        val reloaded = SettingsManager(dir).current
        assertEquals(QualityTier.ULTRA, reloaded.trafficDensity)
        assertFalse(reloaded.adaptiveTrafficDensity)
        assertFalse(reloaded.trafficAudioEnabled)
        assertFalse(reloaded.showMapTrafficCongestion)
        assertTrue(reloaded.showTrafficDiagnostics)

        // 2. TrafficPersistenceManager atomic round-trip
        val persist = TrafficPersistenceManager(dir)
        assertTrue(persist.saveState(signalClockSec = 123.5f, spawnSeed = 9876, deadlockRecoveries = 3))
        val loaded = persist.loadState()
        assertNotNull(loaded)
        assertEquals(123.5f, loaded!!.signalClockSec, 0.01f)
        assertEquals(9876, loaded.spawnSeed)
        assertEquals(3, loaded.deadlockRecoveries)

        // 3. Strictly 100% offline — zero INTERNET permission
        val manifest = resolveManifestFile().readText()
        assertFalse("Phase 3.2 must stay 100% offline with zero INTERNET permission", manifest.contains("android.permission.INTERNET"))
    }
}
