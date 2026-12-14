package com.example.game.npc

import com.example.game.math.Vec3
import com.example.game.settings.QualityTier
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase 3.1 4-Tier NPC Level-of-Detail & Frustum Visibility Manager:
 * - NEAR_HIGH: Full skeletal animation every frame, head tracking, accessories, dynamic shadows
 * - MID_MEDIUM: Reduced skeletal evaluation cadence (every 2 frames), simplified shadows
 * - FAR_LOW: Lightweight proxy rendering + coarse AI tick rate (every 4 frames)
 * - INACTIVE_OFFSCREEN: Very low-rate background simulation, zero GPU rendering
 * Applies hysteresis margins to avoid LOD flickering/popping at tier boundaries.
 */
class NpcLodManager {

    data class LodThresholds(
        val nearDist: Float,
        val midDist: Float,
        val farDist: Float,
        val maxNearFullAnimators: Int,
        val allowShadows: Boolean
    )

    fun computeThresholds(
        detailLevel: QualityTier,
        shadowQuality: QualityTier
    ): LodThresholds {
        val near = when (detailLevel) {
            QualityTier.LOW -> 20f
            QualityTier.MEDIUM -> 28f
            QualityTier.HIGH -> 36f
            QualityTier.ULTRA -> 44f
        }
        val mid = when (detailLevel) {
            QualityTier.LOW -> 48f
            QualityTier.MEDIUM -> 64f
            QualityTier.HIGH -> 80f
            QualityTier.ULTRA -> 96f
        }
        val far = when (detailLevel) {
            QualityTier.LOW -> 88f
            QualityTier.MEDIUM -> 112f
            QualityTier.HIGH -> 132f
            QualityTier.ULTRA -> 148f
        }
        val maxAnim = when (detailLevel) {
            QualityTier.LOW -> 8
            QualityTier.MEDIUM -> 14
            QualityTier.HIGH -> 22
            QualityTier.ULTRA -> 28
        }
        return LodThresholds(
            nearDist = near,
            midDist = mid,
            farDist = far,
            maxNearFullAnimators = maxAnim,
            allowShadows = shadowQuality != QualityTier.LOW
        )
    }

    /**
     * Updates distance, camera frustum cone visibility, and 4-tier LOD assignment for all active NPCs.
     * Returns counts (visibleCount, nearCount, midCount, farCount) packed into an IntArray(4).
     */
    fun updateLodLevels(
        pool: List<NpcInstance>,
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        thresholds: LodThresholds,
        outCounts: IntArray
    ) {
        outCounts[0] = 0 // visible
        outCounts[1] = 0 // near
        outCounts[2] = 0 // mid
        outCounts[3] = 0 // far

        // Forward direction of camera in XZ (matches CameraManager yaw convention: forward = (+sin, +cos))
        val camRad = Math.toRadians(cameraYawDeg.toDouble())
        val camFwdX = sin(camRad).toFloat()
        val camFwdZ = cos(camRad).toFloat()

        val hysteresis = 2.5f
        for (i in pool.indices) {
            val npc = pool[i]
            if (!npc.active) continue

            val pdx = npc.x - playerPos.x
            val pdz = npc.z - playerPos.z
            val dist = sqrt(pdx * pdx + pdz * pdz)
            npc.distanceToPlayer = dist

            // Camera visibility check (generous horizontal cone ~72 deg half-angle + 9m close bubble)
            val cdx = npc.x - cameraPos.x
            val cdz = npc.z - cameraPos.z
            val cDist = sqrt(cdx * cdx + cdz * cdz)
            val inView = if (cDist < 9.5f) {
                true
            } else if (cDist > thresholds.farDist + 8f) {
                false
            } else {
                val dot = (cdx * camFwdX + cdz * camFwdZ) / cDist.coerceAtLeast(0.01f)
                dot > 0.22f
            }
            npc.isInCameraFrustum = inView

            val prev = npc.lodLevel
            val nearCut = if (prev == NpcLodLevel.NEAR_HIGH) thresholds.nearDist + hysteresis else thresholds.nearDist
            val midCut = if (prev == NpcLodLevel.MID_MEDIUM) thresholds.midDist + hysteresis else thresholds.midDist
            val farCut = if (prev == NpcLodLevel.FAR_LOW) thresholds.farDist + hysteresis else thresholds.farDist

            val assigned = when {
                !inView && dist > 22f -> NpcLodLevel.INACTIVE_OFFSCREEN
                dist <= nearCut -> NpcLodLevel.NEAR_HIGH
                dist <= midCut -> NpcLodLevel.MID_MEDIUM
                dist <= farCut -> NpcLodLevel.FAR_LOW
                else -> NpcLodLevel.INACTIVE_OFFSCREEN
            }
            npc.lodLevel = assigned

            if (inView && assigned != NpcLodLevel.INACTIVE_OFFSCREEN) {
                outCounts[0]++
                when (assigned) {
                    NpcLodLevel.NEAR_HIGH -> outCounts[1]++
                    NpcLodLevel.MID_MEDIUM -> outCounts[2]++
                    NpcLodLevel.FAR_LOW -> outCounts[3]++
                    NpcLodLevel.INACTIVE_OFFSCREEN -> {}
                }
            }
        }
    }

    /**
     * Checks whether a candidate spawn point lies safely outside the immediate forward camera view
     * so newly spawned NPCs never pop visibly right in front of the player.
     */
    fun isOutsideImmediateFrontView(
        candidateX: Float,
        candidateZ: Float,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        minVisibleFrontDist: Float = 42f
    ): Boolean {
        val cdx = candidateX - cameraPos.x
        val cdz = candidateZ - cameraPos.z
        val cDist = sqrt(cdx * cdx + cdz * cdz)
        if (cDist >= minVisibleFrontDist) return true
        if (cDist < 14f) return false
        val camRad = Math.toRadians(cameraYawDeg.toDouble())
        val camFwdX = sin(camRad).toFloat()
        val camFwdZ = cos(camRad).toFloat()
        val dot = (cdx * camFwdX + cdz * camFwdZ) / cDist.coerceAtLeast(0.01f)
        // Behind or beside the camera cone is safe for invisible spawning
        return dot < 0.35f
    }
}
