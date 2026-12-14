package com.example.game.traffic

import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import kotlin.math.sqrt

/**
 * 4-tier simulation and rendering LOD manager + camera frustum culler for autonomous traffic.
 *
 * Uses the exact engine camera forward convention (`fwd = (+sin(yaw), +cos(yaw))`).
 * - NEAR (<= 55m): Full VehiclePhysicsSystem, seated NPC driver, shadows, wheel suspension, 60Hz AI.
 * - MEDIUM (<= 115m): Smooth kinematic physics, seated NPC driver, wheels/lights, 30Hz AI.
 * - FAR (<= 215m): Low-poly LOD1 vehicle proxy, 15Hz AI, no shadows/driver draw.
 * - INACTIVE (> 215m or far off-camera): Lightweight cruise/despawn eligible.
 */
class TrafficLodManager {
    companion object {
        const val NEAR_MAX_DIST = 55f
        const val MEDIUM_MAX_DIST = 115f
        const val FAR_MAX_DIST = 215f
        const val FRUSTUM_NEAR_ALWAYS_VISIBLE = 16f
        const val FRUSTUM_COS_HALF_FOV = 0.28f // generous ~73 deg half-angle to avoid edge pop-in
    }

    /**
     * Updates `distanceToPlayer`, `visibleInFrustum`, and `lodLevel` across the pooled traffic entities.
     * Writes counts into `outCounts`: `[0]=visible, [1]=near, [2]=medium, [3]=far`.
     */
    fun updateLodLevels(
        pool: List<TrafficVehicleEntity>,
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        maxNearPhysicsVehicles: Int,
        outCounts: IntArray
    ) {
        outCounts[0] = 0
        outCounts[1] = 0
        outCounts[2] = 0
        outCounts[3] = 0

        val camFwdX = MathUtil.sinDeg(cameraYawDeg)
        val camFwdZ = MathUtil.cosDeg(cameraYawDeg)

        // First compute distance & frustum visibility for all active entities
        for (i in pool.indices) {
            val e = pool[i]
            if (!e.active) {
                e.lodLevel = TrafficLodLevel.INACTIVE
                e.visibleInFrustum = false
                continue
            }

            val vPos = e.vehicle.position
            val pdx = vPos.x - playerPos.x
            val pdz = vPos.z - playerPos.z
            val distPlayer = sqrt(pdx * pdx + pdz * pdz)
            e.distanceToPlayer = distPlayer

            val cdx = vPos.x - cameraPos.x
            val cdz = vPos.z - cameraPos.z
            val distCam = sqrt(cdx * cdx + cdz * cdz)
            val inFrustum = if (distCam <= FRUSTUM_NEAR_ALWAYS_VISIBLE) {
                true
            } else if (distCam > FAR_MAX_DIST) {
                false
            } else {
                val dot = (cdx * camFwdX + cdz * camFwdZ) / distCam.coerceAtLeast(0.01f)
                dot >= FRUSTUM_COS_HALF_FOV
            }
            e.visibleInFrustum = inFrustum
            if (inFrustum) outCounts[0]++

            e.lodLevel = when {
                distPlayer <= NEAR_MAX_DIST -> TrafficLodLevel.NEAR
                distPlayer <= MEDIUM_MAX_DIST -> TrafficLodLevel.MEDIUM
                distPlayer <= FAR_MAX_DIST -> TrafficLodLevel.FAR
                else -> TrafficLodLevel.INACTIVE
            }
        }

        // Enforce strict mobile CPU budget cap on NEAR full-physics vehicles (keep the closest ones NEAR)
        var nearCount = 0
        for (i in pool.indices) {
            if (pool[i].active && pool[i].lodLevel == TrafficLodLevel.NEAR) nearCount++
        }
        if (nearCount > maxNearPhysicsVehicles) {
            val nearIndices = pool.indices
                .filter { pool[it].active && pool[it].lodLevel == TrafficLodLevel.NEAR }
                .sortedBy { pool[it].distanceToPlayer }
            for (k in maxNearPhysicsVehicles until nearIndices.size) {
                pool[nearIndices[k]].lodLevel = TrafficLodLevel.MEDIUM
            }
        }

        for (i in pool.indices) {
            val e = pool[i]
            if (!e.active) continue
            when (e.lodLevel) {
                TrafficLodLevel.NEAR -> outCounts[1]++
                TrafficLodLevel.MEDIUM -> outCounts[2]++
                TrafficLodLevel.FAR -> outCounts[3]++
                TrafficLodLevel.INACTIVE -> Unit
            }
        }
    }
}
