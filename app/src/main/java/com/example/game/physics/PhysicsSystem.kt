package com.example.game.physics

import com.example.game.math.AABB
import com.example.game.math.Vec3
import com.example.game.world.SpatialColliderGrid
import com.example.game.world.TerrainSystem
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

data class PhysicsMoveResult(
    val position: Vec3,
    val velocityY: Float,
    val grounded: Boolean,
    val hitWall: Boolean,
    val landedImpactSpeed: Float
)

/**
 * Deterministic 3D capsule/cylinder vs. AABB + Dynamic OBB (Vehicles) + Terrain heightfield solver:
 * - Spatial sector partitioning (O(1) local collider lookup across the 600m x 600m world)
 * - Smooth horizontal wall sliding (buildings, poles, containers, trees, guardrails, perimeter walls)
 * - Yaw-oriented vehicle OBB collision with anti-tunneling sub-stepping for walk, sprint, crouch & jump
 * - Automatic step-up over sidewalks/curbs & gentle hills (<= 0.34m) without stepping into vehicle hulls
 * - Walkable sloped terrain (Countryside rolling hills, Coastal sandy beach, elevated bridges & piers)
 * - Safe coastal shoreline deep-water boundary (blocks walking into deep ocean while allowing bridges & piers)
 * - Fast spatial raycast occlusion solver for third-person camera collision avoidance
 */
class PhysicsSystem(
    private val worldHalfExtent: Float = 296f,
    private val solidColliders: List<AABB>,
    private val walkableSurfaces: List<AABB>,
    private val terrain: TerrainSystem? = null,
    private val spatialGrid: SpatialColliderGrid? = null
) {
    companion object {
        const val GRAVITY = -22.5f
        const val MAX_STEP_UP = 0.34f
        const val GROUND_EPSILON = 0.04f
    }

    // Reusable scratch lists to keep hot-path collision allocations at zero
    private val nearbySolids = ArrayList<AABB>(64)
    private val rayCandidates = ArrayList<AABB>(64)

    @Volatile
    var lastCollisionTimeMs: Float = 0f
        private set

    fun getGroundHeightAt(x: Float, z: Float, currentFootY: Float): Float {
        var groundY = terrain?.sampleGroundHeight(x, z, currentFootY, MAX_STEP_UP) ?: 0f
        val walkables = spatialGrid?.queryWalkableAt(x, z) ?: walkableSurfaces
        for (i in walkables.indices) {
            val s = walkables[i]
            if (x >= s.minX && x <= s.maxX && z >= s.minZ && z <= s.maxZ) {
                if (s.maxY <= currentFootY + MAX_STEP_UP + 0.08f && s.maxY > groundY) {
                    groundY = s.maxY
                }
            }
        }
        return groundY
    }

    /**
     * Pushes a world position horizontally outside any overlapping dynamic OBB (e.g., parked vehicles)
     * when restoring an on-foot save or validating an exit spot.
     */
    fun resolveDynamicBoxOverlapXZ(
        pos: Vec3,
        radius: Float,
        dynamicBoxes: List<OrientedBoxCollider>,
        characterHeight: Float = 1.78f
    ): Vec3 {
        if (dynamicBoxes.isEmpty()) return pos
        var x = pos.x
        var z = pos.z
        val footY = pos.y
        val headY = pos.y + characterHeight
        val minBound = -worldHalfExtent + radius
        val maxBound = worldHalfExtent - radius

        repeat(3) {
            var moved = false
            for (i in dynamicBoxes.indices) {
                val box = dynamicBoxes[i]
                if (box.minY >= headY) continue
                if (box.allowRoofStand && footY >= box.maxY - VehicleCollisionSpecs.ROOF_LANDING_TOLERANCE) continue
                if (!box.allowRoofStand && footY >= box.maxY) continue

                val lx = box.worldToLocalX(x, z)
                val lz = box.worldToLocalZ(x, z)
                val clampedX = lx.coerceIn(-box.halfWidth, box.halfWidth)
                val clampedZ = lz.coerceIn(-box.halfLength, box.halfLength)
                val rlx = lx - clampedX
                val rlz = lz - clampedZ
                val distSq = rlx * rlx + rlz * rlz

                if (distSq < radius * radius) {
                    moved = true
                    var pushLocalX = 0f
                    var pushLocalZ = 0f
                    if (distSq > 1e-8f) {
                        val dist = sqrt(distSq)
                        val push = radius - dist + 0.002f
                        pushLocalX = (rlx / dist) * push
                        pushLocalZ = (rlz / dist) * push
                    } else {
                        val penNegX = lx + box.halfWidth
                        val penPosX = box.halfWidth - lx
                        val penNegZ = lz + box.halfLength
                        val penPosZ = box.halfLength - lz
                        val minPen = min(min(penNegX, penPosX), min(penNegZ, penPosZ))
                        when (minPen) {
                            penNegX -> pushLocalX = -(penNegX + radius + 0.002f)
                            penPosX -> pushLocalX = penPosX + radius + 0.002f
                            penNegZ -> pushLocalZ = -(penNegZ + radius + 0.002f)
                            else -> pushLocalZ = penPosZ + radius + 0.002f
                        }
                    }
                    x += pushLocalX * box.cosYaw + pushLocalZ * box.sinYaw
                    z += -pushLocalX * box.sinYaw + pushLocalZ * box.cosYaw
                }
            }
            if (!moved) return Vec3(x.coerceIn(minBound, maxBound), pos.y, z.coerceIn(minBound, maxBound))
        }
        return Vec3(x.coerceIn(minBound, maxBound), pos.y, z.coerceIn(minBound, maxBound))
    }

    /**
     * Pushes an on-foot character position cleanly outside any overlapping static building AABBs
     * and dynamic vehicle OBBs while enforcing world perimeter bounds.
     */
    fun resolveStaticAndVehicleOverlapXZ(
        pos: Vec3,
        radius: Float,
        height: Float = 1.78f,
        dynamicBoxes: List<OrientedBoxCollider> = emptyList()
    ): Vec3 {
        var x = pos.x
        var z = pos.z
        val footY = pos.y
        val headY = pos.y + height
        val minBound = -worldHalfExtent + radius
        val maxBound = worldHalfExtent - radius

        val activeSolids: List<AABB> = if (spatialGrid != null) {
            spatialGrid.querySolidNearby(x, z, radius + 2.5f, nearbySolids)
            nearbySolids
        } else {
            solidColliders
        }

        repeat(2) {
            for (i in activeSolids.indices) {
                val box = activeSolids[i]
                if (box.maxY <= footY + MAX_STEP_UP || box.minY >= headY) continue
                val closestX = x.coerceIn(box.minX, box.maxX)
                val closestZ = z.coerceIn(box.minZ, box.maxZ)
                val dx = x - closestX
                val dz = z - closestZ
                val distSq = dx * dx + dz * dz
                if (distSq < radius * radius) {
                    if (distSq > 1e-8f) {
                        val dist = sqrt(distSq)
                        val push = radius - dist + 0.002f
                        x += (dx / dist) * push
                        z += (dz / dist) * push
                    } else {
                        val penLeft = x - box.minX
                        val penRight = box.maxX - x
                        val penNear = z - box.minZ
                        val penFar = box.maxZ - z
                        val minPen = min(min(penLeft, penRight), min(penNear, penFar))
                        when (minPen) {
                            penLeft -> x = box.minX - radius - 0.002f
                            penRight -> x = box.maxX + radius + 0.002f
                            penNear -> z = box.minZ - radius - 0.002f
                            else -> z = box.maxZ + radius + 0.002f
                        }
                    }
                }
            }
        }

        val afterVehicles = resolveDynamicBoxOverlapXZ(
            pos = Vec3(x.coerceIn(minBound, maxBound), pos.y, z.coerceIn(minBound, maxBound)),
            radius = radius,
            dynamicBoxes = dynamicBoxes,
            characterHeight = height
        )
        return Vec3(
            afterVehicles.x.coerceIn(minBound, maxBound),
            pos.y,
            afterVehicles.z.coerceIn(minBound, maxBound)
        )
    }

    fun moveCharacter(
        currentPos: Vec3,
        horizontalVelocity: Vec3,
        currentVelocityY: Float,
        radius: Float,
        height: Float,
        dt: Float,
        dynamicBoxes: List<OrientedBoxCollider> = emptyList(),
        dynamicCapsules: List<DynamicCapsuleCollider> = emptyList()
    ): PhysicsMoveResult {
        val startNs = System.nanoTime()
        val safeDt = dt.coerceIn(0f, 0.05f)
        val totalDx = horizontalVelocity.x * safeDt
        val totalDz = horizontalVelocity.z * safeDt
        val totalDist = sqrt(totalDx * totalDx + totalDz * totalDz)

        // Sub-step horizontal motion when dynamic vehicle OBBs are present so high-speed sprinting
        // or jumping at low FPS (dt = 0.05s) cannot tunnel across narrow two-wheelers or fenders.
        val maxSubStep = min(
            VehicleCollisionSpecs.MAX_HORIZONTAL_SUBSTEP,
            (radius * 0.45f).coerceAtLeast(0.08f)
        )
        val subSteps = if ((dynamicBoxes.isEmpty() && dynamicCapsules.isEmpty()) || totalDist <= maxSubStep) {
            1
        } else {
            ceil(totalDist / maxSubStep).toInt().coerceIn(1, 8)
        }
        val stepDx = totalDx / subSteps
        val stepDz = totalDz / subSteps

        var x = currentPos.x
        var z = currentPos.z
        var hitWall = false

        val minBound = -worldHalfExtent + radius
        val maxBound = worldHalfExtent - radius

        // Gather local static colliders once across the full sweep midpoint
        val midX = currentPos.x + totalDx * 0.5f
        val midZ = currentPos.z + totalDz * 0.5f
        val activeSolids: List<AABB> = if (spatialGrid != null) {
            spatialGrid.querySolidNearby(midX, midZ, radius + 3.0f + totalDist * 0.5f, nearbySolids)
            nearbySolids
        } else {
            solidColliders
        }

        val footY = currentPos.y
        val headY = currentPos.y + height

        for (step in 0 until subSteps) {
            val prevStepX = x
            val prevStepZ = z
            x += stepDx
            z += stepDz

            // Clamp strictly inside world perimeter boundaries
            if (x < minBound) { x = minBound; hitWall = true }
            if (x > maxBound) { x = maxBound; hitWall = true }
            if (z < minBound) { z = minBound; hitWall = true }
            if (z > maxBound) { z = maxBound; hitWall = true }

            // Prevent walking into deep unwalkable ocean/marina water (unless elevated on pier/bridge!)
            if (terrain != null) {
                val probeFloor = getGroundHeightAt(x, z, footY)
                if (terrain.isDeepWaterBlocked(x, z, probeFloor)) {
                    // Allow sliding along shoreline axis that remains walkable
                    val tryXFloor = getGroundHeightAt(x, prevStepZ, footY)
                    val tryZFloor = getGroundHeightAt(prevStepX, z, footY)
                    val canMoveX = !terrain.isDeepWaterBlocked(x, prevStepZ, tryXFloor)
                    val canMoveZ = !terrain.isDeepWaterBlocked(prevStepX, z, tryZFloor)
                    if (canMoveX && !canMoveZ) {
                        z = prevStepZ
                    } else if (canMoveZ && !canMoveX) {
                        x = prevStepX
                    } else {
                        x = prevStepX
                        z = prevStepZ
                    }
                    hitWall = true
                }
            }

            // Resolve horizontal cylinder-vs-AABB & cylinder-vs-Vehicle OBB collisions (2 passes for crisp sliding)
            repeat(2) {
                for (i in activeSolids.indices) {
                    val box = activeSolids[i]
                    if (box.maxY <= footY + MAX_STEP_UP || box.minY >= headY) continue

                    val closestX = x.coerceIn(box.minX, box.maxX)
                    val closestZ = z.coerceIn(box.minZ, box.maxZ)
                    val dx = x - closestX
                    val dz = z - closestZ
                    val distSq = dx * dx + dz * dz

                    if (distSq < radius * radius) {
                        hitWall = true
                        if (distSq > 1e-8f) {
                            val dist = sqrt(distSq)
                            val push = radius - dist + 0.001f
                            x += (dx / dist) * push
                            z += (dz / dist) * push
                        } else {
                            val penLeft = x - box.minX
                            val penRight = box.maxX - x
                            val penNear = z - box.minZ
                            val penFar = box.maxZ - z
                            val minPen = min(min(penLeft, penRight), min(penNear, penFar))
                            when (minPen) {
                                penLeft -> x = box.minX - radius - 0.001f
                                penRight -> x = box.maxX + radius + 0.001f
                                penNear -> z = box.minZ - radius - 0.001f
                                else -> z = box.maxZ + radius + 0.001f
                            }
                        }
                    }
                }

                for (i in dynamicBoxes.indices) {
                    val box = dynamicBoxes[i]
                    if (box.minY >= headY) continue
                    // Allow stepping/landing onto walkable roofs only once feet clear the roofline;
                    // never apply pedestrian curb step-up to vehicle bumpers or doors.
                    if (box.allowRoofStand && footY >= box.maxY - VehicleCollisionSpecs.ROOF_LANDING_TOLERANCE) continue
                    if (!box.allowRoofStand && footY >= box.maxY) continue

                    // Fast broadphase rejection before local-space projection
                    val maxReach = box.halfLength + box.halfWidth + radius + 0.25f
                    val rawDx = x - box.centerX
                    val rawDz = z - box.centerZ
                    if (rawDx * rawDx + rawDz * rawDz > maxReach * maxReach) continue

                    val lx = rawDx * box.cosYaw - rawDz * box.sinYaw
                    val lz = rawDx * box.sinYaw + rawDz * box.cosYaw
                    val clampedX = lx.coerceIn(-box.halfWidth, box.halfWidth)
                    val clampedZ = lz.coerceIn(-box.halfLength, box.halfLength)
                    val rlx = lx - clampedX
                    val rlz = lz - clampedZ
                    val distSq = rlx * rlx + rlz * rlz

                    if (distSq < radius * radius) {
                        hitWall = true
                        var pushLocalX = 0f
                        var pushLocalZ = 0f
                        if (distSq > 1e-8f) {
                            val dist = sqrt(distSq)
                            val push = radius - dist + 0.001f
                            pushLocalX = (rlx / dist) * push
                            pushLocalZ = (rlz / dist) * push
                        } else {
                            val penNegX = lx + box.halfWidth
                            val penPosX = box.halfWidth - lx
                            val penNegZ = lz + box.halfLength
                            val penPosZ = box.halfLength - lz
                            val minPen = min(min(penNegX, penPosX), min(penNegZ, penPosZ))
                            when (minPen) {
                                penNegX -> pushLocalX = -(penNegX + radius + 0.001f)
                                penPosX -> pushLocalX = penPosX + radius + 0.001f
                                penNegZ -> pushLocalZ = -(penNegZ + radius + 0.001f)
                                else -> pushLocalZ = penPosZ + radius + 0.001f
                            }
                        }
                        x += pushLocalX * box.cosYaw + pushLocalZ * box.sinYaw
                        z += -pushLocalX * box.sinYaw + pushLocalZ * box.cosYaw
                    }
                }

                // Resolve horizontal player capsule vs. dynamic pedestrian/NPC capsules
                for (i in dynamicCapsules.indices) {
                    val cap = dynamicCapsules[i]
                    if (footY >= cap.y + cap.height - 0.10f || headY <= cap.y + 0.10f) continue
                    val minDist = radius + cap.radius
                    val dx = x - cap.x
                    val dz = z - cap.z
                    val distSq = dx * dx + dz * dz
                    if (distSq < minDist * minDist) {
                        hitWall = true
                        if (distSq > 1e-8f) {
                            val dist = sqrt(distSq)
                            val push = minDist - dist + 0.002f
                            x += (dx / dist) * push
                            z += (dz / dist) * push
                        } else {
                            x += minDist + 0.002f
                        }
                    }
                }
            }

            // Re-enforce perimeter after push-out
            x = x.coerceIn(minBound, maxBound)
            z = z.coerceIn(minBound, maxBound)
        }

        // Vertical integration & ground / hill / bridge / vehicle roof resolution
        var velY = currentVelocityY + GRAVITY * safeDt
        var y = currentPos.y + velY * safeDt

        var floorY = getGroundHeightAt(x, z, currentPos.y)
        for (i in activeSolids.indices) {
            val box = activeSolids[i]
            if (x + radius > box.minX && x - radius < box.maxX &&
                z + radius > box.minZ && z - radius < box.maxZ
            ) {
                if (currentPos.y >= box.maxY - MAX_STEP_UP && box.maxY > floorY) {
                    floorY = box.maxY
                }
            }
        }
        for (i in dynamicBoxes.indices) {
            val box = dynamicBoxes[i]
            if (!box.allowRoofStand) continue
            if (currentPos.y >= box.maxY - VehicleCollisionSpecs.ROOF_LANDING_TOLERANCE &&
                box.maxY > floorY &&
                box.intersectsCircleXZ(x, z, radius)
            ) {
                floorY = box.maxY
            }
        }

        var grounded = false
        var landedImpactSpeed = 0f
        val wasGroundedOnSlope = currentVelocityY == 0f && (currentPos.y - floorY) in -MAX_STEP_UP..0.38f

        if (y <= floorY + GROUND_EPSILON && velY <= 0f) {
            if (velY < -2.5f) {
                landedImpactSpeed = -velY
            }
            y = floorY
            velY = 0f
            grounded = true
        } else if (wasGroundedOnSlope && velY <= 0f) {
            // Smooth downhill terrain & bridge ramp hugging (prevents bouncing down slopes)
            y = floorY
            velY = 0f
            grounded = true
        } else if (y < floorY - 0.01f) {
            // Hard safety floor guarantee (never falls under terrain)
            y = floorY
            velY = 0f
            grounded = true
        }

        lastCollisionTimeMs = (System.nanoTime() - startNs) / 1_000_000f

        return PhysicsMoveResult(
            position = Vec3(x, y, z),
            velocityY = velY,
            grounded = grounded,
            hitWall = hitWall,
            landedImpactSpeed = landedImpactSpeed
        )
    }

    /**
     * Casts a ray from camera pivot toward desired camera eye position and returns
     * the safe unobstructed distance so the camera never clips through buildings or hills.
     */
    fun raycastCameraDistance(origin: Vec3, direction: Vec3, desiredDistance: Float, wallMargin: Float = 0.42f): Float {
        var nearest = desiredDistance
        val dir = direction.normalized()
        val candidates: List<AABB> = if (spatialGrid != null) {
            spatialGrid.queryRayCandidates(origin, dir, desiredDistance, rayCandidates)
            rayCandidates
        } else {
            solidColliders
        }
        for (i in candidates.indices) {
            val hitDist = candidates[i].rayIntersect(origin, dir, nearest)
            if (hitDist != null && hitDist < nearest) {
                nearest = hitDist
            }
        }
        // Also prevent camera from dipping below hillside terrain
        if (terrain != null) {
            val probeDist = if (nearest < desiredDistance) (nearest - wallMargin).coerceAtLeast(1.35f) else desiredDistance
            val camX = origin.x + dir.x * probeDist
            val camY = origin.y + dir.y * probeDist
            val camZ = origin.z + dir.z * probeDist
            val terrainY = terrain.sampleBaseTerrainHeight(camX, camZ) + 0.45f
            if (camY < terrainY && dir.y < 0f) {
                nearest = min(nearest, (probeDist * 0.65f).coerceAtLeast(1.5f))
            }
        }
        return if (nearest < desiredDistance) {
            (nearest - wallMargin).coerceAtLeast(1.35f)
        } else {
            desiredDistance
        }
    }
}
