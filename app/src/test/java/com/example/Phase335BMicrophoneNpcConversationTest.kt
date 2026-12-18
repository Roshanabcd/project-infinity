package com.example

import com.example.game.core.GameManager
import com.example.game.core.GameScreen
import com.example.game.math.Vec3
import com.example.game.npc.DialogueTopicCategory
import com.example.game.npc.MicFallbackReason
import com.example.game.npc.MicStartRequestResult
import com.example.game.npc.NpcConversationMode
import com.example.game.npc.NpcConversationTurnState
import com.example.game.npc.NpcDialogueOptionUi
import com.example.game.npc.NpcDialogueSession
import com.example.game.npc.NpcPersonalityTraits
import com.example.game.npc.NpcSpeechRecognitionBackend
import com.example.game.npc.NpcSpeechRecognitionListener
import com.example.game.npc.NpcSpokenResponseInterpreter
import com.example.game.npc.NpcVoiceConversationSpec
import com.example.game.npc.OfflineSpeechCapability
import com.example.game.npc.SpeechRecognitionErrorKind
import com.example.game.npc.SpokenIntentAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Phase335BMicrophoneNpcConversationTest {

    /**
     * Deterministic pure-JVM fake offline speech recognizer backend allowing exact simulation of
     * on-device speech availability, permission state, RMS levels, partial transcripts, final
     * n-best hypotheses, cancellations, and error fallbacks.
     */
    private class FakeOfflineSpeechBackend(
        var permissionGranted: Boolean = true,
        var offlineAvailable: Boolean = true,
        override var capability: OfflineSpeechCapability = OfflineSpeechCapability.ON_DEVICE_API31
    ) : NpcSpeechRecognitionBackend {

        var activeListener: NpcSpeechRecognitionListener? = null
            private set
        var isCurrentlyListening: Boolean = false
            private set
        var startCount: Int = 0
            private set
        var cancelCount: Int = 0
            private set
        var releaseCount: Int = 0
            private set

        override val isOfflineAvailable: Boolean
            get() = offlineAvailable && capability != OfflineSpeechCapability.UNAVAILABLE

        override val backendDisplayLabel: String
            get() = if (isOfflineAvailable) "On-Device Speech (Test)" else "Text Fallback"

        override fun hasMicrophonePermission(): Boolean = permissionGranted

        override fun startListening(listener: NpcSpeechRecognitionListener): Boolean {
            if (!permissionGranted || !isOfflineAvailable) return false
            startCount++
            isCurrentlyListening = true
            activeListener = listener
            listener.onReadyForSpeech()
            return true
        }

        override fun stopListening() {
            isCurrentlyListening = false
        }

        override fun cancelListening() {
            if (isCurrentlyListening) {
                cancelCount++
            }
            isCurrentlyListening = false
            activeListener = null
        }

        override fun release() {
            releaseCount++
            cancelListening()
        }

        fun emitRms(level: Float) {
            activeListener?.onRmsChanged(level)
        }

        fun emitPartial(text: String) {
            activeListener?.onPartialTranscript(text)
        }

        fun emitFinal(vararg candidates: String) {
            val l = activeListener
            isCurrentlyListening = false
            activeListener = null
            l?.onFinalTranscripts(candidates.toList())
        }

        fun emitError(kind: SpeechRecognitionErrorKind, detail: String = kind.name) {
            val l = activeListener
            isCurrentlyListening = false
            activeListener = null
            l?.onError(kind, detail)
        }
    }

    private fun resolveRootFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.firstOrNull { it.exists() } ?: File(relativePath)
    }

    private fun createStartedGameWithNearbyNpc(
        backend: FakeOfflineSpeechBackend
    ): Triple<GameManager, File, String> {
        val tempDir = Files.createTempDirectory("phase335b_mic_test_").toFile()
        val gm = GameManager(
            storageDir = tempDir,
            enableAudioHardware = false,
            customSpeechBackend = backend
        )
        gm.startNewGame()
        gm.stepSimulation(0.016f)

        val playerPos = gm.playerController.position
        val npc = gm.npcManager.populationManager.pool.first { it.active }
        npc.x = playerPos.x + 1.4f
        npc.z = playerPos.z + 0.3f
        npc.y = gm.worldManager.getTerrainHeight(npc.x, npc.z)

        gm.stepSimulation(0.016f)
        return Triple(gm, tempDir, npc.identity.identityId)
    }

    @Test
    fun portableSpecJsonMatchesKotlinSpecAndCrossPlatformContracts() {
        val jsonFile = resolveRootFile("app/src/main/assets/specs/npc_voice_conversation_specs.json")
        val mdFile = resolveRootFile("NPC_VOICE_CONVERSATION_SPEC.md")
        assertTrue("npc_voice_conversation_specs.json must exist", jsonFile.exists())
        assertTrue("NPC_VOICE_CONVERSATION_SPEC.md must exist", mdFile.exists())

        val json = jsonFile.readText()
        val md = mdFile.readText()

        assertTrue(json.contains("\"schemaVersion\": ${NpcVoiceConversationSpec.SCHEMA_VERSION}"))
        assertTrue(json.contains("\"specId\": \"${NpcVoiceConversationSpec.SPEC_ID}\""))
        assertTrue(json.contains("\"revision\": \"${NpcVoiceConversationSpec.REVISION}\""))
        assertTrue(json.contains("\"extendsSpecId\": \"${NpcVoiceConversationSpec.EXTENDS_SPEC_ID}\""))
        assertTrue(json.contains("\"offlineOnly\": true"))
        assertTrue(json.contains("\"paidApisRequired\": false"))
        assertTrue(json.contains("\"autoActivateMicOnConversationOpen\": false"))
        assertTrue(json.contains("\"postNpcSpeechEchoGuardSec\": 0.38"))
        assertTrue(json.contains("\"bargeInInterruptEchoGuardSec\": 0.22"))
        assertTrue(json.contains("\"selfEchoOverlapRejectThreshold\": 0.72"))
        assertTrue(json.contains("\"maxListenWindowSec\": 8.50"))
        assertTrue(json.contains("\"minAcceptConfidence\": 0.34"))

        // Cross-platform backend parity: Android, Linux, Windows
        assertTrue("Spec JSON must document Android backend", json.contains("\"android\""))
        assertTrue("Spec JSON must document Linux backend", json.contains("\"linux\""))
        assertTrue("Spec JSON must document Windows backend", json.contains("\"windows\""))
        assertTrue(
            "Spec MD must cover Android, Linux and Windows",
            md.contains("Android") && md.contains("Linux") && md.contains("Windows")
        )
        assertTrue("Spec MD must document 7 authorization gates", md.contains("7-gate", ignoreCase = true))
        assertTrue("Spec MD must document 3-layer echo prevention", md.contains("3-layer", ignoreCase = true))

        // Verify all 8 topic intent keyword rules exist in both JSON and Kotlin spec
        assertEquals(8, NpcVoiceConversationSpec.topicIntentRules.size)
        for (rule in NpcVoiceConversationSpec.topicIntentRules) {
            assertTrue("Rule ${rule.topicKey} must exist in JSON", json.contains("\"${rule.topicKey}\""))
            assertTrue("Rule ${rule.topicKey} must have keywords", rule.keywords.isNotEmpty())
        }
    }

    @Test
    fun sevenGateMicAuthorizationAndImmediateRevocationAcrossAllTransitions() {
        val backend = FakeOfflineSpeechBackend(permissionGranted = true, offlineAvailable = true)
        val (gm, tempDir, _) = createStartedGameWithNearbyNpc(backend)
        try {
            // Gate check: cannot activate microphone when no conversation is open
            assertEquals(MicStartRequestResult.NOT_AUTHORIZED_CONTEXT, gm.requestNpcVoiceListening())
            assertFalse(backend.isCurrentlyListening)
            assertEquals(0, backend.startCount)

            // Start conversation through compact message icon (VOICE mode default)
            val opened = gm.interactWithNearbyNpc()
            assertTrue("Compact message icon interaction must open conversation", opened)
            val session = gm.npcDialogueSession.value
            assertNotNull(session)
            assertEquals(NpcConversationMode.VOICE, session!!.conversationMode)

            // Mic MUST NEVER auto-activate when conversation opens
            assertFalse("Mic must never auto-activate on conversation open", session.isMicListening)
            assertFalse("Mic authorization must start false until explicit user action", session.isMicAuthorizedForSession)
            assertEquals(0, backend.startCount)

            // Wait out NPC greeting speech + 0.38 s post-speech echo guard
            repeat(180) { gm.stepSimulation(0.05f) }
            assertFalse("Mic must STILL be inactive after NPC finishes greeting", gm.npcDialogueSession.value!!.isMicListening)
            assertEquals(0, backend.startCount)

            // Explicitly authorize mic inside active VOICE conversation
            val startRes = gm.requestNpcVoiceListening()
            assertEquals(MicStartRequestResult.LISTENING_STARTED, startRes)
            assertTrue(gm.npcDialogueSession.value!!.isMicListening)
            assertTrue(gm.npcDialogueSession.value!!.isMicAuthorizedForSession)
            assertTrue(backend.isCurrentlyListening)

            // Revocation #1: Switch to TEXT mode -> immediately cancels & revokes mic
            gm.setNpcConversationMode(NpcConversationMode.TEXT)
            assertFalse(backend.isCurrentlyListening)
            assertFalse(gm.npcDialogueSession.value!!.isMicListening)
            assertFalse(gm.npcDialogueSession.value!!.isMicAuthorizedForSession)
            assertEquals(MicStartRequestResult.NOT_AUTHORIZED_CONTEXT, gm.requestNpcVoiceListening())

            // Switch back to VOICE mode (re-speaks active line) -> wait for speech + guard -> test Revocation #2: openWorldMap()
            gm.setNpcConversationMode(NpcConversationMode.VOICE)
            repeat(180) { gm.stepSimulation(0.05f) }
            assertEquals(MicStartRequestResult.LISTENING_STARTED, gm.requestNpcVoiceListening())
            assertTrue(backend.isCurrentlyListening)
            gm.openWorldMap(GameScreen.PLAYING)
            assertFalse("Opening World Map must immediately stop microphone", backend.isCurrentlyListening)
            assertEquals(MicStartRequestResult.NOT_AUTHORIZED_CONTEXT, gm.requestNpcVoiceListening())
            gm.closeWorldMap()

            // Re-authorize -> test Revocation #3: pauseGame()
            assertEquals(MicStartRequestResult.LISTENING_STARTED, gm.requestNpcVoiceListening())
            assertTrue(backend.isCurrentlyListening)
            gm.pauseGame()
            assertFalse("Pausing game must immediately stop microphone", backend.isCurrentlyListening)
            assertNull(gm.npcDialogueSession.value)
            gm.resumeGame()

            // Re-open conversation -> authorize -> test Revocation #4: walk-away (> 5.4 m)
            val nearbyNpc = gm.npcManager.populationManager.pool.first { it.active }
            nearbyNpc.x = gm.playerController.position.x + 1.4f
            nearbyNpc.z = gm.playerController.position.z + 0.3f
            nearbyNpc.y = gm.worldManager.getTerrainHeight(nearbyNpc.x, nearbyNpc.z)
            gm.stepSimulation(0.05f)
            assertTrue(gm.interactWithNearbyNpc())
            repeat(180) { gm.stepSimulation(0.05f) }
            assertEquals(MicStartRequestResult.LISTENING_STARTED, gm.requestNpcVoiceListening())
            assertTrue(backend.isCurrentlyListening)
            gm.playerController.placeOnVehicleExit(
                pos = gm.playerController.position + Vec3(12f, 0f, 0f),
                yaw = gm.playerController.yawDeg
            )
            gm.stepSimulation(0.05f)
            assertFalse("Walking away from NPC must revoke and stop microphone", backend.isCurrentlyListening)
            assertNull("Walking away closes conversation cleanly", gm.npcDialogueSession.value)

            // Re-position next to NPC -> open -> authorize -> test Revocation #5: onAppPaused() & release()
            val npc = gm.npcManager.populationManager.pool.first { it.active }
            gm.playerController.placeOnVehicleExit(
                pos = Vec3(npc.x - 1.3f, npc.y, npc.z),
                yaw = 90f
            )
            gm.stepSimulation(0.05f)
            assertTrue(gm.interactWithNearbyNpc())
            repeat(180) { gm.stepSimulation(0.05f) }
            assertEquals(MicStartRequestResult.LISTENING_STARTED, gm.requestNpcVoiceListening())
            assertTrue(backend.isCurrentlyListening)
            gm.onAppPaused()
            assertFalse("App backgrounding must immediately stop microphone", backend.isCurrentlyListening)
            gm.onAppResumed()

            // Direct 7-gate pure-function checks
            assertTrue(
                NpcVoiceConversationSpec.canActivateMicrophone(
                    isPlayingScreen = true,
                    isPlayerInVehicle = false,
                    hasActiveNonClosingSession = true,
                    conversationMode = NpcConversationMode.VOICE,
                    hasMicPermission = true,
                    isConversationMicAuthorized = true,
                    isNpcSpeaking = false,
                    echoGuardRemainingSec = 0f,
                    isPaused = false,
                    offlineSpeechAvailable = true
                )
            )
            // Flipping ANY single gate must return false
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(false, false, true, NpcConversationMode.VOICE, true, true, false, 0f, false, true))
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(true, true, true, NpcConversationMode.VOICE, true, true, false, 0f, false, true))
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(true, false, false, NpcConversationMode.VOICE, true, true, false, 0f, false, true))
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(true, false, true, NpcConversationMode.TEXT, true, true, false, 0f, false, true))
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(true, false, true, NpcConversationMode.VOICE, false, true, false, 0f, false, true))
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(true, false, true, NpcConversationMode.VOICE, true, false, false, 0f, false, true))
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(true, false, true, NpcConversationMode.VOICE, true, true, true, 0f, false, true))
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(true, false, true, NpcConversationMode.VOICE, true, true, false, 0.10f, false, true))
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(true, false, true, NpcConversationMode.VOICE, true, true, false, 0f, true, true))
            assertFalse(NpcVoiceConversationSpec.canActivateMicrophone(true, false, true, NpcConversationMode.VOICE, true, true, false, 0f, false, false))
        } finally {
            gm.release()
            assertEquals(1, backend.releaseCount)
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun threeLayerEchoLoopPreventionGuaranteesHalfDuplexAndSelfEchoRejection() {
        val backend = FakeOfflineSpeechBackend(permissionGranted = true, offlineAvailable = true)
        val (gm, tempDir, _) = createStartedGameWithNearbyNpc(backend)
        try {
            assertTrue(gm.interactWithNearbyNpc())
            val opening = gm.npcDialogueSession.value!!
            assertTrue("NPC should be speaking its opening greeting in VOICE mode", opening.isNpcSpeaking)
            assertFalse("Mic MUST NOT be listening while NPC is speaking", opening.isMicListening)

            // Barge-in interruption while NPC is speaking:
            // Must stop NPC speech immediately AND hold microphone closed for 0.22 s barge-in echo guard
            val bargeRes = gm.requestNpcVoiceListening()
            assertEquals(MicStartRequestResult.INTERRUPTED_WAITING_ECHO_GUARD, bargeRes)
            val duringGuard = gm.npcDialogueSession.value!!
            assertFalse("NPC speech must be stopped immediately on barge-in", duringGuard.isNpcSpeaking)
            assertFalse("Mic must remain closed during 0.22 s barge-in echo guard", duringGuard.isMicListening)
            assertTrue("Echo guard must be active", duringGuard.echoGuardActive)
            assertFalse(backend.isCurrentlyListening)

            // Advance 0.10 s (< 0.22 s): mic MUST still be closed
            repeat(2) { gm.stepSimulation(0.05f) }
            assertFalse("Mic must stay closed before 0.22 s guard expires", gm.npcDialogueSession.value!!.isMicListening)
            assertFalse(backend.isCurrentlyListening)

            // Advance another 0.15 s (total 0.25 s > 0.22 s): mic opens cleanly with NPC silent
            repeat(3) { gm.stepSimulation(0.05f) }
            val listeningSession = gm.npcDialogueSession.value!!
            assertTrue("Mic should open cleanly once barge-in echo guard expires", listeningSession.isMicListening)
            assertFalse("Half-duplex invariant: NPC cannot be speaking while mic listens", listeningSession.isNpcSpeaking)
            assertTrue(backend.isCurrentlyListening)

            // Layer #3: Speaker-bleed self-echo test — feed NPC's own message back into mic!
            val npcOwnLine = listeningSession.message
            val turnBefore = listeningSession.turnIndex
            backend.emitFinal(npcOwnLine)

            val afterEcho = gm.npcDialogueSession.value!!
            assertEquals("Self-echo must NOT advance conversation turn", turnBefore, afterEcho.turnIndex)
            assertFalse("Mic closes after echo rejection", afterEcho.isMicListening)
            assertEquals(1, gm.npcManager.voiceConversationCoordinator.state.echoRejectCount)

            // Layer #2: Replay NPC speech and verify natural 0.38 s post-speech echo guard + half-duplex
            gm.replayNpcDialogueVoice()
            assertTrue(gm.npcDialogueSession.value!!.isNpcSpeaking)
            assertFalse(gm.npcDialogueSession.value!!.isMicListening)

            var sawEchoGuardAfterNaturalSpeech = false
            var steps = 0
            while (steps < 250) {
                gm.stepSimulation(0.05f)
                steps++
                val s = gm.npcDialogueSession.value!!
                // Hard half-duplex invariant on EVERY SINGLE FRAME
                assertFalse(
                    "HALF-DUPLEX VIOLATION: isNpcSpeaking && isMicListening simultaneously true!",
                    s.isNpcSpeaking && s.isMicListening
                )
                if (s.conversationTurnState == NpcConversationTurnState.POST_SPEECH_ECHO_GUARD) {
                    sawEchoGuardAfterNaturalSpeech = true
                }
                if (sawEchoGuardAfterNaturalSpeech && s.conversationTurnState == NpcConversationTurnState.READY_FOR_PLAYER) {
                    break
                }
            }
            assertTrue(
                "Post-NPC-speech 0.38 s echo guard must trigger after NPC finishes speaking",
                sawEchoGuardAfterNaturalSpeech
            )
        } finally {
            gm.release()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun offlineSpokenResponseInterpreterMapsTopicsLandmarksOrdinalsCommandsAndPersonalities() {
        val sampleSession = NpcDialogueSession(
            npcId = 42,
            npcName = "Elena Vance",
            archetypeLabel = "Harbor Worker",
            occupation = "Harbor Engineer",
            homeDistrictName = "Harborfront",
            message = "Morning! Good to see someone walking around Harborfront today.",
            options = listOf(
                NpcDialogueOptionUi("opt_intro", "Introduce yourself", DialogueTopicCategory.INTRODUCTION),
                NpcDialogueOptionUi("opt_job", "What do you do here?", DialogueTopicCategory.OCCUPATION),
                NpcDialogueOptionUi("opt_dist", "Tell me about this area", DialogueTopicCategory.DISTRICT),
                NpcDialogueOptionUi("opt_dir", "Can you give me directions?", DialogueTopicCategory.DIRECTIONS),
                NpcDialogueOptionUi("opt_bye", "Take care", DialogueTopicCategory.CLOSING)
            )
        )
        val friendlyTraits = NpcPersonalityTraits(friendliness = 0.88f, confidence = 0.65f, patience = 0.85f, aggression = 0.10f)
        val impatientTraits = NpcPersonalityTraits(friendliness = 0.25f, confidence = 0.85f, patience = 0.12f, aggression = 0.78f)

        // 1. Dynamic occupation matching ("engineer")
        val jobRes = NpcSpokenResponseInterpreter.interpret(
            candidates = listOf("Are you an engineer around here"),
            session = sampleSession,
            npcPersonality = friendlyTraits
        )
        assertEquals(SpokenIntentAction.SELECT_OPTION, jobRes.action)
        assertEquals("opt_job", jobRes.matchedOption?.id)

        // 2. Dynamic district matching ("Harborfront")
        val distRes = NpcSpokenResponseInterpreter.interpret(
            candidates = listOf("Tell me about Harborfront"),
            session = sampleSession,
            npcPersonality = friendlyTraits
        )
        assertEquals(SpokenIntentAction.SELECT_OPTION, distRes.action)
        assertEquals("opt_dist", distRes.matchedOption?.id)

        // 3. Directions intent
        val dirRes = NpcSpokenResponseInterpreter.interpret(
            candidates = listOf("How do I get around here I'm lost"),
            session = sampleSession,
            npcPersonality = friendlyTraits
        )
        assertEquals(SpokenIntentAction.SELECT_OPTION, dirRes.action)
        assertEquals("opt_dir", dirRes.matchedOption?.id)

        // 4. Landmark-specific directions submenu (`opt_dir_lm_*`)
        val landmarkSession = sampleSession.copy(
            message = "Where are you trying to head?",
            options = listOf(
                NpcDialogueOptionUi("opt_dir_lm_0", "Central Plaza", DialogueTopicCategory.DIRECTIONS),
                NpcDialogueOptionUi("opt_dir_lm_1", "Lighthouse Point", DialogueTopicCategory.DIRECTIONS),
                NpcDialogueOptionUi("opt_dir_lm_2", "Grand Marina", DialogueTopicCategory.DIRECTIONS),
                NpcDialogueOptionUi("opt_back", "Never mind, something else", DialogueTopicCategory.FOLLOW_UP)
            )
        )
        val lmRes = NpcSpokenResponseInterpreter.interpret(
            candidates = listOf("Where is the Lighthouse Point"),
            session = landmarkSession,
            npcPersonality = friendlyTraits
        )
        assertEquals(SpokenIntentAction.SELECT_OPTION, lmRes.action)
        assertEquals("opt_dir_lm_1", lmRes.matchedOption?.id)

        // 5. Ordinal selection ("option two")
        val ordRes = NpcSpokenResponseInterpreter.interpret(
            candidates = listOf("option two"),
            session = sampleSession,
            npcPersonality = friendlyTraits
        )
        assertEquals(SpokenIntentAction.SELECT_OPTION, ordRes.action)
        assertEquals("opt_job", ordRes.matchedOption?.id)

        // 6. Voice commands: cancel, repeat, text mode, goodbye
        assertEquals(
            SpokenIntentAction.CANCEL_LISTENING,
            NpcSpokenResponseInterpreter.interpret(listOf("cancel"), sampleSession, friendlyTraits).action
        )
        assertEquals(
            SpokenIntentAction.REPLAY_NPC_LINE,
            NpcSpokenResponseInterpreter.interpret(listOf("say that again"), sampleSession, friendlyTraits).action
        )
        assertEquals(
            SpokenIntentAction.SWITCH_TO_TEXT,
            NpcSpokenResponseInterpreter.interpret(listOf("switch to text"), sampleSession, friendlyTraits).action
        )
        val byeRes = NpcSpokenResponseInterpreter.interpret(listOf("goodbye see you later"), sampleSession, friendlyTraits)
        assertEquals(SpokenIntentAction.SELECT_OPTION, byeRes.action)
        assertEquals("opt_bye", byeRes.matchedOption?.id)

        // 7. Personality-driven clarification prompt on unrecognized speech
        val friendlyUnrec = NpcSpokenResponseInterpreter.interpret(listOf("zzzz blargle flump"), sampleSession, friendlyTraits)
        val impatientUnrec = NpcSpokenResponseInterpreter.interpret(listOf("zzzz blargle flump"), sampleSession, impatientTraits)
        assertEquals(SpokenIntentAction.UNRECOGNIZED, friendlyUnrec.action)
        assertEquals(SpokenIntentAction.UNRECOGNIZED, impatientUnrec.action)
        assertTrue(friendlyUnrec.clarificationPrompt.isNotBlank())
        assertTrue(impatientUnrec.clarificationPrompt.isNotBlank())
        assertNotEquals(
            "Friendly and Impatient NPCs should give personality-distinct clarification prompts",
            friendlyUnrec.clarificationPrompt,
            impatientUnrec.clarificationPrompt
        )

        // 8. Warm vs Direct follow-up personality tie-breaking
        val followUpSession = sampleSession.copy(
            message = "That's the short version of what keeps us busy out here.",
            options = listOf(
                NpcDialogueOptionUi("opt_warm", "Appreciate you sharing that", DialogueTopicCategory.FOLLOW_UP),
                NpcDialogueOptionUi("opt_direct", "Got it, thanks", DialogueTopicCategory.FOLLOW_UP),
                NpcDialogueOptionUi("opt_bye", "I'll let you get back to it", DialogueTopicCategory.CLOSING)
            )
        )
        val warmRes = NpcSpokenResponseInterpreter.interpret(listOf("thanks really appreciate that"), followUpSession, friendlyTraits)
        assertEquals("opt_warm", warmRes.matchedOption?.id)
        val directRes = NpcSpokenResponseInterpreter.interpret(listOf("got it quick answer"), followUpSession, impatientTraits)
        assertEquals("opt_direct", directRes.matchedOption?.id)
    }

    @Test
    fun endToEndMultiTurnSpokenConversationWithBargeInCancellationAndSessionAutoTurn() {
        val backend = FakeOfflineSpeechBackend(permissionGranted = true, offlineAvailable = true)
        val (gm, tempDir, _) = createStartedGameWithNearbyNpc(backend)
        try {
            // Open via compact message icon
            assertTrue(gm.interactWithNearbyNpc())
            // Wait for opening speech + echo guard
            repeat(180) { gm.stepSimulation(0.05f) }

            // Turn 1: Start listening -> emit live RMS & partial transcript -> speak occupation query
            assertEquals(MicStartRequestResult.LISTENING_STARTED, gm.requestNpcVoiceListening())
            backend.emitRms(0.72f)
            backend.emitPartial("what do you")
            val midListen = gm.npcDialogueSession.value!!
            assertEquals(0.72f, midListen.micLevelRms, 0.01f)
            assertEquals("what do you", midListen.partialTranscript)

            // Enable session-scoped Auto-Turn now that mic is authorized
            gm.toggleNpcAutoTurnListening()
            assertTrue(gm.npcDialogueSession.value!!.autoTurnEnabled)

            // Final spoken transcript advances branching dialogue & records spoken words
            backend.emitFinal("what do you do for work around here")
            val afterTurn1 = gm.npcDialogueSession.value!!
            assertTrue("Conversation turn index must advance after spoken reply", afterTurn1.turnIndex >= 1)
            assertTrue("NPC must respond aloud in VOICE mode", afterTurn1.isNpcSpeaking)
            assertFalse("Mic must immediately stay closed while NPC responds", afterTurn1.isMicListening)
            assertTrue(
                "Session should capture player's actual spoken words",
                afterTurn1.lastPlayerChoiceLabel?.contains("what do you do for work", ignoreCase = true) == true ||
                    afterTurn1.lastSpokenTranscript.contains("what do you do for work", ignoreCase = true)
            )

            // Let NPC finish responding + 0.38 s echo guard -> Auto-Turn automatically opens mic for Turn 2!
            var autoOpened = false
            repeat(220) {
                gm.stepSimulation(0.05f)
                val s = gm.npcDialogueSession.value!!
                assertFalse("Half-duplex must hold during Auto-Turn handoff", s.isNpcSpeaking && s.isMicListening)
                if (s.isMicListening) {
                    autoOpened = true
                }
            }
            assertTrue("Session Auto-Turn should naturally reopen mic after NPC speech + echo guard", autoOpened)

            // Test explicit cancellation mid-listening
            gm.cancelNpcVoiceListening()
            assertFalse("Cancel must stop microphone immediately", gm.npcDialogueSession.value!!.isMicListening)
            assertFalse(backend.isCurrentlyListening)

            // Turn 2: Speak "goodbye" -> transitions to closing farewell turn and NEVER reopens mic
            assertEquals(MicStartRequestResult.LISTENING_STARTED, gm.requestNpcVoiceListening())
            backend.emitFinal("goodbye take care")
            val closing = gm.npcDialogueSession.value!!
            assertTrue("Spoken farewell must enter closing turn", closing.isClosing)
            assertFalse("Closing turn must not keep microphone open", closing.isMicListening)

            // Step past farewell speech: mic MUST NEVER reopen on a closing turn even with Auto-Turn
            repeat(180) {
                gm.stepSimulation(0.05f)
                val s = gm.npcDialogueSession.value
                if (s != null) {
                    assertFalse("Closing farewell turn must NEVER reopen microphone", s.isMicListening)
                }
            }
        } finally {
            gm.release()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun gracefulTextFallbackWhenPermissionDeniedOrOfflineRecognizerUnavailable() {
        // Case A: RECORD_AUDIO permission denied -> clean TEXT_FALLBACK, branching text options still work
        val deniedBackend = FakeOfflineSpeechBackend(permissionGranted = false, offlineAvailable = true)
        val (gmA, dirA, _) = createStartedGameWithNearbyNpc(deniedBackend)
        try {
            assertTrue(gmA.interactWithNearbyNpc())
            repeat(180) { gmA.stepSimulation(0.05f) }

            val req = gmA.requestNpcVoiceListening()
            assertEquals(MicStartRequestResult.NEEDS_PERMISSION, req)
            assertEquals(MicFallbackReason.PERMISSION_DENIED, gmA.npcDialogueSession.value!!.micFallbackReason)
            assertFalse(deniedBackend.isCurrentlyListening)

            val permRes = gmA.onNpcMicPermissionResult(granted = false)
            assertEquals(MicStartRequestResult.NEEDS_PERMISSION, permRes)
            assertEquals(NpcConversationTurnState.TEXT_FALLBACK, gmA.npcDialogueSession.value!!.conversationTurnState)
            assertEquals(MicFallbackReason.PERMISSION_DENIED, gmA.npcDialogueSession.value!!.micFallbackReason)

            // Text replies still work seamlessly without error
            val firstOpt = gmA.npcDialogueSession.value!!.options.first()
            gmA.selectNpcDialogueOption(firstOpt.id)
            assertTrue(gmA.npcDialogueSession.value!!.turnIndex >= 1)

            // One-tap switch to TEXT mode clears fallback cleanly
            gmA.setNpcConversationMode(NpcConversationMode.TEXT)
            assertEquals(NpcConversationMode.TEXT, gmA.npcDialogueSession.value!!.conversationMode)
        } finally {
            gmA.release()
            dirA.deleteRecursively()
        }

        // Case B: Offline speech recognizer unavailable on device -> clean TEXT_FALLBACK
        val unavailableBackend = FakeOfflineSpeechBackend(
            permissionGranted = true,
            offlineAvailable = false,
            capability = OfflineSpeechCapability.UNAVAILABLE
        )
        val (gmB, dirB, _) = createStartedGameWithNearbyNpc(unavailableBackend)
        try {
            assertTrue(gmB.interactWithNearbyNpc())
            repeat(180) { gmB.stepSimulation(0.05f) }
            val req = gmB.requestNpcVoiceListening()
            assertEquals(MicStartRequestResult.OFFLINE_UNAVAILABLE, req)
            val s = gmB.npcDialogueSession.value!!
            assertEquals(NpcConversationTurnState.TEXT_FALLBACK, s.conversationTurnState)
            assertEquals(MicFallbackReason.OFFLINE_RECOGNIZER_UNAVAILABLE, s.micFallbackReason)
            assertFalse(s.offlineSpeechAvailable)
            assertFalse(unavailableBackend.isCurrentlyListening)
        } finally {
            gmB.release()
            dirB.deleteRecursively()
        }

        // Case C: Runtime offline pack missing error during listening -> immediate graceful fallback
        val flakyBackend = FakeOfflineSpeechBackend(permissionGranted = true, offlineAvailable = true)
        val (gmC, dirC, _) = createStartedGameWithNearbyNpc(flakyBackend)
        try {
            assertTrue(gmC.interactWithNearbyNpc())
            repeat(180) { gmC.stepSimulation(0.05f) }
            assertEquals(MicStartRequestResult.LISTENING_STARTED, gmC.requestNpcVoiceListening())
            flakyBackend.emitError(SpeechRecognitionErrorKind.OFFLINE_UNAVAILABLE, "Offline language pack missing")
            val s = gmC.npcDialogueSession.value!!
            assertFalse(s.isMicListening)
            assertEquals(NpcConversationTurnState.TEXT_FALLBACK, s.conversationTurnState)
            assertEquals(MicFallbackReason.OFFLINE_RECOGNIZER_UNAVAILABLE, s.micFallbackReason)
        } finally {
            gmC.release()
            dirC.deleteRecursively()
        }
    }

    @Test
    fun manifestPermissionsUiContractsBuildRevision25AndFullPreservation() {
        // 1. Build revision >= 25 / 3.3.x
        assertTrue("VERSION_CODE must be >= 25", BuildConfig.VERSION_CODE >= 25)
        assertTrue("VERSION_NAME must stay on 3.3.x line", BuildConfig.VERSION_NAME.startsWith("3.3."))
        assertTrue("BUILD_REVISION must stay on PHASE-3.3.x line", BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3."))

        // 2. AndroidManifest.xml: RECORD_AUDIO + optional mic + RecognitionService + TTS_SERVICE + ZERO INTERNET
        val manifest = resolveRootFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse("App must remain 100% offline with ZERO INTERNET permission", manifest.contains("android.permission.INTERNET"))
        assertTrue("Manifest must declare RECORD_AUDIO", manifest.contains("android.permission.RECORD_AUDIO"))
        assertTrue(
            "Microphone hardware must be optional (required=false)",
            manifest.contains("android.hardware.microphone") && manifest.contains("android:required=\"false\"")
        )
        assertTrue("Manifest must query RecognitionService", manifest.contains("android.speech.RecognitionService"))
        assertTrue("Manifest must preserve TTS_SERVICE query", manifest.contains("android.intent.action.TTS_SERVICE"))

        // 3. UI contracts: compact message icon preserved, mic controls & permission launcher wired
        val hud = resolveRootFile("app/src/main/java/com/example/game/ui/HudOverlay.kt").readText()
        assertTrue("Compact npc_interact_button must be preserved", hud.contains("testTag(\"npc_interact_button\")"))
        assertTrue("HudOverlay must wire mic callbacks into dialogue card", hud.contains("onRequestNpcMicListening"))

        val dialogueOverlay = resolveRootFile("app/src/main/java/com/example/game/ui/NpcDialogueOverlay.kt").readText()
        assertTrue("NpcDialogueOverlay must render NpcVoiceMicControlBar", dialogueOverlay.contains("NpcVoiceMicControlBar"))

        val micControls = resolveRootFile("app/src/main/java/com/example/game/ui/NpcVoiceMicControls.kt").readText()
        assertTrue("Mic button must have >= 48dp accessible touch target", micControls.contains("heightIn(min = 48.dp)"))
        assertTrue("Mic controls must expose npc_dialogue_mic_button", micControls.contains("npc_dialogue_mic_button"))
        assertTrue("Mic controls must expose npc_dialogue_mic_cancel_button", micControls.contains("npc_dialogue_mic_cancel_button"))
        assertTrue("Mic controls must expose graceful fallback button", micControls.contains("npc_dialogue_fallback_text_button"))
        assertTrue("Mic controls must expose Auto-Turn toggle", micControls.contains("npc_dialogue_autoturn_button"))

        val mainActivity = resolveRootFile("app/src/main/java/com/example/MainActivity.kt").readText()
        assertTrue(
            "MainActivity must use runtime RequestPermission launcher for RECORD_AUDIO",
            mainActivity.contains("ActivityResultContracts.RequestPermission()") &&
                mainActivity.contains("Manifest.permission.RECORD_AUDIO")
        )

        // 4. All 12 portable cross-platform JSON specs preserved
        val requiredSpecs = listOf(
            "app/src/main/assets/specs/vehicle_collision_specs.json",
            "app/src/main/assets/specs/motorcycle_physics_spec.json",
            "app/src/main/assets/specs/vehicle_impact_specs.json",
            "app/src/main/assets/specs/pedestrian_collision_specs.json",
            "app/src/main/assets/specs/vehicle_health_recovery_specs.json",
            "app/src/main/assets/specs/character_footstep_audio_specs.json",
            "app/src/main/assets/specs/performance_stability_specs.json",
            "app/src/main/assets/specs/npc_voice_dialogue_specs.json",
            "app/src/main/assets/specs/vehicle_stability_specs.json",
            "app/src/main/assets/specs/environment_collision_specs.json",
            "app/src/main/assets/specs/hud_layout_specs.json",
            "app/src/main/assets/specs/npc_voice_conversation_specs.json"
        )
        for (path in requiredSpecs) {
            assertTrue("Portable spec must exist: $path", resolveRootFile(path).exists())
        }

        // 5. Save & NPC memory persistence round-trip preserved alongside microphone conversation
        val backend = FakeOfflineSpeechBackend(permissionGranted = true, offlineAvailable = true)
        val (gm, tempDir, _) = createStartedGameWithNearbyNpc(backend)
        try {
            assertTrue(gm.interactWithNearbyNpc())
            val talkedIdentityId = gm.npcDialogueSession.value!!.identityId
            repeat(180) { gm.stepSimulation(0.05f) }
            assertEquals(MicStartRequestResult.LISTENING_STARTED, gm.requestNpcVoiceListening())
            backend.emitFinal("hello nice to meet you")
            assertNotNull("NPC memory must record spoken conversation", gm.npcManager.memoryManager.getRecord(talkedIdentityId))
            assertTrue("Local save must succeed cleanly", gm.saveCurrentGame())
            assertTrue("Local save must load cleanly", gm.continueGame())
        } finally {
            gm.release()
            tempDir.deleteRecursively()
        }
    }
}
