package com.example.game.npc

/**
 * Authoritative turn-taking state for Phase 3.3.5-B offline microphone NPC conversations.
 * Guarantees strict half-duplex separation between NPC spoken playback and microphone listening.
 */
enum class NpcConversationTurnState(val displayLabel: String) {
    IDLE("Idle"),
    NPC_SPEAKING("NPC Speaking"),
    POST_SPEECH_ECHO_GUARD("Ready..."),
    READY_FOR_PLAYER("Your Turn"),
    LISTENING("Listening..."),
    CLARIFICATION_NEEDED("Didn't Catch That"),
    TEXT_FALLBACK("Text Fallback")
}

/**
 * Explicit reason explaining why offline speech input fell back to touch/text controls.
 */
enum class MicFallbackReason(val userMessage: String) {
    NONE(""),
    PERMISSION_DENIED("Microphone permission denied — tap a reply or switch to Text"),
    OFFLINE_RECOGNIZER_UNAVAILABLE("Offline speech recognition unavailable on this device — tap a reply or switch to Text"),
    RECOGNIZER_ERROR("Offline speech input paused — tap Speak to retry or choose a reply"),
    HARDWARE_DISABLED("Voice input inactive — choose any reply below")
}

/**
 * Capability probe state for on-device / offline speech recognition.
 */
enum class OfflineSpeechCapability {
    ON_DEVICE_API31,
    PREFER_OFFLINE_SERVICE,
    UNAVAILABLE
}

/**
 * Immutable topic-intent rule mirrored 1:1 with `app/src/main/assets/specs/npc_voice_conversation_specs.json`.
 */
data class SpokenTopicIntentRule(
    val topicKey: String,
    val optionIds: List<String>,
    val categories: List<DialogueTopicCategory>,
    val keywords: List<String>
)

/**
 * Live observable microphone & turn-taking state synchronized into [NpcDialogueSession] for Compose UI.
 */
data class NpcVoiceConversationState(
    val turnState: NpcConversationTurnState = NpcConversationTurnState.IDLE,
    val isMicListening: Boolean = false,
    val isMicAuthorizedForSession: Boolean = false,
    val hasMicPermission: Boolean = false,
    val offlineSpeechAvailable: Boolean = false,
    val speechBackendLabel: String = "Offline Speech",
    val autoTurnEnabled: Boolean = false,
    val micLevelRms: Float = 0f,
    val echoGuardRemainingSec: Float = 0f,
    val partialTranscript: String = "",
    val lastRecognizedTranscript: String = "",
    val lastMatchedOptionLabel: String = "",
    val clarificationPrompt: String = "",
    val fallbackReason: MicFallbackReason = MicFallbackReason.NONE,
    val spokenTurnsCompleted: Int = 0,
    val echoRejectCount: Int = 0
)

/**
 * Phase 3.3.5-B Portable Microphone NPC Conversation Specification.
 *
 * Mirrored 1:1 with `app/src/main/assets/specs/npc_voice_conversation_specs.json` and
 * `NPC_VOICE_CONVERSATION_SPEC.md` so Android, Linux (Godot 4), and Windows (Godot 4)
 * share identical microphone authorization gates, 3-layer NPC-to-mic echo prevention,
 * turn timing, offline spoken intent interpretation weights, and graceful text fallback.
 */
object NpcVoiceConversationSpec {
    const val SCHEMA_VERSION = 1
    const val SPEC_ID = "npc_voice_conversation_v1"
    const val REVISION = "PHASE-3.3.5-B"
    const val EXTENDS_SPEC_ID = NpcVoiceDialogueSpec.SPEC_ID
    const val OFFLINE_ONLY = true
    const val PAID_APIS_REQUIRED = false

    // Compact HUD Entry & Strict Authorization Contract
    const val ENTRY_TRIGGER_STYLE = "COMPACT_MESSAGE_ICON"
    const val ENTRY_BUTTON_TEST_TAG = "npc_interact_button"
    const val ENTRY_BUTTON_SIZE_DP = 52
    const val MIN_TOUCH_TARGET_DP = 48
    const val SHOW_IDENTITY_IN_HUD_PROMPT = false
    const val SHOW_RELATIONSHIP_IN_HUD_PROMPT = false
    const val AUTO_ACTIVATE_MIC_ON_CONVERSATION_OPEN = false
    const val REQUIRE_EXPLICIT_AUTHORIZATION_PER_CONVERSATION = true

    val authorizationGates: List<String> = listOf(
        "GAMEPLAY_PLAYING_SCREEN_ACTIVE",
        "PLAYER_ON_FOOT_NOT_IN_VEHICLE",
        "ACTIVE_NON_CLOSING_DIALOGUE_SESSION",
        "VOICE_CONVERSATION_MODE_SELECTED",
        "MICROPHONE_PERMISSION_GRANTED",
        "CONVERSATION_MIC_EXPLICITLY_AUTHORIZED",
        "NPC_NOT_SPEAKING_AND_ECHO_GUARD_CLEAR"
    )

    // Three-Layer Echo-Loop Prevention Constants
    const val HARD_HALF_DUPLEX_MUTEX = true
    const val POST_NPC_SPEECH_ECHO_GUARD_SEC = 0.38f
    const val BARGE_IN_INTERRUPT_ECHO_GUARD_SEC = 0.22f
    const val SELF_ECHO_OVERLAP_REJECT_THRESHOLD = 0.72f
    const val SELF_ECHO_MIN_WORD_COUNT = 3
    const val CANCEL_MIC_BEFORE_NPC_SPEECH = true
    const val STOP_NPC_SPEECH_BEFORE_BARGE_IN_MIC = true

    // Natural Turn Timing
    const val MAX_LISTEN_WINDOW_SEC = 8.50f
    const val COMPLETE_SILENCE_LENGTH_MS = 1200L
    const val POSSIBLY_COMPLETE_SILENCE_LENGTH_MS = 900L
    const val MIN_SPEECH_LENGTH_MS = 350L
    const val CLARIFICATION_RESET_SEC = 5.00f
    const val AUTO_TURN_DEFAULT_ENABLED = false

    // Offline Spoken Intent Matching Weights & Thresholds
    const val MIN_ACCEPT_CONFIDENCE = 0.34f
    const val STRONG_MATCH_CONFIDENCE = 0.62f
    const val AMBIGUITY_TIE_MARGIN = 0.08f
    const val EXACT_LABEL_BONUS = 0.95f
    const val ORDINAL_SELECTION_CONFIDENCE = 0.92f
    const val INTENT_KEYWORD_WEIGHT = 0.56f
    const val LEXICAL_OVERLAP_WEIGHT = 0.34f
    const val ENTITY_MATCH_WEIGHT = 0.28f
    const val PERSONALITY_TIE_BREAK_BONUS = 0.09f
    const val N_BEST_RANK_DECAY = 0.06f

    // Explicit Voice Control Commands
    val cancelListeningCommands: List<String> = listOf(
        "cancel",
        "stop listening",
        "never mind",
        "nevermind",
        "forget it",
        "hold on",
        "wait a second"
    )

    val replayNpcLineCommands: List<String> = listOf(
        "repeat",
        "say that again",
        "what did you say",
        "pardon",
        "come again",
        "replay"
    )

    val switchToTextModeCommands: List<String> = listOf(
        "text mode",
        "switch to text",
        "silent mode",
        "mute voice",
        "use text"
    )

    val endConversationCommands: List<String> = listOf(
        "goodbye",
        "bye",
        "see you",
        "see ya",
        "take care",
        "got to go",
        "gotta go",
        "end conversation",
        "leave now",
        "later"
    )

    val topicIntentRules: List<SpokenTopicIntentRule> = listOf(
        SpokenTopicIntentRule(
            topicKey = "APOLOGY",
            optionIds = listOf(NpcDialogueEngine.OPTION_APOLOGIZE),
            categories = listOf(DialogueTopicCategory.FOLLOW_UP),
            keywords = listOf("sorry", "apologize", "apology", "apologies", "forgive", "my bad", "accident", "trouble", "excuse me", "didnt mean")
        ),
        SpokenTopicIntentRule(
            topicKey = "INTRODUCTION",
            optionIds = listOf(NpcDialogueEngine.OPTION_INTRODUCE, NpcDialogueEngine.OPTION_GREET_AGAIN),
            categories = listOf(DialogueTopicCategory.INTRODUCTION, DialogueTopicCategory.GREETING),
            keywords = listOf("who are you", "your name", "introduce", "about yourself", "meet you", "hello", "hi there", "hey", "nice to meet")
        ),
        SpokenTopicIntentRule(
            topicKey = "OCCUPATION",
            optionIds = listOf(NpcDialogueEngine.OPTION_OCCUPATION),
            categories = listOf(DialogueTopicCategory.OCCUPATION),
            keywords = listOf("job", "work", "occupation", "living", "shift", "career", "craft", "busy", "what do you do", "day going")
        ),
        SpokenTopicIntentRule(
            topicKey = "DISTRICT",
            optionIds = listOf(NpcDialogueEngine.OPTION_DISTRICT),
            categories = listOf(DialogueTopicCategory.DISTRICT, DialogueTopicCategory.CASUAL),
            keywords = listOf("district", "neighborhood", "area", "around here", "city", "town", "lately", "today", "holding up", "whats it like", "atmosphere")
        ),
        SpokenTopicIntentRule(
            topicKey = "DIRECTIONS",
            optionIds = listOf(NpcDialogueEngine.OPTION_DIRECTIONS),
            categories = listOf(DialogueTopicCategory.DIRECTIONS),
            keywords = listOf("directions", "landmark", "where is", "how do i get", "how do i reach", "point me", "way to", "nearby", "find", "lost", "visit", "map")
        ),
        SpokenTopicIntentRule(
            topicKey = "FOLLOWUP_WARM",
            optionIds = listOf(NpcDialogueEngine.OPTION_FOLLOWUP_WARM),
            categories = listOf(DialogueTopicCategory.FOLLOW_UP, DialogueTopicCategory.CASUAL),
            keywords = listOf("respect", "great", "awesome", "nice", "love", "cool", "appreciate", "sounds good", "wonderful", "real craft", "atmosphere")
        ),
        SpokenTopicIntentRule(
            topicKey = "FOLLOWUP_DIRECT",
            optionIds = listOf(NpcDialogueEngine.OPTION_FOLLOWUP_DIRECT),
            categories = listOf(DialogueTopicCategory.FOLLOW_UP),
            keywords = listOf("got it", "okay", "ok", "alright", "understood", "wont keep you", "shift", "quick", "fair enough", "sure")
        ),
        SpokenTopicIntentRule(
            topicKey = "CLOSING",
            optionIds = listOf(NpcDialogueEngine.OPTION_FAREWELL, NpcDialogueEngine.OPTION_DONE),
            categories = listOf(DialogueTopicCategory.CLOSING),
            keywords = listOf("bye", "goodbye", "see you", "take care", "thanks", "thank you", "done", "end", "back to it", "gotta go", "later")
        )
    )

    // Graceful Fallback Contract
    const val REQUIRE_GRACEFUL_TEXT_FALLBACK = true
    const val KEEP_BRANCHING_BUTTONS_ALWAYS_ACTIVE = true
    const val ALLOW_ONE_TAP_SWITCH_TO_TEXT = true

    /**
     * Authoritative 7-gate microphone activation predicate shared across runtime & regression tests.
     */
    fun canActivateMicrophone(
        isPlayingScreen: Boolean,
        isPlayerInVehicle: Boolean,
        hasActiveNonClosingSession: Boolean,
        conversationMode: NpcConversationMode,
        hasMicPermission: Boolean,
        isConversationMicAuthorized: Boolean,
        isNpcSpeaking: Boolean,
        echoGuardRemainingSec: Float,
        isPaused: Boolean,
        offlineSpeechAvailable: Boolean
    ): Boolean {
        return isPlayingScreen &&
            !isPlayerInVehicle &&
            hasActiveNonClosingSession &&
            conversationMode == NpcConversationMode.VOICE &&
            hasMicPermission &&
            isConversationMicAuthorized &&
            !isNpcSpeaking &&
            echoGuardRemainingSec <= 0f &&
            !isPaused &&
            offlineSpeechAvailable
    }

    /**
     * Personality-authentic clarification line shown when spoken input could not be matched confidently.
     */
    fun clarificationPromptFor(tone: NpcInteractionTone, hasDirections: Boolean): String = when (tone) {
        NpcInteractionTone.WARM -> if (hasDirections) {
            "Didn't quite catch that — ask about the area, directions, or tap a reply."
        } else {
            "Didn't quite catch that — try again or tap any reply below."
        }
        NpcInteractionTone.BLUNT -> "Didn't catch that. Speak clearly or pick a reply."
        NpcInteractionTone.HURRIED -> "Missed that — quick, repeat or tap a choice."
        NpcInteractionTone.CAUTIOUS -> "Sorry, I couldn't make that out — repeat or pick a reply?"
        NpcInteractionTone.COMPOSED -> "Pardon me, I didn't catch that. Try speaking again or select a reply."
    }
}
