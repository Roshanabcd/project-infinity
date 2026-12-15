package com.example.game.physics

import com.example.game.math.AABB
import com.example.game.math.Vec3
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcInstance
import com.example.game.vehicle.VehicleDriveType
import com.example.game.vehicle.VehicleInstance
import com.example.game.world.WorldManager
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reusable dynamic vertical capsule collider for on-foot characters (NPCs/pedestrians).
 * Mutable fields allow zero-allocation pooling per frame in hot physics paths.
 */
class DynamicCapsuleCollider(
    var id: Int = -1,
    var x: Float = 0f,
    var y: Float = 0f,
    var z: Float = 0f,
    var radius: Float = PedestrianCollisionSpec.DEFAULT.pedestrianRadiusMeters,
    var height: Float = PedestrianCollisionSpec.DEFAULT.pedestrianHeightMeters,
    var anchored: Boolean = false
)

/**
 * Speed-tiered non-graphic pedestrian impact classification.
 */
enum class PedestrianImpactSeverity {
    NONE,
    GLANCING_BRUSH,
    LOW_SPEED_BUMP,
    MEDIUM_IMPACT,
    HIGH_IMPACT
}

/**
 * Engine-independent pedestrian collision, crowd separation, vehicle impact, and obstacle
 * avoidance specification synchronized 1:1 with `assets/specs/pedestrian_collision_specs.json`
 * and `PEDESTRIAN_COLLISION_SPEC.md` (Android, Linux Godot 4, Windows Godot 4).
 */
data class PedestrianCollisionSpec(
    // Capsule geometry & sub-stepping
    val pedestrianRadiusMeters: Float = 0.36f,
    val playerRadiusMeters: Float = 0.38f,
    val pedestrianHeightMeters: Float = 1.76f,
    val playerStandHeightMeters: Float = 1.78f,
    val playerCrouchHeightMeters: Float = 1.18f,
    val maxStepUpMeters: Float = 0.34f,
    val maxHorizontalSubStepMeters: Float = 0.16f,
    val maxSubStepsPerFrame: Int = 6,
    val solidWallPaddingMeters: Float = 0.006f,
    val solidResolutionPasses: Int = 2,

    // Hard character separation & O(1) crowd spatial grid
    val crowdSpatialCellSizeMeters: Float = 4.0f,
    val minNpcNpcSeparationMeters: Float = 0.72f,
    val minPlayerNpcSeparationMeters: Float = 0.74f,
    val separationPaddingMeters: Float = 0.01f,
    val maxSeparationIterations: Int = 3,
    val playerVsNpcPushRatioPlayer: Float = 0.45f,
    val playerVsNpcPushRatioNpc: Float = 0.55f,
    val playerVsAnchoredNpcPushRatioPlayer: Float = 1.0f,
    val verticalOverlapToleranceMeters: Float = 0.10f,

    // Vehicle OBB impact & swept anti-tunneling
    val vehicleClearancePaddingMeters: Float = 0.06f,
    val verticalClearanceMarginMeters: Float = 0.15f,
    val vehicleSweepThresholdSpeedMps: Float = 5.0f,
    val vehicleMaxSweepSubSteps: Int = 8,
    val vehicleSweepStepMeters: Float = 0.45f,
    val glancingSpeedMinMps: Float = 0.6f,
    val lowBumpSpeedMinMps: Float = 2.2f,
    val mediumImpactSpeedMinMps: Float = 6.5f,
    val highImpactSpeedMinMps: Float = 12.0f,
    val forwardMomentumTransferRatio: Float = 0.42f,
    val lateralDeflectionBias: Float = 0.68f,
    val minKnockbackSpeedMps: Float = 2.0f,
    val maxKnockbackSpeedMps: Float = 7.6f,
    val knockbackFrictionDecelMps2: Float = 10.5f,
    val minImpactRecoverySec: Float = 0.85f,
    val maxImpactRecoverySec: Float = 2.05f,
    val glancingReactDurationSec: Float = 1.15f,
    val twoWheelerSpeedRetentionOnImpact: Float = 0.88f,

    // Dynamic obstacle avoidance & navigation recovery
    val vehicleAvoidanceMarginMeters: Float = 0.95f,
    val vehicleAvoidanceStrength: Float = 2.15f,
    val movingVehicleLookaheadSec: Float = 1.45f,
    val wallAvoidanceProbeMeters: Float = 0.85f,
    val wallAvoidanceStrength: Float = 1.45f,
    val stuckProgressThresholdMeters: Float = 0.55f,
    val stuckTimeoutSec: Float = 2.2f,
    val maxStuckRecoveryAttemptsBeforeRelocate: Int = 3,
    val safeSpawnVehicleMarginMeters: Float = 0.90f,
    val safeSpawnNpcMinDistMeters: Float = 2.40f
) {
    companion object {
        const val SPEC_SCHEMA_VERSION = 1
        const val SPEC_ID = "pedestrian_collision_v1"
        val DEFAULT = PedestrianCollisionSpec()
    }
}

/**
 * Reusable result container for vehicle-to-pedestrian contact resolution.
 */
class PedestrianVehicleImpactResult {
    var collided: Boolean = false
    var severity: PedestrianImpactSeverity = PedestrianImpactSeverity.NONE
    var impactSpeedMps: Float = 0f
    var normalX: Float = 0f
    var normalZ: Float = 0f
    var knockbackVx: Float = 0f
    var knockbackVz: Float = 0f
    var recoveryDurationSec: Float = 0f
    var sourceVehicleX: Float = 0f
    var sourceVehicleZ: Float = 0f

    fun reset() {
        collided = false
        severity = PedestrianImpactSeverity.NONE
        impactSpeedMps = 0f
        normalX = 0f
        normalZ = 0f
        knockbackVx = 0f
        knockbackVz = 0f
        recoveryDurationSec = 0f
        sourceVehicleX = 0f
        sourceVehicleZ = 0f
    }
}

/**
 * Reusable output for dynamic obstacle avoidance steering vector.
 */
class PedestrianAvoidanceVector {
    var steerX: Float = 0f
    var steerZ: Float = 0f
    var blockedAhead: Boolean = false

    fun reset() {
        steerX = 0f
        steerZ = 0f
        blockedAhead = false
    }
}

/**
 * Phase 3.3.4-R4 Zero-Allocation Pedestrian & NPC Collision Physics Solver.
 *
 * Handles:
 * - Multi-pass NPC-vs-Static Building/Wall/Prop AABB resolution
 * - Canonical Phase 3.3.4-R1 Vehicle-OBB collision with continuous swept anti-tunneling
 * - Speed- and direction-dependent non-graphic pedestrian impact knockback & recovery
 * - O(1) spatial-hash crowded NPC-to-NPC capsule separation
 * - Mutual Player-to-NPC capsule collision & anchored-NPC protection
 * - Dynamic OBB vehicle + wall-feeler obstacle avoidance & unobstructed escape-heading probing
 */
class PedestrianCollisionSolver(
    private val world: WorldManager,
    val spec: PedestrianCollisionSpec = PedestrianCollisionSpec.DEFAULT
) {
    private val solidScratch = ArrayList<AABB>(32)
    private val obbScratch = OrientedBoxCollider()
    private val sweptObbScratch = OrientedBoxCollider()
    private val impactScratch = PedestrianVehicleImpactResult()

    // Zero-allocation O(1) spatial hash grid for crowded environments (4.0 m cells)
    private val cellBuckets = HashMap<Long, ArrayList<NpcInstance>>(96)
    private val bucketPool = ArrayList<ArrayList<NpcInstance>>(96)
    private var usedBuckets = 0

    var lastPairwiseChecks: Int = 0
        private set
    var lastVehicleChecks: Int = 0
        private set
    var lastSolveTimeMs: Float = 0f
        private set

    fun isNpcAnchored(npc: NpcInstance): Boolean =
        npc.state == NpcBehaviorState.SIT || npc.isInteractingWithPlayer

    /**
     * Resolves an NPC capsule cleanly against nearby static buildings, walls, poles, and props
     * using multi-pass AABB push-out and inward-velocity cancellation.
     * Returns true if any solid contact occurred.
     */
    fun resolveNpcVsStaticSolids(
        npc: NpcInstance,
        cancelVelocity: Boolean = true
    ): Boolean {
        val radius = spec.pedestrianRadiusMeters
        val pad = spec.solidWallPaddingMeters
        val headY = npc.y + spec.pedestrianHeightMeters
        val footStepY = npc.y + spec.maxStepUpMeters
        var hitAny = false

        synchronized(solidScratch) {
            world.spatialGrid.querySolidNearby(npc.x, npc.z, radius + 1.4f, solidScratch)
            if (solidScratch.isEmpty()) return false

            repeat(spec.solidResolutionPasses) {
                var moved = false
                for (i in solidScratch.indices) {
                    val box = solidScratch[i]
                    if (box.maxY <= footStepY || box.minY >= headY) continue

                    val cx = npc.x.coerceIn(box.minX, box.maxX)
                    val cz = npc.z.coerceIn(box.minZ, box.maxZ)
                    val dx = npc.x - cx
                    val dz = npc.z - cz
                    val dSq = dx * dx + dz * dz

                    if (dSq < radius * radius) {
                        hitAny = true
                        moved = true
                        val nx: Float
                        val nz: Float
                        if (dSq > 1e-8f) {
                            val dist = sqrt(dSq)
                            nx = dx / dist
                            nz = dz / dist
                            val push = radius - dist + pad
                            npc.x += nx * push
                            npc.z += nz * push
                        } else {
                            val toMinX = abs(npc.x - box.minX)
                            val toMaxX = abs(box.maxX - npc.x)
                            val toMinZ = abs(npc.z - box.minZ)
                            val toMaxZ = abs(box.maxZ - npc.z)
                            val m = min(min(toMinX, toMaxX), min(toMinZ, toMaxZ))
                            when (m) {
                                toMinX -> { npc.x = box.minX - radius - pad; nx = -1f; nz = 0f }
                                toMaxX -> { npc.x = box.maxX + radius + pad; nx = 1f; nz = 0f }
                                toMinZ -> { npc.z = box.minZ - radius - pad; nx = 0f; nz = -1f }
                                else -> { npc.z = box.maxZ + radius + pad; nx = 0f; nz = 1f }
                            }
                        }
                        if (cancelVelocity) {
                            val vn = npc.vx * nx + npc.vz * nz
                            if (vn < 0f) {
                                npc.vx -= nx * vn
                                npc.vz -= nz * vn
                            }
                            val kvn = npc.knockbackVx * nx + npc.knockbackVz * nz
                            if (kvn < 0f) {
                                npc.knockbackVx -= nx * kvn
                                npc.knockbackVz -= nz * kvn
                            }
                        }
                    }
                }
                if (!moved) return hitAny
            }
        }
        return hitAny
    }

    /**
     * Resolves an NPC capsule against all active vehicles (parked, player-controlled, and traffic)
     * using canonical Phase 3.3.4-R1 OBB hulls, swept anti-tunneling for fast vehicles, and
     * speed/direction-dependent impact reactions. Always re-clamps against static solids afterward.
     */
    fun resolveNpcVsVehicles(
        npc: NpcInstance,
        vehicles: List<VehicleInstance>,
        dt: Float,
        out: PedestrianVehicleImpactResult = impactScratch
    ): Boolean {
        out.reset()
        if (vehicles.isEmpty()) return false

        val npcRadius = spec.pedestrianRadiusMeters
        val effRadius = npcRadius + spec.vehicleClearancePaddingMeters
        val npcMinY = npc.y
        val npcMaxY = npc.y + spec.pedestrianHeightMeters
        val safeDt = dt.coerceIn(0f, 0.05f)
        var anyHit = false

        for (i in vehicles.indices) {
            val v = vehicles[i]
            val profile = VehicleCollisionSpecs.forCategory(v.category)

            // Vertical bridge / overpass isolation check
            val vehMinY = v.position.y + profile.minY - spec.verticalClearanceMarginMeters
            val vehMaxY = v.position.y + profile.minY + profile.height + spec.verticalClearanceMarginMeters
            if (npcMaxY <= vehMinY || npcMinY >= vehMaxY) continue

            // Resolve true world XZ velocity (handles physics velocity or direct forwardSpeedMps)
            val vVelSq = v.velocity.x * v.velocity.x + v.velocity.z * v.velocity.z
            val vVelX: Float
            val vVelZ: Float
            if (vVelSq > 1e-4f) {
                vVelX = v.velocity.x
                vVelZ = v.velocity.z
            } else if (abs(v.forwardSpeedMps) > 0.01f) {
                val rad = Math.toRadians(v.yawDeg.toDouble())
                vVelX = sin(rad).toFloat() * v.forwardSpeedMps
                vVelZ = cos(rad).toFloat() * v.forwardSpeedMps
            } else {
                vVelX = 0f
                vVelZ = 0f
            }
            val vSpeed = sqrt(vVelX * vVelX + vVelZ * vVelZ)
            val dispX = vVelX * safeDt
            val dispZ = vVelZ * safeDt
            val dispLen = vSpeed * safeDt

            // Fast broadphase rejection covering both vehicle OBB and full frame sweep
            val maxReach = profile.halfLength + profile.halfWidth + effRadius + dispLen + 0.5f
            val rawDx = npc.x - v.position.x
            val rawDz = npc.z - v.position.z
            if (rawDx * rawDx + rawDz * rawDz > maxReach * maxReach) continue
            lastVehicleChecks++

            // Build current-frame canonical OBB
            VehicleCollisionSpecs.buildCollider(v, obbScratch)
            var hitNow = obbScratch.intersectsCircleXZ(npc.x, npc.z, effRadius)
            var hitSwept = false

            // Continuous swept OBB check for moving vehicles >= 5.0 m/s to prevent tunneling
            if (!hitNow && vSpeed >= spec.vehicleSweepThresholdSpeedMps && dispLen > 0.15f) {
                val samples = ceil(dispLen / spec.vehicleSweepStepMeters).toInt()
                    .coerceIn(1, spec.vehicleMaxSweepSubSteps)
                for (s in 1..samples) {
                    val frac = s.toFloat() / samples.toFloat()
                    sweptObbScratch.setFromVehicle(
                        vehicleId = v.id,
                        x = v.position.x - dispX * frac,
                        y = v.position.y,
                        z = v.position.z - dispZ * frac,
                        yawDeg = v.yawDeg,
                        profile = profile
                    )
                    if (sweptObbScratch.intersectsCircleXZ(npc.x, npc.z, effRadius)) {
                        hitSwept = true
                        break
                    }
                }
            }

            if (!hitNow && !hitSwept) continue
            anyHit = true

            // Compute local-space contact relative to the vehicle's current OBB
            val lx = obbScratch.worldToLocalX(npc.x, npc.z)
            val lz = obbScratch.worldToLocalZ(npc.x, npc.z)
            val clampedX = lx.coerceIn(-obbScratch.halfWidth, obbScratch.halfWidth)
            val clampedZ = lz.coerceIn(-obbScratch.halfLength, obbScratch.halfLength)
            val rlx = lx - clampedX
            val rlz = lz - clampedZ
            val distSq = rlx * rlx + rlz * rlz

            var pushLocalX = 0f
            var pushLocalZ = 0f
            var normalLocalX = 0f
            var normalLocalZ = 0f

            if (hitNow) {
                if (distSq > 1e-8f) {
                    val dist = sqrt(distSq)
                    normalLocalX = rlx / dist
                    normalLocalZ = rlz / dist
                    val push = effRadius - dist + 0.015f
                    pushLocalX = normalLocalX * push
                    pushLocalZ = normalLocalZ * push
                } else {
                    // Center inside OBB: prefer lateral escape so pedestrian clears the hood/fender cleanly
                    val penNegX = lx + obbScratch.halfWidth
                    val penPosX = obbScratch.halfWidth - lx
                    val penNegZ = lz + obbScratch.halfLength
                    val penPosZ = obbScratch.halfLength - lz
                    val minLat = min(penNegX, penPosX)
                    val minLong = min(penNegZ, penPosZ)
                    if (minLat <= minLong * 1.35f) {
                        if (penNegX <= penPosX) {
                            normalLocalX = -1f
                            pushLocalX = -(penNegX + effRadius + 0.04f)
                        } else {
                            normalLocalX = 1f
                            pushLocalX = penPosX + effRadius + 0.04f
                        }
                    } else {
                        if (penNegZ <= penPosZ) {
                            normalLocalZ = -1f
                            pushLocalZ = -(penNegZ + effRadius + 0.04f)
                        } else {
                            normalLocalZ = 1f
                            pushLocalZ = penPosZ + effRadius + 0.04f
                        }
                    }
                }
            } else {
                // Swept hit: vehicle already passed the NPC's exact point this frame;
                // deflect laterally clear of the vehicle's swept corridor so it never overlaps on next frame
                val sideSign = if (lx >= 0f) 1f else -1f
                normalLocalX = sideSign
                normalLocalZ = 0f
                val targetLocalX = sideSign * (obbScratch.halfWidth + effRadius + 0.14f)
                val needed = targetLocalX - lx
                if (needed * sideSign > 0f) {
                    pushLocalX = needed
                }
            }

            // Transform local normal and push vector back to world XZ
            val worldNormalX = normalLocalX * obbScratch.cosYaw + normalLocalZ * obbScratch.sinYaw
            val worldNormalZ = -normalLocalX * obbScratch.sinYaw + normalLocalZ * obbScratch.cosYaw
            val worldPushX = pushLocalX * obbScratch.cosYaw + pushLocalZ * obbScratch.sinYaw
            val worldPushZ = -pushLocalX * obbScratch.sinYaw + pushLocalZ * obbScratch.cosYaw

            npc.x += worldPushX
            npc.z += worldPushZ

            // Cancel velocity component directed into the vehicle surface
            val vn = npc.vx * worldNormalX + npc.vz * worldNormalZ
            if (vn < 0f) {
                npc.vx -= worldNormalX * vn
                npc.vz -= worldNormalZ * vn
            }

            // Evaluate speed- & direction-dependent impact response
            val relVx = vVelX - npc.vx
            val relVz = vVelZ - npc.vz
            val closingAlongNormal = relVx * worldNormalX + relVz * worldNormalZ
            val effectiveImpactSpeed = max(closingAlongNormal, vSpeed * 0.65f)

            val severity = classifyImpactSeverity(vSpeed, effectiveImpactSpeed)
            if (severity != PedestrianImpactSeverity.NONE && severity.ordinal >= out.severity.ordinal) {
                out.collided = true
                out.severity = severity
                out.impactSpeedMps = effectiveImpactSpeed
                out.normalX = worldNormalX
                out.normalZ = worldNormalZ
                out.sourceVehicleX = v.position.x
                out.sourceVehicleZ = v.position.z

                if (severity != PedestrianImpactSeverity.GLANCING_BRUSH) {
                    computeDirectionalKnockback(
                        vVelX = vVelX,
                        vVelZ = vVelZ,
                        vSpeed = vSpeed,
                        impactSpeed = effectiveImpactSpeed,
                        normalX = worldNormalX,
                        normalZ = worldNormalZ,
                        localX = lx,
                        cosYaw = obbScratch.cosYaw,
                        sinYaw = obbScratch.sinYaw,
                        out = out
                    )
                    applyImpactReactionToNpc(npc, out)

                    // Subtle realistic speed damping for light two-wheelers on pedestrian impact
                    if (v.category.driveType != VehicleDriveType.FOUR_WHEEL &&
                        abs(v.forwardSpeedMps) > 1.0f
                    ) {
                        v.forwardSpeedMps *= spec.twoWheelerSpeedRetentionOnImpact
                        v.velocity = Vec3(
                            v.velocity.x * spec.twoWheelerSpeedRetentionOnImpact,
                            v.velocity.y,
                            v.velocity.z * spec.twoWheelerSpeedRetentionOnImpact
                        )
                    }
                } else if (npc.state != NpcBehaviorState.FLEE_DANGER &&
                    npc.state != NpcBehaviorState.RECOVER_IMPACT
                ) {
                    out.recoveryDurationSec = spec.glancingReactDurationSec
                    npc.threatSourceX = v.position.x
                    npc.threatSourceZ = v.position.z
                    npc.lastImpactSeverity = PedestrianImpactSeverity.GLANCING_BRUSH
                    npc.lastImpactSpeedMps = effectiveImpactSpeed
                    npc.transitionState(NpcBehaviorState.REACT_VEHICLE, spec.glancingReactDurationSec)
                }
            }
        }

        // CRITICAL INVARIANT: vehicle push-out must NEVER leave an NPC inside a building wall
        if (anyHit) {
            resolveNpcVsStaticSolids(npc, cancelVelocity = true)
            clampNpcBounds(npc)
        }
        return anyHit
    }

    private fun classifyImpactSeverity(vehicleSpeedMps: Float, impactSpeedMps: Float): PedestrianImpactSeverity {
        if (vehicleSpeedMps < spec.glancingSpeedMinMps) return PedestrianImpactSeverity.NONE
        val s = max(impactSpeedMps, vehicleSpeedMps * 0.65f)
        return when {
            s >= spec.highImpactSpeedMinMps -> PedestrianImpactSeverity.HIGH_IMPACT
            s >= spec.mediumImpactSpeedMinMps -> PedestrianImpactSeverity.MEDIUM_IMPACT
            s >= spec.lowBumpSpeedMinMps -> PedestrianImpactSeverity.LOW_SPEED_BUMP
            s >= spec.glancingSpeedMinMps -> PedestrianImpactSeverity.GLANCING_BRUSH
            else -> PedestrianImpactSeverity.NONE
        }
    }

    private fun computeDirectionalKnockback(
        vVelX: Float,
        vVelZ: Float,
        vSpeed: Float,
        impactSpeed: Float,
        normalX: Float,
        normalZ: Float,
        localX: Float,
        cosYaw: Float,
        sinYaw: Float,
        out: PedestrianVehicleImpactResult
    ) {
        val vDirX = if (vSpeed > 0.05f) vVelX / vSpeed else normalX
        val vDirZ = if (vSpeed > 0.05f) vVelZ / vSpeed else normalZ

        // Vehicle lateral unit axis pointing toward the pedestrian's side of the hull
        val sideSign = if (localX >= 0f) 1f else -1f
        val latX = sideSign * cosYaw
        val latZ = -sideSign * sinYaw

        // Blend contact normal, vehicle forward momentum, and lateral hood-clearance deflection
        var dirX = normalX + vDirX * spec.forwardMomentumTransferRatio + latX * spec.lateralDeflectionBias
        var dirZ = normalZ + vDirZ * spec.forwardMomentumTransferRatio + latZ * spec.lateralDeflectionBias
        val dirLen = sqrt(dirX * dirX + dirZ * dirZ)
        if (dirLen > 1e-4f) {
            dirX /= dirLen
            dirZ /= dirLen
        } else {
            dirX = latX
            dirZ = latZ
        }

        val speedMag = when (out.severity) {
            PedestrianImpactSeverity.LOW_SPEED_BUMP -> {
                val t = ((impactSpeed - spec.lowBumpSpeedMinMps) /
                    (spec.mediumImpactSpeedMinMps - spec.lowBumpSpeedMinMps)).coerceIn(0f, 1f)
                spec.minKnockbackSpeedMps + t * 1.6f
            }
            PedestrianImpactSeverity.MEDIUM_IMPACT -> {
                val t = ((impactSpeed - spec.mediumImpactSpeedMinMps) /
                    (spec.highImpactSpeedMinMps - spec.mediumImpactSpeedMinMps)).coerceIn(0f, 1f)
                3.6f + t * 2.2f
            }
            PedestrianImpactSeverity.HIGH_IMPACT -> {
                val t = ((impactSpeed - spec.highImpactSpeedMinMps) / 14f).coerceIn(0f, 1f)
                5.8f + t * (spec.maxKnockbackSpeedMps - 5.8f)
            }
            else -> 0f
        }.coerceIn(0f, spec.maxKnockbackSpeedMps)

        val recoverySec = when (out.severity) {
            PedestrianImpactSeverity.LOW_SPEED_BUMP -> {
                val t = ((impactSpeed - spec.lowBumpSpeedMinMps) /
                    (spec.mediumImpactSpeedMinMps - spec.lowBumpSpeedMinMps)).coerceIn(0f, 1f)
                spec.minImpactRecoverySec + t * 0.30f
            }
            PedestrianImpactSeverity.MEDIUM_IMPACT -> {
                val t = ((impactSpeed - spec.mediumImpactSpeedMinMps) /
                    (spec.highImpactSpeedMinMps - spec.mediumImpactSpeedMinMps)).coerceIn(0f, 1f)
                1.20f + t * 0.35f
            }
            PedestrianImpactSeverity.HIGH_IMPACT -> {
                val t = ((impactSpeed - spec.highImpactSpeedMinMps) / 14f).coerceIn(0f, 1f)
                1.60f + t * (spec.maxImpactRecoverySec - 1.60f)
            }
            else -> 0f
        }.coerceIn(spec.minImpactRecoverySec, spec.maxImpactRecoverySec)

        out.knockbackVx = dirX * speedMag
        out.knockbackVz = dirZ * speedMag
        out.recoveryDurationSec = recoverySec
    }

    private fun applyImpactReactionToNpc(npc: NpcInstance, impact: PedestrianVehicleImpactResult) {
        val prevSeverity = npc.lastImpactSeverity
        npc.threatSourceX = impact.sourceVehicleX
        npc.threatSourceZ = impact.sourceVehicleZ
        npc.lastImpactSeverity = impact.severity
        npc.lastImpactSpeedMps = impact.impactSpeedMps

        // Allow higher-severity impact to update knockback even if already recovering
        if (npc.state != NpcBehaviorState.RECOVER_IMPACT ||
            impact.severity.ordinal > prevSeverity.ordinal ||
            npc.impactRecoveryTimerSec < impact.recoveryDurationSec * 0.5f
        ) {
            npc.knockbackVx = impact.knockbackVx
            npc.knockbackVz = impact.knockbackVz
            npc.vx = impact.knockbackVx
            npc.vz = impact.knockbackVz
            npc.impactRecoveryTimerSec = max(npc.impactRecoveryTimerSec, impact.recoveryDurationSec)
            npc.reservedActivity?.release(npc.npcId)
            npc.reservedActivity = null
            npc.path.clear()
            npc.crossingCommitted = false
            npc.isInteractingWithPlayer = false
            npc.pausedActivitySnapshot = null
            npc.transitionState(NpcBehaviorState.RECOVER_IMPACT, npc.impactRecoveryTimerSec)
        }
    }

    /**
     * Rebuilds the zero-allocation 4.0 m spatial hash grid and runs multi-pass O(1) pairwise
     * capsule separation across all active NPCs, followed by vehicle and building clamping.
     * Guarantees zero overlapping characters even in dense plazas.
     */
    fun resolveCrowdedNpcCollisions(
        pool: List<NpcInstance>,
        vehicles: List<VehicleInstance>,
        dt: Float
    ) {
        val startNs = System.nanoTime()
        lastPairwiseChecks = 0
        lastVehicleChecks = 0

        // Step A: Per-frame LOD-independent vehicle-vs-NPC check for ALL active NPCs
        for (i in pool.indices) {
            val npc = pool[i]
            if (!npc.active) continue
            resolveNpcVsVehicles(npc, vehicles, dt, impactScratch)
        }

        // Step B: Multi-iteration O(1) spatial hash NPC-to-NPC capsule separation
        val minSep = spec.minNpcNpcSeparationMeters
        val targetSep = minSep + spec.separationPaddingMeters
        val minSepSq = minSep * minSep
        val hTol = spec.pedestrianHeightMeters - spec.verticalOverlapToleranceMeters

        for (iter in 0 until spec.maxSeparationIterations) {
            rebuildSpatialGrid(pool)
            var anyOverlap = false

            for (i in pool.indices) {
                val a = pool[i]
                if (!a.active) continue
                val cx = cellCoord(a.x)
                val cz = cellCoord(a.z)
                val aAnchored = isNpcAnchored(a)

                for (ox in -1..1) {
                    for (oz in -1..1) {
                        val bucket = cellBuckets[packCell(cx + ox, cz + oz)] ?: continue
                        for (k in bucket.indices) {
                            val b = bucket[k]
                            if (b.poolSlot <= a.poolSlot || !b.active) continue
                            lastPairwiseChecks++

                            if (abs(a.y - b.y) >= hTol) continue
                            val dx = b.x - a.x
                            val dz = b.z - a.z
                            val dSq = dx * dx + dz * dz
                            if (dSq >= minSepSq) continue

                            anyOverlap = true
                            val nx: Float
                            val nz: Float
                            val dist: Float
                            if (dSq > 1e-6f) {
                                dist = sqrt(dSq)
                                nx = dx / dist
                                nz = dz / dist
                            } else {
                                // Deterministic tie-break angle so coinciding spawns cleanly separate
                                val angle = ((a.poolSlot * 53 + b.poolSlot * 19) % 360) * (Math.PI / 180.0)
                                dist = 0f
                                nx = sin(angle).toFloat()
                                nz = cos(angle).toFloat()
                            }

                            val push = targetSep - dist
                            val bAnchored = isNpcAnchored(b)
                            val wA: Float
                            val wB: Float
                            when {
                                aAnchored && !bAnchored -> { wA = 0f; wB = 1f }
                                !aAnchored && bAnchored -> { wA = 1f; wB = 0f }
                                else -> { wA = 0.5f; wB = 0.5f }
                            }

                            if (wA > 0f) {
                                a.x -= nx * push * wA
                                a.z -= nz * push * wA
                                val vnA = a.vx * nx + a.vz * nz
                                if (vnA > 0f) {
                                    a.vx -= nx * vnA * 0.65f
                                    a.vz -= nz * vnA * 0.65f
                                }
                            }
                            if (wB > 0f) {
                                b.x += nx * push * wB
                                b.z += nz * push * wB
                                val vnB = b.vx * nx + b.vz * nz
                                if (vnB < 0f) {
                                    b.vx -= nx * vnB * 0.65f
                                    b.vz -= nz * vnB * 0.65f
                                }
                            }
                        }
                    }
                }
            }

            // Re-clamp any shifted NPCs against static walls & vehicles so crowds never shove anyone through walls
            if (anyOverlap) {
                for (i in pool.indices) {
                    val npc = pool[i]
                    if (!npc.active) continue
                    resolveNpcVsStaticSolids(npc, cancelVelocity = true)
                    resolveNpcVsVehicles(npc, vehicles, 0f, impactScratch)
                    clampNpcBounds(npc)
                }
            } else {
                break
            }
        }

        lastSolveTimeMs = (System.nanoTime() - startNs) / 1_000_000f
    }

    /**
     * Resolves mutual Player-to-NPC collision after NPC movement (and handles gentle NPC yield
     * when the player brushes against a free-standing pedestrian). Returns the adjusted player position
     * guaranteed not to overlap any active NPC, vehicle OBB, or building wall.
     */
    fun resolvePlayerVsNpcs(
        playerPos: Vec3,
        playerVel: Vec3,
        playerRadius: Float,
        playerHeight: Float,
        pool: List<NpcInstance>,
        vehicles: List<VehicleInstance>,
        physics: PhysicsSystem?,
        vehicleColliders: List<OrientedBoxCollider> = emptyList()
    ): Vec3 {
        val minSep = playerRadius + spec.pedestrianRadiusMeters
        val targetSep = minSep + spec.separationPaddingMeters
        val nudgeShell = minSep + 0.08f
        var px = playerPos.x
        var pz = playerPos.z
        val py = playerPos.y
        var playerMoved = false

        repeat(2) {
            for (i in pool.indices) {
                val npc = pool[i]
                if (!npc.active) continue
                // Vertical overlap check (e.g., player jumping cleanly over or on bridge above)
                if (py >= npc.y + spec.pedestrianHeightMeters - spec.verticalOverlapToleranceMeters ||
                    py + playerHeight <= npc.y + spec.verticalOverlapToleranceMeters
                ) continue

                val dx = npc.x - px
                val dz = npc.z - pz
                val dSq = dx * dx + dz * dz
                if (dSq >= nudgeShell * nudgeShell) continue

                val dist = if (dSq > 1e-6f) sqrt(dSq) else 0f
                val nx = if (dist > 1e-4f) dx / dist else 1f
                val nz = if (dist > 1e-4f) dz / dist else 0f
                val anchored = isNpcAnchored(npc)

                if (dist < minSep) {
                    val push = targetSep - dist
                    if (anchored) {
                        px -= nx * push * spec.playerVsAnchoredNpcPushRatioPlayer
                        pz -= nz * push * spec.playerVsAnchoredNpcPushRatioPlayer
                        playerMoved = true
                    } else {
                        val oldNpcX = npc.x
                        val oldNpcZ = npc.z
                        npc.x += nx * push * spec.playerVsNpcPushRatioNpc
                        npc.z += nz * push * spec.playerVsNpcPushRatioNpc
                        // Clamp NPC against walls & vehicles; if NPC was pinned, player absorbs remaining overlap
                        resolveNpcVsStaticSolids(npc, cancelVelocity = true)
                        resolveNpcVsVehicles(npc, vehicles, 0f, impactScratch)
                        clampNpcBounds(npc)

                        val actualNpcShift = (npc.x - oldNpcX) * nx + (npc.z - oldNpcZ) * nz
                        val remainingPush = (targetSep - dist - actualNpcShift).coerceAtLeast(0f)
                        if (remainingPush > 0f) {
                            px -= nx * remainingPush
                            pz -= nz * remainingPush
                            playerMoved = true
                        }
                    }
                } else if (!anchored && npc.state != NpcBehaviorState.FLEE_DANGER &&
                    npc.state != NpcBehaviorState.RECOVER_IMPACT
                ) {
                    // Subtle realistic courtesy step-aside when player brushes past a standing/walking NPC
                    val approachDot = playerVel.x * nx + playerVel.z * nz
                    if (approachDot > 0.65f) {
                        val nudge = (approachDot * 0.025f).coerceAtMost(0.08f)
                        npc.x += nx * nudge
                        npc.z += nz * nudge
                        resolveNpcVsStaticSolids(npc, cancelVelocity = false)
                        resolveNpcVsVehicles(npc, vehicles, 0f, impactScratch)
                        clampNpcBounds(npc)
                    }
                }
            }
        }

        var result = Vec3(px, py, pz)
        if (playerMoved && physics != null) {
            result = physics.resolveStaticAndVehicleOverlapXZ(
                pos = result,
                radius = playerRadius,
                height = playerHeight,
                dynamicBoxes = vehicleColliders
            )
        }
        return result
    }

    /**
     * Computes smooth dynamic obstacle avoidance steering around vehicle OBBs (including
     * moving-vehicle velocity look-ahead) and nearby building walls/corners.
     */
    fun computeDynamicObstacleAvoidance(
        npc: NpcInstance,
        desiredX: Float,
        desiredZ: Float,
        vehicles: List<VehicleInstance>,
        out: PedestrianAvoidanceVector
    ) {
        out.reset()
        val npcRadius = spec.pedestrianRadiusMeters
        val avoidMargin = spec.vehicleAvoidanceMarginMeters
        val npcMinY = npc.y
        val npcMaxY = npc.y + spec.pedestrianHeightMeters

        // 1. Vehicle OBB surface avoidance with smooth tangent sliding
        for (i in vehicles.indices) {
            val v = vehicles[i]
            val profile = VehicleCollisionSpecs.forCategory(v.category)
            if (npcMaxY <= v.position.y + profile.minY - spec.verticalClearanceMarginMeters ||
                npcMinY >= v.position.y + profile.minY + profile.height + spec.verticalClearanceMarginMeters
            ) continue

            val vSpeed = sqrt(v.velocity.x * v.velocity.x + v.velocity.z * v.velocity.z)
            val leadSec = if (vSpeed > 1.0f) spec.movingVehicleLookaheadSec * 0.5f else 0f
            val predX = v.position.x + v.velocity.x * leadSec
            val predZ = v.position.z + v.velocity.z * leadSec

            val broadR = profile.halfLength + profile.halfWidth + npcRadius + avoidMargin + 0.6f
            val dx = npc.x - predX
            val dz = npc.z - predZ
            if (dx * dx + dz * dz > broadR * broadR) continue

            obbScratch.setFromVehicle(v.id, predX, v.position.y, predZ, v.yawDeg, profile)
            val clearance = obbScratch.signedClearanceXZ(npc.x, npc.z, npcRadius)
            if (clearance >= avoidMargin) continue

            val lx = obbScratch.worldToLocalX(npc.x, npc.z)
            val lz = obbScratch.worldToLocalZ(npc.x, npc.z)
            val clampedX = lx.coerceIn(-obbScratch.halfWidth, obbScratch.halfWidth)
            val clampedZ = lz.coerceIn(-obbScratch.halfLength, obbScratch.halfLength)
            var nLocalX = lx - clampedX
            var nLocalZ = lz - clampedZ
            val nLen = sqrt(nLocalX * nLocalX + nLocalZ * nLocalZ)
            if (nLen > 1e-4f) {
                nLocalX /= nLen
                nLocalZ /= nLen
            } else {
                nLocalX = if (lx >= 0f) 1f else -1f
                nLocalZ = 0f
            }

            val worldNx = nLocalX * obbScratch.cosYaw + nLocalZ * obbScratch.sinYaw
            val worldNz = -nLocalX * obbScratch.sinYaw + nLocalZ * obbScratch.cosYaw
            val weight = ((avoidMargin - clearance) / avoidMargin).coerceIn(0f, 1.35f)

            // Blend outward normal + tangent aligned with desired heading so NPC walks AROUND car cleanly
            val t1x = -worldNz
            val t1z = worldNx
            val tangentSign = if (t1x * desiredX + t1z * desiredZ >= 0f) 1f else -1f
            val tanX = t1x * tangentSign
            val tanZ = t1z * tangentSign

            out.steerX += (worldNx * 0.75f + tanX * 0.65f) * weight * spec.vehicleAvoidanceStrength
            out.steerZ += (worldNz * 0.75f + tanZ * 0.65f) * weight * spec.vehicleAvoidanceStrength
            if (clearance < 0.25f) out.blockedAhead = true
        }

        // 2. Short forward wall-feeler avoidance to guide pedestrians cleanly around building corners
        val probeDist = spec.wallAvoidanceProbeMeters
        val probeX = npc.x + desiredX * probeDist
        val probeZ = npc.z + desiredZ * probeDist
        val footStepY = npc.y + spec.maxStepUpMeters
        val headY = npc.y + spec.pedestrianHeightMeters

        synchronized(solidScratch) {
            world.spatialGrid.querySolidNearby(probeX, probeZ, npcRadius + 0.85f, solidScratch)
            for (i in solidScratch.indices) {
                val box = solidScratch[i]
                if (box.maxY <= footStepY || box.minY >= headY) continue
                val cx = probeX.coerceIn(box.minX, box.maxX)
                val cz = probeZ.coerceIn(box.minZ, box.maxZ)
                val rdx = probeX - cx
                val rdz = probeZ - cz
                val dSq = rdx * rdx + rdz * rdz
                val feelerR = npcRadius + 0.28f
                if (dSq < feelerR * feelerR) {
                    val dist = sqrt(dSq)
                    val nx: Float
                    val nz: Float
                    if (dist > 1e-4f) {
                        nx = rdx / dist
                        nz = rdz / dist
                    } else {
                        nx = -desiredZ
                        nz = desiredX
                    }
                    val t1x = -nz
                    val t1z = nx
                    val tSign = if (t1x * desiredX + t1z * desiredZ >= 0f) 1f else -1f
                    val w = ((feelerR - dist) / feelerR).coerceIn(0.25f, 1.0f)
                    out.steerX += (nx * 0.55f + t1x * tSign * 0.85f) * w * spec.wallAvoidanceStrength
                    out.steerZ += (nz * 0.55f + t1z * tSign * 0.85f) * w * spec.wallAvoidanceStrength
                    out.blockedAhead = true
                }
            }
        }
    }

    /**
     * Probes 6 candidate escape angles relative to current yaw against static walls, vehicle OBBs,
     * and deep water to pick a genuinely unobstructed heading for `RECOVER_STUCK`.
     */
    fun chooseUnobstructedEscapeYawDeg(
        npc: NpcInstance,
        vehicles: List<VehicleInstance>
    ): Float {
        val offsets = if (npc.stuckRecoveryAttempts % 2 == 0) {
            ESCAPE_OFFSETS_RIGHT_FIRST
        } else {
            ESCAPE_OFFSETS_LEFT_FIRST
        }
        val probeDist = 1.35f
        for (i in offsets.indices) {
            val candYaw = (npc.yawDeg + offsets[i] + 360f) % 360f
            val rad = Math.toRadians(candYaw.toDouble())
            val tx = npc.x + sin(rad).toFloat() * probeDist
            val tz = npc.z + cos(rad).toFloat() * probeDist
            if (isPointClearOfObstacles(tx, tz, npc.y, vehicles, margin = 0.12f)) {
                return candYaw
            }
        }
        return (npc.yawDeg + 180f) % 360f
    }

    /**
     * Checks whether a pedestrian circle at `(x, y, z)` is clear of buildings, deep water,
     * and all canonical vehicle OBBs. Used for smart stuck recovery and spawn validation.
     */
    fun isPointClearOfObstacles(
        x: Float,
        z: Float,
        y: Float,
        vehicles: List<VehicleInstance>,
        margin: Float = 0f
    ): Boolean {
        val limit = WorldManager.WORLD_HALF_EXTENT - 3f
        if (x < -limit || x > limit || z < -limit || z > limit) return false
        if (world.terrain.isDeepWaterBlocked(x, z, y)) return false

        val checkR = spec.pedestrianRadiusMeters + margin
        val footStepY = y + spec.maxStepUpMeters
        val headY = y + spec.pedestrianHeightMeters

        synchronized(solidScratch) {
            world.spatialGrid.querySolidNearby(x, z, checkR + 0.5f, solidScratch)
            for (i in solidScratch.indices) {
                val box = solidScratch[i]
                if (box.maxY <= footStepY || box.minY >= headY) continue
                val cx = x.coerceIn(box.minX, box.maxX)
                val cz = z.coerceIn(box.minZ, box.maxZ)
                val dx = x - cx
                val dz = z - cz
                if (dx * dx + dz * dz < checkR * checkR) return false
            }
        }

        for (i in vehicles.indices) {
            val v = vehicles[i]
            val profile = VehicleCollisionSpecs.forCategory(v.category)
            if (headY <= v.position.y + profile.minY - spec.verticalClearanceMarginMeters ||
                y >= v.position.y + profile.minY + profile.height + spec.verticalClearanceMarginMeters
            ) continue
            VehicleCollisionSpecs.buildCollider(v, obbScratch)
            if (obbScratch.intersectsCircleXZ(x, z, checkR + spec.vehicleClearancePaddingMeters)) {
                return false
            }
        }
        return true
    }

    /**
     * Fills a reusable list of [DynamicCapsuleCollider]s from active NPCs within broadphase range
     * of the player so [PhysicsSystem.moveCharacter] enforces anti-tunneling player-to-NPC collisions.
     */
    fun populatePlayerNearbyNpcColliders(
        playerPos: Vec3,
        pool: List<NpcInstance>,
        outList: MutableList<DynamicCapsuleCollider>,
        scratchPool: MutableList<DynamicCapsuleCollider>,
        maxRangeMeters: Float = 14f
    ): List<DynamicCapsuleCollider> {
        outList.clear()
        val maxRangeSq = maxRangeMeters * maxRangeMeters
        var idx = 0
        for (i in pool.indices) {
            val npc = pool[i]
            if (!npc.active) continue
            val dx = npc.x - playerPos.x
            val dz = npc.z - playerPos.z
            if (dx * dx + dz * dz > maxRangeSq) continue
            val cap = if (idx < scratchPool.size) {
                scratchPool[idx]
            } else {
                DynamicCapsuleCollider().also { scratchPool.add(it) }
            }
            cap.id = npc.npcId
            cap.x = npc.x
            cap.y = npc.y
            cap.z = npc.z
            cap.radius = spec.pedestrianRadiusMeters
            cap.height = spec.pedestrianHeightMeters
            cap.anchored = isNpcAnchored(npc)
            outList.add(cap)
            idx++
        }
        return outList
    }

    private fun clampNpcBounds(npc: NpcInstance) {
        val limit = WorldManager.WORLD_HALF_EXTENT - 3f
        if (!npc.x.isFinite() || !npc.z.isFinite()) {
            val safe = world.findNearestSafePosition(WorldManager.DEFAULT_SPAWN_POS)
            npc.x = safe.x
            npc.y = safe.y
            npc.z = safe.z
            npc.vx = 0f
            npc.vz = 0f
            npc.knockbackVx = 0f
            npc.knockbackVz = 0f
            return
        }
        npc.x = npc.x.coerceIn(-limit, limit)
        npc.z = npc.z.coerceIn(-limit, limit)
    }

    private fun rebuildSpatialGrid(pool: List<NpcInstance>) {
        cellBuckets.clear()
        usedBuckets = 0
        for (i in pool.indices) {
            val npc = pool[i]
            if (!npc.active) continue
            val key = packCell(cellCoord(npc.x), cellCoord(npc.z))
            var bucket = cellBuckets[key]
            if (bucket == null) {
                bucket = if (usedBuckets < bucketPool.size) {
                    bucketPool[usedBuckets].also { it.clear() }
                } else {
                    ArrayList<NpcInstance>(8).also { bucketPool.add(it) }
                }
                usedBuckets++
                cellBuckets[key] = bucket
            }
            bucket.add(npc)
        }
    }

    private fun cellCoord(v: Float): Int = floor(v / spec.crowdSpatialCellSizeMeters).toInt()

    private fun packCell(cx: Int, cz: Int): Long =
        (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)

    companion object {
        private val ESCAPE_OFFSETS_RIGHT_FIRST = floatArrayOf(60f, -60f, 110f, -110f, 155f, -155f)
        private val ESCAPE_OFFSETS_LEFT_FIRST = floatArrayOf(-60f, 60f, -110f, 110f, -155f, 155f)
    }
}
