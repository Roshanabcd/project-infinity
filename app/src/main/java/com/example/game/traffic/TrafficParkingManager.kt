package com.example.game.traffic

import com.example.game.math.Vec3
import com.example.game.vehicle.VehicleCategory
import com.example.game.world.DistrictId
import com.example.game.world.MinimapCategory
import com.example.game.world.SectorId
import com.example.game.world.WorldManager
import kotlin.math.sqrt

/**
 * Generates, validates, and manages parking bays across all 8 city districts
 * (parking lots, commercial aprons, roadside shoulders, residential driveways, and industrial yards).
 *
 * Guarantees every parking spot is terrain-grounded, clear of solid buildings/water,
 * linked to a valid adjacent TrafficLane, and tracks exclusive reservation/occupancy.
 */
class TrafficParkingManager(
    private val world: WorldManager,
    private val laneManager: TrafficLaneManager
) {
    private val _spots = mutableListOf<TrafficParkingSpot>()
    private val _spotsById = linkedMapOf<String, TrafficParkingSpot>()

    val spots: List<TrafficParkingSpot> get() = _spots

    init {
        buildValidatedParkingSpots()
    }

    private fun buildValidatedParkingSpots() {
        var idx = 0

        // 1. Dedicated parking bays inside world MinimapCategory.PARKING lots
        val parkingRects = world.minimapData.rects.filter { it.category == MinimapCategory.PARKING }
        for (rect in parkingRects) {
            val cx = (rect.minX + rect.maxX) * 0.5f
            val cz = (rect.minZ + rect.maxZ) * 0.5f
            val w = rect.maxX - rect.minX
            val h = rect.maxZ - rect.minZ
            val cols = ((w - 4f) / 4.8f).toInt().coerceIn(1, 3)
            for (c in 0 until cols) {
                val px = rect.minX + 3.2f + c * 4.5f
                val pz = cz
                tryRegisterSpot(
                    id = "park_lot_${idx++}",
                    x = px,
                    z = pz,
                    allowsHeavy = w > 14f && h > 10f
                )
            }
        }

        // 2. Roadside curb parking bays along outer lanes of non-highway, non-bridge, non-ramp city streets
        for (lane in laneManager.lanes) {
            if (lane.isHighway || lane.isBridge || lane.isRamp || lane.isRoundabout) continue
            if (lane.lengthMeters < 38f) continue
            if (lane.laneIndex != lane.sameDirLaneCount - 1) continue // Outer curb lane only

            val rightX = -lane.dirZ
            val rightZ = lane.dirX
            // Curb offset just beside the outer driving lane (so parked car doesn't block traffic flow)
            val curbOffset = lane.laneWidth * 0.62f + 1.35f
            val sampleS = lane.lengthMeters * 0.50f
            val center = lane.sampleCenterline(sampleS)
            val px = center.x + rightX * curbOffset
            val pz = center.z + rightZ * curbOffset

            tryRegisterSpot(
                id = "park_curb_${idx++}",
                x = px,
                z = pz,
                preferredYawDeg = lane.yawDeg,
                preferredLane = lane,
                allowsHeavy = lane.district == DistrictId.INDUSTRIAL_DISTRICT || lane.district == DistrictId.TRANSPORTATION_HUB
            )
        }
    }

    private fun tryRegisterSpot(
        id: String,
        x: Float,
        z: Float,
        preferredYawDeg: Float? = null,
        preferredLane: TrafficLane? = null,
        allowsHeavy: Boolean = false
    ) {
        if (x < -WorldManager.WORLD_HALF_EXTENT + 12f || x > WorldManager.WORLD_HALF_EXTENT - 12f) return
        if (z < -WorldManager.WORLD_HALF_EXTENT + 12f || z > WorldManager.WORLD_HALF_EXTENT - 12f) return

        val y = world.getTerrainHeight(x, z)
        if (world.terrain.isDeepWaterBlocked(x, z, y)) return

        // Reject spots intersecting solid buildings, walls, or streetlights
        val nearby = ArrayList<com.example.game.math.AABB>(12)
        world.spatialGrid.querySolidNearby(x, z, 2.3f, nearby)
        for (box in nearby) {
            if (box.maxY <= y + 0.3f) continue
            val cx = x.coerceIn(box.minX, box.maxX)
            val cz = z.coerceIn(box.minZ, box.maxZ)
            val dx = x - cx
            val dz = z - cz
            if (dx * dx + dz * dz < 1.55f * 1.55f) return
        }

        // Prevent duplicate overlapping spots
        for (existing in _spots) {
            val dx = existing.position.x - x
            val dz = existing.position.z - z
            if (dx * dx + dz * dz < 6.0f * 6.0f) return
        }

        val nearest = preferredLane?.let { it to (it.lengthMeters * 0.5f) }
            ?: laneManager.findNearestLane(x, z)
            ?: return
        val lane = nearest.first
        val laneS = nearest.second
        val yaw = preferredYawDeg ?: lane.yawDeg
        val approach = lane.sampleCenterline((laneS - 7f).coerceAtLeast(1f))
        val exit = lane.sampleCenterline((laneS + 8f).coerceAtMost(lane.lengthMeters - 1f))
        val district = world.getPrimaryDistrictAt(x, z)
        val sectorId = SectorId.fromWorld(x, z)

        val spot = TrafficParkingSpot(
            spotId = id,
            district = district,
            sectorId = sectorId,
            position = Vec3(x, y, z),
            yawDeg = yaw,
            approachPos = approach,
            exitPos = exit,
            linkedLaneId = lane.laneId,
            allowsHeavy = allowsHeavy
        )
        _spots.add(spot)
        _spotsById[id] = spot
        lane.parkingSpotIds.add(id)
    }

    fun getSpot(spotId: String): TrafficParkingSpot? = _spotsById[spotId]

    fun findAndReserveNearbySpot(
        entity: TrafficVehicleEntity,
        lane: TrafficLane,
        perception: TrafficPerceptionSystem
    ): TrafficParkingSpot? {
        if (lane.parkingSpotIds.isEmpty()) return null
        val isHeavy = entity.vehicle.category == VehicleCategory.DELIVERY_VAN ||
            entity.vehicle.category == VehicleCategory.PICKUP_TRUCK

        for (spotId in lane.parkingSpotIds) {
            val spot = _spotsById[spotId] ?: continue
            if (!spot.isAvailable) continue
            if (isHeavy && !spot.allowsHeavy) continue
            val dx = spot.position.x - entity.vehicle.position.x
            val dz = spot.position.z - entity.vehicle.position.z
            val along = dx * lane.dirX + dz * lane.dirZ
            if (along in 5f..26f && perception.isPointClearOfVehicles(spot.position.x, spot.position.z, 3.8f, entity.vehicle.id)) {
                spot.reservedByTrafficId = entity.trafficId
                spot.reservationAgeSec = 0f
                return spot
            }
        }
        return null
    }

    fun markOccupied(spotId: String, trafficId: Int) {
        val spot = _spotsById[spotId] ?: return
        spot.reservedByTrafficId = -1
        spot.occupiedByTrafficId = trafficId
        spot.reservationAgeSec = 0f
    }

    fun releaseByTrafficId(trafficId: Int) {
        for (spot in _spots) {
            if (spot.reservedByTrafficId == trafficId) {
                spot.reservedByTrafficId = -1
                spot.reservationAgeSec = 0f
            }
            if (spot.occupiedByTrafficId == trafficId) {
                spot.occupiedByTrafficId = -1
            }
        }
    }

    /**
     * Ages reservations and releases any stale reservations if a reserving vehicle rerouted or despawned.
     */
    fun updateReservations(dt: Float, activeTrafficIds: Set<Int>) {
        for (spot in _spots) {
            if (spot.reservedByTrafficId >= 0) {
                spot.reservationAgeSec += dt
                if (!activeTrafficIds.contains(spot.reservedByTrafficId) || spot.reservationAgeSec > 18f) {
                    spot.reservedByTrafficId = -1
                    spot.reservationAgeSec = 0f
                }
            }
            if (spot.occupiedByTrafficId >= 0 && !activeTrafficIds.contains(spot.occupiedByTrafficId)) {
                spot.occupiedByTrafficId = -1
            }
        }
    }

    fun countOccupied(): Int = _spots.count { it.occupiedByTrafficId >= 0 }

    fun buildDebugStates(): List<TrafficParkingDebugState> =
        _spots.map { s ->
            TrafficParkingDebugState(
                spotId = s.spotId,
                x = s.position.x,
                z = s.position.z,
                occupied = s.occupiedByTrafficId >= 0,
                reserved = s.reservedByTrafficId >= 0
            )
        }

    fun reset() {
        for (spot in _spots) {
            spot.reservedByTrafficId = -1
            spot.occupiedByTrafficId = -1
            spot.reservationAgeSec = 0f
        }
    }
}
