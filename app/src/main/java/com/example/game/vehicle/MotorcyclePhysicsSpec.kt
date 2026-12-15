package com.example.game.vehicle

import com.example.game.math.MathUtil
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Engine-independent motorcycle physics specification matching
 * `app/src/main/assets/specs/motorcycle_physics_spec.json` (specId = "motorcycle_physics_v1",
 * revision = "PHASE-3.3.4-R2") 1:1 for cross-platform parity across Android, Linux, and Windows.
 */
data class MotorcyclePhysicsProfile(
    val specId: String = "motorcycle_physics_v1",
    val revision: String = "PHASE-3.3.4-R2",
    val bikeMassKg: Float = 210f,
    val riderMassKg: Float = 75f,
    val totalMassKg: Float = 285f,
    val wheelbaseMeters: Float = 1.48f,
    val wheelRadiusMeters: Float = 0.33f,
    val centerOfGravityHeightMeters: Float = 0.62f,
    val gravityMps2: Float = 9.81f,
    val peakDriveForceN: Float = 1980f,
    val maxSpeedKmh: Float = 162f,
    val maxReverseKmh: Float = 6.5f,
    val reverseForceRatio: Float = 0.28f,
    val throttleRiseRatePerSec: Float = 3.0f,
    val throttleFallRatePerSec: Float = 6.5f,
    val throttleCurveExponent: Float = 1.35f,
    val launchTractionRampSpeedMps: Float = 4.5f,
    val launchTractionMinFactor: Float = 0.65f,
    val speedLimiterStartRatio: Float = 0.85f,
    val speedLimiterMinFactor: Float = 0.28f,
    val gearSpeedThresholdsKmh: FloatArray = floatArrayOf(0f, 36f, 68f, 98f, 124f, 145f, 162f),
    val gearTorqueMultipliers: FloatArray = floatArrayOf(1.05f, 0.92f, 0.78f, 0.66f, 0.58f, 0.54f),
    val idleRpm: Float = 1050f,
    val redlineRpm: Float = 7400f,
    val maxBrakeForceN: Float = 2565f,
    val brakeRiseRatePerSec: Float = 5.5f,
    val brakeFallRatePerSec: Float = 10.0f,
    val handbrakeRearForceN: Float = 1710f,
    val engineBrakingDecelMps2: Float = 1.75f,
    val engineBrakingMinSpeedMps: Float = 1.2f,
    val airDensityKgPerM3: Float = 1.225f,
    val aeroDragAreaCdA: Float = 0.42f,
    val rollingResistanceCoeff: Float = 0.017f,
    val corneringBrakeGripPenalty: Float = 0.18f,
    val lowSpeedMaxSteerDeg: Float = 28.0f,
    val highSpeedMinSteerDeg: Float = 0.45f,
    val maxCorneringLatAccelMps2: Float = 9.2f,
    val maxYawRateDegPerSec: Float = 88.0f,
    val steerInputExponent: Float = 1.35f,
    val steerTurnInRateLowSpeed: Float = 6.4f,
    val steerTurnInRateHighSpeed: Float = 4.2f,
    val steerSelfCenterRate: Float = 9.2f,
    val yawRateDamping: Float = 9.5f,
    val lateralGripAsphalt: Float = 1.24f,
    val offroadGripFactor: Float = 0.72f,
    val lateralSlipInjectionFactor: Float = 0.035f,
    val handbrakeLateralSlipFactor: Float = 0.18f,
    val handbrakeLateralGripRatio: Float = 0.58f,
    val lateralFrictionScale: Float = 16.5f,
    val maxLeanAngleDeg: Float = 32.0f,
    val leanStartSpeedMps: Float = 0.6f,
    val leanFullSpeedMps: Float = 3.6f,
    val leanResponseStiffness: Float = 46.0f,
    val leanDampingRatio: Float = 0.92f,
    val maxLeanRateDegPerSec: Float = 140.0f,
    val leanSurfaceGripFloor: Float = 0.72f,
    val maxPitchAccelDeg: Float = 3.4f,
    val maxPitchBrakeDeg: Float = 4.6f,
    val pitchAccelGain: Float = 0.46f
) {
    val maxSpeedMps: Float get() = maxSpeedKmh / 3.6f
    val maxReverseMps: Float get() = maxReverseKmh / 3.6f

    /** Moves a scalar smoothly toward [target] using asymmetric rise/fall linear rates. */
    fun smoothLinear(current: Float, target: Float, riseRate: Float, fallRate: Float, dt: Float): Float {
        val clampedTarget = target.coerceIn(0f, 1f)
        val delta = clampedTarget - current
        val maxStep = (if (delta >= 0f) riseRate else fallRate) * dt
        return if (abs(delta) <= maxStep) clampedTarget else (current + sign(delta) * maxStep).coerceIn(0f, 1f)
    }

    /** Progressive nonlinear throttle response curve (`smoothed^exponent`). */
    fun effectiveThrottle(smoothedThrottle: Float): Float {
        val t = smoothedThrottle.coerceIn(0f, 1f)
        return if (t <= 1e-4f) 0f else t.toDouble().pow(throttleCurveExponent.toDouble()).toFloat()
    }

    /** Progressive clutch & rear-tire traction factor during standstill launch. */
    fun launchTractionFactor(forwardSpeedMps: Float): Float {
        val frac = (abs(forwardSpeedMps) / launchTractionRampSpeedMps.coerceAtLeast(0.5f)).coerceIn(0f, 1f)
        return MathUtil.lerp(launchTractionMinFactor, 1.0f, frac)
    }

    /** Progressive nonlinear steering shaping for precision near center. */
    fun shapeSteerInput(rawSteer: Float): Float {
        val clamped = rawSteer.coerceIn(-1f, 1f)
        val mag = abs(clamped)
        return if (mag <= 1e-4f) 0f else sign(clamped) * mag.toDouble().pow(steerInputExponent.toDouble()).toFloat()
    }

    /** Smooth top-end torque taper as motorcycle approaches [maxFwdMps]. */
    fun speedLimiterFactor(forwardSpeedMps: Float, maxFwdMps: Float): Float {
        if (maxFwdMps <= 0.5f || forwardSpeedMps >= maxFwdMps) return 0f
        val ratio = (forwardSpeedMps / maxFwdMps).coerceIn(0f, 1f)
        if (ratio <= speedLimiterStartRatio) return 1f
        val t = ((ratio - speedLimiterStartRatio) / (1f - speedLimiterStartRatio)).coerceIn(0f, 1f)
        return MathUtil.lerp(1f, speedLimiterMinFactor, t * t)
    }

    /** Tapered torque multiplier for forward gears 1..6. */
    fun gearTorqueMultiplier(gear: Int): Float {
        val idx = (gear - 1).coerceIn(0, gearTorqueMultipliers.lastIndex)
        return gearTorqueMultipliers[idx]
    }

    /** Automatic 6-speed gear selection for the motorcycle speed bands. */
    fun selectAutoGear(speedKmh: Float, maxSpeedScale: Float = 1f): Int {
        val scale = maxSpeedScale.coerceIn(0.2f, 1.2f)
        var gear = 1
        for (g in 1..5) {
            if (speedKmh > gearSpeedThresholdsKmh[g] * scale) {
                gear = g + 1
            }
        }
        return gear.coerceIn(1, 6)
    }

    /**
     * Physical speed-dependent maximum steering angle (degrees):
     * allows tight low-speed maneuvers up to [lowSpeedMaxSteerDeg] while automatically narrowing
     * with speed via the centripetal grip envelope so highway handling remains rock steady.
     */
    fun maxSteerDegAtSpeed(speedMps: Float, surfaceGrip: Float = 1f): Float {
        val v = abs(speedMps)
        val gripLatAccel = maxCorneringLatAccelMps2 * surfaceGrip.coerceIn(0.45f, 1.05f)
        val latLimitRad = atan(((wheelbaseMeters * gripLatAccel) / (v * v).coerceAtLeast(0.25f)).toDouble()).toFloat()
        val latLimitDeg = latLimitRad * MathUtil.RAD_TO_DEG
        return min(lowSpeedMaxSteerDeg, latLimitDeg).coerceIn(highSpeedMinSteerDeg, lowSpeedMaxSteerDeg)
    }

    /** Physical yaw-rate ceiling (deg/s) derived from centripetal grip limit and low-speed cap. */
    fun maxYawRateDegAtSpeed(speedMps: Float, surfaceGrip: Float = 1f): Float {
        val v = abs(speedMps)
        if (v < 0.15f) return 0f
        val gripLatAccel = maxCorneringLatAccelMps2 * surfaceGrip.coerceIn(0.45f, 1.05f)
        val centripetalYawDeg = (gripLatAccel / v.coerceAtLeast(1.0f)) * MathUtil.RAD_TO_DEG
        return min(maxYawRateDegPerSec, centripetalYawDeg)
    }

    /**
     * Physical centripetal equilibrium lean angle (degrees) matching engine roll sign
     * (left turn = +yaw = negative leanDeg, upright at standstill).
     */
    fun targetLeanAngleDeg(forwardSpeedMps: Float, yawRateDegPerSec: Float, surfaceGrip: Float = 1f): Float {
        val speed = abs(forwardSpeedMps)
        if (speed <= leanStartSpeedMps) return 0f
        val blendDenom = (leanFullSpeedMps - leanStartSpeedMps).coerceAtLeast(0.5f)
        val speedBlend = ((speed - leanStartSpeedMps) / blendDenom).coerceIn(0f, 1f)
        val yawRad = yawRateDegPerSec * MathUtil.DEG_TO_RAD
        val centripetalAccel = forwardSpeedMps * yawRad
        val eqLeanDeg = -atan((centripetalAccel / gravityMps2).toDouble()).toFloat() * MathUtil.RAD_TO_DEG
        val maxLean = maxLeanAngleDeg * (leanSurfaceGripFloor + (1f - leanSurfaceGripFloor) * surfaceGrip.coerceIn(0.45f, 1.05f))
        return (eqLeanDeg * speedBlend).coerceIn(-maxLean, maxLean)
    }

    /** Critically-damped 2nd-order roll spring-damper for smooth, wobble-free motorcycle leaning. */
    fun stepLeanBalance(
        currentLeanDeg: Float,
        currentLeanRateDegPerSec: Float,
        targetLeanDeg: Float,
        dt: Float
    ): Pair<Float, Float> {
        val omegaN = sqrt(leanResponseStiffness.toDouble()).toFloat()
        val damping = 2f * leanDampingRatio * omegaN
        val leanAccel = leanResponseStiffness * (targetLeanDeg - currentLeanDeg) - damping * currentLeanRateDegPerSec
        val nextRate = (currentLeanRateDegPerSec + leanAccel * dt)
            .coerceIn(-maxLeanRateDegPerSec, maxLeanRateDegPerSec)
        val nextLean = (currentLeanDeg + nextRate * dt)
            .coerceIn(-maxLeanAngleDeg, maxLeanAngleDeg)
        return nextLean to nextRate
    }
}

object MotorcyclePhysicsSpec {
    const val SPEC_ASSET_PATH = "specs/motorcycle_physics_spec.json"
    val DEFAULT: MotorcyclePhysicsProfile = MotorcyclePhysicsProfile()
}
