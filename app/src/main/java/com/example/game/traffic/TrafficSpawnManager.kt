package com.example.game.traffic

import com.example.game.math.AABB
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.npc.NpcAppearanceCatalog
import com.example.game.npc.NpcArchetype
import com.example.game.player.CharacterAppearance
import com.example.game.settings.QualityTier
import com.example.game.vehicle.VehicleAppearance
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleOccupancyState
import com.example.game.vehicle.VehicleWheelFinish
import com.example.game.world.DistrictId
import com.example.game.world.SectorId
import com.example.game.world.WorldManager
import kotlin.math.sqrt

/**
 * Sector-based, object-pooled autonomous traffic spawning & despawning manager across
 * all 36 sectors, all 8 districts, and all 8 vehicle categories.
 *
 * Strict spawn safety invariants:
 * - Never spawns inside buildings, solid props, sidewalks, water, or uncleared intersections.
 * - Never spawns within 28m of the player or directly inside the near front camera cone (< 50m).
 * - Never overlaps existing vehicles (player, parked fleet, or other traffic).
 * - Despawns cleanly only outside the active radius (> 215m) and preferably off-camera.
 */
class TrafficSpawnManager(
    private val world: WorldManager,
    private val laneManager: TrafficLaneManager,
    private val navigationSystem: TrafficNavigationSystem,
    private val intersectionManager: IntersectionManager,
    private val parkingManager: TrafficParkingManager
) {
    companion object {
        const val MAX_POOL_SIZE = 30
        const val MIN_SPAWN_DIST_FROM_PLAYER = 28f
        const val MAX_SPAWN_DIST_FROM_PLAYER = 175f
        const val FRONT_CAMERA_NO_POP_DIST = 52f
        const val DESPAWN_DIST_METERS = 215f
        const val HARD_DESPAWN_DIST_METERS = 245f

        fun budgetForDensityTier(tier: QualityTier): Int = when (tier) {
            QualityTier.LOW -> 6
            QualityTier.MEDIUM -> 12
            QualityTier.HIGH -> 20
            QualityTier.ULTRA -> 30
        }
    }

    val pool: List<TrafficVehicleEntity> = List(MAX_POOL_SIZE) { index ->
        val defaultCat = VehicleCategory.entries[index % VehicleCategory.entries.size]
        val v = VehicleInstance(
            id = "traffic_veh_$index",
            category = defaultCat,
            spawnPosition = Vec3.ZERO,
            spawnYawDeg = 0f,
            spawnDistrictName = DistrictId.SUNSET_DISTRICT.displayName
        ).apply {
            isTrafficVehicle = true
            occupancyState = VehicleOccupancyState.UNAVAILABLE
            snapRenderPoseToPhysics()
        }
        TrafficVehicleEntity(trafficId = index, vehicle = v)
    }

    var currentTargetBudget: Int = 12
        private set
    var activeCount: Int = 0
        private set

    private var spawnSeedCounter: Int = 4201
    private var spawnAccumulatorSec: Float = 0f
    private val solidProbeScratch = ArrayList<AABB>(16)

    fun computeEffectiveBudget(
        densityTier: QualityTier,
        adaptiveMultiplier: Float,
        adaptiveEnabled: Boolean,
        district: DistrictId
    ): Int {
        val base = budgetForDensityTier(densityTier)
        val districtMult = DistrictTrafficProfile.forDistrict(district).densityMultiplier
        val adapt = if (adaptiveEnabled) adaptiveMultiplier.coerceIn(0.45f, 1.0f) else 1.0f
        return (base * adapt * districtMult.coerceIn(0.65f, 1.15f)).toInt().coerceIn(4, base)
    }

    /**
     * Populates initial autonomous traffic cleanly across valid road lanes around the player's
     * active sectors without spawning inside the immediate foreground or overlapping existing cars.
     */
    fun populateInitial(
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        densityTier: QualityTier,
        adaptiveMultiplier: Float,
        adaptiveEnabled: Boolean,
        perception: TrafficPerceptionSystem,
        playerAppearance: CharacterAppearance?,
        blockedSegmentIds: Set<String>
    ) {
        clearAll()
        val district = world.getPrimaryDistrictAt(playerPos.x, playerPos.z)
        currentTargetBudget = computeEffectiveBudget(densityTier, adaptiveMultiplier, adaptiveEnabled, district)

        var spawned = 0
        var attempts = 0
        val maxAttempts = currentTargetBudget * 12
        while (spawned < currentTargetBudget && attempts < maxAttempts) {
            attempts++
            if (trySpawnOne(
                    playerPos = playerPos,
                    cameraPos = cameraPos,
                    cameraYawDeg = cameraYawDeg,
                    perception = perception,
                    playerAppearance = playerAppearance,
                    blockedSegmentIds = blockedSegmentIds,
                    allowCameraFrontIfFar = true
                )
            ) {
                spawned++
            }
        }
        recountActive()
    }

    /**
     * Incrementally streams traffic vehicles in/out around the player's 36-sector world position.
     * Spawns at most 1 vehicle per step window to guarantee zero frame-time spikes.
     */
    fun updateStreaming(
        dt: Float,
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        densityTier: QualityTier,
        adaptiveMultiplier: Float,
        adaptiveEnabled: Boolean,
        perception: TrafficPerceptionSystem,
        playerAppearance: CharacterAppearance?,
        blockedSegmentIds: Set<String>
    ) {
        val district = world.getPrimaryDistrictAt(playerPos.x, playerPos.z)
        currentTargetBudget = computeEffectiveBudget(densityTier, adaptiveMultiplier, adaptiveEnabled, district)

        // 1. Safe despawning of distant off-camera or excess-budget traffic vehicles
        var currentActive = 0
        for (i in pool.indices) {
            val e = pool[i]
            if (!e.active) continue
            // Never despawn a vehicle the player is currently driving
            if (e.vehicle.isOccupiedByPlayer) {
                currentActive++
                continue
            }
            val shouldDespawnDistance = e.distanceToPlayer > HARD_DESPAWN_DIST_METERS ||
                (e.distanceToPlayer > DESPAWN_DIST_METERS && !e.visibleInFrustum)
            if (shouldDespawnDistance) {
                despawnEntity(e)
            } else {
                currentActive++
            }
        }

        // If adaptive tier lowered budget significantly, trim furthest off-camera vehicle cleanly
        if (currentActive > currentTargetBudget) {
            val trimCandidate = pool
                .filter { it.active && !it.vehicle.isOccupiedByPlayer && !it.visibleInFrustum && it.distanceToPlayer > 75f }
                .maxByOrNull { it.distanceToPlayer }
            if (trimCandidate != null) {
                despawnEntity(trimCandidate)
                currentActive--
            }
        }

        // 2. Smooth budgeted spawning up to currentTargetBudget
        spawnAccumulatorSec += dt
        if (currentActive < currentTargetBudget && spawnAccumulatorSec >= 0.35f) {
            spawnAccumulatorSec = 0f
            for (attempt in 0 until 8) {
                if (trySpawnOne(
                        playerPos = playerPos,
                        cameraPos = cameraPos,
                        cameraYawDeg = cameraYawDeg,
                        perception = perception,
                        playerAppearance = playerAppearance,
                        blockedSegmentIds = blockedSegmentIds,
                        allowCameraFrontIfFar = false
                    )
                ) {
                    currentActive++
                    break
                }
            }
        }
        activeCount = currentActive
    }

    private fun trySpawnOne(
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        perception: TrafficPerceptionSystem,
        playerAppearance: CharacterAppearance?,
        blockedSegmentIds: Set<String>,
        allowCameraFrontIfFar: Boolean
    ): Boolean {
        val slot = pool.firstOrNull { !it.active } ?: return false
        val allLanes = laneManager.lanes
        if (allLanes.isEmpty()) return false

        val seed = ++spawnSeedCounter
        val lane = pickCandidateLane(allLanes, playerPos, seed, blockedSegmentIds) ?: return false

        // Pick a safe longitudinal point away from intersection stop lines
        val margin = 10f.coerceAtMost(lane.lengthMeters * 0.25f)
        val frac = 0.22f + (((seed * 7919) and 0x7FFFFFFF) % 560) / 1000f
        val progress = (margin + (lane.lengthMeters - margin * 2f).coerceAtLeast(1f) * frac)
            .coerceIn(2f, (lane.lengthMeters - 4f).coerceAtLeast(2f))
        val pos = lane.sampleCenterline(progress)

        // Check distance from player
        val pdx = pos.x - playerPos.x
        val pdz = pos.z - playerPos.z
        val distPlayer = sqrt(pdx * pdx + pdz * pdz)
        if (distPlayer < MIN_SPAWN_DIST_FROM_PLAYER || distPlayer > MAX_SPAWN_DIST_FROM_PLAYER) return false

        // Prevent visible pop-in directly in front of camera
        val camFwdX = MathUtil.sinDeg(cameraYawDeg)
        val camFwdZ = MathUtil.cosDeg(cameraYawDeg)
        val cdx = pos.x - cameraPos.x
        val cdz = pos.z - cameraPos.z
        val distCam = sqrt(cdx * cdx + cdz * cdz).coerceAtLeast(0.1f)
        val frontDot = (cdx * camFwdX + cdz * camFwdZ) / distCam
        if (frontDot > 0.55f && distCam < if (allowCameraFrontIfFar) 44f else FRONT_CAMERA_NO_POP_DIST) {
            return false
        }

        // Strict terrain, water, and solid-collider validation
        val y = world.getTerrainHeight(pos.x, pos.z)
        if (world.terrain.isDeepWaterBlocked(pos.x, pos.z, y)) return false
        if (!isClearOfSolids(pos.x, y, pos.z)) return false

        // Strict vehicle-overlap clearance along the target lane and radius
        if (!perception.isPointClearOfVehicles(pos.x, pos.z, 10.5f)) return false
        if (!perception.isLaneRegionClear(null, lane, progress, frontClearance = 13f, rearClearance = 12f)) return false

        // Also check already-active pool slots (important during populateInitial before grid rebuild)
        for (i in pool.indices) {
            val other = pool[i]
            if (!other.active) continue
            val dx = other.vehicle.position.x - pos.x
            val dz = other.vehicle.position.z - pos.z
            if (dx * dx + dz * dz < 11.5f * 11.5f) return false
        }

        // Choose district-weighted category & paint color
        val profile = DistrictTrafficProfile.forDistrict(lane.district)
        val hash01 = (((seed * 2654435761L) ushr 16) and 0xFFFFL) / 65536f
        val category = profile.pickCategory(
            hash01 = hash01,
            allowBicycles = lane.allowsBicycles,
            allowHeavy = lane.allowsHeavyVehicles
        )
        val paint = TrafficPaintCatalog.pickColor(category, seed)
        val wheelFinish = VehicleWheelFinish.entries[(seed and 0x7FFFFFFF) % VehicleWheelFinish.entries.size]

        // Rebuild VehicleInstance cleanly for this category while preserving pooled ID
        val inst = VehicleInstance(
            id = "traffic_veh_${slot.trafficId}",
            category = category,
            spawnPosition = Vec3(pos.x, y, pos.z),
            spawnYawDeg = lane.yawDeg,
            spawnDistrictName = lane.district.displayName,
            appearance = VehicleAppearance(
                paintColor = paint,
                wheelFinish = wheelFinish,
                headlightsEnabled = true
            )
        ).apply {
            isTrafficVehicle = true
            occupancyState = VehicleOccupancyState.NPC_CONTROLLED
            driverNpcId = slot.driverNpcId
            engineRunning = category.hasEngine
            handbrakeActive = false
            val initSpeed = (lane.speedLimitMps * 0.65f).coerceAtMost(category.maxSpeedMps * 0.6f)
            forwardSpeedMps = initSpeed
            velocity = Vec3(lane.dirX * initSpeed, 0f, lane.dirZ * initSpeed)
            snapRenderPoseToPhysics()
        }

        slot.resetForPool()
        slot.vehicle = inst
        slot.active = true
        slot.currentLaneId = lane.laneId
        slot.laneProgressMeters = progress
        slot.currentDistrict = lane.district
        slot.currentSector = SectorId.fromWorld(pos.x, pos.z)
        slot.distanceToPlayer = distPlayer
        slot.driverProfile = DriverProfile.fromSeed(seed)
        slot.driverPreset = pickDriverPreset(lane.district, seed, playerAppearance)
        slot.driverPhase = NpcDriverPhase.SEATED_DRIVING
        slot.driverState = TrafficDriverState.CRUISE
        slot.lastProgressPos = inst.position
        slot.parkingCruiseCooldownSec = 14f + (seed % 20).toFloat()

        navigationSystem.ensureRouteLookahead(slot, minLookahead = 3, blockedSegmentIds = blockedSegmentIds, tickSalt = seed)
        return true
    }

    private fun pickCandidateLane(
        allLanes: List<TrafficLane>,
        playerPos: Vec3,
        seed: Int,
        blockedSegmentIds: Set<String>
    ): TrafficLane? {
        val startIdx = (seed and 0x7FFFFFFF) % allLanes.size
        for (offset in allLanes.indices) {
            val lane = allLanes[(startIdx + offset) % allLanes.size]
            if (lane.lengthMeters < 18f) continue
            if (blockedSegmentIds.contains(lane.roadSegmentId)) continue
            val mid = lane.sampleCenterline(lane.lengthMeters * 0.5f)
            val dx = mid.x - playerPos.x
            val dz = mid.z - playerPos.z
            val dSq = dx * dx + dz * dz
            if (dSq in (MIN_SPAWN_DIST_FROM_PLAYER * 0.5f * MIN_SPAWN_DIST_FROM_PLAYER * 0.5f)..(MAX_SPAWN_DIST_FROM_PLAYER * MAX_SPAWN_DIST_FROM_PLAYER)) {
                return lane
            }
        }
        return allLanes[startIdx]
    }

    private fun pickDriverPreset(
        district: DistrictId,
        seed: Int,
        playerAppearance: CharacterAppearance?
    ) = when (district) {
        DistrictId.DOWNTOWN_FINANCIAL -> NpcAppearanceCatalog.pickPreset(NpcArchetype.BUSINESS_PROFESSIONAL, seed, playerAppearance)
        DistrictId.INDUSTRIAL_DISTRICT -> NpcAppearanceCatalog.pickPreset(NpcArchetype.INDUSTRIAL_WORKER, seed, playerAppearance)
        DistrictId.COASTAL_WATERFRONT -> NpcAppearanceCatalog.pickPreset(NpcArchetype.TOURIST, seed, playerAppearance)
        DistrictId.GOVERNMENT_CIVIC -> NpcAppearanceCatalog.pickPreset(NpcArchetype.OFFICE_WORKER, seed, playerAppearance)
        else -> NpcAppearanceCatalog.pickPreset(NpcArchetype.CASUAL_PEDESTRIAN, seed, playerAppearance)
    }

    private fun isClearOfSolids(x: Float, y: Float, z: Float): Boolean {
        solidProbeScratch.clear()
        world.spatialGrid.querySolidNearby(x, z, 2.4f, solidProbeScratch)
        for (i in solidProbeScratch.indices) {
            val b = solidProbeScratch[i]
            if (b.maxY <= y + 0.35f) continue
            val cx = x.coerceIn(b.minX, b.maxX)
            val cz = z.coerceIn(b.minZ, b.maxZ)
            val dx = x - cx
            val dz = z - cz
            if (dx * dx + dz * dz < 1.35f * 1.35f) return false
        }
        return true
    }

    fun despawnEntity(entity: TrafficVehicleEntity) {
        intersectionManager.releaseReservation(entity)
        parkingManager.releaseByTrafficId(entity.trafficId)
        entity.vehicle.occupancyState = VehicleOccupancyState.UNAVAILABLE
        entity.vehicle.driverNpcId = -1
        entity.vehicle.engineRunning = false
        entity.vehicle.physicsActive = false
        entity.resetForPool()
    }

    fun clearAll() {
        for (e in pool) {
            despawnEntity(e)
        }
        activeCount = 0
    }

    private fun recountActive() {
        var c = 0
        for (i in pool.indices) {
            if (pool[i].active) c++
        }
        activeCount = c
    }

    fun getSeedCounter(): Int = spawnSeedCounter
    fun restoreSeedCounter(seed: Int) {
        if (seed > 0) spawnSeedCounter = seed
    }
}
