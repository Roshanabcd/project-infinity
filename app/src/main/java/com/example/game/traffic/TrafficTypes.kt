package com.example.game.traffic

import com.example.game.future.SpecialTrafficRole
import com.example.game.math.Vec3
import com.example.game.npc.NpcAppearancePreset
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehiclePaintColor
import com.example.game.world.DistrictId
import com.example.game.world.RoadType
import com.example.game.world.SectorId

/**
 * All 21 required autonomous driver behavior states for Phase 3.2 Intelligent Traffic.
 */
enum class TrafficDriverState(val label: String) {
    SPAWN("Spawning"),
    CRUISE("Cruising"),
    FOLLOW_VEHICLE("Following"),
    APPROACH_INTERSECTION("Approaching Junction"),
    STOP_FOR_RED_LIGHT("Red Light"),
    PREPARE_FOR_YELLOW_LIGHT("Yellow Caution"),
    PROCEED_ON_GREEN("Green Proceed"),
    YIELD("Yielding"),
    TURN_LEFT("Turning Left"),
    TURN_RIGHT("Turning Right"),
    ENTER_ROUNDABOUT("Roundabout Entry"),
    EXIT_ROUNDABOUT("Roundabout Exit"),
    CHANGE_LANE("Changing Lane"),
    OVERTAKE("Overtaking"),
    STOP_FOR_PEDESTRIAN("Pedestrian Yield"),
    STOP_FOR_OBSTACLE("Obstacle Stop"),
    REACT_TO_PLAYER("Player Caution"),
    PARK_VEHICLE("Parking"),
    EXIT_PARKING("Exiting Parking"),
    HANDLE_COLLISION("Incident"),
    RECOVER_STUCK("Recovering")
}

/**
 * 4-tier simulation and rendering LOD for autonomous traffic vehicles.
 */
enum class TrafficLodLevel(
    val aiTickStride: Int,
    val castsShadow: Boolean,
    val renderSeatedDriver: Boolean,
    val fullPhysics: Boolean
) {
    NEAR(aiTickStride = 1, castsShadow = true, renderSeatedDriver = true, fullPhysics = true),
    MEDIUM(aiTickStride = 2, castsShadow = false, renderSeatedDriver = true, fullPhysics = false),
    FAR(aiTickStride = 4, castsShadow = false, renderSeatedDriver = false, fullPhysics = false),
    INACTIVE(aiTickStride = 8, castsShadow = false, renderSeatedDriver = false, fullPhysics = false)
}

/**
 * Authoritative traffic signal state per intersection axis.
 */
enum class TrafficSignalColor {
    RED,
    YELLOW,
    GREEN
}

/**
 * Turn classification at an intersection transition between two directed lanes.
 */
enum class TrafficTurnType {
    STRAIGHT,
    LEFT,
    RIGHT,
    U_TURN,
    MERGE
}

/**
 * Explicit NPC driver lifecycle around a traffic vehicle (entry/exit choreography & seat ownership).
 */
enum class NpcDriverPhase {
    SEATED_DRIVING,
    WALKING_TO_VEHICLE,
    OPENING_DOOR,
    ENTERING_VEHICLE,
    PARKED_SEATED,
    EXITING_VEHICLE,
    WALKING_AWAY,
    NONE
}

/**
 * Natural individual variation per autonomous driver (deterministic from pool seed).
 * Prevents robotic synchronized traffic platoons while remaining strictly rule-compliant.
 */
data class DriverProfile(
    val reactionTimeSec: Float,      // 0.25..0.65s
    val speedFactor: Float,          // 0.86..1.08 of lane speed limit
    val preferredHeadwaySec: Float,  // 1.35..2.15s IDM time headway
    val minGapMeters: Float,         // 2.6..4.4m standstill bumper gap
    val comfortAccelMps2: Float,     // 1.9..3.1 m/s^2
    val comfortBrakeMps2: Float,     // 2.8..4.4 m/s^2
    val courtesyYieldBias: Float,    // 0.55..0.95
    val laneChangeWillingness: Float // 0.25..0.85
) {
    companion object {
        fun fromSeed(seed: Int): DriverProfile {
            fun hash01(salt: Int): Float {
                var h = seed * 73856093 xor salt * 19349663
                h = (h xor (h ushr 13)) * 1274126177
                h = h xor (h ushr 16)
                return ((h and 0x7FFFFFFF) % 10000) / 10000f
            }
            return DriverProfile(
                reactionTimeSec = 0.26f + hash01(1) * 0.36f,
                speedFactor = 0.87f + hash01(2) * 0.20f,
                preferredHeadwaySec = 1.35f + hash01(3) * 0.78f,
                minGapMeters = 2.8f + hash01(4) * 1.6f,
                comfortAccelMps2 = 2.0f + hash01(5) * 1.1f,
                comfortBrakeMps2 = 3.0f + hash01(6) * 1.4f,
                courtesyYieldBias = 0.60f + hash01(7) * 0.35f,
                laneChangeWillingness = 0.25f + hash01(8) * 0.60f
            )
        }
    }
}

/**
 * Directed lane primitive built directly from RoadNetworkGraph segments.
 * Uses right-hand traffic offset (`right = (-dirZ, dirX)` in our +Z-forward / +Y-up engine).
 */
data class TrafficLane(
    val laneId: String,
    val roadSegmentId: String,
    val roadName: String,
    val roadType: RoadType,
    val district: DistrictId,
    val laneIndex: Int,              // 0 = inner lane (nearest centerline), 1 = outer lane (nearest curb)
    val sameDirLaneCount: Int,       // 1 for 2-lane roads, 2 for 4-lane/highway/bridge
    val laneWidth: Float,
    val lateralOffsetMeters: Float,
    val dirX: Float,
    val dirZ: Float,
    val yawDeg: Float,
    val startPos: Vec3,
    val endPos: Vec3,
    val lengthMeters: Float,
    val speedLimitKmh: Float,
    val fromNodeId: String,
    val toNodeId: String,
    val hasTrafficLight: Boolean,
    val axisNS: Boolean,
    val stopLineDistanceFromEnd: Float,
    val crosswalkPosition: Vec3?,
    val roadPriority: Int,
    val allowsBicycles: Boolean,
    val allowsHeavyVehicles: Boolean,
    val isRoundabout: Boolean,
    val isHighway: Boolean,
    val isBridge: Boolean,
    val isRamp: Boolean,
    val connectedLaneIds: MutableList<String> = mutableListOf(),
    val turnByTargetLane: MutableMap<String, TrafficTurnType> = mutableMapOf(),
    var adjacentLeftLaneId: String? = null,
    var adjacentRightLaneId: String? = null,
    val parkingSpotIds: MutableList<String> = mutableListOf()
) {
    val speedLimitMps: Float get() = speedLimitKmh / 3.6f

    /**
     * Evaluates a world point along the lane centerline at distance `s` in [0, lengthMeters].
     */
    fun sampleCenterline(sMeters: Float): Vec3 {
        val t = if (lengthMeters > 0.01f) (sMeters / lengthMeters).coerceIn(0f, 1f) else 0f
        return Vec3(
            startPos.x + (endPos.x - startPos.x) * t,
            startPos.y + (endPos.y - startPos.y) * t,
            startPos.z + (endPos.z - startPos.z) * t
        )
    }

    fun isCategoryAllowed(category: VehicleCategory): Boolean = when (category) {
        VehicleCategory.BICYCLE -> allowsBicycles
        VehicleCategory.DELIVERY_VAN, VehicleCategory.PICKUP_TRUCK -> allowsHeavyVehicles
        else -> true
    }
}

/**
 * Validated parking bay positioned in parking lots, commercial aprons, driveways, or roadside bays.
 */
data class TrafficParkingSpot(
    val spotId: String,
    val district: DistrictId,
    val sectorId: SectorId,
    val position: Vec3,
    val yawDeg: Float,
    val approachPos: Vec3,
    val exitPos: Vec3,
    val linkedLaneId: String,
    val allowsHeavy: Boolean = false,
    var reservedByTrafficId: Int = -1,
    var occupiedByTrafficId: Int = -1,
    var reservationAgeSec: Float = 0f
) {
    val isAvailable: Boolean get() = reservedByTrafficId < 0 && occupiedByTrafficId < 0
}

/**
 * Pooled autonomous traffic vehicle entity wrapping a real VehicleInstance so it shares
 * rendering, damage, lights, suspension, physics, and player-collision geometry with Phase 2.3.
 */
class TrafficVehicleEntity(
    val trafficId: Int,
    var vehicle: VehicleInstance
) {
    var active: Boolean = false
    var lodLevel: TrafficLodLevel = TrafficLodLevel.INACTIVE
    var visibleInFrustum: Boolean = false
    var distanceToPlayer: Float = 999f
    var currentSector: SectorId = SectorId(0, 0)
    var currentDistrict: DistrictId = DistrictId.SUNSET_DISTRICT

    // Driver identity & role (reuses Phase 3.1 presets and Male/Female GPU rigs)
    var driverNpcId: Int = 9000 + trafficId
    var driverPreset: NpcAppearancePreset? = null
    var driverProfile: DriverProfile = DriverProfile.fromSeed(trafficId + 17)
    var driverPhase: NpcDriverPhase = NpcDriverPhase.SEATED_DRIVING
    var driverPhaseTimerSec: Float = 0f
    var driverWorldPos: Vec3 = Vec3.ZERO
    var driverYawDeg: Float = 0f
    var specialRole: SpecialTrafficRole = SpecialTrafficRole.CIVILIAN

    // Lane navigation & route
    var currentLaneId: String = ""
    var laneProgressMeters: Float = 0f
    val plannedLaneRoute: ArrayDeque<String> = ArrayDeque()
    var targetLaneId: String? = null
    var laneChangeProgress: Float = 0f // 0..1 when changing lane or overtaking
    var laneChangeFromOffsetX: Float = 0f
    var laneChangeFromOffsetZ: Float = 0f
    var isOvertaking: Boolean = false
    var overtakeReturnLaneId: String? = null

    // Smooth intersection curve transition
    var inIntersectionTurn: Boolean = false
    var intersectionNodeId: String? = null
    var turnStartPos: Vec3 = Vec3.ZERO
    var turnControlPos: Vec3 = Vec3.ZERO
    var turnEndPos: Vec3 = Vec3.ZERO
    var turnProgress: Float = 0f
    var turnArcLengthMeters: Float = 12f
    var pendingNextLaneId: String? = null
    var pendingTurnType: TrafficTurnType = TrafficTurnType.STRAIGHT

    // AI state machine & control outputs
    var driverState: TrafficDriverState = TrafficDriverState.SPAWN
    var stateTimerSec: Float = 0f
    var targetSpeedMps: Float = 0f
    var desiredThrottle: Float = 0f
    var desiredBrake: Float = 0f
    var desiredSteerNorm: Float = 0f // -1..+1
    var wantsLeftIndicator: Boolean = false
    var wantsRightIndicator: Boolean = false
    var wantsHazards: Boolean = false
    var hornRequested: Boolean = false
    var hornCooldownSec: Float = 0f

    // Parking lifecycle
    var targetParkingSpotId: String? = null
    var parkingWaitSec: Float = 0f
    var parkingCruiseCooldownSec: Float = 18f

    // Incident, collision & stuck recovery tracking
    var incidentRecoveryTimerSec: Float = 0f
    var collisionGraceTimerSec: Float = 0f
    var prevDesiredSteerNorm: Float = 0f
    var stuckTimerSec: Float = 0f
    var reverseRecoverTimerSec: Float = 0f
    var lastProgressPos: Vec3 = Vec3.ZERO
    var deadlockYieldBoost: Float = 0f
    var lastIntersectionReservedId: String? = null

    // Per-frame tick accumulator for LOD stride scheduling
    var aiAccumDt: Float = 0f
    var aiTickCounter: Int = trafficId
    var prevPosition: Vec3 = Vec3.ZERO

    fun resetForPool() {
        active = false
        lodLevel = TrafficLodLevel.INACTIVE
        visibleInFrustum = false
        distanceToPlayer = 999f
        driverPhase = NpcDriverPhase.NONE
        driverPhaseTimerSec = 0f
        currentLaneId = ""
        laneProgressMeters = 0f
        plannedLaneRoute.clear()
        targetLaneId = null
        laneChangeProgress = 0f
        isOvertaking = false
        overtakeReturnLaneId = null
        inIntersectionTurn = false
        intersectionNodeId = null
        turnProgress = 0f
        pendingNextLaneId = null
        pendingTurnType = TrafficTurnType.STRAIGHT
        driverState = TrafficDriverState.SPAWN
        stateTimerSec = 0f
        targetSpeedMps = 0f
        desiredThrottle = 0f
        desiredBrake = 0f
        desiredSteerNorm = 0f
        wantsLeftIndicator = false
        wantsRightIndicator = false
        wantsHazards = false
        hornRequested = false
        hornCooldownSec = 0f
        targetParkingSpotId = null
        parkingWaitSec = 0f
        parkingCruiseCooldownSec = 18f
        incidentRecoveryTimerSec = 0f
        collisionGraceTimerSec = 0f
        prevDesiredSteerNorm = 0f
        stuckTimerSec = 0f
        reverseRecoverTimerSec = 0f
        deadlockYieldBoost = 0f
        lastIntersectionReservedId = null
        aiAccumDt = 0f
    }
}

/**
 * District-specific vehicle distribution and density weights so Downtown, Industrial,
 * Residential, Waterfront, Civic, Sunset, Transit, and Countryside feel distinct.
 */
data class DistrictTrafficProfile(
    val district: DistrictId,
    val densityMultiplier: Float,
    val categoryWeights: Map<VehicleCategory, Float>
) {
    fun pickCategory(hash01: Float, allowBicycles: Boolean, allowHeavy: Boolean): VehicleCategory {
        var total = 0f
        for ((cat, w) in categoryWeights) {
            if (cat == VehicleCategory.BICYCLE && !allowBicycles) continue
            if ((cat == VehicleCategory.DELIVERY_VAN || cat == VehicleCategory.PICKUP_TRUCK) && !allowHeavy) continue
            total += w
        }
        if (total <= 0.0001f) return VehicleCategory.COMPACT_HATCHBACK
        var target = hash01.coerceIn(0f, 0.9999f) * total
        for ((cat, w) in categoryWeights) {
            if (cat == VehicleCategory.BICYCLE && !allowBicycles) continue
            if ((cat == VehicleCategory.DELIVERY_VAN || cat == VehicleCategory.PICKUP_TRUCK) && !allowHeavy) continue
            target -= w
            if (target <= 0f) return cat
        }
        return VehicleCategory.LUXURY_SEDAN
    }

    companion object {
        val profiles: Map<DistrictId, DistrictTrafficProfile> = mapOf(
            DistrictId.DOWNTOWN_FINANCIAL to DistrictTrafficProfile(
                DistrictId.DOWNTOWN_FINANCIAL, 1.25f,
                mapOf(
                    VehicleCategory.LUXURY_SEDAN to 0.28f,
                    VehicleCategory.SPORTS_CAR to 0.20f,
                    VehicleCategory.COMPACT_HATCHBACK to 0.22f,
                    VehicleCategory.SUV to 0.14f,
                    VehicleCategory.DELIVERY_VAN to 0.08f,
                    VehicleCategory.MOTORCYCLE to 0.06f,
                    VehicleCategory.PICKUP_TRUCK to 0.02f
                )
            ),
            DistrictId.SUNSET_DISTRICT to DistrictTrafficProfile(
                DistrictId.SUNSET_DISTRICT, 1.15f,
                mapOf(
                    VehicleCategory.COMPACT_HATCHBACK to 0.24f,
                    VehicleCategory.LUXURY_SEDAN to 0.22f,
                    VehicleCategory.SPORTS_CAR to 0.16f,
                    VehicleCategory.SUV to 0.14f,
                    VehicleCategory.MOTORCYCLE to 0.10f,
                    VehicleCategory.DELIVERY_VAN to 0.06f,
                    VehicleCategory.PICKUP_TRUCK to 0.04f,
                    VehicleCategory.BICYCLE to 0.04f
                )
            ),
            DistrictId.RESIDENTIAL_NEIGHBORHOOD to DistrictTrafficProfile(
                DistrictId.RESIDENTIAL_NEIGHBORHOOD, 0.85f,
                mapOf(
                    VehicleCategory.COMPACT_HATCHBACK to 0.28f,
                    VehicleCategory.SUV to 0.24f,
                    VehicleCategory.LUXURY_SEDAN to 0.16f,
                    VehicleCategory.BICYCLE to 0.12f,
                    VehicleCategory.PICKUP_TRUCK to 0.10f,
                    VehicleCategory.MOTORCYCLE to 0.06f,
                    VehicleCategory.DELIVERY_VAN to 0.04f
                )
            ),
            DistrictId.INDUSTRIAL_DISTRICT to DistrictTrafficProfile(
                DistrictId.INDUSTRIAL_DISTRICT, 1.05f,
                mapOf(
                    VehicleCategory.DELIVERY_VAN to 0.34f,
                    VehicleCategory.PICKUP_TRUCK to 0.30f,
                    VehicleCategory.SUV to 0.14f,
                    VehicleCategory.COMPACT_HATCHBACK to 0.12f,
                    VehicleCategory.MOTORCYCLE to 0.06f,
                    VehicleCategory.LUXURY_SEDAN to 0.04f
                )
            ),
            DistrictId.COASTAL_WATERFRONT to DistrictTrafficProfile(
                DistrictId.COASTAL_WATERFRONT, 0.95f,
                mapOf(
                    VehicleCategory.SPORTS_CAR to 0.22f,
                    VehicleCategory.MOTORCYCLE to 0.18f,
                    VehicleCategory.BICYCLE to 0.18f,
                    VehicleCategory.LUXURY_SEDAN to 0.16f,
                    VehicleCategory.COMPACT_HATCHBACK to 0.14f,
                    VehicleCategory.SUV to 0.12f
                )
            ),
            DistrictId.GOVERNMENT_CIVIC to DistrictTrafficProfile(
                DistrictId.GOVERNMENT_CIVIC, 1.00f,
                mapOf(
                    VehicleCategory.LUXURY_SEDAN to 0.32f,
                    VehicleCategory.SUV to 0.26f,
                    VehicleCategory.COMPACT_HATCHBACK to 0.20f,
                    VehicleCategory.DELIVERY_VAN to 0.10f,
                    VehicleCategory.SPORTS_CAR to 0.08f,
                    VehicleCategory.MOTORCYCLE to 0.04f
                )
            ),
            DistrictId.TRANSPORTATION_HUB to DistrictTrafficProfile(
                DistrictId.TRANSPORTATION_HUB, 1.20f,
                mapOf(
                    VehicleCategory.DELIVERY_VAN to 0.26f,
                    VehicleCategory.COMPACT_HATCHBACK to 0.20f,
                    VehicleCategory.LUXURY_SEDAN to 0.18f,
                    VehicleCategory.SUV to 0.16f,
                    VehicleCategory.PICKUP_TRUCK to 0.12f,
                    VehicleCategory.MOTORCYCLE to 0.08f
                )
            ),
            DistrictId.COUNTRYSIDE_HILLS to DistrictTrafficProfile(
                DistrictId.COUNTRYSIDE_HILLS, 0.55f,
                mapOf(
                    VehicleCategory.PICKUP_TRUCK to 0.32f,
                    VehicleCategory.SUV to 0.28f,
                    VehicleCategory.BICYCLE to 0.16f,
                    VehicleCategory.MOTORCYCLE to 0.14f,
                    VehicleCategory.COMPACT_HATCHBACK to 0.10f
                )
            )
        )

        fun forDistrict(district: DistrictId): DistrictTrafficProfile =
            profiles[district] ?: profiles.getValue(DistrictId.SUNSET_DISTRICT)
    }
}

/**
 * Active incident or obstruction record feeding congestion scoring, rerouting, and future emergency hooks.
 */
data class TrafficIncidentRecord(
    val incidentId: Int,
    val worldPos: Vec3,
    val segmentId: String?,
    val severity: Float, // 0..1
    val involvedPlayer: Boolean,
    var remainingDurationSec: Float,
    val primaryVehicleId: String
)

enum class TrafficCongestionLevel {
    FREE_FLOW,
    MODERATE,
    HEAVY,
    BLOCKED
}

data class SegmentCongestionInfo(
    val segmentId: String,
    val startX: Float,
    val startZ: Float,
    val endX: Float,
    val endZ: Float,
    val vehicleCount: Int,
    val avgSpeedRatio: Float,
    val isBlocked: Boolean,
    val level: TrafficCongestionLevel
)

data class TrafficVehicleBlip(
    val trafficId: Int,
    val x: Float,
    val z: Float,
    val yawDeg: Float,
    val category: VehicleCategory,
    val state: TrafficDriverState,
    val lod: TrafficLodLevel,
    val targetX: Float?,
    val targetZ: Float?
)

data class TrafficSignalDebugState(
    val nodeId: String,
    val x: Float,
    val z: Float,
    val nsColor: TrafficSignalColor,
    val ewColor: TrafficSignalColor,
    val pedWalkNS: Boolean,
    val pedWalkEW: Boolean,
    val queuedVehicles: Int
)

data class TrafficParkingDebugState(
    val spotId: String,
    val x: Float,
    val z: Float,
    val occupied: Boolean,
    val reserved: Boolean
)

/**
 * Map & minimap traffic overlay snapshot (congestion heatmap + live traffic blips + optional dev overlays).
 */
data class TrafficMapOverlayData(
    val segments: List<SegmentCongestionInfo> = emptyList(),
    val vehicles: List<TrafficVehicleBlip> = emptyList(),
    val signals: List<TrafficSignalDebugState> = emptyList(),
    val parkingSpots: List<TrafficParkingDebugState> = emptyList(),
    val incidentPositions: List<Vec3> = emptyList()
)

/**
 * Real-time autonomous traffic performance & simulation diagnostics snapshot.
 */
data class TrafficDiagnosticsSnapshot(
    val activeVehicles: Int = 0,
    val budgetTarget: Int = 12,
    val nearLodCount: Int = 0,
    val mediumLodCount: Int = 0,
    val farLodCount: Int = 0,
    val visibleCount: Int = 0,
    val parkedTrafficCount: Int = 0,
    val stoppedAtLightsCount: Int = 0,
    val laneChangingCount: Int = 0,
    val totalIntersectionQueue: Int = 0,
    val activeIncidentCount: Int = 0,
    val deadlockRecoveriesTotal: Int = 0,
    val laneCount: Int = 0,
    val signalizedIntersectionCount: Int = 0,
    val parkingSpotTotal: Int = 0,
    val parkingSpotOccupied: Int = 0,
    val aiUpdateMs: Float = 0f,
    val physicsUpdateMs: Float = 0f,
    val spatialQueryChecks: Int = 0,
    val densityScaleFactor: Float = 1.0f,
    val averageTrafficSpeedKmh: Float = 0f
)

/**
 * Helper color palette picker for autonomous traffic vehicles.
 */
object TrafficPaintCatalog {
    private val civilianPalette = listOf(
        VehiclePaintColor.PEARL_WHITE,
        VehiclePaintColor.TITANIUM_SILVER,
        VehiclePaintColor.OBSIDIAN_BLACK,
        VehiclePaintColor.MIDNIGHT_NAVY,
        VehiclePaintColor.COBALT_BLUE,
        VehiclePaintColor.CRIMSON_RED,
        VehiclePaintColor.FOREST_EMERALD,
        VehiclePaintColor.SUNSET_COPPER,
        VehiclePaintColor.TEAL_MINT,
        VehiclePaintColor.SOLAR_YELLOW
    )

    fun pickColor(category: VehicleCategory, seed: Int): VehiclePaintColor {
        val h = (seed and 0x7FFFFFFF)
        return when (category) {
            VehicleCategory.DELIVERY_VAN -> when (h % 4) {
                0, 1 -> VehiclePaintColor.PEARL_WHITE
                2 -> VehiclePaintColor.TITANIUM_SILVER
                else -> VehiclePaintColor.MIDNIGHT_NAVY
            }
            VehicleCategory.SPORTS_CAR -> when (h % 5) {
                0 -> VehiclePaintColor.CRIMSON_RED
                1 -> VehiclePaintColor.SOLAR_YELLOW
                2 -> VehiclePaintColor.COBALT_BLUE
                3 -> VehiclePaintColor.PEARL_WHITE
                else -> VehiclePaintColor.OBSIDIAN_BLACK
            }
            VehicleCategory.LUXURY_SEDAN -> when (h % 5) {
                0 -> VehiclePaintColor.OBSIDIAN_BLACK
                1 -> VehiclePaintColor.MIDNIGHT_NAVY
                2 -> VehiclePaintColor.TITANIUM_SILVER
                3 -> VehiclePaintColor.PEARL_WHITE
                else -> VehiclePaintColor.FOREST_EMERALD
            }
            else -> civilianPalette[h % civilianPalette.size]
        }
    }
}
