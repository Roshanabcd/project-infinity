package com.example.game.vehicle

import com.example.game.math.Vec3

enum class VehicleDriveType {
    FOUR_WHEEL,
    MOTORCYCLE,
    BICYCLE
}

enum class VehicleSoundProfile {
    SPORTS_V8,
    LUXURY_V6,
    COMPACT_I4,
    HEAVY_DIESEL,
    MOTORCYCLE_TWIN,
    BICYCLE_CHAIN
}

/**
 * Eight distinct, original drivable vehicle models with fictional brands, authentic GLB asset paths,
 * distinct handling physics parameters, and exact 3D rigging anchors matching `tools/generate_vehicle_glbs.py`.
 */
enum class VehicleCategory(
    val id: String,
    val brandName: String,
    val displayName: String,
    val assetPath: String,
    val driveType: VehicleDriveType,
    val soundProfile: VehicleSoundProfile,
    val massKg: Float,
    val engineForceN: Float,
    val brakeForceN: Float,
    val maxSpeedKmh: Float,
    val maxReverseKmh: Float,
    val maxSteerDeg: Float,
    val lateralGrip: Float,
    val offroadGripFactor: Float,
    val dragCoeff: Float,
    val rollingResistance: Float,
    val halfWidth: Float,
    val halfLength: Float,
    val heightMeters: Float,
    val wheelRadius: Float,
    val wheelTrackHalf: Float,
    val wheelFrontZ: Float,
    val wheelRearZ: Float,
    val suspensionRest: Float,
    val suspensionStiffness: Float,
    val suspensionDamping: Float,
    val doorHingeOffset: Vec3,
    val steeringPivotOffset: Vec3,
    val seatOffset: Vec3,
    val hoodCamOffset: Vec3,
    val cockpitCamOffset: Vec3,
    val defaultPaint: VehiclePaintColor
) {
    SPORTS_CAR(
        id = "sports_car",
        brandName = "Veloce",
        displayName = "Veloce Apex GT",
        assetPath = "models/vehicles/vehicle_sports_car.glb",
        driveType = VehicleDriveType.FOUR_WHEEL,
        soundProfile = VehicleSoundProfile.SPORTS_V8,
        massKg = 1380f,
        engineForceN = 15800f,
        brakeForceN = 21500f,
        maxSpeedKmh = 210f,
        maxReverseKmh = 38f,
        maxSteerDeg = 32f,
        lateralGrip = 1.25f,
        offroadGripFactor = 0.65f,
        dragCoeff = 0.29f,
        rollingResistance = 0.014f,
        halfWidth = 0.98f,
        halfLength = 2.20f,
        heightMeters = 1.26f,
        wheelRadius = 0.34f,
        wheelTrackHalf = 0.86f,
        wheelFrontZ = 1.38f,
        wheelRearZ = -1.32f,
        suspensionRest = 0.24f,
        suspensionStiffness = 38f,
        suspensionDamping = 6.8f,
        doorHingeOffset = Vec3(0.96f, 0.56f, 0.58f),
        steeringPivotOffset = Vec3(0.42f, 0.72f, 0.44f),
        seatOffset = Vec3(0.42f, 0.42f, -0.22f),
        hoodCamOffset = Vec3(0f, 1.06f, 0.85f),
        cockpitCamOffset = Vec3(0.42f, 1.02f, -0.14f),
        defaultPaint = VehiclePaintColor.CRIMSON_RED
    ),
    LUXURY_SEDAN(
        id = "luxury_sedan",
        brandName = "Aurelia",
        displayName = "Aurelia Sovereign",
        assetPath = "models/vehicles/vehicle_luxury_sedan.glb",
        driveType = VehicleDriveType.FOUR_WHEEL,
        soundProfile = VehicleSoundProfile.LUXURY_V6,
        massKg = 1760f,
        engineForceN = 14800f,
        brakeForceN = 20500f,
        maxSpeedKmh = 178f,
        maxReverseKmh = 34f,
        maxSteerDeg = 33f,
        lateralGrip = 1.12f,
        offroadGripFactor = 0.72f,
        dragCoeff = 0.31f,
        rollingResistance = 0.015f,
        halfWidth = 0.96f,
        halfLength = 2.34f,
        heightMeters = 1.46f,
        wheelRadius = 0.35f,
        wheelTrackHalf = 0.85f,
        wheelFrontZ = 1.48f,
        wheelRearZ = -1.42f,
        suspensionRest = 0.28f,
        suspensionStiffness = 30f,
        suspensionDamping = 6.2f,
        doorHingeOffset = Vec3(0.94f, 0.62f, 0.66f),
        steeringPivotOffset = Vec3(0.40f, 0.82f, 0.52f),
        seatOffset = Vec3(0.40f, 0.50f, -0.05f),
        hoodCamOffset = Vec3(0f, 1.22f, 0.96f),
        cockpitCamOffset = Vec3(0.40f, 1.20f, -0.02f),
        defaultPaint = VehiclePaintColor.MIDNIGHT_NAVY
    ),
    COMPACT_HATCHBACK(
        id = "compact_hatchback",
        brandName = "Kova",
        displayName = "Kova Pulse",
        assetPath = "models/vehicles/vehicle_compact_hatchback.glb",
        driveType = VehicleDriveType.FOUR_WHEEL,
        soundProfile = VehicleSoundProfile.COMPACT_I4,
        massKg = 1140f,
        engineForceN = 9800f,
        brakeForceN = 16500f,
        maxSpeedKmh = 142f,
        maxReverseKmh = 30f,
        maxSteerDeg = 38f,
        lateralGrip = 1.16f,
        offroadGripFactor = 0.76f,
        dragCoeff = 0.34f,
        rollingResistance = 0.015f,
        halfWidth = 0.88f,
        halfLength = 1.84f,
        heightMeters = 1.48f,
        wheelRadius = 0.32f,
        wheelTrackHalf = 0.78f,
        wheelFrontZ = 1.16f,
        wheelRearZ = -1.14f,
        suspensionRest = 0.26f,
        suspensionStiffness = 28f,
        suspensionDamping = 5.6f,
        doorHingeOffset = Vec3(0.86f, 0.60f, 0.52f),
        steeringPivotOffset = Vec3(0.36f, 0.80f, 0.42f),
        seatOffset = Vec3(0.36f, 0.48f, -0.06f),
        hoodCamOffset = Vec3(0f, 1.20f, 0.74f),
        cockpitCamOffset = Vec3(0.36f, 1.22f, -0.04f),
        defaultPaint = VehiclePaintColor.COBALT_BLUE
    ),
    SUV(
        id = "suv",
        brandName = "Titan",
        displayName = "Titan Ridge X",
        assetPath = "models/vehicles/vehicle_suv.glb",
        driveType = VehicleDriveType.FOUR_WHEEL,
        soundProfile = VehicleSoundProfile.LUXURY_V6,
        massKg = 2180f,
        engineForceN = 17600f,
        brakeForceN = 22500f,
        maxSpeedKmh = 156f,
        maxReverseKmh = 30f,
        maxSteerDeg = 33f,
        lateralGrip = 1.04f,
        offroadGripFactor = 0.96f,
        dragCoeff = 0.40f,
        rollingResistance = 0.018f,
        halfWidth = 1.02f,
        halfLength = 2.32f,
        heightMeters = 1.88f,
        wheelRadius = 0.42f,
        wheelTrackHalf = 0.90f,
        wheelFrontZ = 1.44f,
        wheelRearZ = -1.44f,
        suspensionRest = 0.36f,
        suspensionStiffness = 32f,
        suspensionDamping = 6.5f,
        doorHingeOffset = Vec3(1.00f, 0.80f, 0.68f),
        steeringPivotOffset = Vec3(0.44f, 1.04f, 0.56f),
        seatOffset = Vec3(0.44f, 0.72f, 0.04f),
        hoodCamOffset = Vec3(0f, 1.50f, 0.96f),
        cockpitCamOffset = Vec3(0.44f, 1.54f, 0.06f),
        defaultPaint = VehiclePaintColor.FOREST_EMERALD
    ),
    PICKUP_TRUCK(
        id = "pickup_truck",
        brandName = "Bramwell",
        displayName = "Bramwell Hauler",
        assetPath = "models/vehicles/vehicle_pickup_truck.glb",
        driveType = VehicleDriveType.FOUR_WHEEL,
        soundProfile = VehicleSoundProfile.HEAVY_DIESEL,
        massKg = 2480f,
        engineForceN = 19200f,
        brakeForceN = 23500f,
        maxSpeedKmh = 145f,
        maxReverseKmh = 28f,
        maxSteerDeg = 32f,
        lateralGrip = 0.98f,
        offroadGripFactor = 0.94f,
        dragCoeff = 0.44f,
        rollingResistance = 0.020f,
        halfWidth = 1.04f,
        halfLength = 2.54f,
        heightMeters = 1.88f,
        wheelRadius = 0.44f,
        wheelTrackHalf = 0.92f,
        wheelFrontZ = 1.62f,
        wheelRearZ = -1.56f,
        suspensionRest = 0.38f,
        suspensionStiffness = 34f,
        suspensionDamping = 6.6f,
        doorHingeOffset = Vec3(1.02f, 0.82f, 0.88f),
        steeringPivotOffset = Vec3(0.44f, 1.08f, 0.72f),
        seatOffset = Vec3(0.44f, 0.76f, 0.24f),
        hoodCamOffset = Vec3(0f, 1.52f, 1.18f),
        cockpitCamOffset = Vec3(0.44f, 1.58f, 0.26f),
        defaultPaint = VehiclePaintColor.SUNSET_COPPER
    ),
    DELIVERY_VAN(
        id = "delivery_van",
        brandName = "Metro",
        displayName = "Metro Cargo V8",
        assetPath = "models/vehicles/vehicle_delivery_van.glb",
        driveType = VehicleDriveType.FOUR_WHEEL,
        soundProfile = VehicleSoundProfile.HEAVY_DIESEL,
        massKg = 2720f,
        engineForceN = 17800f,
        brakeForceN = 23000f,
        maxSpeedKmh = 124f,
        maxReverseKmh = 26f,
        maxSteerDeg = 34f,
        lateralGrip = 0.92f,
        offroadGripFactor = 0.74f,
        dragCoeff = 0.50f,
        rollingResistance = 0.022f,
        halfWidth = 1.04f,
        halfLength = 2.52f,
        heightMeters = 2.26f,
        wheelRadius = 0.39f,
        wheelTrackHalf = 0.91f,
        wheelFrontZ = 1.56f,
        wheelRearZ = -1.56f,
        suspensionRest = 0.32f,
        suspensionStiffness = 36f,
        suspensionDamping = 7.0f,
        doorHingeOffset = Vec3(1.02f, 0.82f, 1.32f),
        steeringPivotOffset = Vec3(0.44f, 1.16f, 1.18f),
        seatOffset = Vec3(0.44f, 0.82f, 0.78f),
        hoodCamOffset = Vec3(0f, 1.66f, 1.62f),
        cockpitCamOffset = Vec3(0.44f, 1.78f, 0.82f),
        defaultPaint = VehiclePaintColor.PEARL_WHITE
    ),
    MOTORCYCLE(
        id = "motorcycle",
        brandName = "Strada",
        displayName = "Strada Volt 900",
        assetPath = "models/vehicles/vehicle_motorcycle.glb",
        driveType = VehicleDriveType.MOTORCYCLE,
        soundProfile = VehicleSoundProfile.MOTORCYCLE_TWIN,
        massKg = 285f, // 210 kg bike + 75 kg rider (matches MotorcyclePhysicsSpec.DEFAULT)
        engineForceN = 1980f,
        brakeForceN = 2565f,
        maxSpeedKmh = 162f,
        maxReverseKmh = 6.5f,
        maxSteerDeg = 28f,
        lateralGrip = 1.24f,
        offroadGripFactor = 0.72f,
        dragCoeff = 0.42f,
        rollingResistance = 0.017f,
        halfWidth = 0.42f,
        halfLength = 1.08f,
        heightMeters = 1.18f,
        wheelRadius = 0.33f,
        wheelTrackHalf = 0f,
        wheelFrontZ = 0.74f,
        wheelRearZ = -0.74f,
        suspensionRest = 0.16f,
        suspensionStiffness = 26f,
        suspensionDamping = 5.4f,
        doorHingeOffset = Vec3(0f, 0f, 0f),
        steeringPivotOffset = Vec3(0f, 0.88f, 0.52f),
        seatOffset = Vec3(0f, 0.76f, -0.22f),
        hoodCamOffset = Vec3(0f, 1.24f, 0.48f),
        cockpitCamOffset = Vec3(0f, 1.36f, -0.10f),
        defaultPaint = VehiclePaintColor.SOLAR_YELLOW
    ),
    BICYCLE(
        id = "bicycle",
        brandName = "Veloce",
        displayName = "Veloce Trail 21",
        assetPath = "models/vehicles/vehicle_bicycle.glb",
        driveType = VehicleDriveType.BICYCLE,
        soundProfile = VehicleSoundProfile.BICYCLE_CHAIN,
        massKg = 92f, // bike + rider
        engineForceN = 410f,
        brakeForceN = 1150f,
        maxSpeedKmh = 36f,
        maxReverseKmh = 6f,
        maxSteerDeg = 42f,
        lateralGrip = 1.05f,
        offroadGripFactor = 0.88f,
        dragCoeff = 0.48f,
        rollingResistance = 0.012f,
        halfWidth = 0.34f,
        halfLength = 0.92f,
        heightMeters = 1.06f,
        wheelRadius = 0.35f,
        wheelTrackHalf = 0f,
        wheelFrontZ = 0.58f,
        wheelRearZ = -0.58f,
        suspensionRest = 0.08f,
        suspensionStiffness = 24f,
        suspensionDamping = 5.0f,
        doorHingeOffset = Vec3(0f, 0f, 0f),
        steeringPivotOffset = Vec3(0f, 0.88f, 0.38f),
        seatOffset = Vec3(0f, 0.94f, -0.24f),
        hoodCamOffset = Vec3(0f, 1.28f, 0.36f),
        cockpitCamOffset = Vec3(0f, 1.54f, -0.14f),
        defaultPaint = VehiclePaintColor.TEAL_MINT
    );

    val isTwoWheeler: Boolean get() = driveType != VehicleDriveType.FOUR_WHEEL
    val hasEngine: Boolean get() = driveType != VehicleDriveType.BICYCLE
    val maxSpeedMps: Float get() = maxSpeedKmh / 3.6f
    val maxReverseMps: Float get() = maxReverseKmh / 3.6f

    companion object {
        fun fromId(id: String?): VehicleCategory? = entries.firstOrNull { it.id == id }
    }
}

enum class VehiclePaintColor(
    val displayName: String,
    val r: Float,
    val g: Float,
    val b: Float,
    val swatchHex: Long
) {
    CRIMSON_RED("Crimson GT", 0.84f, 0.14f, 0.16f, 0xFFD62429),
    MIDNIGHT_NAVY("Midnight Navy", 0.12f, 0.19f, 0.34f, 0xFF1F3057),
    COBALT_BLUE("Cobalt Pulse", 0.16f, 0.46f, 0.86f, 0xFF2975DB),
    PEARL_WHITE("Pearl White", 0.91f, 0.92f, 0.94f, 0xFFE8EBF0),
    OBSIDIAN_BLACK("Obsidian", 0.13f, 0.14f, 0.16f, 0xFF212429),
    TITANIUM_SILVER("Titanium Silver", 0.66f, 0.69f, 0.74f, 0xFFA8B0BD),
    SUNSET_COPPER("Sunset Copper", 0.86f, 0.42f, 0.16f, 0xFFDB6B29),
    FOREST_EMERALD("Forest Emerald", 0.14f, 0.44f, 0.28f, 0xFF247047),
    SOLAR_YELLOW("Solar Yellow", 0.94f, 0.74f, 0.14f, 0xFFF0BD24),
    TEAL_MINT("Coastal Teal", 0.14f, 0.68f, 0.66f, 0xFF24ADA8);

    companion object {
        fun fromName(name: String?): VehiclePaintColor =
            entries.firstOrNull { it.name == name } ?: PEARL_WHITE
    }
}

enum class VehicleWheelFinish(
    val displayName: String,
    val r: Float,
    val g: Float,
    val b: Float
) {
    ALLOY_SILVER("Alloy Silver", 0.84f, 0.86f, 0.90f),
    MATTE_BLACK("Matte Black", 0.18f, 0.19f, 0.21f),
    BRONZE_GOLD("Racing Bronze", 0.78f, 0.60f, 0.30f),
    CHROME_POLISH("Polished Chrome", 0.95f, 0.96f, 0.98f);

    companion object {
        fun fromName(name: String?): VehicleWheelFinish =
            entries.firstOrNull { it.name == name } ?: ALLOY_SILVER
    }
}

data class VehicleAppearance(
    val paintColor: VehiclePaintColor = VehiclePaintColor.CRIMSON_RED,
    val wheelFinish: VehicleWheelFinish = VehicleWheelFinish.ALLOY_SILVER,
    val headlightsEnabled: Boolean = false
)

enum class VehicleDamageTier(
    val displayName: String,
    val speedMultiplier: Float,
    val accelMultiplier: Float,
    val smokeIntensity: Float
) {
    PRISTINE("Pristine", 1.00f, 1.00f, 0.0f),
    LIGHT("Light Damage", 0.95f, 0.93f, 0.0f),
    MODERATE("Moderate Damage", 0.82f, 0.78f, 0.35f),
    SEVERE("Severe Damage", 0.58f, 0.52f, 0.75f),
    ENGINE_DISABLED("Engine Disabled", 0.18f, 0.0f, 1.0f)
}

enum class DrivingControlPreset(val displayName: String, val shortLabel: String) {
    BUTTONS("Left / Right Buttons", "Buttons"),
    VIRTUAL_WHEEL("Virtual Steering Wheel", "Wheel"),
    JOYSTICK("Analog Joystick", "Stick"),
    TILT("Device Tilt Steering", "Tilt");

    companion object {
        fun fromName(name: String?): DrivingControlPreset =
            entries.firstOrNull { it.name == name } ?: BUTTONS
    }
}

enum class VehicleCameraMode(val displayName: String) {
    CHASE_FAR("Chase"),
    CHASE_CLOSE("Close Chase"),
    COCKPIT("Cockpit"),
    HOOD("Hood")
}

enum class VehicleEnterExitPhase {
    NONE,
    APPROACHING,
    OPENING_DOOR,
    ENTERING,
    SEATED,
    EXITING
}

/**
 * Explicit vehicle access & occupancy state shared across Player, Parked World Fleet,
 * and Phase 3.2 Autonomous Traffic vehicles.
 */
enum class VehicleOccupancyState {
    EMPTY,
    PLAYER_CONTROLLED,
    NPC_CONTROLLED,
    PARKED,
    RESERVED,
    UNAVAILABLE,
    DISABLED_DAMAGED
}

/**
 * Live mutable runtime state for a single vehicle instance in the open world.
 * Nearby vehicles run active fixed-step physics; distant parked vehicles remain asleep at zero CPU cost.
 */
class VehicleInstance(
    val id: String,
    val category: VehicleCategory,
    val spawnPosition: Vec3,
    val spawnYawDeg: Float,
    val spawnDistrictName: String,
    var appearance: VehicleAppearance = VehicleAppearance(paintColor = category.defaultPaint)
) {
    var position: Vec3 = spawnPosition
    var yawDeg: Float = spawnYawDeg
    var pitchDeg: Float = 0f
    var rollDeg: Float = 0f
    var leanDeg: Float = 0f

    var velocity: Vec3 = Vec3.ZERO
    var forwardSpeedMps: Float = 0f
    var lateralSpeedMps: Float = 0f
    var yawRateDegPerSec: Float = 0f

    var steerAngleDeg: Float = 0f
    var wheelSpinDeg: Float = 0f
    var pedalSpinDeg: Float = 0f
    val wheelCompression: FloatArray = FloatArray(4) { 0f } // FL, FR, RL, RR
    var groundedWheels: Int = if (category.isTwoWheeler) 2 else 4

    var currentGear: Int = 1 // -1 = R, 0 = N, 1..6 = forward gears
    var engineRpm: Float = 0f
    var engineState: VehicleEngineState = if (category.hasEngine) VehicleEngineState.OFF else VehicleEngineState.HUMAN_POWERED
    var engineRunning: Boolean
        get() = category.hasEngine &&
            engineState == VehicleEngineState.RUNNING &&
            damageTier != VehicleDamageTier.ENGINE_DISABLED &&
            !VehicleHealthRecoverySpec.DEFAULT.isEngineFailed(health, category)
        set(value) {
            engineState = when {
                !category.hasEngine -> VehicleEngineState.HUMAN_POWERED
                damageTier == VehicleDamageTier.ENGINE_DISABLED ||
                    VehicleHealthRecoverySpec.DEFAULT.isEngineFailed(health, category) -> VehicleEngineState.DISABLED
                value -> VehicleEngineState.RUNNING
                else -> VehicleEngineState.OFF
            }
            if (engineState == VehicleEngineState.RUNNING) {
                val idle = VehicleHealthRecoverySpec.profileFor(category).idleRpm
                if (engineRpm < idle) engineRpm = idle
            } else {
                smoothedThrottle = 0f
                throttleInput = 0f
                if (engineState == VehicleEngineState.DISABLED) engineRpm = 0f
            }
        }
    var throttleInput: Float = 0f
    var brakeInput: Float = 0f
    var smoothedThrottle: Float = 0f
    var smoothedBrake: Float = 0f
    var filteredLongAccelMps2: Float = 0f
    var leanRateDegPerSec: Float = 0f
    var postCollisionStabilizeTimerSec: Float = 0f
    var handbrakeActive: Boolean = true

    // Phase 3.3.4-R8: Frame-rate-independent smoothed render pose (eliminates physics-vs-render jitter)
    var renderPosition: Vec3 = spawnPosition
    var renderYawDeg: Float = spawnYawDeg
    var renderPitchDeg: Float = 0f
    var renderRollDeg: Float = 0f
    var renderLeanDeg: Float = 0f
    var renderSteerAngleDeg: Float = 0f
    val renderWheelCompression: FloatArray = FloatArray(4) { 0f }
    var renderPoseInitialized: Boolean = false

    var headlightsOn: Boolean
        get() = appearance.headlightsEnabled
        set(value) { appearance = appearance.copy(headlightsEnabled = value) }
    var brakeLightsOn: Boolean = false
    var reverseLightsOn: Boolean = false
    var leftIndicatorOn: Boolean = false
    var rightIndicatorOn: Boolean = false
    var hazardsOn: Boolean = false

    var doorOpenAmount: Float = 0f // 0..1 driver door open fraction
    var health: Float = 100f
    var damageTier: VehicleDamageTier = VehicleDamageTier.PRISTINE
    var isSkidding: Boolean = false
    var surfaceTypeName: String = "ASPHALT"

    var isOccupiedByPlayer: Boolean = false
    var occupancyState: VehicleOccupancyState = VehicleOccupancyState.PARKED
    var driverNpcId: Int = -1
    var isTrafficVehicle: Boolean = false
    var physicsActive: Boolean = false
    var hasBeenModifiedByPlayer: Boolean = false
    var pendingTrafficImpactSpeedMps: Float = 0f
    var pendingTrafficImpactInvolvedPlayer: Boolean = false

    val isEngineDisabled: Boolean
        get() = category.hasEngine && (
            damageTier == VehicleDamageTier.ENGINE_DISABLED ||
                engineState == VehicleEngineState.DISABLED ||
                VehicleHealthRecoverySpec.DEFAULT.isEngineFailed(health, category)
            )

    val canAccelerate: Boolean
        get() = if (!category.hasEngine) {
            true
        } else {
            engineState == VehicleEngineState.RUNNING && !isEngineDisabled
        }

    val engineStatusLabel: String
        get() = when {
            !category.hasEngine -> VehicleEngineState.HUMAN_POWERED.displayLabel
            isEngineDisabled -> VehicleEngineState.DISABLED.displayLabel
            engineState == VehicleEngineState.RUNNING -> VehicleEngineState.RUNNING.displayLabel
            else -> VehicleEngineState.OFF.displayLabel
        }

    val isEnterableByPlayer: Boolean
        get() = !isOccupiedByPlayer &&
            occupancyState != VehicleOccupancyState.NPC_CONTROLLED &&
            occupancyState != VehicleOccupancyState.RESERVED &&
            occupancyState != VehicleOccupancyState.UNAVAILABLE

    val speedKmh: Float get() = kotlin.math.abs(forwardSpeedMps) * 3.6f

    fun gearLabel(): String = when {
        !category.hasEngine -> "${(1 + (speedKmh / 6f).toInt()).coerceIn(1, 7)}G"
        currentGear < 0 -> "R"
        currentGear == 0 -> "N"
        else -> currentGear.toString()
    }

    /**
     * Immediately synchronizes the smoothed visual render pose to the sanitized physics pose
     * (used on spawn, recovery, save restore, or teleports).
     */
    fun snapRenderPoseToPhysics() {
        val px = if (position.x.isFinite()) position.x else spawnPosition.x
        val py = if (position.y.isFinite()) position.y else spawnPosition.y
        val pz = if (position.z.isFinite()) position.z else spawnPosition.z
        renderPosition = Vec3(px, py, pz)
        renderYawDeg = if (yawDeg.isFinite()) com.example.game.math.MathUtil.normalizeAngleDeg(yawDeg) else spawnYawDeg
        renderPitchDeg = if (pitchDeg.isFinite()) pitchDeg else 0f
        renderRollDeg = if (rollDeg.isFinite()) rollDeg else 0f
        renderLeanDeg = if (leanDeg.isFinite()) leanDeg else 0f
        renderSteerAngleDeg = if (steerAngleDeg.isFinite()) steerAngleDeg else 0f
        for (i in 0 until 4) {
            renderWheelCompression[i] = if (wheelCompression[i].isFinite()) wheelCompression[i] else 0f
        }
        renderPoseInitialized = true
    }

    /**
     * Advances the visual render pose smoothly toward physics state using exponential damping,
     * eliminating micro-jitter across 30/45/60 FPS while snapping cleanly across large teleports.
     */
    fun updateRenderPose(
        dt: Float,
        cfg: RenderSmoothingConfig = VehicleStabilitySpec.DEFAULT.render
    ) {
        val safeDt = dt.coerceIn(0f, 0.05f)
        if (!renderPoseInitialized || safeDt <= 1e-6f) {
            snapRenderPoseToPhysics()
            return
        }
        val px = if (position.x.isFinite()) position.x else renderPosition.x
        val py = if (position.y.isFinite()) position.y else renderPosition.y
        val pz = if (position.z.isFinite()) position.z else renderPosition.z
        val dx = px - renderPosition.x
        val dy = py - renderPosition.y
        val dz = pz - renderPosition.z
        val jumpSq = dx * dx + dy * dy + dz * dz
        if (jumpSq > cfg.teleportSnapDistanceMeters * cfg.teleportSnapDistanceMeters) {
            snapRenderPoseToPhysics()
            return
        }

        val targetYaw = if (yawDeg.isFinite()) com.example.game.math.MathUtil.normalizeAngleDeg(yawDeg) else renderYawDeg
        val targetPitch = if (pitchDeg.isFinite()) pitchDeg else 0f
        val targetRoll = if (rollDeg.isFinite()) rollDeg else 0f
        val targetLean = if (leanDeg.isFinite()) leanDeg else 0f
        val targetSteer = if (steerAngleDeg.isFinite()) steerAngleDeg else 0f

        renderPosition = Vec3(
            com.example.game.math.MathUtil.damp(renderPosition.x, px, cfg.positionRatePerSec, safeDt),
            com.example.game.math.MathUtil.damp(renderPosition.y, py, cfg.verticalRatePerSec, safeDt),
            com.example.game.math.MathUtil.damp(renderPosition.z, pz, cfg.positionRatePerSec, safeDt)
        )
        val yawDiff = kotlin.math.abs(com.example.game.math.MathUtil.normalizeAngleDeg(targetYaw - renderYawDeg))
        if (yawDiff > cfg.microJitterAngleDeadzoneDeg || kotlin.math.abs(forwardSpeedMps) > 0.25f) {
            renderYawDeg = com.example.game.math.MathUtil.dampAngleDeg(renderYawDeg, targetYaw, cfg.yawRatePerSec, safeDt)
        }
        val pitchDiff = kotlin.math.abs(targetPitch - renderPitchDeg)
        if (pitchDiff > cfg.microJitterAngleDeadzoneDeg) {
            renderPitchDeg = com.example.game.math.MathUtil.damp(renderPitchDeg, targetPitch, cfg.pitchRatePerSec, safeDt)
        }
        val rollDiff = kotlin.math.abs(targetRoll - renderRollDeg)
        if (rollDiff > cfg.microJitterAngleDeadzoneDeg) {
            renderRollDeg = com.example.game.math.MathUtil.damp(renderRollDeg, targetRoll, cfg.rollRatePerSec, safeDt)
        }
        renderLeanDeg = com.example.game.math.MathUtil.damp(renderLeanDeg, targetLean, cfg.rollRatePerSec, safeDt)
        renderSteerAngleDeg = com.example.game.math.MathUtil.damp(renderSteerAngleDeg, targetSteer, cfg.steerRatePerSec, safeDt)
        for (i in 0 until 4) {
            val targetComp = if (wheelCompression[i].isFinite()) wheelCompression[i] else 0f
            renderWheelCompression[i] = com.example.game.math.MathUtil.damp(
                renderWheelCompression[i],
                targetComp,
                cfg.wheelCompressionRatePerSec,
                safeDt
            )
        }
    }

    fun resetToSpawn() {
        position = spawnPosition
        yawDeg = spawnYawDeg
        pitchDeg = 0f
        rollDeg = 0f
        leanDeg = 0f
        velocity = Vec3.ZERO
        forwardSpeedMps = 0f
        lateralSpeedMps = 0f
        yawRateDegPerSec = 0f
        steerAngleDeg = 0f
        smoothedThrottle = 0f
        smoothedBrake = 0f
        filteredLongAccelMps2 = 0f
        throttleInput = 0f
        brakeInput = 0f
        leanRateDegPerSec = 0f
        postCollisionStabilizeTimerSec = 0f
        for (i in 0 until 4) wheelCompression[i] = 0f
        currentGear = 1
        engineRpm = 0f
        handbrakeActive = true
        hazardsOn = false
        health = 100f
        damageTier = VehicleDamageTier.PRISTINE
        engineState = if (category.hasEngine) VehicleEngineState.OFF else VehicleEngineState.HUMAN_POWERED
        doorOpenAmount = 0f
        isSkidding = false
        pendingTrafficImpactSpeedMps = 0f
        pendingTrafficImpactInvolvedPlayer = false
        if (!isTrafficVehicle && !isOccupiedByPlayer) {
            occupancyState = VehicleOccupancyState.PARKED
            driverNpcId = -1
        }
        snapRenderPoseToPhysics()
    }
}

/**
 * Snapshot published to Jetpack Compose Driving HUD & Minimap.
 */
data class VehicleHudTelemetry(
    val inVehicle: Boolean = false,
    val enterExitPhase: VehicleEnterExitPhase = VehicleEnterExitPhase.NONE,
    val nearbyVehicleId: String? = null,
    val nearbyVehicleName: String? = null,
    val nearbyVehicleCategory: VehicleCategory? = null,
    val nearbyVehicleEngineDisabled: Boolean = false,
    val nearbyVehicleHealth: Float = 100f,
    val nearGarageBay: Boolean = false,
    val activeVehicleId: String? = null,
    val activeVehicleName: String = "",
    val activeVehicleCategory: VehicleCategory? = null,
    val speedKmh: Int = 0,
    val gearLabel: String = "1",
    val engineRpm: Float = 0f,
    val maxRpm: Float = 7500f,
    val health: Float = 100f,
    val damageTier: VehicleDamageTier = VehicleDamageTier.PRISTINE,
    val engineState: VehicleEngineState = VehicleEngineState.OFF,
    val engineRunning: Boolean = false,
    val headlightsOn: Boolean = false,
    val hazardsOn: Boolean = false,
    val handbrakeOn: Boolean = false,
    val cameraMode: VehicleCameraMode = VehicleCameraMode.CHASE_FAR,
    val manualTransmission: Boolean = false,
    val isSkidding: Boolean = false,
    val surfaceLabel: String = "ASPHALT",
    val navTurnInstruction: String? = null,
    val navNextTurnMeters: Int? = null,
    val navRemainingRoadMeters: Int? = null
)
