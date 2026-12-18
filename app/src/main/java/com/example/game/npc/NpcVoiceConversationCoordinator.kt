package com.example.game.npc

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Result of a user-initiated request to activate the microphone inside an active NPC conversation.
 */
enum class MicStartRequestResult {
    LISTENING_STARTED,
    INTERRUPTED_WAITING_ECHO_GUARD,
    WAITING_ECHO_GUARD,
    NEEDS_PERMISSION,
    OFFLINE_UNAVAILABLE,
    NOT_AUTHORIZED_CONTEXT
}

/**
 * Phase 3.3.5-B Turn-Taking, Echo-Prevention & Microphone Authorization Coordinator.
 *
 * Strictly enforces:
 * 1. All 7 microphone authorization gates ([NpcVoiceConversationSpec.canActivateMicrophone]).
 * 2. Hard half-duplex mutex (`isNpcSpeaking` and `isMicListening` are NEVER true simultaneously).
 * 3. Acoustic echo-tail guard after natural NPC speech (`0.38 s`) and barge-in interruption (`0.22 s`).
 * 4. Self-echo transcript rejection + offline intent interpretation via [NpcSpokenResponseInterpreter].
 * 5. Graceful fallback to text controls whenever permission is denied or offline STT is unavailable.
 */
class NpcVoiceConversationCoordinator(
    appContext: Context? = null,
    enableAudioHardware: Boolean = true,
    customSpeechBackend: NpcSpeechRecognitionBackend? = null
) {
    private val lock = Any()
    private val released = AtomicBoolean(false)

    private val speechBackend: NpcSpeechRecognitionBackend? = when {
        customSpeechBackend != null -> customSpeechBackend
        appContext != null && enableAudioHardware -> AndroidOfflineSpeechRecognizerBackend(appContext)
        else -> null
    }

    private var wasNpcSpeaking: Boolean = false
    private var echoGuardRemainingSec: Float = 0f
    private var listeningElapsedSec: Float = 0f
    private var clarificationElapsedSec: Float = 0f
    private var pendingListenAfterEchoGuard: Boolean = false
    private var paused: Boolean = false

    private var activeSessionSupplier: (() -> NpcDialogueSession?)? = null
    private var activeNpcPersonalitySupplier: ((Int) -> NpcPersonalityTraits?)? = null
    private var activeDistrictSupplier: ((Int) -> String)? = null
    private var onInterruptNpcSpeech: (() -> Unit)? = null
    private var onSpokenActionResolved: ((SpokenInterpretationResult) -> Unit)? = null
    private var onStateChanged: (() -> Unit)? = null

    @Volatile
    var state: NpcVoiceConversationState = initialState()
        private set

    private fun initialState(): NpcVoiceConversationState {
        val backend = speechBackend
        val offlineAvail = backend?.isOfflineAvailable == true
        val hasPerm = backend?.hasMicrophonePermission() == true
        return NpcVoiceConversationState(
            turnState = NpcConversationTurnState.IDLE,
            isMicListening = false,
            isMicAuthorizedForSession = false,
            hasMicPermission = hasPerm,
            offlineSpeechAvailable = offlineAvail,
            speechBackendLabel = backend?.backendDisplayLabel ?: "Text Fallback",
            autoTurnEnabled = NpcVoiceConversationSpec.AUTO_TURN_DEFAULT_ENABLED,
            fallbackReason = if (backend == null) MicFallbackReason.HARDWARE_DISABLED else MicFallbackReason.NONE
        )
    }

    fun bindCallbacks(
        sessionSupplier: () -> NpcDialogueSession?,
        personalitySupplier: (Int) -> NpcPersonalityTraits?,
        districtSupplier: (Int) -> String,
        interruptNpcSpeech: () -> Unit,
        spokenActionResolved: (SpokenInterpretationResult) -> Unit,
        stateChanged: (() -> Unit)? = null
    ) {
        synchronized(lock) {
            activeSessionSupplier = sessionSupplier
            activeNpcPersonalitySupplier = personalitySupplier
            activeDistrictSupplier = districtSupplier
            onInterruptNpcSpeech = interruptNpcSpeech
            onSpokenActionResolved = spokenActionResolved
            onStateChanged = stateChanged
        }
    }

    fun refreshCapabilityAndPermission(): NpcVoiceConversationState {
        val backend = speechBackend
        val offlineAvail = backend?.isOfflineAvailable == true
        val hasPerm = backend?.hasMicrophonePermission() == true
        synchronized(lock) {
            state = state.copy(
                hasMicPermission = hasPerm,
                offlineSpeechAvailable = offlineAvail,
                speechBackendLabel = backend?.backendDisplayLabel ?: "Text Fallback"
            )
            return state
        }
    }

    /**
     * Called whenever a new NPC conversation opens via the compact message icon.
     * Never auto-activates the microphone on conversation open; resets session authorization.
     */
    fun onConversationOpened(mode: NpcConversationMode, npcStartedSpeaking: Boolean) {
        cancelBackendOnly()
        val backend = speechBackend
        val offlineAvail = backend?.isOfflineAvailable == true
        val hasPerm = backend?.hasMicrophonePermission() == true
        synchronized(lock) {
            wasNpcSpeaking = npcStartedSpeaking
            echoGuardRemainingSec = 0f
            listeningElapsedSec = 0f
            clarificationElapsedSec = 0f
            pendingListenAfterEchoGuard = false

            val nextTurnState = when {
                mode == NpcConversationMode.TEXT -> NpcConversationTurnState.IDLE
                npcStartedSpeaking -> NpcConversationTurnState.NPC_SPEAKING
                !offlineAvail -> NpcConversationTurnState.TEXT_FALLBACK
                else -> NpcConversationTurnState.READY_FOR_PLAYER
            }
            val nextFallback = when {
                mode == NpcConversationMode.TEXT -> MicFallbackReason.NONE
                backend == null -> MicFallbackReason.HARDWARE_DISABLED
                !offlineAvail -> MicFallbackReason.OFFLINE_RECOGNIZER_UNAVAILABLE
                else -> MicFallbackReason.NONE
            }
            state = state.copy(
                turnState = nextTurnState,
                isMicListening = false,
                isMicAuthorizedForSession = false,
                hasMicPermission = hasPerm,
                offlineSpeechAvailable = offlineAvail,
                speechBackendLabel = backend?.backendDisplayLabel ?: "Text Fallback",
                autoTurnEnabled = false,
                micLevelRms = 0f,
                echoGuardRemainingSec = 0f,
                partialTranscript = "",
                clarificationPrompt = "",
                fallbackReason = nextFallback
            )
        }
    }

    /**
     * Barrier #1: Must be called BEFORE any NPC speech playback begins.
     * Cancels microphone capture immediately so NPC voice never feeds into speech recognition.
     */
    fun onNpcSpeechStarting() {
        cancelBackendOnly()
        synchronized(lock) {
            wasNpcSpeaking = true
            echoGuardRemainingSec = 0f
            listeningElapsedSec = 0f
            pendingListenAfterEchoGuard = false
            state = state.copy(
                turnState = NpcConversationTurnState.NPC_SPEAKING,
                isMicListening = false,
                micLevelRms = 0f,
                echoGuardRemainingSec = 0f,
                partialTranscript = "",
                clarificationPrompt = ""
            )
        }
    }

    /**
     * Explicit user request to speak (tap Mic / Interrupt & Speak) inside an active Voice conversation.
     * Enforces permission, offline availability, 7-gate authorization, and safe barge-in echo guard.
     */
    fun requestStartListening(
        isPlayingScreen: Boolean,
        isPlayerInVehicle: Boolean,
        session: NpcDialogueSession?,
        mode: NpcConversationMode,
        isNpcSpeaking: Boolean
    ): MicStartRequestResult {
        if (released.get() || paused || !isPlayingScreen || isPlayerInVehicle ||
            session == null || session.isClosing || mode != NpcConversationMode.VOICE
        ) {
            return MicStartRequestResult.NOT_AUTHORIZED_CONTEXT
        }

        val backend = speechBackend
        if (backend == null) {
            synchronized(lock) {
                state = state.copy(
                    turnState = NpcConversationTurnState.TEXT_FALLBACK,
                    isMicListening = false,
                    offlineSpeechAvailable = false,
                    fallbackReason = MicFallbackReason.HARDWARE_DISABLED
                )
            }
            return MicStartRequestResult.OFFLINE_UNAVAILABLE
        }

        val hasPerm = backend.hasMicrophonePermission()
        if (!hasPerm) {
            synchronized(lock) {
                state = state.copy(
                    hasMicPermission = false,
                    isMicListening = false,
                    isMicAuthorizedForSession = false,
                    turnState = NpcConversationTurnState.TEXT_FALLBACK,
                    fallbackReason = MicFallbackReason.PERMISSION_DENIED
                )
            }
            return MicStartRequestResult.NEEDS_PERMISSION
        }

        val offlineAvail = backend.isOfflineAvailable
        if (!offlineAvail) {
            synchronized(lock) {
                state = state.copy(
                    hasMicPermission = true,
                    offlineSpeechAvailable = false,
                    isMicListening = false,
                    turnState = NpcConversationTurnState.TEXT_FALLBACK,
                    speechBackendLabel = backend.backendDisplayLabel,
                    fallbackReason = MicFallbackReason.OFFLINE_RECOGNIZER_UNAVAILABLE
                )
            }
            return MicStartRequestResult.OFFLINE_UNAVAILABLE
        }

        // User explicitly authorized microphone input for this active conversation
        val shouldInterruptNpc: Boolean
        val waitGuard: Boolean
        synchronized(lock) {
            state = state.copy(
                hasMicPermission = true,
                offlineSpeechAvailable = true,
                isMicAuthorizedForSession = true,
                speechBackendLabel = backend.backendDisplayLabel,
                clarificationPrompt = "",
                fallbackReason = MicFallbackReason.NONE
            )

            if (isNpcSpeaking) {
                // Barge-in interruption: stop NPC speech first, then wait hardware audio-flush echo guard
                shouldInterruptNpc = true
                waitGuard = true
                wasNpcSpeaking = false
                echoGuardRemainingSec = NpcVoiceConversationSpec.BARGE_IN_INTERRUPT_ECHO_GUARD_SEC
                pendingListenAfterEchoGuard = true
                state = state.copy(
                    turnState = NpcConversationTurnState.POST_SPEECH_ECHO_GUARD,
                    isMicListening = false,
                    echoGuardRemainingSec = echoGuardRemainingSec
                )
            } else if (echoGuardRemainingSec > 0f) {
                shouldInterruptNpc = false
                waitGuard = true
                pendingListenAfterEchoGuard = true
                state = state.copy(
                    turnState = NpcConversationTurnState.POST_SPEECH_ECHO_GUARD,
                    isMicListening = false,
                    echoGuardRemainingSec = echoGuardRemainingSec
                )
            } else {
                shouldInterruptNpc = false
                waitGuard = false
            }
        }

        if (shouldInterruptNpc) {
            onInterruptNpcSpeech?.invoke()
            return MicStartRequestResult.INTERRUPTED_WAITING_ECHO_GUARD
        }
        if (waitGuard) {
            return MicStartRequestResult.WAITING_ECHO_GUARD
        }

        return if (startBackendListeningLocked()) {
            MicStartRequestResult.LISTENING_STARTED
        } else {
            MicStartRequestResult.OFFLINE_UNAVAILABLE
        }
    }

    /**
     * Handles the runtime OS `RECORD_AUDIO` permission response gracefully.
     */
    fun onMicrophonePermissionResult(
        granted: Boolean,
        isPlayingScreen: Boolean,
        isPlayerInVehicle: Boolean,
        session: NpcDialogueSession?,
        mode: NpcConversationMode,
        isNpcSpeaking: Boolean
    ): MicStartRequestResult {
        if (!granted) {
            cancelBackendOnly()
            synchronized(lock) {
                pendingListenAfterEchoGuard = false
                state = state.copy(
                    hasMicPermission = false,
                    isMicListening = false,
                    isMicAuthorizedForSession = false,
                    autoTurnEnabled = false,
                    turnState = if (session != null && mode == NpcConversationMode.VOICE) {
                        NpcConversationTurnState.TEXT_FALLBACK
                    } else {
                        NpcConversationTurnState.IDLE
                    },
                    fallbackReason = MicFallbackReason.PERMISSION_DENIED
                )
            }
            return MicStartRequestResult.NEEDS_PERMISSION
        }
        synchronized(lock) {
            state = state.copy(
                hasMicPermission = true,
                fallbackReason = MicFallbackReason.NONE
            )
        }
        return requestStartListening(
            isPlayingScreen = isPlayingScreen,
            isPlayerInVehicle = isPlayerInVehicle,
            session = session,
            mode = mode,
            isNpcSpeaking = isNpcSpeaking
        )
    }

    /**
     * Toggles optional hands-free automatic turn listening inside an already authorized conversation.
     */
    fun setAutoTurnEnabled(enabled: Boolean): Boolean {
        synchronized(lock) {
            val allowed = enabled &&
                state.isMicAuthorizedForSession &&
                state.hasMicPermission &&
                state.offlineSpeechAvailable
            state = state.copy(autoTurnEnabled = allowed)
            return allowed
        }
    }

    /**
     * Cancels active microphone listening cleanly (e.g., player tapped Cancel or said "cancel").
     */
    fun cancelListening(isNpcSpeaking: Boolean = false) {
        cancelBackendOnly()
        synchronized(lock) {
            pendingListenAfterEchoGuard = false
            listeningElapsedSec = 0f
            val nextTurn = when {
                isNpcSpeaking -> NpcConversationTurnState.NPC_SPEAKING
                !state.offlineSpeechAvailable || !state.hasMicPermission -> NpcConversationTurnState.TEXT_FALLBACK
                else -> NpcConversationTurnState.READY_FOR_PLAYER
            }
            state = state.copy(
                turnState = nextTurn,
                isMicListening = false,
                micLevelRms = 0f,
                partialTranscript = ""
            )
        }
    }

    /**
     * Immediately cancels microphone listening and revokes conversation authorization.
     * Called on conversation close, mode switch to TEXT, vehicle entry, walk-away, pause,
     * screen change, backgrounding, or release.
     */
    fun revokeAuthorizationAndStop() {
        cancelBackendOnly()
        synchronized(lock) {
            wasNpcSpeaking = false
            echoGuardRemainingSec = 0f
            listeningElapsedSec = 0f
            clarificationElapsedSec = 0f
            pendingListenAfterEchoGuard = false
            state = state.copy(
                turnState = NpcConversationTurnState.IDLE,
                isMicListening = false,
                isMicAuthorizedForSession = false,
                autoTurnEnabled = false,
                micLevelRms = 0f,
                echoGuardRemainingSec = 0f,
                partialTranscript = "",
                clarificationPrompt = "",
                fallbackReason = if (speechBackend == null) MicFallbackReason.HARDWARE_DISABLED else MicFallbackReason.NONE
            )
        }
    }

    /**
     * Advances echo-guard timers, natural turn transitions, listening timeouts, and continuous
     * 7-gate microphone authorization enforcement on every simulation step.
     */
    fun step(
        dt: Float,
        isPlayingScreen: Boolean,
        isPlayerInVehicle: Boolean,
        session: NpcDialogueSession?,
        mode: NpcConversationMode,
        isNpcSpeaking: Boolean
    ) {
        val safeDt = dt.coerceIn(0f, 0.1f)
        if (released.get()) return

        // Enforce immediate revocation whenever conversation ends, switches to TEXT, or leaves gameplay
        if (paused || !isPlayingScreen || isPlayerInVehicle || session == null || mode != NpcConversationMode.VOICE) {
            if (state.isMicListening || state.isMicAuthorizedForSession || state.turnState != NpcConversationTurnState.IDLE) {
                revokeAuthorizationAndStop()
            }
            return
        }

        // Closing farewell turn: never keep or reopen microphone
        if (session.isClosing) {
            if (state.isMicListening || pendingListenAfterEchoGuard) {
                cancelBackendOnly()
            }
            synchronized(lock) {
                pendingListenAfterEchoGuard = false
                listeningElapsedSec = 0f
                wasNpcSpeaking = isNpcSpeaking
                state = state.copy(
                    turnState = if (isNpcSpeaking) NpcConversationTurnState.NPC_SPEAKING else NpcConversationTurnState.IDLE,
                    isMicListening = false,
                    micLevelRms = 0f,
                    partialTranscript = ""
                )
            }
            return
        }

        // Barrier #1: Hard half-duplex mutex — if NPC is speaking, mic MUST stay strictly off
        if (isNpcSpeaking) {
            if (state.isMicListening) {
                cancelBackendOnly()
            }
            synchronized(lock) {
                wasNpcSpeaking = true
                echoGuardRemainingSec = 0f
                listeningElapsedSec = 0f
                if (state.isMicListening || state.turnState != NpcConversationTurnState.NPC_SPEAKING) {
                    state = state.copy(
                        turnState = NpcConversationTurnState.NPC_SPEAKING,
                        isMicListening = false,
                        micLevelRms = 0f,
                        echoGuardRemainingSec = 0f,
                        partialTranscript = ""
                    )
                }
            }
            return
        }

        var shouldAutoStartMic = false
        var shouldTimeoutCancel = false

        synchronized(lock) {
            // Barrier #2: Detect natural NPC speech completion -> arm post-speech acoustic echo-tail guard
            if (wasNpcSpeaking) {
                wasNpcSpeaking = false
                echoGuardRemainingSec = maxOf(
                    echoGuardRemainingSec,
                    NpcVoiceConversationSpec.POST_NPC_SPEECH_ECHO_GUARD_SEC
                )
                if (state.autoTurnEnabled && state.isMicAuthorizedForSession) {
                    pendingListenAfterEchoGuard = true
                }
                state = state.copy(
                    turnState = NpcConversationTurnState.POST_SPEECH_ECHO_GUARD,
                    echoGuardRemainingSec = echoGuardRemainingSec
                )
            }

            if (echoGuardRemainingSec > 0f) {
                echoGuardRemainingSec = (echoGuardRemainingSec - safeDt).coerceAtLeast(0f)
                if (echoGuardRemainingSec > 0f) {
                    state = state.copy(
                        turnState = NpcConversationTurnState.POST_SPEECH_ECHO_GUARD,
                        echoGuardRemainingSec = echoGuardRemainingSec
                    )
                    return
                }
                // Echo guard just cleared!
                val canAutoStart = pendingListenAfterEchoGuard && NpcVoiceConversationSpec.canActivateMicrophone(
                    isPlayingScreen = isPlayingScreen,
                    isPlayerInVehicle = isPlayerInVehicle,
                    hasActiveNonClosingSession = !session.isClosing,
                    conversationMode = mode,
                    hasMicPermission = state.hasMicPermission,
                    isConversationMicAuthorized = state.isMicAuthorizedForSession,
                    isNpcSpeaking = false,
                    echoGuardRemainingSec = 0f,
                    isPaused = paused,
                    offlineSpeechAvailable = state.offlineSpeechAvailable
                )
                pendingListenAfterEchoGuard = false
                if (canAutoStart) {
                    shouldAutoStartMic = true
                } else {
                    state = state.copy(
                        turnState = if (!state.offlineSpeechAvailable) {
                            NpcConversationTurnState.TEXT_FALLBACK
                        } else {
                            NpcConversationTurnState.READY_FOR_PLAYER
                        },
                        echoGuardRemainingSec = 0f
                    )
                }
            }

            if (state.isMicListening) {
                listeningElapsedSec += safeDt
                if (listeningElapsedSec >= NpcVoiceConversationSpec.MAX_LISTEN_WINDOW_SEC) {
                    shouldTimeoutCancel = true
                }
            } else if (state.turnState == NpcConversationTurnState.CLARIFICATION_NEEDED) {
                clarificationElapsedSec += safeDt
                if (clarificationElapsedSec >= NpcVoiceConversationSpec.CLARIFICATION_RESET_SEC) {
                    clarificationElapsedSec = 0f
                    state = state.copy(
                        turnState = NpcConversationTurnState.READY_FOR_PLAYER,
                        clarificationPrompt = ""
                    )
                }
            }
        }

        if (shouldTimeoutCancel) {
            handleRecognitionError(
                SpeechRecognitionErrorKind.NO_MATCH_OR_TIMEOUT,
                "Listening window timed out"
            )
        } else if (shouldAutoStartMic) {
            startBackendListeningLocked()
        }
    }

    /**
     * Submits recognized transcript candidates directly through the offline interpreter
     * (used by [NpcSpeechRecognitionListener.onFinalTranscripts] and deterministic JVM tests).
     */
    fun processFinalTranscripts(candidates: List<String>): SpokenInterpretationResult? {
        val session: NpcDialogueSession
        val personality: NpcPersonalityTraits?
        val districtName: String
        val callback: ((SpokenInterpretationResult) -> Unit)?

        synchronized(lock) {
            val active = activeSessionSupplier?.invoke()
            if (active == null || paused || released.get()) {
                state = state.copy(isMicListening = false, micLevelRms = 0f, partialTranscript = "")
                return null
            }
            // Barrier #1 double check: reject if NPC somehow started speaking while callback was in flight
            if (wasNpcSpeaking || active.isNpcSpeaking) {
                state = state.copy(isMicListening = false, micLevelRms = 0f, partialTranscript = "")
                return null
            }
            session = active
            personality = activeNpcPersonalitySupplier?.invoke(active.npcId)
            districtName = activeDistrictSupplier?.invoke(active.npcId) ?: active.homeDistrictName
            callback = onSpokenActionResolved
        }

        val result = NpcSpokenResponseInterpreter.interpret(
            candidates = candidates,
            session = session,
            npcPersonality = personality,
            currentDistrictName = districtName
        )

        synchronized(lock) {
            listeningElapsedSec = 0f
            when (result.action) {
                SpokenIntentAction.ECHO_REJECTED -> {
                    state = state.copy(
                        turnState = NpcConversationTurnState.READY_FOR_PLAYER,
                        isMicListening = false,
                        micLevelRms = 0f,
                        partialTranscript = "",
                        echoRejectCount = state.echoRejectCount + 1
                    )
                }
                SpokenIntentAction.CANCEL_LISTENING -> {
                    pendingListenAfterEchoGuard = false
                    state = state.copy(
                        turnState = NpcConversationTurnState.READY_FOR_PLAYER,
                        isMicListening = false,
                        micLevelRms = 0f,
                        partialTranscript = "",
                        lastRecognizedTranscript = result.transcript,
                        clarificationPrompt = ""
                    )
                }
                SpokenIntentAction.UNRECOGNIZED -> {
                    clarificationElapsedSec = 0f
                    state = state.copy(
                        turnState = NpcConversationTurnState.CLARIFICATION_NEEDED,
                        isMicListening = false,
                        micLevelRms = 0f,
                        partialTranscript = "",
                        lastRecognizedTranscript = result.transcript,
                        clarificationPrompt = result.clarificationPrompt
                    )
                }
                SpokenIntentAction.SELECT_OPTION,
                SpokenIntentAction.REPLAY_NPC_LINE,
                SpokenIntentAction.SWITCH_TO_TEXT,
                SpokenIntentAction.END_CONVERSATION -> {
                    state = state.copy(
                        turnState = NpcConversationTurnState.READY_FOR_PLAYER,
                        isMicListening = false,
                        micLevelRms = 0f,
                        partialTranscript = "",
                        lastRecognizedTranscript = result.transcript,
                        lastMatchedOptionLabel = result.matchedOption?.label.orEmpty(),
                        clarificationPrompt = "",
                        spokenTurnsCompleted = if (result.action == SpokenIntentAction.SELECT_OPTION) {
                            state.spokenTurnsCompleted + 1
                        } else {
                            state.spokenTurnsCompleted
                        }
                    )
                }
            }
        }

        callback?.invoke(result)
        return result
    }

    fun onPause() {
        paused = true
        revokeAuthorizationAndStop()
    }

    fun onResume() {
        if (!released.get()) {
            paused = false
            refreshCapabilityAndPermission()
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        revokeAuthorizationAndStop()
        runCatching { speechBackend?.release() }
    }

    private fun startBackendListeningLocked(): Boolean {
        val backend = speechBackend ?: return false
        val listener = object : NpcSpeechRecognitionListener {
            override fun onReadyForSpeech() {
                synchronized(lock) {
                    if (state.isMicListening) {
                        state = state.copy(turnState = NpcConversationTurnState.LISTENING)
                    }
                }
            }

            override fun onRmsChanged(normalizedLevel: Float) {
                var changed = false
                synchronized(lock) {
                    if (state.isMicListening) {
                        state = state.copy(micLevelRms = normalizedLevel.coerceIn(0f, 1f))
                        changed = true
                    }
                }
                if (changed) onStateChanged?.invoke()
            }

            override fun onPartialTranscript(partial: String) {
                var changed = false
                synchronized(lock) {
                    if (state.isMicListening) {
                        state = state.copy(partialTranscript = partial)
                        changed = true
                    }
                }
                if (changed) onStateChanged?.invoke()
            }

            override fun onFinalTranscripts(candidates: List<String>) {
                processFinalTranscripts(candidates)
            }

            override fun onError(kind: SpeechRecognitionErrorKind, detailMessage: String) {
                handleRecognitionError(kind, detailMessage)
            }
        }

        synchronized(lock) {
            listeningElapsedSec = 0f
            clarificationElapsedSec = 0f
            state = state.copy(
                turnState = NpcConversationTurnState.LISTENING,
                isMicListening = true,
                micLevelRms = 0.08f,
                echoGuardRemainingSec = 0f,
                partialTranscript = "",
                clarificationPrompt = "",
                fallbackReason = MicFallbackReason.NONE
            )
        }

        val started = backend.startListening(listener)
        if (!started) {
            handleRecognitionError(
                SpeechRecognitionErrorKind.OFFLINE_UNAVAILABLE,
                "Offline speech recognition could not start"
            )
        }
        return started
    }

    private fun handleRecognitionError(kind: SpeechRecognitionErrorKind, detailMessage: String) {
        cancelBackendOnly()
        val session = synchronized(lock) { activeSessionSupplier?.invoke() }
        val personality = session?.let { synchronized(lock) { activeNpcPersonalitySupplier?.invoke(it.npcId) } }
        val tone = personality?.interactionTone() ?: NpcInteractionTone.COMPOSED
        val hasDirections = session?.options?.any { it.category == DialogueTopicCategory.DIRECTIONS } == true

        synchronized(lock) {
            listeningElapsedSec = 0f
            pendingListenAfterEchoGuard = false
            when (kind) {
                SpeechRecognitionErrorKind.PERMISSION_DENIED -> {
                    state = state.copy(
                        turnState = NpcConversationTurnState.TEXT_FALLBACK,
                        isMicListening = false,
                        hasMicPermission = false,
                        isMicAuthorizedForSession = false,
                        autoTurnEnabled = false,
                        micLevelRms = 0f,
                        partialTranscript = "",
                        fallbackReason = MicFallbackReason.PERMISSION_DENIED
                    )
                }
                SpeechRecognitionErrorKind.OFFLINE_UNAVAILABLE -> {
                    state = state.copy(
                        turnState = NpcConversationTurnState.TEXT_FALLBACK,
                        isMicListening = false,
                        offlineSpeechAvailable = false,
                        autoTurnEnabled = false,
                        micLevelRms = 0f,
                        partialTranscript = "",
                        speechBackendLabel = "Text Fallback",
                        fallbackReason = MicFallbackReason.OFFLINE_RECOGNIZER_UNAVAILABLE
                    )
                }
                SpeechRecognitionErrorKind.NO_MATCH_OR_TIMEOUT -> {
                    clarificationElapsedSec = 0f
                    state = state.copy(
                        turnState = NpcConversationTurnState.CLARIFICATION_NEEDED,
                        isMicListening = false,
                        micLevelRms = 0f,
                        partialTranscript = "",
                        clarificationPrompt = NpcVoiceConversationSpec.clarificationPromptFor(tone, hasDirections),
                        fallbackReason = MicFallbackReason.NONE
                    )
                }
                SpeechRecognitionErrorKind.TRANSIENT_ERROR -> {
                    state = state.copy(
                        turnState = NpcConversationTurnState.TEXT_FALLBACK,
                        isMicListening = false,
                        micLevelRms = 0f,
                        partialTranscript = "",
                        clarificationPrompt = detailMessage,
                        fallbackReason = MicFallbackReason.RECOGNIZER_ERROR
                    )
                }
            }
        }
        onStateChanged?.invoke()
    }

    private fun cancelBackendOnly() {
        runCatching { speechBackend?.cancelListening() }
    }
}
