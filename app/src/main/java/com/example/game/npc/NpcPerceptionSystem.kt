package com.example.game.npc

import com.example.game.math.Vec3
import com.example.game.vehicle.VehicleInstance
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reusable zero-allocation perception snapshot evaluated per NPC at staggered LOD intervals.
 */
class NpcPerceptionSnapshot {
    var playerDist: Float = 999f
    var playerApproachSpeed: Float = 0f
    var playerRunningNearby: Boolean = false
    var playerInVehicle: Boolean = false

    var nearestVehicleDist: Float = 999f
    var nearestVehicleSpeed: Float = 0f
    var nearestVehicleX: Float = 0f
    var nearestVehicleZ: Float = 0f
    var oncomingVehicleThreat: Boolean = false
    var oncomingVehicleIsPlayer: Boolean = false
    var hornHeardRecently: Boolean = false
    var hornFromPlayer: Boolean = false
    var hornOriginX: Float = 0f
    var hornOriginZ: Float = 0f

    // Crowd avoidance accumulation vector (XZ)
    var crowdSeparationX: Float = 0f
    var crowdSeparationZ: Float = 0f
    var nearbyPedestrianCount: Int = 0
    var blockingPedestrianAhead: Boolean = false
    var nearestPedX: Float = 0f
    var nearestPedZ: Float = 0f
    var nearestPedDist: Float = 999f

    fun clear() {
        playerDist = 999f
        playerApproachSpeed = 0f
        playerRunningNearby = false
        playerInVehicle = false

        nearestVehicleDist = 999f
        nearestVehicleSpeed = 0f
        nearestVehicleX = 0f
        nearestVehicleZ = 0f
        oncomingVehicleThreat = false
        oncomingVehicleIsPlayer = false
        hornHeardRecently = false
        hornFromPlayer = false
        hornOriginX = 0f
        hornOriginZ = 0f

        crowdSeparationX = 0f
        crowdSeparationZ = 0f
        nearbyPedestrianCount = 0
        blockingPedestrianAhead = false
        nearestPedX = 0f
        nearestPedZ = 0f
        nearestPedDist = 999f
    }
}

/**
 * Phase 3.1 Spatial Perception System:
 * - O(1) spatial hash grid for pedestrian-to-pedestrian proximity, personal space & yielding
 * - Player awareness (distance, approach speed, running, driving)
 * - Vehicle awareness (stationary obstacles, moving vehicles, oncoming trajectory threat, horn impulse)
 */
class NpcPerceptionSystem {
    private val cellSize = 12f
    private val grid = HashMap<Long, MutableList<NpcInstance>>(128)
    private val bucketPool = ArrayList<MutableList<NpcInstance>>(128)
    private var bucketPoolUsed = 0

    // Transient horn impulse broadcast from player vehicle
    private var hornActiveTimerSec: Float = 0f
    private var hornX: Float = 0f
    private var hornZ: Float = 0f
    private var hornRadiusMeters: Float = 26f
    private var hornIsFromPlayer: Boolean = true

    var queriesThisFrame: Int = 0
        private set

    fun notifyVehicleHorn(worldX: Float, worldZ: Float, radiusMeters: Float = 26f, fromPlayer: Boolean = true) {
        hornX = worldX
        hornZ = worldZ
        hornRadiusMeters = radiusMeters
        hornIsFromPlayer = fromPlayer
        hornActiveTimerSec = 1.1f
    }

    fun beginFrame(dt: Float, pool: List<NpcInstance>) {
        queriesThisFrame = 0
        if (hornActiveTimerSec > 0f) {
            hornActiveTimerSec = (hornActiveTimerSec - dt).coerceAtLeast(0f)
        }

        // Recycle spatial grid buckets without heap allocation
        grid.clear()
        for (i in 0 until bucketPoolUsed) {
            bucketPool[i].clear()
        }
        bucketPoolUsed = 0

        for (i in pool.indices) {
            val npc = pool[i]
            if (!npc.active) continue
            val key = packCell(floor(npc.x / cellSize).toInt(), floor(npc.z / cellSize).toInt())
            var bucket = grid[key]
            if (bucket == null) {
                bucket = if (bucketPoolUsed < bucketPool.size) {
                    bucketPool[bucketPoolUsed++]
                } else {
                    val created = ArrayList<NpcInstance>(8)
                    bucketPool.add(created)
                    bucketPoolUsed++
                    created
                }
                grid[key] = bucket
            }
            bucket.add(npc)
        }
    }

    fun evaluate(
        npc: NpcInstance,
        playerPos: Vec3,
        playerVel: Vec3,
        playerInVehicle: Boolean,
        vehicles: List<VehicleInstance>,
        out: NpcPerceptionSnapshot
    ) {
        out.clear()
        queriesThisFrame++

        // 1. Player awareness
        val pdx = playerPos.x - npc.x
        val pdz = playerPos.z - npc.z
        val pDistSq = pdx * pdx + pdz * pdz
        val pDist = sqrt(pDistSq)
        out.playerDist = pDist
        out.playerInVehicle = playerInVehicle
        if (pDist < 16f && pDist > 0.05f) {
            // Closing speed of player toward NPC (positive = player moving toward NPC)
            val invD = 1f / pDist
            val closing = -(playerVel.x * pdx + playerVel.z * pdz) * invD
            out.playerApproachSpeed = closing
            val playerHorizSpeed = sqrt(playerVel.x * playerVel.x + playerVel.z * playerVel.z)
            out.playerRunningNearby = !playerInVehicle && playerHorizSpeed > 4.2f && pDist < 8.5f
        }

        // 2. Vehicle horn event
        if (hornActiveTimerSec > 0f) {
            val hdx = hornX - npc.x
            val hdz = hornZ - npc.z
            if (hdx * hdx + hdz * hdz <= hornRadiusMeters * hornRadiusMeters) {
                out.hornHeardRecently = true
                out.hornFromPlayer = hornIsFromPlayer
                out.hornOriginX = hornX
                out.hornOriginZ = hornZ
            }
        }

        // 3. Nearby vehicles & oncoming trajectory check
        for (i in vehicles.indices) {
            val veh = vehicles[i]
            val vx = veh.position.x
            val vz = veh.position.z
            val vdx = vx - npc.x
            val vdz = vz - npc.z
            val vDistSq = vdx * vdx + vdz * vdz
            if (vDistSq > 30f * 30f) continue
            val vDist = sqrt(vDistSq)
            val vSpeed = abs(veh.forwardSpeedMps)
            if (vDist < out.nearestVehicleDist) {
                out.nearestVehicleDist = vDist
                out.nearestVehicleSpeed = vSpeed
                out.nearestVehicleX = vx
                out.nearestVehicleZ = vz
            }
            // Check if a moving vehicle is heading toward this pedestrian
            val personality = npc.identity.personality
            val cautiousLookFactor = 1.62f - personality.clampedConfidence * 0.34f
            if (vSpeed > 2.2f && vDist < 22f) {
                val vRad = Math.toRadians(veh.yawDeg.toDouble())
                val fwdX = sin(vRad).toFloat() * if (veh.forwardSpeedMps >= 0f) 1f else -1f
                val fwdZ = cos(vRad).toFloat() * if (veh.forwardSpeedMps >= 0f) 1f else -1f
                val toNpcX = npc.x - vx
                val toNpcZ = npc.z - vz
                val along = toNpcX * fwdX + toNpcZ * fwdZ
                val lookAhead = (vSpeed * cautiousLookFactor).coerceIn(6f, 23f)
                if (along > -1.0f && along < lookAhead) {
                    val lateral = abs(toNpcX * (-fwdZ) + toNpcZ * fwdX)
                    val safeCorridor = veh.category.halfWidth + 1.65f
                    if (lateral < safeCorridor) {
                        out.oncomingVehicleThreat = true
                        val pVehDx = vx - playerPos.x
                        val pVehDz = vz - playerPos.z
                        if (playerInVehicle && (pVehDx * pVehDx + pVehDz * pVehDz) < 6.25f) {
                            out.oncomingVehicleIsPlayer = true
                        }
                        out.nearestVehicleX = vx
                        out.nearestVehicleZ = vz
                        out.nearestVehicleSpeed = vSpeed
                        out.nearestVehicleDist = vDist
                    }
                }
            }
        }

        // 4. Crowd separation & yielding against nearby pedestrians (spatial grid neighborhood)
        val cx = floor(npc.x / cellSize).toInt()
        val cz = floor(npc.z / cellSize).toInt()
        val npcRad = Math.toRadians(npc.yawDeg.toDouble())
        val npcFwdX = sin(npcRad).toFloat()
        val npcFwdZ = cos(npcRad).toFloat()
        val personalSpace = npc.identity.personality.crowdPersonalSpaceMeters()

        for (gx in cx - 1..cx + 1) {
            for (gz in cz - 1..cz + 1) {
                val bucket = grid[packCell(gx, gz)] ?: continue
                for (k in bucket.indices) {
                    val other = bucket[k]
                    if (other.npcId == npc.npcId || !other.active) continue
                    val odx = npc.x - other.x
                    val odz = npc.z - other.z
                    val dSq = odx * odx + odz * odz
                    if (dSq > 4.2f * 4.2f) continue
                    val d = sqrt(dSq).coerceAtLeast(0.05f)
                    out.nearbyPedestrianCount++
                    if (d < out.nearestPedDist) {
                        out.nearestPedDist = d
                        out.nearestPedX = other.x
                        out.nearestPedZ = other.z
                    }

                    // Personal space separation force (personality-scaled bubble)
                    if (d < personalSpace) {
                        val push = ((personalSpace - d) / personalSpace)
                        val invD = 1f / d
                        // Deterministic gentle right-hand passing bias prevents symmetric head-on deadlocks
                        val rightBiasX = npcFwdZ * 0.28f
                        val rightBiasZ = -npcFwdX * 0.28f
                        out.crowdSeparationX += (odx * invD + rightBiasX) * push * 1.45f
                        out.crowdSeparationZ += (odz * invD + rightBiasZ) * push * 1.45f
                    }

                    // Detect if another pedestrian is directly blocking our forward lane
                    if (d < 2.2f) {
                        val toOtherX = (other.x - npc.x) / d
                        val toOtherZ = (other.z - npc.z) / d
                        val forwardDot = toOtherX * npcFwdX + toOtherZ * npcFwdZ
                        if (forwardDot > 0.62f) {
                            out.blockingPedestrianAhead = true
                        }
                    }
                }
            }
        }

        // Also treat player on foot as a soft personal-space neighbor so NPCs don't walk through player
        val playerPersonalSpace = (personalSpace - 0.10f).coerceIn(1.50f, 2.20f)
        if (!playerInVehicle && pDist < playerPersonalSpace && pDist > 0.05f) {
            val push = (playerPersonalSpace - pDist) / playerPersonalSpace
            val invD = 1f / pDist
            out.crowdSeparationX += (-pdx * invD) * push * 1.6f
            out.crowdSeparationZ += (-pdz * invD) * push * 1.6f
        }
    }

    private fun packCell(gx: Int, gz: Int): Long = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
}
