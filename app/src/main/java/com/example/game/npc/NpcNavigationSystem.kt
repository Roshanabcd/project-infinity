package com.example.game.npc

import com.example.game.math.AABB
import com.example.game.math.Vec3
import com.example.game.world.DistrictId
import com.example.game.world.RoadSegment
import com.example.game.world.RoadType
import com.example.game.world.SectorId
import com.example.game.world.TerrainSystem
import com.example.game.world.WorldManager
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class PedNodeKind {
    SIDEWALK,
    CROSSWALK_ENTRY,
    PARK_PATH,
    BOARDWALK,
    BRIDGE_WALKWAY,
    TRAIL,
    PLAZA
}

data class PedNavNode(
    val id: Int,
    val position: Vec3,
    val district: DistrictId,
    val sectorId: SectorId,
    val kind: PedNodeKind,
    val intersectionId: String? = null
)

data class PedNavEdge(
    val fromNodeId: Int,
    val toNodeId: Int,
    val lengthMeters: Float,
    val isCrosswalk: Boolean = false,
    val crosswalkAxisNS: Boolean = false,
    val hasTrafficLight: Boolean = false,
    val intersectionId: String? = null
)

data class PedPathWaypoint(
    val position: Vec3,
    val nodeId: Int,
    val isCrosswalkStep: Boolean = false,
    val crosswalkAxisNS: Boolean = false,
    val hasTrafficLight: Boolean = false,
    val intersectionId: String? = null
)

data class PedPathResult(
    val waypoints: List<PedPathWaypoint>,
    val reachable: Boolean
)

data class PendingPathRequest(
    val npcId: Int,
    val startPos: Vec3,
    val goalPos: Vec3,
    val priority: Int = 0
)

/**
 * Phase 3.1 Pedestrian Navigation Graph, A* Pathfinding, Path Smoothing, Crosswalk Registry
 * and District Activity Point System derived directly from WorldManager geometry.
 */
class NpcNavigationSystem(private val world: WorldManager) {

    private val _nodes = ArrayList<PedNavNode>(640)
    val nodes: List<PedNavNode> get() = _nodes

    private val _adjacency = HashMap<Int, MutableList<PedNavEdge>>(640)
    private val _nodesByDistrict = HashMap<DistrictId, MutableList<PedNavNode>>(8)
    private val _nodesBySector = HashMap<SectorId, MutableList<PedNavNode>>(36)

    private val _activityPoints = ArrayList<NpcActivityPoint>(96)
    val activityPoints: List<NpcActivityPoint> get() = _activityPoints
    private val _activitiesByDistrict = HashMap<DistrictId, MutableList<NpcActivityPoint>>(8)
    private val _activitiesBySector = HashMap<SectorId, MutableList<NpcActivityPoint>>(36)

    var crosswalkEdgeCount: Int = 0
        private set

    // Spatial lookup bucket (24m cells) for O(1) nearest-node search
    private val cellSize = 24f
    private val nodeGrid = HashMap<Long, MutableList<Int>>(256)

    // Per-frame budgeted pathfinding queue
    private val requestQueue = ArrayDeque<PendingPathRequest>(64)
    private val queuedNpcIds = HashSet<Int>(64)
    val pendingRequestCount: Int get() = requestQueue.size

    private val colliderScratch = ArrayList<AABB>(32)

    init {
        buildGraphFromWorld()
        buildDistrictActivityPoints()
    }

    private fun buildGraphFromWorld() {
        val sidewalkCornerBuckets = HashMap<String, MutableList<Int>>(128)

        // 1. Generate left & right sidewalks along every walkable road segment
        for (seg in world.roadNetwork.segments) {
            // Skip expressway ramps without pedestrian paths
            if (seg.type == RoadType.HIGHWAY_RAMP) continue

            val dx = seg.end.x - seg.start.x
            val dz = seg.end.z - seg.start.z
            val len = sqrt(dx * dx + dz * dz)
            if (len < 4f) continue

            val dirX = dx / len
            val dirZ = dz / len
            // Left perpendicular normal
            val perpX = -dirZ
            val perpZ = dirX

            val halfW = seg.type.widthMeters * 0.5f
            val sidewalkOffset = when (seg.type) {
                RoadType.BRIDGE -> halfW - 1.15f // Raised bridge pedestrian deck margin
                RoadType.DIRT_ROAD -> halfW + 1.55f
                RoadType.HIGHWAY -> halfW + 2.8f
                else -> halfW + 2.35f
            }
            val nodeKind = when (seg.type) {
                RoadType.BRIDGE -> PedNodeKind.BRIDGE_WALKWAY
                RoadType.DIRT_ROAD -> PedNodeKind.TRAIL
                RoadType.COASTAL_BOULEVARD -> PedNodeKind.BOARDWALK
                else -> PedNodeKind.SIDEWALK
            }

            // Inset from intersection centers so sidewalk corners align cleanly with crosswalk stops
            val endInset = when (seg.type) {
                RoadType.BRIDGE -> 3.0f
                RoadType.DIRT_ROAD -> 4.0f
                else -> (halfW + 2.2f).coerceAtMost(len * 0.25f)
            }
            val usableLen = (len - endInset * 2f).coerceAtLeast(4f)
            val steps = max(2, ceil(usableLen / 26f).toInt())

            val sides = if (seg.type == RoadType.DIRT_ROAD) floatArrayOf(1f) else floatArrayOf(-1f, 1f)
            val sideFirstNodes = IntArray(sides.size) { -1 }
            val sideLastNodes = IntArray(sides.size) { -1 }

            for (sIdx in sides.indices) {
                val side = sides[sIdx]
                var prevId = -1
                for (k in 0..steps) {
                    val t = k.toFloat() / steps.toFloat()
                    val distAlong = endInset + usableLen * t
                    val rx = seg.start.x + dirX * distAlong + perpX * sidewalkOffset * side
                    val rz = seg.start.z + dirZ * distAlong + perpZ * sidewalkOffset * side

                    val safePos = validatePedestrianPoint(rx, rz, seg.type == RoadType.BRIDGE) ?: continue
                    val kind = if (k == 0 || k == steps) PedNodeKind.CROSSWALK_ENTRY else nodeKind
                    val intersectionTag = when (k) {
                        0 -> seg.startNodeId
                        steps -> seg.endNodeId
                        else -> null
                    }
                    val nodeId = addNode(safePos, kind, intersectionTag)
                    if (sideFirstNodes[sIdx] < 0) sideFirstNodes[sIdx] = nodeId
                    sideLastNodes[sIdx] = nodeId

                    if (prevId >= 0) {
                        addBidirectionalEdge(prevId, nodeId, isCrosswalk = false)
                    }
                    prevId = nodeId
                }

                // Register corner entries for intersection crosswalk linking
                if (sideFirstNodes[sIdx] >= 0) {
                    sidewalkCornerBuckets.getOrPut(seg.startNodeId) { mutableListOf() }.add(sideFirstNodes[sIdx])
                }
                if (sideLastNodes[sIdx] >= 0) {
                    sidewalkCornerBuckets.getOrPut(seg.endNodeId) { mutableListOf() }.add(sideLastNodes[sIdx])
                }
            }

            // Connect opposing sidewalks across the road at start & end via crosswalk edges
            if (sides.size == 2 && seg.type != RoadType.BRIDGE) {
                val startInter = world.roadNetwork.nodes[seg.startNodeId]
                val endInter = world.roadNetwork.nodes[seg.endNodeId]
                val crossingAxisNS = abs(perpZ) >= abs(perpX)
                if (sideFirstNodes[0] >= 0 && sideFirstNodes[1] >= 0) {
                    addBidirectionalEdge(
                        sideFirstNodes[0],
                        sideFirstNodes[1],
                        isCrosswalk = true,
                        crosswalkAxisNS = crossingAxisNS,
                        hasTrafficLight = startInter?.hasTrafficLights == true,
                        intersectionId = seg.startNodeId
                    )
                }
                if (sideLastNodes[0] >= 0 && sideLastNodes[1] >= 0) {
                    addBidirectionalEdge(
                        sideLastNodes[0],
                        sideLastNodes[1],
                        isCrosswalk = true,
                        crosswalkAxisNS = crossingAxisNS,
                        hasTrafficLight = endInter?.hasTrafficLights == true,
                        intersectionId = seg.endNodeId
                    )
                }
            }
        }

        // 2. Stitch adjacent sidewalk corner nodes around each intersection into a continuous perimeter
        for ((interId, cornerIds) in sidewalkCornerBuckets) {
            val inter = world.roadNetwork.nodes[interId] ?: continue
            val unique = cornerIds.distinct()
            for (i in unique.indices) {
                for (j in i + 1 until unique.size) {
                    val a = _nodes[unique[i]]
                    val b = _nodes[unique[j]]
                    val dist = distXZ(a.position, b.position)
                    if (dist > 28f || dist < 0.8f) continue
                    if (hasEdge(a.id, b.id)) continue
                    // Determine if this link crosses a road or hugs a corner sidewalk
                    val midX = (a.position.x + b.position.x) * 0.5f
                    val midZ = (a.position.z + b.position.z) * 0.5f
                    val crossesRoad = world.roadNetwork.isPointOnRoad(midX, midZ, -0.5f)
                    if (crossesRoad) {
                        val axisNS = abs(b.position.z - a.position.z) >= abs(b.position.x - a.position.x)
                        addBidirectionalEdge(
                            a.id, b.id,
                            isCrosswalk = true,
                            crosswalkAxisNS = axisNS,
                            hasTrafficLight = inter.hasTrafficLights,
                            intersectionId = interId
                        )
                    } else if (isSegmentClear(a.position, b.position)) {
                        addBidirectionalEdge(a.id, b.id, isCrosswalk = false)
                    }
                }
            }
        }

        // 3. Add Park pathways, Coastal Boardwalk, Plaza promenades & Countryside scenic trails
        addCustomLoop(
            points = listOf(
                Vec3(-16f, 0f, -16f), Vec3(-38f, 0f, -16f), Vec3(-60f, 0f, -16f),
                Vec3(-60f, 0f, -40f), Vec3(-60f, 0f, -62f),
                Vec3(-38f, 0f, -62f), Vec3(-16f, 0f, -62f), Vec3(-16f, 0f, -40f)
            ),
            kind = PedNodeKind.PARK_PATH,
            closed = true
        )
        // Park diagonal paths meeting at fountain plaza (-38, -38)
        addCustomLoop(
            points = listOf(Vec3(-16f, 0f, -16f), Vec3(-30f, 0f, -30f), Vec3(-46f, 0f, -46f), Vec3(-60f, 0f, -62f)),
            kind = PedNodeKind.PARK_PATH,
            closed = false
        )
        // Coastal Boardwalk promenade along Z = 151 (safe above shoreline)
        addCustomLoop(
            points = listOf(
                Vec3(-250f, 0f, 151f), Vec3(-210f, 0f, 151f), Vec3(-170f, 0f, 151f),
                Vec3(-130f, 0f, 151f), Vec3(-90f, 0f, 151f), Vec3(-50f, 0f, 151f),
                Vec3(-18f, 0f, 151f), Vec3(58f, 0f, 151f), Vec3(88f, 0f, 151f)
            ),
            kind = PedNodeKind.BOARDWALK,
            closed = false
        )
        // Downtown Galleria Plaza walk
        addCustomLoop(
            points = listOf(
                Vec3(-52f, 0f, -135f), Vec3(-22f, 0f, -135f), Vec3(22f, 0f, -135f), Vec3(52f, 0f, -135f),
                Vec3(52f, 0f, -172f), Vec3(-52f, 0f, -172f)
            ),
            kind = PedNodeKind.PLAZA,
            closed = true
        )
        // Civic & Hospital plaza walkway
        addCustomLoop(
            points = listOf(
                Vec3(132f, 0f, -148f), Vec3(172f, 0f, -148f), Vec3(222f, 0f, -148f),
                Vec3(222f, 0f, -218f), Vec3(172f, 0f, -218f), Vec3(132f, 0f, -218f)
            ),
            kind = PedNodeKind.PLAZA,
            closed = true
        )
        // Countryside Pinecrest overlook trail
        addCustomLoop(
            points = listOf(
                Vec3(-190f, 0f, -178f), Vec3(-206f, 0f, -206f), Vec3(-224f, 0f, -224f),
                Vec3(-238f, 0f, -238f), Vec3(-246f, 0f, -232f)
            ),
            kind = PedNodeKind.TRAIL,
            closed = false
        )

        // 4. Bridge any close proximity custom pathway nodes onto the sidewalk graph
        stitchNearbyNodes(maxConnectDist = 18f)
    }

    private fun addCustomLoop(points: List<Vec3>, kind: PedNodeKind, closed: Boolean) {
        val ids = ArrayList<Int>(points.size)
        for (pt in points) {
            val valid = validatePedestrianPoint(pt.x, pt.z, allowElevated = false) ?: continue
            ids.add(addNode(valid, kind, null))
        }
        for (i in 0 until ids.size - 1) {
            val a = _nodes[ids[i]]
            val b = _nodes[ids[i + 1]]
            if (isSegmentClear(a.position, b.position)) {
                addBidirectionalEdge(a.id, b.id, isCrosswalk = false)
            }
        }
        if (closed && ids.size >= 3) {
            val a = _nodes[ids.last()]
            val b = _nodes[ids.first()]
            if (isSegmentClear(a.position, b.position)) {
                addBidirectionalEdge(a.id, b.id, isCrosswalk = false)
            }
        }
    }

    private fun stitchNearbyNodes(maxConnectDist: Float) {
        for (i in _nodes.indices) {
            val a = _nodes[i]
            val adj = _adjacency[a.id]
            if (adj != null && adj.size >= 3) continue
            var bestId = -1
            var bestDist = maxConnectDist
            val cx = floor(a.position.x / cellSize).toInt()
            val cz = floor(a.position.z / cellSize).toInt()
            for (gx in cx - 1..cx + 1) {
                for (gz in cz - 1..cz + 1) {
                    val bucket = nodeGrid[packCell(gx, gz)] ?: continue
                    for (otherId in bucket) {
                        if (otherId == a.id || hasEdge(a.id, otherId)) continue
                        val b = _nodes[otherId]
                        val d = distXZ(a.position, b.position)
                        if (d in 1.2f..bestDist && isSegmentClear(a.position, b.position)) {
                            bestDist = d
                            bestId = otherId
                        }
                    }
                }
            }
            if (bestId >= 0) {
                addBidirectionalEdge(a.id, bestId, isCrosswalk = false)
            }
        }
    }

    private fun buildDistrictActivityPoints() {
        data class RawSpot(
            val id: String,
            val x: Float,
            val z: Float,
            val yaw: Float,
            val type: NpcActivityType,
            val capacity: Int
        )

        val candidates = listOf(
            // Sunset District (Central core)
            RawSpot("act_sun_bench_1", -24f, -24f, 135f, NpcActivityType.BENCH_SIT, 2),
            RawSpot("act_sun_bench_2", -52f, -24f, 45f, NpcActivityType.BENCH_SIT, 2),
            RawSpot("act_sun_bench_3", -24f, -52f, 225f, NpcActivityType.BENCH_SIT, 2),
            RawSpot("act_sun_park_jog_1", -38f, -18f, 90f, NpcActivityType.PARK_JOG, 2),
            RawSpot("act_sun_park_stroll", -48f, -48f, 45f, NpcActivityType.PARK_STROLL, 2),
            RawSpot("act_sun_shop_1", 14f, 26f, 270f, NpcActivityType.SHOP_WINDOW, 2),
            RawSpot("act_sun_shop_2", 14f, -26f, 270f, NpcActivityType.SHOP_WINDOW, 2),
            RawSpot("act_sun_bus_1", -11.5f, 34f, 90f, NpcActivityType.BUS_STOP_WAIT, 3),
            RawSpot("act_sun_plaza_chat", 24f, -24f, 180f, NpcActivityType.SOCIAL_CHAT, 3),
            RawSpot("act_sun_res_chat", -24f, 28f, 0f, NpcActivityType.SOCIAL_CHAT, 2),

            // Downtown Financial District
            RawSpot("act_dt_plaza_1", -18f, -142f, 0f, NpcActivityType.PLAZA_STAND, 3),
            RawSpot("act_dt_plaza_2", 20f, -142f, 180f, NpcActivityType.SOCIAL_CHAT, 3),
            RawSpot("act_dt_shop_1", 14f, -172f, 270f, NpcActivityType.SHOP_WINDOW, 2),
            RawSpot("act_dt_bus_1", -12f, -212f, 90f, NpcActivityType.BUS_STOP_WAIT, 3),
            RawSpot("act_dt_bench_1", 44f, -162f, 90f, NpcActivityType.BENCH_SIT, 2),
            RawSpot("act_dt_plaza_3", -38f, -220f, 135f, NpcActivityType.PLAZA_STAND, 2),

            // Residential Neighborhood
            RawSpot("act_res_bench_1", -156f, -22f, 0f, NpcActivityType.BENCH_SIT, 2),
            RawSpot("act_res_chat_1", -166f, 26f, 90f, NpcActivityType.SOCIAL_CHAT, 2),
            RawSpot("act_res_stroll_1", -216f, -34f, 180f, NpcActivityType.PARK_STROLL, 2),
            RawSpot("act_res_bus_1", -178f, 12f, 270f, NpcActivityType.BUS_STOP_WAIT, 2),
            RawSpot("act_res_chat_2", -142f, 64f, 45f, NpcActivityType.SOCIAL_CHAT, 2),

            // Government & Civic Quarter
            RawSpot("act_civ_plaza_1", 156f, -152f, 0f, NpcActivityType.PLAZA_STAND, 3),
            RawSpot("act_civ_hospital_1", 216f, -158f, 270f, NpcActivityType.BUS_STOP_WAIT, 3),
            RawSpot("act_civ_bench_1", 148f, -214f, 90f, NpcActivityType.BENCH_SIT, 2),
            RawSpot("act_civ_chat_1", 206f, -212f, 180f, NpcActivityType.SOCIAL_CHAT, 2),

            // Transportation Hub
            RawSpot("act_tr_bus_1", 152f, -14f, 180f, NpcActivityType.BUS_STOP_WAIT, 3),
            RawSpot("act_tr_fuel_1", 224f, 16f, 0f, NpcActivityType.FUEL_STATION_WAIT, 2),
            RawSpot("act_tr_plaza_1", 136f, 18f, 270f, NpcActivityType.PLAZA_STAND, 2),
            RawSpot("act_tr_chat_1", 232f, -16f, 90f, NpcActivityType.SOCIAL_CHAT, 2),

            // Industrial & Harbor District
            RawSpot("act_ind_work_1", 148f, 148f, 90f, NpcActivityType.WAREHOUSE_WORK, 2),
            RawSpot("act_ind_work_2", 216f, 162f, 270f, NpcActivityType.WAREHOUSE_WORK, 2),
            RawSpot("act_ind_work_3", 168f, 218f, 180f, NpcActivityType.WAREHOUSE_WORK, 2),
            RawSpot("act_ind_bus_1", 178f, 142f, 0f, NpcActivityType.BUS_STOP_WAIT, 2),

            // Coastal Waterfront & Beach
            RawSpot("act_coast_gaze_1", -140f, 153f, 0f, NpcActivityType.WATERFRONT_GAZE, 3),
            RawSpot("act_coast_gaze_2", -66f, 153f, 0f, NpcActivityType.WATERFRONT_GAZE, 3),
            RawSpot("act_coast_gaze_3", 72f, 153f, 0f, NpcActivityType.WATERFRONT_GAZE, 2),
            RawSpot("act_coast_jog_1", -190f, 151f, 90f, NpcActivityType.PARK_JOG, 2),
            RawSpot("act_coast_bench_1", -96f, 150f, 0f, NpcActivityType.BENCH_SIT, 2),
            RawSpot("act_coast_chat_1", -30f, 151f, 45f, NpcActivityType.SOCIAL_CHAT, 3),

            // Countryside Hills & Scenic Overlook
            RawSpot("act_cnt_view_1", -238f, -238f, 135f, NpcActivityType.WATERFRONT_GAZE, 2),
            RawSpot("act_cnt_stroll_1", -204f, -198f, 45f, NpcActivityType.PARK_STROLL, 2),
            RawSpot("act_cnt_chat_1", -182f, -172f, 225f, NpcActivityType.SOCIAL_CHAT, 2)
        )

        for (raw in candidates) {
            val safe = validatePedestrianPoint(raw.x, raw.z, allowElevated = false)
                ?: world.findNearestSafePosition(Vec3(raw.x, 0f, raw.z), 0.55f)
            if (world.terrain.isDeepWaterBlocked(safe.x, safe.z, safe.y)) continue
            val district = world.getPrimaryDistrictAt(safe.x, safe.z)
            val sector = SectorId.fromWorld(safe.x, safe.z)
            val point = NpcActivityPoint(
                id = raw.id,
                position = safe,
                facingYawDeg = raw.yaw,
                district = district,
                sectorId = sector,
                activityType = raw.type,
                capacity = raw.capacity,
                approachPosition = safe
            )
            _activityPoints.add(point)
            _activitiesByDistrict.getOrPut(district) { mutableListOf() }.add(point)
            _activitiesBySector.getOrPut(sector) { mutableListOf() }.add(point)
        }
    }

    private fun addNode(pos: Vec3, kind: PedNodeKind, intersectionId: String?): Int {
        // Reuse existing node within 2.0m to keep graph compact and connected
        val existing = findNodeWithin(pos.x, pos.z, 2.0f)
        if (existing >= 0) return existing

        val id = _nodes.size
        val district = world.getPrimaryDistrictAt(pos.x, pos.z)
        val sector = SectorId.fromWorld(pos.x, pos.z)
        val node = PedNavNode(id, pos, district, sector, kind, intersectionId)
        _nodes.add(node)
        _adjacency[id] = mutableListOf()
        _nodesByDistrict.getOrPut(district) { mutableListOf() }.add(node)
        _nodesBySector.getOrPut(sector) { mutableListOf() }.add(node)

        val cellKey = packCell(floor(pos.x / cellSize).toInt(), floor(pos.z / cellSize).toInt())
        nodeGrid.getOrPut(cellKey) { mutableListOf() }.add(id)
        return id
    }

    private fun addBidirectionalEdge(
        aId: Int,
        bId: Int,
        isCrosswalk: Boolean,
        crosswalkAxisNS: Boolean = false,
        hasTrafficLight: Boolean = false,
        intersectionId: String? = null
    ) {
        if (aId == bId || hasEdge(aId, bId)) return
        val len = distXZ(_nodes[aId].position, _nodes[bId].position)
        if (len < 0.25f) return
        _adjacency[aId]?.add(PedNavEdge(aId, bId, len, isCrosswalk, crosswalkAxisNS, hasTrafficLight, intersectionId))
        _adjacency[bId]?.add(PedNavEdge(bId, aId, len, isCrosswalk, crosswalkAxisNS, hasTrafficLight, intersectionId))
        if (isCrosswalk) crosswalkEdgeCount++
    }

    private fun hasEdge(aId: Int, bId: Int): Boolean {
        val edges = _adjacency[aId] ?: return false
        for (i in edges.indices) {
            if (edges[i].toNodeId == bId) return true
        }
        return false
    }

    fun getEdgesFrom(nodeId: Int): List<PedNavEdge> = _adjacency[nodeId].orEmpty()

    fun getNodesInDistrict(district: DistrictId): List<PedNavNode> = _nodesByDistrict[district].orEmpty()

    fun getNodesInSector(sectorId: SectorId): List<PedNavNode> = _nodesBySector[sectorId].orEmpty()

    fun getActivitiesInDistrict(district: DistrictId): List<NpcActivityPoint> = _activitiesByDistrict[district].orEmpty()

    fun getActivitiesInSector(sectorId: SectorId): List<NpcActivityPoint> = _activitiesBySector[sectorId].orEmpty()

    /**
     * Enqueues a pathfinding request processed within a bounded per-frame budget.
     */
    fun enqueuePathRequest(npcId: Int, startPos: Vec3, goalPos: Vec3, priority: Int = 0) {
        if (!queuedNpcIds.add(npcId)) return
        if (priority > 0) {
            requestQueue.addFirst(PendingPathRequest(npcId, startPos, goalPos, priority))
        } else {
            requestQueue.addLast(PendingPathRequest(npcId, startPos, goalPos, priority))
        }
    }

    fun clearQueuedRequest(npcId: Int) {
        if (queuedNpcIds.remove(npcId)) {
            requestQueue.removeAll { it.npcId == npcId }
        }
    }

    /**
     * Processes up to [maxRequests] queued A* pathfinding jobs per frame to prevent frame spikes.
     */
    fun processPathQueue(maxRequests: Int, onResult: (npcId: Int, result: PedPathResult) -> Unit) {
        var processed = 0
        while (processed < maxRequests && requestQueue.isNotEmpty()) {
            val req = requestQueue.removeFirst()
            queuedNpcIds.remove(req.npcId)
            val result = findPath(req.startPos, req.goalPos)
            onResult(req.npcId, result)
            processed++
        }
    }

    /**
     * Computes an A* shortest pedestrian path across the sidewalk/crosswalk/park/trail graph,
     * preferring non-crosswalk sidewalk continuity and applying string-pulling smoothing.
     */
    fun findPath(startPos: Vec3, goalPos: Vec3): PedPathResult {
        val startNode = findNearestNode(startPos.x, startPos.z)
        val goalNode = findNearestNode(goalPos.x, goalPos.z)
        if (startNode == null || goalNode == null) {
            return PedPathResult(emptyList(), reachable = false)
        }
        if (startNode.id == goalNode.id) {
            val safeGoal = validatePedestrianPoint(goalPos.x, goalPos.z, allowElevated = false) ?: goalNode.position
            return PedPathResult(listOf(PedPathWaypoint(safeGoal, goalNode.id)), reachable = true)
        }

        val gScore = HashMap<Int, Float>(64)
        val cameFromNode = HashMap<Int, Int>(64)
        val cameFromEdge = HashMap<Int, PedNavEdge>(64)
        val closed = HashSet<Int>(64)

        data class Frontier(val nodeId: Int, val fScore: Float)
        val open = PriorityQueue<Frontier>(compareBy { it.fScore })

        gScore[startNode.id] = 0f
        open.add(Frontier(startNode.id, distXZ(startNode.position, goalNode.position)))

        var bestFallbackNode = startNode.id
        var bestFallbackDist = distXZ(startNode.position, goalNode.position)
        var expansions = 0
        val maxExpansions = 260

        var reached = false
        while (open.isNotEmpty() && expansions < maxExpansions) {
            val cur = open.poll() ?: break
            if (!closed.add(cur.nodeId)) continue
            expansions++

            if (cur.nodeId == goalNode.id) {
                reached = true
                break
            }

            val curNode = _nodes[cur.nodeId]
            val hToGoal = distXZ(curNode.position, goalNode.position)
            if (hToGoal < bestFallbackDist) {
                bestFallbackDist = hToGoal
                bestFallbackNode = cur.nodeId
            }

            val curG = gScore[cur.nodeId] ?: continue
            val edges = _adjacency[cur.nodeId] ?: continue
            for (i in edges.indices) {
                val edge = edges[i]
                if (closed.contains(edge.toNodeId)) continue
                // Slight crosswalk penalty encourages pedestrians to stay on sidewalks unless crossing is needed
                val edgeCost = edge.lengthMeters + if (edge.isCrosswalk) 4.0f else 0f
                val tentativeG = curG + edgeCost
                val prevBest = gScore[edge.toNodeId] ?: Float.POSITIVE_INFINITY
                if (tentativeG < prevBest) {
                    gScore[edge.toNodeId] = tentativeG
                    cameFromNode[edge.toNodeId] = cur.nodeId
                    cameFromEdge[edge.toNodeId] = edge
                    val nextNode = _nodes[edge.toNodeId]
                    val f = tentativeG + distXZ(nextNode.position, goalNode.position)
                    open.add(Frontier(edge.toNodeId, f))
                }
            }
        }

        val endId = if (reached) goalNode.id else bestFallbackNode
        if (endId == startNode.id && !reached) {
            return PedPathResult(emptyList(), reachable = false)
        }

        val rawWaypoints = ArrayList<PedPathWaypoint>(24)
        var trace = endId
        while (trace != startNode.id) {
            val edge = cameFromEdge[trace]
            val node = _nodes[trace]
            rawWaypoints.add(
                PedPathWaypoint(
                    position = node.position,
                    nodeId = node.id,
                    isCrosswalkStep = edge?.isCrosswalk == true,
                    crosswalkAxisNS = edge?.crosswalkAxisNS == true,
                    hasTrafficLight = edge?.hasTrafficLight == true,
                    intersectionId = edge?.intersectionId
                )
            )
            trace = cameFromNode[trace] ?: break
        }
        rawWaypoints.reverse()

        // Append exact goal position if reachable and unobstructed from last nav node
        if (reached && rawWaypoints.isNotEmpty()) {
            val safeGoal = validatePedestrianPoint(goalPos.x, goalPos.z, allowElevated = false)
            if (safeGoal != null && distXZ(rawWaypoints.last().position, safeGoal) in 0.8f..14f &&
                isSegmentClear(rawWaypoints.last().position, safeGoal)
            ) {
                rawWaypoints.add(PedPathWaypoint(safeGoal, goalNode.id))
            }
        }

        val smoothed = smoothPath(rawWaypoints)
        return PedPathResult(smoothed, reachable = reached)
    }

    /**
     * String-pulling path smoother that removes redundant colinear sidewalk nodes while strictly
     * preserving crosswalk entry/exit nodes and verifying obstacle + water clearance.
     */
    private fun smoothPath(raw: List<PedPathWaypoint>): List<PedPathWaypoint> {
        if (raw.size <= 2) return raw
        val out = ArrayList<PedPathWaypoint>(raw.size)
        out.add(raw[0])
        var anchorIdx = 0
        while (anchorIdx < raw.size - 1) {
            var furthest = anchorIdx + 1
            // Never skip over or collapse crosswalk transition points
            if (!raw[anchorIdx].isCrosswalkStep && !raw[furthest].isCrosswalkStep) {
                var probe = anchorIdx + 2
                while (probe < raw.size) {
                    if (raw[probe].isCrosswalkStep || raw[probe - 1].isCrosswalkStep) break
                    val d = distXZ(raw[anchorIdx].position, raw[probe].position)
                    if (d > 26f) break
                    if (isSegmentClear(raw[anchorIdx].position, raw[probe].position) &&
                        !world.roadNetwork.isPointOnRoad(
                            (raw[anchorIdx].position.x + raw[probe].position.x) * 0.5f,
                            (raw[anchorIdx].position.z + raw[probe].position.z) * 0.5f,
                            0.2f
                        )
                    ) {
                        furthest = probe
                        probe++
                    } else {
                        break
                    }
                }
            }
            out.add(raw[furthest])
            anchorIdx = furthest
        }
        return out
    }

    fun findNearestNode(x: Float, z: Float, maxSearchRadius: Float = 80f): PedNavNode? {
        val cx = floor(x / cellSize).toInt()
        val cz = floor(z / cellSize).toInt()
        var best: PedNavNode? = null
        var bestDistSq = maxSearchRadius * maxSearchRadius

        val ringLimit = max(1, ceil(maxSearchRadius / cellSize).toInt())
        for (ring in 0..min(ringLimit, 4)) {
            for (gx in cx - ring..cx + ring) {
                for (gz in cz - ring..cz + ring) {
                    if (ring > 0 && abs(gx - cx) < ring && abs(gz - cz) < ring) continue
                    val bucket = nodeGrid[packCell(gx, gz)] ?: continue
                    for (i in bucket.indices) {
                        val node = _nodes[bucket[i]]
                        val dx = node.position.x - x
                        val dz = node.position.z - z
                        val dSq = dx * dx + dz * dz
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq
                            best = node
                        }
                    }
                }
            }
            if (best != null) return best
        }

        // Full linear fallback if outside grid search band
        for (i in _nodes.indices) {
            val node = _nodes[i]
            val dx = node.position.x - x
            val dz = node.position.z - z
            val dSq = dx * dx + dz * dz
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                best = node
            }
        }
        return best
    }

    private fun findNodeWithin(x: Float, z: Float, radius: Float): Int {
        val cx = floor(x / cellSize).toInt()
        val cz = floor(z / cellSize).toInt()
        val rSq = radius * radius
        for (gx in cx - 1..cx + 1) {
            for (gz in cz - 1..cz + 1) {
                val bucket = nodeGrid[packCell(gx, gz)] ?: continue
                for (i in bucket.indices) {
                    val id = bucket[i]
                    val p = _nodes[id].position
                    val dx = p.x - x
                    val dz = p.z - z
                    if (dx * dx + dz * dz <= rSq) return id
                }
            }
        }
        return -1
    }

    /**
     * Validates that (x, z) is inside world boundaries, dry ground (not deep water), and free of solid colliders.
     */
    fun validatePedestrianPoint(x: Float, z: Float, allowElevated: Boolean = false): Vec3? {
        val limit = WorldManager.WORLD_HALF_EXTENT - 4f
        if (x < -limit || x > limit || z < -limit || z > limit) return null
        val groundY = sampleWalkableHeight(x, z, allowElevated)
        if (groundY < TerrainSystem.WATER_LEVEL + 0.15f) return null
        if (world.terrain.isDeepWaterBlocked(x, z, groundY)) return null
        if (!isCircleClearOfBuildings(x, z, groundY, 0.55f)) return null
        return Vec3(x, groundY, z)
    }

    fun sampleWalkableHeight(x: Float, z: Float, preferElevated: Boolean = false): Float {
        var y = world.terrain.sampleGroundHeight(x, z, if (preferElevated) 4.5f else 1.5f)
        val walkables = world.spatialGrid.queryWalkableAt(x, z)
        for (i in walkables.indices) {
            val w = walkables[i]
            if (x in w.minX..w.maxX && z in w.minZ..w.maxZ && w.maxY > y && w.maxY < 5.2f) {
                if (preferElevated || w.maxY <= y + 0.45f) {
                    y = w.maxY
                }
            }
        }
        return y
    }

    fun isCircleClearOfBuildings(x: Float, z: Float, groundY: Float, radius: Float): Boolean {
        synchronized(colliderScratch) {
            world.spatialGrid.querySolidNearby(x, z, radius + 1.2f, colliderScratch)
            val rSq = (radius + 0.08f) * (radius + 0.08f)
            for (i in colliderScratch.indices) {
                val box = colliderScratch[i]
                if (box.maxY <= groundY + 0.35f || box.minY >= groundY + 1.85f) continue
                val cx = x.coerceIn(box.minX, box.maxX)
                val cz = z.coerceIn(box.minZ, box.maxZ)
                val dx = x - cx
                val dz = z - cz
                if (dx * dx + dz * dz < rSq) return false
            }
            return true
        }
    }

    /**
     * Checks straight-line clearance between two pedestrian points against solid colliders and deep water.
     */
    fun isSegmentClear(a: Vec3, b: Vec3): Boolean {
        val dist = distXZ(a, b)
        val samples = max(2, ceil(dist / 2.5f).toInt())
        for (k in 1 until samples) {
            val t = k.toFloat() / samples.toFloat()
            val sx = a.x + (b.x - a.x) * t
            val sz = a.z + (b.z - a.z) * t
            val sy = sampleWalkableHeight(sx, sz, preferElevated = abs(a.y - b.y) > 0.5f || a.y > 0.8f)
            if (world.terrain.isDeepWaterBlocked(sx, sz, sy)) return false
            if (!isCircleClearOfBuildings(sx, sz, sy, 0.42f)) return false
        }
        return true
    }

    /**
     * Checks graph connectivity metrics (largest connected component ratio) for automated verification.
     */
    fun computeLargestConnectedComponentRatio(): Float {
        if (_nodes.isEmpty()) return 0f
        val visited = BooleanArray(_nodes.size)
        val queue = ArrayDeque<Int>(_nodes.size)
        var largest = 0
        for (start in _nodes.indices) {
            if (visited[start]) continue
            var count = 0
            visited[start] = true
            queue.add(start)
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                count++
                val edges = _adjacency[cur] ?: continue
                for (i in edges.indices) {
                    val next = edges[i].toNodeId
                    if (!visited[next]) {
                        visited[next] = true
                        queue.add(next)
                    }
                }
            }
            if (count > largest) largest = count
        }
        return largest.toFloat() / _nodes.size.toFloat()
    }

    private fun packCell(gx: Int, gz: Int): Long = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)

    companion object {
        fun distXZ(a: Vec3, b: Vec3): Float {
            val dx = a.x - b.x
            val dz = a.z - b.z
            return sqrt(dx * dx + dz * dz)
        }

        fun yawTowardsDeg(fromX: Float, fromZ: Float, toX: Float, toZ: Float): Float {
            return Math.toDegrees(atan2((toX - fromX).toDouble(), (toZ - fromZ).toDouble())).toFloat()
        }
    }
}
