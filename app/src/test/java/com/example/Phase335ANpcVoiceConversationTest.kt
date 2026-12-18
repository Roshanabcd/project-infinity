package com.example

import com.example.game.audio.OfflineStereoAudioMixer
import com.example.game.core.GameManager
import com.example.game.gltf.MiniJsonParser
import com.example.game.math.Vec3
import com.example.game.npc.DialogueMood
import com.example.game.npc.NpcArchetype
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcConversationMode
import com.example.game.npc.NpcDialogueEngine
import com.example.game.npc.NpcEmotion
import com.example.game.npc.NpcEmotionalSpeechParams
import com.example.game.npc.NpcIdentityCatalog
import com.example.game.npc.NpcIdentityProfile
import com.example.game.npc.NpcIdentityTier
import com.example.game.npc.NpcInteractionSystem
import com.example.game.npc.NpcPersonalityTraits
import com.example.game.npc.NpcSpeechBackend
import com.example.game.npc.NpcVoiceContour
import com.example.game.npc.NpcVoiceDialogueSpec
import com.example.game.npc.NpcVoiceManager
import com.example.game.npc.OfflineFormantVoiceFallbackBackend
import com.example.game.player.BodyPreset
import com.example.game.settings.GameSettings
import com.example.game.settings.SettingsManager
import com.example.game.world.DistrictId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

/**
 * Phase 3.3.5-A Regression & Acceptance Test Suite:
 * Verifies offline NPC voice synthesis, distinct personality/identity voices, natural emotional
 * speech modulation, synchronized branching dialogue progression & lip-sync, Voice/Text mode
 * switching, compact message-icon HUD privacy contract, portable JSON spec 1:1 parity, and
 * full preservation of R1-R7 repairs, saves, NPC memories, and the 11-repository roadmap.
 */
class Phase335ANpcVoiceConversationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File("/app/applet", relativePath)
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from cwd=${File(".").absolutePath}")
    }

    @Test
    fun distinctNpcVoicesAcrossGenderPersonalityArchetypeAndAll16PersistentResidents() {
        val residents = NpcIdentityCatalog.importantResidents
        assertEquals("Expected all 16 persistent residents", 16, residents.size)

        val profiles = residents.map { NpcVoiceDialogueSpec.deriveVoiceProfile(it) }
        val timbreLabels = profiles.map { it.timbreLabel }.toSet()
        assertEquals("All 16 persistent residents must have distinct voice timbre titles", 16, timbreLabels.size)

        // Determinism: deriving twice yields bit-identical voice parameters
        for (res in residents) {
            val a = NpcVoiceDialogueSpec.deriveVoiceProfile(res)
            val b = NpcVoiceDialogueSpec.deriveVoiceProfile(res)
            assertEquals("Voice derivation must be strictly deterministic for ${res.fullName}", a, b)
            assertTrue(a.basePitch in NpcVoiceDialogueSpec.MIN_PITCH..NpcVoiceDialogueSpec.MAX_PITCH)
            assertTrue(a.baseSpeechRate in NpcVoiceDialogueSpec.MIN_SPEECH_RATE..NpcVoiceDialogueSpec.MAX_SPEECH_RATE)
        }

        // Gender separation: female mean pitch & formant clearly above male mean pitch & formant
        val maleProfiles = profiles.filter { it.bodyPreset == BodyPreset.MALE }
        val femaleProfiles = profiles.filter { it.bodyPreset == BodyPreset.FEMALE }
        assertTrue(maleProfiles.isNotEmpty() && femaleProfiles.isNotEmpty())
        val maleAvgPitch = maleProfiles.map { it.basePitch }.average()
        val femaleAvgPitch = femaleProfiles.map { it.basePitch }.average()
        val maleAvgFormant = maleProfiles.map { it.formantBaseHz }.average()
        val femaleAvgFormant = femaleProfiles.map { it.formantBaseHz }.average()
        assertTrue(
            "Female average pitch ($femaleAvgPitch) must be higher than Male average pitch ($maleAvgPitch)",
            femaleAvgPitch > maleAvgPitch + 0.18
        )
        assertTrue(
            "Female average formant ($femaleAvgFormant Hz) must be higher than Male ($maleAvgFormant Hz)",
            femaleAvgFormant > maleAvgFormant + 60.0
        )

        // Personality contrast: warm patient NPC vs brusque impatient aggressive NPC
        val warmPatient = NpcIdentityProfile(
            identityId = "test_warm_patient",
            tier = NpcIdentityTier.AMBIENT_DETERMINISTIC,
            fullName = "Lena Cove",
            occupation = "Florist",
            backgroundSummary = "Warm local.",
            homeDistrict = DistrictId.SUNSET_DISTRICT,
            archetype = NpcArchetype.SHOP_WORKER,
            bodyPreset = BodyPreset.FEMALE,
            personality = NpcPersonalityTraits(friendliness = 0.95f, confidence = 0.70f, patience = 0.95f, aggression = 0.05f),
            preferredPresetId = "shop_f_apron",
            generationSeed = 777
        )
        val brusqueImpatient = warmPatient.copy(
            identityId = "test_brusque_impatient",
            personality = NpcPersonalityTraits(friendliness = 0.10f, confidence = 0.92f, patience = 0.08f, aggression = 0.92f),
            generationSeed = 777
        )
        val pWarm = NpcVoiceDialogueSpec.deriveVoiceProfile(warmPatient)
        val pBrusque = NpcVoiceDialogueSpec.deriveVoiceProfile(brusqueImpatient)
        assertTrue("Warm NPC should have higher warmth (${pWarm.warmth}) than brusque (${pBrusque.warmth})", pWarm.warmth > pBrusque.warmth)
        assertTrue("Impatient/aggressive NPC should speak faster (${pBrusque.baseSpeechRate}) than patient (${pWarm.baseSpeechRate})", pBrusque.baseSpeechRate > pWarm.baseSpeechRate + 0.08f)
        assertTrue("Warm NPC should have slightly lighter pitch (${pWarm.basePitch}) than aggressive (${pBrusque.basePitch})", pWarm.basePitch > pBrusque.basePitch)
    }

    @Test
    fun naturalEmotionalSpeechModulationCoversAll6EmotionsAnd7MoodsWithinBounds() {
        val maya = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_sunset_maya_solis" }
        val profile = NpcVoiceDialogueSpec.deriveVoiceProfile(maya)
        val sampleLine = "Welcome back to Sunset Avenue! Always good to see a friendly face near Infinity Plaza."

        val byEmotion = NpcEmotion.entries.associateWith { emo ->
            NpcVoiceDialogueSpec.resolveEmotionalSpeech(
                profile = profile,
                text = sampleLine,
                emotion = emo,
                emotionIntensity = 0.85f,
                mood = DialogueMood.ENGAGED
            )
        }

        // Bounds check across all 6 emotions
        for ((emo, params) in byEmotion) {
            assertTrue("$emo pitch in bounds", params.effectivePitch in NpcVoiceDialogueSpec.MIN_PITCH..NpcVoiceDialogueSpec.MAX_PITCH)
            assertTrue("$emo rate in bounds", params.effectiveSpeechRate in NpcVoiceDialogueSpec.MIN_SPEECH_RATE..NpcVoiceDialogueSpec.MAX_SPEECH_RATE)
            assertTrue("$emo volume in bounds", params.effectiveVolume in 0f..1f)
            assertTrue("$emo duration positive", params.estimatedDurationSec >= NpcVoiceDialogueSpec.MIN_UTTERANCE_DURATION_SEC)
        }

        val neutral = byEmotion.getValue(NpcEmotion.NEUTRAL)
        val happy = byEmotion.getValue(NpcEmotion.HAPPINESS)
        val sad = byEmotion.getValue(NpcEmotion.SADNESS)
        val angry = byEmotion.getValue(NpcEmotion.ANGER)
        val fearful = byEmotion.getValue(NpcEmotion.FEAR)
        val surprised = byEmotion.getValue(NpcEmotion.SURPRISE)

        assertTrue("Happiness raises pitch & pace above neutral", happy.effectivePitch > neutral.effectivePitch && happy.effectiveSpeechRate > neutral.effectiveSpeechRate)
        assertTrue("Sadness lowers pitch, pace & volume below neutral", sad.effectivePitch < neutral.effectivePitch && sad.effectiveSpeechRate < neutral.effectiveSpeechRate && sad.effectiveVolume < neutral.effectiveVolume)
        assertTrue("Anger lowers pitch while increasing pace & volume", angry.effectivePitch < neutral.effectivePitch && angry.effectiveSpeechRate > neutral.effectiveSpeechRate && angry.effectiveVolume > neutral.effectiveVolume)
        assertTrue("Fear elevates pitch & rate with tremolo contour", fearful.effectivePitch > neutral.effectivePitch && fearful.effectiveSpeechRate > neutral.effectiveSpeechRate && fearful.contour == NpcVoiceContour.TENSE_TREMOLO)
        assertTrue("Surprise peaks pitch with rising bright contour", surprised.effectivePitch > happy.effectivePitch && surprised.contour == NpcVoiceContour.RISING_BRIGHT)

        // Mood adjustments: IMPATIENT speaks brisker than THOUGHTFUL
        val impatient = NpcVoiceDialogueSpec.resolveEmotionalSpeech(profile, sampleLine, NpcEmotion.NEUTRAL, 0.5f, DialogueMood.IMPATIENT)
        val thoughtful = NpcVoiceDialogueSpec.resolveEmotionalSpeech(profile, sampleLine, NpcEmotion.NEUTRAL, 0.5f, DialogueMood.THOUGHTFUL)
        assertTrue("Impatient mood speaks faster than thoughtful mood", impatient.effectiveSpeechRate > thoughtful.effectiveSpeechRate + 0.10f)
    }

    @Test
    fun offlineFormantFallbackSynthesizerProducesDistinctNonClippingPcmWithoutNetwork() {
        val sergei = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_industrial_sergei_volkov" }
        val freya = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_countryside_freya_lindqvist" }

        val sergeiParams = NpcVoiceDialogueSpec.resolveEmotionalSpeech(
            profile = NpcVoiceDialogueSpec.deriveVoiceProfile(sergei),
            text = "Keep moving along the dockyard lane.",
            emotion = NpcEmotion.ANGER,
            emotionIntensity = 0.8f,
            mood = DialogueMood.BRUSQUE
        )
        val freyaParams = NpcVoiceDialogueSpec.resolveEmotionalSpeech(
            profile = NpcVoiceDialogueSpec.deriveVoiceProfile(freya),
            text = "The ridge pines are lovely in the afternoon breeze.",
            emotion = NpcEmotion.HAPPINESS,
            emotionIntensity = 0.8f,
            mood = DialogueMood.WELCOMING
        )

        val pcmSergei = OfflineFormantVoiceFallbackBackend.synthesizeFormantUtterancePcm(sergeiParams)
        val pcmFreya = OfflineFormantVoiceFallbackBackend.synthesizeFormantUtterancePcm(freyaParams)

        assertTrue("Sergei PCM buffer must be non-empty", pcmSergei.size >= 4000)
        assertTrue("Freya PCM buffer must be non-empty", pcmFreya.size >= 4000)

        val maxSergei = pcmSergei.maxOf { abs(it.toInt()) }
        val maxFreya = pcmFreya.maxOf { abs(it.toInt()) }
        assertTrue("Sergei PCM must be audible and non-clipping ($maxSergei)", maxSergei in 1500..31500)
        assertTrue("Freya PCM must be audible and non-clipping ($maxFreya)", maxFreya in 1500..31500)

        // Verify fallback backend integrates cleanly with pooled OfflineStereoAudioMixer
        val mixer = OfflineStereoAudioMixer(enableHardwarePlayback = false)
        val fallback = OfflineFormantVoiceFallbackBackend(mixer)
        var startedId: String? = null
        val ok = fallback.speak(
            utteranceId = "utt_fallback_1",
            params = freyaParams,
            onStart = { startedId = it },
            onDone = {},
            onError = {}
        )
        assertTrue("Fallback synth should submit voice into stereo mixer", ok)
        assertEquals("utt_fallback_1", startedId)
        assertEquals(1, mixer.activeVoiceCount())

        val stereoBlock = ShortArray(1024)
        assertTrue("Mixer should render audible stereo block", mixer.mixStereoBlock(stereoBlock, 512))
        assertTrue("Rendered stereo block must have non-zero signal", stereoBlock.any { it.toInt() != 0 })

        fallback.stop()
        assertEquals(0, mixer.activeVoiceCount())
        fallback.release()
    }

    @Test
    fun speechSynchronizesWithBranchingDialogueProgressionLipSyncClosingHoldAndModeSwitch() {
        val dir = tempFolder.newFolder("voice_sync_test")
        val gm = GameManager(storageDir = dir, enableAudioHardware = false)
        gm.startNewGame()

        // Position a calm active NPC right beside the player
        val playerPos = gm.playerController.position
        val npc = gm.npcManager.populationManager.pool.first { it.active }
        npc.x = playerPos.x + 1.8f
        npc.z = playerPos.z
        npc.state = NpcBehaviorState.STAND
        npc.isInteractingWithPlayer = false

        // Step 6 frames so HUD telemetry publishes proximity prompt
        repeat(6) { gm.stepSimulation(1f / 60f) }
        assertNotNull("Proximity prompt should appear near calm NPC", gm.npcInteractionPrompt.value)

        // 1. Open conversation in default VOICE mode -> automatically speaks opening turn
        assertEquals(NpcConversationMode.VOICE, gm.settingsManager.current.npcConversationMode)
        assertTrue("Opening conversation should succeed", gm.interactWithNearbyNpc())
        val openSession = gm.npcDialogueSession.value
        assertNotNull(openSession)
        assertTrue("Voice mode must begin speaking opening line automatically", openSession!!.isNpcSpeaking)
        assertTrue("Voice timbre label should be populated inside dialogue", openSession.voiceTimbreLabel.isNotBlank())
        assertEquals(1, gm.npcManager.voiceManager.playbackState.spokenUtteranceCount)
        val firstUtteranceId = gm.npcManager.voiceManager.playbackState.activeUtteranceId
        assertTrue(firstUtteranceId.isNotBlank())

        // 2. Step simulation (0.5s) -> verify speech progress advances & facial lip-sync opens NPC mouth
        repeat(30) { gm.stepSimulation(1f / 60f) }
        val midSession = gm.npcDialogueSession.value!!
        assertTrue(
            "Speech progress should advance during playback (before=${openSession.speechProgress}, now=${midSession.speechProgress})",
            midSession.speechProgress > openSession.speechProgress && midSession.speechProgress > 0.05f
        )
        assertTrue(
            "NPC facial speechEnvelope/mouthOpen must synchronize with active speech",
            npc.emotionState.speechEnvelope > 0.08f && npc.emotionState.mouthOpen > 0.08f
        )

        // 3. Select a non-closing branching dialogue option -> replaces previous utterance cleanly
        val branchOption = midSession.options.first { !it.endsConversation && it.id != NpcDialogueEngine.OPTION_FAREWELL }
        gm.selectNpcDialogueOption(branchOption.id)
        val secondSession = gm.npcDialogueSession.value
        assertNotNull(secondSession)
        assertEquals(2, gm.npcManager.voiceManager.playbackState.spokenUtteranceCount)
        assertNotEquals(
            "Selecting a new dialogue branch must trigger a fresh utterance ID",
            firstUtteranceId,
            gm.npcManager.voiceManager.playbackState.activeUtteranceId
        )
        assertTrue("New turn should be actively speaking", secondSession!!.isNpcSpeaking)

        // 4. Switch to TEXT mode -> immediately silences speech & persists preference
        gm.setNpcConversationMode(NpcConversationMode.TEXT)
        val textSession = gm.npcDialogueSession.value!!
        assertEquals(NpcConversationMode.TEXT, textSession.conversationMode)
        assertEquals(NpcConversationMode.TEXT, gm.settingsManager.current.npcConversationMode)
        assertFalse("Switching to Text mode must stop active speech immediately", textSession.isNpcSpeaking)
        assertFalse(gm.npcManager.voiceManager.playbackState.isSpeaking)

        // Advancing another turn while in TEXT mode stays silent (no new spoken utterance)
        val countBeforeTextTurn = gm.npcManager.voiceManager.playbackState.spokenUtteranceCount
        val nextOpt = textSession.options.firstOrNull { !it.endsConversation && it.id != NpcDialogueEngine.OPTION_FAREWELL }
        if (nextOpt != null) {
            gm.selectNpcDialogueOption(nextOpt.id)
            assertEquals("Text mode must not trigger spoken synthesis", countBeforeTextTurn, gm.npcManager.voiceManager.playbackState.spokenUtteranceCount)
            assertFalse(gm.npcDialogueSession.value!!.isNpcSpeaking)
        }

        // 5. Switch back to VOICE mode -> replays current turn automatically
        gm.setNpcConversationMode(NpcConversationMode.VOICE)
        val voiceAgain = gm.npcDialogueSession.value!!
        assertEquals(NpcConversationMode.VOICE, voiceAgain.conversationMode)
        assertTrue("Switching back to Voice mode replays current line", voiceAgain.isNpcSpeaking)
        assertEquals(countBeforeTextTurn + 1, gm.npcManager.voiceManager.playbackState.spokenUtteranceCount)

        // 6. Stop & Replay controls work cleanly
        gm.stopNpcDialogueVoice()
        assertFalse("Stop control silences playback", gm.npcDialogueSession.value!!.isNpcSpeaking)
        gm.replayNpcDialogueVoice()
        assertTrue("Replay control restarts spoken playback", gm.npcDialogueSession.value!!.isNpcSpeaking)

        // 7. Pause interrupts active speech safely
        gm.onAppPaused()
        assertFalse("App pause must stop active NPC voice immediately", gm.npcManager.voiceManager.playbackState.isSpeaking)
        gm.onAppResumed()

        // 8. End interaction stops voice and cleans up session
        gm.endNpcInteraction()
        assertNull(gm.npcDialogueSession.value)
        assertFalse(gm.npcManager.voiceManager.playbackState.isSpeaking)

        gm.release()
    }

    @Test
    fun closingFarewellHoldsAutoDismissUntilSpokenFarewellCompletes() {
        val dir = tempFolder.newFolder("farewell_hold_test")
        val gm = GameManager(storageDir = dir, enableAudioHardware = false)
        gm.startNewGame()

        val playerPos = gm.playerController.position
        val npc = gm.npcManager.populationManager.pool.first { it.active }
        npc.x = playerPos.x + 1.6f
        npc.z = playerPos.z
        npc.state = NpcBehaviorState.STAND

        gm.stepSimulation(1f / 60f)
        assertTrue(gm.interactWithNearbyNpc())

        // Inject a long farewell hold check via NpcInteractionSystem directly with active voice
        val closingOpt = gm.npcDialogueSession.value!!.options.firstOrNull {
            it.id == NpcDialogueEngine.OPTION_FAREWELL && !it.endsConversation
        }
        if (closingOpt != null) {
            gm.selectNpcDialogueOption(closingOpt.id)
            assertTrue("Farewell turn should enter closing state", gm.npcDialogueSession.value!!.isClosing)
            // While voice is actively speaking, stepping beyond 2.8s if utterance runs longer holds open;
            // once utterance finishes + grace expires, session auto-dismisses cleanly!
            var steps = 0
            while (gm.npcDialogueSession.value != null && steps < 600) {
                gm.stepSimulation(1f / 30f)
                steps++
            }
            assertNull("Closing farewell must auto-dismiss cleanly once spoken farewell completes", gm.npcDialogueSession.value)
            assertFalse("Voice must be stopped after auto-dismiss", gm.npcManager.voiceManager.playbackState.isSpeaking)
        }

        // Direct NpcInteractionSystem closing hold contract: while isVoiceActivelySpeaking == true,
        // closing does NOT dismiss at 2.8s (holds up to MAX_CLOSING_SPEECH_HOLD_SEC)
        val sys = gm.npcManager.interactionSystem
        npc.x = playerPos.x + 1.6f
        npc.z = playerPos.z
        npc.state = NpcBehaviorState.STAND
        sys.update(gm.npcManager.populationManager.pool, playerPos, playerInVehicle = false, dt = 0.05f)
        val opened = sys.startInteraction(gm.npcManager.populationManager.pool, playerPos)
        assertNotNull(opened)
        val bye = opened!!.options.firstOrNull { it.id == NpcDialogueEngine.OPTION_FAREWELL }
        if (bye != null && !bye.endsConversation) {
            val closing = sys.selectOption(gm.npcManager.populationManager.pool, playerPos, bye.id)
            assertNotNull(closing)
            assertTrue(closing!!.isClosing)
            // Step 3.5s while voice is STILL speaking -> must remain open!
            repeat(35) {
                sys.update(gm.npcManager.populationManager.pool, playerPos, playerInVehicle = false, dt = 0.1f, isVoiceActivelySpeaking = true)
            }
            assertNotNull(
                "Closing dialogue must stay open beyond ${NpcInteractionSystem.CLOSING_AUTO_DISMISS_SEC}s while farewell voice is still speaking",
                sys.activeSession
            )
            // Now voice finishes -> after grace (0.75s), dismisses cleanly!
            repeat(10) {
                sys.update(gm.npcManager.populationManager.pool, playerPos, playerInVehicle = false, dt = 0.1f, isVoiceActivelySpeaking = false)
            }
            assertNull("Closing dialogue must dismiss cleanly after farewell speech + grace completes", sys.activeSession)
        }

        gm.release()
    }

    @Test
    fun customBackendReceivesEmotionalVoiceParamsAndHardwareCallbackCompletion() {
        val captured = mutableListOf<Pair<String, NpcEmotionalSpeechParams>>()
        var lastDoneCallback: ((String) -> Unit)? = null
        var stopCount = 0

        val fakeTts = object : NpcSpeechBackend {
            override val isReady: Boolean = true
            override val isUsingFallbackSynth: Boolean = false
            override val backendDisplayLabel: String = "Test Offline TTS"

            override fun speak(
                utteranceId: String,
                params: NpcEmotionalSpeechParams,
                onStart: (String) -> Unit,
                onDone: (String) -> Unit,
                onError: (String) -> Unit
            ): Boolean {
                captured.add(utteranceId to params)
                lastDoneCallback = onDone
                onStart(utteranceId)
                return true
            }

            override fun stop() {
                stopCount++
            }

            override fun release() = Unit
        }

        val vm = NpcVoiceManager(appContext = null, enableAudioHardware = false, customBackend = fakeTts)
        val resident = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_civic_simone_adeyemi" }

        val spoke = vm.speakDialogueTurn(
            npcId = 42,
            identity = resident,
            text = "Stay hydrated and take care out there.",
            emotion = NpcEmotion.HAPPINESS,
            emotionIntensity = 0.75f,
            mood = DialogueMood.WELCOMING,
            settings = GameSettings(masterVolume = 0.9f, npcVoiceVolume = 0.85f)
        )
        assertTrue(spoke)
        assertEquals(1, captured.size)
        assertTrue(vm.playbackState.isSpeaking)
        assertEquals("Calm Clinical Alto", vm.playbackState.voiceTimbreLabel)

        // Fire real onDone callback -> speaking stops immediately & progress reaches 1.0
        val uttId = captured.first().first
        lastDoneCallback?.invoke(uttId)
        assertFalse(vm.playbackState.isSpeaking)
        assertEquals(1.0f, vm.playbackState.speechProgress, 0.001f)
        assertEquals(0f, vm.playbackState.lipSyncAmplitude, 0.001f)

        vm.release()
        assertTrue(stopCount >= 1)
    }

    @Test
    fun hudUsesCompactMessageIconOnlyAndDisplaysIdentityAndRelationshipOnlyInDialogue() {
        val hudSource = resolveRootFile("app/src/main/java/com/example/game/ui/HudOverlay.kt").readText()
        val dialogueSource = resolveRootFile("app/src/main/java/com/example/game/ui/NpcDialogueOverlay.kt").readText()

        // 1. HUD prompt block must NOT display NPC name, occupation, LOCAL badge, or relationship banner
        val promptBlockStart = hudSource.indexOf("if (npcInteractionPrompt != null)")
        assertTrue("HudOverlay must handle npcInteractionPrompt", promptBlockStart > 0)
        val promptBlockEnd = hudSource.indexOf("if (nearbyName != null)", promptBlockStart)
        assertTrue(promptBlockEnd > promptBlockStart)
        val promptBlock = hudSource.substring(promptBlockStart, promptBlockEnd)

        assertTrue("HUD proximity trigger must keep accessible npc_interact_button testTag", promptBlock.contains("npc_interact_button"))
        assertTrue("HUD proximity trigger must render compact message icon", promptBlock.contains("ChatBubbleOutline"))
        assertTrue("HUD proximity trigger must be compact 52.dp circular icon (>= 48dp)", promptBlock.contains(".size(52.dp)"))
        assertFalse("HUD proximity trigger must NOT render large TALK · name banner", promptBlock.contains("npcInteractionPrompt.npcName"))
        assertFalse("HUD proximity trigger must NOT render occupation on HUD", promptBlock.contains("npcInteractionPrompt.occupation"))
        assertFalse("HUD proximity trigger must NOT render relationship tier on HUD", promptBlock.contains("npcInteractionPrompt.relationshipTier"))
        assertFalse("HUD proximity trigger must NOT render LOCAL banner on HUD", promptBlock.contains("LOCAL ·"))

        // 2. Conversation UI MUST display identity, relationship, and Voice/Text mode selector
        assertTrue("Dialogue UI must render NPC identity name", dialogueSource.contains("session.npcName"))
        assertTrue("Dialogue UI must render occupation & home district", dialogueSource.contains("session.occupation"))
        assertTrue("Dialogue UI must render relationship badge", dialogueSource.contains("npc_dialogue_relationship_badge"))
        assertTrue("Dialogue UI must render Voice mode selector", dialogueSource.contains("npc_dialogue_mode_voice"))
        assertTrue("Dialogue UI must render Text mode selector", dialogueSource.contains("npc_dialogue_mode_text"))
        assertTrue("Dialogue UI must render Replay/Stop voice control", dialogueSource.contains("npc_dialogue_voice_replay_button"))
        assertTrue("Dialogue UI must render live speaking indicator", dialogueSource.contains("npc_dialogue_speaking_indicator"))
    }

    @Test
    fun settingsBackwardCompatibilityPersistsConversationModeAndVoiceVolume() {
        val dir = tempFolder.newFolder("voice_settings_test")

        // 1. Legacy v7 settings JSON (without npcConversationMode/npcVoiceVolume) migrates cleanly to defaults
        val legacyV7Json = """
            {
              "schemaVersion": 7,
              "graphicsQuality": "MEDIUM",
              "frameRateLimit": "FPS_45",
              "masterVolume": 0.80,
              "sfxVolume": 0.90
            }
        """.trimIndent()
        val migrated = GameSettings.fromJsonString(legacyV7Json)
        assertNotNull("Legacy v7 settings JSON must parse cleanly", migrated)
        assertEquals(NpcConversationMode.VOICE, migrated!!.npcConversationMode)
        assertEquals(0.90f, migrated.npcVoiceVolume, 0.001f)

        // 2. Saving TEXT mode & custom voice volume persists across SettingsManager reload
        val sm1 = SettingsManager(dir)
        sm1.update { it.copy(npcConversationMode = NpcConversationMode.TEXT, npcVoiceVolume = 0.65f) }

        val sm2 = SettingsManager(dir)
        assertEquals(NpcConversationMode.TEXT, sm2.current.npcConversationMode)
        assertEquals(0.65f, sm2.current.npcVoiceVolume, 0.001f)
    }

    @Test
    fun portableSpecsManifestBuildConfigAndPreservedSystemsHave1To1Parity() {
        // 1. Build revision & version (forward-compatible with Phase 3.3.x builds)
        assertTrue("Expected PHASE-3.3.x build revision, got ${BuildConfig.BUILD_REVISION}", BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3."))
        assertTrue("Expected versionName >= 3.3.x, got ${BuildConfig.VERSION_NAME}", BuildConfig.VERSION_NAME.startsWith("3.3."))
        assertTrue("Expected versionCode >= 21, got ${BuildConfig.VERSION_CODE}", BuildConfig.VERSION_CODE >= 21)

        // 2. AndroidManifest: strictly offline (zero INTERNET) + Android 11+ offline TTS_SERVICE query
        val manifest = resolveRootFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse("App must remain 100% offline with zero INTERNET permission", manifest.contains("android.permission.INTERNET"))
        assertTrue("Manifest must declare offline TTS_SERVICE query", manifest.contains("android.intent.action.TTS_SERVICE"))

        // 3. Portable JSON spec 1:1 parity with Kotlin NpcVoiceDialogueSpec
        val jsonText = resolveRootFile("app/src/main/assets/specs/npc_voice_dialogue_specs.json").readText()
        @Suppress("UNCHECKED_CAST")
        val root = MiniJsonParser(jsonText).parseValue() as Map<String, Any?>
        assertEquals(NpcVoiceDialogueSpec.SCHEMA_VERSION, (root["schemaVersion"] as Number).toInt())
        assertEquals(NpcVoiceDialogueSpec.SPEC_ID, root["specId"] as String)
        assertEquals(NpcVoiceDialogueSpec.REVISION, root["revision"] as String)
        assertTrue(root["offlineOnly"] as Boolean)
        assertFalse(root["paidApisRequired"] as Boolean)

        @Suppress("UNCHECKED_CAST")
        val hud = root["hudContract"] as Map<String, Any?>
        assertEquals(NpcVoiceDialogueSpec.PROXIMITY_PROMPT_STYLE, hud["proximityPromptStyle"] as String)
        assertEquals(NpcVoiceDialogueSpec.ICON_BUTTON_SIZE_DP, (hud["iconButtonSizeDp"] as Number).toInt())
        assertFalse(hud["showIdentityInHudPrompt"] as Boolean)
        assertFalse(hud["showRelationshipInHudPrompt"] as Boolean)
        assertTrue(hud["showIdentityAndRelationshipInDialogueOnly"] as Boolean)

        @Suppress("UNCHECKED_CAST")
        val bounds = root["voiceBounds"] as Map<String, Any?>
        assertEquals(NpcVoiceDialogueSpec.MIN_PITCH.toDouble(), (bounds["minPitch"] as Number).toDouble(), 0.001)
        assertEquals(NpcVoiceDialogueSpec.MAX_PITCH.toDouble(), (bounds["maxPitch"] as Number).toDouble(), 0.001)
        assertEquals(NpcVoiceDialogueSpec.MIN_SPEECH_RATE.toDouble(), (bounds["minSpeechRate"] as Number).toDouble(), 0.001)
        assertEquals(NpcVoiceDialogueSpec.MAX_SPEECH_RATE.toDouble(), (bounds["maxSpeechRate"] as Number).toDouble(), 0.001)

        @Suppress("UNCHECKED_CAST")
        val emotions = root["emotionSpeechProfiles"] as List<Map<String, Any?>>
        assertEquals(NpcEmotion.entries.size, emotions.size)
        for (e in emotions) {
            val kt = NpcVoiceDialogueSpec.emotionProfiles.getValue(NpcEmotion.valueOf(e["emotion"] as String))
            assertEquals(kt.pitchDelta.toDouble(), (e["pitchDelta"] as Number).toDouble(), 0.001)
            assertEquals(kt.rateDelta.toDouble(), (e["rateDelta"] as Number).toDouble(), 0.001)
            assertEquals(kt.volumeDelta.toDouble(), (e["volumeDelta"] as Number).toDouble(), 0.001)
            assertEquals(kt.contour.name, e["contour"] as String)
        }

        @Suppress("UNCHECKED_CAST")
        val residents = root["importantResidentVoicePresets"] as List<Map<String, Any?>>
        assertEquals(16, residents.size)
        for (r in residents) {
            val id = r["identityId"] as String
            val kt = NpcVoiceDialogueSpec.importantResidentPresets.getValue(id)
            assertEquals(kt.timbreTitle, r["timbreTitle"] as String)
            assertEquals(kt.pitchOffset.toDouble(), (r["pitchOffset"] as Number).toDouble(), 0.001)
            assertEquals(kt.rateOffset.toDouble(), (r["rateOffset"] as Number).toDouble(), 0.001)
        }

        // 4. Markdown spec & 11-repository roadmap preserved
        val md = resolveRootFile("NPC_VOICE_DIALOGUE_SPEC.md").readText()
        assertTrue(md.contains("PHASE-3.3.5-A"))
        assertTrue(md.contains("Android"))
        assertTrue(md.contains("Linux"))
        assertTrue(md.contains("Windows"))
        assertTrue(resolveRootFile("REPOSITORY_INTEGRATION_TRACKER.md").isFile)
    }

    @Test
    fun regressionPreservesNpcMemoriesSavesAndR1ToR7GameplayWithVoiceEnabled() {
        val dir = tempFolder.newFolder("voice_save_preserve_test")
        val gm = GameManager(storageDir = dir, enableAudioHardware = false)
        gm.startNewGame()

        val playerPos = gm.playerController.position
        val npc = gm.npcManager.populationManager.pool.first { it.active }
        npc.x = playerPos.x + 1.8f
        npc.z = playerPos.z
        npc.state = NpcBehaviorState.STAND

        gm.stepSimulation(1f / 60f)
        assertTrue(gm.interactWithNearbyNpc())
        val spokenIdentityId = npc.identity.identityId
        assertTrue(gm.npcManager.voiceManager.playbackState.isSpeaking)

        // Advance one dialogue turn so NPC memory records the interaction
        val opt = gm.npcDialogueSession.value!!.options.first { !it.endsConversation }
        gm.selectNpcDialogueOption(opt.id)
        gm.endNpcInteraction()

        // Save game + NPC state & verify round-trip reloads cleanly
        assertTrue("Save must succeed after voice conversation", gm.saveCurrentGame())
        val memAfter = gm.npcManager.memoryManager.getSnapshot(npc.identity)
        assertTrue("NPC memory must record conversation", memAfter.conversationCount >= 1)
        assertTrue("Saved npc_state.json must exist", File(dir, "npc_state.json").exists())
        assertTrue("Saved slot_0.json must exist", File(dir, "saves/slot_0.json").exists())

        gm.release()

        // Reload in fresh GameManager instance -> save & NPC memory intact!
        val gm2 = GameManager(storageDir = dir, enableAudioHardware = false)
        assertTrue("Fresh GameManager must recognize preserved local save", gm2.uiState.value.hasValidSave)
        assertTrue("Continue Game must succeed", gm2.continueGame())
        val reloadedRecord = gm2.npcManager.memoryManager.getRecord(spokenIdentityId)
        assertNotNull("Persisted NPC memory for $spokenIdentityId must survive reload", reloadedRecord)
        assertTrue("Persisted conversation count must be preserved", reloadedRecord!!.conversationCount >= 1)
        gm2.release()
    }
}
