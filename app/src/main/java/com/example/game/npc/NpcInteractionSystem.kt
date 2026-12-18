package com.example.game.npc

import com.example.game.future.NpcAdvancedDialogueProvider
import com.example.game.math.Vec3
import com.example.game.world.WorldManager
import kotlin.math.sqrt

/**
 * Phase 3.3.2 Interactive Branching NPC Conversation & Proximity Interaction System:
 * - Detects nearest calm pedestrian within 3.4m while the player is on foot
 * - Pauses the NPC's active activity/route cleanly when conversation opens and restores it on close
 * - Drives multi-turn branching conversations via [NpcDialogueEngine] (with extensible [DialogueGraphProvider] stack
 *   for future story missions)
 * - Auto-dismisses cleanly when the player walks away (> 5.4m), enters a vehicle, a danger interrupts the NPC,
 *   or a natural closing farewell completes
 * - Preserves full backward compatibility with greetActiveNpc() and askDirections()
 */
class NpcInteractionSystem(
    private val world: WorldManager,
    val dialogueEngine: NpcDialogueEngine = NpcDialogueEngine(),
    var advancedDialogueProvider: NpcAdvancedDialogueProvider? = dialogueEngine,
    val emotionSystem: NpcEmotionSystem = NpcEmotionSystem(),
    val memoryManager: NpcMemoryManager = NpcMemoryManager()
) {
    companion object {
        const val PROMPT_MAX_DIST = 3.4f
        const val AUTO_DISMISS_DIST = 5.4f
        const val CLOSING_AUTO_DISMISS_SEC = 2.8f
    }

    var currentPrompt: NpcInteractionPrompt? = null
        private set
    var activeSession: NpcDialogueSession? = null
        private set

    private val visitedNodes = LinkedHashSet<String>()
    private var currentTurnIndex: Int = 0
    private var currentRapportDelta: Int = 0
    private var closingElapsedSec: Float = 0f
    private var closingPostSpeechSec: Float = 0f

    fun update(
        pool: List<NpcInstance>,
        playerPos: Vec3,
        playerInVehicle: Boolean,
        dt: Float = 0f,
        isVoiceActivelySpeaking: Boolean = false
    ) {
        if (playerInVehicle) {
            endInteraction(pool)
            currentPrompt = null
            return
        }

        // Maintain or auto-dismiss active dialogue session
        val session = activeSession
        if (session != null) {
            val target = pool.firstOrNull { it.active && it.npcId == session.npcId }
            if (target == null ||
                !target.isInteractingWithPlayer ||
                target.state == NpcBehaviorState.FLEE_DANGER ||
                target.state == NpcBehaviorState.RECOVER_IMPACT
            ) {
                endInteraction(pool)
            } else {
                val dist = distXZ(playerPos.x, playerPos.z, target.x, target.z)
                if (dist > AUTO_DISMISS_DIST) {
                    endInteraction(pool)
                } else if (session.isClosing && dt > 0f) {
                    closingElapsedSec += dt
                    if (isVoiceActivelySpeaking) {
                        closingPostSpeechSec = 0f
                    } else {
                        closingPostSpeechSec += dt
                    }
                    val speechHoldActive = isVoiceActivelySpeaking &&
                        closingElapsedSec < NpcVoiceDialogueSpec.MAX_CLOSING_SPEECH_HOLD_SEC
                    val readyToDismiss = !speechHoldActive &&
                        closingElapsedSec >= CLOSING_AUTO_DISMISS_SEC &&
                        closingPostSpeechSec >= NpcVoiceDialogueSpec.CLOSING_SPEECH_GRACE_SEC
                    val exceededSafetyCap = closingElapsedSec >= NpcVoiceDialogueSpec.MAX_CLOSING_SPEECH_HOLD_SEC
                    if (readyToDismiss || exceededSafetyCap) {
                        endInteraction(pool)
                    } else {
                        currentPrompt = null
                        return
                    }
                } else {
                    currentPrompt = null
                    return
                }
            }
        }

        // Find closest calm pedestrian within prompt radius
        var best: NpcInstance? = null
        var bestDist = PROMPT_MAX_DIST
        for (i in pool.indices) {
            val npc = pool[i]
            if (!npc.active) continue
            if (npc.state == NpcBehaviorState.FLEE_DANGER ||
                npc.state == NpcBehaviorState.RECOVER_IMPACT ||
                npc.state == NpcBehaviorState.CROSS_ROAD
            ) continue
            val d = distXZ(playerPos.x, playerPos.z, npc.x, npc.z)
            if (d < bestDist) {
                bestDist = d
                best = npc
            }
        }

        currentPrompt = best?.let {
            val id = it.identity
            val mem = memoryManager.getSnapshot(id)
            NpcInteractionPrompt(
                npcId = it.npcId,
                npcName = id.fullName,
                archetypeLabel = id.archetype.displayName,
                distanceMeters = bestDist,
                occupation = id.occupation,
                isImportantNpc = id.isImportant,
                recognizedPlayer = mem.recognizedPlayer,
                relationshipTier = mem.tier
            )
        }
    }

    fun startInteraction(pool: List<NpcInstance>, playerPos: Vec3): NpcDialogueSession? {
        val prompt = currentPrompt ?: return null
        val npc = pool.firstOrNull { it.active && it.npcId == prompt.npcId } ?: return null

        // Resume any previously paused NPC cleanly before starting a new conversation
        for (i in pool.indices) {
            if (pool[i].isInteractingWithPlayer && pool[i].npcId != npc.npcId) {
                pool[i].resumePausedActivity()
            }
        }

        val preOpenMemory = memoryManager.getSnapshot(npc.identity)
        val pausedSnap = npc.pauseActivityForConversation()
        npc.greetedPlayerCount = maxOf(npc.greetedPlayerCount + 1, preOpenMemory.conversationCount + 1)

        visitedNodes.clear()
        currentTurnIndex = 0
        currentRapportDelta = 0
        closingElapsedSec = 0f
        closingPostSpeechSec = 0f

        val ctx = buildContext(npc, playerPos, pausedSnap, memorySnapshot = preOpenMemory)
        val turn = dialogueEngine.startConversation(ctx)

        // Honor custom NpcAdvancedDialogueProvider greeting override if injected externally
        val customOverride = advancedDialogueProvider?.takeIf { it !== dialogueEngine }?.getGreetingFor(
            npc.npcId,
            npc.preset.archetype.name,
            world.getDistrictAt(npc.x, npc.z)
        )
        val finalTurn = if (customOverride != null) turn.copy(speakerLine = customOverride) else turn

        visitedNodes.add(finalTurn.nodeId)
        npc.interactionGesture = finalTurn.gesture
        npc.interactionTimerSec = 0f

        val districtName = world.getPrimaryDistrictAt(npc.x, npc.z).displayName
        val postOpenMemory = memoryManager.recordInteraction(
            identity = npc.identity,
            eventType = NpcMemoryEventType.CONVERSATION_GREETED,
            districtName = districtName,
            intensity = 1.0f,
            incrementConversationCount = true
        )
        emotionSystem.applyDialogueTurn(
            npc = npc,
            turn = finalTurn,
            choiceTone = null,
            rapportDelta = currentRapportDelta,
            isOpening = true,
            memorySnapshot = preOpenMemory
        )

        val session = toSession(
            npc = npc,
            turn = finalTurn,
            lastPlayerChoiceLabel = null,
            pausedSnap = pausedSnap,
            memorySnapshot = postOpenMemory,
            recognizedOnOpen = preOpenMemory.recognizedPlayer
        )
        activeSession = session
        currentPrompt = null
        return session
    }

    /**
     * Advances the active branching conversation based on the player's selected option.
     * Returns null when the selected option completes and closes the conversation.
     */
    fun selectOption(
        pool: List<NpcInstance>,
        playerPos: Vec3,
        optionId: String,
        spokenTranscriptOverride: String? = null
    ): NpcDialogueSession? {
        val cur = activeSession ?: return null
        val npc = pool.firstOrNull { it.active && it.npcId == cur.npcId } ?: run {
            endInteraction(pool)
            return null
        }

        val option = cur.options.firstOrNull { it.id == optionId } ?: return cur
        if (option.endsConversation) {
            endInteraction(pool)
            return null
        }

        currentTurnIndex++
        val pausedSnap = npc.pausedActivitySnapshot ?: npc.pauseActivityForConversation()
        val districtName = world.getPrimaryDistrictAt(npc.x, npc.z).displayName

        // Apply apology/reassurance memory shifts BEFORE evaluating the NPC's reply so it reflects actual relief/forgiveness
        val isApologyChoice = option.id == NpcDialogueEngine.OPTION_APOLOGIZE ||
            option.nextNodeId == NpcDialogueEngine.NODE_APOLOGY
        val isReassureChoice = option.id == NpcDialogueEngine.OPTION_REASSURE ||
            option.nextNodeId == NpcDialogueEngine.NODE_REASSURE
        val preEvalMemory = when {
            isApologyChoice -> memoryManager.recordInteraction(
                identity = npc.identity,
                eventType = NpcMemoryEventType.APOLOGY_ACCEPTED,
                districtName = districtName,
                intensity = 1.0f
            )
            isReassureChoice -> memoryManager.recordInteraction(
                identity = npc.identity,
                eventType = NpcMemoryEventType.REASSURED_CALM,
                districtName = districtName,
                intensity = 1.0f
            )
            else -> memoryManager.getSnapshot(npc.identity)
        }

        val ctx = buildContext(
            npc = npc,
            playerPos = playerPos,
            pausedSnap = pausedSnap,
            lastChoiceTone = option.tone,
            payloadTag = option.payloadTag,
            memorySnapshot = preEvalMemory
        )
        val turn = dialogueEngine.advanceConversation(ctx, option)
        currentRapportDelta += turn.rapportDeltaChange
        visitedNodes.add(turn.nodeId)
        npc.interactionGesture = turn.gesture
        npc.interactionTimerSec = 0f

        val postChoiceMemory = if (isApologyChoice || isReassureChoice) {
            preEvalMemory
        } else {
            val eventType = mapChoiceToMemoryEvent(option, turn)
            if (eventType != null) {
                memoryManager.recordInteraction(
                    identity = npc.identity,
                    eventType = eventType,
                    districtName = districtName,
                    intensity = 1.0f
                )
            } else {
                memoryManager.getSnapshot(npc.identity)
            }
        }

        emotionSystem.applyDialogueTurn(
            npc = npc,
            turn = turn,
            choiceTone = option.tone,
            rapportDelta = currentRapportDelta,
            isOpening = false,
            memorySnapshot = postChoiceMemory
        )
        if (turn.isClosing) {
            closingElapsedSec = 0f
            closingPostSpeechSec = 0f
        }

        val updated = toSession(
            npc = npc,
            turn = turn,
            lastPlayerChoiceLabel = spokenTranscriptOverride?.takeIf { it.isNotBlank() } ?: option.label,
            pausedSnap = pausedSnap,
            memorySnapshot = postChoiceMemory,
            recognizedOnOpen = cur.recognizedPlayer || postChoiceMemory.recognizedPlayer
        )
        activeSession = updated
        return updated
    }

    /**
     * Backward-compatible shortcut (also bound to keyboard 'T' during dialogue).
     * Advances to Introduction or re-greets naturally if already introduced.
     */
    fun greetActiveNpc(pool: List<NpcInstance>, playerPos: Vec3? = null): NpcDialogueSession? {
        val cur = activeSession ?: return null
        val npc = pool.firstOrNull { it.active && it.npcId == cur.npcId } ?: return null
        npc.greetedPlayerCount++
        val refPos = playerPos ?: npc.positionVec()
        val introOpt = cur.options.firstOrNull { it.category == DialogueTopicCategory.INTRODUCTION }
        if (introOpt != null) {
            return selectOption(pool, refPos, introOpt.id)
        }
        val pausedSnap = npc.pausedActivitySnapshot ?: npc.pauseActivityForConversation()
        val mem = memoryManager.getSnapshot(npc.identity)
        val ctx = buildContext(npc, refPos, pausedSnap, memorySnapshot = mem)
        val turn = dialogueEngine.startConversation(ctx)
        npc.interactionGesture = turn.gesture
        npc.interactionTimerSec = 0f
        val updatedMem = memoryManager.recordInteraction(
            identity = npc.identity,
            eventType = NpcMemoryEventType.WARM_EXCHANGE,
            districtName = world.getPrimaryDistrictAt(npc.x, npc.z).displayName,
            intensity = 0.75f
        )
        emotionSystem.applyDialogueTurn(npc, turn, DialogueChoiceTone.FRIENDLY, currentRapportDelta, isOpening = true, memorySnapshot = updatedMem)
        val updated = toSession(npc, turn, lastPlayerChoiceLabel = "Greet", pausedSnap = pausedSnap, memorySnapshot = updatedMem, recognizedOnOpen = true)
        activeSession = updated
        return updated
    }

    /**
     * Backward-compatible shortcut for landmark directions routed through the Phase 3.3.2 branching engine.
     */
    fun askDirections(pool: List<NpcInstance>, playerPos: Vec3): NpcDialogueSession? {
        val cur = activeSession ?: return null
        val npc = pool.firstOrNull { it.active && it.npcId == cur.npcId } ?: return null
        val dirOpt = cur.options.firstOrNull { it.id == NpcDialogueEngine.OPTION_DIRECTIONS }
        if (dirOpt != null) {
            return selectOption(pool, playerPos, dirOpt.id)
        }
        currentTurnIndex++
        val pausedSnap = npc.pausedActivitySnapshot ?: npc.pauseActivityForConversation()
        val mem = memoryManager.getSnapshot(npc.identity)
        val ctx = buildContext(npc, playerPos, pausedSnap, memorySnapshot = mem)
        val turn = dialogueEngine.buildDirectionsTurn(ctx, specificLandmarkName = null)
        visitedNodes.add(turn.nodeId)
        npc.interactionGesture = turn.gesture
        npc.interactionTimerSec = 0f
        val updatedMem = memoryManager.recordInteraction(
            identity = npc.identity,
            eventType = NpcMemoryEventType.GAVE_DIRECTIONS,
            districtName = world.getPrimaryDistrictAt(npc.x, npc.z).displayName,
            intensity = 1.0f
        )
        emotionSystem.applyDialogueTurn(npc, turn, DialogueChoiceTone.DIRECT, currentRapportDelta, isOpening = false, memorySnapshot = updatedMem)
        val updated = toSession(npc, turn, lastPlayerChoiceLabel = "Ask Directions", pausedSnap = pausedSnap, memorySnapshot = updatedMem, recognizedOnOpen = cur.recognizedPlayer)
        activeSession = updated
        return updated
    }

    fun endInteraction(pool: List<NpcInstance>) {
        val cur = activeSession
        if (cur != null) {
            val npc = pool.firstOrNull { it.active && it.npcId == cur.npcId }
            if (npc != null) {
                npc.resumePausedActivity()
                npc.reactionCooldownSec = npc.identity.personality.greetingCooldownSec()
            }
        } else {
            for (i in pool.indices) {
                if (pool[i].isInteractingWithPlayer) {
                    pool[i].resumePausedActivity()
                }
            }
        }
        activeSession = null
        visitedNodes.clear()
        currentTurnIndex = 0
        currentRapportDelta = 0
        closingElapsedSec = 0f
        closingPostSpeechSec = 0f
    }

    /**
     * Synchronizes live offline voice playback and microphone turn-taking state into [activeSession].
     */
    fun syncVoiceState(
        voiceState: NpcSpeechPlaybackState,
        micState: NpcVoiceConversationState? = null
    ): NpcDialogueSession? {
        val cur = activeSession ?: return null
        val isMatchingNpc = voiceState.activeNpcId == cur.npcId
        val updated = cur.copy(
            conversationMode = voiceState.conversationMode,
            isNpcSpeaking = isMatchingNpc && voiceState.isSpeaking,
            speechProgress = if (isMatchingNpc) voiceState.speechProgress else 0f,
            voiceBackendLabel = voiceState.backendLabel,
            voiceTimbreLabel = voiceState.voiceTimbreLabel.ifEmpty { cur.voiceTimbreLabel },
            conversationTurnState = micState?.turnState ?: cur.conversationTurnState,
            isMicListening = micState?.isMicListening ?: cur.isMicListening,
            isMicAuthorizedForSession = micState?.isMicAuthorizedForSession ?: cur.isMicAuthorizedForSession,
            hasMicPermission = micState?.hasMicPermission ?: cur.hasMicPermission,
            offlineSpeechAvailable = micState?.offlineSpeechAvailable ?: cur.offlineSpeechAvailable,
            speechBackendLabel = micState?.speechBackendLabel ?: cur.speechBackendLabel,
            autoTurnEnabled = micState?.autoTurnEnabled ?: cur.autoTurnEnabled,
            micLevelRms = micState?.micLevelRms ?: cur.micLevelRms,
            echoGuardActive = (micState?.echoGuardRemainingSec ?: 0f) > 0f,
            partialTranscript = micState?.partialTranscript ?: cur.partialTranscript,
            lastSpokenTranscript = micState?.lastRecognizedTranscript ?: cur.lastSpokenTranscript,
            clarificationPrompt = micState?.clarificationPrompt ?: cur.clarificationPrompt,
            micFallbackReason = micState?.fallbackReason ?: cur.micFallbackReason
        )
        if (updated != cur) {
            activeSession = updated
        }
        return updated
    }

    private fun mapChoiceToMemoryEvent(
        option: NpcDialogueOptionUi,
        turn: DialogueTurnResult
    ): NpcMemoryEventType? = when {
        turn.isClosing && turn.mood == DialogueMood.IMPATIENT -> NpcMemoryEventType.IMPATIENT_CUTOFF
        turn.rapportDeltaChange < 0 -> NpcMemoryEventType.BRUSQUE_FRICTION
        option.id == NpcDialogueEngine.OPTION_ASSISTANCE || turn.nodeId == NpcDialogueEngine.NODE_ASSISTANCE ->
            NpcMemoryEventType.ACCEPTED_ASSISTANCE
        option.category == DialogueTopicCategory.INTRODUCTION -> NpcMemoryEventType.SHARED_INTRODUCTION
        option.category == DialogueTopicCategory.OCCUPATION -> NpcMemoryEventType.DISCUSSED_WORK
        option.category == DialogueTopicCategory.DISTRICT -> NpcMemoryEventType.DISCUSSED_DISTRICT
        option.category == DialogueTopicCategory.DIRECTIONS -> NpcMemoryEventType.GAVE_DIRECTIONS
        option.tone == DialogueChoiceTone.DIRECT -> NpcMemoryEventType.DIRECT_EXCHANGE
        option.tone == DialogueChoiceTone.EMPATHETIC || option.tone == DialogueChoiceTone.FRIENDLY -> NpcMemoryEventType.WARM_EXCHANGE
        option.category == DialogueTopicCategory.CLOSING -> NpcMemoryEventType.PLAYER_CALM_GREETING
        else -> null
    }

    private fun buildContext(
        npc: NpcInstance,
        playerPos: Vec3,
        pausedSnap: NpcPausedActivitySnapshot,
        lastChoiceTone: DialogueChoiceTone? = null,
        payloadTag: String = "",
        memorySnapshot: NpcMemorySnapshot? = null
    ): DialogueEvaluationContext = DialogueEvaluationContext(
        npcId = npc.npcId,
        seed = npc.seed,
        identity = npc.identity,
        currentDistrict = world.getPrimaryDistrictAt(npc.x, npc.z),
        playerPosition = playerPos,
        npcPosition = npc.positionVec(),
        landmarks = world.landmarks,
        greetedCount = npc.greetedPlayerCount,
        pausedState = pausedSnap.state,
        pausedActivityType = pausedSnap.activityType,
        turnIndex = currentTurnIndex,
        rapportDelta = currentRapportDelta,
        visitedNodeIds = visitedNodes.toSet(),
        lastChoiceTone = lastChoiceTone,
        payloadTag = payloadTag,
        memorySnapshot = memorySnapshot
    )

    private fun toSession(
        npc: NpcInstance,
        turn: DialogueTurnResult,
        lastPlayerChoiceLabel: String?,
        pausedSnap: NpcPausedActivitySnapshot,
        memorySnapshot: NpcMemorySnapshot,
        recognizedOnOpen: Boolean
    ): NpcDialogueSession {
        val id = npc.identity
        val metrics = memorySnapshot.metrics.normalized()
        return NpcDialogueSession(
            npcId = npc.npcId,
            npcName = id.fullName,
            archetypeLabel = id.archetype.displayName,
            message = turn.speakerLine,
            isDirectionsResponse = turn.isDirectionsResponse,
            identityId = id.identityId,
            occupation = id.occupation,
            backgroundSummary = id.backgroundSummary,
            temperamentLabel = id.personality.temperamentLabel(),
            homeDistrictName = id.homeDistrict.displayName,
            isImportantNpc = id.isImportant,
            nodeId = turn.nodeId,
            mood = turn.mood,
            options = turn.options,
            lastPlayerChoiceLabel = lastPlayerChoiceLabel,
            turnIndex = currentTurnIndex,
            isClosing = turn.isClosing,
            referencedLandmarkName = turn.referencedLandmarkName,
            pausedActivityLabel = pausedSnap.activityLabel,
            emotion = npc.emotionState.emotion,
            emotionIntensity = npc.emotionState.targetIntensity,
            activeGestureLabel = npc.emotionState.activeGesture.displayLabel,
            recognizedPlayer = recognizedOnOpen,
            relationshipTier = memorySnapshot.tier,
            friendshipScore = metrics.friendship.toInt(),
            trustScore = metrics.trust.toInt(),
            respectScore = metrics.respect.toInt(),
            hostilityScore = metrics.hostility.toInt(),
            fearScore = metrics.fear.toInt(),
            socialStanceLabel = memorySnapshot.socialStance.displayLabel,
            assistanceAvailable = memorySnapshot.canOfferAssistance,
            memoryCue = if (recognizedOnOpen) memorySnapshot.memoryCueLabel() else "",
            voiceTimbreLabel = NpcVoiceDialogueSpec.deriveVoiceProfile(id).timbreLabel
        )
    }

    private fun distXZ(ax: Float, az: Float, bx: Float, bz: Float): Float {
        val dx = ax - bx
        val dz = az - bz
        return sqrt(dx * dx + dz * dz)
    }
}
