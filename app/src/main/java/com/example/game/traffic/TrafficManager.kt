package com.example.game.traffic

import com.example.game.future.NpcTrafficCrosswalkCoordinator
import com.example.game.future.TrafficManager as FutureTrafficManagerContract
import com.example.game.math.Vec3
import com.example.game.npc.NpcInstance
import com.example.game.player.CharacterAppearance
import com.example.game.settings.GameSettings
import com.example.game.settings.QualityTier
import com.example.game.vehicle.VehicleAudioManager
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehiclePhysicsSystem
import com.example.game.world.SectorId
import com.example.game.world.WorldManager
import java.io.File
import kotlin.math.abs

/**
 * Top-Level Phase 3.2 Autonomous Traffic & Road Simulation Orchestrator.
 *
 * Coordinates:
 * - Directed lane graph (`TrafficLaneManager`) across all 37 road segments & 8 districts
 * - Single authoritative traffic signals (`TrafficSignalManager`) shared with pedestrians & 3D lights
 * - Intersection occupancy, roundabouts & deadlock recovery (`IntersectionManager`)
 * - Lane-level A* routing (`TrafficNavigationSystem`) & spatial-hash perception (`TrafficPerceptionSystem`)
 * - Offline IDM + 21-state FSM driving AI (`TrafficDriverAI`)
 * - Validated parking (`TrafficParkingManager`), incidents (`TrafficIncidentManager`),
 *   and NEAR-physics / MID-FAR kinematic vehicle controller (`TrafficVehicleController`)
 * - 4-tier LOD + camera frustum culling (`TrafficLodManager`) & 36-sector pooled streaming (`TrafficSpawnManager`)
 * - Real-time road congestion scoring (feeding player GPS rerouting + Map congestion overlay)
 * - Distance-attenuated spatial traffic audio & optional developer traffic diagnostics
 */
class TrafficManager(
    private val world: WorldManager,
    physicsSystem: VehiclePhysicsSystem,
    filesDir: File? = null
) : FutureTrafficManagerContract, NpcTrafficCrosswalkCoordinator {

    val laneManager = TrafficLaneManager.fromWorld(world)
    val signalManager = TrafficSignalManager(world.roadNetwork)
    val intersectionManager = IntersectionManager(world.roadNetwork, signalManager)
    val navigationSystem = TrafficNavigationSystem(laneManager)
    val perceptionSystem = TrafficPerceptionSystem(laneManager)
    val parkingManager = TrafficParkingManager(world, laneManager)
    val incidentManager = TrafficIncidentManager(laneManager)
    val driverAI = TrafficDriverAI(
        laneManager = laneManager,
        signalManager = signalManager,
        intersectionManager = intersectionManager,
        navigationSystem = navigationSystem,
        perceptionSystem = perceptionSystem
    )
    val vehicleController = TrafficVehicleController(
        world = world,
        laneManager = laneManager,
        intersectionManager = intersectionManager,
        parkingManager = parkingManager,
        incidentManager = incidentManager,
        physicsSystem = physicsSystem
    )
    val lodManager = TrafficLodManager()
    val spawnManager = TrafficSpawnManager(
        world = world,
        laneManager = laneManager,
        navigationSystem = navigationSystem,
        intersectionManager = intersectionManager,
        parkingManager = parkingManager
    )
    val persistenceManager = TrafficPersistenceManager(filesDir)

    private val lodCountsScratch = IntArray(4)
    private val activeVehiclesScratch = ArrayList<VehicleInstance>(TrafficSpawnManager.MAX_POOL_SIZE)
    private val allWorldVehiclesScratch = ArrayList<VehicleInstance>(80)
    private val activeTrafficIdsScratch = HashSet<Int>(TrafficSpawnManager.MAX_POOL_SIZE)
    private val segmentWeightMap = HashMap<String, Float>(48)

    private var initialized = false
    private var frameCounter = 0
    private var densityOverrideScale = 1.0f
    private var playerHornDecaySec = 0f

    @Volatile
    var latestDiagnostics: TrafficDiagnosticsSnapshot = TrafficDiagnosticsSnapshot(
        laneCount = laneManager.lanes.size,
        signalizedIntersectionCount = signalManager.controllers.size,
        parkingSpotTotal = parkingManager.spots.size
    )
        private set

    @Volatile
    var latestMapOverlay: TrafficMapOverlayData = TrafficMapOverlayData()
        private set

    val activeTrafficVehicles: List<VehicleInstance>
        get() = activeVehiclesScratch

    val activeEntities: List<TrafficVehicleEntity>
        get() = spawnManager.pool

    fun getSegmentRoutingWeightMultipliers(): Map<String, Float> = segmentWeightMap

    fun notifyPlayerHorn() {
        playerHornDecaySec = 1.2f
    }

    override fun setTrafficDensity(density: Float) {
        densityOverrideScale = density.coerceIn(0.25f, 1.5f)
    }

    override fun update(dt: Float, playerPosition: Vec3) {
        stepSimulation(
            dt = dt,
            elapsedWorldSec = signalManager.elapsedTimeSec + dt,
            playerPos = playerPosition,
            playerInVehicle = false,
            playerVehicle = null,
            cameraPos = playerPosition,
            cameraYawDeg = 0f,
            worldVehicles = emptyList(),
            pedestrians = emptyList(),
            settings = GameSettings(),
            adaptiveTrafficMultiplier = 1f,
            playerAppearance = null,
            audioManager = null
        )
    }

    override fun isCrosswalkClearOfVehicles(intersectionId: String, axisNS: Boolean): Boolean {
        if (intersectionId.isEmpty()) return true
        return intersectionManager.isCrosswalkClearOfVehicles(intersectionId, axisNS)
    }

    override fun registerPedestrianCrossing(intersectionId: String, npcId: Int, crossing: Boolean) {
        if (intersectionId.isEmpty()) return
        intersectionManager.setPedestrianCrossing(intersectionId, npcId, crossing)
    }

    fun initializeWorldTraffic(
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        worldVehicles: List<VehicleInstance>,
        pedestrians: List<NpcInstance>,
        settings: GameSettings,
        playerAppearance: CharacterAppearance?,
        restorePersisted: Boolean = true
    ) {
        if (restorePersisted) {
            persistenceManager.loadState()?.let { saved ->
                signalManager.reset(saved.signalClockSec)
                spawnManager.restoreSeedCounter(saved.spawnSeed)
            }
        }
        perceptionSystem.rebuildSpatialIndex(worldVehicles, pedestrians)
        spawnManager.populateInitial(
            playerPos = playerPos,
            cameraPos = cameraPos,
            cameraYawDeg = cameraYawDeg,
            densityTier = settings.trafficDensity,
            adaptiveMultiplier = densityOverrideScale,
            adaptiveEnabled = settings.adaptiveTrafficDensity,
            perception = perceptionSystem,
            playerAppearance = playerAppearance,
            blockedSegmentIds = incidentManager.getBlockedSegmentIds()
        )
        rebuildActiveVehiclesScratch()
        initialized = true
    }

    fun resetTraffic(
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        worldVehicles: List<VehicleInstance>,
        pedestrians: List<NpcInstance>,
        settings: GameSettings,
        playerAppearance: CharacterAppearance?
    ) {
        signalManager.reset(0f)
        intersectionManager.reset()
        parkingManager.reset()
        incidentManager.reset()
        initializeWorldTraffic(
            playerPos = playerPos,
            cameraPos = cameraPos,
            cameraYawDeg = cameraYawDeg,
            worldVehicles = worldVehicles,
            pedestrians = pedestrians,
            settings = settings,
            playerAppearance = playerAppearance,
            restorePersisted = false
        )
    }

    /**
     * Advances the complete autonomous traffic simulation by one frame.
     * Returns world position if an autonomous traffic vehicle sounded its horn (so nearby pedestrians react).
     */
    fun stepSimulation(
        dt: Float,
        elapsedWorldSec: Float,
        playerPos: Vec3,
        playerInVehicle: Boolean,
        playerVehicle: VehicleInstance?,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        worldVehicles: List<VehicleInstance>,
        pedestrians: List<NpcInstance>,
        settings: GameSettings,
        adaptiveTrafficMultiplier: Float,
        playerAppearance: CharacterAppearance?,
        audioManager: VehicleAudioManager?
    ): Vec3? {
        val safeDt = dt.coerceIn(0f, 0.05f)
        if (!initialized) {
            initializeWorldTraffic(
                playerPos = playerPos,
                cameraPos = cameraPos,
                cameraYawDeg = cameraYawDeg,
                worldVehicles = worldVehicles,
                pedestrians = pedestrians,
                settings = settings,
                playerAppearance = playerAppearance,
                restorePersisted = true
            )
        }

        frameCounter++
        if (playerHornDecaySec > 0f) {
            playerHornDecaySec = (playerHornDecaySec - safeDt).coerceAtLeast(0f)
        }

        // 1. Authoritative traffic signals, intersection timers & active incidents
        signalManager.update(safeDt)
        intersectionManager.beginFrame(safeDt)
        incidentManager.update(safeDt)
        val blockedSegments = incidentManager.getBlockedSegmentIds()

        val pool = spawnManager.pool

        // 2. Build combined vehicle list (parked/player fleet + active autonomous traffic) & spatial index
        allWorldVehiclesScratch.clear()
        allWorldVehiclesScratch.addAll(worldVehicles)
        activeTrafficIdsScratch.clear()
        for (i in pool.indices) {
            val e = pool[i]
            if (e.active) {
                allWorldVehiclesScratch.add(e.vehicle)
                activeTrafficIdsScratch.add(e.trafficId)
            }
        }
        parkingManager.updateReservations(safeDt, activeTrafficIdsScratch)
        perceptionSystem.rebuildSpatialIndex(allWorldVehiclesScratch, pedestrians)

        // 3. Update 4-tier LOD & frustum visibility (cap NEAR full-physics vehicles based on quality)
        val maxNearPhysics = when (settings.trafficDensity) {
            QualityTier.LOW -> 4
            QualityTier.MEDIUM -> 6
            QualityTier.HIGH -> 8
            QualityTier.ULTRA -> 10
        }
        lodManager.updateLodLevels(
            pool = pool,
            playerPos = playerPos,
            cameraPos = cameraPos,
            cameraYawDeg = cameraYawDeg,
            maxNearPhysicsVehicles = maxNearPhysics,
            outCounts = lodCountsScratch
        )

        // 4. Sector-based pooled streaming & adaptive density scaling
        val combinedAdaptiveMult = (adaptiveTrafficMultiplier * densityOverrideScale).coerceIn(0.45f, 1.0f)
        spawnManager.updateStreaming(
            dt = safeDt,
            playerPos = playerPos,
            cameraPos = cameraPos,
            cameraYawDeg = cameraYawDeg,
            densityTier = settings.trafficDensity,
            adaptiveMultiplier = combinedAdaptiveMult,
            adaptiveEnabled = settings.adaptiveTrafficDensity,
            perception = perceptionSystem,
            playerAppearance = playerAppearance,
            blockedSegmentIds = blockedSegments
        )

        // 5. Staggered AI decisions across active traffic entities
        val aiStartNs = System.nanoTime()
        var trafficHornPos: Vec3? = null
        for (i in pool.indices) {
            val e = pool[i]
            if (!e.active) continue
            // If the player climbed into a parked traffic vehicle, hand control to VehicleManager cleanly
            if (e.vehicle.isOccupiedByPlayer) continue

            e.aiAccumDt += safeDt
            e.aiTickCounter++
            val stride = e.lodLevel.aiTickStride
            val urgent = e.distanceToPlayer < 24f ||
                e.inIntersectionTurn ||
                e.driverState == TrafficDriverState.STOP_FOR_PEDESTRIAN ||
                e.driverState == TrafficDriverState.REACT_TO_PLAYER
            if (!urgent && (e.aiTickCounter % stride != 0)) continue

            val aiDt = e.aiAccumDt.coerceIn(0.004f, 0.16f)
            e.aiAccumDt = 0f

            driverAI.updateDriver(
                entity = e,
                dt = aiDt,
                playerPos = playerPos,
                playerInVehicle = playerInVehicle,
                playerHornActive = playerHornDecaySec > 0f,
                blockedSegmentIds = blockedSegments,
                parkingSpotProvider = { parkingManager.getSpot(it) },
                tickSalt = frameCounter + e.trafficId * 13
            )

            if (e.hornRequested) {
                if (trafficHornPos == null) trafficHornPos = e.vehicle.position
                audioManager?.playTrafficHorn(e.vehicle.category, e.distanceToPlayer, settings.trafficAudioEnabled)
            }
        }
        intersectionManager.detectAndResolveDeadlocks(safeDt, pool)
        val aiMs = (System.nanoTime() - aiStartNs) / 1_000_000f

        // 6. Step vehicle motion (NEAR full physics / MID-FAR smooth kinematics) + spatial audio
        val physStartNs = System.nanoTime()
        var closestMovingPassby: TrafficVehicleEntity? = null
        var closestPassbyDist = 32f

        for (i in pool.indices) {
            val e = pool[i]
            if (!e.active) continue
            if (e.vehicle.isOccupiedByPlayer) continue

            val impact = vehicleController.stepEntity(
                entity = e,
                dt = safeDt,
                elapsedWorldSec = elapsedWorldSec,
                allVehicles = allWorldVehiclesScratch,
                playerVehicle = playerVehicle,
                perception = perceptionSystem
            )
            e.currentSector = SectorId.fromWorld(e.vehicle.position.x, e.vehicle.position.z)

            if (impact > 3.2f) {
                audioManager?.playTrafficCollision(impact, e.distanceToPlayer, settings.trafficAudioEnabled)
            }
            if (e.distanceToPlayer < closestPassbyDist && e.vehicle.speedKmh > 22f) {
                closestPassbyDist = e.distanceToPlayer
                closestMovingPassby = e
            }
        }
        val physMs = (System.nanoTime() - physStartNs) / 1_000_000f

        if (closestMovingPassby != null && frameCounter % 30 == 0) {
            audioManager?.playTrafficPassby(
                category = closestMovingPassby.vehicle.category,
                distanceMeters = closestPassbyDist,
                speedKmh = closestMovingPassby.vehicle.speedKmh,
                enabled = settings.trafficAudioEnabled
            )
        }

        // 7. Refresh exposed active vehicles list for renderer & player collisions
        rebuildActiveVehiclesScratch()

        // 8. Refresh congestion map, GPS rerouting weights & diagnostics snapshot every 10 frames
        // (Phase 3.3.4-R7: never rebuild maps on every single frame even when dev overlay is enabled)
        if (frameCounter == 1 || frameCounter % 10 == 0) {
            refreshCongestionAndDiagnostics(
                aiMs = aiMs,
                physMs = physMs,
                adaptiveScale = combinedAdaptiveMult,
                includeDevOverlay = settings.showTrafficDiagnostics || settings.showMapTrafficCongestion
            )
        }

        return trafficHornPos
    }

    private fun rebuildActiveVehiclesScratch() {
        activeVehiclesScratch.clear()
        val pool = spawnManager.pool
        for (i in pool.indices) {
            val e = pool[i]
            if (e.active) activeVehiclesScratch.add(e.vehicle)
        }
    }

    private val segCountsScratch = HashMap<String, Int>(24)
    private val segSpeedRatioSumsScratch = HashMap<String, Float>(24)

    private fun refreshCongestionAndDiagnostics(
        aiMs: Float,
        physMs: Float,
        adaptiveScale: Float,
        includeDevOverlay: Boolean
    ) {
        val pool = spawnManager.pool
        val blockedSegments = incidentManager.getBlockedSegmentIds()

        var parkedCount = 0
        var stoppedLights = 0
        var laneChanging = 0
        var speedSumKmh = 0f
        var activeDrivingCount = 0

        val segCounts = segCountsScratch.apply { clear() }
        val segSpeedRatioSums = segSpeedRatioSumsScratch.apply { clear() }

        for (i in pool.indices) {
            val e = pool[i]
            if (!e.active) continue
            if (e.driverPhase != NpcDriverPhase.SEATED_DRIVING || e.driverState == TrafficDriverState.PARK_VEHICLE) {
                parkedCount++
            } else {
                activeDrivingCount++
                speedSumKmh += e.vehicle.speedKmh
            }
            if (e.driverState == TrafficDriverState.STOP_FOR_RED_LIGHT ||
                e.driverState == TrafficDriverState.PREPARE_FOR_YELLOW_LIGHT
            ) {
                stoppedLights++
            }
            if (e.driverState == TrafficDriverState.CHANGE_LANE || e.driverState == TrafficDriverState.OVERTAKE) {
                laneChanging++
            }

            val lane = laneManager.getLane(e.currentLaneId)
            if (lane != null) {
                val segId = lane.roadSegmentId
                segCounts[segId] = (segCounts[segId] ?: 0) + 1
                val ratio = (e.vehicle.speedKmh / lane.speedLimitKmh.coerceAtLeast(20f)).coerceIn(0f, 1.2f)
                segSpeedRatioSums[segId] = (segSpeedRatioSums[segId] ?: 0f) + ratio
            }
        }

        // Update live segment routing multipliers for player GPS rerouting around congestion/incidents
        segmentWeightMap.clear()
        val congestionList = if (includeDevOverlay) ArrayList<SegmentCongestionInfo>(world.roadNetwork.segments.size) else emptyList()
        for (seg in world.roadNetwork.segments) {
            val count = segCounts[seg.id] ?: 0
            val avgRatio = if (count > 0) (segSpeedRatioSums[seg.id] ?: 0f) / count else 1.0f
            val isBlocked = blockedSegments.contains(seg.id)
            val level = when {
                isBlocked -> TrafficCongestionLevel.BLOCKED
                count >= 3 && avgRatio < 0.35f -> TrafficCongestionLevel.HEAVY
                count >= 2 && avgRatio < 0.65f -> TrafficCongestionLevel.MODERATE
                else -> TrafficCongestionLevel.FREE_FLOW
            }
            when (level) {
                TrafficCongestionLevel.BLOCKED -> segmentWeightMap[seg.id] = 4.2f
                TrafficCongestionLevel.HEAVY -> segmentWeightMap[seg.id] = 2.1f
                TrafficCongestionLevel.MODERATE -> segmentWeightMap[seg.id] = 1.35f
                TrafficCongestionLevel.FREE_FLOW -> Unit
            }
            if (includeDevOverlay && congestionList is MutableList) {
                congestionList.add(
                    SegmentCongestionInfo(
                        segmentId = seg.id,
                        startX = seg.start.x,
                        startZ = seg.start.z,
                        endX = seg.end.x,
                        endZ = seg.end.z,
                        vehicleCount = count,
                        avgSpeedRatio = avgRatio,
                        isBlocked = isBlocked,
                        level = level
                    )
                )
            }
        }

        if (includeDevOverlay) {
            val blips = ArrayList<TrafficVehicleBlip>(spawnManager.activeCount)
            for (i in pool.indices) {
                val e = pool[i]
                if (!e.active) continue
                val nextLane = e.plannedLaneRoute.firstOrNull()?.let { laneManager.getLane(it) }
                blips.add(
                    TrafficVehicleBlip(
                        trafficId = e.trafficId,
                        x = e.vehicle.position.x,
                        z = e.vehicle.position.z,
                        yawDeg = e.vehicle.yawDeg,
                        category = e.vehicle.category,
                        state = e.driverState,
                        lod = e.lodLevel,
                        targetX = nextLane?.startPos?.x,
                        targetZ = nextLane?.startPos?.z
                    )
                )
            }
            latestMapOverlay = TrafficMapOverlayData(
                segments = congestionList,
                vehicles = blips,
                signals = signalManager.buildDebugStates(intersectionManager.getQueueCounts()),
                parkingSpots = parkingManager.buildDebugStates(),
                incidentPositions = incidentManager.getIncidentPositions()
            )
        }

        latestDiagnostics = TrafficDiagnosticsSnapshot(
            activeVehicles = spawnManager.activeCount,
            budgetTarget = spawnManager.currentTargetBudget,
            nearLodCount = lodCountsScratch[1],
            mediumLodCount = lodCountsScratch[2],
            farLodCount = lodCountsScratch[3],
            visibleCount = lodCountsScratch[0],
            parkedTrafficCount = parkedCount,
            stoppedAtLightsCount = stoppedLights,
            laneChangingCount = laneChanging,
            totalIntersectionQueue = intersectionManager.getTotalQueuedVehicles(),
            activeIncidentCount = incidentManager.activeIncidents.size,
            deadlockRecoveriesTotal = intersectionManager.deadlockRecoveriesTotal,
            laneCount = laneManager.lanes.size,
            signalizedIntersectionCount = signalManager.controllers.size,
            parkingSpotTotal = parkingManager.spots.size,
            parkingSpotOccupied = parkingManager.countOccupied(),
            aiUpdateMs = aiMs,
            physicsUpdateMs = physMs,
            spatialQueryChecks = perceptionSystem.lastFrameSpatialChecks,
            densityScaleFactor = adaptiveScale,
            averageTrafficSpeedKmh = if (activeDrivingCount > 0) speedSumKmh / activeDrivingCount else 0f
        )
    }

    fun saveTrafficState(): Boolean =
        persistenceManager.saveState(
            signalClockSec = signalManager.elapsedTimeSec,
            spawnSeed = spawnManager.getSeedCounter(),
            deadlockRecoveries = intersectionManager.deadlockRecoveriesTotal
        )

    fun onPause() {
        saveTrafficState()
    }

    fun onResume() = Unit

    fun release() {
        saveTrafficState()
        spawnManager.clearAll()
        intersectionManager.reset()
        parkingManager.reset()
        incidentManager.reset()
        activeVehiclesScratch.clear()
    }
}
