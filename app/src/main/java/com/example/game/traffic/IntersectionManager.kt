package com.example.game.traffic

import com.example.game.world.IntersectionType
import com.example.game.world.RoadNetworkGraph
import kotlin.math.sqrt

/**
 * Coordinates intersection occupancy, right-of-way yielding, roundabout circulating priority,
 * anti-gridlock exit checks, queue telemetry, and deterministic deadlock recovery across
 * all intersections in the 600m city.
 */
class IntersectionManager(
    private val roadNetwork: RoadNetworkGraph,
    private val signalManager: TrafficSignalManager
) {
    data class BoxReservation(
        val trafficId: Int,
        val fromLaneId: String,
        val toLaneId: String,
        val axisNS: Boolean,
        val turnType: TrafficTurnType,
        var ageSec: Float = 0f
    )

    private val reservationsByNode = mutableMapOf<String, MutableList<BoxReservation>>()
    private val queueCountByNode = mutableMapOf<String, Int>()
    private val deadlockTimerByNode = mutableMapOf<String, Float>()
    private val pedestrianCrossingNodes = mutableMapOf<String, MutableSet<Int>>()
    private val priorityOverrideVehicleByNode = mutableMapOf<String, Int>()

    var deadlockRecoveriesTotal: Int = 0
        private set

    fun beginFrame(dt: Float) {
        queueCountByNode.clear()
        for ((nodeId, list) in reservationsByNode) {
            val iter = list.iterator()
            while (iter.hasNext()) {
                val r = iter.next()
                r.ageSec += dt
                // Safety expiry in case a vehicle despawned or finished without explicit release
                if (r.ageSec > 7.5f) {
                    iter.remove()
                }
            }
            if (list.isEmpty()) {
                deadlockTimerByNode.remove(nodeId)
            }
        }
    }

    fun reportQueuedVehicle(nodeId: String) {
        queueCountByNode[nodeId] = (queueCountByNode[nodeId] ?: 0) + 1
    }

    fun getQueueCounts(): Map<String, Int> = queueCountByNode

    fun getTotalQueuedVehicles(): Int = queueCountByNode.values.sum()

    fun setPedestrianCrossing(nodeId: String, npcId: Int, crossing: Boolean) {
        val set = pedestrianCrossingNodes.getOrPut(nodeId) { mutableSetOf() }
        if (crossing) set.add(npcId) else set.remove(npcId)
    }

    fun hasPedestrianCrossing(nodeId: String): Boolean =
        pedestrianCrossingNodes[nodeId]?.isNotEmpty() == true

    fun isCrosswalkClearOfVehicles(nodeId: String, axisNS: Boolean): Boolean {
        val active = reservationsByNode[nodeId].orEmpty()
        // If any vehicle is actively traversing the perpendicular direction or turning across crosswalk, not clear
        return active.none { it.axisNS != axisNS || it.turnType == TrafficTurnType.LEFT || it.turnType == TrafficTurnType.RIGHT }
    }

    /**
     * Evaluates whether a traffic vehicle at the stop line of `fromLane` may safely enter `nodeId`
     * to transition onto `toLane`.
     */
    fun canEnterIntersection(
        entity: TrafficVehicleEntity,
        fromLane: TrafficLane,
        toLane: TrafficLane,
        turnType: TrafficTurnType,
        exitLaneCongestedNearEntry: Boolean
    ): EntryDecision {
        val nodeId = fromLane.toNodeId
        val node = roadNetwork.nodes[nodeId] ?: return EntryDecision.PROCEED
        val reservations = reservationsByNode[nodeId].orEmpty()

        // Already holds a reservation in this intersection
        if (reservations.any { it.trafficId == entity.trafficId }) {
            return EntryDecision.PROCEED
        }

        // Priority deadlock breaker override
        if (priorityOverrideVehicleByNode[nodeId] == entity.trafficId) {
            return EntryDecision.PROCEED
        }

        // 1. Signalized intersection compliance
        if (node.hasTrafficLights) {
            val color = signalManager.getSignalColor(nodeId, fromLane.axisNS)
            if (color == TrafficSignalColor.RED) {
                reportQueuedVehicle(nodeId)
                return EntryDecision.STOP_RED
            }
            if (color == TrafficSignalColor.YELLOW) {
                val remaining = signalManager.getTimeRemainingSec(nodeId, fromLane.axisNS)
                val distToEnd = (fromLane.lengthMeters - entity.laneProgressMeters).coerceAtLeast(0f)
                // Stop for yellow unless already committed past stop line at speed
                if (distToEnd > 2.2f || entity.vehicle.forwardSpeedMps < 5.5f || remaining < 0.7f) {
                    reportQueuedVehicle(nodeId)
                    return EntryDecision.STOP_YELLOW
                }
            }
        }

        // 2. Anti-gridlock: do not enter intersection box if exit lane is already backed up right past entry
        if (exitLaneCongestedNearEntry && entity.stuckTimerSec < 4.5f) {
            reportQueuedVehicle(nodeId)
            return EntryDecision.YIELD_EXIT_BLOCKED
        }

        // 3. Roundabout circulating priority (entering vehicles yield to vehicles already circulating inside)
        if (node.type == IntersectionType.ROUNDABOUT) {
            if (reservations.size >= 2) {
                reportQueuedVehicle(nodeId)
                return EntryDecision.YIELD_TRAFFIC
            }
            // Allow smooth entry when fewer than 2 vehicles are circulating and none entered from immediate left
            if (reservations.any { it.ageSec < 1.2f && it.fromLaneId != fromLane.laneId }) {
                reportQueuedVehicle(nodeId)
                return EntryDecision.YIELD_TRAFFIC
            }
            return EntryDecision.PROCEED
        }

        // 4. Conflict check against active reservations inside the intersection box
        for (res in reservations) {
            if (res.trafficId == entity.trafficId) continue
            // Parallel non-conflicting straight traffic on the same axis can flow simultaneously
            val sameAxisStraight =
                res.axisNS == fromLane.axisNS &&
                    res.turnType == TrafficTurnType.STRAIGHT &&
                    turnType == TrafficTurnType.STRAIGHT &&
                    res.toLaneId != toLane.laneId
            if (!sameAxisStraight) {
                reportQueuedVehicle(nodeId)
                return EntryDecision.YIELD_TRAFFIC
            }
        }

        return EntryDecision.PROCEED
    }

    fun acquireReservation(
        entity: TrafficVehicleEntity,
        fromLane: TrafficLane,
        toLane: TrafficLane,
        turnType: TrafficTurnType
    ) {
        val nodeId = fromLane.toNodeId
        val list = reservationsByNode.getOrPut(nodeId) { mutableListOf() }
        if (list.none { it.trafficId == entity.trafficId }) {
            list.add(
                BoxReservation(
                    trafficId = entity.trafficId,
                    fromLaneId = fromLane.laneId,
                    toLaneId = toLane.laneId,
                    axisNS = fromLane.axisNS,
                    turnType = turnType
                )
            )
        }
        entity.lastIntersectionReservedId = nodeId
        if (priorityOverrideVehicleByNode[nodeId] == entity.trafficId) {
            priorityOverrideVehicleByNode.remove(nodeId)
        }
    }

    fun releaseReservation(entity: TrafficVehicleEntity) {
        val nodeId = entity.lastIntersectionReservedId ?: return
        reservationsByNode[nodeId]?.removeAll { it.trafficId == entity.trafficId }
        entity.lastIntersectionReservedId = null
    }

    /**
     * Detects and deterministically breaks multi-way intersection deadlocks (e.g., 4 vehicles
     * waiting at an unsignalized junction or stale reservation) by granting one vehicle priority.
     */
    fun detectAndResolveDeadlocks(dt: Float, entities: List<TrafficVehicleEntity>) {
        val waitingByNode = mutableMapOf<String, MutableList<TrafficVehicleEntity>>()
        for (e in entities) {
            if (!e.active) continue
            if (e.driverState == TrafficDriverState.YIELD ||
                e.driverState == TrafficDriverState.APPROACH_INTERSECTION ||
                e.driverState == TrafficDriverState.STOP_FOR_OBSTACLE
            ) {
                val nodeId = e.intersectionNodeId ?: continue
                if (signalManager.isSignalized(nodeId)) continue
                if (e.vehicle.speedKmh < 2.0f && e.stateTimerSec > 3.2f) {
                    waitingByNode.getOrPut(nodeId) { mutableListOf() }.add(e)
                }
            }
        }

        for ((nodeId, waiters) in waitingByNode) {
            if (waiters.size >= 2 || (waiters.size == 1 && waiters[0].stateTimerSec > 6.5f)) {
                val t = (deadlockTimerByNode[nodeId] ?: 0f) + dt
                deadlockTimerByNode[nodeId] = t
                if (t > 2.2f) {
                    // Clear stale reservations and elect the longest-waiting vehicle cleanly
                    reservationsByNode[nodeId]?.clear()
                    val winner = waiters.maxByOrNull { it.stateTimerSec + it.deadlockYieldBoost }
                    if (winner != null) {
                        priorityOverrideVehicleByNode[nodeId] = winner.trafficId
                        winner.deadlockYieldBoost = 0f
                        winner.stuckTimerSec = 0f
                        deadlockRecoveriesTotal++
                    }
                    deadlockTimerByNode[nodeId] = 0f
                }
            } else {
                deadlockTimerByNode.remove(nodeId)
            }
        }
    }

    fun isVehicleInsideIntersectionBox(x: Float, z: Float, nodeId: String): Boolean {
        val node = roadNetwork.nodes[nodeId] ?: return false
        val dx = x - node.position.x
        val dz = z - node.position.z
        val r = if (node.type == IntersectionType.ROUNDABOUT) 15.5f else 11.5f
        return dx * dx + dz * dz <= r * r
    }

    fun findNearestIntersectionId(x: Float, z: Float, maxDist: Float = 26f): String? {
        var bestId: String? = null
        var bestDistSq = maxDist * maxDist
        for ((id, node) in roadNetwork.nodes) {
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

    fun reset() {
        reservationsByNode.clear()
        queueCountByNode.clear()
        deadlockTimerByNode.clear()
        pedestrianCrossingNodes.clear()
        priorityOverrideVehicleByNode.clear()
        deadlockRecoveriesTotal = 0
    }

    enum class EntryDecision {
        PROCEED,
        STOP_RED,
        STOP_YELLOW,
        YIELD_TRAFFIC,
        YIELD_EXIT_BLOCKED
    }
}
