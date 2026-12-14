package com.example.game.traffic

import com.example.game.vehicle.VehicleCategory
import com.example.game.world.DistrictId
import java.util.PriorityQueue
import kotlin.math.sqrt

/**
 * Lane-level autonomous route planner supporting:
 * - Multi-hop A* pathfinding across straight/curved roads, intersections, roundabouts, ramps & bridges
 * - Vehicle-category lane filtering (bicycles off highways/ramps, heavy trucks off dirt trails)
 * - Live blocked/congested segment penalty avoidance
 * - Deterministic patrol & next-lane continuation selection for endless roaming
 */
class TrafficNavigationSystem(
    private val laneManager: TrafficLaneManager
) {
    private data class SearchNode(val laneId: String, val fScore: Float) : Comparable<SearchNode> {
        override fun compareTo(other: SearchNode): Int = fScore.compareTo(other.fScore)
    }

    /**
     * Plans a sequence of connected lane IDs from `startLaneId` to `goalLaneId` using A*.
     * Respects vehicle category restrictions and avoids blocked/heavily congested segments.
     */
    fun planLaneRoute(
        startLaneId: String,
        goalLaneId: String,
        category: VehicleCategory,
        segmentPenaltyMultipliers: Map<String, Float> = emptyMap(),
        maxVisited: Int = 180
    ): List<String> {
        val startLane = laneManager.getLane(startLaneId) ?: return emptyList()
        val goalLane = laneManager.getLane(goalLaneId) ?: return emptyList()
        if (startLaneId == goalLaneId) return listOf(startLaneId)

        val gScore = HashMap<String, Float>(64)
        val cameFrom = HashMap<String, String>(64)
        val open = PriorityQueue<SearchNode>()
        val closed = HashSet<String>(64)

        gScore[startLaneId] = 0f
        open.add(SearchNode(startLaneId, heuristic(startLane, goalLane)))

        var visitedCount = 0
        while (open.isNotEmpty() && visitedCount < maxVisited) {
            val current = open.poll()?.laneId ?: break
            if (!closed.add(current)) continue
            visitedCount++

            if (current == goalLaneId) {
                return reconstructPath(cameFrom, current)
            }

            val curLane = laneManager.getLane(current) ?: continue
            // Consider connected forward lanes + optional same-direction lane changes
            val neighborIds = ArrayList<String>(curLane.connectedLaneIds.size + 2)
            neighborIds.addAll(curLane.connectedLaneIds)
            curLane.adjacentLeftLaneId?.let { neighborIds.add(it) }
            curLane.adjacentRightLaneId?.let { neighborIds.add(it) }

            val curG = gScore[current] ?: Float.POSITIVE_INFINITY
            for (nextId in neighborIds) {
                if (closed.contains(nextId)) continue
                val nextLane = laneManager.getLane(nextId) ?: continue
                if (!nextLane.isCategoryAllowed(category) && nextId != goalLaneId) continue

                val isLaneChange = nextId == curLane.adjacentLeftLaneId || nextId == curLane.adjacentRightLaneId
                val penalty = (segmentPenaltyMultipliers[nextLane.roadSegmentId] ?: 1.0f).coerceIn(1.0f, 10.0f)
                val turnPenalty = when (curLane.turnByTargetLane[nextId]) {
                    TrafficTurnType.STRAIGHT -> 0f
                    TrafficTurnType.RIGHT -> 4f
                    TrafficTurnType.LEFT -> 7f
                    TrafficTurnType.MERGE -> 3f
                    TrafficTurnType.U_TURN -> 32f
                    null -> if (isLaneChange) 8f else 2f
                }
                val speedBias = (65f / nextLane.speedLimitKmh.coerceAtLeast(25f)).coerceIn(0.65f, 1.55f)
                val stepCost = if (isLaneChange) {
                    12f
                } else {
                    nextLane.lengthMeters * speedBias * penalty + turnPenalty
                }

                val tentativeG = curG + stepCost
                if (tentativeG < (gScore[nextId] ?: Float.POSITIVE_INFINITY)) {
                    cameFrom[nextId] = current
                    gScore[nextId] = tentativeG
                    open.add(SearchNode(nextId, tentativeG + heuristic(nextLane, goalLane)))
                }
            }
        }
        return emptyList()
    }

    /**
     * Picks the next lane for a roaming traffic vehicle, respecting category rules, preferring
     * unblocked segments and natural straight/turn distribution (and avoiding instant U-turns unless dead end).
     */
    fun chooseNextLane(
        currentLane: TrafficLane,
        category: VehicleCategory,
        seed: Int,
        blockedSegmentIds: Set<String> = emptySet(),
        preferredDistrict: DistrictId? = null
    ): TrafficLane? {
        val candidates = currentLane.connectedLaneIds
            .mapNotNull { laneManager.getLane(it) }
            .filter { it.isCategoryAllowed(category) }
            .ifEmpty { currentLane.connectedLaneIds.mapNotNull { laneManager.getLane(it) } }
        if (candidates.isEmpty()) return null

        // Filter out blocked segments if an alternative exists
        val unblocked = candidates.filter { !blockedSegmentIds.contains(it.roadSegmentId) }
        val pool = if (unblocked.isNotEmpty()) unblocked else candidates

        // Weighted deterministic choice favoring straight/arterial flow with natural turning variety
        var totalWeight = 0f
        val weights = FloatArray(pool.size)
        for (i in pool.indices) {
            val cand = pool[i]
            val turn = currentLane.turnByTargetLane[cand.laneId] ?: TrafficTurnType.STRAIGHT
            var w = when (turn) {
                TrafficTurnType.STRAIGHT -> 3.0f
                TrafficTurnType.RIGHT -> 1.7f
                TrafficTurnType.LEFT -> 1.4f
                TrafficTurnType.MERGE -> 2.1f
                TrafficTurnType.U_TURN -> 0.15f
            }
            if (preferredDistrict != null && cand.district == preferredDistrict) {
                w *= 1.35f
            }
            if (category == VehicleCategory.BICYCLE && !cand.allowsBicycles) w *= 0.05f
            weights[i] = w
            totalWeight += w
        }

        val h = ((seed * 1103515245 + 12345) and 0x7FFFFFFF) % 10000
        var pick = (h / 10000f) * totalWeight
        for (i in pool.indices) {
            pick -= weights[i]
            if (pick <= 0f) return pool[i]
        }
        return pool.last()
    }

    /**
     * Ensures a vehicle has at least `minLookahead` upcoming lanes buffered in `entity.plannedLaneRoute`.
     */
    fun ensureRouteLookahead(
        entity: TrafficVehicleEntity,
        minLookahead: Int = 3,
        blockedSegmentIds: Set<String> = emptySet(),
        tickSalt: Int = 0
    ) {
        var tailLaneId = entity.plannedLaneRoute.lastOrNull() ?: entity.currentLaneId
        var safety = 0
        while (entity.plannedLaneRoute.size < minLookahead && safety < 8) {
            val tailLane = laneManager.getLane(tailLaneId) ?: break
            val next = chooseNextLane(
                currentLane = tailLane,
                category = entity.vehicle.category,
                seed = entity.trafficId * 31 + safety * 17 + tickSalt,
                blockedSegmentIds = blockedSegmentIds
            ) ?: break
            entity.plannedLaneRoute.addLast(next.laneId)
            tailLaneId = next.laneId
            safety++
        }
    }

    private fun heuristic(a: TrafficLane, b: TrafficLane): Float {
        val dx = b.startPos.x - a.endPos.x
        val dz = b.startPos.z - a.endPos.z
        return sqrt(dx * dx + dz * dz) * 0.72f
    }

    private fun reconstructPath(cameFrom: Map<String, String>, endId: String): List<String> {
        val path = ArrayList<String>()
        var cur: String? = endId
        while (cur != null) {
            path.add(cur)
            cur = cameFrom[cur]
        }
        path.reverse()
        return path
    }
}
