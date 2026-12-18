package com.example.game.vehicle

import com.example.game.math.AABB
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.physics.EnvironmentCollisionSpec
import com.example.game.physics.StaticEnvironmentCollisionResult
import com.example.game.physics.VehicleCollisionResolution
import com.example.game.physics.VehicleEnvironmentCollisionSolver
import com.example.game.physics.VehicleToVehicleCollisionSolver
import com.example.game.world.SpatialColliderGrid
import com.example.game.world.TerrainSurfaceType
import com.example.game.world.TerrainSystem
import com.example.game.world.WorldManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

data class VehicleControlCommand(
    val throttle: Float = 0f,       // 0..1
    val brakeReverse: Float = 0f,   // 0..1
    val steer: Float = 0f,          // -1 (right) .. +1 (left) in engine convention (+yaw turns left!)
    val handbrake: Boolean = false
)

data class VehiclePhysicsStepResult(
    val impactSpeedMps: Float = 0f,
    val gearChanged: Boolean = false,
    val surfaceType: TerrainSurfaceType = TerrainSurfaceType.ASPHALT,
    val skidding: Boolean = false,
    val staticImpactSpeedMps: Float = 0f,
    val staticDamageSpeedMps: Float = 0f,
    val vehicleImpactSpeedMps: Float = 0f,
    val vehicleDamageApplied: Boolean = false,
    val vehicleEngineJustFailed: Boolean = false
)

/**
 * Mobile-optimized, physically coherent Vehicle Physics System (Phase 2.3 / 3.3.4-R2 / 3.3.4-R3):
 * - Dynamic anti-tunneling sub-stepping (1..10 sub-steps capped at 0.30 m displacement)
 * - 4-Wheel raycast-height suspension sampling across TerrainSystem + walkable bridges/decks
 * - Distinct 4-wheel car/SUV/truck/van dynamics AND dedicated 2-wheel motorcycle & bicycle physics
 * - Speed-dependent steering curves, 6-speed gearbox + Reverse, Pacejka-style tire grip & handbrake drift
 * - Surface-dependent traction (Asphalt, Bridge, Dirt, Grass, Sand) & safe coastal water barrier
 * - Exact 2D SAT OBB vehicle-to-vehicle collision & momentum/damage solver across all 8 categories
 */
class VehiclePhysicsSystem(
    private val terrain: TerrainSystem,
    private val spatialGrid: SpatialColliderGrid,
    private val worldHalfExtent: Float = WorldManager.WORLD_HALF_EXTENT,
    val vehicleCollisionSolver: VehicleToVehicleCollisionSolver = VehicleToVehicleCollisionSolver(),
    val environmentCollisionSolver: VehicleEnvironmentCollisionSolver = VehicleEnvironmentCollisionSolver()
) {
    companion object {
        const val FIXED_DT = 1f / 60f
        const val GRAVITY = 20.5f
        private val GEAR_SPEED_THRESHOLDS_KMH = floatArrayOf(0f, 34f, 66f, 102f, 140f, 178f, 240f)
    }

    private val vehicleCollisionRes = VehicleCollisionResolution()
    private val staticEnvRes = StaticEnvironmentCollisionResult()

    fun stepVehicle(
        vehicle: VehicleInstance,
        cmd: VehicleControlCommand,
        allVehicles: List<VehicleInstance>,
        manualTransmission: Boolean,
        dt: Float
    ): VehiclePhysicsStepResult {
        val clampedDt = dt.coerceIn(0f, environmentCollisionSolver.spec.maxFrameDtSeconds)
        if (clampedDt <= 1e-6f) return VehiclePhysicsStepResult()

        // Dynamic anti-tunneling sub-stepping: <= 0.22 m travel per sub-step even at 210 km/h @ 20-60 FPS
        val speedForSubSteps = max(abs(vehicle.forwardSpeedMps), vehicle.velocity.lengthXZ())
        val steps = max(
            vehicleCollisionSolver.spec.computeSubSteps(speedForSubSteps, clampedDt),
            environmentCollisionSolver.spec.computeSubSteps(speedForSubSteps, clampedDt)
        )
        val subDt = clampedDt / steps

        var maxImpact = 0f
        var maxStaticImpact = 0f
        var maxStaticDamageSpeed = 0f
        var maxVehicleImpact = 0f
        var anyGearChange = false
        var lastSurface = TerrainSurfaceType.ASPHALT
        var anySkid = false
        var anyVehicleDamage = false
        var anyEngineFailed = false

        for (s in 0 until steps) {
            val res = stepSingle(vehicle, cmd, allVehicles, manualTransmission, subDt)
            if (res.impactSpeedMps > maxImpact) maxImpact = res.impactSpeedMps
            if (res.staticImpactSpeedMps > maxStaticImpact) maxStaticImpact = res.staticImpactSpeedMps
            if (res.staticDamageSpeedMps > maxStaticDamageSpeed) maxStaticDamageSpeed = res.staticDamageSpeedMps
            if (res.vehicleImpactSpeedMps > maxVehicleImpact) maxVehicleImpact = res.vehicleImpactSpeedMps
            if (res.gearChanged) anyGearChange = true
            lastSurface = res.surfaceType
            if (res.skidding) anySkid = true
            if (res.vehicleDamageApplied) anyVehicleDamage = true
            if (res.vehicleEngineJustFailed) anyEngineFailed = true
        }

        // Update frame-rate-independent visual render pose once per simulation frame
        vehicle.updateRenderPose(clampedDt)

        return VehiclePhysicsStepResult(
            impactSpeedMps = maxImpact,
            gearChanged = anyGearChange,
            surfaceType = lastSurface,
            skidding = anySkid,
            staticImpactSpeedMps = maxStaticImpact,
            staticDamageSpeedMps = maxStaticDamageSpeed,
            vehicleImpactSpeedMps = maxVehicleImpact,
            vehicleDamageApplied = anyVehicleDamage,
            vehicleEngineJustFailed = anyEngineFailed
        )
    }

    private fun stepSingle(
        v: VehicleInstance,
        cmd: VehicleControlCommand,
        allVehicles: List<VehicleInstance>,
        manualTransmission: Boolean,
        dt: Float
    ): VehiclePhysicsStepResult {
        val cat = v.category
        val healthSpec = VehicleHealthRecoverySpec.DEFAULT
        val healthProfile = VehicleHealthRecoverySpec.profileFor(cat)
        // Enforce authoritative health -> damageTier -> engineState synchronization every physics sub-step
        v.damageTier = healthSpec.resolveDamageTier(v.health, cat)
        val tier = v.damageTier
        if (!cat.hasEngine) {
            v.engineState = VehicleEngineState.HUMAN_POWERED
        } else if (tier == VehicleDamageTier.ENGINE_DISABLED) {
            v.engineState = VehicleEngineState.DISABLED
        }
        val isMotorcycle = cat.driveType == VehicleDriveType.MOTORCYCLE
        val moto = MotorcyclePhysicsSpec.DEFAULT
        val stability = VehicleStabilitySpec.profileFor(cat)
        val collisionStability = VehicleStabilitySpec.DEFAULT.collision
        if (v.postCollisionStabilizeTimerSec > 0f) {
            v.postCollisionStabilizeTimerSec = (v.postCollisionStabilizeTimerSec - dt).coerceAtLeast(0f)
        }

        // 1. Sample surface traction & rolling resistance under vehicle center
        val surface = terrain.sampleSurfaceType(v.position.x, v.position.z)
        v.surfaceTypeName = surface.name

        val baseSurfaceGrip = when (surface) {
            TerrainSurfaceType.ASPHALT, TerrainSurfaceType.SIDEWALK, TerrainSurfaceType.BRIDGE -> 1.0f
            TerrainSurfaceType.DIRT -> 0.78f + (cat.offroadGripFactor - 0.65f) * 0.45f
            TerrainSurfaceType.GRASS -> 0.70f + (cat.offroadGripFactor - 0.65f) * 0.50f
            TerrainSurfaceType.SAND -> 0.62f + (cat.offroadGripFactor - 0.65f) * 0.45f
            TerrainSurfaceType.ROCK -> 0.74f
            TerrainSurfaceType.WATER_BED -> 0.40f
        }.coerceIn(0.45f, 1.05f)

        val surfaceRollingMult = when (surface) {
            TerrainSurfaceType.SAND -> 2.4f
            TerrainSurfaceType.GRASS -> 1.55f
            TerrainSurfaceType.DIRT -> 1.30f
            else -> 1.0f
        }

        // 2. Local vehicle forward & right unit vectors on XZ plane
        val sinY = MathUtil.sinDeg(v.yawDeg)
        val cosY = MathUtil.cosDeg(v.yawDeg)
        val fwdX = sinY
        val fwdZ = cosY
        // Engine convention: +X = left, -X = right when facing +Z (yaw = 0)
        val leftX = cosY
        val leftZ = -sinY

        // Decompose velocity into local forward & lateral components
        var vFwd = v.velocity.x * fwdX + v.velocity.z * fwdZ
        var vLat = v.velocity.x * leftX + v.velocity.z * leftZ

        // 3. Speed-dependent steering angle (responsive at low speed, rock-steady at highway speed)
        val speedRatio = (abs(vFwd) / cat.maxSpeedMps.coerceAtLeast(5f)).coerceIn(0f, 1f)
        val wheelbaseEst = (cat.wheelFrontZ - cat.wheelRearZ).coerceAtLeast(1.0f)
        val cleanSteer = stability.applySteerDeadzone(cmd.steer)
        val targetSteer: Float
        val steerRate: Float
        if (isMotorcycle) {
            val shapedSteer = moto.shapeSteerInput(cleanSteer)
            val motoSteerLimit = moto.maxSteerDegAtSpeed(vFwd, baseSurfaceGrip)
            targetSteer = shapedSteer * motoSteerLimit
            steerRate = if (abs(cleanSteer) < 0.02f) {
                moto.steerSelfCenterRate
            } else {
                MathUtil.lerp(moto.steerTurnInRateLowSpeed, moto.steerTurnInRateHighSpeed, speedRatio)
            }
        } else {
            val speedSteerLimit = stability.maxSteerDegAtSpeed(
                baseMaxSteerDeg = cat.maxSteerDeg,
                wheelbaseMeters = wheelbaseEst,
                speedMps = vFwd,
                maxSpeedMps = cat.maxSpeedMps,
                surfaceGrip = baseSurfaceGrip
            )
            targetSteer = cleanSteer * speedSteerLimit
            steerRate = if (abs(cleanSteer) < 0.02f) {
                stability.steerSelfCenterRate
            } else {
                MathUtil.lerp(stability.steerTurnInRateLowSpeed, stability.steerTurnInRateHighSpeed, speedRatio)
            }
        }
        v.steerAngleDeg = MathUtil.damp(v.steerAngleDeg, targetSteer, steerRate, dt)
        if (abs(cleanSteer) < 0.01f && abs(v.steerAngleDeg) < 0.03f) {
            v.steerAngleDeg = 0f
        }

        // 4. Longitudinal drive, braking, reverse & gearbox simulation
        val prevGear = v.currentGear
        val canDrive = (!cat.hasEngine) || (v.engineState == VehicleEngineState.RUNNING && v.engineRunning && tier != VehicleDamageTier.ENGINE_DISABLED)
        val throttle = if (canDrive) cmd.throttle.coerceIn(0f, 1f) else 0f
        val brake = cmd.brakeReverse.coerceIn(0f, 1f)
        val isDriven = v.isOccupiedByPlayer || v.occupancyState == VehicleOccupancyState.NPC_CONTROLLED
        val handbrake = cmd.handbrake || (!isDriven && throttle < 0.02f && brake < 0.02f && abs(vFwd) < 0.6f)

        v.throttleInput = throttle
        v.brakeInput = brake
        v.handbrakeActive = handbrake

        if (isMotorcycle) {
            v.smoothedThrottle = if (canDrive) {
                moto.smoothLinear(
                    current = v.smoothedThrottle,
                    target = throttle,
                    riseRate = moto.throttleRiseRatePerSec,
                    fallRate = moto.throttleFallRatePerSec,
                    dt = dt
                )
            } else {
                0f
            }
            v.smoothedBrake = moto.smoothLinear(
                current = v.smoothedBrake,
                target = brake,
                riseRate = moto.brakeRiseRatePerSec,
                fallRate = moto.brakeFallRatePerSec,
                dt = dt
            )
        } else {
            v.smoothedThrottle = throttle
            v.smoothedBrake = brake
        }

        var driveAccel = 0f
        var brakingNow = false
        var reversingNow = false

        val maxFwdMps = cat.maxSpeedMps * tier.speedMultiplier
        val maxRevMps = cat.maxReverseMps * tier.speedMultiplier

        if (isMotorcycle) {
            val effThrottle = moto.effectiveThrottle(v.smoothedThrottle)
            val effBrake = v.smoothedBrake
            val leanBrakeStability = 1f - moto.corneringBrakeGripPenalty * (abs(v.leanDeg) / moto.maxLeanAngleDeg).coerceIn(0f, 1f)

            if (canDrive) {
                if (effThrottle > 0.005f) {
                    if (vFwd < -0.35f) {
                        driveAccel = (moto.maxBrakeForceN / moto.totalMassKg) * effThrottle * baseSurfaceGrip
                        brakingNow = true
                    } else {
                        if (!manualTransmission && v.currentGear <= 0) v.currentGear = 1
                        val gearBoost = moto.gearTorqueMultiplier(v.currentGear)
                        val launchFactor = moto.launchTractionFactor(vFwd)
                        val speedLimiter = moto.speedLimiterFactor(vFwd, maxFwdMps)
                        driveAccel = (moto.peakDriveForceN / moto.totalMassKg) *
                            effThrottle * gearBoost * launchFactor * tier.accelMultiplier * baseSurfaceGrip * speedLimiter
                    }
                }

                if (effBrake > 0.01f) {
                    if (vFwd > 0.45f) {
                        driveAccel -= (moto.maxBrakeForceN / moto.totalMassKg) * effBrake * baseSurfaceGrip * leanBrakeStability
                        brakingNow = true
                    } else if (brake > 0.02f) {
                        if (!manualTransmission) v.currentGear = -1
                        reversingNow = true
                        if (vFwd > -maxRevMps) {
                            val revAccel = (moto.peakDriveForceN * moto.reverseForceRatio) / moto.totalMassKg
                            driveAccel -= revAccel * effBrake * tier.accelMultiplier * baseSurfaceGrip
                        }
                    }
                } else if (throttle < 0.03f && vFwd > moto.engineBrakingMinSpeedMps) {
                    // Progressive off-throttle engine compression braking
                    driveAccel -= moto.engineBrakingDecelMps2 * (0.45f + 0.55f * speedRatio)
                }
            } else if (effBrake > 0.01f && abs(vFwd) > 0.1f) {
                driveAccel -= sign(vFwd) * (moto.maxBrakeForceN / moto.totalMassKg) * effBrake * baseSurfaceGrip
                brakingNow = true
            }

            if (handbrake && abs(vFwd) > 0.08f) {
                val hbDecel = (moto.handbrakeRearForceN / moto.totalMassKg) * baseSurfaceGrip
                driveAccel -= sign(vFwd) * hbDecel
                brakingNow = true
            }
        } else {
            if (canDrive) {
                if (throttle > 0.02f) {
                    if (vFwd < -0.5f) {
                        // Pressing throttle while rolling backward acts as forward brake first
                        driveAccel = (cat.brakeForceN / cat.massKg) * throttle
                        brakingNow = true
                    } else {
                        if (!manualTransmission && v.currentGear <= 0) v.currentGear = 1
                        val gearBoost = gearTorqueMultiplier(v.currentGear, cat)
                        val speedLimiter = if (vFwd >= maxFwdMps) 0f else (1f - (vFwd / maxFwdMps) * 0.42f).coerceIn(0.15f, 1f)
                        driveAccel = (cat.engineForceN / cat.massKg) * throttle * gearBoost * tier.accelMultiplier * baseSurfaceGrip * speedLimiter
                    }
                }

                if (brake > 0.02f) {
                    if (vFwd > 0.65f) {
                        // Active braking while moving forward
                        driveAccel -= (cat.brakeForceN / cat.massKg) * brake * baseSurfaceGrip
                        brakingNow = true
                    } else {
                        // Reverse gear engagement
                        if (!manualTransmission) v.currentGear = -1
                        reversingNow = true
                        if (vFwd > -maxRevMps) {
                            val revForce = (cat.engineForceN * 0.56f) / cat.massKg
                            driveAccel -= revForce * brake * tier.accelMultiplier * baseSurfaceGrip
                        }
                    }
                }
            } else if (brake > 0.02f) {
                // Engine disabled -> brake still stops the car
                if (abs(vFwd) > 0.1f) {
                    driveAccel -= sign(vFwd) * (cat.brakeForceN / cat.massKg) * brake
                    brakingNow = true
                }
            }

            // Handbrake slows strongly and releases rear lateral grip for controllable drifts
            if (handbrake && abs(vFwd) > 0.08f) {
                val hbDecel = (cat.brakeForceN * 0.85f / cat.massKg) * baseSurfaceGrip
                driveAccel -= sign(vFwd) * hbDecel
                brakingNow = true
            }
        }

        // Slope gravity component along vehicle forward direction (hills & highway bridges!)
        val groundHFront = sampleSupportHeight(v.position.x + fwdX * cat.wheelFrontZ, v.position.z + fwdZ * cat.wheelFrontZ, v.position.y, cat)
        val groundHRear = sampleSupportHeight(v.position.x + fwdX * cat.wheelRearZ, v.position.z + fwdZ * cat.wheelRearZ, v.position.y, cat)
        val wheelbase = (cat.wheelFrontZ - cat.wheelRearZ).coerceAtLeast(1.0f)
        val slopeSin = ((groundHFront - groundHRear) / wheelbase).coerceIn(-0.42f, 0.42f)

        val slopeGravity: Float
        val aeroDrag: Float
        val rollRes: Float
        if (isMotorcycle) {
            slopeGravity = -moto.gravityMps2 * slopeSin
            aeroDrag = -(0.5f * moto.airDensityKgPerM3 * moto.aeroDragAreaCdA * vFwd * abs(vFwd)) / moto.totalMassKg
            rollRes = if (abs(vFwd) > 0.05f) {
                -sign(vFwd) * (moto.rollingResistanceCoeff * moto.gravityMps2 * surfaceRollingMult)
            } else 0f
        } else {
            // Gravity pulls backward when climbing uphill, accelerates gently downhill
            slopeGravity = -GRAVITY * slopeSin * 0.62f
            // Aerodynamic drag + rolling resistance
            aeroDrag = -(cat.dragCoeff * 0.0014f * vFwd * abs(vFwd)) * (1400f / cat.massKg).coerceIn(0.6f, 2.2f)
            rollRes = if (abs(vFwd) > 0.05f) -sign(vFwd) * (cat.rollingResistance * GRAVITY * surfaceRollingMult) else 0f
        }

        val netLongAccel = driveAccel + slopeGravity + aeroDrag + rollRes
        val prevVFwd = vFwd
        vFwd += netLongAccel * dt

        // Clean zero-crossing snap when braking to a stop (no jittery creep)
        if ((brakingNow || handbrake) && prevVFwd * vFwd <= 0f && throttle < 0.05f && !reversingNow) {
            vFwd = 0f
        }
        if (abs(vFwd) < 0.06f && throttle < 0.05f && brake < 0.05f && abs(slopeSin) < 0.06f) {
            vFwd = 0f
        }
        vFwd = if (isMotorcycle) {
            vFwd.coerceIn(-maxRevMps * 1.02f, maxFwdMps * 1.015f)
        } else {
            vFwd.coerceIn(-maxRevMps * 1.05f, maxFwdMps * 1.08f)
        }

        // Low-pass filter longitudinal acceleration so throttle taps / gear shifts never jerk chassis pitch
        val rawPitchAccel = if (abs(vFwd) < 0.08f && throttle < 0.05f && brake < 0.05f) {
            0f
        } else {
            netLongAccel.coerceIn(-16f, 16f)
        }
        v.filteredLongAccelMps2 = MathUtil.damp(v.filteredLongAccelMps2, rawPitchAccel, stability.longAccelFilterRatePerSec, dt)

        // 5. Lateral tire grip, Ackermann turning kinematics, and bounded yaw stability across all 8 categories
        val steerRad = v.steerAngleDeg * MathUtil.DEG_TO_RAD
        val ackermannYawRateRad = if (abs(vFwd) > 0.15f) {
            (vFwd / wheelbase) * kotlin.math.tan(steerRad.toDouble()).toFloat()
        } else 0f
        val yawDampBoost = if (v.postCollisionStabilizeTimerSec > 0f || abs(vFwd) < 0.25f) {
            collisionStability.postCollisionYawDampingBoost
        } else {
            1.0f
        }

        val skidding: Boolean
        if (isMotorcycle) {
            val rawYawDeg = ackermannYawRateRad * MathUtil.RAD_TO_DEG * (if (handbrake) 1.08f else 1.0f)
            val maxYawDeg = moto.maxYawRateDegAtSpeed(vFwd, baseSurfaceGrip)
            val clampedYawDeg = rawYawDeg.coerceIn(-maxYawDeg, maxYawDeg)
            v.yawRateDegPerSec = MathUtil.damp(v.yawRateDegPerSec, clampedYawDeg, moto.yawRateDamping * yawDampBoost, dt)
            if (abs(cleanSteer) < 0.02f && abs(vFwd) < 0.20f && abs(v.yawRateDegPerSec) < 0.25f) {
                v.yawRateDegPerSec = 0f
            }
            v.yawDeg = MathUtil.normalizeAngleDeg(v.yawDeg + v.yawRateDegPerSec * dt)

            val gripFactor = moto.lateralGripAsphalt * baseSurfaceGrip * (if (handbrake) moto.handbrakeLateralGripRatio else 1.0f)
            if (abs(vFwd) > 4.5f && abs(v.steerAngleDeg) > 0.8f) {
                val slipScale = if (handbrake) moto.handbrakeLateralSlipFactor else moto.lateralSlipInjectionFactor
                vLat += (vFwd * steerRad * slipScale) * dt * 6f
            }
            vLat = MathUtil.damp(vLat, 0f, gripFactor * moto.lateralFrictionScale, dt)
            if (abs(vLat) < 0.03f) vLat = 0f

            skidding = (handbrake && abs(vFwd) > 6.5f) ||
                (brakingNow && abs(vFwd) > 13.5f && v.smoothedBrake > 0.8f && baseSurfaceGrip < 0.9f) ||
                (abs(vLat) > 2.8f && abs(vFwd) > 6f)
        } else {
            val gripFactor = cat.lateralGrip * baseSurfaceGrip * (if (handbrake) 0.34f else 1.0f)
            val rawYawDeg = ackermannYawRateRad * MathUtil.RAD_TO_DEG * (if (handbrake) 1.24f else 1.0f)
            val maxYawDeg = stability.maxYawRateDegAtSpeed(vFwd, baseSurfaceGrip) * (if (handbrake) 1.18f else 1.0f)
            val clampedYawDeg = rawYawDeg.coerceIn(-maxYawDeg, maxYawDeg)
            v.yawRateDegPerSec = MathUtil.damp(v.yawRateDegPerSec, clampedYawDeg, stability.yawRateDamping * yawDampBoost, dt)
            if (abs(cleanSteer) < 0.02f && abs(vFwd) < 0.20f && abs(v.yawRateDegPerSec) < 0.25f) {
                v.yawRateDegPerSec = 0f
            }
            v.yawDeg = MathUtil.normalizeAngleDeg(v.yawDeg + v.yawRateDegPerSec * dt)

            // Inject mild lateral slip when cornering hard or pulling handbrake, then damp via tire lateral friction
            if (abs(vFwd) > 4.0f && abs(v.steerAngleDeg) > 4f) {
                vLat += (vFwd * steerRad * (if (handbrake) 0.38f else 0.09f)) * dt * 6f
            }
            val latFrictionDecel = (gripFactor * 15.0f)
            vLat = MathUtil.damp(vLat, 0f, latFrictionDecel, dt)
            if (abs(vLat) < 0.03f) vLat = 0f

            // Detect skidding (hard braking at speed OR handbrake slide OR high lateral drift)
            skidding = (handbrake && abs(vFwd) > 6.5f) ||
                (brakingNow && abs(vFwd) > 13.5f && brake > 0.7f) ||
                (abs(vLat) > 3.2f && abs(vFwd) > 6f)
        }
        v.isSkidding = skidding

        // 6. Recompose world-space XZ velocity & integrate position with collision checks
        val nSin = MathUtil.sinDeg(v.yawDeg)
        val nCos = MathUtil.cosDeg(v.yawDeg)
        val envSpec = environmentCollisionSolver.spec
        var worldVx = nSin * vFwd + nCos * vLat
        var worldVz = nCos * vFwd - nSin * vLat

        var nextX = v.position.x + worldVx * dt
        var nextZ = v.position.z + worldVz * dt
        var impactSpeed = 0f
        var staticDamageSpeed = 0f

        // World perimeter clamping with inelastic normal response (zero rubbery rebound)
        val boundMargin = max(cat.halfWidth, cat.halfLength) + 0.5f
        val minB = -worldHalfExtent + boundMargin
        val maxB = worldHalfExtent - boundMargin
        if (nextX < minB || nextX > maxB) {
            val approach = abs(worldVx)
            val rest = envSpec.restitutionForNormalSpeed(approach, cat)
            val pushSign = if (nextX < minB) 1f else -1f
            nextX = nextX.coerceIn(minB, maxB)
            if (worldVx * pushSign < 0f) {
                worldVx = pushSign * approach * rest
                worldVz *= (1f - envSpec.wallSlideFriction * 0.5f).coerceIn(0.6f, 1f)
                impactSpeed = max(impactSpeed, approach)
                staticDamageSpeed = max(staticDamageSpeed, envSpec.effectiveDamageSpeed(approach, sqrt(approach * approach + worldVz * worldVz)))
            }
        }
        if (nextZ < minB || nextZ > maxB) {
            val approach = abs(worldVz)
            val rest = envSpec.restitutionForNormalSpeed(approach, cat)
            val pushSign = if (nextZ < minB) 1f else -1f
            nextZ = nextZ.coerceIn(minB, maxB)
            if (worldVz * pushSign < 0f) {
                worldVz = pushSign * approach * rest
                worldVx *= (1f - envSpec.wallSlideFriction * 0.5f).coerceIn(0.6f, 1f)
                impactSpeed = max(impactSpeed, approach)
                staticDamageSpeed = max(staticDamageSpeed, envSpec.effectiveDamageSpeed(approach, sqrt(worldVx * worldVx + approach * approach)))
            }
        }

        // Prevent driving into deep ocean / unfinished underwater regions (bridges & pier remain drivable!)
        val probeGroundY = sampleSupportHeight(nextX, nextZ, v.position.y, cat)
        if (terrain.isDeepWaterBlocked(nextX, nextZ, probeGroundY)) {
            impactSpeed = max(impactSpeed, abs(vFwd) * 0.45f)
            nextX = v.position.x
            nextZ = v.position.z
            worldVx *= envSpec.deepWaterStopDamping
            worldVz *= envSpec.deepWaterStopDamping
        }

        // Exact 2D SAT OBB-vs-AABB solid world collision solver (buildings, walls, trees, poles, benches, bins, hydrants, bridge rails)
        val hitStaticWorld = environmentCollisionSolver.resolveVehicleVsWorld(
            vehicleId = v.id,
            category = cat,
            candidateX = nextX,
            vehicleY = v.position.y,
            candidateZ = nextZ,
            yawDeg = v.yawDeg,
            velX = worldVx,
            velZ = worldVz,
            spatialGrid = spatialGrid,
            minBound = minB,
            maxBound = maxB,
            out = staticEnvRes
        )
        if (hitStaticWorld) {
            nextX = staticEnvRes.positionX
            nextZ = staticEnvRes.positionZ
            worldVx = staticEnvRes.velocityX
            worldVz = staticEnvRes.velocityZ
            if (staticEnvRes.normalImpactSpeedMps > impactSpeed) {
                impactSpeed = staticEnvRes.normalImpactSpeedMps
            }
            if (staticEnvRes.effectiveDamageSpeedMps > staticDamageSpeed) {
                staticDamageSpeed = staticEnvRes.effectiveDamageSpeedMps
            }
            if (abs(staticEnvRes.yawRateDeltaDegPerSec) > 0.01f) {
                val maxYawCap = if (isMotorcycle) moto.maxYawRateDegAtSpeed(vFwd, baseSurfaceGrip) else stability.maxYawRateDegAtSpeed(vFwd, baseSurfaceGrip)
                v.yawRateDegPerSec = (v.yawRateDegPerSec + staticEnvRes.yawRateDeltaDegPerSec)
                    .coerceIn(-maxYawCap, maxYawCap)
            }
            if (staticEnvRes.normalImpactSpeedMps > 1.2f) {
                v.postCollisionStabilizeTimerSec = max(
                    v.postCollisionStabilizeTimerSec,
                    envSpec.postStaticCollisionStabilizeSec
                )
            }
        }
        // Re-project resolved world velocity back into local vehicle forward / lateral components
        vFwd = worldVx * nSin + worldVz * nCos
        vLat = worldVx * nCos - worldVz * nSin
        val staticImpactSpeed = impactSpeed

        // Vehicle-vs-Vehicle exact 2D SAT OBB collision & momentum/damage solver (Phase 3.3.4-R3)
        var vehicleImpactSpeed = 0f
        var vehicleDamageApplied = false
        var vehicleEngineJustFailed = false
        if (allVehicles.size > 1) {
            v.position = Vec3(nextX, v.position.y, nextZ)
            v.forwardSpeedMps = vFwd
            v.lateralSpeedMps = vLat
            v.velocity = Vec3(nSin * vFwd + nCos * vLat, v.velocity.y, nCos * vFwd - nSin * vLat)

            val maxIters = vehicleCollisionSolver.spec.maxPairwiseSolverIterations
            var anyVehiclePairHit = false
            for (iter in 0 until maxIters) {
                var resolvedAny = false
                for (i in allVehicles.indices) {
                    val other = allVehicles[i]
                    if (other === v) continue
                    val hit = vehicleCollisionSolver.resolvePair(
                        a = v,
                        b = other,
                        worldMinBound = -worldHalfExtent,
                        worldMaxBound = worldHalfExtent,
                        applyDamage = true,
                        out = vehicleCollisionRes
                    )
                    if (hit) {
                        resolvedAny = true
                        anyVehiclePairHit = true
                        if (vehicleCollisionRes.normalClosingSpeedMps > vehicleImpactSpeed) {
                            vehicleImpactSpeed = vehicleCollisionRes.normalClosingSpeedMps
                        }
                        if (vehicleCollisionRes.damageToA > 0f) vehicleDamageApplied = true
                        if (vehicleCollisionRes.engineFailedA) vehicleEngineJustFailed = true
                    }
                }
                if (!resolvedAny) break
            }

            // Guarantee another vehicle can never push this vehicle into a static building, wall, pole, or bin
            if (anyVehiclePairHit) {
                environmentCollisionSolver.reclampVehicleVsWorldPositional(v, spatialGrid, minB, maxB)
            }

            nextX = v.position.x
            nextZ = v.position.z
            vFwd = v.forwardSpeedMps
            vLat = v.lateralSpeedMps
            if (vehicleImpactSpeed > impactSpeed) {
                impactSpeed = vehicleImpactSpeed
            }
        }

        // 7. 4-Corner Raycast Suspension, Ground Height, Chassis Pitch/Roll & 2-Wheel Leaning
        val cornerOffsets = if (cat.isTwoWheeler) {
            arrayOf(
                0f to cat.wheelFrontZ,
                0f to cat.wheelFrontZ,
                0f to cat.wheelRearZ,
                0f to cat.wheelRearZ
            )
        } else {
            arrayOf(
                cat.wheelTrackHalf to cat.wheelFrontZ,   // FL (+X, +Z)
                -cat.wheelTrackHalf to cat.wheelFrontZ,  // FR (-X, +Z)
                cat.wheelTrackHalf to cat.wheelRearZ,    // RL (+X, -Z)
                -cat.wheelTrackHalf to cat.wheelRearZ    // RR (-X, -Z)
            )
        }

        var sumGroundY = 0f
        val cornerY = FloatArray(4)
        for (c in 0 until 4) {
            val lx = cornerOffsets[c].first
            val lz = cornerOffsets[c].second
            val wx = nextX + nSin * lz + nCos * lx
            val wz = nextZ + nCos * lz - nSin * lx
            val gy = sampleSupportHeight(wx, wz, v.position.y, cat)
            cornerY[c] = gy
            sumGroundY += gy
        }
        val avgGroundY = sumGroundY * 0.25f

        // Vertical gravity + critically-damped ground-following suspension (zero hop, sinking, or 30/45/60 FPS bounce)
        val wasGrounded = v.groundedWheels > 0
        val prevY = v.position.y
        var vy = v.velocity.y - GRAVITY * dt
        var nextY = prevY + vy * dt
        var groundedCount = 0
        val adhesionMargin = if (wasGrounded && vy <= 0.6f) stability.groundedAdhesionMarginMeters else 0.06f
        if (nextY <= avgGroundY + adhesionMargin) {
            val verticalImpactComp = ((avgGroundY - prevY).coerceIn(-0.08f, 0.10f)) * 0.55f
            if (vy < 0f) vy = 0f
            nextY = if (nextY < avgGroundY) {
                avgGroundY
            } else {
                MathUtil.damp(nextY, avgGroundY, stability.groundFollowRatePerSec, dt)
            }
            groundedCount = if (cat.isTwoWheeler) 2 else 4
            for (c in 0 until 4) {
                val localDelta = (cornerY[c] - avgGroundY).coerceIn(-cat.suspensionRest * 0.50f, cat.suspensionRest * 0.50f)
                val targetComp = (verticalImpactComp + localDelta * 0.55f)
                    .coerceIn(-cat.suspensionRest * 0.35f, cat.suspensionRest * stability.maxWheelCompressionVisualRatio)
                v.wheelCompression[c] = MathUtil.damp(v.wheelCompression[c], targetComp, stability.wheelCompressionDamping, dt)
            }
        } else {
            for (c in 0 until 4) {
                v.wheelCompression[c] = MathUtil.damp(v.wheelCompression[c], -cat.suspensionRest * 0.35f, 8.5f, dt)
            }
        }
        // Strict anti-sinking guarantee: never sink below sampled terrain/bridge support
        if (nextY < avgGroundY - envSpec.maxWheelGroundPenetrationMeters) {
            nextY = avgGroundY
            if (vy < 0f) vy = 0f
        }
        v.groundedWheels = groundedCount

        // Sanitized corner heights (clamp single-wheel curb step spikes before computing chassis pitch/roll)
        val maxCornerDelta = envSpec.maxCornerHeightDeltaMeters
        val safeCornerY = FloatArray(4) { idx ->
            avgGroundY + (cornerY[idx] - avgGroundY).coerceIn(-maxCornerDelta, maxCornerDelta)
        }

        // Terrain pitch + low-pass filtered acceleration squat / braking nose-dive weight transfer
        val frontAvgY = (safeCornerY[0] + safeCornerY[1]) * 0.5f
        val rearAvgY = (safeCornerY[2] + safeCornerY[3]) * 0.5f
        val terrainPitchDeg = -Math.toDegrees(atan2((frontAvgY - rearAvgY).toDouble(), wheelbase.toDouble())).toFloat()
            .coerceIn(-stability.maxPitchAngleDeg, stability.maxPitchAngleDeg)
        val weightTransferPitch = if (isMotorcycle) {
            (-v.filteredLongAccelMps2 * moto.pitchAccelGain).coerceIn(-moto.maxPitchAccelDeg, moto.maxPitchBrakeDeg)
        } else {
            (-v.filteredLongAccelMps2 * (if (cat.isTwoWheeler) 0.36f else 0.28f))
                .coerceIn(-stability.maxWeightTransferPitchDeg, stability.maxWeightTransferPitchDeg)
        }
        val targetPitchDeg = (terrainPitchDeg + weightTransferPitch)
            .coerceIn(-stability.maxPitchAngleDeg, stability.maxPitchAngleDeg)
        v.pitchDeg = stability.stepRateLimitedAngle(
            currentDeg = v.pitchDeg,
            targetDeg = targetPitchDeg,
            dampingRatePerSec = stability.pitchDampingRatePerSec,
            maxRateDegPerSec = stability.maxPitchRateDegPerSec,
            minAngleDeg = -stability.maxPitchAngleDeg,
            maxAngleDeg = stability.maxPitchAngleDeg,
            dt = dt
        )

        val yawRateRad = v.yawRateDegPerSec * MathUtil.DEG_TO_RAD
        val lateralAccelMps2 = vFwd * yawRateRad

        if (isMotorcycle) {
            // Physical centripetal lean target + critically-damped 2nd-order balance solver
            val targetLean = moto.targetLeanAngleDeg(vFwd, v.yawRateDegPerSec, baseSurfaceGrip)
            val (nextLean, nextLeanRate) = moto.stepLeanBalance(v.leanDeg, v.leanRateDegPerSec, targetLean, dt)
            v.leanDeg = nextLean
            v.leanRateDegPerSec = nextLeanRate
            v.rollDeg = v.leanDeg
        } else if (cat.isTwoWheeler) {
            // Bicycle physical centripetal inward lean (left turn +yaw -> negative leanDeg, upright at rest)
            val speedBlend = ((abs(vFwd) - 0.5f) / 2.6f).coerceIn(0f, 1f)
            val eqLeanDeg = -Math.toDegrees(kotlin.math.atan((lateralAccelMps2 / 9.81f).toDouble())).toFloat()
            val targetLean = (eqLeanDeg * speedBlend).coerceIn(-stability.maxRollAngleDeg, stability.maxRollAngleDeg)
            v.leanDeg = stability.stepRateLimitedAngle(
                currentDeg = v.leanDeg,
                targetDeg = targetLean,
                dampingRatePerSec = stability.rollDampingRatePerSec,
                maxRateDegPerSec = stability.maxRollRateDegPerSec,
                minAngleDeg = -stability.maxRollAngleDeg,
                maxAngleDeg = stability.maxRollAngleDeg,
                dt = dt
            )
            v.rollDeg = v.leanDeg
        } else {
            // 4-wheel terrain cross-slope roll + physical centripetal cornering body roll (outward lean)
            val leftAvgY = (safeCornerY[0] + safeCornerY[2]) * 0.5f
            val rightAvgY = (safeCornerY[1] + safeCornerY[3]) * 0.5f
            val trackW = (cat.wheelTrackHalf * 2f).coerceAtLeast(1.2f)
            val terrainRollDeg = Math.toDegrees(atan2((leftAvgY - rightAvgY).toDouble(), trackW.toDouble())).toFloat()
                .coerceIn(-stability.maxRollAngleDeg * 0.85f, stability.maxRollAngleDeg * 0.85f)
            val cornerRoll = (lateralAccelMps2 * stability.cornerRollLatAccelGain)
                .coerceIn(-stability.maxCornerRollDeg, stability.maxCornerRollDeg)
            val targetRollDeg = (terrainRollDeg + cornerRoll)
                .coerceIn(-stability.maxRollAngleDeg, stability.maxRollAngleDeg)
            v.rollDeg = stability.stepRateLimitedAngle(
                currentDeg = v.rollDeg,
                targetDeg = targetRollDeg,
                dampingRatePerSec = stability.rollDampingRatePerSec,
                maxRateDegPerSec = stability.maxRollRateDegPerSec,
                minAngleDeg = -stability.maxRollAngleDeg,
                maxAngleDeg = stability.maxRollAngleDeg,
                dt = dt
            )
            v.leanDeg = 0f
        }

        // 8. Automatic gear shifts, RPM, wheel spin, bicycle pedals, and light states
        val speedKmh = abs(vFwd) * 3.6f
        if (cat.hasEngine && !manualTransmission) {
            if (vFwd < -0.5f) {
                v.currentGear = -1
            } else if (speedKmh < 1.0f && throttle < 0.05f && brake < 0.05f) {
                v.currentGear = 1
            } else if (isMotorcycle) {
                v.currentGear = moto.selectAutoGear(speedKmh, tier.speedMultiplier)
            } else {
                var targetGear = 1
                for (g in 1..5) {
                    if (speedKmh > GEAR_SPEED_THRESHOLDS_KMH[g] * (cat.maxSpeedKmh / 195f)) {
                        targetGear = g + 1
                    }
                }
                v.currentGear = targetGear.coerceIn(1, 6)
            }
        }
        val gearChanged = v.currentGear != prevGear

        if (cat.hasEngine) {
            if (!v.engineRunning || v.engineState != VehicleEngineState.RUNNING || tier == VehicleDamageTier.ENGINE_DISABLED) {
                v.engineRpm = MathUtil.damp(v.engineRpm, 0f, 8f, dt)
                if (v.engineRpm < 12f) v.engineRpm = 0f
            } else if (isMotorcycle) {
                val g = abs(v.currentGear).coerceIn(1, 6)
                val bandMin = moto.gearSpeedThresholdsKmh[g - 1] * tier.speedMultiplier
                val bandMax = (moto.gearSpeedThresholdsKmh[g] * tier.speedMultiplier).coerceAtLeast(bandMin + 16f)
                val bandFrac = ((speedKmh - bandMin) / (bandMax - bandMin)).coerceIn(0f, 1f)
                val targetRpm = (moto.idleRpm + bandFrac * 5350f + v.smoothedThrottle * 950f).coerceIn(950f, moto.redlineRpm)
                if (v.engineRpm < 850f) v.engineRpm = moto.idleRpm
                v.engineRpm = MathUtil.damp(v.engineRpm, targetRpm, 8.5f, dt)
            } else {
                val g = abs(v.currentGear).coerceIn(1, 6)
                val bandMin = GEAR_SPEED_THRESHOLDS_KMH[g - 1] * (cat.maxSpeedKmh / 195f)
                val bandMax = (GEAR_SPEED_THRESHOLDS_KMH[g] * (cat.maxSpeedKmh / 195f)).coerceAtLeast(bandMin + 18f)
                val bandFrac = ((speedKmh - bandMin) / (bandMax - bandMin)).coerceIn(0f, 1f)
                val rpmSpan = (healthProfile.redlineRpm - healthProfile.idleRpm - 800f).coerceAtLeast(2200f)
                val targetRpm = (healthProfile.idleRpm + bandFrac * rpmSpan + throttle * 850f)
                    .coerceIn(healthProfile.idleRpm * 0.92f, healthProfile.redlineRpm)
                if (v.engineRpm < healthProfile.idleRpm * 0.85f) v.engineRpm = healthProfile.idleRpm
                v.engineRpm = MathUtil.damp(v.engineRpm, targetRpm, 9f, dt)
            }
        } else {
            // Bicycle cadence RPM
            v.engineRpm = if (throttle > 0.05f || abs(vFwd) > 0.5f) (35f + speedKmh * 2.8f).coerceIn(0f, 115f) else 0f
        }

        // Synchronized wheel rotation from real linear travel distance (cleanly wrapped in [0, 360))
        val wheelCircumference = (2.0 * Math.PI * cat.wheelRadius).toFloat().coerceAtLeast(0.5f)
        val rawWheelSpin = (v.wheelSpinDeg + (vFwd * dt / wheelCircumference) * 360f) % 360f
        v.wheelSpinDeg = if (rawWheelSpin < 0f) rawWheelSpin + 360f else rawWheelSpin
        if (cat.driveType == VehicleDriveType.BICYCLE && (throttle > 0.05f || abs(vFwd) > 0.3f)) {
            val rawPedal = (v.pedalSpinDeg + (vFwd * dt * 135f + throttle * 210f * dt)) % 360f
            v.pedalSpinDeg = if (rawPedal < 0f) rawPedal + 360f else rawPedal
        }

        // Update dynamic vehicle lights (preserve explicit AI turn indicators for NPC-controlled traffic)
        v.brakeLightsOn = brakingNow || handbrake || (v.headlightsOn && v.engineRunning)
        v.reverseLightsOn = v.currentGear < 0 || reversingNow
        if (v.occupancyState != VehicleOccupancyState.NPC_CONTROLLED) {
            val leftTurnSignal = if (isMotorcycle) (v.steerAngleDeg > 10f || v.leanDeg < -10f) else (v.steerAngleDeg > 11f)
            val rightTurnSignal = if (isMotorcycle) (v.steerAngleDeg < -10f || v.leanDeg > 10f) else (v.steerAngleDeg < -11f)
            v.leftIndicatorOn = v.hazardsOn || (v.isOccupiedByPlayer && leftTurnSignal)
            v.rightIndicatorOn = v.hazardsOn || (v.isOccupiedByPlayer && rightTurnSignal)
        } else if (v.hazardsOn) {
            v.leftIndicatorOn = true
            v.rightIndicatorOn = true
        }

        // Commit updated kinematics
        v.position = Vec3(nextX, nextY, nextZ)
        v.forwardSpeedMps = vFwd
        v.lateralSpeedMps = vLat
        v.velocity = Vec3(nSin * vFwd + nCos * vLat, vy, nCos * vFwd - nSin * vLat)

        return VehiclePhysicsStepResult(
            impactSpeedMps = impactSpeed,
            gearChanged = gearChanged,
            surfaceType = surface,
            skidding = skidding,
            staticImpactSpeedMps = staticImpactSpeed,
            staticDamageSpeedMps = staticDamageSpeed,
            vehicleImpactSpeedMps = vehicleImpactSpeed,
            vehicleDamageApplied = vehicleDamageApplied,
            vehicleEngineJustFailed = vehicleEngineJustFailed
        )
    }

    private fun gearTorqueMultiplier(gear: Int, cat: VehicleCategory): Float {
        if (!cat.hasEngine) return 1.0f
        return when (gear) {
            1 -> 1.38f
            2 -> 1.15f
            3 -> 0.96f
            4 -> 0.82f
            5 -> 0.72f
            6 -> 0.64f
            else -> 1.0f
        }
    }

    fun sampleSupportHeight(x: Float, z: Float, currentY: Float): Float =
        sampleSupportHeight(x, z, currentY, null)

    fun sampleSupportHeight(x: Float, z: Float, currentY: Float, category: VehicleCategory?): Float {
        val envSpec = environmentCollisionSolver.spec
        val curbLimit = if (category != null) {
            envSpec.profileFor(category).curbClimbMaxMeters
        } else {
            envSpec.curbMaxStepUpMeters
        }
        var best = terrain.sampleGroundHeight(x, z, currentY, maxStepUp = envSpec.bridgeRampMaxStepUpMeters)
        val walkables = spatialGrid.queryWalkableAt(x, z)
        for (i in walkables.indices) {
            val w = walkables[i]
            if (x in w.minX..w.maxX && z in w.minZ..w.maxZ) {
                // Allow smooth curb & boardwalk climb (<= curbLimit) and continuous pier/deck follow without snapping onto tall stairs/docks
                val maxAllowedY = if (currentY >= w.maxY - 0.12f) {
                    w.maxY + envSpec.bridgeDeckFollowMarginMeters
                } else {
                    currentY + curbLimit
                }
                if (w.maxY <= maxAllowedY && w.maxY > best) {
                    best = w.maxY
                }
            }
        }
        return best
    }
}
