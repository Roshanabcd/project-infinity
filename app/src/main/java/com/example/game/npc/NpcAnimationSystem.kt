package com.example.game.npc

import com.example.game.audio.CharacterFootstepAudioSpec
import com.example.game.audio.FootSide
import com.example.game.gltf.GltfAsset
import com.example.game.gltf.SkeletalAnimator
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.settings.QualityTier

/**
 * Phase 3.1 Pooled NPC Skeletal Animation System:
 * - Shares the exact 2 parsed character GltfAssets (Male & Female) with zero mesh duplication
 * - Assigns pooled SkeletalAnimators strictly to visible NEAR_HIGH and MID_MEDIUM pedestrians
 * - Staggers animation updates by LOD & Crowd Animation Quality to preserve 30–60 FPS on mobile GPUs
 * - Applies individual clip phase offsets, speed-synchronized walk/jog cadence, and subtle head tracking
 */
class NpcAnimationSystem {

    private var maleAsset: GltfAsset? = null
    private var femaleAsset: GltfAsset? = null

    private val maleAnimators = ArrayList<SkeletalAnimator>(28)
    private val femaleAnimators = ArrayList<SkeletalAnimator>(28)

    // Parallel assignment tracking: maps poolSlot -> active SkeletalAnimator
    private val assignedAnimators = arrayOfNulls<SkeletalAnimator>(NpcPopulationManager.MAX_POOL_SIZE)
    private val assignedBodyTypes = arrayOfNulls<BodyPreset>(NpcPopulationManager.MAX_POOL_SIZE)
    private val lastAnimClip = arrayOfNulls<AnimationState>(NpcPopulationManager.MAX_POOL_SIZE)
    private val timeAccumulator = FloatArray(NpcPopulationManager.MAX_POOL_SIZE)

    private var maleInUse = 0
    private var femaleInUse = 0

    // Fallback shared idle animators if visible NEAR+MID count temporarily exceeds animator budget
    private var sharedMaleWalkAnimator: SkeletalAnimator? = null
    private var sharedFemaleWalkAnimator: SkeletalAnimator? = null

    fun bindCharacterAssets(male: GltfAsset?, female: GltfAsset?) {
        maleAsset = male
        femaleAsset = female
        maleAnimators.clear()
        femaleAnimators.clear()
        assignedAnimators.fill(null)
        assignedBodyTypes.fill(null)
        lastAnimClip.fill(null)
        maleInUse = 0
        femaleInUse = 0

        if (male != null) {
            sharedMaleWalkAnimator = SkeletalAnimator(male).apply {
                playClip("walk_forward", blendTimeSec = 0.01f, loop = true)
            }
        }
        if (female != null) {
            sharedFemaleWalkAnimator = SkeletalAnimator(female).apply {
                playClip("walk_forward", blendTimeSec = 0.01f, loop = true)
            }
        }
    }

    fun getAnimatorFor(npc: NpcInstance): SkeletalAnimator? {
        if (!npc.active || npc.poolSlot !in assignedAnimators.indices) return null
        return assignedAnimators[npc.poolSlot] ?: when (npc.preset.bodyPreset) {
            BodyPreset.MALE -> sharedMaleWalkAnimator
            BodyPreset.FEMALE -> sharedFemaleWalkAnimator
        }
    }

    /**
     * Updates skeletal poses for visible NEAR/MID NPCs with strict LOD & Crowd Quality budgeting.
     * Returns total animator evaluations performed this frame.
     */
    fun updateAnimations(
        pool: List<NpcInstance>,
        dt: Float,
        frameCounter: Int,
        crowdQuality: QualityTier,
        maxAnimators: Int
    ): Int {
        val safeDt = dt.coerceIn(0f, 0.05f)
        // Keep shared fallback animators gently ticking for distant mid-tier overflow
        sharedMaleWalkAnimator?.update(safeDt, playbackSpeed = 0.85f, isLocomotionStride = false, groundAligned = true)
        sharedFemaleWalkAnimator?.update(safeDt, playbackSpeed = 0.85f, isLocomotionStride = false, groundAligned = true)

        val qualityStrideBoost = when (crowdQuality) {
            QualityTier.LOW -> 2
            QualityTier.MEDIUM -> 1
            QualityTier.HIGH -> 1
            QualityTier.ULTRA -> 1
        }

        // Release animators for inactive, offscreen, or FAR_LOW NPCs first
        for (i in pool.indices) {
            val npc = pool[i]
            val slot = npc.poolSlot
            if (!npc.active || !npc.isInCameraFrustum ||
                npc.lodLevel == NpcLodLevel.FAR_LOW || npc.lodLevel == NpcLodLevel.INACTIVE_OFFSCREEN
            ) {
                if (assignedAnimators[slot] != null) {
                    releaseAnimator(slot)
                }
            }
        }

        var evaluatedCount = 0
        var activeAssigned = countAssigned()

        for (i in pool.indices) {
            val npc = pool[i]
            if (!npc.active) continue
            val isLocomotion = (npc.animState == AnimationState.WALK || npc.animState == AnimationState.JOG) &&
                npc.horizontalSpeed > 0.35f
            val withinAudioRange = npc.distanceToPlayer <= CharacterFootstepAudioSpec.npcSpatial.maxDistanceMeters

            if (!npc.isInCameraFrustum || npc.lodLevel == NpcLodLevel.FAR_LOW || npc.lodLevel == NpcLodLevel.INACTIVE_OFFSCREEN) {
                // Close pedestrians walking behind/beside the camera still produce accurate spatial footsteps
                if (isLocomotion && withinAudioRange) {
                    advanceOffscreenFootstepPhase(npc, safeDt)
                }
                continue
            }

            val slot = npc.poolSlot
            var animator = assignedAnimators[slot]

            // Re-acquire if body type changed after pool slot reuse
            if (animator != null && assignedBodyTypes[slot] != npc.preset.bodyPreset) {
                releaseAnimator(slot)
                animator = null
                activeAssigned--
            }

            if (animator == null && activeAssigned < maxAnimators) {
                animator = acquireAnimator(slot, npc)
                if (animator != null) activeAssigned++
            }
            if (animator == null) {
                if (isLocomotion && withinAudioRange) {
                    advanceOffscreenFootstepPhase(npc, safeDt)
                }
                continue
            }

            timeAccumulator[slot] += safeDt

            val stride = when (npc.lodLevel) {
                NpcLodLevel.NEAR_HIGH -> qualityStrideBoost
                NpcLodLevel.MID_MEDIUM -> 2 * qualityStrideBoost
                else -> 4
            }
            val clipChanged = lastAnimClip[slot] != npc.animState
            val shouldEval = clipChanged || ((frameCounter + npc.animTickOffset) % stride == 0)
            if (!shouldEval) continue

            val evalDt = timeAccumulator[slot].coerceIn(0.001f, 0.05f)
            timeAccumulator[slot] = 0f

            if (clipChanged) {
                val blend = when (npc.animState) {
                    AnimationState.NPC_STARTLED, AnimationState.NPC_SIDESTEP -> 0.12f
                    AnimationState.NPC_SIT_IDLE, AnimationState.NPC_STAND_UP -> 0.24f
                    AnimationState.NPC_TALK, AnimationState.NPC_WAVE, AnimationState.NPC_CHECK_WATCH -> 0.20f
                    else -> 0.18f
                }
                animator.playClip(npc.animState.clipName, blendTimeSec = blend, loop = npc.animState.loop)
                lastAnimClip[slot] = npc.animState
            }

            // Apply smoothed procedural head tracking & expressive posture on NEAR_HIGH / conversing NPCs only
            if (npc.lodLevel == NpcLodLevel.NEAR_HIGH || npc.isInteractingWithPlayer) {
                val es = npc.emotionState
                animator.setHeadLookTarget(
                    yawDeg = es.smoothedHeadYawDeg,
                    pitchDeg = es.smoothedHeadPitchDeg,
                    rollDeg = es.smoothedHeadRollDeg
                )
                animator.setExpressivePosture(
                    spinePitchDeg = es.spinePitchDeg,
                    chestPitchDeg = es.chestPitchDeg,
                    chestYawDeg = es.chestYawDeg,
                    armAccentDeg = es.armAccentDeg
                )
            } else {
                animator.clearHeadLookTarget()
                animator.clearExpressivePosture()
            }

            val speedScale = if (isLocomotion && npc.animState.nominalSpeed > 0.1f) {
                (npc.horizontalSpeed / npc.animState.nominalSpeed * npc.preset.walkingStyle.animCadenceFactor)
                    .coerceIn(0.45f, 1.50f)
            } else {
                1.0f
            }
            val groundAlign = npc.animState != AnimationState.NPC_SIT_IDLE

            val stepHit = animator.update(
                dt = evalDt,
                playbackSpeed = speedScale,
                isLocomotionStride = isLocomotion,
                groundAligned = groundAlign
            )
            npc.offscreenStridePhase = animator.currentNormalizedPhase
            if (stepHit && withinAudioRange) {
                npc.footstepPending = true
                npc.footstepSide = animator.lastFootstepSide
            }
            evaluatedCount++
        }

        return evaluatedCount
    }

    private fun advanceOffscreenFootstepPhase(npc: NpcInstance, dt: Float) {
        val clipDurSec = if (npc.animState == AnimationState.JOG) 0.72f else 1.00f
        val nomSpeed = npc.animState.nominalSpeed.coerceAtLeast(1.2f)
        val speedScale = (npc.horizontalSpeed / nomSpeed * npc.preset.walkingStyle.animCadenceFactor)
            .coerceIn(0.45f, 1.50f)
        val prev = npc.offscreenStridePhase.coerceIn(0f, 1f)
        val curr = (prev + (dt * speedScale / clipDurSec)) % 1.0f
        npc.offscreenStridePhase = curr
        if (SkeletalAnimator.crossedPhaseMarker(prev, curr, CharacterFootstepAudioSpec.LEFT_HEEL_STRIKE_PHASE)) {
            npc.footstepPending = true
            npc.footstepSide = FootSide.LEFT
        } else if (SkeletalAnimator.crossedPhaseMarker(prev, curr, CharacterFootstepAudioSpec.RIGHT_HEEL_STRIKE_PHASE)) {
            npc.footstepPending = true
            npc.footstepSide = FootSide.RIGHT
        }
    }

    private fun acquireAnimator(slot: Int, npc: NpcInstance): SkeletalAnimator? {
        val body = npc.preset.bodyPreset
        val asset = if (body == BodyPreset.MALE) maleAsset else femaleAsset
        if (asset == null) return null

        val list = if (body == BodyPreset.MALE) maleAnimators else femaleAnimators
        val animator = if (body == BodyPreset.MALE) {
            if (maleInUse < list.size) {
                list[maleInUse++]
            } else {
                val created = SkeletalAnimator(asset)
                list.add(created)
                maleInUse++
                created
            }
        } else {
            if (femaleInUse < list.size) {
                list[femaleInUse++]
            } else {
                val created = SkeletalAnimator(asset)
                list.add(created)
                femaleInUse++
                created
            }
        }

        animator.clearVehicleIk()
        animator.clearHeadLookTarget()
        animator.clearExpressivePosture()
        animator.playClip(npc.animState.clipName, blendTimeSec = 0.01f, loop = npc.animState.loop)
        animator.seedClipTime(npc.animPhaseOffset)
        assignedAnimators[slot] = animator
        assignedBodyTypes[slot] = body
        lastAnimClip[slot] = npc.animState
        timeAccumulator[slot] = 0f
        return animator
    }

    private fun releaseAnimator(slot: Int) {
        val body = assignedBodyTypes[slot]
        val anim = assignedAnimators[slot] ?: return
        assignedAnimators[slot] = null
        assignedBodyTypes[slot] = null
        lastAnimClip[slot] = null

        val list = if (body == BodyPreset.MALE) maleAnimators else femaleAnimators
        val idx = list.indexOf(anim)
        if (idx >= 0) {
            if (body == BodyPreset.MALE && maleInUse > 0) {
                val lastActive = maleInUse - 1
                if (idx != lastActive) {
                    val tmp = list[lastActive]
                    list[lastActive] = list[idx]
                    list[idx] = tmp
                }
                maleInUse--
            } else if (body == BodyPreset.FEMALE && femaleInUse > 0) {
                val lastActive = femaleInUse - 1
                if (idx != lastActive) {
                    val tmp = list[lastActive]
                    list[lastActive] = list[idx]
                    list[idx] = tmp
                }
                femaleInUse--
            }
        }
    }

    private fun countAssigned(): Int {
        var c = 0
        for (i in assignedAnimators.indices) {
            if (assignedAnimators[i] != null) c++
        }
        return c
    }

    fun resetAll() {
        for (i in assignedAnimators.indices) {
            if (assignedAnimators[i] != null) releaseAnimator(i)
        }
    }
}
