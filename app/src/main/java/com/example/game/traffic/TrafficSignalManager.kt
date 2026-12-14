package com.example.game.traffic

import com.example.game.world.IntersectionNode
import com.example.game.world.RoadNetworkGraph
import kotlin.math.abs

/**
 * Authoritative Traffic Signal Controller for all signalized intersections in the 600m city.
 *
 * Single source of truth shared by:
 * 1. Autonomous Traffic AI (red, yellow, green, and all-red clearance compliance)
 * 2. Phase 3.1 Pedestrians (synchronized WALK / DO NOT WALK crosswalk timing)
 * 3. InfinityRenderer 3D Traffic Light Meshes (live emissive red/amber/green bulb rendering)
 *
 * Guarantees strict mutual exclusion: NS and EW axes can NEVER be green simultaneously,
 * and every green-to-red transition passes through YELLOW and an ALL_RED clearance buffer.
 */
class TrafficSignalManager(
    roadNetwork: RoadNetworkGraph,
    val greenDurationSec: Float = 9.0f,
    val yellowDurationSec: Float = 2.2f,
    val allRedClearanceSec: Float = 1.0f
) {
    private val halfCycleSec: Float = greenDurationSec + yellowDurationSec + allRedClearanceSec
    val fullCycleDurationSec: Float = halfCycleSec * 2f

    data class SignalController(
        val nodeId: String,
        val x: Float,
        val z: Float,
        val phaseOffsetSec: Float,
        var nsColor: TrafficSignalColor = TrafficSignalColor.GREEN,
        var ewColor: TrafficSignalColor = TrafficSignalColor.RED,
        var nsTimeRemainingSec: Float = 9.0f,
        var ewTimeRemainingSec: Float = 12.2f,
        var pedWalkNS: Boolean = true,
        var pedWalkEW: Boolean = false
    )

    private val _controllers = linkedMapOf<String, SignalController>()
    val controllers: Map<String, SignalController> get() = _controllers
    var elapsedTimeSec: Float = 0f
        private set

    init {
        buildControllers(roadNetwork.nodes.values)
        update(0f)
    }

    private fun buildControllers(nodes: Collection<IntersectionNode>) {
        // Coordinated arterial green-wave offsets along major corridors (X=0, Z=0, Z=-190, Z=128)
        for (node in nodes) {
            if (!node.hasTrafficLights) continue
            val corridorOffset = when {
                node.id == "n_center" -> 0.0f
                abs(node.position.x) < 12f -> (abs(node.position.z) / 78f) * 3.2f
                abs(node.position.z) < 12f -> (abs(node.position.x) / 78f) * 3.2f
                else -> ((abs(node.position.x) + abs(node.position.z)) / 140f) * 2.4f
            } % fullCycleDurationSec
            _controllers[node.id] = SignalController(
                nodeId = node.id,
                x = node.position.x,
                z = node.position.z,
                phaseOffsetSec = corridorOffset
            )
        }
    }

    fun update(dt: Float) {
        if (dt > 0f) {
            elapsedTimeSec += dt.coerceAtMost(0.1f)
        }
        for (ctrl in _controllers.values) {
            val local = ((elapsedTimeSec + ctrl.phaseOffsetSec) % fullCycleDurationSec + fullCycleDurationSec) % fullCycleDurationSec
            when {
                // Phase A: NS GREEN, EW RED
                local < greenDurationSec -> {
                    ctrl.nsColor = TrafficSignalColor.GREEN
                    ctrl.ewColor = TrafficSignalColor.RED
                    ctrl.nsTimeRemainingSec = greenDurationSec - local
                    ctrl.ewTimeRemainingSec = halfCycleSec - local
                    // Pedestrian WALK along NS axis ends slightly before yellow to clear crosswalk
                    ctrl.pedWalkNS = local < (greenDurationSec - 1.8f)
                    ctrl.pedWalkEW = false
                }
                // Phase B: NS YELLOW, EW RED
                local < greenDurationSec + yellowDurationSec -> {
                    ctrl.nsColor = TrafficSignalColor.YELLOW
                    ctrl.ewColor = TrafficSignalColor.RED
                    ctrl.nsTimeRemainingSec = (greenDurationSec + yellowDurationSec) - local
                    ctrl.ewTimeRemainingSec = halfCycleSec - local
                    ctrl.pedWalkNS = false
                    ctrl.pedWalkEW = false
                }
                // Phase C: ALL RED clearance (NS -> EW)
                local < halfCycleSec -> {
                    ctrl.nsColor = TrafficSignalColor.RED
                    ctrl.ewColor = TrafficSignalColor.RED
                    ctrl.nsTimeRemainingSec = fullCycleDurationSec - local
                    ctrl.ewTimeRemainingSec = halfCycleSec - local
                    ctrl.pedWalkNS = false
                    ctrl.pedWalkEW = false
                }
                // Phase D: EW GREEN, NS RED
                local < halfCycleSec + greenDurationSec -> {
                    val ewLocal = local - halfCycleSec
                    ctrl.nsColor = TrafficSignalColor.RED
                    ctrl.ewColor = TrafficSignalColor.GREEN
                    ctrl.nsTimeRemainingSec = fullCycleDurationSec - local
                    ctrl.ewTimeRemainingSec = greenDurationSec - ewLocal
                    ctrl.pedWalkNS = false
                    ctrl.pedWalkEW = ewLocal < (greenDurationSec - 1.8f)
                }
                // Phase E: EW YELLOW, NS RED
                local < halfCycleSec + greenDurationSec + yellowDurationSec -> {
                    val ewLocal = local - halfCycleSec
                    ctrl.nsColor = TrafficSignalColor.RED
                    ctrl.ewColor = TrafficSignalColor.YELLOW
                    ctrl.nsTimeRemainingSec = fullCycleDurationSec - local
                    ctrl.ewTimeRemainingSec = (greenDurationSec + yellowDurationSec) - ewLocal
                    ctrl.pedWalkNS = false
                    ctrl.pedWalkEW = false
                }
                // Phase F: ALL RED clearance (EW -> NS)
                else -> {
                    ctrl.nsColor = TrafficSignalColor.RED
                    ctrl.ewColor = TrafficSignalColor.RED
                    ctrl.nsTimeRemainingSec = fullCycleDurationSec - local
                    ctrl.ewTimeRemainingSec = fullCycleDurationSec - local + halfCycleSec
                    ctrl.pedWalkNS = false
                    ctrl.pedWalkEW = false
                }
            }
        }
    }

    fun isSignalized(nodeId: String): Boolean = _controllers.containsKey(nodeId)

    fun getSignalColor(nodeId: String, axisNS: Boolean): TrafficSignalColor {
        val ctrl = _controllers[nodeId] ?: return TrafficSignalColor.GREEN
        return if (axisNS) ctrl.nsColor else ctrl.ewColor
    }

    fun getTimeRemainingSec(nodeId: String, axisNS: Boolean): Float {
        val ctrl = _controllers[nodeId] ?: return 10f
        return if (axisNS) ctrl.nsTimeRemainingSec else ctrl.ewTimeRemainingSec
    }

    /**
     * Authoritative query for Phase 3.1 pedestrians at or near a signalized intersection.
     * Walking parallel to NS axis (`walkAxisNS = true`) crosses an EW road and walks on NS GREEN.
     */
    fun isPedestrianWalkGreenAt(x: Float, z: Float, walkAxisNS: Boolean): Boolean {
        val nearest = findNearestController(x, z, maxDistMeters = 36f)
        if (nearest != null) {
            return if (walkAxisNS) nearest.pedWalkNS else nearest.pedWalkEW
        }
        // Fallback for non-signalized crosswalks: yield naturally to approaching traffic
        return true
    }

    /**
     * Authoritative query for InfinityRenderer 3D traffic light bulbs.
     * Returns color for a traffic light object at (x, z) controlling NS or EW flow.
     */
    fun getSignalColorForWorldLight(x: Float, z: Float, axisNS: Boolean): TrafficSignalColor {
        val ctrl = findNearestController(x, z, maxDistMeters = 45f)
            ?: return TrafficSignalColor.GREEN
        return if (axisNS) ctrl.nsColor else ctrl.ewColor
    }

    fun findNearestController(x: Float, z: Float, maxDistMeters: Float = 45f): SignalController? {
        var best: SignalController? = null
        var bestDistSq = maxDistMeters * maxDistMeters
        for (ctrl in _controllers.values) {
            val dx = ctrl.x - x
            val dz = ctrl.z - z
            val dSq = dx * dx + dz * dz
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                best = ctrl
            }
        }
        return best
    }

    /**
     * Safety invariant check: verifies NO signalized intersection ever shows GREEN (or YELLOW+GREEN)
     * simultaneously on both perpendicular axes.
     */
    fun verifyMutualExclusionInvariant(): Boolean {
        for (ctrl in _controllers.values) {
            val nsGo = ctrl.nsColor != TrafficSignalColor.RED
            val ewGo = ctrl.ewColor != TrafficSignalColor.RED
            if (nsGo && ewGo) return false
        }
        return true
    }

    fun buildDebugStates(queueCounts: Map<String, Int>): List<TrafficSignalDebugState> {
        return _controllers.values.map { ctrl ->
            TrafficSignalDebugState(
                nodeId = ctrl.nodeId,
                x = ctrl.x,
                z = ctrl.z,
                nsColor = ctrl.nsColor,
                ewColor = ctrl.ewColor,
                pedWalkNS = ctrl.pedWalkNS,
                pedWalkEW = ctrl.pedWalkEW,
                queuedVehicles = queueCounts[ctrl.nodeId] ?: 0
            )
        }
    }

    fun reset(timeSec: Float = 0f) {
        elapsedTimeSec = timeSec
        update(0f)
    }
}
