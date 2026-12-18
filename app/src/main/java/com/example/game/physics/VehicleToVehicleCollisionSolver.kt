package com.example.game.physics

import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleDamageSystem
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleOccupancyState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Geometric classification of a vehicle-to-vehicle impact based on chassis headings
 * and separating normal alignment.
 */
enum class VehicleImpactDirection(val damageMultiplier: Float) {
    HEAD_ON(1.25f),
    T_BONE(1.15f),
    REAR_END(1.00f),
    OBLIQUE(0.90f),
    SIDESWIPE(0.55f)
}

/**
 * Per-category vehicle impact profile synchronized 1:1 with
 * `app/src/main/assets/specs/vehicle_impact_specs.json` and `VEHICLE_IMPACT_SPEC.md`.
 */
data class VehicleImpactCategoryProfile(
    val id: String,
    val massKg: Float,
    val halfWidth: Float,
    val halfLength: Float,
    val height: Float,
    val centerZ: Float,
    val structuralToughness: Float,
    val maxSpeedKmh: Float
)

/**
 * Engine-independent vehicle-to-vehicle collision and impact specification (Phase 3.3.4-R3).
 *
 * All constants mirror `app/src/main/assets/specs/vehicle_impact_specs.json` 1:1 for
 * cross-platform parity across Android, Linux (Godot 4), and Windows (Godot 4).
 */
data class VehicleImpactSpec(
    val schemaVersion: Int = 1,
    val specId: String = "vehicle_to_vehicle_impact_v1",
    val maxDisplacementPerSubStepMeters: Float = 0.30f,
    val maxSubStepsPerFrame: Int = 10,
    val positionalSlopMeters: Float = 0.005f,
    val positionalCorrectionPercent: Float = 1.00f,
    val separationSafetyPaddingMeters: Float = 0.012f,
    val verticalOverlapMarginMeters: Float = 0.15f,
    val maxPairwiseSolverIterations: Int = 3,
    val lowSpeedThresholdMps: Float = 3.0f,
    val midSpeedThresholdMps: Float = 12.0f,
    val highSpeedThresholdMps: Float = 24.0f,
    val lowSpeedRestitution: Float = 0.04f,
    val midSpeedRestitution: Float = 0.14f,
    val highSpeedRestitution: Float = 0.18f,
    val tangentialFrictionCoeff: Float = 0.28f,
    val parkedHandbrakeEffectiveMassMult: Float = 1.35f,
    val parkedWakeSpeedThresholdMps: Float = 0.85f,
    val maxImpulseDeltaVMps: Float = 28.0f,
    val maxPostImpactSpeedFloorMps: Float = 45.0f,
    val angularYawImpulseScale: Float = 0.55f,
    val maxCollisionYawRateDegPerSec: Float = 85.0f,
    val trafficIncidentSpeedThresholdMps: Float = 3.2f,
    val minDamageClosingSpeedMps: Float = 3.0f,
    val damagePerMps: Float = 2.35f,
    val minAppliedDamage: Float = 1.2f,
    val maxSingleImpactDamage: Float = 42.0f,
    val massDamageExponent: Float = 0.65f,
    val minMassRatioFactor: Float = 0.40f,
    val maxMassRatioFactor: Float = 1.85f
) {
    /**
     * Speed-adaptive inelastic restitution: near-zero bounce on low-speed parking bumps,
     * strictly capped at [highSpeedRestitution] (0.18) on highway impacts to prevent rubbery bouncing.
     */
    fun restitutionForClosingSpeed(closingSpeedMps: Float): Float {
        val v = closingSpeedMps.coerceAtLeast(0f)
        return when {
            v <= lowSpeedThresholdMps -> lowSpeedRestitution
            v <= midSpeedThresholdMps -> {
                val t = (v - lowSpeedThresholdMps) / (midSpeedThresholdMps - lowSpeedThresholdMps)
                MathUtil.lerp(lowSpeedRestitution, midSpeedRestitution, t)
            }
            v <= highSpeedThresholdMps -> {
                val t = (v - midSpeedThresholdMps) / (highSpeedThresholdMps - midSpeedThresholdMps)
                MathUtil.lerp(midSpeedRestitution, highSpeedRestitution, t)
            }
            else -> highSpeedRestitution
        }
    }

    /**
     * Computes anti-tunneling sub-step count so even a 210 km/h vehicle at 20 FPS never
     * advances more than [maxDisplacementPerSubStepMeters] (0.30 m) per sub-step.
     */
    fun computeSubSteps(speedMps: Float, dt: Float): Int {
        val timeSteps = if (dt > 0.022f) 2 else 1
        val travel = abs(speedMps) * dt
        val distSteps = if (travel > maxDisplacementPerSubStepMeters) {
            ceil((travel / maxDisplacementPerSubStepMeters).toDouble()).toInt()
        } else {
            1
        }
        return max(timeSteps, distSteps).coerceIn(1, maxSubStepsPerFrame)
    }

    /**
     * Computes directional, mass-ratio, and structural-toughness-weighted collision damage.
     */
    fun computeVehicleCollisionDamage(
        selfCategory: VehicleCategory,
        otherMassKg: Float,
        normalClosingSpeedMps: Float,
        direction: VehicleImpactDirection
    ): Float {
        val closing = abs(normalClosingSpeedMps)
        if (closing < minDamageClosingSpeedMps) return 0f
        val selfMass = selfCategory.massKg.coerceAtLeast(50f)
        val oppMass = otherMassKg.coerceAtLeast(50f)
        val rawMassRatio = (2f * oppMass) / (selfMass + oppMass)
        val massRatioFactor = rawMassRatio.toDouble()
            .pow(massDamageExponent.toDouble())
            .toFloat()
            .coerceIn(minMassRatioFactor, maxMassRatioFactor)
        val toughness = profileFor(selfCategory).structuralToughness.coerceAtLeast(0.5f)
        val raw = (closing - minDamageClosingSpeedMps) *
            damagePerMps *
            direction.damageMultiplier *
            massRatioFactor /
            toughness
        return raw.coerceIn(minAppliedDamage, maxSingleImpactDamage)
    }

    companion object {
        val DEFAULT = VehicleImpactSpec()

        private val categoryProfiles: Map<VehicleCategory, VehicleImpactCategoryProfile> = mapOf(
            VehicleCategory.SPORTS_CAR to buildCategoryProfile(VehicleCategory.SPORTS_CAR, 0.94f),
            VehicleCategory.LUXURY_SEDAN to buildCategoryProfile(VehicleCategory.LUXURY_SEDAN, 1.02f),
            VehicleCategory.COMPACT_HATCHBACK to buildCategoryProfile(VehicleCategory.COMPACT_HATCHBACK, 0.92f),
            VehicleCategory.SUV to buildCategoryProfile(VehicleCategory.SUV, 1.14f),
            VehicleCategory.PICKUP_TRUCK to buildCategoryProfile(VehicleCategory.PICKUP_TRUCK, 1.20f),
            VehicleCategory.DELIVERY_VAN to buildCategoryProfile(VehicleCategory.DELIVERY_VAN, 1.22f),
            VehicleCategory.MOTORCYCLE to buildCategoryProfile(VehicleCategory.MOTORCYCLE, 0.78f),
            VehicleCategory.BICYCLE to buildCategoryProfile(VehicleCategory.BICYCLE, 0.72f)
        )

        private fun buildCategoryProfile(
            category: VehicleCategory,
            toughness: Float
        ): VehicleImpactCategoryProfile {
            val col = VehicleCollisionSpecs.forCategory(category)
            return VehicleImpactCategoryProfile(
                id = category.id,
                massKg = category.massKg,
                halfWidth = col.halfWidth,
                halfLength = col.halfLength,
                height = col.height,
                centerZ = col.centerZ,
                structuralToughness = toughness,
                maxSpeedKmh = category.maxSpeedKmh
            )
        }

        fun profileFor(category: VehicleCategory): VehicleImpactCategoryProfile =
            categoryProfiles.getValue(category)

        fun allProfiles(): Collection<VehicleImpactCategoryProfile> = categoryProfiles.values
    }
}

/**
 * Reusable zero-allocation contact manifold for 2D SAT OBB-vs-OBB overlap tests.
 * Normal `(normalX, normalZ)` always points from B toward A (the direction to push A out of B).
 */
class VehicleCollisionContact(
    var colliding: Boolean = false,
    var normalX: Float = 0f,
    var normalZ: Float = 1f,
    var penetration: Float = 0f,
    var contactX: Float = 0f,
    var contactZ: Float = 0f
) {
    fun reset() {
        colliding = false
        normalX = 0f
        normalZ = 1f
        penetration = 0f
        contactX = 0f
        contactZ = 0f
    }
}

/**
 * Reusable zero-allocation resolution summary for a single pairwise vehicle collision.
 */
class VehicleCollisionResolution(
    var collided: Boolean = false,
    var normalClosingSpeedMps: Float = 0f,
    var tangentialSpeedMps: Float = 0f,
    var direction: VehicleImpactDirection = VehicleImpactDirection.OBLIQUE,
    var damageToA: Float = 0f,
    var damageToB: Float = 0f,
    var engineFailedA: Boolean = false,
    var engineFailedB: Boolean = false
) {
    fun reset() {
        collided = false
        normalClosingSpeedMps = 0f
        tangentialSpeedMps = 0f
        direction = VehicleImpactDirection.OBLIQUE
        damageToA = 0f
        damageToB = 0f
        engineFailedA = false
        engineFailedB = false
    }
}

/**
 * Zero-allocation 2D Separating Axis Theorem (SAT) OBB-vs-OBB vehicle collision & impact solver
 * shared across player-controlled, parked world fleet, and autonomous traffic vehicles.
 */
class VehicleToVehicleCollisionSolver(
    val spec: VehicleImpactSpec = VehicleImpactSpec.DEFAULT,
    private val damageSystem: VehicleDamageSystem = VehicleDamageSystem()
) {
    private val obbA = OrientedBoxCollider()
    private val obbB = OrientedBoxCollider()
    private val contactScratch = VehicleCollisionContact()

    /**
     * Exact 2D SAT OBB-vs-OBB intersection test with broadphase circle rejection and
     * vertical bridge/overpass clearance guard.
     */
    fun testObbVsObb(
        a: OrientedBoxCollider,
        b: OrientedBoxCollider,
        out: VehicleCollisionContact = VehicleCollisionContact()
    ): Boolean {
        out.reset()

        // 1. Vertical overlap guard (supports overpasses and multi-level bridges)
        if (a.maxY + spec.verticalOverlapMarginMeters < b.minY ||
            b.maxY + spec.verticalOverlapMarginMeters < a.minY
        ) {
            return false
        }

        // 2. Broadphase bounding-circle rejection
        val dx = a.centerX - b.centerX
        val dz = a.centerZ - b.centerZ
        val rA = sqrt(a.halfWidth * a.halfWidth + a.halfLength * a.halfLength)
        val rB = sqrt(b.halfWidth * b.halfWidth + b.halfLength * b.halfLength)
        val maxR = rA + rB + 0.05f
        if (dx * dx + dz * dz > maxR * maxR) return false

        // Local unit axes in XZ plane: localX = (cosYaw, -sinYaw), localZ = (sinYaw, cosYaw)
        val axX = a.cosYaw
        val axZ = -a.sinYaw
        val azX = a.sinYaw
        val azZ = a.cosYaw

        val bxX = b.cosYaw
        val bxZ = -b.sinYaw
        val bzX = b.sinYaw
        val bzZ = b.cosYaw

        var minOverlap = Float.POSITIVE_INFINITY
        var bestNx = 0f
        var bestNz = 1f

        // Test all 4 separating axes (ax, az, bx, bz)
        for (axisIdx in 0 until 4) {
            val ux: Float
            val uz: Float
            when (axisIdx) {
                0 -> { ux = axX; uz = axZ }
                1 -> { ux = azX; uz = azZ }
                2 -> { ux = bxX; uz = bxZ }
                else -> { ux = bzX; uz = bzZ }
            }

            val projA = a.halfWidth * abs(axX * ux + axZ * uz) +
                a.halfLength * abs(azX * ux + azZ * uz)
            val projB = b.halfWidth * abs(bxX * ux + bxZ * uz) +
                b.halfLength * abs(bzX * ux + bzZ * uz)
            val centerDist = dx * ux + dz * uz
            val overlap = (projA + projB) - abs(centerDist)
            if (overlap <= 0f) {
                return false
            }
            if (overlap < minOverlap) {
                minOverlap = overlap
                // Orient normal from B toward A
                if (centerDist < 0f) {
                    bestNx = -ux
                    bestNz = -uz
                } else if (centerDist > 1e-6f) {
                    bestNx = ux
                    bestNz = uz
                } else {
                    // Coincident centers: deterministic fallback away from B's forward or +X
                    bestNx = ux
                    bestNz = uz
                }
            }
        }

        // Compute contact point via tangent overlap-interval midpoint (zero spurious torque on symmetric hits)
        val tx = -bestNz
        val tz = bestNx

        val centerAT = a.centerX * tx + a.centerZ * tz
        val extAT = a.halfWidth * abs(axX * tx + axZ * tz) + a.halfLength * abs(azX * tx + azZ * tz)
        val centerBT = b.centerX * tx + b.centerZ * tz
        val extBT = b.halfWidth * abs(bxX * tx + bxZ * tz) + b.halfLength * abs(bzX * tx + bzZ * tz)

        val overlapMinT = max(centerAT - extAT, centerBT - extBT)
        val overlapMaxT = min(centerAT + extAT, centerBT + extBT)
        val contactT = 0.5f * (overlapMinT + overlapMaxT)

        val centerAN = a.centerX * bestNx + a.centerZ * bestNz
        val extAN = a.halfWidth * abs(axX * bestNx + axZ * bestNz) + a.halfLength * abs(azX * bestNx + azZ * bestNz)
        val centerBN = b.centerX * bestNx + b.centerZ * bestNz
        val extBN = b.halfWidth * abs(bxX * bestNx + bxZ * bestNz) + b.halfLength * abs(bzX * bestNx + bzZ * bestNz)

        val faceAN = centerAN - extAN
        val faceBN = centerBN + extBN
        val contactN = 0.5f * (faceAN + faceBN)

        out.colliding = true
        out.normalX = bestNx
        out.normalZ = bestNz
        out.penetration = minOverlap
        out.contactX = contactN * bestNx + contactT * tx
        out.contactZ = contactN * bestNz + contactT * tz
        return true
    }

    /**
     * Convenience overlap check between two [VehicleInstance]s using canonical Phase 3.3.4-R1 OBBs.
     */
    fun measurePenetration(a: VehicleInstance, b: VehicleInstance): Float {
        VehicleCollisionSpecs.buildCollider(a, obbA)
        VehicleCollisionSpecs.buildCollider(b, obbB)
        return if (testObbVsObb(obbA, obbB, contactScratch)) contactScratch.penetration else 0f
    }

    /**
     * Classifies impact geometry into HEAD_ON, T_BONE, REAR_END, SIDESWIPE, or OBLIQUE.
     */
    fun classifyDirection(
        a: OrientedBoxCollider,
        b: OrientedBoxCollider,
        normalX: Float,
        normalZ: Float
    ): VehicleImpactDirection {
        val alignA = abs(a.sinYaw * normalX + a.cosYaw * normalZ)
        val alignB = abs(b.sinYaw * normalX + b.cosYaw * normalZ)
        val facingDot = a.sinYaw * b.sinYaw + a.cosYaw * b.cosYaw

        return when {
            alignA < 0.45f && alignB < 0.45f -> VehicleImpactDirection.SIDESWIPE
            (alignA >= 0.65f && alignB < 0.45f) || (alignB >= 0.65f && alignA < 0.45f) -> VehicleImpactDirection.T_BONE
            alignA >= 0.65f && alignB >= 0.65f -> {
                if (facingDot < -0.35f) VehicleImpactDirection.HEAD_ON else VehicleImpactDirection.REAR_END
            }
            else -> VehicleImpactDirection.OBLIQUE
        }
    }

    /**
     * Resolves a pairwise collision between vehicle [a] (evaluated at candidate pose [aPosX], [aPosZ]
     * with candidate world velocity [aVelX], [aVelZ]) and vehicle [b].
     *
     * Mutates [b] in-place (position, velocity, local forward/lateral speed, yawRate, wake state, damage)
     * and writes updated position/velocity for [a] directly onto [a] as well so callers stay in sync.
     */
    fun resolvePair(
        a: VehicleInstance,
        b: VehicleInstance,
        worldMinBound: Float,
        worldMaxBound: Float,
        applyDamage: Boolean = true,
        out: VehicleCollisionResolution = VehicleCollisionResolution()
    ): Boolean {
        out.reset()
        if (a === b) return false

        VehicleCollisionSpecs.buildCollider(a, obbA)
        VehicleCollisionSpecs.buildCollider(b, obbB)
        if (!testObbVsObb(obbA, obbB, contactScratch)) return false

        val nx = contactScratch.normalX
        val nz = contactScratch.normalZ
        val tx = -nz
        val tz = nx
        val pen = contactScratch.penetration

        // Effective mass (stationary handbrake-locked parked vehicles resist light nudges more firmly)
        val effMassA = computeEffectiveMass(a)
        val effMassB = computeEffectiveMass(b)
        val invMassA = 1f / effMassA
        val invMassB = 1f / effMassB
        val invMassSum = invMassA + invMassB

        // 1. Mass-weighted positional separation (guarantees zero residual overlap without explosive pop)
        val wA = invMassA / invMassSum
        val wB = invMassB / invMassSum
        val corrMag = if (pen > spec.positionalSlopMeters) {
            (pen - spec.positionalSlopMeters) * spec.positionalCorrectionPercent +
                spec.positionalSlopMeters +
                spec.separationSafetyPaddingMeters
        } else {
            pen + spec.separationSafetyPaddingMeters * 0.5f
        }

        val desiredMoveA = corrMag * wA
        val desiredMoveB = corrMag * wB

        val boundA = max(obbA.halfWidth, obbA.halfLength) + 0.5f
        val boundB = max(obbB.halfWidth, obbB.halfLength) + 0.5f
        val minA = worldMinBound + boundA
        val maxA = worldMaxBound - boundA
        val minB = worldMinBound + boundB
        val maxB = worldMaxBound - boundB

        val rawAx = a.position.x + nx * desiredMoveA
        val rawAz = a.position.z + nz * desiredMoveA
        val clampedAx = rawAx.coerceIn(minA, maxA)
        val clampedAz = rawAz.coerceIn(minA, maxA)
        val unappliedAx = rawAx - clampedAx
        val unappliedAz = rawAz - clampedAz

        val rawBx = b.position.x - nx * desiredMoveB - unappliedAx
        val rawBz = b.position.z - nz * desiredMoveB - unappliedAz
        val clampedBx = rawBx.coerceIn(minB, maxB)
        val clampedBz = rawBz.coerceIn(minB, maxB)
        val unappliedBx = rawBx - clampedBx
        val unappliedBz = rawBz - clampedBz

        val finalAx = (clampedAx - unappliedBx).coerceIn(minA, maxA)
        val finalAz = (clampedAz - unappliedBz).coerceIn(minA, maxA)

        a.position = Vec3(sanitize(finalAx, a.position.x), a.position.y, sanitize(finalAz, a.position.z))
        b.position = Vec3(sanitize(clampedBx, b.position.x), b.position.y, sanitize(clampedBz, b.position.z))

        // 2. Relative velocity & momentum-conserving inelastic impulse + tangential scraping friction
        val vRelX = a.velocity.x - b.velocity.x
        val vRelZ = a.velocity.z - b.velocity.z
        val vRelN = vRelX * nx + vRelZ * nz
        val vRelT = vRelX * tx + vRelZ * tz
        val closingSpeed = if (vRelN < 0f) -vRelN else 0f
        val direction = classifyDirection(obbA, obbB, nx, nz)

        if (closingSpeed > 0.01f) {
            val restitution = spec.restitutionForClosingSpeed(closingSpeed)
            val jRaw = -(1f + restitution) * vRelN / invMassSum
            val maxJ = spec.maxImpulseDeltaVMps / max(invMassA, invMassB)
            val j = jRaw.coerceIn(0f, maxJ)

            val jT = (-vRelT / invMassSum).coerceIn(
                -j * spec.tangentialFrictionCoeff,
                j * spec.tangentialFrictionCoeff
            )

            val impX = j * nx + jT * tx
            val impZ = j * nz + jT * tz

            var newAvx = a.velocity.x + impX * invMassA
            var newAvz = a.velocity.z + impZ * invMassA
            var newBvx = b.velocity.x - impX * invMassB
            var newBvz = b.velocity.z - impZ * invMassB

            // Safety speed caps (never exceed safe physics envelope)
            val capA = max(a.category.maxSpeedMps * 1.08f, spec.maxPostImpactSpeedFloorMps)
            val capB = max(b.category.maxSpeedMps * 1.08f, spec.maxPostImpactSpeedFloorMps)
            val spdASq = newAvx * newAvx + newAvz * newAvz
            if (spdASq > capA * capA) {
                val scale = capA / sqrt(spdASq)
                newAvx *= scale
                newAvz *= scale
            }
            val spdBSq = newBvx * newBvx + newBvz * newBvz
            if (spdBSq > capB * capB) {
                val scale = capB / sqrt(spdBSq)
                newBvx *= scale
                newBvz *= scale
            }

            syncWorldVelocity(a, sanitize(newAvx, 0f), a.velocity.y, sanitize(newAvz, 0f))
            syncWorldVelocity(b, sanitize(newBvx, 0f), b.velocity.y, sanitize(newBvz, 0f))

            // 3. Bounded off-center yaw deflection from lever arm (contact - center) x impulse
            // Phase 3.3.4-R8: suppress spurious spinning on gentle resting/glancing contacts (< 1.25 m/s)
            val colStab = com.example.game.vehicle.VehicleStabilitySpec.DEFAULT.collision
            if (closingSpeed >= colStab.minAngularImpulseClosingSpeedMps) {
                val blend = ((closingSpeed - colStab.minAngularImpulseClosingSpeedMps) / 2.75f).coerceIn(0f, 1f)
                val dampScale = MathUtil.lerp(colStab.angularImpulseDampingFactor, 1.0f, blend)
                applyAngularImpulse(a, obbA, effMassA, contactScratch.contactX, contactScratch.contactZ, impX * dampScale, impZ * dampScale)
                applyAngularImpulse(b, obbB, effMassB, contactScratch.contactX, contactScratch.contactZ, -impX * dampScale, -impZ * dampScale)
            }
            if (closingSpeed >= colStab.restingContactSpeedCutoffMps) {
                a.postCollisionStabilizeTimerSec = max(a.postCollisionStabilizeTimerSec, 0.75f)
                b.postCollisionStabilizeTimerSec = max(b.postCollisionStabilizeTimerSec, 0.75f)
            }

            // 4. Wake parked vehicles cleanly when struck
            wakeIfStruck(a, b)
            wakeIfStruck(b, a)

            // 5. Directional & mass-weighted vehicle damage
            if (applyDamage && closingSpeed >= spec.minDamageClosingSpeedMps) {
                val dmgA = damageSystem.applyVehicleCollisionImpact(
                    vehicle = a,
                    normalClosingSpeedMps = closingSpeed,
                    otherMassKg = b.category.massKg,
                    direction = direction,
                    spec = spec
                )
                val dmgB = damageSystem.applyVehicleCollisionImpact(
                    vehicle = b,
                    normalClosingSpeedMps = closingSpeed,
                    otherMassKg = a.category.massKg,
                    direction = direction,
                    spec = spec
                )
                out.damageToA = dmgA?.damageApplied ?: 0f
                out.damageToB = dmgB?.damageApplied ?: 0f
                out.engineFailedA = dmgA?.engineJustFailed ?: false
                out.engineFailedB = dmgB?.engineJustFailed ?: false
            }

            // 6. Notify autonomous traffic entity on whichever side is traffic
            if (closingSpeed >= spec.trafficIncidentSpeedThresholdMps) {
                if (a.isTrafficVehicle && closingSpeed > a.pendingTrafficImpactSpeedMps) {
                    a.pendingTrafficImpactSpeedMps = closingSpeed
                    a.pendingTrafficImpactInvolvedPlayer = a.pendingTrafficImpactInvolvedPlayer || b.isOccupiedByPlayer
                }
                if (b.isTrafficVehicle && closingSpeed > b.pendingTrafficImpactSpeedMps) {
                    b.pendingTrafficImpactSpeedMps = closingSpeed
                    b.pendingTrafficImpactInvolvedPlayer = b.pendingTrafficImpactInvolvedPlayer || a.isOccupiedByPlayer
                }
            }
        }

        out.collided = true
        out.normalClosingSpeedMps = closingSpeed
        out.tangentialSpeedMps = abs(vRelT)
        out.direction = direction
        return true
    }

    private fun computeEffectiveMass(v: VehicleInstance): Float {
        val baseMass = v.category.massKg.coerceAtLeast(50f)
        val isDriven = v.isOccupiedByPlayer || v.occupancyState == VehicleOccupancyState.NPC_CONTROLLED
        val speedSq = v.velocity.x * v.velocity.x + v.velocity.z * v.velocity.z
        return if (!isDriven && v.handbrakeActive && speedSq < 1.44f) {
            baseMass * spec.parkedHandbrakeEffectiveMassMult
        } else {
            baseMass
        }
    }

    private fun applyAngularImpulse(
        v: VehicleInstance,
        obb: OrientedBoxCollider,
        effectiveMass: Float,
        contactX: Float,
        contactZ: Float,
        impX: Float,
        impZ: Float
    ) {
        val rx = contactX - obb.centerX
        val rz = contactZ - obb.centerZ
        // +yaw rotates +Z toward +X -> torqueY = rZ * impX - rX * impZ
        val torqueY = rz * impX - rx * impZ
        val inertia = (effectiveMass * (obb.halfWidth * obb.halfWidth + obb.halfLength * obb.halfLength) / 3f)
            .coerceAtLeast(40f)
        val deltaYawDeg = Math.toDegrees((torqueY / inertia).toDouble()).toFloat() * spec.angularYawImpulseScale
        if (deltaYawDeg.isFinite()) {
            v.yawRateDegPerSec = (v.yawRateDegPerSec + deltaYawDeg)
                .coerceIn(-spec.maxCollisionYawRateDegPerSec, spec.maxCollisionYawRateDegPerSec)
        }
    }

    private fun wakeIfStruck(target: VehicleInstance, striker: VehicleInstance) {
        if (target.isOccupiedByPlayer || target.occupancyState == VehicleOccupancyState.NPC_CONTROLLED) return
        val speed = target.velocity.lengthXZ()
        if (speed > 0.12f) {
            target.physicsActive = true
            if (speed >= spec.parkedWakeSpeedThresholdMps) {
                target.handbrakeActive = false
            }
            if (striker.isOccupiedByPlayer) {
                target.hasBeenModifiedByPlayer = true
            }
        }
    }

    private fun syncWorldVelocity(v: VehicleInstance, vx: Float, vy: Float, vz: Float) {
        val sinY = MathUtil.sinDeg(v.yawDeg)
        val cosY = MathUtil.cosDeg(v.yawDeg)
        v.velocity = Vec3(vx, vy, vz)
        v.forwardSpeedMps = vx * sinY + vz * cosY
        v.lateralSpeedMps = vx * cosY - vz * sinY
    }

    private fun sanitize(value: Float, fallback: Float): Float =
        if (value.isFinite()) value else fallback
}
