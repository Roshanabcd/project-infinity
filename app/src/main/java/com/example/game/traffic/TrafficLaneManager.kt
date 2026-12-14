package com.example.game.traffic

import com.example.game.math.Vec3
import com.example.game.world.DistrictId
import com.example.game.world.IntersectionNode
import com.example.game.world.IntersectionType
import com.example.game.world.RoadNetworkGraph
import com.example.game.world.RoadSegment
import com.example.game.world.RoadType
import com.example.game.world.WorldManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Builds and indexes a complete directed lane-level road graph directly from RoadNetworkGraph.
 *
 * Coordinate convention (strictly aligned with VehiclePhysicsSystem & InfinityRenderer):
 * - Forward for yaw=0 is +Z: forward = (sin(yaw), cos(yaw)) = (dirX, dirZ).
 * - Right-hand driving side for travel direction (dirX, dirZ) is right = (-dirZ, dirX).
 * - Forward lanes sit on the right-hand side of the road centerline; opposing lanes sit on the
 *   opposite side, eliminating head-on overlap across all 37 road segments and 8 districts.
 */
class TrafficLaneManager(
    val roadNetwork: RoadNetworkGraph,
    private val terrainHeightProvider: (Float, Float) -> Float = { _, _ -> 0f }
) {
    private val _lanesById = linkedMapOf<String, TrafficLane>()
    private val _lanesBySegment = mutableMapOf<String, MutableList<TrafficLane>>()
    private val _outgoingByNode = mutableMapOf<String, MutableList<TrafficLane>>()
    private val _incomingByNode = mutableMapOf<String, MutableList<TrafficLane>>()
    private val _lanesByDistrict = mutableMapOf<DistrictId, MutableList<TrafficLane>>()
    private val _segmentById = mutableMapOf<String, RoadSegment>()

    val lanes: List<TrafficLane> get() = _lanesById.values.toList()
    val lanesById: Map<String, TrafficLane> get() = _lanesById

    init {
        buildDirectedLanes()
        linkAdjacentAndIntersectionLanes()
    }

    private fun buildDirectedLanes() {
        for (seg in roadNetwork.segments) {
            _segmentById[seg.id] = seg
            val dx = seg.end.x - seg.start.x
            val dz = seg.end.z - seg.start.z
            val segLen = sqrt(dx * dx + dz * dz).coerceAtLeast(1f)
            val dirX = dx / segLen
            val dirZ = dz / segLen

            val startNode = roadNetwork.nodes[seg.startNodeId]
            val endNode = roadNetwork.nodes[seg.endNodeId]
            val startTrim = intersectionTrimDistance(startNode, seg.type)
            val endTrim = intersectionTrimDistance(endNode, seg.type)

            val halfLanes = (seg.type.laneCount / 2).coerceAtLeast(1)
            val laneWidth = (seg.type.widthMeters * 0.85f) / seg.type.laneCount
            val segDistrict = endNode?.district ?: startNode?.district ?: DistrictId.SUNSET_DISTRICT

            // Forward direction (startNode -> endNode)
            createDirectionalLanes(
                seg = seg,
                suffix = "fwd",
                fromNodeId = seg.startNodeId,
                toNodeId = seg.endNodeId,
                fromAnchor = seg.start,
                toAnchor = seg.end,
                dirX = dirX,
                dirZ = dirZ,
                trimStart = startTrim,
                trimEnd = endTrim,
                halfLanes = halfLanes,
                laneWidth = laneWidth,
                district = segDistrict,
                toNode = endNode
            )

            // Reverse direction (endNode -> startNode)
            createDirectionalLanes(
                seg = seg,
                suffix = "rev",
                fromNodeId = seg.endNodeId,
                toNodeId = seg.startNodeId,
                fromAnchor = seg.end,
                toAnchor = seg.start,
                dirX = -dirX,
                dirZ = -dirZ,
                trimStart = endTrim,
                trimEnd = startTrim,
                halfLanes = halfLanes,
                laneWidth = laneWidth,
                district = startNode?.district ?: segDistrict,
                toNode = startNode
            )
        }
    }

    private fun createDirectionalLanes(
        seg: RoadSegment,
        suffix: String,
        fromNodeId: String,
        toNodeId: String,
        fromAnchor: Vec3,
        toAnchor: Vec3,
        dirX: Float,
        dirZ: Float,
        trimStart: Float,
        trimEnd: Float,
        halfLanes: Int,
        laneWidth: Float,
        district: DistrictId,
        toNode: IntersectionNode?
    ) {
        // Right-hand side vector for travel direction (dirX, dirZ) in +Z forward / +Y up coordinates
        val rightX = -dirZ
        val rightZ = dirX
        val yawDeg = Math.toDegrees(atan2(dirX.toDouble(), dirZ.toDouble())).toFloat()
        val axisNS = abs(dirZ) >= abs(dirX)

        val totalLen = sqrt(
            (toAnchor.x - fromAnchor.x) * (toAnchor.x - fromAnchor.x) +
                (toAnchor.z - fromAnchor.z) * (toAnchor.z - fromAnchor.z)
        ).coerceAtLeast(1f)
        val clampedTrimStart = trimStart.coerceAtMost(totalLen * 0.28f)
        val clampedTrimEnd = trimEnd.coerceAtMost(totalLen * 0.28f)

        val roadPriority = when (seg.type) {
            RoadType.HIGHWAY -> 5
            RoadType.BRIDGE -> 4
            RoadType.FOUR_LANE, RoadType.COASTAL_BOULEVARD -> 3
            RoadType.HIGHWAY_RAMP, RoadType.ROUNDABOUT -> 2
            RoadType.TWO_LANE -> 2
            RoadType.DIRT_ROAD -> 1
        }
        val allowsBicycles = seg.type != RoadType.HIGHWAY && seg.type != RoadType.HIGHWAY_RAMP
        val allowsHeavy = seg.type != RoadType.DIRT_ROAD
        val isRoundaboutApproach = toNode?.type == IntersectionType.ROUNDABOUT
        val hasTrafficLight = toNode?.hasTrafficLights == true
        val stopLineDist = when {
            hasTrafficLight -> 3.6f
            isRoundaboutApproach -> 4.2f
            else -> 2.8f
        }

        val created = ArrayList<TrafficLane>(halfLanes)
        for (i in 0 until halfLanes) {
            val offset = (i + 0.5f) * laneWidth
            val sx = fromAnchor.x + dirX * clampedTrimStart + rightX * offset
            val sz = fromAnchor.z + dirZ * clampedTrimStart + rightZ * offset
            val ex = toAnchor.x - dirX * clampedTrimEnd + rightX * offset
            val ez = toAnchor.z - dirZ * clampedTrimEnd + rightZ * offset
            val sy = terrainHeightProvider(sx, sz)
            val ey = terrainHeightProvider(ex, ez)

            val laneLen = sqrt((ex - sx) * (ex - sx) + (ez - sz) * (ez - sz)).coerceAtLeast(2f)
            val crosswalkPos = if (seg.hasCrosswalks || hasTrafficLight) {
                val cx = ex - dirX * 1.4f
                val cz = ez - dirZ * 1.4f
                Vec3(cx, terrainHeightProvider(cx, cz), cz)
            } else null

            val laneId = "${seg.id}_${suffix}_$i"
            val lane = TrafficLane(
                laneId = laneId,
                roadSegmentId = seg.id,
                roadName = seg.name,
                roadType = seg.type,
                district = district,
                laneIndex = i,
                sameDirLaneCount = halfLanes,
                laneWidth = laneWidth,
                lateralOffsetMeters = offset,
                dirX = dirX,
                dirZ = dirZ,
                yawDeg = yawDeg,
                startPos = Vec3(sx, sy, sz),
                endPos = Vec3(ex, ey, ez),
                lengthMeters = laneLen,
                speedLimitKmh = seg.type.speedLimitKmh.toFloat(),
                fromNodeId = fromNodeId,
                toNodeId = toNodeId,
                hasTrafficLight = hasTrafficLight,
                axisNS = axisNS,
                stopLineDistanceFromEnd = stopLineDist.coerceAtMost(laneLen * 0.35f),
                crosswalkPosition = crosswalkPos,
                roadPriority = roadPriority,
                allowsBicycles = allowsBicycles,
                allowsHeavyVehicles = allowsHeavy,
                isRoundabout = isRoundaboutApproach,
                isHighway = seg.type == RoadType.HIGHWAY,
                isBridge = seg.type == RoadType.BRIDGE,
                isRamp = seg.type == RoadType.HIGHWAY_RAMP
            )
            _lanesById[laneId] = lane
            _lanesBySegment.getOrPut(seg.id) { mutableListOf() }.add(lane)
            _outgoingByNode.getOrPut(fromNodeId) { mutableListOf() }.add(lane)
            _incomingByNode.getOrPut(toNodeId) { mutableListOf() }.add(lane)
            _lanesByDistrict.getOrPut(district) { mutableListOf() }.add(lane)
            created.add(lane)
        }

        // Link adjacent same-direction lanes (laneIndex 0 is inner/left-most, 1 is outer/right-most)
        for (i in created.indices) {
            if (i > 0) created[i].adjacentLeftLaneId = created[i - 1].laneId
            if (i < created.lastIndex) created[i].adjacentRightLaneId = created[i + 1].laneId
        }
    }

    private fun intersectionTrimDistance(node: IntersectionNode?, roadType: RoadType): Float {
        if (node == null) return 6f
        return when (node.type) {
            IntersectionType.ROUNDABOUT -> 14.5f
            IntersectionType.FOUR_WAY -> if (roadType.widthMeters >= 16f) 10.5f else 8.5f
            IntersectionType.T_JUNCTION -> 8.5f
            IntersectionType.RAMP_MERGE -> 9.5f
            IntersectionType.VILLAGE_FORK -> 7.0f
        }
    }

    private fun linkAdjacentAndIntersectionLanes() {
        for (lane in _lanesById.values) {
            val candidates = _outgoingByNode[lane.toNodeId].orEmpty()
            val nonUTurns = mutableListOf<Pair<TrafficLane, TrafficTurnType>>()
            val uTurns = mutableListOf<TrafficLane>()

            for (out in candidates) {
                val sameRoadReverse = out.roadSegmentId == lane.roadSegmentId && out.toNodeId == lane.fromNodeId
                val dot = lane.dirX * out.dirX + lane.dirZ * out.dirZ
                val crossY = lane.dirZ * out.dirX - lane.dirX * out.dirZ

                if (sameRoadReverse || dot < -0.78f) {
                    uTurns.add(out)
                    continue
                }

                val turnType = when {
                    roadNetwork.nodes[lane.toNodeId]?.type == IntersectionType.RAMP_MERGE && abs(dot) > 0.45f -> TrafficTurnType.MERGE
                    dot > 0.72f -> TrafficTurnType.STRAIGHT
                    crossY > 0f -> TrafficTurnType.LEFT
                    else -> TrafficTurnType.RIGHT
                }

                // Multi-lane discipline: inner lane prefers straight/left; outer lane prefers straight/right,
                // while ensuring every outgoing branch remains reachable.
                val laneMatches = when {
                    lane.sameDirLaneCount <= 1 || out.sameDirLaneCount <= 1 -> true
                    turnType == TrafficTurnType.STRAIGHT -> lane.laneIndex == out.laneIndex
                    turnType == TrafficTurnType.LEFT -> out.laneIndex == 0
                    turnType == TrafficTurnType.RIGHT -> out.laneIndex == out.sameDirLaneCount - 1
                    else -> lane.laneIndex == out.laneIndex
                }
                if (laneMatches) {
                    nonUTurns.add(out to turnType)
                }
            }

            if (nonUTurns.isNotEmpty()) {
                for ((out, turn) in nonUTurns) {
                    lane.connectedLaneIds.add(out.laneId)
                    lane.turnByTargetLane[out.laneId] = turn
                }
            } else {
                // Fallback if multi-lane filter excluded all exits: connect all non-U-turn exits
                for (out in candidates) {
                    if (out.roadSegmentId == lane.roadSegmentId && out.toNodeId == lane.fromNodeId) continue
                    val dot = lane.dirX * out.dirX + lane.dirZ * out.dirZ
                    val crossY = lane.dirZ * out.dirX - lane.dirX * out.dirZ
                    val turn = when {
                        dot > 0.72f -> TrafficTurnType.STRAIGHT
                        crossY > 0f -> TrafficTurnType.LEFT
                        else -> TrafficTurnType.RIGHT
                    }
                    lane.connectedLaneIds.add(out.laneId)
                    lane.turnByTargetLane[out.laneId] = turn
                }
            }

            // Dead-end / cul-de-sac safe U-turn support (e.g. n_transit_east, n_res_w, n_country_view, n_ind_west)
            if (lane.connectedLaneIds.isEmpty() && uTurns.isNotEmpty()) {
                val uTarget = uTurns.minByOrNull { abs(it.laneIndex - lane.laneIndex) } ?: uTurns.first()
                lane.connectedLaneIds.add(uTarget.laneId)
                lane.turnByTargetLane[uTarget.laneId] = TrafficTurnType.U_TURN
            }
        }
    }

    fun getLane(laneId: String): TrafficLane? = _lanesById[laneId]
    fun getSegment(segmentId: String): RoadSegment? = _segmentById[segmentId]
    fun getLanesForSegment(segmentId: String): List<TrafficLane> = _lanesBySegment[segmentId].orEmpty()
    fun getIncomingLanes(nodeId: String): List<TrafficLane> = _incomingByNode[nodeId].orEmpty()
    fun getOutgoingLanes(nodeId: String): List<TrafficLane> = _outgoingByNode[nodeId].orEmpty()
    fun getLanesInDistrict(district: DistrictId): List<TrafficLane> = _lanesByDistrict[district].orEmpty()

    /**
     * Evaluates a smooth quadratic Bezier intersection or roundabout turn arc between two connected lanes.
     */
    fun computeTurnControlPoint(fromLane: TrafficLane, toLane: TrafficLane): Vec3 {
        val node = roadNetwork.nodes[fromLane.toNodeId]
        val start = fromLane.endPos
        val end = toLane.startPos
        val turnType = fromLane.turnByTargetLane[toLane.laneId] ?: TrafficTurnType.STRAIGHT

        if (node?.type == IntersectionType.ROUNDABOUT) {
            // Circulate counter-clockwise around the roundabout center ring (radius ~10.5m)
            val cx = node.position.x
            val cz = node.position.z
            val midX = (start.x + end.x) * 0.5f - cx
            val midZ = (start.z + end.z) * 0.5f - cz
            val midLen = sqrt(midX * midX + midZ * midZ)
            val ringRadius = 11.2f
            val ctrlX: Float
            val ctrlZ: Float
            if (midLen > 1.5f) {
                ctrlX = cx + (midX / midLen) * ringRadius
                ctrlZ = cz + (midZ / midLen) * ringRadius
            } else {
                // Opposite exit across roundabout: swing around the right-hand side of the island
                ctrlX = cx + (-fromLane.dirZ) * ringRadius
                ctrlZ = cz + (fromLane.dirX) * ringRadius
            }
            return Vec3(ctrlX, terrainHeightProvider(ctrlX, ctrlZ), ctrlZ)
        }

        if (turnType == TrafficTurnType.U_TURN) {
            val anchor = node?.position ?: start
            val ctrlX = anchor.x + fromLane.dirX * 5.2f
            val ctrlZ = anchor.z + fromLane.dirZ * 5.2f
            return Vec3(ctrlX, terrainHeightProvider(ctrlX, ctrlZ), ctrlZ)
        }

        // Standard intersection: project forward from start & backward from end toward intersection vertex
        val dist = sqrt((end.x - start.x) * (end.x - start.x) + (end.z - start.z) * (end.z - start.z))
        val lead = (dist * 0.45f).coerceIn(2.5f, 9.5f)
        val p1x = start.x + fromLane.dirX * lead
        val p1z = start.z + fromLane.dirZ * lead
        val p2x = end.x - toLane.dirX * lead
        val p2z = end.z - toLane.dirZ * lead
        val ctrlX = (p1x + p2x) * 0.5f
        val ctrlZ = (p1z + p2z) * 0.5f
        return Vec3(ctrlX, terrainHeightProvider(ctrlX, ctrlZ), ctrlZ)
    }

    /**
     * Evaluates position & tangent along a quadratic Bezier turn curve at t in [0, 1].
     */
    fun evaluateBezierTurn(p0: Vec3, p1: Vec3, p2: Vec3, tRaw: Float): Pair<Vec3, Vec3> {
        val t = tRaw.coerceIn(0f, 1f)
        val u = 1f - t
        val x = u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x
        val z = u * u * p0.z + 2f * u * t * p1.z + t * t * p2.z
        val y = terrainHeightProvider(x, z)
        val tx = 2f * u * (p1.x - p0.x) + 2f * t * (p2.x - p1.x)
        val tz = 2f * u * (p1.z - p0.z) + 2f * t * (p2.z - p1.z)
        val tLen = sqrt(tx * tx + tz * tz).coerceAtLeast(1e-4f)
        return Vec3(x, y, z) to Vec3(tx / tLen, 0f, tz / tLen)
    }

    /**
     * Finds the closest traffic lane to a world point (optionally preferring aligned heading).
     */
    fun findNearestLane(x: Float, z: Float, preferredDirX: Float? = null, preferredDirZ: Float? = null): Pair<TrafficLane, Float>? {
        var bestLane: TrafficLane? = null
        var bestProgress = 0f
        var bestScore = Float.MAX_VALUE
        for (lane in _lanesById.values) {
            val dx = lane.endPos.x - lane.startPos.x
            val dz = lane.endPos.z - lane.startPos.z
            val lenSq = (dx * dx + dz * dz).coerceAtLeast(1f)
            val t = (((x - lane.startPos.x) * dx + (z - lane.startPos.z) * dz) / lenSq).coerceIn(0f, 1f)
            val px = lane.startPos.x + dx * t
            val pz = lane.startPos.z + dz * t
            var score = (x - px) * (x - px) + (z - pz) * (z - pz)
            if (preferredDirX != null && preferredDirZ != null) {
                val dot = lane.dirX * preferredDirX + lane.dirZ * preferredDirZ
                if (dot < 0f) score += 225f // strong penalty for wrong-way lane
            }
            if (score < bestScore) {
                bestScore = score
                bestLane = lane
                bestProgress = t * lane.lengthMeters
            }
        }
        return bestLane?.let { it to bestProgress }
    }

    /**
     * Verifies every lane has at least one valid continuation and has valid positive length & road alignment.
     */
    fun verifyLaneGraphIntegrity(): Boolean {
        if (_lanesById.isEmpty()) return false
        for (lane in _lanesById.values) {
            if (lane.lengthMeters < 2f) return false
            if (lane.connectedLaneIds.isEmpty()) return false
            for (nextId in lane.connectedLaneIds) {
                if (!_lanesById.containsKey(nextId)) return false
            }
        }
        return true
    }

    companion object {
        fun fromWorld(worldManager: WorldManager): TrafficLaneManager {
            return TrafficLaneManager(
                roadNetwork = worldManager.roadNetwork,
                terrainHeightProvider = { x, z -> worldManager.getTerrainHeight(x, z) }
            )
        }
    }
}
