package com.example.game.physics

import com.example.game.math.AABB
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleInstance
import com.example.game.world.SpatialColliderGrid
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Mutable zero-allocation result structure populated by [VehicleEnvironmentCollisionSolver].
 */
class StaticEnvironmentCollisionResult {
    var collided: Boolean = false
    var positionX: Float = 0f
    var positionZ: Float = 0f
    var velocityX: Float = 0f
    var velocityZ: Float = 0f
    var yawRateDeltaDegPerSec: Float = 0f
    var normalImpactSpeedMps: Float = 0f
    var effectiveDamageSpeedMps: Float = 0f
    var contactNormalX: Float = 0f
    var contactNormalZ: Float = 0f
    var collidedColliderId: String? = null

    fun reset(x: Float, z: Float, vx: Float, vz: Float) {
        collided = false
        positionX = x
        positionZ = z
        velocityX = vx
        velocityZ = vz
        yawRateDeltaDegPerSec = 0f
        normalImpactSpeedMps = 0f
        effectiveDamageSpeedMps = 0f
        contactNormalX = 0f
        contactNormalZ = 0f
        collidedColliderId = null
    }
}

/**
 * Exact 2D Separating Axis Theorem (SAT) OBB-vs-AABB vehicle-to-environment collision solver
 * (Phase 3.3.4-R9), synchronized 1:1 with `app/src/main/assets/specs/environment_collision_specs.json`.
 *
 * Replaces the legacy dual-sphere approximation with exact yaw-oriented vehicle hulls across all
 * 8 categories (`SPORTS_CAR`..`BICYCLE`), iterative deepest-penetration MTV projection, inelastic
 * anti-bounce velocity response, Coulomb wall-sliding friction, and bounded off-center yaw deflection.
 *
 * Zero heap allocations in the per-sub-step physics hot path.
 */
class VehicleEnvironmentCollisionSolver(
    val spec: EnvironmentCollisionSpec = EnvironmentCollisionSpec.DEFAULT
) {
    private val obbScratch = OrientedBoxCollider()
    private val nearbyScratch = ArrayList<AABB>(64)

    // Reusable 3-float scratch: [0] = penetration, [1] = normalX, [2] = normalZ (AABB -> OBB)
    private val satScratch = FloatArray(3)

    /**
     * Resolves a vehicle at candidate position ([candidateX], [vehicleY], [candidateZ]) with heading
     * [yawDeg] and planar velocity ([velX], [velZ]) against all solid world AABBs in [spatialGrid].
     */
    fun resolveVehicleVsWorld(
        vehicleId: String,
        category: VehicleCategory,
        candidateX: Float,
        vehicleY: Float,
        candidateZ: Float,
        yawDeg: Float,
        velX: Float,
        velZ: Float,
        spatialGrid: SpatialColliderGrid,
        minBound: Float,
        maxBound: Float,
        out: StaticEnvironmentCollisionResult
    ): Boolean {
        out.reset(candidateX, candidateZ, velX, velZ)
        val profile = VehicleCollisionSpecs.forCategory(category)
        val catEnv = spec.profileFor(category)
        val queryMargin = max(profile.halfWidth, profile.halfLength) + spec.queryMarginMeters

        var curX = candidateX
        var curZ = candidateZ
        var curVx = velX
        var curVz = velZ
        var totalYawDelta = 0f
        val maxYawDelta = spec.maxStaticYawImpulseDegPerSec * catEnv.staticYawDeflectionScale

        spatialGrid.querySolidNearby(curX, curZ, queryMargin, nearbyScratch)
        if (nearbyScratch.isEmpty()) return false

        val minBlockTopY = vehicleY + spec.lowObstacleBlockMinHeightMeters
        val maxVehicleTopY = vehicleY + profile.height

        for (iter in 0 until spec.maxSolverIterations) {
            obbScratch.setFromVehicle(vehicleId, curX, vehicleY, curZ, yawDeg, profile)

            var bestPen = 0f
            var bestNx = 0f
            var bestNz = 0f
            var bestBox: AABB? = null

            for (i in nearbyScratch.indices) {
                val box = nearbyScratch[i]
                if (box.maxY <= minBlockTopY || box.minY >= maxVehicleTopY) continue
                if (testObbVsAabbSat(obbScratch, box, satScratch)) {
                    val pen = satScratch[0]
                    if (pen > bestPen) {
                        bestPen = pen
                        bestNx = satScratch[1]
                        bestNz = satScratch[2]
                        bestBox = box
                    }
                }
            }

            if (bestBox == null || bestPen <= spec.positionalSlopMeters) break

            out.collided = true
            val push = bestPen + spec.separationPaddingMeters
            curX = (curX + bestNx * push).coerceIn(minBound, maxBound)
            curZ = (curZ + bestNz * push).coerceIn(minBound, maxBound)

            // Contact point on AABB closest to updated OBB center for off-center deflection lever arm
            val ocx = curX + obbScratch.sinYaw * profile.centerZ
            val ocz = curZ + obbScratch.cosYaw * profile.centerZ
            val cpx = ocx.coerceIn(bestBox.minX, bestBox.maxX)
            val cpz = ocz.coerceIn(bestBox.minZ, bestBox.maxZ)

            // World-space normal & tangent velocity decomposition (normal points AABB -> Vehicle)
            val vn = curVx * bestNx + curVz * bestNz
            val vt = -curVx * bestNz + curVz * bestNx
            val totalSpeed = sqrt(curVx * curVx + curVz * curVz)

            if (vn < 0f) {
                val approach = -vn
                val restitution = spec.restitutionForNormalSpeed(approach, category)
                val vnNew = approach * restitution

                // Coulomb wall-scraping friction along tangent (smooth guardrail/wall slide, zero sticking)
                val frictionDelta = min(abs(vt), spec.wallSlideFriction * (1f + restitution) * approach)
                val vtNew = if (abs(vt) > 1e-4f) vt - sign(vt) * frictionDelta else 0f

                curVx = bestNx * vnNew - bestNz * vtNew
                curVz = bestNz * vnNew + bestNx * vtNew

                if (approach > out.normalImpactSpeedMps) {
                    out.normalImpactSpeedMps = approach
                    out.contactNormalX = bestNx
                    out.contactNormalZ = bestNz
                    out.collidedColliderId = bestBox.tag
                }
                val effDmg = spec.effectiveDamageSpeed(approach, totalSpeed)
                if (effDmg > out.effectiveDamageSpeedMps) {
                    out.effectiveDamageSpeedMps = effDmg
                }

                // Bounded off-center yaw deflection (right-handed Y-up torque: tau_y = rz * nx - rx * nz)
                if (approach >= spec.minYawDeflectionSpeedMps) {
                    val rx = cpx - ocx
                    val rz = cpz - ocz
                    val charRadius = max(profile.halfWidth, profile.halfLength).coerceAtLeast(0.6f)
                    val normalizedTorque = ((rz * bestNx - rx * bestNz) / charRadius).coerceIn(-1.1f, 1.1f)
                    val rawYawImpulse = normalizedTorque * approach * 4.2f * catEnv.staticYawDeflectionScale
                    totalYawDelta = (totalYawDelta + rawYawImpulse).coerceIn(-maxYawDelta, maxYawDelta)
                }
            } else if (out.collidedColliderId == null) {
                out.contactNormalX = bestNx
                out.contactNormalZ = bestNz
                out.collidedColliderId = bestBox.tag
            }
        }

        out.positionX = curX
        out.positionZ = curZ
        out.velocityX = curVx
        out.velocityZ = curVz
        out.yawRateDeltaDegPerSec = totalYawDelta
        return out.collided
    }

    /**
     * Fast positional-only static re-clamp invoked after vehicle-to-vehicle pairwise separation so
     * another vehicle can never push a vehicle into a building, wall, pole, or trash bin.
     */
    fun reclampVehicleVsWorldPositional(
        vehicle: VehicleInstance,
        spatialGrid: SpatialColliderGrid,
        minBound: Float,
        maxBound: Float
    ): Boolean {
        val profile = VehicleCollisionSpecs.forCategory(vehicle.category)
        val queryMargin = max(profile.halfWidth, profile.halfLength) + spec.queryMarginMeters
        var curX = vehicle.position.x
        var curZ = vehicle.position.z
        val curY = vehicle.position.y
        val yawDeg = vehicle.yawDeg

        spatialGrid.querySolidNearby(curX, curZ, queryMargin, nearbyScratch)
        if (nearbyScratch.isEmpty()) return false

        val minBlockTopY = curY + spec.lowObstacleBlockMinHeightMeters
        val maxVehicleTopY = curY + profile.height
        var anyClamped = false

        for (iter in 0 until spec.postVehicleCollisionReclampIterations) {
            obbScratch.setFromVehicle(vehicle.id, curX, curY, curZ, yawDeg, profile)
            var bestPen = 0f
            var bestNx = 0f
            var bestNz = 0f

            for (i in nearbyScratch.indices) {
                val box = nearbyScratch[i]
                if (box.maxY <= minBlockTopY || box.minY >= maxVehicleTopY) continue
                if (testObbVsAabbSat(obbScratch, box, satScratch)) {
                    if (satScratch[0] > bestPen) {
                        bestPen = satScratch[0]
                        bestNx = satScratch[1]
                        bestNz = satScratch[2]
                    }
                }
            }
            if (bestPen <= spec.positionalSlopMeters) break
            anyClamped = true
            val push = bestPen + spec.separationPaddingMeters
            curX = (curX + bestNx * push).coerceIn(minBound, maxBound)
            curZ = (curZ + bestNz * push).coerceIn(minBound, maxBound)

            // Cancel any remaining velocity component pointing back into the static obstacle
            val vn = vehicle.velocity.x * bestNx + vehicle.velocity.z * bestNz
            if (vn < 0f) {
                val nVx = vehicle.velocity.x - bestNx * vn
                val nVz = vehicle.velocity.z - bestNz * vn
                vehicle.velocity = Vec3(nVx, vehicle.velocity.y, nVz)
                val sY = MathUtil.sinDeg(yawDeg)
                val cY = MathUtil.cosDeg(yawDeg)
                vehicle.forwardSpeedMps = nVx * sY + nVz * cY
                vehicle.lateralSpeedMps = nVx * cY - nVz * sY
            }
        }

        if (anyClamped) {
            vehicle.position = Vec3(curX, curY, curZ)
        }
        return anyClamped
    }

    /**
     * Exact OBB-vs-AABB clearance check against all solid colliders (used by spawn & recovery validation
     * and deterministic penetration tests). Returns the deepest penetration in meters (`0f` if clear).
     */
    fun maxPenetrationIntoSolidWorld(
        vehicleId: String,
        category: VehicleCategory,
        x: Float,
        y: Float,
        z: Float,
        yawDeg: Float,
        spatialGrid: SpatialColliderGrid,
        extraPaddingMeters: Float = 0f
    ): Float {
        val profile = VehicleCollisionSpecs.forCategory(category)
        val inflatedProfile = if (extraPaddingMeters > 0f) {
            profile.copy(
                halfWidth = profile.halfWidth + extraPaddingMeters,
                halfLength = profile.halfLength + extraPaddingMeters
            )
        } else {
            profile
        }
        obbScratch.setFromVehicle(vehicleId, x, y, z, yawDeg, inflatedProfile)
        val queryMargin = max(inflatedProfile.halfWidth, inflatedProfile.halfLength) + spec.queryMarginMeters
        spatialGrid.querySolidNearby(x, z, queryMargin, nearbyScratch)

        val minBlockTopY = y + spec.lowObstacleBlockMinHeightMeters
        val maxVehicleTopY = y + profile.height
        var maxPen = 0f

        for (i in nearbyScratch.indices) {
            val box = nearbyScratch[i]
            if (box.maxY <= minBlockTopY || box.minY >= maxVehicleTopY) continue
            if (testObbVsAabbSat(obbScratch, box, satScratch)) {
                if (satScratch[0] > maxPen) {
                    maxPen = satScratch[0]
                }
            }
        }
        return maxPen
    }

    companion object {
        /**
         * Pure 2D SAT intersection test between a yaw-oriented [obb] and an axis-aligned [box] on XZ.
         *
         * When intersecting, returns `true` and fills [outPenNxNz] with:
         * - `[0]` = positive penetration depth (meters)
         * - `[1]` = unit separation normal X pointing from [box] toward [obb]
         * - `[2]` = unit separation normal Z pointing from [box] toward [obb]
         */
        fun testObbVsAabbSat(
            obb: OrientedBoxCollider,
            box: AABB,
            outPenNxNz: FloatArray
        ): Boolean {
            val acx = (box.minX + box.maxX) * 0.5f
            val acz = (box.minZ + box.maxZ) * 0.5f
            val ahx = (box.maxX - box.minX) * 0.5f
            val ahz = (box.maxZ - box.minZ) * 0.5f

            val dx = obb.centerX - acx
            val dz = obb.centerZ - acz

            // OBB local X (left) and local Z (forward) unit vectors
            val ux = obb.cosYaw
            val uz = -obb.sinYaw
            val fx = obb.sinYaw
            val fz = obb.cosYaw

            val hw = obb.halfWidth
            val hl = obb.halfLength

            val absUx = abs(ux)
            val absUz = abs(uz)
            val absFx = abs(fx)
            val absFz = abs(fz)

            // Axis 1: World X (1, 0)
            val rObbX = hw * absUx + hl * absFx
            val overlapX = (ahx + rObbX) - abs(dx)
            if (overlapX <= 0f) return false
            var minOverlap = overlapX
            var bestNx = if (dx >= 0f) 1f else -1f
            var bestNz = 0f

            // Axis 2: World Z (0, 1)
            val rObbZ = hw * absUz + hl * absFz
            val overlapZ = (ahz + rObbZ) - abs(dz)
            if (overlapZ <= 0f) return false
            if (overlapZ < minOverlap) {
                minOverlap = overlapZ
                bestNx = 0f
                bestNz = if (dz >= 0f) 1f else -1f
            }

            // Axis 3: OBB Local X (ux, uz)
            val distU = dx * ux + dz * uz
            val rAabbU = ahx * absUx + ahz * absUz
            val overlapU = (hw + rAabbU) - abs(distU)
            if (overlapU <= 0f) return false
            if (overlapU < minOverlap) {
                minOverlap = overlapU
                val s = if (distU >= 0f) 1f else -1f
                bestNx = ux * s
                bestNz = uz * s
            }

            // Axis 4: OBB Local Z (fx, fz)
            val distF = dx * fx + dz * fz
            val rAabbF = ahx * absFx + ahz * absFz
            val overlapF = (hl + rAabbF) - abs(distF)
            if (overlapF <= 0f) return false
            if (overlapF < minOverlap) {
                minOverlap = overlapF
                val s = if (distF >= 0f) 1f else -1f
                bestNx = fx * s
                bestNz = fz * s
            }

            outPenNxNz[0] = minOverlap
            outPenNxNz[1] = bestNx
            outPenNxNz[2] = bestNz
            return true
        }
    }
}
