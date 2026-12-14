package com.example.game

import com.example.game.engine.ShaderProgram
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.gltf.SkeletalAnimator
import com.example.game.math.Vec3
import com.example.game.npc.DialogueChoiceTone
import com.example.game.npc.NpcAppearanceCatalog
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcBodyGesture
import com.example.game.npc.NpcDialogueEngine
import com.example.game.npc.NpcEmotion
import com.example.game.npc.NpcEmotionSystem
import com.example.game.npc.NpcEmotionalStimulus
import com.example.game.npc.NpcIdentityProfile
import com.example.game.npc.NpcIdentityTier
import com.example.game.npc.NpcInstance
import com.example.game.npc.NpcLodLevel
import com.example.game.npc.NpcManager
import com.example.game.npc.NpcPersonalityTraits
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.settings.GameSettings
import com.example.game.world.DistrictId
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Phase 3.3.3 Focused Automated Verification Suite:
 * - Six core emotions (Happiness, Sadness, Anger, Fear, Surprise, Neutral) & smooth decay transitions
 * - Personality- and player-behavior-driven emotional divergence
 * - Natural blinking cadence, eye contact UV gaze limits & distinct per-emotion facial expressions
 * - Conversation gesture synchronization with Phase 3.3.2 branching dialogue
 * - Real Male/Female GLB skeletal animation stability under rapid clip + head roll + posture overlays
 * - Shader precision safety, mobile LOD gating & 100% offline compliance
 */
class Phase333NpcEmotionsAndGesturesTest {

    private fun makeNpc(
        id: Int,
        personality: NpcPersonalityTraits,
        body: BodyPreset = BodyPreset.MALE,
        lod: NpcLodLevel = NpcLodLevel.NEAR_HIGH
    ): NpcInstance {
        val preset = NpcAppearanceCatalog.presets.first { it.bodyPreset == body }
        val profile = NpcIdentityProfile(
            identityId = "test_npc_$id",
            tier = NpcIdentityTier.AMBIENT_DETERMINISTIC,
            fullName = "Test Resident $id",
            occupation = "Harbor Clerk",
            backgroundSummary = "Works near the Sunset Bay promenade.",
            homeDistrict = DistrictId.SUNSET_DISTRICT,
            archetype = preset.archetype,
            bodyPreset = body,
            personality = personality,
            generationSeed = 1000 + id * 37
        )
        return NpcInstance(poolSlot = id % 48).apply {
            activate(
                id = id,
                spawnSeed = 1000 + id * 37,
                appearance = preset,
                spawnPos = Vec3(0f, 0f, 0f),
                initialYawDeg = 0f,
                district = DistrictId.SUNSET_DISTRICT,
                identityProfile = profile
            )
            lodLevel = lod
            isInCameraFrustum = true
        }
    }

    private fun loadGlbAsset(assetFileName: String): com.example.game.gltf.GltfAsset {
        val candidates = listOf(
            File("src/main/assets/models/$assetFileName"),
            File("app/src/main/assets/models/$assetFileName")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate GLB asset $assetFileName from ${File(".").absolutePath}")
        val res = GltfLoader.loadGlb(file.readBytes(), assetFileName)
        assertTrue("GLB $assetFileName must load cleanly", res is GltfLoadResult.Success)
        return (res as GltfLoadResult.Success).asset
    }

    @Test
    fun allSixEmotionsTransitionAndDecaySmoothlyByPersonality() {
        val system = NpcEmotionSystem()
        val npc = makeNpc(
            id = 1,
            personality = NpcPersonalityTraits(
                friendliness = 0.55f,
                confidence = 0.55f,
                patience = 0.55f,
                aggression = 0.35f
            )
        )
        val playerPos = Vec3(0f, 0f, 2.5f)

        // Verify every one of the 6 core emotions activates smoothly and stays finite
        for (emotion in NpcEmotion.entries) {
            val targetIntensity = if (emotion == NpcEmotion.NEUTRAL) 0.1f else 0.85f
            system.setEmotionTarget(npc, emotion, targetIntensity, holdSec = 0.4f)
            assertEquals(emotion, npc.emotionState.emotion)

            var prevIntensity = npc.emotionState.intensity
            var maxSingleStepDelta = 0f
            repeat(24) {
                system.updateNpc(npc, dt = 0.033f, playerPos = playerPos, playerInVehicle = false)
                val cur = npc.emotionState.intensity
                assertTrue("Intensity must be finite & in [0,1]", cur.isFinite() && cur in 0f..1f)
                maxSingleStepDelta = maxOf(maxSingleStepDelta, abs(cur - prevIntensity))
                prevIntensity = cur
            }
            assertTrue("Emotion intensity must blend smoothly without instantaneous teleport snaps", maxSingleStepDelta < 0.35f)
        }

        // Verify sustained emotion decays naturally back to NEUTRAL after hold expires
        system.setEmotionTarget(npc, NpcEmotion.FEAR, 0.90f, holdSec = 0.25f)
        repeat(240) {
            system.updateNpc(npc, dt = 0.05f, playerPos = playerPos, playerInVehicle = false)
        }
        assertEquals("Fear should decay smoothly back to NEUTRAL baseline", NpcEmotion.NEUTRAL, npc.emotionState.emotion)
        assertTrue("Decayed intensity should settle low", npc.emotionState.intensity < 0.12f)
    }

    @Test
    fun personalityAndPlayerBehaviorProduceDivergentEmotionalReactions() {
        val system = NpcEmotionSystem()

        val warmNpc = makeNpc(10, NpcPersonalityTraits(0.92f, 0.72f, 0.80f, 0.12f))
        val bluntNpc = makeNpc(11, NpcPersonalityTraits(0.18f, 0.85f, 0.22f, 0.88f))
        val timidNpc = makeNpc(12, NpcPersonalityTraits(0.45f, 0.18f, 0.55f, 0.15f))
        val inpatientNpc = makeNpc(13, NpcPersonalityTraits(0.40f, 0.50f, 0.20f, 0.25f))

        // 1. Calm player approach -> Warm = HAPPINESS + WARM_WAVE, Blunt = ANGER, Timid = SURPRISE
        system.applyGameplayStimulus(warmNpc, NpcEmotionalStimulus.PLAYER_CALM_APPROACH)
        system.applyGameplayStimulus(bluntNpc, NpcEmotionalStimulus.PLAYER_CALM_APPROACH)
        system.applyGameplayStimulus(timidNpc, NpcEmotionalStimulus.PLAYER_CALM_APPROACH)
        assertEquals(NpcEmotion.HAPPINESS, warmNpc.emotionState.emotion)
        assertEquals(NpcBodyGesture.WARM_WAVE, warmNpc.emotionState.activeGesture)
        assertEquals(NpcEmotion.ANGER, bluntNpc.emotionState.emotion)
        assertEquals(NpcEmotion.SURPRISE, timidNpc.emotionState.emotion)

        // 2. Vehicle horn -> Blunt = ANGER, Timid = FEAR, Confident-Warm = SURPRISE
        system.applyGameplayStimulus(bluntNpc, NpcEmotionalStimulus.VEHICLE_HORN)
        system.applyGameplayStimulus(timidNpc, NpcEmotionalStimulus.VEHICLE_HORN)
        system.applyGameplayStimulus(warmNpc, NpcEmotionalStimulus.VEHICLE_HORN)
        assertEquals(NpcEmotion.ANGER, bluntNpc.emotionState.emotion)
        assertEquals(NpcEmotion.FEAR, timidNpc.emotionState.emotion)
        assertEquals(NpcEmotion.SURPRISE, warmNpc.emotionState.emotion)

        // 3. Long red-light wait on low-patience, low-aggression NPC -> SADNESS + SLUMP_DEJECTED
        system.applyGameplayStimulus(inpatientNpc, NpcEmotionalStimulus.RED_LIGHT_WAIT_LONG)
        assertEquals(NpcEmotion.SADNESS, inpatientNpc.emotionState.emotion)
        assertEquals(NpcBodyGesture.SLUMP_DEJECTED, inpatientNpc.emotionState.activeGesture)

        // 4. Sprinting close to player -> Blunt = ANGER, Timid = FEAR
        system.applyGameplayStimulus(bluntNpc, NpcEmotionalStimulus.PLAYER_SPRINT_CLOSE)
        system.applyGameplayStimulus(timidNpc, NpcEmotionalStimulus.PLAYER_SPRINT_CLOSE)
        assertEquals(NpcEmotion.ANGER, bluntNpc.emotionState.emotion)
        assertEquals(NpcEmotion.FEAR, timidNpc.emotionState.emotion)
    }

    @Test
    fun naturalBlinkingEyeContactAndFacialExpressionsStayBoundedAndDistinct() {
        val system = NpcEmotionSystem()
        val npc = makeNpc(20, NpcPersonalityTraits(0.75f, 0.75f, 0.70f, 0.20f))
        npc.isInteractingWithPlayer = true
        npc.headLookYawDeg = 22f
        npc.headLookPitchDeg = -6f
        val playerPos = Vec3(1.2f, 0f, 2.2f)

        // Simulate 12 seconds of conversation and verify periodic natural blinking + bounded gaze
        var sawMidBlink = false
        for (step in 0 until 400) {
            system.updateNpc(npc, dt = 0.03f, playerPos = playerPos, playerInVehicle = false)
            val f = npc.emotionState.snapshotFacialParams()
            if (f.blinkAmount > 0.45f) sawMidBlink = true
            assertTrue(f.blinkAmount in 0f..1f)
            assertTrue(f.smileCurve in -1f..1f)
            assertTrue(f.browHeight in -1f..1f)
            assertTrue(f.browFurrow in -1f..1f)
            assertTrue(f.eyeWiden in -0.45f..1f)
            assertTrue(f.mouthOpen in 0f..1f)
            assertTrue(abs(f.eyeGazeU) <= NpcEmotionSystem.MAX_EYE_GAZE_U + 1e-5f)
            assertTrue(abs(f.eyeGazeV) <= NpcEmotionSystem.MAX_EYE_GAZE_V + 1e-5f)
        }
        assertTrue("NPC must blink naturally during sustained interaction", sawMidBlink)
        assertTrue("Multiple blink cycles should complete over 12s", npc.emotionState.completedBlinkCount >= 2)
        assertTrue("Eye contact strength must engage during conversation", npc.emotionState.eyeContactStrength > 0.6f)

        // Verify distinct facial signatures across emotions
        fun sampleEmotion(e: NpcEmotion): com.example.game.npc.NpcFacialExpressionParams {
            system.setEmotionTarget(npc, e, 0.90f, holdSec = 5f)
            repeat(40) { system.updateNpc(npc, dt = 0.033f, playerPos = playerPos, playerInVehicle = false) }
            return npc.emotionState.snapshotFacialParams()
        }

        val happy = sampleEmotion(NpcEmotion.HAPPINESS)
        val sad = sampleEmotion(NpcEmotion.SADNESS)
        val angry = sampleEmotion(NpcEmotion.ANGER)
        val fear = sampleEmotion(NpcEmotion.FEAR)
        val surprise = sampleEmotion(NpcEmotion.SURPRISE)

        assertTrue("Happy must smile strongly", happy.smileCurve > 0.55f)
        assertTrue("Sad must frown with upturned inner brows", sad.smileCurve < -0.45f && sad.browFurrow < -0.45f)
        assertTrue("Anger must furrow brows inward & lower brow height", angry.browFurrow > 0.55f && angry.browHeight < -0.30f)
        assertTrue("Fear must widen eyes & open mouth", fear.eyeWiden > 0.55f && fear.mouthOpen > 0.35f)
        assertTrue("Surprise must raise brows highest & widen eyes", surprise.browHeight > 0.65f && surprise.eyeWiden > 0.65f)
    }

    @Test
    fun conversationGesturesAndEmotionsSynchronizeWithBranchingDialogue() {
        val world = WorldManager()
        val manager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val warmNpc = makeNpc(30, NpcPersonalityTraits(0.92f, 0.70f, 0.85f, 0.10f))
        val bluntNpc = makeNpc(31, NpcPersonalityTraits(0.15f, 0.86f, 0.18f, 0.90f))
        val pool = listOf(warmNpc, bluntNpc)

        // Approach warm NPC and start conversation
        warmNpc.x = 0f; warmNpc.z = 1.6f
        bluntNpc.x = 20f; bluntNpc.z = 20f
        val playerPos = Vec3(0f, 0f, 0f)
        manager.interactionSystem.update(pool, playerPos, playerInVehicle = false, dt = 0.016f)
        val openSession = manager.interactionSystem.startInteraction(pool, playerPos)
        assertNotNull(openSession)
        assertEquals(NpcEmotion.HAPPINESS, openSession!!.emotion)
        assertEquals(NpcBodyGesture.WARM_WAVE, warmNpc.emotionState.activeGesture)
        assertEquals(NpcBodyGesture.WARM_WAVE.displayLabel, openSession.activeGestureLabel)

        // Advance to introduction -> gesture updates to expressive talking
        val introSession = manager.interactionSystem.selectOption(pool, playerPos, NpcDialogueEngine.OPTION_INTRODUCE)
        assertNotNull(introSession)
        assertEquals(NpcEmotion.HAPPINESS, introSession!!.emotion)
        assertEquals(NpcBodyGesture.OPEN_TALK, warmNpc.emotionState.activeGesture)

        // Advance to closing farewell -> parting wave synchronized
        val closeSession = manager.interactionSystem.selectOption(pool, playerPos, NpcDialogueEngine.OPTION_FAREWELL)
        assertNotNull(closeSession)
        assertTrue(closeSession!!.isClosing)
        assertEquals(NpcBodyGesture.FAREWELL_WAVE, warmNpc.emotionState.activeGesture)
        manager.interactionSystem.endInteraction(pool)

        // Now converse with blunt NPC -> starts annoyed/checking watch instead of warm wave
        warmNpc.x = 30f; warmNpc.z = 30f
        bluntNpc.x = 0f; bluntNpc.z = 1.6f
        manager.interactionSystem.update(pool, playerPos, playerInVehicle = false, dt = 0.016f)
        val bluntOpen = manager.interactionSystem.startInteraction(pool, playerPos)
        assertNotNull(bluntOpen)
        assertEquals(NpcEmotion.ANGER, bluntOpen!!.emotion)
        assertNotEquals(NpcBodyGesture.WARM_WAVE, bluntNpc.emotionState.activeGesture)

        // Verify seated gesture mapping preserves bench posture cleanly
        assertEquals(AnimationState.NPC_SIT_IDLE, NpcBodyGesture.OPEN_TALK.toAnimationState(isSeated = true))
        assertEquals(AnimationState.NPC_WAVE, NpcBodyGesture.WARM_WAVE.toAnimationState(isSeated = false))
        assertEquals(AnimationState.NPC_CHECK_WATCH, NpcBodyGesture.CHECK_WATCH_IMPATIENT.toAnimationState(isSeated = false))
    }

    @Test
    fun skeletalAnimationStabilityAcrossRapidEmotionAndGestureTransitions() {
        val assetFiles = listOf("character_male.glb", "character_female.glb")
        val clipsToStress = listOf(
            AnimationState.NPC_STAND_RELAXED,
            AnimationState.NPC_WAVE,
            AnimationState.NPC_TALK,
            AnimationState.NPC_CHECK_WATCH,
            AnimationState.NPC_LOOK_AROUND,
            AnimationState.NPC_STARTLED,
            AnimationState.NPC_SIDESTEP,
            AnimationState.WALK,
            AnimationState.JOG,
            AnimationState.NPC_SIT_IDLE
        )

        val outPos = FloatArray(3)
        for (fileName in assetFiles) {
            val asset = loadGlbAsset(fileName)
            val animator = SkeletalAnimator(asset)

            // Stress rapid clip cross-fades combined with head look, head roll, expressive posture & NaN guard inputs
            clipsToStress.forEachIndexed { idx, clip ->
                animator.playClip(clip.clipName, blendTimeSec = 0.16f, loop = clip.loop)

                // Include extreme out-of-range & NaN stress values to verify clamping prevents distortion
                if (idx == 0) {
                    animator.setHeadLookTarget(Float.NaN, Float.POSITIVE_INFINITY, -999f)
                    animator.setExpressivePosture(Float.NaN, 120f, -120f, 360f)
                } else {
                    val sign = if (idx % 2 == 0) 1f else -1f
                    animator.setHeadLookTarget(sign * 42f, sign * 18f, sign * 12f)
                    animator.setExpressivePosture(sign * 8f, sign * 9f, sign * 10f, sign * 14f)
                }

                repeat(8) {
                    animator.update(dt = 0.033f, playbackSpeed = 1f, isLocomotionStride = false, groundAligned = clip != AnimationState.NPC_SIT_IDLE)

                    // Every skin matrix element must remain finite
                    for (m in animator.skinMatrices) {
                        assertTrue("$fileName skin matrix contained non-finite value on $clip", m.isFinite())
                    }
                }

                // CPU-skin all vertices of every primitive to verify humanoid proportions stay distortion-free
                var minX = Float.POSITIVE_INFINITY
                var maxX = Float.NEGATIVE_INFINITY
                var minY = Float.POSITIVE_INFINITY
                var maxY = Float.NEGATIVE_INFINITY
                var minZ = Float.POSITIVE_INFINITY
                var maxZ = Float.NEGATIVE_INFINITY

                for (prim in asset.primitives) {
                    val vCount = prim.positions.size / 3
                    for (v in 0 until vCount step 4) {
                        animator.skinVertexCpu(prim, v, outPos)
                        assertTrue("$fileName skinned vertex X finite on $clip", outPos[0].isFinite())
                        assertTrue("$fileName skinned vertex Y finite on $clip", outPos[1].isFinite())
                        assertTrue("$fileName skinned vertex Z finite on $clip", outPos[2].isFinite())
                        minX = minOf(minX, outPos[0]); maxX = maxOf(maxX, outPos[0])
                        minY = minOf(minY, outPos[1]); maxY = maxOf(maxY, outPos[1])
                        minZ = minOf(minZ, outPos[2]); maxZ = maxOf(maxZ, outPos[2])
                    }
                }

                val height = maxY - minY
                val width = maxX - minX
                val depth = maxZ - minZ
                if (clip != AnimationState.NPC_SIT_IDLE) {
                    assertTrue("$fileName standing height ($height) must stay anatomically valid on $clip", height in 1.45f..2.05f)
                } else {
                    assertTrue("$fileName seated height ($height) must stay anatomically valid", height in 1.05f..1.85f)
                }
                assertTrue("$fileName width ($width) must not explode/stretch on $clip", width in 0.25f..1.45f)
                assertTrue("$fileName depth ($depth) must not explode/stretch on $clip", depth in 0.18f..1.45f)
            }
        }
    }

    @Test
    fun shaderSourcePreservesCrossStagePrecisionAndFragmentFaceExpressions() {
        val frag = ShaderProgram.SKINNED_PBR_FRAGMENT
        val vert = ShaderProgram.SKINNED_VERTEX

        assertTrue("Fragment shader must declare uFaceExprEnabled", frag.contains("uniform int uFaceExprEnabled;"))
        assertTrue("Fragment shader must declare uFaceExpr", frag.contains("uniform vec4 uFaceExpr;"))
        assertTrue("Fragment shader must declare uFaceExpr2", frag.contains("uniform vec4 uFaceExpr2;"))
        assertTrue("Fragment shader must evaluate face expression helper", frag.contains("evaluateFaceExpressionSrgb"))
        // Keeping facial uniforms strictly fragment-only prevents any GLSL cross-stage precision mismatch
        assertFalse("Vertex shader must not declare uFaceExpr", vert.contains("uFaceExpr"))
    }

    @Test
    fun lodGatingMobileOptimizationAndOfflineCompliancePreserved() {
        val system = NpcEmotionSystem()
        val farNpc = makeNpc(40, NpcPersonalityTraits(0.8f, 0.6f, 0.7f, 0.2f), lod = NpcLodLevel.FAR_LOW)
        system.setEmotionTarget(farNpc, NpcEmotion.HAPPINESS, 0.85f, holdSec = 2f)
        repeat(60) {
            system.updateNpc(farNpc, dt = 0.05f, playerPos = Vec3(0f, 0f, 2f), playerInVehicle = false)
        }
        assertEquals("FAR_LOW NPC must skip blink computation to save mobile CPU/GPU", 0f, farNpc.emotionState.blinkAmount, 1e-4f)
        assertEquals("FAR_LOW NPC must skip eye-contact overhead", 0f, farNpc.emotionState.eyeContactStrength, 1e-4f)

        // Full NpcManager simulation step runs cleanly with emotions integrated
        val world = WorldManager()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val settings = GameSettings()
        repeat(20) { i ->
            npcManager.stepSimulation(
                dt = 0.033f,
                elapsedWorldSec = i * 0.033f,
                playerPos = Vec3(0f, 0f, 0f),
                playerVel = Vec3(0f, 0f, 0f),
                playerInVehicle = false,
                cameraPos = Vec3(0f, 2f, -5f),
                cameraYawDeg = 0f,
                vehicles = emptyList(),
                settings = settings,
                adaptivePopulationMultiplier = 1f,
                playerAppearance = null
            )
        }
        assertTrue("NPC population must stay active during emotion-integrated simulation", npcManager.getActiveNpcCount() > 0)

        // Offline guarantee: zero INTERNET permission in AndroidManifest.xml
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .firstOrNull { it.exists() }
            ?: error("AndroidManifest.xml not found")
        val manifestText = manifest.readText()
        assertFalse("App must remain 100% offline with zero INTERNET permission", manifestText.contains("android.permission.INTERNET"))
    }
}
