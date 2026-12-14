package com.example.game.traffic

import com.example.game.math.Vec3
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcInstance
import com.example.game.vehicle.VehicleInstance
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spatial-grid powered traffic perception system.
 *
 * Indexes ALL world vehicles (player + parked + autonomous traffic) and Phase 3.1 pedestrians
 * into a lightweight 20m cell hash grid once per frame so per-vehicle perception runs in O(1)
 * local neighborhood lookups rather than O(N^2) scans.
 */
class TrafficPerceptionSystem(
    private val laneManager: TrafficLaneManager
) {
    companion object {
        private const val CELL_SIZE = 20f
        private const val INV_CELL_SIZE = 1f / CELL_SIZE
    }

    data class PerceptionResult(
        var hasLeader: Boolean = false,
        var leaderGapMeters: Float = 999f,
        var leaderSpeedMps: Float = 0f,
        var leaderIsPlayer: Boolean = false,
        var leaderBraking: Boolean = false,
        var leaderStoppedOrObstacle: Boolean = false,
        var leaderEntityId: String? = null,
        var hasPedestrianHazard: Boolean = false,
        var pedestrianDistMeters: Float = 999f,
        var hasPlayerOnFootHazard: Boolean = false,
        var playerOnFootDistMeters: Float = 999f,
        var playerHonkingNearby: Boolean = false,
        var exitLaneCongestedNearEntry: Boolean = false,
        var canChangeLeft: Boolean = false,
        var canChangeRight: Boolean = false
    ) {
        fun reset() {
            hasLeader = false
            leaderGapMeters = 999f
            leaderSpeedMps = 0f
            leaderIsPlayer = false
            leaderBraking = false
            leaderStoppedOrObstacle = false
            leaderEntityId = null
            hasPedestrianHazard = false
            pedestrianDistMeters = 999f
            hasPlayerOnFootHazard = false
            playerOnFootDistMeters = 999f
            playerHonkingNearby = false
            exitLaneCongestedNearEntry = false
            canChangeLeft = false
            canChangeRight = false
        }
    }

    private val vehicleGrid = HashMap<Long, MutableList<VehicleInstance>>(64)
    private val npcGrid = HashMap<Long, MutableList<NpcInstance>>(64)
    private val reusableListPool = ArrayList<MutableList<VehicleInstance>>(64)
    private val reusableNpcListPool = ArrayList<MutableList<NpcInstance>>(64)
    private var poolIdxV = 0
    private var poolIdxN = 0

    var lastFrameSpatialChecks: Int = 0
        private set

    private fun cellKey(cx: Int, cz: Int): Long = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
    private fun toCell(v: Float): Int = floor(v * INV_CELL_SIZE).toInt()

    /**
     * Rebuilds the spatial hash grid once per frame across all active vehicles & active pedestrians.
     */
    fun rebuildSpatialIndex(
        allVehicles: List<VehicleInstance>,
        pedestrians: List<NpcInstance>
    ) {
        vehicleGrid.clear()
        npcGrid.clear()
        poolIdxV = 0
        poolIdxN = 0
        lastFrameSpatialChecks = 0

        for (i in allVehicles.indices) {
            val v = allVehicles[i]
            val key = cellKey(toCell(v.position.x), toCell(v.position.z))
            val bucket = vehicleGrid[key] ?: acquireVehicleBucket().also { vehicleGrid[key] = it }
            bucket.add(v)
        }

        for (i in pedestrians.indices) {
            val npc = pedestrians[i]
            if (!npc.active) continue
            val key = cellKey(toCell(npc.x), toCell(npc.z))
            val bucket = npcGrid[key] ?: acquireNpcBucket().also { npcGrid[key] = it }
            bucket.add(npc)
        }
    }

    private fun acquireVehicleBucket(): MutableList<VehicleInstance> {
        return if (poolIdxV < reusableListPool.size) {
            reusableListPool[poolIdxV++].also { it.clear() }
        } else {
            ArrayList<VehicleInstance>(8).also {
                reusableListPool.add(it)
                poolIdxV++
            }
        }
    }

    private fun acquireNpcBucket(): MutableList<NpcInstance> {
        return if (poolIdxN < reusableNpcListPool.size) {
            reusableNpcListPool[poolIdxN++].also { it.clear() }
        } else {
            ArrayList<NpcInstance>(8).also {
                reusableNpcListPool.add(it)
                poolIdxN++
            }
        }
    }

    /**
     * Populates `out` with forward vehicle leader, pedestrian/player hazards, exit-lane congestion,
     * and left/right lane-change safety checks for `entity`.
     */
    fun senseForEntity(
        entity: TrafficVehicleEntity,
        lane: TrafficLane,
        nextLane: TrafficLane?,
        playerPos: Vec3,
        playerInVehicle: Boolean,
        playerHornActive: Boolean,
        out: PerceptionResult
    ) {
        out.reset()
        val self = entity.vehicle
        val yawRad = Math.toRadians(self.yawDeg.toDouble())
        val fwdX = sin(yawRad).toFloat()
        val fwdZ = cos(yawRad).toFloat()
        val rightX = -fwdZ
        val rightZ = fwdX

        val cx = toCell(self.position.x)
        val cz = toCell(self.position.z)
        val myHalfLen = self.category.halfLength
        val myHalfW = self.category.halfWidth
        val lookaheadMeters = (16f + self.forwardSpeedMps * 2.1f).coerceIn(18f, 52f)

        // 1. Scan nearby 3x3 cells for vehicles ahead in our corridor & exit-lane congestion
        for (ox in -1..1) {
            for (oz in -1..1) {
                val bucket = vehicleGrid[cellKey(cx + ox, cz + oz)] ?: continue
                for (i in bucket.indices) {
                    val other = bucket[i]
                    if (other.id == self.id) continue
                    lastFrameSpatialChecks++

                    val dx = other.position.x - self.position.x
                    val dz = other.position.z - self.position.z
                    val distSq = dx * dx + dz * dz
                    if (distSq > lookaheadMeters * lookaheadMeters) continue

                    val along = dx * fwdX + dz * fwdZ
                    val lateral = dx * rightX + dz * rightZ

                    // Check if other vehicle is in our forward travel corridor
                    val corridorHalfW = myHalfW + other.category.halfWidth + 0.55f
                    if (along > 0.2f && abs(lateral) < corridorHalfW) {
                        val bumperGap = (along - myHalfLen - other.category.halfLength).coerceAtLeast(0f)
                        if (bumperGap < out.leaderGapMeters) {
                            val oYawRad = Math.toRadians(other.yawDeg.toDouble())
                            val oFwdX = sin(oYawRad).toFloat()
                            val oFwdZ = cos(oYawRad).toFloat()
                            val headingDot = oFwdX * fwdX + oFwdZ * fwdZ
                            val velProj = other.velocity.x * fwdX + other.velocity.z * fwdZ
                            val projSpeed = if (abs(velProj) > 0.05f) velProj else other.forwardSpeedMps * headingDot
                            val sameHeading = headingDot > 0.25f

                            out.hasLeader = true
                            out.leaderGapMeters = bumperGap
                            out.leaderSpeedMps = if (sameHeading) projSpeed.coerceAtLeast(0f) else 0f
                            out.leaderIsPlayer = other.isOccupiedByPlayer
                            out.leaderBraking = other.brakeLightsOn || other.hazardsOn
                            out.leaderStoppedOrObstacle = abs(other.forwardSpeedMps) < 0.8f || !sameHeading
                            out.leaderEntityId = other.id
                        }
                    }

                    // Check if player vehicle is honking right behind or beside us
                    if (other.isOccupiedByPlayer && playerHornActive && distSq < 18f * 18f) {
                        out.playerHonkingNearby = true
                    }
                }
            }
        }

        // 2. Anti-gridlock check: is the entry of `nextLane` immediately backed up by stopped traffic?
        if (nextLane != null) {
            val nx = nextLane.startPos.x + nextLane.dirX * 6.5f
            val nz = nextLane.startPos.z + nextLane.dirZ * 6.5f
            val ncx = toCell(nx)
            val ncz = toCell(nz)
            outer@ for (ox in -1..1) {
                for (oz in -1..1) {
                    val bucket = vehicleGrid[cellKey(ncx + ox, ncz + oz)] ?: continue
                    for (i in bucket.indices) {
                        val other = bucket[i]
                        if (other.id == self.id) continue
                        val ddx = other.position.x - nx
                        val ddz = other.position.z - nz
                        if (ddx * ddx + ddz * ddz < 5.2f * 5.2f && abs(other.forwardSpeedMps) < 1.5f) {
                            out.exitLaneCongestedNearEntry = true
                            break@outer
                        }
                    }
                }
            }
        }

        // 3. Scan nearby cells for pedestrians in front of vehicle / crosswalk
        val pedLookahead = (10f + self.forwardSpeedMps * 1.45f).coerceIn(11f, 28f)
        for (ox in -1..1) {
            for (oz in -1..1) {
                val bucket = npcGrid[cellKey(cx + ox, cz + oz)] ?: continue
                for (i in bucket.indices) {
                    val npc = bucket[i]
                    lastFrameSpatialChecks++
                    val dx = npc.x - self.position.x
                    val dz = npc.z - self.position.z
                    val distSq = dx * dx + dz * dz
                    if (distSq > pedLookahead * pedLookahead) continue

                    val along = dx * fwdX + dz * fwdZ
                    val lateral = abs(dx * rightX + dz * rightZ)
                    val hazardHalfW = myHalfW + if (npc.state == NpcBehaviorState.CROSS_ROAD) 1.55f else 0.95f
                    if (along > 0.3f && lateral < hazardHalfW) {
                        val gap = (along - myHalfLen - 0.5f).coerceAtLeast(0f)
                        if (gap < out.pedestrianDistMeters) {
                            out.hasPedestrianHazard = true
                            out.pedestrianDistMeters = gap
                        }
                    }
                }
            }
        }

        // 4. Player on-foot hazard check
        if (!playerInVehicle) {
            val dx = playerPos.x - self.position.x
            val dz = playerPos.z - self.position.z
            val distSq = dx * dx + dz * dz
            if (distSq < pedLookahead * pedLookahead) {
                val along = dx * fwdX + dz * fwdZ
                val lateral = abs(dx * rightX + dz * rightZ)
                if (along > 0.2f && lateral < myHalfW + 1.35f) {
                    val gap = (along - myHalfLen - 0.55f).coerceAtLeast(0f)
                    out.hasPlayerOnFootHazard = true
                    out.playerOnFootDistMeters = gap
                }
            }
        }

        // 5. Adjacent lane-change clearance checks (only on multi-lane roads when not turning)
        if (!entity.inIntersectionTurn) {
            lane.adjacentLeftLaneId?.let { leftId ->
                val leftLane = laneManager.getLane(leftId)
                if (leftLane != null) {
                    out.canChangeLeft = isLaneRegionClear(
                        selfId = self.id,
                        lane = leftLane,
                        progressMeters = entity.laneProgressMeters,
                        frontClearance = 12f + self.forwardSpeedMps * 0.7f,
                        rearClearance = 10f + self.forwardSpeedMps * 0.5f
                    )
                }
            }
            lane.adjacentRightLaneId?.let { rightId ->
                val rightLane = laneManager.getLane(rightId)
                if (rightLane != null) {
                    out.canChangeRight = isLaneRegionClear(
                        selfId = self.id,
                        lane = rightLane,
                        progressMeters = entity.laneProgressMeters,
                        frontClearance = 12f + self.forwardSpeedMps * 0.7f,
                        rearClearance = 10f + self.forwardSpeedMps * 0.5f
                    )
                }
            }
        }
    }

    /**
     * Checks if a target lane around `progressMeters` has adequate front & rear gap for a safe
     * lane change, overtake, or spawn without vehicle overlap.
     */
    fun isLaneRegionClear(
        selfId: String?,
        lane: TrafficLane,
        progressMeters: Float,
        frontClearance: Float,
        rearClearance: Float
    ): Boolean {
        val anchor = lane.sampleCenterline(progressMeters)
        val cx = toCell(anchor.x)
        val cz = toCell(anchor.z)
        val halfLaneW = (lane.laneWidth * 0.55f).coerceAtLeast(1.85f)

        for (ox in -1..1) {
            for (oz in -1..1) {
                val bucket = vehicleGrid[cellKey(cx + ox, cz + oz)] ?: continue
                for (i in bucket.indices) {
                    val other = bucket[i]
                    if (selfId != null && other.id == selfId) continue
                    lastFrameSpatialChecks++
                    val dx = other.position.x - anchor.x
                    val dz = other.position.z - anchor.z
                    val along = dx * lane.dirX + dz * lane.dirZ
                    val rightX = -lane.dirZ
                    val rightZ = lane.dirX
                    val lateral = abs(dx * rightX + dz * rightZ)
                    if (lateral < halfLaneW + other.category.halfWidth * 0.65f) {
                        val paddedFront = frontClearance + other.category.halfLength
                        val paddedRear = rearClearance + other.category.halfLength
                        if (along > -paddedRear && along < paddedFront) {
                            return false
                        }
                    }
                }
            }
        }
        return true
    }

    /**
     * Quick radius clearance check used by TrafficSpawnManager & TrafficParkingManager.
     */
    fun isPointClearOfVehicles(x: Float, z: Float, radiusMeters: Float, ignoreId: String? = null): Boolean {
        val cx = toCell(x)
        val cz = toCell(z)
        val rSq = radiusMeters * radiusMeters
        for (ox in -1..1) {
            for (oz in -1..1) {
                val bucket = vehicleGrid[cellKey(cx + ox, cz + oz)] ?: continue
                for (i in bucket.indices) {
                    val v = bucket[i]
                    if (ignoreId != null && v.id == ignoreId) continue
                    val dx = v.position.x - x
                    val dz = v.position.z - z
                    if (dx * dx + dz * dz < rSq) return false
                }
            }
        }
        return true
    }
}
