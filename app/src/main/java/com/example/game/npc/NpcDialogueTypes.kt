package com.example.game.npc

import com.example.game.math.Vec3
import com.example.game.player.AnimationState
import com.example.game.world.DistrictId
import com.example.game.world.WorldLandmark

/**
 * High-level semantic category of a selectable dialogue response.
 * Drives HUD iconography, keyboard/accessibility labeling, and reusable story-mission hooks.
 */
enum class DialogueTopicCategory {
    GREETING,
    INTRODUCTION,
    CASUAL,
    OCCUPATION,
    DISTRICT,
    DIRECTIONS,
    FOLLOW_UP,
    MISSION_HOOK,
    CLOSING
}

/**
 * Conversational tone chosen by the player; combined with the NPC's 4-axis personality
 * to produce genuine branching reactions and rapport shifts.
 */
enum class DialogueChoiceTone {
    FRIENDLY,
    CURIOUS,
    DIRECT,
    EMPATHETIC,
    POLITE_EXIT
}

/**
 * Visible emotional/social stance of the NPC during the current dialogue turn.
 */
enum class DialogueMood(val displayLabel: String) {
    WELCOMING("Welcoming"),
    ENGAGED("Engaged"),
    THOUGHTFUL("Thoughtful"),
    IMPATIENT("Pressed for Time"),
    GUARDED("Guarded"),
    BRUSQUE("Blunt"),
    FAREWELL("Parting")
}

/**
 * Skeletal gesture triggered on the NPC for the current conversation turn.
 */
enum class DialogueGesture {
    WAVE,
    TALK,
    LOOK_AROUND,
    CHECK_WATCH,
    STAND_RELAXED,
    FAREWELL_WAVE;

    fun toAnimationState(isSeated: Boolean): AnimationState {
        if (isSeated) return AnimationState.NPC_SIT_IDLE
        return when (this) {
            WAVE, FAREWELL_WAVE -> AnimationState.NPC_WAVE
            TALK -> AnimationState.NPC_TALK
            LOOK_AROUND -> AnimationState.NPC_LOOK_AROUND
            CHECK_WATCH -> AnimationState.NPC_CHECK_WATCH
            STAND_RELAXED -> AnimationState.NPC_STAND_RELAXED
        }
    }
}

/**
 * UI-ready selectable dialogue response shown in the mobile conversation interface.
 */
data class NpcDialogueOptionUi(
    val id: String,
    val label: String,
    val category: DialogueTopicCategory,
    val tone: DialogueChoiceTone = DialogueChoiceTone.FRIENDLY,
    val nextNodeId: String = "",
    val endsConversation: Boolean = false,
    val payloadTag: String = ""
)

/**
 * Immutable context passed into any [DialogueGraphProvider] (including future Phase 4+ story/mission providers).
 */
data class DialogueEvaluationContext(
    val npcId: Int,
    val seed: Int,
    val identity: NpcIdentityProfile,
    val currentDistrict: DistrictId,
    val playerPosition: Vec3,
    val npcPosition: Vec3,
    val landmarks: List<WorldLandmark>,
    val greetedCount: Int,
    val pausedState: NpcBehaviorState,
    val pausedActivityType: NpcActivityType?,
    val turnIndex: Int,
    val rapportDelta: Int,
    val visitedNodeIds: Set<String>,
    val lastChoiceTone: DialogueChoiceTone? = null,
    val payloadTag: String = "",
    val memorySnapshot: NpcMemorySnapshot? = null
)

/**
 * Evaluated dialogue turn produced by a [DialogueGraphProvider].
 */
data class DialogueTurnResult(
    val nodeId: String,
    val speakerLine: String,
    val mood: DialogueMood,
    val gesture: DialogueGesture,
    val options: List<NpcDialogueOptionUi>,
    val isClosing: Boolean = false,
    val isDirectionsResponse: Boolean = false,
    val referencedLandmarkName: String? = null,
    val rapportDeltaChange: Int = 0,
    val missionHookEventId: String? = null
)

/**
 * Reusable, extensible branching dialogue provider contract.
 * Phase 3.3.2 ships [OfflineNpcDialogueEngine] as the default offline living-city provider.
 * Future story missions (Phase 4+) can register higher-priority providers for specific NPCs
 * or mission states without modifying the HUD, interaction loop, or NPC state machine.
 */
interface DialogueGraphProvider {
    val providerId: String
    val priority: Int

    /**
     * Returns true when this provider handles conversations for the given NPC & context.
     */
    fun canHandle(context: DialogueEvaluationContext): Boolean

    /**
     * Evaluates the initial opening turn when the player starts talking to an NPC.
     */
    fun evaluateOpening(context: DialogueEvaluationContext): DialogueTurnResult

    /**
     * Evaluates the next dialogue turn after the player selects [option].
     */
    fun evaluateSelection(
        context: DialogueEvaluationContext,
        option: NpcDialogueOptionUi
    ): DialogueTurnResult
}

/**
 * Snapshot of an NPC's paused behavior/activity so they cleanly freeze while conversing
 * and resume their exact route, bench seat, crosswalk/stop wait, or ambient activity afterward.
 */
data class NpcPausedActivitySnapshot(
    val state: NpcBehaviorState,
    val previousState: NpcBehaviorState,
    val stateTimerSec: Float,
    val stateDurationSec: Float,
    val ambientSubClip: AnimationState,
    val targetYawDeg: Float,
    val wantsToJog: Boolean,
    val activityType: NpcActivityType?,
    val activityLabel: String?
)
