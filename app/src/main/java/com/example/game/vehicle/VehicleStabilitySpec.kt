package com.example.game.vehicle

import com.example.game.math.MathUtil
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.min
import kotlin.math.sign

/**
 * Per-category vehicle movement stability profile synchronized 1:1 with
 * `app/src/main/assets/specs/vehicle_stability_specs.json` (`specId = "vehicle_stability_v1"`,
 * `revision = "PHASE-3.3.4-R8"`) for Android, Linux (Godot 4), and Windows (Godot 4).
 */
data class VehicleCategoryStabilityProfile(
    val id: String,
    val driveType: VehicleDriveType,
    val steerDeadzoneNorm: Float,
    val steerTurnInRateLowSpeed: Float,
    val steerTurnInRateHighSpeed: Float,
    val steerSelfCenterRate: Float,
    val highSpeedSteerRatio: Float,
    val maxYawRateDegPerSec: Float,
    val maxCorneringLatAccelMps2: Float,
    val yawRateDamping: Float,
    val longAccelFilterRatePerSec: Float,
    val pitchDampingRatePerSec: Float,
    val maxPitchRateDegPerSec: Float,
    val maxPitchAngleDeg: Float,
    val maxWeightTransferPitchDeg: Float,
    val rollDampingRatePerSec: Float,
    val maxRollRateDegPerSec: Float,
    val maxRollAngleDeg: Float,
    val cornerRollLatAccelGain: Float,
    val maxCornerRollDeg: Float,
    val groundFollowRatePerSec: Float,
    val groundedAdhesionMarginMeters: Float,
    val wheelCompressionDamping: Float,
    val maxWheelCompressionVisualRatio: Float
) {
    /**
     * Physical yaw-rate ceiling (deg/s) derived from centripetal lateral grip envelope and
     * category cap, preventing unnatural spin-outs or steering wobble at any speed.
     */
    fun maxYawRateDegAtSpeed(speedMps: Float, surfaceGrip: Float = 1f): Float {
        val v = abs(speedMps)
        if (v < 0.12f) return 0f
        val gripLatAccel = maxCorneringLatAccelMps2 * surfaceGrip.coerceIn(0.45f, 1.05f)
        val centripetalYawDeg = (gripLatAccel / v.coerceAtLeast(1.0f)) * MathUtil.RAD_TO_DEG
        return min(maxYawRateDegPerSec, centripetalYawDeg)
    }

    /**
     * Speed-dependent steering envelope (degrees) combining geometric wheelbase limit with
     * smooth high-speed attenuation so highway straight-line tracking stays rock steady.
     */
    fun maxSteerDegAtSpeed(
        baseMaxSteerDeg: Float,
        wheelbaseMeters: Float,
        speedMps: Float,
        maxSpeedMps: Float,
        surfaceGrip: Float = 1f
    ): Float {
        val v = abs(speedMps)
        val speedRatio = (v / maxSpeedMps.coerceAtLeast(5f)).coerceIn(0f, 1f)
        val curveT = speedRatio * kotlin.math.sqrt(speedRatio)
        val curveLimit = MathUtil.lerp(baseMaxSteerDeg, baseMaxSteerDeg * highSpeedSteerRatio, curveT)
        if (v < 4.0f) return curveLimit
        // Slip-aware front wheel limit (real tires run 4-8 deg slip; chassis yaw rate is separately capped by maxYawRateDegAtSpeed)
        val gripLatAccel = maxCorneringLatAccelMps2 * surfaceGrip.coerceIn(0.45f, 1.05f) * 2.4f
        val latLimitRad = atan(((wheelbaseMeters * gripLatAccel) / (v * v)).toDouble()).toFloat()
        val latLimitDeg = latLimitRad * MathUtil.RAD_TO_DEG
        return min(curveLimit, latLimitDeg).coerceIn(baseMaxSteerDeg * highSpeedSteerRatio, baseMaxSteerDeg)
    }

    /** Applies small center deadzone to eliminate touch/tilt micro-chatter while keeping steering linear. */
    fun applySteerDeadzone(rawSteer: Float): Float {
        val clamped = rawSteer.coerceIn(-1f, 1f)
        val mag = abs(clamped)
        if (mag <= steerDeadzoneNorm) return 0f
        val scaled = ((mag - steerDeadzoneNorm) / (1f - steerDeadzoneNorm)).coerceIn(0f, 1f)
        return sign(clamped) * scaled
    }

    /** Exponentially damps an angle while strictly limiting its angular speed (deg/s). */
    fun stepRateLimitedAngle(
        currentDeg: Float,
        targetDeg: Float,
        dampingRatePerSec: Float,
        maxRateDegPerSec: Float,
        minAngleDeg: Float,
        maxAngleDeg: Float,
        dt: Float
    ): Float {
        val clampedTarget = targetDeg.coerceIn(minAngleDeg, maxAngleDeg)
        val damped = MathUtil.damp(currentDeg, clampedTarget, dampingRatePerSec, dt)
        val maxStep = maxRateDegPerSec * dt
        val delta = (damped - currentDeg).coerceIn(-maxStep, maxStep)
        return (currentDeg + delta).coerceIn(minAngleDeg, maxAngleDeg)
    }
}

/**
 * Autonomous traffic guidance, LOD hysteresis, collision angular-damping, and render smoothing
 * constants matching `app/src/main/assets/specs/vehicle_stability_specs.json` 1:1.
 */
data class TrafficStabilityConfig(
    val steeringSign: Float = 1.0f,
    val minLookaheadMeters: Float = 7.5f,
    val lookaheadSpeedGainSec: Float = 0.65f,
    val maxLookaheadMeters: Float = 20.0f,
    val headingGain: Float = 1.15f,
    val crossTrackGain: Float = 0.42f,
    val crossTrackSofteningMps: Float = 2.8f,
    val steerDeadzoneNorm: Float = 0.012f,
    val maxSteerRatePerSec: Float = 3.4f,
    val lowSpeedSteerFadeMps: Float = 0.65f,
    val throttleSmoothRatePerSec: Float = 5.2f,
    val brakeSmoothRatePerSec: Float = 6.8f,
    val nearLaneCenterAssistMaxMeters: Float = 1.4f,
    val nearLaneCenterAssistRatePerSec: Float = 0.75f,
    val nearLaneYawAssistRatePerSec: Float = 1.15f,
    val postCollisionGraceSec: Float = 1.35f,
    val nearLodEnterMeters: Float = 52.0f,
    val nearLodExitMeters: Float = 62.0f,
    val mediumLodEnterMeters: Float = 112.0f,
    val mediumLodExitMeters: Float = 124.0f,
    val farLodEnterMeters: Float = 210.0f,
    val farLodExitMeters: Float = 225.0f,
    val kinematicMaxYawRateDegPerSec: Float = 68.0f,
    val kinematicSteerCurvatureGain: Float = 1.0f
)

data class CollisionStabilityConfig(
    val minAngularImpulseClosingSpeedMps: Float = 1.25f,
    val angularImpulseDampingFactor: Float = 0.62f,
    val restingContactSpeedCutoffMps: Float = 0.35f,
    val postCollisionYawDampingBoost: Float = 1.65f
)

data class RenderSmoothingConfig(
    val positionRatePerSec: Float = 26.0f,
    val verticalRatePerSec: Float = 18.0f,
    val yawRatePerSec: Float = 24.0f,
    val pitchRatePerSec: Float = 16.0f,
    val rollRatePerSec: Float = 16.0f,
    val steerRatePerSec: Float = 20.0f,
    val wheelCompressionRatePerSec: Float = 18.0f,
    val teleportSnapDistanceMeters: Float = 4.5f,
    val microJitterAngleDeadzoneDeg: Float = 0.04f,
    val maxSteeringWheelVisualDeg: Float = 165.0f,
    val maxHandlebarVisualDeg: Float = 34.0f,
    val wheelCompressionVisualScale: Float = 0.42f
)

data class VehicleStabilitySpec(
    val schemaVersion: Int = 1,
    val specId: String = "vehicle_stability_v1",
    val revision: String = "PHASE-3.3.4-R8",
    val traffic: TrafficStabilityConfig = TrafficStabilityConfig(),
    val collision: CollisionStabilityConfig = CollisionStabilityConfig(),
    val render: RenderSmoothingConfig = RenderSmoothingConfig()
) {
    companion object {
        const val SPEC_ASSET_PATH = "specs/vehicle_stability_specs.json"
        val DEFAULT = VehicleStabilitySpec()

        private val categoryProfiles: Map<VehicleCategory, VehicleCategoryStabilityProfile> = mapOf(
            VehicleCategory.SPORTS_CAR to VehicleCategoryStabilityProfile(
                id = "sports_car",
                driveType = VehicleDriveType.FOUR_WHEEL,
                steerDeadzoneNorm = 0.02f,
                steerTurnInRateLowSpeed = 7.8f,
                steerTurnInRateHighSpeed = 4.6f,
                steerSelfCenterRate = 9.8f,
                highSpeedSteerRatio = 0.30f,
                maxYawRateDegPerSec = 78.0f,
                maxCorneringLatAccelMps2 = 10.6f,
                yawRateDamping = 13.5f,
                longAccelFilterRatePerSec = 7.5f,
                pitchDampingRatePerSec = 8.5f,
                maxPitchRateDegPerSec = 42.0f,
                maxPitchAngleDeg = 18.0f,
                maxWeightTransferPitchDeg = 3.4f,
                rollDampingRatePerSec = 9.0f,
                maxRollRateDegPerSec = 48.0f,
                maxRollAngleDeg = 12.0f,
                cornerRollLatAccelGain = 0.32f,
                maxCornerRollDeg = 3.4f,
                groundFollowRatePerSec = 16.0f,
                groundedAdhesionMarginMeters = 0.16f,
                wheelCompressionDamping = 14.0f,
                maxWheelCompressionVisualRatio = 0.55f
            ),
            VehicleCategory.LUXURY_SEDAN to VehicleCategoryStabilityProfile(
                id = "luxury_sedan",
                driveType = VehicleDriveType.FOUR_WHEEL,
                steerDeadzoneNorm = 0.02f,
                steerTurnInRateLowSpeed = 7.2f,
                steerTurnInRateHighSpeed = 4.2f,
                steerSelfCenterRate = 9.4f,
                highSpeedSteerRatio = 0.28f,
                maxYawRateDegPerSec = 72.0f,
                maxCorneringLatAccelMps2 = 9.4f,
                yawRateDamping = 13.0f,
                longAccelFilterRatePerSec = 6.8f,
                pitchDampingRatePerSec = 7.6f,
                maxPitchRateDegPerSec = 36.0f,
                maxPitchAngleDeg = 18.0f,
                maxWeightTransferPitchDeg = 3.6f,
                rollDampingRatePerSec = 8.0f,
                maxRollRateDegPerSec = 42.0f,
                maxRollAngleDeg = 12.5f,
                cornerRollLatAccelGain = 0.38f,
                maxCornerRollDeg = 4.0f,
                groundFollowRatePerSec = 14.5f,
                groundedAdhesionMarginMeters = 0.17f,
                wheelCompressionDamping = 13.0f,
                maxWheelCompressionVisualRatio = 0.55f
            ),
            VehicleCategory.COMPACT_HATCHBACK to VehicleCategoryStabilityProfile(
                id = "compact_hatchback",
                driveType = VehicleDriveType.FOUR_WHEEL,
                steerDeadzoneNorm = 0.02f,
                steerTurnInRateLowSpeed = 7.8f,
                steerTurnInRateHighSpeed = 4.5f,
                steerSelfCenterRate = 9.6f,
                highSpeedSteerRatio = 0.28f,
                maxYawRateDegPerSec = 78.0f,
                maxCorneringLatAccelMps2 = 9.2f,
                yawRateDamping = 13.2f,
                longAccelFilterRatePerSec = 7.2f,
                pitchDampingRatePerSec = 8.0f,
                maxPitchRateDegPerSec = 38.0f,
                maxPitchAngleDeg = 18.0f,
                maxWeightTransferPitchDeg = 3.6f,
                rollDampingRatePerSec = 8.2f,
                maxRollRateDegPerSec = 44.0f,
                maxRollAngleDeg = 13.0f,
                cornerRollLatAccelGain = 0.40f,
                maxCornerRollDeg = 4.2f,
                groundFollowRatePerSec = 15.0f,
                groundedAdhesionMarginMeters = 0.16f,
                wheelCompressionDamping = 13.5f,
                maxWheelCompressionVisualRatio = 0.55f
            ),
            VehicleCategory.SUV to VehicleCategoryStabilityProfile(
                id = "suv",
                driveType = VehicleDriveType.FOUR_WHEEL,
                steerDeadzoneNorm = 0.02f,
                steerTurnInRateLowSpeed = 6.8f,
                steerTurnInRateHighSpeed = 3.9f,
                steerSelfCenterRate = 8.8f,
                highSpeedSteerRatio = 0.27f,
                maxYawRateDegPerSec = 66.0f,
                maxCorneringLatAccelMps2 = 8.4f,
                yawRateDamping = 12.5f,
                longAccelFilterRatePerSec = 6.2f,
                pitchDampingRatePerSec = 7.2f,
                maxPitchRateDegPerSec = 34.0f,
                maxPitchAngleDeg = 19.0f,
                maxWeightTransferPitchDeg = 4.0f,
                rollDampingRatePerSec = 7.5f,
                maxRollRateDegPerSec = 38.0f,
                maxRollAngleDeg = 13.5f,
                cornerRollLatAccelGain = 0.45f,
                maxCornerRollDeg = 4.5f,
                groundFollowRatePerSec = 14.0f,
                groundedAdhesionMarginMeters = 0.19f,
                wheelCompressionDamping = 12.5f,
                maxWheelCompressionVisualRatio = 0.55f
            ),
            VehicleCategory.PICKUP_TRUCK to VehicleCategoryStabilityProfile(
                id = "pickup_truck",
                driveType = VehicleDriveType.FOUR_WHEEL,
                steerDeadzoneNorm = 0.02f,
                steerTurnInRateLowSpeed = 6.5f,
                steerTurnInRateHighSpeed = 3.8f,
                steerSelfCenterRate = 8.6f,
                highSpeedSteerRatio = 0.26f,
                maxYawRateDegPerSec = 64.0f,
                maxCorneringLatAccelMps2 = 8.0f,
                yawRateDamping = 12.2f,
                longAccelFilterRatePerSec = 6.0f,
                pitchDampingRatePerSec = 7.0f,
                maxPitchRateDegPerSec = 32.0f,
                maxPitchAngleDeg = 19.0f,
                maxWeightTransferPitchDeg = 4.0f,
                rollDampingRatePerSec = 7.4f,
                maxRollRateDegPerSec = 36.0f,
                maxRollAngleDeg = 13.5f,
                cornerRollLatAccelGain = 0.46f,
                maxCornerRollDeg = 4.5f,
                groundFollowRatePerSec = 13.8f,
                groundedAdhesionMarginMeters = 0.20f,
                wheelCompressionDamping = 12.2f,
                maxWheelCompressionVisualRatio = 0.55f
            ),
            VehicleCategory.DELIVERY_VAN to VehicleCategoryStabilityProfile(
                id = "delivery_van",
                driveType = VehicleDriveType.FOUR_WHEEL,
                steerDeadzoneNorm = 0.02f,
                steerTurnInRateLowSpeed = 6.2f,
                steerTurnInRateHighSpeed = 3.6f,
                steerSelfCenterRate = 8.4f,
                highSpeedSteerRatio = 0.26f,
                maxYawRateDegPerSec = 60.0f,
                maxCorneringLatAccelMps2 = 7.5f,
                yawRateDamping = 12.0f,
                longAccelFilterRatePerSec = 5.8f,
                pitchDampingRatePerSec = 6.8f,
                maxPitchRateDegPerSec = 30.0f,
                maxPitchAngleDeg = 18.0f,
                maxWeightTransferPitchDeg = 3.8f,
                rollDampingRatePerSec = 7.2f,
                maxRollRateDegPerSec = 34.0f,
                maxRollAngleDeg = 13.0f,
                cornerRollLatAccelGain = 0.48f,
                maxCornerRollDeg = 4.6f,
                groundFollowRatePerSec = 13.5f,
                groundedAdhesionMarginMeters = 0.18f,
                wheelCompressionDamping = 12.0f,
                maxWheelCompressionVisualRatio = 0.55f
            ),
            VehicleCategory.MOTORCYCLE to VehicleCategoryStabilityProfile(
                id = "motorcycle",
                driveType = VehicleDriveType.MOTORCYCLE,
                steerDeadzoneNorm = 0.02f,
                steerTurnInRateLowSpeed = 6.4f,
                steerTurnInRateHighSpeed = 4.2f,
                steerSelfCenterRate = 9.2f,
                highSpeedSteerRatio = 0.20f,
                maxYawRateDegPerSec = 88.0f,
                maxCorneringLatAccelMps2 = 9.2f,
                yawRateDamping = 10.5f,
                longAccelFilterRatePerSec = 7.2f,
                pitchDampingRatePerSec = 8.4f,
                maxPitchRateDegPerSec = 40.0f,
                maxPitchAngleDeg = 18.0f,
                maxWeightTransferPitchDeg = 4.4f,
                rollDampingRatePerSec = 9.5f,
                maxRollRateDegPerSec = 115.0f,
                maxRollAngleDeg = 32.0f,
                cornerRollLatAccelGain = 1.0f,
                maxCornerRollDeg = 32.0f,
                groundFollowRatePerSec = 16.5f,
                groundedAdhesionMarginMeters = 0.14f,
                wheelCompressionDamping = 14.0f,
                maxWheelCompressionVisualRatio = 0.50f
            ),
            VehicleCategory.BICYCLE to VehicleCategoryStabilityProfile(
                id = "bicycle",
                driveType = VehicleDriveType.BICYCLE,
                steerDeadzoneNorm = 0.02f,
                steerTurnInRateLowSpeed = 8.0f,
                steerTurnInRateHighSpeed = 4.8f,
                steerSelfCenterRate = 10.2f,
                highSpeedSteerRatio = 0.34f,
                maxYawRateDegPerSec = 84.0f,
                maxCorneringLatAccelMps2 = 6.2f,
                yawRateDamping = 11.5f,
                longAccelFilterRatePerSec = 7.0f,
                pitchDampingRatePerSec = 8.0f,
                maxPitchRateDegPerSec = 36.0f,
                maxPitchAngleDeg = 16.0f,
                maxWeightTransferPitchDeg = 2.8f,
                rollDampingRatePerSec = 8.8f,
                maxRollRateDegPerSec = 95.0f,
                maxRollAngleDeg = 24.0f,
                cornerRollLatAccelGain = 1.0f,
                maxCornerRollDeg = 24.0f,
                groundFollowRatePerSec = 16.0f,
                groundedAdhesionMarginMeters = 0.12f,
                wheelCompressionDamping = 14.0f,
                maxWheelCompressionVisualRatio = 0.45f
            )
        )

        fun profileFor(category: VehicleCategory): VehicleCategoryStabilityProfile =
            categoryProfiles.getValue(category)

        fun allProfiles(): Collection<VehicleCategoryStabilityProfile> = categoryProfiles.values
    }
}
