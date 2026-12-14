package com.example.game.npc

import com.example.game.math.AABB
import com.example.game.math.MathUtil
import com.example.game.vehicle.VehicleInstance
import com.example.game.world.SectorId
import com.example.game.world.WorldManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase 3.1 Pedestrian Locomotion, Terrain Following, Obstacle Sliding & Safe Collision Controller.
 * Keeps every NPC grounded, smooth-turning, free of building/water clipping, and physically stable
 * during non-graphic vehicle contact.
 */
class NpcController(
    private val world: WorldManager,
    private val navSystem: NpcNavigationSystem
) {
    private val solidScratch = ArrayList<AABB>(24)
    private val npcRadius = 0.38f

    /**
     * Advances NPC position, smooth yaw, terrain elevation, collider sliding, and stuck tracking.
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

        if (!allowMove || targetSpeed <= 0.02f) {
            npc.vx = MathUtil.damp(npc.vx, 0f, 10f, safeDt)
            npc.vz = MathUtil.damp(npc.vz, 0f, 10f, safeDt)
            npc.horizontalSpeed = sqrt(npc.vx * npc.vx + npc.vz * npc.vz)
            npc.yawDeg = smoothYaw(npc.yawDeg, npc.targetYawDeg, 7.5f, safeDt)
            npc.stuckAccumulatorSec = (npc.stuckAccumulatorSec - safeDt * 2f).coerceAtLeast(0f)
            applyVehicleSafetyCheck(npc, vehicles)
            clampGroundAndBounds(npc)
            return false
        }

        // Combine navigation steering direction with crowd separation vector
        var steerX = desiredMoveX + perception.crowdSeparationX * 0.65f
        var steerZ = desiredMoveZ + perception.crowdSeparationZ * 0.65f

        // Add soft vehicle avoidance deflection for stationary/slow parked vehicles
        for (i in vehicles.indices) {
            val v = vehicles[i]
            val dx = npc.x - v.position.x
            val dz = npc.z - v.position.z
            val avoidR = maxOf(v.category.halfWidth, v.category.halfLength) + 1.35f
            val dSq = dx * dx + dz * dz
            if (dSq < avoidR * avoidR && dSq > 0.001f) {
                val d = sqrt(dSq)
                val w = (avoidR - d) / avoidR
                steerX += (dx / d) * w * 2.1f
                steerZ += (dz / d) * w * 2.1f
            }
        }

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

        val nextX = npc.x + npc.vx * safeDt
        val nextZ = npc.z + npc.vz * safeDt

        // Guard against walking into deep coastal/marina water
        val nextY = navSystem.sampleWalkableHeight(nextX, nextZ, preferElevated = npc.y > 0.6f)
        if (world.terrain.isDeepWaterBlocked(nextX, nextZ, nextY)) {
            npc.vx = -npc.vx * 0.4f
            npc.vz = -npc.vz * 0.4f
            npc.stuckAccumulatorSec += safeDt * 2.5f
        } else {
            npc.x = nextX
            npc.z = nextZ
        }

        resolveSolidBuildingSlide(npc)
        applyVehicleSafetyCheck(npc, vehicles)
        clampGroundAndBounds(npc)

        npc.horizontalSpeed = sqrt(npc.vx * npc.vx + npc.vz * npc.vz)
        npc.currentSector = SectorId.fromWorld(npc.x, npc.z)

        // Stuck detection: if intended to walk/jog/cross but barely moved over ~2.6 seconds
        val progDx = npc.x - npc.lastProgressX
        val progDz = npc.z - npc.lastProgressZ
        if (progDx * progDx + progDz * progDz > 0.70f * 0.70f) {
            npc.lastProgressX = npc.x
            npc.lastProgressZ = npc.z
            npc.stuckAccumulatorSec = 0f
            npc.stuckRecoveryAttempts = 0
        } else {
            npc.stuckAccumulatorSec += safeDt
        }
        return npc.stuckAccumulatorSec >= 2.6f
    }

    /**
     * Slides NPC circle smoothly out of any overlapping solid building or prop AABB.
     */
    private fun resolveSolidBuildingSlide(npc: NpcInstance) {
        synchronized(solidScratch) {
            world.spatialGrid.querySolidNearby(npc.x, npc.z, npcRadius + 1.2f, solidScratch)
            for (i in solidScratch.indices) {
                val box = solidScratch[i]
                if (box.maxY <= npc.y + 0.35f || box.minY >= npc.y + 1.85f) continue
                val cx = npc.x.coerceIn(box.minX, box.maxX)
                val cz = npc.z.coerceIn(box.minZ, box.maxZ)
                val dx = npc.x - cx
                val dz = npc.z - cz
                val dSq = dx * dx + dz * dz
                if (dSq < npcRadius * npcRadius) {
                    val dist = sqrt(dSq)
                    if (dist > 1e-4f) {
                        val push = npcRadius - dist + 0.01f
                        val nx = dx / dist
                        val nz = dz / dist
                        npc.x += nx * push
                        npc.z += nz * push
                        // Cancel velocity component going into the wall
                        val vn = npc.vx * nx + npc.vz * nz
                        if (vn < 0f) {
                            npc.vx -= nx * vn
                            npc.vz -= nz * vn
                        }
                    } else {
                        // Inside box center edge case: push toward nearest face
                        val toMinX = abs(npc.x - box.minX)
                        val toMaxX = abs(box.maxX - npc.x)
                        val toMinZ = abs(npc.z - box.minZ)
                        val toMaxZ = abs(box.maxZ - npc.z)
                        val m = minOf(toMinX, toMaxX, toMinZ, toMaxZ)
                        when (m) {
                            toMinX -> npc.x = box.minX - npcRadius - 0.02f
                            toMaxX -> npc.x = box.maxX + npcRadius + 0.02f
                            toMinZ -> npc.z = box.minZ - npcRadius - 0.02f
                            else -> npc.z = box.maxZ + npcRadius + 0.02f
                        }
                    }
                }
            }
        }
    }

    /**
     * Stable, non-graphic vehicle-vs-pedestrian collision handling:
     * - Low-speed bump: smoothly separates pedestrian to side & triggers cautious step back
     * - Faster vehicle impact: cleanly pushes pedestrian clear of vehicle hull, enters brief
     *   non-graphic RECOVER_IMPACT stumble & recovery without physics explosions or terrain fall-through.
     */
    private fun applyVehicleSafetyCheck(npc: NpcInstance, vehicles: List<VehicleInstance>) {
        for (i in vehicles.indices) {
            val v = vehicles[i]
            val vx = v.position.x
            val vz = v.position.z
            val dx = npc.x - vx
            val dz = npc.z - vz
            val maxR = maxOf(v.category.halfWidth, v.category.halfLength) + npcRadius + 0.45f
            if (dx * dx + dz * dz > maxR * maxR) continue

            // Transform NPC into vehicle local frame
            val rad = Math.toRadians(v.yawDeg.toDouble())
            val fwdX = sin(rad).toFloat()
            val fwdZ = cos(rad).toFloat()
            val rightX = fwdZ
            val rightZ = -fwdX

            val localRight = dx * rightX + dz * rightZ
            val localFwd = dx * fwdX + dz * fwdZ
            val halfW = v.category.halfWidth + npcRadius + 0.15f
            val halfL = v.category.halfLength + npcRadius + 0.15f

            if (abs(localRight) < halfW && abs(localFwd) < halfL) {
                // Push clear along shortest escape axis (prefer lateral clearance so pedestrian steps clear of hood)
                val penRight = halfW - abs(localRight)
                val penFwd = halfL - abs(localFwd)
                val signR = if (localRight >= 0f) 1f else -1f
                val signF = if (localFwd >= 0f) 1f else -1f

                if (penRight <= penFwd * 1.25f) {
                    val push = penRight + 0.25f
                    npc.x += rightX * signR * push
                    npc.z += rightZ * signR * push
                } else {
                    val push = penFwd + 0.25f
                    npc.x += fwdX * signF * push
                    npc.z += fwdZ * signF * push
                }

                val speed = abs(v.forwardSpeedMps)
                if (speed > 2.4f && npc.state != NpcBehaviorState.RECOVER_IMPACT) {
                    npc.threatSourceX = vx
                    npc.threatSourceZ = vz
                    npc.impactRecoveryTimerSec = if (speed > 7.5f) 1.55f else 0.95f
                    npc.vx = rightX * signR * (1.8f + (speed * 0.15f).coerceAtMost(2.2f))
                    npc.vz = rightZ * signR * (1.8f + (speed * 0.15f).coerceAtMost(2.2f))
                    npc.transitionState(NpcBehaviorState.RECOVER_IMPACT, npc.impactRecoveryTimerSec)
                    npc.reservedActivity?.release(npc.npcId)
                    npc.reservedActivity = null
                    npc.path.clear()
                } else if (speed > 0.6f && npc.state != NpcBehaviorState.FLEE_DANGER && npc.state != NpcBehaviorState.RECOVER_IMPACT) {
                    npc.threatSourceX = vx
                    npc.threatSourceZ = vz
                    npc.transitionState(NpcBehaviorState.REACT_VEHICLE, 1.3f)
                }
            }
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
