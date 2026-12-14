package com.example.game.physics

import com.example.game.math.AABB
import com.example.game.math.Vec3
import com.example.game.world.SpatialColliderGrid
import com.example.game.world.TerrainSystem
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
 * Deterministic 3D capsule/cylinder vs. AABB + Terrain heightfield collision solver:
 * - Spatial sector partitioning (O(1) local collider lookup across the 600m x 600m world)
 * - Smooth horizontal wall sliding (buildings, poles, containers, trees, guardrails, perimeter walls)
 * - Automatic step-up over sidewalks/curbs & gentle hills (<= 0.34m)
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

    fun moveCharacter(
        currentPos: Vec3,
        horizontalVelocity: Vec3,
        currentVelocityY: Float,
        radius: Float,
        height: Float,
        dt: Float
    ): PhysicsMoveResult {
        val startNs = System.nanoTime()
        val safeDt = dt.coerceIn(0f, 0.05f)
        var x = currentPos.x + horizontalVelocity.x * safeDt
        var z = currentPos.z + horizontalVelocity.z * safeDt
        var hitWall = false

        // Clamp strictly inside world perimeter boundaries
        val minBound = -worldHalfExtent + radius
        val maxBound = worldHalfExtent - radius
        if (x < minBound) { x = minBound; hitWall = true }
        if (x > maxBound) { x = maxBound; hitWall = true }
        if (z < minBound) { z = minBound; hitWall = true }
        if (z > maxBound) { z = maxBound; hitWall = true }

        // Prevent walking into deep unwalkable ocean/marina water (unless elevated on pier/bridge!)
        if (terrain != null) {
            val probeFloor = getGroundHeightAt(x, z, currentPos.y)
            if (terrain.isDeepWaterBlocked(x, z, probeFloor)) {
                // Allow sliding along shoreline axis that remains walkable
                val tryXFloor = getGroundHeightAt(x, currentPos.z, currentPos.y)
                val tryZFloor = getGroundHeightAt(currentPos.x, z, currentPos.y)
                val canMoveX = !terrain.isDeepWaterBlocked(x, currentPos.z, tryXFloor)
                val canMoveZ = !terrain.isDeepWaterBlocked(currentPos.x, z, tryZFloor)
                if (canMoveX && !canMoveZ) {
                    z = currentPos.z
                } else if (canMoveZ && !canMoveX) {
                    x = currentPos.x
                } else {
                    x = currentPos.x
                    z = currentPos.z
                }
                hitWall = true
            }
        }

        // Gather only local colliders via spatial sector grid when available
        val activeSolids: List<AABB> = if (spatialGrid != null) {
            spatialGrid.querySolidNearby(x, z, radius + 3.0f, nearbySolids)
            nearbySolids
        } else {
            solidColliders
        }

        // Resolve horizontal cylinder-vs-AABB collisions (2 passes for crisp corner sliding)
        val footY = currentPos.y
        val headY = currentPos.y + height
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
        }

        // Re-enforce perimeter after push-out
        x = x.coerceIn(minBound, maxBound)
        z = z.coerceIn(minBound, maxBound)

        // Vertical integration & ground / hill / bridge resolution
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
