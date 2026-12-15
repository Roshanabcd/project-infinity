package com.example.game.npc

import com.example.game.math.MathUtil
import com.example.game.physics.PedestrianAvoidanceVector
import com.example.game.physics.PedestrianCollisionSolver
import com.example.game.physics.PedestrianVehicleImpactResult
import com.example.game.vehicle.VehicleInstance
import com.example.game.world.SectorId
import com.example.game.world.WorldManager
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase 3.1 / 3.3.4-R4 Pedestrian Locomotion, Terrain Following, Sub-Stepped Obstacle Sliding,
 * Dynamic Avoidance & Safe Impact Recovery Controller.
 *
 * Keeps every NPC grounded, smooth-turning, free of building/wall/water/vehicle clipping,
 * and physically stable during speed- and direction-dependent non-graphic vehicle impacts.
 */
class NpcController(
    private val world: WorldManager,
    private val navSystem: NpcNavigationSystem,
    val collisionSolver: PedestrianCollisionSolver = PedestrianCollisionSolver(world)
) {
    private val avoidanceScratch = PedestrianAvoidanceVector()
    private val impactScratch = PedestrianVehicleImpactResult()

    /**
     * Advances NPC position, smooth yaw, terrain elevation, sub-stepped collider sliding,
     * dynamic obstacle avoidance, grounded knockback deceleration, and stuck tracking.
     * Returns true if the NPC appears stuck while trying to move (triggers RECOVER_STUCK in AI).
     */
    fun stepMovement(
        npc: NpcInstance,
        dt: Float,
        desiredMoveX: Float,
        desiredMoveZ: Float,
        targetSpeed: Float,
        perception: NpcPerceptionSnapshot,
        vehicles: List<VehicleInstance>,
        allowMove: Boolean
    ): Boolean {
        val safeDt = dt.coerceIn(0f, 0.05f)
        if (safeDt <= 0f) return false

        // Smooth fade-in on spawn so newly spawned NPCs never harshly pop
        if (npc.fadeAlpha < 1f) {
            npc.fadeAlpha = (npc.fadeAlpha + safeDt * 2.2f).coerceAtMost(1f)
        }

        // Phase 3.3.4-R4: Integrate grounded knockback deceleration during RECOVER_IMPACT
        val knockbackSpeedSq = npc.knockbackVx * npc.knockbackVx + npc.knockbackVz * npc.knockbackVz
        if (npc.state == NpcBehaviorState.RECOVER_IMPACT || knockbackSpeedSq > 0.01f) {
            stepKnockbackSlide(npc, safeDt, vehicles)
            npc.yawDeg = smoothYaw(npc.yawDeg, npc.targetYawDeg, 7.5f, safeDt)
            npc.stuckAccumulatorSec = 0f
            return false
        }

        if (!allowMove || targetSpeed <= 0.02f) {
            npc.vx = MathUtil.damp(npc.vx, 0f, 10f, safeDt)
            npc.vz = MathUtil.damp(npc.vz, 0f, 10f, safeDt)
            npc.horizontalSpeed = sqrt(npc.vx * npc.vx + npc.vz * npc.vz)
            npc.yawDeg = smoothYaw(npc.yawDeg, npc.targetYawDeg, 7.5f, safeDt)
            npc.stuckAccumulatorSec = (npc.stuckAccumulatorSec - safeDt * 2f).coerceAtLeast(0f)
            collisionSolver.resolveNpcVsVehicles(npc, vehicles, safeDt, impactScratch)
            collisionSolver.resolveNpcVsStaticSolids(npc, cancelVelocity = true)
            clampGroundAndBounds(npc)
            return false
        }

        // Combine navigation steering, crowd separation, and dynamic OBB + wall feeler avoidance
        collisionSolver.computeDynamicObstacleAvoidance(
            npc = npc,
            desiredX = desiredMoveX,
            desiredZ = desiredMoveZ,
            vehicles = vehicles,
            out = avoidanceScratch
        )
        val steerX = desiredMoveX + perception.crowdSeparationX * 0.72f + avoidanceScratch.steerX
        val steerZ = desiredMoveZ + perception.crowdSeparationZ * 0.72f + avoidanceScratch.steerZ

        val steerLen = sqrt(steerX * steerX + steerZ * steerZ)
        val dirX: Float
        val dirZ: Float
        if (steerLen > 0.02f) {
            dirX = steerX / steerLen
            dirZ = steerZ / steerLen
            npc.targetYawDeg = Math.toDegrees(atan2(dirX.toDouble(), dirZ.toDouble())).toFloat()
        } else {
            dirX = sin(Math.toRadians(npc.yawDeg.toDouble())).toFloat()
            dirZ = cos(Math.toRadians(npc.yawDeg.toDouble())).toFloat()
        }

        npc.yawDeg = smoothYaw(npc.yawDeg, npc.targetYawDeg, 8.5f, safeDt)

        val accel = if (targetSpeed > npc.horizontalSpeed) 6.5f else 9.0f
        val desiredVx = dirX * targetSpeed
        val desiredVz = dirZ * targetSpeed
        npc.vx = MathUtil.damp(npc.vx, desiredVx, accel, safeDt)
        npc.vz = MathUtil.damp(npc.vz, desiredVz, accel, safeDt)

        // Sub-step horizontal displacement (<= 0.16 m per sub-step) so pedestrians never tunnel walls or vehicles
        integrateSubSteppedHorizontal(npc, npc.vx, npc.vz, safeDt, vehicles, isKnockback = false)

        npc.horizontalSpeed = sqrt(npc.vx * npc.vx + npc.vz * npc.vz)
        npc.currentSector = SectorId.fromWorld(npc.x, npc.z)

        // Stuck detection: if intended to walk/jog/cross but made insufficient progress over stuckTimeoutSec
        val progDx = npc.x - npc.lastProgressX
        val progDz = npc.z - npc.lastProgressZ
        val progressMin = collisionSolver.spec.stuckProgressThresholdMeters
        if (progDx * progDx + progDz * progDz > progressMin * progressMin) {
            npc.lastProgressX = npc.x
            npc.lastProgressZ = npc.z
            npc.stuckAccumulatorSec = 0f
            npc.stuckRecoveryAttempts = 0
            npc.hasEscapeHeading = false
        } else {
            npc.stuckAccumulatorSec += safeDt
        }
        return npc.stuckAccumulatorSec >= collisionSolver.spec.stuckTimeoutSec
    }

    /**
     * Picks an unobstructed escape heading for `RECOVER_STUCK` by probing candidate angles
     * against nearby walls, parked/moving vehicle OBBs, and deep water.
     */
    fun chooseUnobstructedEscapeYawDeg(
        npc: NpcInstance,
        vehicles: List<VehicleInstance>
    ): Float = collisionSolver.chooseUnobstructedEscapeYawDeg(npc, vehicles)

    /**
     * Cleanly relocates a persistently trapped NPC to the nearest unobstructed sidewalk node
     * after exhausting normal stuck recovery attempts.
     */
    fun relocateStuckNpcSafely(
        npc: NpcInstance,
        vehicles: List<VehicleInstance>
    ): Boolean {
        val nearest = navSystem.findNearestNode(npc.x, npc.z)
        if (nearest != null && collisionSolver.isPointClearOfObstacles(
                nearest.position.x, nearest.position.z, nearest.position.y, vehicles, margin = 0.08f
            )
        ) {
            npc.x = nearest.position.x
            npc.y = nearest.position.y
            npc.z = nearest.position.z
            npc.vx = 0f
            npc.vz = 0f
            npc.knockbackVx = 0f
            npc.knockbackVz = 0f
            npc.lastProgressX = npc.x
            npc.lastProgressZ = npc.z
            npc.stuckAccumulatorSec = 0f
            npc.stuckRecoveryAttempts = 0
            npc.hasEscapeHeading = false
            npc.currentSector = SectorId.fromWorld(npc.x, npc.z)
            return true
        }
        val safe = world.findNearestSafePosition(npc.positionVec())
        npc.x = safe.x
        npc.y = safe.y
        npc.z = safe.z
        npc.vx = 0f
        npc.vz = 0f
        npc.knockbackVx = 0f
        npc.knockbackVz = 0f
        npc.lastProgressX = npc.x
        npc.lastProgressZ = npc.z
        npc.stuckAccumulatorSec = 0f
        npc.stuckRecoveryAttempts = 0
        npc.hasEscapeHeading = false
        npc.currentSector = SectorId.fromWorld(npc.x, npc.z)
        return true
    }

    private fun stepKnockbackSlide(
        npc: NpcInstance,
        safeDt: Float,
        vehicles: List<VehicleInstance>
    ) {
        val speed = sqrt(npc.knockbackVx * npc.knockbackVx + npc.knockbackVz * npc.knockbackVz)
        if (speed > 0.05f) {
            integrateSubSteppedHorizontal(npc, npc.knockbackVx, npc.knockbackVz, safeDt, vehicles, isKnockback = true)
            val decel = collisionSolver.spec.knockbackFrictionDecelMps2 * safeDt
            val newSpeed = (speed - decel).coerceAtLeast(0f)
            val ratio = if (speed > 1e-4f) newSpeed / speed else 0f
            npc.knockbackVx *= ratio
            npc.knockbackVz *= ratio
            npc.vx = npc.knockbackVx
            npc.vz = npc.knockbackVz
            npc.horizontalSpeed = newSpeed
        } else {
            npc.knockbackVx = 0f
            npc.knockbackVz = 0f
            npc.vx = 0f
            npc.vz = 0f
            npc.horizontalSpeed = 0f
            collisionSolver.resolveNpcVsVehicles(npc, vehicles, safeDt, impactScratch)
            collisionSolver.resolveNpcVsStaticSolids(npc, cancelVelocity = true)
            clampGroundAndBounds(npc)
        }
        npc.currentSector = SectorId.fromWorld(npc.x, npc.z)
    }

    private fun integrateSubSteppedHorizontal(
        npc: NpcInstance,
        velX: Float,
        velZ: Float,
        safeDt: Float,
        vehicles: List<VehicleInstance>,
        isKnockback: Boolean
    ) {
        val totalDx = velX * safeDt
        val totalDz = velZ * safeDt
        val totalDist = sqrt(totalDx * totalDx + totalDz * totalDz)
        val maxSubStep = collisionSolver.spec.maxHorizontalSubStepMeters
        val subSteps = if (totalDist <= maxSubStep) {
            1
        } else {
            ceil(totalDist / maxSubStep).toInt().coerceIn(1, collisionSolver.spec.maxSubStepsPerFrame)
        }
        val subDt = safeDt / subSteps
        val stepDx = totalDx / subSteps
        val stepDz = totalDz / subSteps

        for (s in 0 until subSteps) {
            val prevX = npc.x
            val prevZ = npc.z
            val nextX = prevX + stepDx
            val nextZ = prevZ + stepDz

            // Guard against walking or being knocked into deep coastal/marina water
            val nextY = navSystem.sampleWalkableHeight(nextX, nextZ, preferElevated = npc.y > 0.6f)
            if (world.terrain.isDeepWaterBlocked(nextX, nextZ, nextY)) {
                val tryXFloor = navSystem.sampleWalkableHeight(nextX, prevZ, preferElevated = npc.y > 0.6f)
                val tryZFloor = navSystem.sampleWalkableHeight(prevX, nextZ, preferElevated = npc.y > 0.6f)
                val canX = !world.terrain.isDeepWaterBlocked(nextX, prevZ, tryXFloor)
                val canZ = !world.terrain.isDeepWaterBlocked(prevX, nextZ, tryZFloor)
                if (canX && !canZ) {
                    npc.x = nextX
                } else if (canZ && !canX) {
                    npc.z = nextZ
                } else if (isKnockback) {
                    npc.knockbackVx = 0f
                    npc.knockbackVz = 0f
                } else {
                    npc.vx = -npc.vx * 0.4f
                    npc.vz = -npc.vz * 0.4f
                    npc.stuckAccumulatorSec += subDt * 2.2f
                }
            } else {
                npc.x = nextX
                npc.z = nextZ
            }

            // Static solids -> Vehicles -> Static solids invariant so vehicles never shove NPCs into walls
            collisionSolver.resolveNpcVsStaticSolids(npc, cancelVelocity = true)
            collisionSolver.resolveNpcVsVehicles(npc, vehicles, subDt, impactScratch)
            clampGroundAndBounds(npc)
        }
    }

    private fun clampGroundAndBounds(npc: NpcInstance) {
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
        val groundY = navSystem.sampleWalkableHeight(npc.x, npc.z, preferElevated = npc.y > 0.6f)
        npc.y = if (groundY.isFinite()) groundY else 0f
    }

    private fun smoothYaw(currentDeg: Float, targetDeg: Float, speed: Float, dt: Float): Float {
        var delta = ((targetDeg - currentDeg + 540f) % 360f) - 180f
        if (delta < -180f) delta += 360f
        val step = (1f - kotlin.math.exp(-speed * dt)).coerceIn(0f, 1f)
        return (currentDeg + delta * step + 360f) % 360f
    }
}
