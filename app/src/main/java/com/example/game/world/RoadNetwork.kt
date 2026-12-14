package com.example.game.world

import com.example.game.math.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class RoadType(val widthMeters: Float, val laneCount: Int, val speedLimitKmh: Int) {
    TWO_LANE(10f, 2, 45),
    FOUR_LANE(16f, 4, 65),
    HIGHWAY(18f, 4, 100),
    HIGHWAY_RAMP(10f, 2, 55),
    ROUNDABOUT(14f, 2, 40),
    COASTAL_BOULEVARD(14f, 2, 50),
    DIRT_ROAD(7.5f, 2, 35),
    BRIDGE(16f, 4, 80)
}

enum class IntersectionType {
    FOUR_WAY,
    T_JUNCTION,
    ROUNDABOUT,
    RAMP_MERGE,
    VILLAGE_FORK
}

data class RoadLane(
    val laneIndex: Int,
    val offsetFromCenterMeters: Float,
    val directionX: Float,
    val directionZ: Float
)

data class IntersectionNode(
    val id: String,
    val position: Vec3,
    val type: IntersectionType,
    val district: DistrictId,
    val hasTrafficLights: Boolean,
    val connectedSegmentIds: MutableList<String> = mutableListOf()
)

data class RoadSegment(
    val id: String,
    val name: String,
    val type: RoadType,
    val startNodeId: String,
    val endNodeId: String,
    val start: Vec3,
    val end: Vec3,
    val lanes: List<RoadLane>,
    val hasSidewalks: Boolean,
    val hasCrosswalks: Boolean,
    val isCurved: Boolean = false
) {
    val lengthMeters: Float = run {
        val dx = end.x - start.x
        val dz = end.z - start.z
        sqrt(dx * dx + dz * dz)
    }
    val yawDeg: Float = Math.toDegrees(atan2((end.x - start.x).toDouble(), (end.z - start.z).toDouble())).toFloat()
}

data class PedestrianRoute(
    val id: String,
    val district: DistrictId,
    val waypoints: List<Vec3>
)

/**
 * Reusable, graph-connected Road Network for the 600m x 600m open world.
 * Produces:
 * - Connected intersection nodes & road segments with lane offsets, directions & speed limits
 * - Pedestrian sidewalk routes
 * - Connectivity verification (BFS across all nodes)
 * - Reusable data ready for Phase 2.3 Vehicles, Phase 3 NPC Traffic & Mission Routing
 */
class RoadNetworkGraph {
    private val _nodes = linkedMapOf<String, IntersectionNode>()
    private val _segments = mutableListOf<RoadSegment>()
    private val _pedestrianRoutes = mutableListOf<PedestrianRoute>()

    val nodes: Map<String, IntersectionNode> get() = _nodes
    val segments: List<RoadSegment> get() = _segments
    val pedestrianRoutes: List<PedestrianRoute> get() = _pedestrianRoutes

    init {
        buildMetroRoadGraph()
        buildPedestrianRoutes()
    }

    private fun addNode(
        id: String,
        x: Float,
        z: Float,
        type: IntersectionType,
        district: DistrictId,
        trafficLights: Boolean = false,
        y: Float = 0f
    ): IntersectionNode {
        val node = IntersectionNode(id, Vec3(x, y, z), type, district, trafficLights)
        _nodes[id] = node
        return node
    }

    private fun connect(
        id: String,
        name: String,
        fromId: String,
        toId: String,
        type: RoadType,
        hasSidewalks: Boolean = true,
        hasCrosswalks: Boolean = false,
        isCurved: Boolean = false
    ) {
        val a = _nodes.getValue(fromId)
        val b = _nodes.getValue(toId)
        val dx = b.position.x - a.position.x
        val dz = b.position.z - a.position.z
        val len = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-4f)
        val dirX = dx / len
        val dirZ = dz / len

        val lanes = mutableListOf<RoadLane>()
        val halfLanes = type.laneCount / 2
        val laneWidth = (type.widthMeters * 0.85f) / type.laneCount
        for (i in 0 until halfLanes) {
            val off = (i + 0.5f) * laneWidth
            // Forward lanes (right-hand traffic)
            lanes.add(RoadLane(i, off, dirX, dirZ))
            // Opposing lanes
            lanes.add(RoadLane(halfLanes + i, -off, -dirX, -dirZ))
        }

        val seg = RoadSegment(
            id = id,
            name = name,
            type = type,
            startNodeId = fromId,
            endNodeId = toId,
            start = a.position,
            end = b.position,
            lanes = lanes,
            hasSidewalks = hasSidewalks,
            hasCrosswalks = hasCrosswalks,
            isCurved = isCurved
        )
        _segments.add(seg)
        a.connectedSegmentIds.add(id)
        b.connectedSegmentIds.add(id)
    }

    private fun buildMetroRoadGraph() {
        // --- 1. SUNSET DISTRICT CORE (Preserved exact Phase 1 coordinates: X=0, Z=0, Ring X=+-78, Z=+-78) ---
        addNode("n_center", 0f, 0f, IntersectionType.FOUR_WAY, DistrictId.SUNSET_DISTRICT, trafficLights = true)
        addNode("n_sun_n", 0f, -78f, IntersectionType.FOUR_WAY, DistrictId.SUNSET_DISTRICT, trafficLights = true)
        addNode("n_sun_s", 0f, 78f, IntersectionType.FOUR_WAY, DistrictId.SUNSET_DISTRICT, trafficLights = true)
        addNode("n_sun_w", -78f, 0f, IntersectionType.FOUR_WAY, DistrictId.SUNSET_DISTRICT, trafficLights = true)
        addNode("n_sun_e", 78f, 0f, IntersectionType.FOUR_WAY, DistrictId.SUNSET_DISTRICT, trafficLights = true)

        addNode("n_sun_nw", -78f, -78f, IntersectionType.FOUR_WAY, DistrictId.SUNSET_DISTRICT)
        addNode("n_sun_ne", 78f, -78f, IntersectionType.FOUR_WAY, DistrictId.SUNSET_DISTRICT)
        addNode("n_sun_sw", -78f, 78f, IntersectionType.FOUR_WAY, DistrictId.SUNSET_DISTRICT)
        addNode("n_sun_se", 78f, 78f, IntersectionType.FOUR_WAY, DistrictId.SUNSET_DISTRICT)

        // Sunset central cross
        connect("seg_sun_ave_n", "Sunset Avenue North", "n_center", "n_sun_n", RoadType.FOUR_LANE, hasCrosswalks = true)
        connect("seg_sun_ave_s", "Sunset Avenue South", "n_center", "n_sun_s", RoadType.FOUR_LANE, hasCrosswalks = true)
        connect("seg_grand_blvd_w", "Grand Boulevard West", "n_center", "n_sun_w", RoadType.FOUR_LANE, hasCrosswalks = true)
        connect("seg_grand_blvd_e", "Grand Boulevard East", "n_center", "n_sun_e", RoadType.FOUR_LANE, hasCrosswalks = true)

        // Sunset ring road
        connect("seg_ring_n_w", "North Ring West", "n_sun_nw", "n_sun_n", RoadType.TWO_LANE)
        connect("seg_ring_n_e", "North Ring East", "n_sun_n", "n_sun_ne", RoadType.TWO_LANE)
        connect("seg_ring_s_w", "South Ring West", "n_sun_sw", "n_sun_s", RoadType.TWO_LANE)
        connect("seg_ring_s_e", "South Ring East", "n_sun_s", "n_sun_se", RoadType.TWO_LANE)
        connect("seg_ring_w_n", "West Ring North", "n_sun_nw", "n_sun_w", RoadType.TWO_LANE)
        connect("seg_ring_w_s", "West Ring South", "n_sun_w", "n_sun_sw", RoadType.TWO_LANE)
        connect("seg_ring_e_n", "East Ring North", "n_sun_ne", "n_sun_e", RoadType.TWO_LANE)
        connect("seg_ring_e_s", "East Ring South", "n_sun_e", "n_sun_se", RoadType.TWO_LANE)

        // --- 2. OUTER METROPOLITAN ARTERIALS & HIGHWAY LOOP (X = +-190, Z = -190, Coastal Z = +128) ---
        addNode("n_dt_mid", 0f, -190f, IntersectionType.FOUR_WAY, DistrictId.DOWNTOWN_FINANCIAL, trafficLights = true)
        addNode("n_dt_north", 0f, -264f, IntersectionType.T_JUNCTION, DistrictId.DOWNTOWN_FINANCIAL)
        addNode("n_dt_e", 78f, -190f, IntersectionType.FOUR_WAY, DistrictId.DOWNTOWN_FINANCIAL, trafficLights = true)
        addNode("n_dt_w", -78f, -190f, IntersectionType.FOUR_WAY, DistrictId.DOWNTOWN_FINANCIAL)

        addNode("n_civic_hub", 190f, -190f, IntersectionType.FOUR_WAY, DistrictId.GOVERNMENT_CIVIC, trafficLights = true)
        addNode("n_civic_n", 190f, -264f, IntersectionType.T_JUNCTION, DistrictId.GOVERNMENT_CIVIC)
        addNode("n_civic_s", 190f, -78f, IntersectionType.RAMP_MERGE, DistrictId.GOVERNMENT_CIVIC)

        addNode("n_transit_roundabout", 190f, 0f, IntersectionType.ROUNDABOUT, DistrictId.TRANSPORTATION_HUB, trafficLights = false)
        addNode("n_transit_east", 262f, 0f, IntersectionType.T_JUNCTION, DistrictId.TRANSPORTATION_HUB)
        addNode("n_transit_s", 190f, 78f, IntersectionType.RAMP_MERGE, DistrictId.TRANSPORTATION_HUB)

        addNode("n_ind_hub", 190f, 128f, IntersectionType.FOUR_WAY, DistrictId.INDUSTRIAL_DISTRICT, trafficLights = true)
        addNode("n_ind_south", 190f, 232f, IntersectionType.T_JUNCTION, DistrictId.INDUSTRIAL_DISTRICT)
        addNode("n_ind_west", 118f, 232f, IntersectionType.T_JUNCTION, DistrictId.INDUSTRIAL_DISTRICT)

        addNode("n_coast_e", 78f, 128f, IntersectionType.FOUR_WAY, DistrictId.COASTAL_WATERFRONT, trafficLights = true)
        addNode("n_coast_mid", 0f, 128f, IntersectionType.FOUR_WAY, DistrictId.COASTAL_WATERFRONT, trafficLights = true)
        addNode("n_coast_w", -78f, 128f, IntersectionType.FOUR_WAY, DistrictId.COASTAL_WATERFRONT)
        addNode("n_coast_far_w", -190f, 128f, IntersectionType.FOUR_WAY, DistrictId.COASTAL_WATERFRONT)

        addNode("n_res_hub", -190f, 0f, IntersectionType.FOUR_WAY, DistrictId.RESIDENTIAL_NEIGHBORHOOD, trafficLights = true)
        addNode("n_res_w", -262f, 0f, IntersectionType.T_JUNCTION, DistrictId.RESIDENTIAL_NEIGHBORHOOD)
        addNode("n_res_n", -190f, -78f, IntersectionType.FOUR_WAY, DistrictId.RESIDENTIAL_NEIGHBORHOOD)
        addNode("n_res_s", -190f, 78f, IntersectionType.FOUR_WAY, DistrictId.RESIDENTIAL_NEIGHBORHOOD)

        addNode("n_country_gate", -190f, -190f, IntersectionType.VILLAGE_FORK, DistrictId.COUNTRYSIDE_HILLS)
        addNode("n_country_view", -240f, -240f, IntersectionType.VILLAGE_FORK, DistrictId.COUNTRYSIDE_HILLS)

        // Downtown connections (North of Sunset)
        connect("seg_dt_ave", "Financial Avenue", "n_sun_n", "n_dt_mid", RoadType.FOUR_LANE, hasCrosswalks = true)
        connect("seg_dt_ave_n", "Financial Spire Way", "n_dt_mid", "n_dt_north", RoadType.FOUR_LANE)
        connect("seg_dt_e_link", "Commerce Street", "n_sun_ne", "n_dt_e", RoadType.TWO_LANE)
        connect("seg_dt_w_link", "Parkside Drive", "n_sun_nw", "n_dt_w", RoadType.TWO_LANE)
        connect("seg_hwy_n_w", "Infinity Expressway North-West", "n_country_gate", "n_dt_w", RoadType.HIGHWAY, hasSidewalks = false)
        connect("seg_hwy_n_c1", "Infinity Expressway Downtown West", "n_dt_w", "n_dt_mid", RoadType.HIGHWAY, hasCrosswalks = true)
        connect("seg_hwy_n_c2", "Infinity Expressway Downtown East", "n_dt_mid", "n_dt_e", RoadType.HIGHWAY, hasCrosswalks = true)
        connect("seg_hwy_n_e", "Infinity Expressway Civic", "n_dt_e", "n_civic_hub", RoadType.HIGHWAY)
        connect("seg_dt_civic_top", "North Skyline Boulevard", "n_dt_north", "n_civic_n", RoadType.TWO_LANE)

        // Civic & Government connections (NE)
        connect("seg_civic_ave_n", "Civic Plaza North", "n_civic_hub", "n_civic_n", RoadType.FOUR_LANE)
        connect("seg_civic_hwy_s", "Infinity Expressway East-North", "n_civic_hub", "n_civic_s", RoadType.HIGHWAY)
        connect("seg_civic_link", "Justice Way", "n_sun_ne", "n_civic_s", RoadType.TWO_LANE)

        // Transportation Hub, Highway Overpass Bridge, Ramps & Roundabout (East)
        connect("seg_transit_overpass_n", "Transit Overpass North", "n_civic_s", "n_transit_roundabout", RoadType.BRIDGE, hasSidewalks = true)
        connect("seg_transit_overpass_s", "Transit Overpass South", "n_transit_roundabout", "n_transit_s", RoadType.BRIDGE, hasSidewalks = true)
        connect("seg_transit_blvd", "Grand Transit Boulevard", "n_sun_e", "n_transit_roundabout", RoadType.FOUR_LANE, hasCrosswalks = true)
        connect("seg_transit_east_ext", "Terminal Access Road", "n_transit_roundabout", "n_transit_east", RoadType.TWO_LANE)
        connect("seg_transit_ramp_ne", "Civic Ramp", "n_sun_e", "n_civic_s", RoadType.HIGHWAY_RAMP, hasSidewalks = false, isCurved = true)
        connect("seg_transit_ramp_se", "Industrial Ramp", "n_sun_se", "n_transit_s", RoadType.HIGHWAY_RAMP, hasSidewalks = false, isCurved = true)

        // Industrial District connections (SE)
        connect("seg_ind_hwy_n", "Expressway Industrial", "n_transit_s", "n_ind_hub", RoadType.HIGHWAY)
        connect("seg_ind_spine", "Harbor Freight Road", "n_ind_hub", "n_ind_south", RoadType.FOUR_LANE)
        connect("seg_ind_dock", "Container Yard Loop", "n_ind_south", "n_ind_west", RoadType.TWO_LANE)
        connect("seg_ind_coast_link", "Seaport Connector", "n_coast_e", "n_ind_hub", RoadType.FOUR_LANE)

        // Coastal Waterfront & Marina Bridge (South)
        connect("seg_sun_to_coast_c", "Oceanfront Avenue", "n_sun_s", "n_coast_mid", RoadType.FOUR_LANE, hasCrosswalks = true)
        connect("seg_sun_to_coast_e", "Harbor View Street", "n_sun_se", "n_coast_e", RoadType.TWO_LANE)
        connect("seg_sun_to_coast_w", "Palm Promenade Link", "n_sun_sw", "n_coast_w", RoadType.TWO_LANE)
        connect("seg_marina_bridge", "Sunset Marina Bridge", "n_coast_mid", "n_coast_e", RoadType.BRIDGE)
        connect("seg_coastal_blvd_w1", "Pacific Coastal Boulevard", "n_coast_w", "n_coast_mid", RoadType.COASTAL_BOULEVARD, hasCrosswalks = true)
        connect("seg_coastal_blvd_w2", "West Beach Parkway", "n_coast_far_w", "n_coast_w", RoadType.COASTAL_BOULEVARD)

        // Residential Neighborhood (West)
        connect("seg_res_main", "Maple Grand Boulevard", "n_res_hub", "n_sun_w", RoadType.FOUR_LANE, hasCrosswalks = true)
        connect("seg_res_west_end", "Oakwood Lane", "n_res_w", "n_res_hub", RoadType.TWO_LANE)
        connect("seg_res_n_link", "Cedar Street", "n_res_n", "n_sun_nw", RoadType.TWO_LANE)
        connect("seg_res_s_link", "Willow Street", "n_res_s", "n_sun_sw", RoadType.TWO_LANE)
        connect("seg_res_spine_n", "Westside Parkway North", "n_res_n", "n_res_hub", RoadType.TWO_LANE)
        connect("seg_res_spine_s", "Westside Parkway South", "n_res_hub", "n_res_s", RoadType.TWO_LANE)
        connect("seg_res_to_coast", "Sunset Cliffs Drive", "n_res_s", "n_coast_far_w", RoadType.TWO_LANE)

        // Countryside & Natural Environment (NW)
        connect("seg_country_access", "Pinecrest Dirt Road", "n_res_n", "n_country_gate", RoadType.DIRT_ROAD, hasSidewalks = false)
        connect("seg_country_overlook", "Summit Trail", "n_country_gate", "n_country_view", RoadType.DIRT_ROAD, hasSidewalks = false, isCurved = true)
    }

    private fun buildPedestrianRoutes() {
        _pedestrianRoutes.add(
            PedestrianRoute(
                id = "ped_sunset_promenade",
                district = DistrictId.SUNSET_DISTRICT,
                waypoints = listOf(Vec3(10.4f, 0.14f, 70f), Vec3(10.4f, 0.14f, -70f), Vec3(-10.4f, 0.14f, -70f), Vec3(-10.4f, 0.14f, 70f))
            )
        )
        _pedestrianRoutes.add(
            PedestrianRoute(
                id = "ped_coastal_boardwalk",
                district = DistrictId.COASTAL_WATERFRONT,
                waypoints = listOf(Vec3(-260f, 0.16f, 148f), Vec3(-120f, 0.16f, 148f), Vec3(0f, 0.16f, 148f), Vec3(80f, 0.16f, 148f))
            )
        )
        _pedestrianRoutes.add(
            PedestrianRoute(
                id = "ped_downtown_plaza",
                district = DistrictId.DOWNTOWN_FINANCIAL,
                waypoints = listOf(Vec3(-50f, 0.14f, -135f), Vec3(50f, 0.14f, -135f), Vec3(50f, 0.14f, -230f), Vec3(-50f, 0.14f, -230f))
            )
        )
        _pedestrianRoutes.add(
            PedestrianRoute(
                id = "ped_civic_gardens",
                district = DistrictId.GOVERNMENT_CIVIC,
                waypoints = listOf(Vec3(135f, 0.14f, -150f), Vec3(240f, 0.14f, -150f), Vec3(240f, 0.14f, -230f), Vec3(135f, 0.14f, -230f))
            )
        )
    }

    /**
     * Verifies via BFS that every intersection node in the entire 600m city road graph is mutually reachable
     * with zero orphaned/disconnected road fragments.
     */
    fun verifyFullConnectivity(): Boolean {
        if (_nodes.isEmpty()) return false
        val adjacency = mutableMapOf<String, MutableSet<String>>()
        for (seg in _segments) {
            adjacency.getOrPut(seg.startNodeId) { mutableSetOf() }.add(seg.endNodeId)
            adjacency.getOrPut(seg.endNodeId) { mutableSetOf() }.add(seg.startNodeId)
        }
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        val start = _nodes.keys.first()
        visited.add(start)
        queue.add(start)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (next in adjacency[cur].orEmpty()) {
                if (visited.add(next)) queue.add(next)
            }
        }
        return visited.size == _nodes.size
    }

    /**
     * Checks if world point (x, z) lies on any paved/dirt road surface (used for terrain & placement clearance).
     */
    fun isPointOnRoad(x: Float, z: Float, extraMargin: Float = 0f): Boolean {
        for (i in _segments.indices) {
            val seg = _segments[i]
            val halfW = seg.type.widthMeters * 0.5f + extraMargin
            val dx = seg.end.x - seg.start.x
            val dz = seg.end.z - seg.start.z
            val lenSq = dx * dx + dz * dz
            if (lenSq < 1e-4f) continue
            val t = (((x - seg.start.x) * dx + (z - seg.start.z) * dz) / lenSq).coerceIn(0f, 1f)
            val px = seg.start.x + dx * t
            val pz = seg.start.z + dz * t
            val distSq = (x - px) * (x - px) + (z - pz) * (z - pz)
            if (distSq <= halfW * halfW) return true
        }
        return false
    }

    /**
     * Finds the nearest road intersection node to world coordinates (x, z).
     */
    fun findNearestNodeId(x: Float, z: Float): String? {
        var bestId: String? = null
        var bestDistSq = Float.MAX_VALUE
        for ((id, node) in _nodes) {
            val dx = node.position.x - x
            val dz = node.position.z - z
            val dSq = dx * dx + dz * dz
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                bestId = id
            }
        }
        return bestId
    }

    /**
     * Computes a genuine road-following shortest path via Dijkstra's algorithm across the
     * connected intersection graph, returning ordered polyline waypoints, total route length,
     * next road name, and upcoming turn direction/distance for the driving GPS HUD & Map.
     */
    fun computeRoute(
        startPos: Vec3,
        targetPos: Vec3,
        segmentWeightMultipliers: Map<String, Float> = emptyMap()
    ): NavigationRoute? {
        val directDx = targetPos.x - startPos.x
        val directDz = targetPos.z - startPos.z
        val directDist = sqrt(directDx * directDx + directDz * directDz)
        if (directDist < 12f) {
            return NavigationRoute(
                waypoints = listOf(startPos, targetPos),
                totalDistanceMeters = directDist,
                nextTurn = NavTurnDirection.ARRIVED,
                distanceToNextTurnMeters = directDist,
                nextRoadName = "Destination Ahead"
            )
        }

        val startNodeId = findNearestNodeId(startPos.x, startPos.z) ?: return null
        val endNodeId = findNearestNodeId(targetPos.x, targetPos.z) ?: return null

        // Build lightweight adjacency map (edge weight prefers faster arterial/highway roads slightly)
        val adj = HashMap<String, MutableList<Pair<String, RoadSegment>>>()
        for (seg in _segments) {
            adj.getOrPut(seg.startNodeId) { mutableListOf() }.add(seg.endNodeId to seg)
            adj.getOrPut(seg.endNodeId) { mutableListOf() }.add(seg.startNodeId to seg)
        }

        val distMap = HashMap<String, Float>(_nodes.size)
        val prevNode = HashMap<String, String>(_nodes.size)
        val prevSeg = HashMap<String, RoadSegment>(_nodes.size)
        val unvisited = HashSet<String>(_nodes.keys)
        for (id in _nodes.keys) distMap[id] = Float.POSITIVE_INFINITY
        distMap[startNodeId] = 0f

        while (unvisited.isNotEmpty()) {
            var current: String? = null
            var bestD = Float.POSITIVE_INFINITY
            for (id in unvisited) {
                val d = distMap[id] ?: Float.POSITIVE_INFINITY
                if (d < bestD) {
                    bestD = d
                    current = id
                }
            }
            if (current == null || bestD.isInfinite()) break
            unvisited.remove(current)
            if (current == endNodeId) break

            for ((neighbor, seg) in adj[current].orEmpty()) {
                if (!unvisited.contains(neighbor)) continue
                // Slight speed-limit preference so GPS naturally prefers paved boulevards/highways
                val speedFactor = when (seg.type) {
                    RoadType.HIGHWAY, RoadType.BRIDGE -> 0.88f
                    RoadType.FOUR_LANE, RoadType.COASTAL_BOULEVARD -> 0.94f
                    RoadType.DIRT_ROAD -> 1.18f
                    else -> 1.0f
                }
                val trafficFactor = (segmentWeightMultipliers[seg.id] ?: 1.0f).coerceIn(1.0f, 8.0f)
                val alt = bestD + seg.lengthMeters * speedFactor * trafficFactor
                if (alt < (distMap[neighbor] ?: Float.POSITIVE_INFINITY)) {
                    distMap[neighbor] = alt
                    prevNode[neighbor] = current
                    prevSeg[neighbor] = seg
                }
            }
        }

        // Reconstruct intersection path
        val nodeChain = ArrayList<String>()
        val segChain = ArrayList<RoadSegment>()
        var cur: String? = endNodeId
        while (cur != null) {
            nodeChain.add(cur)
            val s = prevSeg[cur]
            if (s != null) segChain.add(s)
            if (cur == startNodeId) break
            cur = prevNode[cur]
        }
        nodeChain.reverse()
        segChain.reverse()

        // Build clean world-space polyline skipping redundant backtrack to startNode if already past it
        val points = ArrayList<Vec3>(nodeChain.size + 2)
        points.add(Vec3(startPos.x, 0f, startPos.z))
        var startIdx = 0
        if (nodeChain.size >= 2) {
            val n0 = _nodes.getValue(nodeChain[0]).position
            val n1 = _nodes.getValue(nodeChain[1]).position
            val dStartToN1 = distXZ(startPos, n1)
            val dN0ToN1 = distXZ(n0, n1)
            if (dStartToN1 < dN0ToN1) {
                startIdx = 1
            }
        }
        for (i in startIdx until nodeChain.size) {
            val p = _nodes.getValue(nodeChain[i]).position
            if (distXZ(points.last(), p) > 4f) {
                points.add(p)
            }
        }
        if (distXZ(points.last(), targetPos) > 4f) {
            points.add(Vec3(targetPos.x, 0f, targetPos.z))
        }

        // Compute total route distance along polyline
        var totalMeters = 0f
        for (i in 0 until points.size - 1) {
            totalMeters += distXZ(points[i], points[i + 1])
        }

        // Compute upcoming turn direction at the next corner
        val nextRoadName = segChain.firstOrNull()?.name ?: "Direct Route"
        val (turnDir, turnDist) = if (points.size >= 3) {
            val p0 = points[0]
            val p1 = points[1]
            val p2 = points[2]
            val seg1Dist = distXZ(p0, p1)
            val v1x = p1.x - p0.x
            val v1z = p1.z - p0.z
            val v2x = p2.x - p1.x
            val v2z = p2.z - p1.z
            val a1 = atan2(v1x.toDouble(), v1z.toDouble())
            val a2 = atan2(v2x.toDouble(), v2z.toDouble())
            var deltaDeg = Math.toDegrees(a2 - a1).toFloat()
            while (deltaDeg > 180f) deltaDeg -= 360f
            while (deltaDeg < -180f) deltaDeg += 360f
            val dir = when {
                abs(deltaDeg) < 22f -> NavTurnDirection.STRAIGHT
                deltaDeg in 22f..62f -> NavTurnDirection.SLIGHT_LEFT
                deltaDeg > 62f && deltaDeg < 145f -> NavTurnDirection.LEFT
                deltaDeg in -62f..-22f -> NavTurnDirection.SLIGHT_RIGHT
                deltaDeg < -62f && deltaDeg > -145f -> NavTurnDirection.RIGHT
                else -> NavTurnDirection.U_TURN
            }
            dir to seg1Dist
        } else {
            NavTurnDirection.STRAIGHT to totalMeters
        }

        return NavigationRoute(
            waypoints = points,
            totalDistanceMeters = totalMeters,
            nextTurn = turnDir,
            distanceToNextTurnMeters = turnDist,
            nextRoadName = nextRoadName
        )
    }

    private fun distXZ(a: Vec3, b: Vec3): Float {
        val dx = b.x - a.x
        val dz = b.z - a.z
        return sqrt(dx * dx + dz * dz)
    }
}

enum class NavTurnDirection(val label: String, val arrowGlyph: String) {
    STRAIGHT("Continue straight", "↑"),
    SLIGHT_LEFT("Keep left", "↖"),
    LEFT("Turn left", "←"),
    SLIGHT_RIGHT("Keep right", "↗"),
    RIGHT("Turn right", "→"),
    U_TURN("Make U-turn", "↶"),
    ARRIVED("Arrived", "★")
}

data class NavigationRoute(
    val waypoints: List<Vec3>,
    val totalDistanceMeters: Float,
    val nextTurn: NavTurnDirection,
    val distanceToNextTurnMeters: Float,
    val nextRoadName: String
) {
    fun formatInstruction(): String = when (nextTurn) {
        NavTurnDirection.ARRIVED -> "Arriving at destination"
        else -> "${nextTurn.arrowGlyph} ${nextTurn.label} in ${distanceToNextTurnMeters.toInt()}m · $nextRoadName"
    }
}

