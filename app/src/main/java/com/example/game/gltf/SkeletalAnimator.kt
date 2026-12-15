package com.example.game.gltf

import com.example.game.audio.CharacterFootstepAudioSpec
import com.example.game.audio.FootSide
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Future-ready layered animation architecture hook:
 * Phase 2.1 drives LOCOMOTION; Phases 2.2–5 can plug upper-body / full-body interaction clips
 * (vehicle entry, combat, climbing, swimming) into higher priority layers cleanly.
 */
enum class AnimationLayer {
    LOCOMOTION,
    UPPER_BODY_OVERRIDE,
    FULL_BODY_INTERACTION
}

/**
 * High-performance glTF 2.0 Skeletal Animator with zero per-frame matrix allocations (Phase 2.1-R1):
 * - Evaluates translation, quaternion rotation (SLERP), and scale channels from glTF clips
 * - Smooth cross-fade blending between previous and active animation clips
 * - Computes hierarchical global bone transforms + ground-aware foot alignment
 * - Outputs final GPU skinning palette: skinMatrix[j] = globalTransform[joint_j] * inverseBindMatrix[j]
 * - Provides Stage B bind-pose evaluation and Stage C CPU reference skinning for automated verification
 */
class SkeletalAnimator(val asset: GltfAsset) {

    private val nodeCount = asset.nodes.size
    private val parentOf = IntArray(nodeCount) { -1 }
    private val topoOrder = IntArray(nodeCount)

    // Pre-allocated TRS scratch buffers (active clip + previous clip for crossfading)
    private val activeT = FloatArray(nodeCount * 3)
    private val activeR = FloatArray(nodeCount * 4)
    private val activeS = FloatArray(nodeCount * 3)

    private val prevT = FloatArray(nodeCount * 3)
    private val prevR = FloatArray(nodeCount * 4)
    private val prevS = FloatArray(nodeCount * 3)

    private val blendedT = FloatArray(nodeCount * 3)
    private val blendedR = FloatArray(nodeCount * 4)
    private val blendedS = FloatArray(nodeCount * 3)

    private val localMatrices = FloatArray(nodeCount * 16)
    private val globalMatrices = FloatArray(nodeCount * 16)

    // Final GPU skinning palette uploaded to uBoneMatrices[activeJointCount]
    val skinMatrices = FloatArray(MAX_JOINTS * 16)
    val activeJointCount: Int = minOf(asset.skin?.jointCount ?: 0, MAX_JOINTS)

    // Foot & upper-body bone indices for ground-aware foot alignment + procedural vehicle/slope IK
    private val leftFootNodeIndex: Int
    private val rightFootNodeIndex: Int
    private val spineNodeIndex: Int
    private val chestNodeIndex: Int
    private val neckNodeIndex: Int
    private val headNodeIndex: Int
    private val leftUpperArmIndex: Int
    private val leftForearmIndex: Int
    private val rightUpperArmIndex: Int
    private val rightForearmIndex: Int
    private val rightHandNodeIndex: Int
    private val bindFootY: Float

    // Procedural IK overlay parameters (Phase 2.4 & 3.1 — zero per-frame allocations)
    private var vehicleIkActive: Boolean = false
    private var ikSteerNormalized: Float = 0f
    private var ikIsTwoWheeler: Boolean = false
    private var ikIsBicycle: Boolean = false
    private var ikLeanDeg: Float = 0f
    private var ikPedalPhaseRad: Float = 0f
    private var groundSlopePitchDeg: Float = 0f
    private var headLookActive: Boolean = false
    private var headLookYawDeg: Float = 0f
    private var headLookPitchDeg: Float = 0f
    private var headLookRollDeg: Float = 0f
    private var expressivePostureActive: Boolean = false
    private var postureSpinePitchDeg: Float = 0f
    private var postureChestPitchDeg: Float = 0f
    private var postureChestYawDeg: Float = 0f
    private var postureArmAccentDeg: Float = 0f

    var currentClipName: String = "idle"
        private set
    private var previousClipName: String? = null
    private var currentTime: Float = 0f
    private var previousTime: Float = 0f
    private var blendElapsed: Float = 1f
    private var blendDuration: Float = 0.16f
    private var currentLoop: Boolean = true
    private var previousLoop: Boolean = true

    // Footstep heel-strike phase tracking synchronized to glTF locomotion clips (0.25 = Left, 0.75 = Right)
    private var prevNormalizedPhase: Float = -1f
    var lastFootstepSide: FootSide = FootSide.LEFT
        private set
    var currentNormalizedPhase: Float = 0f
        private set

    init {
        for (node in asset.nodes) {
            for (child in node.children) {
                if (child in parentOf.indices) parentOf[child] = node.index
            }
        }
        var writeIdx = 0
        val visited = BooleanArray(nodeCount)
        fun dfs(idx: Int) {
            if (idx !in 0 until nodeCount || visited[idx]) return
            visited[idx] = true
            topoOrder[writeIdx++] = idx
            for (child in asset.nodes[idx].children) dfs(child)
        }
        for (root in asset.rootNodeIndices) dfs(root)
        for (i in 0 until nodeCount) dfs(i)

        leftFootNodeIndex = asset.nodes.indexOfFirst { it.name.equals("LeftFoot", ignoreCase = true) }
        rightFootNodeIndex = asset.nodes.indexOfFirst { it.name.equals("RightFoot", ignoreCase = true) }
        spineNodeIndex = asset.nodes.indexOfFirst { it.name.equals("Spine", ignoreCase = true) }
        chestNodeIndex = asset.nodes.indexOfFirst { it.name.equals("Chest", ignoreCase = true) }
        neckNodeIndex = asset.nodes.indexOfFirst { it.name.equals("Neck", ignoreCase = true) }
        headNodeIndex = asset.nodes.indexOfFirst { it.name.equals("Head", ignoreCase = true) }
        leftUpperArmIndex = asset.nodes.indexOfFirst { it.name.equals("LeftUpperArm", ignoreCase = true) }
        leftForearmIndex = asset.nodes.indexOfFirst { it.name.equals("LeftForearm", ignoreCase = true) }
        rightUpperArmIndex = asset.nodes.indexOfFirst { it.name.equals("RightUpperArm", ignoreCase = true) }
        rightForearmIndex = asset.nodes.indexOfFirst { it.name.equals("RightForearm", ignoreCase = true) }
        rightHandNodeIndex = asset.nodes.indexOfFirst { it.name.equals("RightHand", ignoreCase = true) }

        resetTrsToBind(blendedT, blendedR, blendedS)
        computeGlobalMatrices()
        bindFootY = if (leftFootNodeIndex >= 0 && rightFootNodeIndex >= 0) {
            minOf(globalMatrices[leftFootNodeIndex * 16 + 13], globalMatrices[rightFootNodeIndex * 16 + 13])
        } else {
            0.085f
        }
        updateSkinMatrices(groundAligned = true)
    }

    /**
     * Activates lightweight procedural vehicle IK overlays (steering wheel hand tracking,
     * motorcycle cornering body lean, turn head gaze, and handlebar grip alignment).
     */
    fun setVehicleIk(
        steerNormalized: Float,
        isTwoWheeler: Boolean,
        isBicycle: Boolean,
        leanDeg: Float,
        pedalPhaseRad: Float
    ) {
        vehicleIkActive = true
        ikSteerNormalized = steerNormalized.coerceIn(-1f, 1f)
        ikIsTwoWheeler = isTwoWheeler
        ikIsBicycle = isBicycle
        ikLeanDeg = leanDeg.coerceIn(-35f, 35f)
        ikPedalPhaseRad = pedalPhaseRad
    }

    fun clearVehicleIk() {
        vehicleIkActive = false
        ikSteerNormalized = 0f
        ikLeanDeg = 0f
    }

    fun setGroundSlopePitch(slopeDeg: Float) {
        groundSlopePitchDeg = slopeDeg.coerceIn(-22f, 22f)
    }

    /**
     * Phase 3.1 / 3.3.3 subtle procedural head & neck look-at overlay for NPC eye contact & micro-motion.
     */
    fun setHeadLookTarget(yawDeg: Float, pitchDeg: Float, rollDeg: Float = 0f) {
        val safeYaw = if (yawDeg.isFinite()) yawDeg.coerceIn(-48f, 48f) else 0f
        val safePitch = if (pitchDeg.isFinite()) pitchDeg.coerceIn(-22f, 22f) else 0f
        val safeRoll = if (rollDeg.isFinite()) rollDeg.coerceIn(-12f, 12f) else 0f
        headLookYawDeg = safeYaw
        headLookPitchDeg = safePitch
        headLookRollDeg = safeRoll
        headLookActive = kotlin.math.abs(safeYaw) > 0.35f ||
            kotlin.math.abs(safePitch) > 0.35f ||
            kotlin.math.abs(safeRoll) > 0.35f
    }

    fun clearHeadLookTarget() {
        headLookActive = false
        headLookYawDeg = 0f
        headLookPitchDeg = 0f
        headLookRollDeg = 0f
    }

    /**
     * Phase 3.3.3 strictly clamped upper-body expressive posture overlay (zero distortion bounds).
     */
    fun setExpressivePosture(
        spinePitchDeg: Float,
        chestPitchDeg: Float,
        chestYawDeg: Float,
        armAccentDeg: Float
    ) {
        val sPitch = if (spinePitchDeg.isFinite()) spinePitchDeg.coerceIn(-8f, 8f) else 0f
        val cPitch = if (chestPitchDeg.isFinite()) chestPitchDeg.coerceIn(-9f, 9f) else 0f
        val cYaw = if (chestYawDeg.isFinite()) chestYawDeg.coerceIn(-10f, 10f) else 0f
        val arm = if (armAccentDeg.isFinite()) armAccentDeg.coerceIn(-14f, 14f) else 0f
        postureSpinePitchDeg = sPitch
        postureChestPitchDeg = cPitch
        postureChestYawDeg = cYaw
        postureArmAccentDeg = arm
        expressivePostureActive = kotlin.math.abs(sPitch) > 0.25f ||
            kotlin.math.abs(cPitch) > 0.25f ||
            kotlin.math.abs(cYaw) > 0.25f ||
            kotlin.math.abs(arm) > 0.25f
    }

    fun clearExpressivePosture() {
        expressivePostureActive = false
        postureSpinePitchDeg = 0f
        postureChestPitchDeg = 0f
        postureChestYawDeg = 0f
        postureArmAccentDeg = 0f
    }

    /**
     * Seeds the active clip clock so pooled NPCs never animate in synchronized lockstep.
     */
    fun seedClipTime(phaseFraction: Float) {
        val clip = asset.animations[currentClipName] ?: return
        if (clip.duration > 1e-4f) {
            currentTime = advanceClipTime(phaseFraction * clip.duration, clip.duration, currentLoop)
            currentNormalizedPhase = (currentTime / clip.duration).coerceIn(0f, 1f)
            prevNormalizedPhase = currentNormalizedPhase
        }
    }

    fun getHeadLocalPosition(out3: FloatArray): Boolean = copyJointPosition(headNodeIndex, out3)
    fun getChestLocalPosition(out3: FloatArray): Boolean = copyJointPosition(chestNodeIndex, out3)
    fun getRightHandLocalPosition(out3: FloatArray): Boolean = copyJointPosition(rightHandNodeIndex, out3)

    private fun copyJointPosition(nodeIdx: Int, out3: FloatArray): Boolean {
        if (nodeIdx !in 0 until nodeCount || out3.size < 3) return false
        val off = nodeIdx * 16
        out3[0] = globalMatrices[off + 12]
        out3[1] = globalMatrices[off + 13]
        out3[2] = globalMatrices[off + 14]
        return true
    }

    /**
     * Stage B diagnostic helper: evaluates exact bind pose (all skin matrices == Identity).
     */
    fun evaluateBindPose() {
        resetTrsToBind(blendedT, blendedR, blendedS)
        computeGlobalMatrices()
        updateSkinMatrices(groundAligned = false)
    }

    /**
     * Evaluates a specific clip directly at a normalized time (0..1) without cross-fade (for tests/diagnostics).
     */
    fun evaluateClipAtFraction(clipName: String, fraction: Float, groundAligned: Boolean = true) {
        val clip = asset.animations[clipName]
        val t = if (clip != null) fraction.coerceIn(0f, 1f) * clip.duration else 0f
        evaluateClip(clip, t, blendedT, blendedR, blendedS)
        computeGlobalMatrices()
        updateSkinMatrices(groundAligned = groundAligned)
    }

    /**
     * Stage C CPU reference skinning matching the GPU SKINNED_VERTEX shader formula identically:
     *   skinnedPos = (sum_k w_k * skinMatrices[j_k]) * vec4(pos, 1.0)
     */
    fun skinVertexCpu(prim: GltfPrimitiveData, vertexIndex: Int, outPos: FloatArray) {
        val p3 = vertexIndex * 3
        val j4 = vertexIndex * 4
        val px = prim.positions[p3]
        val py = prim.positions[p3 + 1]
        val pz = prim.positions[p3 + 2]

        var sx = 0f
        var sy = 0f
        var sz = 0f
        var wSum = 0f
        for (k in 0 until 4) {
            val w = prim.jointWeights[j4 + k]
            if (w > 0f) wSum += w
        }
        val invW = if (wSum > 1e-5f) 1f / wSum else 1f
        for (k in 0 until 4) {
            val w = if (wSum > 1e-5f) prim.jointWeights[j4 + k] * invW else if (k == 0) 1f else 0f
            if (w <= 0f) continue
            val j = prim.jointIndices[j4 + k].coerceIn(0, MAX_JOINTS - 1)
            val m = j * 16
            sx += w * (skinMatrices[m + 0] * px + skinMatrices[m + 4] * py + skinMatrices[m + 8] * pz + skinMatrices[m + 12])
            sy += w * (skinMatrices[m + 1] * px + skinMatrices[m + 5] * py + skinMatrices[m + 9] * pz + skinMatrices[m + 13])
            sz += w * (skinMatrices[m + 2] * px + skinMatrices[m + 6] * py + skinMatrices[m + 10] * pz + skinMatrices[m + 14])
        }
        outPos[0] = sx
        outPos[1] = sy
        outPos[2] = sz
    }

    fun playClip(
        clipName: String,
        blendTimeSec: Float = 0.16f,
        loop: Boolean = true
    ) {
        val resolved = if (asset.animations.containsKey(clipName)) clipName else "idle"
        if (resolved == currentClipName) {
            currentLoop = loop
            return
        }
        previousClipName = currentClipName
        previousTime = currentTime
        previousLoop = currentLoop

        currentClipName = resolved
        currentTime = 0f
        currentLoop = loop
        blendDuration = blendTimeSec.coerceAtLeast(0.01f)
        blendElapsed = 0f
        currentNormalizedPhase = 0f
        prevNormalizedPhase = 0f
    }

    fun update(
        dt: Float,
        playbackSpeed: Float = 1.0f,
        isLocomotionStride: Boolean = false,
        groundAligned: Boolean = true
    ): Boolean {
        val safeDt = dt.coerceIn(0f, 0.05f)
        val activeClip = asset.animations[currentClipName]
        var footstepTriggered = false

        if (activeClip != null) {
            val step = safeDt * playbackSpeed.coerceIn(0.25f, 2.2f)
            val prevPhase = if (prevNormalizedPhase >= 0f) {
                prevNormalizedPhase
            } else if (activeClip.duration > 1e-4f) {
                (currentTime / activeClip.duration).coerceIn(0f, 1f)
            } else {
                0f
            }
            currentTime = advanceClipTime(currentTime + step, activeClip.duration, currentLoop)

            if (activeClip.duration > 0.1f) {
                val currPhase = (currentTime / activeClip.duration).coerceIn(0f, 1f)
                currentNormalizedPhase = currPhase
                if (isLocomotionStride && step > 0f) {
                    val crossedLeft = crossedPhaseMarker(
                        prevPhase,
                        currPhase,
                        CharacterFootstepAudioSpec.LEFT_HEEL_STRIKE_PHASE
                    )
                    val crossedRight = crossedPhaseMarker(
                        prevPhase,
                        currPhase,
                        CharacterFootstepAudioSpec.RIGHT_HEEL_STRIKE_PHASE
                    )
                    if (crossedLeft) {
                        lastFootstepSide = FootSide.LEFT
                        footstepTriggered = true
                    } else if (crossedRight) {
                        lastFootstepSide = FootSide.RIGHT
                        footstepTriggered = true
                    }
                }
                prevNormalizedPhase = currPhase
            }
        }

        if (previousClipName != null && blendElapsed < blendDuration) {
            blendElapsed += safeDt
            val prevClip = asset.animations[previousClipName]
            if (prevClip != null) {
                previousTime = advanceClipTime(previousTime + safeDt, prevClip.duration, previousLoop)
            }
            val alpha = smoothstep(blendElapsed / blendDuration)
            evaluateClip(prevClip, previousTime, prevT, prevR, prevS)
            evaluateClip(activeClip, currentTime, activeT, activeR, activeS)
            blendPoses(alpha)

            if (blendElapsed >= blendDuration) {
                previousClipName = null
            }
        } else {
            evaluateClip(activeClip, currentTime, blendedT, blendedR, blendedS)
        }

        applyProceduralIkOverlays(groundAligned)
        computeGlobalMatrices()
        updateSkinMatrices(groundAligned = groundAligned)
        return footstepTriggered
    }

    private fun applyProceduralIkOverlays(groundAligned: Boolean) {
        if (vehicleIkActive) {
            val steer = ikSteerNormalized
            if (ikIsTwoWheeler) {
                // Counter-lean torso smoothly into motorcycle/bicycle turns and align arms to handlebars
                val torsoRoll = (-ikLeanDeg * 0.25f).coerceIn(-10f, 10f)
                val headYaw = (steer * 14f).coerceIn(-16f, 16f)
                addLocalEulerDeg(spineNodeIndex, 0f, steer * 3f, torsoRoll * 0.6f)
                addLocalEulerDeg(chestNodeIndex, 0f, steer * 4f, torsoRoll * 0.4f)
                addLocalEulerDeg(headNodeIndex, 0f, headYaw, -torsoRoll * 0.5f)
                // Handlebar reach tracking (inside arm pulls back slightly, outside arm extends)
                val armPush = steer * 11f
                addLocalEulerDeg(leftUpperArmIndex, armPush, -steer * 5f, 0f)
                addLocalEulerDeg(leftForearmIndex, -armPush * 0.55f, 0f, 0f)
                addLocalEulerDeg(rightUpperArmIndex, -armPush, -steer * 5f, 0f)
                addLocalEulerDeg(rightForearmIndex, armPush * 0.55f, 0f, 0f)
                if (ikIsBicycle) {
                    val hipRock = sin(ikPedalPhaseRad) * 2.5f
                    addLocalEulerDeg(spineNodeIndex, 0f, 0f, hipRock)
                }
            } else {
                // 4-wheel car steering wheel tracking + natural turn gaze & lateral corner lean
                val armDelta = steer * 16f
                val torsoYaw = steer * 4.5f
                val headYaw = steer * 11f
                addLocalEulerDeg(chestNodeIndex, 0f, torsoYaw, -steer * 2.2f)
                addLocalEulerDeg(headNodeIndex, 0f, headYaw, 0f)
                addLocalEulerDeg(leftUpperArmIndex, armDelta, -steer * 6f, 0f)
                addLocalEulerDeg(leftForearmIndex, -armDelta * 0.45f, 0f, 0f)
                addLocalEulerDeg(rightUpperArmIndex, -armDelta, -steer * 6f, 0f)
                addLocalEulerDeg(rightForearmIndex, armDelta * 0.45f, 0f, 0f)
            }
        } else if (groundAligned && kotlin.math.abs(groundSlopePitchDeg) > 1.5f) {
            // Subtle ankle & spine adaptation on hillside terrain slopes to prevent foot clipping
            val footPitch = groundSlopePitchDeg * 0.55f
            addLocalEulerDeg(leftFootNodeIndex, footPitch, 0f, 0f)
            addLocalEulerDeg(rightFootNodeIndex, footPitch, 0f, 0f)
            addLocalEulerDeg(spineNodeIndex, -groundSlopePitchDeg * 0.18f, 0f, 0f)
        }
        if (!vehicleIkActive && expressivePostureActive) {
            if (kotlin.math.abs(postureSpinePitchDeg) > 0.2f) {
                addLocalEulerDeg(spineNodeIndex, postureSpinePitchDeg, 0f, 0f)
            }
            if (kotlin.math.abs(postureChestPitchDeg) > 0.2f || kotlin.math.abs(postureChestYawDeg) > 0.2f) {
                addLocalEulerDeg(chestNodeIndex, postureChestPitchDeg, postureChestYawDeg, 0f)
            }
            if (kotlin.math.abs(postureArmAccentDeg) > 0.25f) {
                addLocalEulerDeg(leftUpperArmIndex, -postureArmAccentDeg * 0.45f, 0f, postureArmAccentDeg * 0.40f)
                addLocalEulerDeg(rightUpperArmIndex, -postureArmAccentDeg * 0.45f, 0f, -postureArmAccentDeg * 0.40f)
            }
        }
        if (!vehicleIkActive && headLookActive) {
            addLocalEulerDeg(neckNodeIndex, headLookPitchDeg * 0.35f, headLookYawDeg * 0.35f, headLookRollDeg * 0.30f)
            addLocalEulerDeg(headNodeIndex, headLookPitchDeg * 0.65f, headLookYawDeg * 0.65f, headLookRollDeg * 0.70f)
        }
    }

    private fun addLocalEulerDeg(nodeIdx: Int, rxDeg: Float, ryDeg: Float, rzDeg: Float) {
        if (nodeIdx !in 0 until nodeCount) return
        if (rxDeg == 0f && ryDeg == 0f && rzDeg == 0f) return
        val hx = Math.toRadians(rxDeg.toDouble() * 0.5).toFloat()
        val hy = Math.toRadians(ryDeg.toDouble() * 0.5).toFloat()
        val hz = Math.toRadians(rzDeg.toDouble() * 0.5).toFloat()
        val cx = cos(hx); val sx = sin(hx)
        val cy = cos(hy); val sy = sin(hy)
        val cz = cos(hz); val sz = sin(hz)
        val dx = sx * cy * cz + cx * sy * sz
        val dy = cx * sy * cz - sx * cy * sz
        val dz = cx * cy * sz + sx * sy * cz
        val dw = cx * cy * cz - sx * sy * sz

        val i4 = nodeIdx * 4
        val ax = blendedR[i4]; val ay = blendedR[i4 + 1]; val az = blendedR[i4 + 2]; val aw = blendedR[i4 + 3]
        // Post-multiply q_result = q_base * q_delta
        val rx = aw * dx + ax * dw + ay * dz - az * dy
        val ry = aw * dy - ax * dz + ay * dw + az * dx
        val rz = aw * dz + ax * dy - ay * dx + az * dw
        val rw = aw * dw - ax * dx - ay * dy - az * dz
        val inv = 1f / sqrt(rx * rx + ry * ry + rz * rz + rw * rw).coerceAtLeast(1e-6f)
        blendedR[i4] = rx * inv
        blendedR[i4 + 1] = ry * inv
        blendedR[i4 + 2] = rz * inv
        blendedR[i4 + 3] = rw * inv
    }

    fun getJointWorldY(nodeIndex: Int): Float =
        if (nodeIndex in 0 until nodeCount) globalMatrices[nodeIndex * 16 + 13] else 0f

    private fun advanceClipTime(t: Float, duration: Float, loop: Boolean): Float {
        if (duration <= 1e-4f) return 0f
        return if (loop) {
            val m = t % duration
            if (m < 0f) m + duration else m
        } else {
            t.coerceIn(0f, duration)
        }
    }

    private fun resetTrsToBind(outT: FloatArray, outR: FloatArray, outS: FloatArray) {
        for (i in 0 until nodeCount) {
            val n = asset.nodes[i]
            val i3 = i * 3
            val i4 = i * 4
            outT[i3] = n.translation[0]; outT[i3 + 1] = n.translation[1]; outT[i3 + 2] = n.translation[2]
            outR[i4] = n.rotation[0]; outR[i4 + 1] = n.rotation[1]; outR[i4 + 2] = n.rotation[2]; outR[i4 + 3] = n.rotation[3]
            outS[i3] = n.scale[0]; outS[i3 + 1] = n.scale[1]; outS[i3 + 2] = n.scale[2]
        }
    }

    private fun evaluateClip(clip: GltfAnimationClip?, time: Float, outT: FloatArray, outR: FloatArray, outS: FloatArray) {
        resetTrsToBind(outT, outR, outS)
        if (clip == null) return

        for (ch in clip.channels) {
            val times = ch.times
            if (times.isEmpty()) continue
            val values = ch.values
            val nKeys = times.size

            var k0 = 0
            var k1 = 0
            var frac = 0f
            if (time <= times[0] || nKeys == 1) {
                k0 = 0; k1 = 0; frac = 0f
            } else if (time >= times[nKeys - 1]) {
                k0 = nKeys - 1; k1 = nKeys - 1; frac = 0f
            } else {
                var lo = 0
                var hi = nKeys - 1
                while (lo + 1 < hi) {
                    val mid = (lo + hi) ushr 1
                    if (times[mid] <= time) lo = mid else hi = mid
                }
                k0 = lo
                k1 = hi
                val span = (times[k1] - times[k0]).coerceAtLeast(1e-6f)
                frac = if (ch.interpolation == GltfInterpolation.STEP) 0f else ((time - times[k0]) / span).coerceIn(0f, 1f)
            }

            when (ch.path) {
                GltfAnimationPath.TRANSLATION -> {
                    val i3 = ch.targetNode * 3
                    val a = k0 * 3
                    val b = k1 * 3
                    outT[i3] = values[a] + (values[b] - values[a]) * frac
                    outT[i3 + 1] = values[a + 1] + (values[b + 1] - values[a + 1]) * frac
                    outT[i3 + 2] = values[a + 2] + (values[b + 2] - values[a + 2]) * frac
                }
                GltfAnimationPath.SCALE -> {
                    val i3 = ch.targetNode * 3
                    val a = k0 * 3
                    val b = k1 * 3
                    outS[i3] = values[a] + (values[b] - values[a]) * frac
                    outS[i3 + 1] = values[a + 1] + (values[b + 1] - values[a + 1]) * frac
                    outS[i3 + 2] = values[a + 2] + (values[b + 2] - values[a + 2]) * frac
                }
                GltfAnimationPath.ROTATION -> {
                    val i4 = ch.targetNode * 4
                    val a = k0 * 4
                    val b = k1 * 4
                    slerp(
                        values[a], values[a + 1], values[a + 2], values[a + 3],
                        values[b], values[b + 1], values[b + 2], values[b + 3],
                        frac,
                        outR, i4
                    )
                }
            }
        }
    }

    private fun blendPoses(alpha: Float) {
        for (i in 0 until nodeCount) {
            val i3 = i * 3
            val i4 = i * 4
            blendedT[i3] = prevT[i3] + (activeT[i3] - prevT[i3]) * alpha
            blendedT[i3 + 1] = prevT[i3 + 1] + (activeT[i3 + 1] - prevT[i3 + 1]) * alpha
            blendedT[i3 + 2] = prevT[i3 + 2] + (activeT[i3 + 2] - prevT[i3 + 2]) * alpha

            blendedS[i3] = prevS[i3] + (activeS[i3] - prevS[i3]) * alpha
            blendedS[i3 + 1] = prevS[i3 + 1] + (activeS[i3 + 1] - prevS[i3 + 1]) * alpha
            blendedS[i3 + 2] = prevS[i3 + 2] + (activeS[i3 + 2] - prevS[i3 + 2]) * alpha

            slerp(
                prevR[i4], prevR[i4 + 1], prevR[i4 + 2], prevR[i4 + 3],
                activeR[i4], activeR[i4 + 1], activeR[i4 + 2], activeR[i4 + 3],
                alpha,
                blendedR, i4
            )
        }
    }

    private fun computeGlobalMatrices() {
        for (k in 0 until nodeCount) {
            val idx = topoOrder[k]
            composeTrsMatrix(idx, localMatrices, idx * 16)
            val parent = parentOf[idx]
            if (parent < 0) {
                System.arraycopy(localMatrices, idx * 16, globalMatrices, idx * 16, 16)
            } else {
                mulMat4(globalMatrices, parent * 16, localMatrices, idx * 16, globalMatrices, idx * 16)
            }
        }
    }

    private fun updateSkinMatrices(groundAligned: Boolean) {
        val skin = asset.skin ?: return

        var footCorrectionY = 0f
        if (groundAligned && leftFootNodeIndex >= 0 && rightFootNodeIndex >= 0) {
            val lowestFootY = minOf(
                globalMatrices[leftFootNodeIndex * 16 + 13],
                globalMatrices[rightFootNodeIndex * 16 + 13]
            )
            footCorrectionY = (bindFootY - lowestFootY).coerceIn(-0.18f, 0.24f)
        }

        val count = minOf(skin.jointCount, MAX_JOINTS)
        for (j in 0 until count) {
            val nodeIdx = skin.jointNodeIndices[j]
            val gOff = nodeIdx * 16
            val origY = globalMatrices[gOff + 13]
            globalMatrices[gOff + 13] = origY + footCorrectionY
            mulMat4(globalMatrices, gOff, skin.inverseBindMatrices, j * 16, skinMatrices, j * 16)
            globalMatrices[gOff + 13] = origY

            // Defensive finite-matrix guard: never upload NaN/Inf to GPU bone palette
            val outOff = j * 16
            var valid = true
            for (k in 0 until 16) {
                if (!skinMatrices[outOff + k].isFinite()) {
                    valid = false
                    break
                }
            }
            if (!valid) setIdentity(skinMatrices, outOff)
        }

        for (j in count until MAX_JOINTS) {
            setIdentity(skinMatrices, j * 16)
        }
    }

    private fun setIdentity(arr: FloatArray, off: Int) {
        for (k in 0 until 16) arr[off + k] = 0f
        arr[off + 0] = 1f
        arr[off + 5] = 1f
        arr[off + 10] = 1f
        arr[off + 15] = 1f
    }

    private fun composeTrsMatrix(nodeIdx: Int, out: FloatArray, off: Int) {
        val i3 = nodeIdx * 3
        val i4 = nodeIdx * 4
        val tx = blendedT[i3]; val ty = blendedT[i3 + 1]; val tz = blendedT[i3 + 2]
        val qx = blendedR[i4]; val qy = blendedR[i4 + 1]; val qz = blendedR[i4 + 2]; val qw = blendedR[i4 + 3]
        val sx = blendedS[i3]; val sy = blendedS[i3 + 1]; val sz = blendedS[i3 + 2]

        val xx = qx * qx; val yy = qy * qy; val zz = qz * qz
        val xy = qx * qy; val xz = qx * qz; val yz = qy * qz
        val wx = qw * qx; val wy = qw * qy; val wz = qw * qz

        out[off + 0] = (1f - 2f * (yy + zz)) * sx
        out[off + 1] = (2f * (xy + wz)) * sx
        out[off + 2] = (2f * (xz - wy)) * sx
        out[off + 3] = 0f

        out[off + 4] = (2f * (xy - wz)) * sy
        out[off + 5] = (1f - 2f * (xx + zz)) * sy
        out[off + 6] = (2f * (yz + wx)) * sy
        out[off + 7] = 0f

        out[off + 8] = (2f * (xz + wy)) * sz
        out[off + 9] = (2f * (yz - wx)) * sz
        out[off + 10] = (1f - 2f * (xx + yy)) * sz
        out[off + 11] = 0f

        out[off + 12] = tx
        out[off + 13] = ty
        out[off + 14] = tz
        out[off + 15] = 1f
    }

    companion object {
        const val MAX_JOINTS = 32

        fun mulMat4(a: FloatArray, aOff: Int, b: FloatArray, bOff: Int, out: FloatArray, outOff: Int) {
            for (col in 0 until 4) {
                val b0 = b[bOff + col * 4 + 0]
                val b1 = b[bOff + col * 4 + 1]
                val b2 = b[bOff + col * 4 + 2]
                val b3 = b[bOff + col * 4 + 3]
                val oCol = outOff + col * 4
                out[oCol + 0] = a[aOff + 0] * b0 + a[aOff + 4] * b1 + a[aOff + 8] * b2 + a[aOff + 12] * b3
                out[oCol + 1] = a[aOff + 1] * b0 + a[aOff + 5] * b1 + a[aOff + 9] * b2 + a[aOff + 13] * b3
                out[oCol + 2] = a[aOff + 2] * b0 + a[aOff + 6] * b1 + a[aOff + 10] * b2 + a[aOff + 14] * b3
                out[oCol + 3] = a[aOff + 3] * b0 + a[aOff + 7] * b1 + a[aOff + 11] * b2 + a[aOff + 15] * b3
            }
        }

        fun slerp(
            ax: Float, ay: Float, az: Float, aw: Float,
            bxIn: Float, byIn: Float, bzIn: Float, bwIn: Float,
            t: Float,
            out: FloatArray,
            outOff: Int
        ) {
            var bx = bxIn; var by = byIn; var bz = bzIn; var bw = bwIn
            var dot = ax * bx + ay * by + az * bz + aw * bw
            if (dot < 0f) {
                dot = -dot
                bx = -bx; by = -by; bz = -bz; bw = -bw
            }
            val s0: Float
            val s1: Float
            if (dot > 0.9995f) {
                s0 = 1f - t
                s1 = t
            } else {
                val theta = acos(dot.coerceIn(-1f, 1f))
                val sinTheta = sin(theta).coerceAtLeast(1e-6f)
                s0 = sin((1f - t) * theta) / sinTheta
                s1 = sin(t * theta) / sinTheta
            }
            val rx = ax * s0 + bx * s1
            val ry = ay * s0 + by * s1
            val rz = az * s0 + bz * s1
            val rw = aw * s0 + bw * s1
            val inv = 1f / sqrt(rx * rx + ry * ry + rz * rz + rw * rw).coerceAtLeast(1e-6f)
            out[outOff] = rx * inv
            out[outOff + 1] = ry * inv
            out[outOff + 2] = rz * inv
            out[outOff + 3] = rw * inv
        }

        fun crossedPhaseMarker(prevPhase: Float, currPhase: Float, marker: Float): Boolean {
            return if (currPhase >= prevPhase) {
                prevPhase < marker && currPhase >= marker
            } else {
                // Clip wrapped past 1.0 back toward 0.0
                prevPhase < marker || currPhase >= marker
            }
        }

        private fun smoothstep(x: Float): Float {
            val c = x.coerceIn(0f, 1f)
            return c * c * (3f - 2f * c)
        }
    }
}
