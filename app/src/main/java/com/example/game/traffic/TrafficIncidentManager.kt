package com.example.game.traffic

import com.example.game.future.TrafficIncidentDispatchEvent
import com.example.game.future.TrafficIncidentListener
import com.example.game.math.Vec3
import com.example.game.vehicle.VehicleDamageSystem
import com.example.game.vehicle.VehicleDamageTier
import com.example.game.vehicle.VehicleOccupancyState

/**
 * Coordinates autonomous traffic collisions, hazard-light activation, road-blockage scoring,
 * incident recovery, and future emergency/police dispatch event hooks (Phase 3.2+ contract).
 *
 * Strictly non-graphic and keeps the simulation clean and deadlock-free.
 */
class TrafficIncidentManager(
    private val laneManager: TrafficLaneManager
) {
    private val damageSystem = VehicleDamageSystem()
    private val _activeIncidents = mutableListOf<TrafficIncidentRecord>()
    private val _listeners = mutableListOf<TrafficIncidentListener>()
    private var nextIncidentId = 1

    val activeIncidents: List<TrafficIncidentRecord> get() = _activeIncidents

    fun addIncidentListener(listener: TrafficIncidentListener) {
        if (!_listeners.contains(listener)) _listeners.add(listener)
    }

    fun removeIncidentListener(listener: TrafficIncidentListener) {
        _listeners.remove(listener)
    }

    /**
     * Called when an autonomous traffic vehicle experiences a measurable physical impact.
     * Applies coherent Phase 2.3 VehicleDamageSystem wear, activates hazard lights, pauses
     * for realistic driver reaction, and registers blocked-segment telemetry for rerouting.
     */
    fun recordVehicleImpact(
        entity: TrafficVehicleEntity,
        impactSpeedMps: Float,
        involvedPlayer: Boolean,
        elapsedWorldSec: Float,
        damageAlreadyApplied: Boolean = false
    ): Boolean {
        if (impactSpeedMps < 3.2f) return false
        val v = entity.vehicle
        val impactEvent = if (damageAlreadyApplied) null else damageSystem.applyImpact(v, impactSpeedMps)
        val damage = impactEvent?.damageApplied ?: 0f
        val severity = (impactSpeedMps / 18f).coerceIn(0.15f, 1.0f)

        // Activate hazard lights & recovery pause
        entity.wantsHazards = true
        v.hazardsOn = true
        entity.driverState = TrafficDriverState.HANDLE_COLLISION
        entity.stateTimerSec = 0f
        entity.incidentRecoveryTimerSec = if (v.damageTier == VehicleDamageTier.ENGINE_DISABLED) {
            28f
        } else {
            (2.2f + severity * 4.5f).coerceIn(2.2f, 7.5f)
        }

        if (v.damageTier == VehicleDamageTier.ENGINE_DISABLED) {
            v.occupancyState = VehicleOccupancyState.DISABLED_DAMAGED
            v.engineRunning = false
            v.handbrakeActive = true
        }

        val segmentId = laneManager.getLane(entity.currentLaneId)?.roadSegmentId
        val duration = if (v.damageTier == VehicleDamageTier.ENGINE_DISABLED) 30f else (5.0f + severity * 8.0f)

        // Deduplicate if this vehicle already has an active incident
        val existing = _activeIncidents.firstOrNull { it.primaryVehicleId == v.id }
        if (existing != null) {
            existing.remainingDurationSec = maxOf(existing.remainingDurationSec, duration)
            return damage > 0f
        }

        val record = TrafficIncidentRecord(
            incidentId = nextIncidentId++,
            worldPos = v.position,
            segmentId = segmentId,
            severity = severity,
            involvedPlayer = involvedPlayer,
            remainingDurationSec = duration,
            primaryVehicleId = v.id
        )
        _activeIncidents.add(record)

        // Notify registered future hooks (Phase 4+ Police / Emergency Dispatch)
        val event = TrafficIncidentDispatchEvent(
            incidentId = record.incidentId,
            worldPos = record.worldPos,
            severity = record.severity,
            involvedPlayer = record.involvedPlayer,
            segmentId = record.segmentId,
            timestampSec = elapsedWorldSec
        )
        for (i in _listeners.indices) {
            _listeners[i].onTrafficIncident(event)
        }
        return true
    }

    fun update(dt: Float) {
        val iter = _activeIncidents.iterator()
        while (iter.hasNext()) {
            val inc = iter.next()
            inc.remainingDurationSec -= dt
            if (inc.remainingDurationSec <= 0f) {
                iter.remove()
            }
        }
    }

    fun getBlockedSegmentIds(): Set<String> {
        if (_activeIncidents.isEmpty()) return emptySet()
        val set = HashSet<String>(_activeIncidents.size)
        for (i in _activeIncidents.indices) {
            _activeIncidents[i].segmentId?.let { set.add(it) }
        }
        return set
    }

    fun getIncidentPositions(): List<Vec3> = _activeIncidents.map { it.worldPos }

    fun reset() {
        _activeIncidents.clear()
        nextIncidentId = 1
    }
}
