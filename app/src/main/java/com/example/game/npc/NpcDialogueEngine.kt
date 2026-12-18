package com.example.game.npc

import com.example.game.future.NpcAdvancedDialogueProvider
import com.example.game.math.Vec3
import com.example.game.world.WorldLandmark
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Phase 3.3.2 Offline Branching Dialogue Engine:
 * - Implements [DialogueGraphProvider] (reusable for future story missions via priority provider stack)
 * - Implements [NpcAdvancedDialogueProvider] (realizing the Phase 3.1 future contract cleanly offline)
 * - Evaluates genuine multi-turn branching conversations using NPC identity, 4-axis personality,
 *   occupation, district, paused activity, and real WorldManager landmarks
 * - Maintains a bounded per-NPC recent-variant tracker to prevent repetitive dialogue lines
 */
class NpcDialogueEngine : DialogueGraphProvider, NpcAdvancedDialogueProvider {

    companion object {
        const val NODE_OPENING = "opening"
        const val NODE_INTRODUCE = "introduce"
        const val NODE_OCCUPATION = "occupation"
        const val NODE_CASUAL_DISTRICT = "casual_district"
        const val NODE_FOLLOW_UP = "follow_up"
        const val NODE_DIRECTIONS_OVERVIEW = "directions_overview"
        const val NODE_DIRECTIONS_LANDMARK = "directions_landmark"
        const val NODE_APOLOGY = "apology"
        const val NODE_ASSISTANCE = "assistance"
        const val NODE_REASSURE = "reassure"
        const val NODE_CLOSING = "closing"

        const val OPTION_INTRODUCE = "opt_introduce"
        const val OPTION_OCCUPATION = "opt_occupation"
        const val OPTION_DISTRICT = "opt_district"
        const val OPTION_DIRECTIONS = "opt_directions"
        const val OPTION_DIRECTIONS_ALT_PREFIX = "opt_dir_lm_"
        const val OPTION_FOLLOWUP_WARM = "opt_followup_warm"
        const val OPTION_FOLLOWUP_DIRECT = "opt_followup_direct"
        const val OPTION_FOLLOWUP_CURIOUS = "opt_followup_curious"
        const val OPTION_APOLOGIZE = "opt_apologize"
        const val OPTION_ASSISTANCE = "opt_assistance"
        const val OPTION_REASSURE = "opt_reassure"
        const val OPTION_GREET_AGAIN = "opt_greet_again"
        const val OPTION_FAREWELL = "opt_farewell"
        const val OPTION_DONE = "opt_done"

        private const val MAX_TRACKED_NPCS = NpcRelationshipSocialSpec.MAX_DIALOGUE_VARIANT_TRACKERS
    }

    override val providerId: String = "offline_living_city_dialogue"
    override val priority: Int = 10

    // Priority-ordered external providers (e.g. future Phase 4+ story mission dialogue trees)
    private val externalProviders = ArrayList<DialogueGraphProvider>()

    // Bounded anti-repetition cursor per identityId (zero unbounded growth)
    private val variantCursorByIdentity = LinkedHashMap<String, Int>(MAX_TRACKED_NPCS, 0.75f, true)

    fun registerProvider(provider: DialogueGraphProvider) {
        externalProviders.removeAll { it.providerId == provider.providerId }
        externalProviders.add(provider)
        externalProviders.sortByDescending { it.priority }
    }

    fun unregisterProvider(providerId: String) {
        externalProviders.removeAll { it.providerId == providerId }
    }

    fun resolveProvider(context: DialogueEvaluationContext): DialogueGraphProvider {
        for (i in externalProviders.indices) {
            val p = externalProviders[i]
            if (p.canHandle(context)) return p
        }
        return this
    }

    override fun canHandle(context: DialogueEvaluationContext): Boolean = true

    // Realizes Phase 3.1 future hook cleanly
    override fun getGreetingFor(npcId: Int, archetypeName: String, districtName: String): String? = null

    override fun getAvailableTopics(npcId: Int): List<String> =
        listOf("Introduction", "Occupation", "District", "Directions", "Farewell")

    fun startConversation(context: DialogueEvaluationContext): DialogueTurnResult =
        resolveProvider(context).evaluateOpening(context)

    fun advanceConversation(
        context: DialogueEvaluationContext,
        option: NpcDialogueOptionUi
    ): DialogueTurnResult = resolveProvider(context).evaluateSelection(context, option)

    override fun evaluateOpening(context: DialogueEvaluationContext): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val resident = NpcDialogueLibrary.importantResidentProfiles[id.identityId]
        val memory = context.memorySnapshot
        val recognized = memory?.recognizedPlayer == true
        val returning = recognized || context.greetedCount > 1
        val activityNote = NpcDialogueLibrary.pausedActivityPhrase(context.pausedState, context.pausedActivityType)

        val line = when {
            recognized && memory != null && (
                memory.tier.isNegative() ||
                    memory.hasUnresolvedIncident ||
                    memory.socialStance == NpcSocialStance.FEARFUL_AVOIDANT ||
                    memory.tier == NpcRelationshipTier.TRUSTED_ALLY ||
                    memory.tier == NpcRelationshipTier.FRIENDLY ||
                    resident == null
                ) -> {
                val variants = NpcDialogueLibrary.returningRecognitionVariants(
                    id = id,
                    tone = tone,
                    district = context.currentDistrict,
                    memory = memory
                )
                pickNonRepeating(
                    "${id.identityId}_return_${memory.socialStance.name}",
                    context.seed + memory.conversationCount,
                    variants
                )
            }
            resident != null -> {
                val base = if (returning) resident.openingReturning else resident.openingFirst
                if (activityNote != null && !returning) "$base $activityNote" else base
            }
            else -> {
                val variants = NpcDialogueLibrary.ambientOpeningVariants(
                    id = id,
                    tone = tone,
                    district = context.currentDistrict,
                    returning = returning,
                    activityNote = activityNote
                )
                pickNonRepeating(id.identityId, context.seed + context.greetedCount, variants)
            }
        }

        val mood = openingMoodFor(tone, context.rapportDelta, memory)
        val gesture = openingGestureFor(tone, memory)
        val options = buildOpeningOptions(context, tone, memory)

        return DialogueTurnResult(
            nodeId = NODE_OPENING,
            speakerLine = line,
            mood = mood,
            gesture = gesture,
            options = options,
            isClosing = false
        )
    }

    override fun evaluateSelection(
        context: DialogueEvaluationContext,
        option: NpcDialogueOptionUi
    ): DialogueTurnResult {
        val id = context.identity
        val personality = id.personality
        val tone = personality.interactionTone()

        if (option.id == OPTION_DONE || (option.endsConversation && option.nextNodeId == OPTION_DONE)) {
            return DialogueTurnResult(
                nodeId = NODE_CLOSING,
                speakerLine = "",
                mood = DialogueMood.FAREWELL,
                gesture = DialogueGesture.FAREWELL_WAVE,
                options = emptyList(),
                isClosing = true
            )
        }

        if (option.id == OPTION_FAREWELL || option.nextNodeId == NODE_CLOSING) {
            return buildClosingTurn(context, fromDirections = context.visitedNodeIds.contains(NODE_DIRECTIONS_OVERVIEW))
        }

        // Impatient / blunt or hostile NPCs wrap up naturally if the player pushes past their patience budget
        val maxTurns = maxConversationTurns(personality, context.memorySnapshot)
        if (context.turnIndex >= maxTurns &&
            option.category != DialogueTopicCategory.DIRECTIONS &&
            option.nextNodeId != NODE_APOLOGY &&
            option.nextNodeId != NODE_REASSURE
        ) {
            val wrapLine = NpcDialogueLibrary.impatientWrapUpLine(id, tone)
            return DialogueTurnResult(
                nodeId = NODE_CLOSING,
                speakerLine = wrapLine,
                mood = DialogueMood.IMPATIENT,
                gesture = DialogueGesture.CHECK_WATCH,
                options = listOf(doneOption()),
                isClosing = true
            )
        }

        return when (option.nextNodeId) {
            NODE_APOLOGY -> buildApologyTurn(context)
            NODE_REASSURE -> buildReassuranceTurn(context)
            NODE_ASSISTANCE -> buildAssistanceTurn(context)
            NODE_INTRODUCE -> buildIntroduceTurn(context)
            NODE_OCCUPATION -> buildOccupationTurn(context)
            NODE_CASUAL_DISTRICT -> buildDistrictTurn(context)
            NODE_DIRECTIONS_OVERVIEW -> buildDirectionsTurn(context, specificLandmarkName = null)
            NODE_DIRECTIONS_LANDMARK -> buildDirectionsTurn(context, specificLandmarkName = option.payloadTag.ifBlank { null })
            NODE_FOLLOW_UP -> buildFollowUpTurn(context, option.tone)
            NODE_OPENING -> evaluateOpening(context)
            else -> buildDistrictTurn(context)
        }
    }

    private fun buildOpeningOptions(
        context: DialogueEvaluationContext,
        tone: NpcInteractionTone,
        memory: NpcMemorySnapshot?
    ): List<NpcDialogueOptionUi> {
        val distShort = context.currentDistrict.displayName
        val options = ArrayList<NpcDialogueOptionUi>(4)

        if (memory != null && (memory.socialStance == NpcSocialStance.FEARFUL_AVOIDANT || memory.tier.isNegative() || memory.hasUnresolvedIncident)) {
            if (memory.metrics.fear >= NpcRelationshipSocialSpec.FEAR_AVOIDANCE_THRESHOLD) {
                options.add(
                    NpcDialogueOptionUi(
                        id = OPTION_REASSURE,
                        label = "Easy — I'm calm, not here to scare you.",
                        category = DialogueTopicCategory.FOLLOW_UP,
                        tone = DialogueChoiceTone.EMPATHETIC,
                        nextNodeId = NODE_REASSURE
                    )
                )
            }
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_APOLOGIZE,
                    label = "Sorry about earlier — I didn't mean any trouble.",
                    category = DialogueTopicCategory.FOLLOW_UP,
                    tone = DialogueChoiceTone.EMPATHETIC,
                    nextNodeId = NODE_APOLOGY
                )
            )
            if (options.size < 3) {
                options.add(
                    NpcDialogueOptionUi(
                        id = OPTION_DIRECTIONS,
                        label = "Just looking for quick directions.",
                        category = DialogueTopicCategory.DIRECTIONS,
                        tone = DialogueChoiceTone.DIRECT,
                        nextNodeId = NODE_DIRECTIONS_OVERVIEW
                    )
                )
            }
            if (memory.tier != NpcRelationshipTier.HOSTILE && options.size < 3) {
                options.add(
                    NpcDialogueOptionUi(
                        id = OPTION_DISTRICT,
                        label = "How's $distShort holding up?",
                        category = DialogueTopicCategory.DISTRICT,
                        tone = DialogueChoiceTone.CURIOUS,
                        nextNodeId = NODE_CASUAL_DISTRICT
                    )
                )
            }
            options.add(farewellOption(tone))
            return options
        }

        val alreadyIntroduced = memory?.hasDiscussed(NpcMemoryTopics.INTRO) == true
        val introLabel = when {
            alreadyIntroduced && memory?.tier?.isPositive() == true ->
                "Good catching up — how's ${context.identity.occupation.lowercase()} life?"
            alreadyIntroduced ->
                "How's your day going as a ${context.identity.occupation}?"
            tone == NpcInteractionTone.BLUNT || tone == NpcInteractionTone.HURRIED ->
                "Quick intro — who are you?"
            tone == NpcInteractionTone.CAUTIOUS ->
                "Hi, I'm just exploring. Who might you be?"
            else ->
                "Nice to meet you — tell me about yourself."
        }

        options.add(
            NpcDialogueOptionUi(
                id = if (alreadyIntroduced) OPTION_OCCUPATION else OPTION_INTRODUCE,
                label = introLabel,
                category = if (alreadyIntroduced) DialogueTopicCategory.OCCUPATION else DialogueTopicCategory.INTRODUCTION,
                tone = if (tone == NpcInteractionTone.BLUNT) DialogueChoiceTone.DIRECT else DialogueChoiceTone.FRIENDLY,
                nextNodeId = if (alreadyIntroduced) NODE_OCCUPATION else NODE_INTRODUCE
            )
        )
        if (memory?.recognizedPlayer == true && memory.canOfferAssistance) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_ASSISTANCE,
                    label = "Got any local tips or advice for $distShort?",
                    category = DialogueTopicCategory.DISTRICT,
                    tone = DialogueChoiceTone.CURIOUS,
                    nextNodeId = NODE_ASSISTANCE
                )
            )
        } else {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_DISTRICT,
                    label = if (tone == NpcInteractionTone.BLUNT) "How's $distShort today?" else "Tell me about $distShort.",
                    category = DialogueTopicCategory.DISTRICT,
                    tone = DialogueChoiceTone.CURIOUS,
                    nextNodeId = NODE_CASUAL_DISTRICT
                )
            )
        }
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_DIRECTIONS,
                label = "Can you point me to a landmark?",
                category = DialogueTopicCategory.DIRECTIONS,
                tone = DialogueChoiceTone.DIRECT,
                nextNodeId = NODE_DIRECTIONS_OVERVIEW
            )
        )
        options.add(farewellOption(tone))
        return options
    }

    private fun buildAssistanceTurn(context: DialogueEvaluationContext): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val nearestLandmark = rankHelpfulLandmarks(context.landmarks, context.playerPosition).firstOrNull()?.name
        val variants = NpcDialogueLibrary.localAssistanceVariants(
            district = context.currentDistrict,
            id = id,
            tone = tone,
            nearestLandmarkName = nearestLandmark
        )
        val line = pickNonRepeating(
            "${id.identityId}_assist_${context.currentDistrict.name}",
            context.seed + context.turnIndex,
            variants
        )
        val options = ArrayList<NpcDialogueOptionUi>(3)
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_FOLLOWUP_WARM,
                label = "That's genuinely helpful — appreciate the tip!",
                category = DialogueTopicCategory.FOLLOW_UP,
                tone = DialogueChoiceTone.EMPATHETIC,
                nextNodeId = NODE_FOLLOW_UP
            )
        )
        if (!context.visitedNodeIds.contains(NODE_DIRECTIONS_OVERVIEW)) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_DIRECTIONS,
                    label = "Could you give me landmark directions too?",
                    category = DialogueTopicCategory.DIRECTIONS,
                    tone = DialogueChoiceTone.DIRECT,
                    nextNodeId = NODE_DIRECTIONS_OVERVIEW
                )
            )
        }
        options.add(farewellOption(tone))

        return DialogueTurnResult(
            nodeId = NODE_ASSISTANCE,
            speakerLine = line,
            mood = if (tone == NpcInteractionTone.BLUNT) DialogueMood.THOUGHTFUL else DialogueMood.WELCOMING,
            gesture = DialogueGesture.TALK,
            options = options,
            referencedLandmarkName = nearestLandmark,
            rapportDeltaChange = 1
        )
    }

    private fun buildReassuranceTurn(context: DialogueEvaluationContext): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val mem = context.memorySnapshot ?: NpcMemorySnapshot(identityId = id.identityId)
        val variants = NpcDialogueLibrary.reassuranceResponseVariants(id, tone, mem)
        val line = pickNonRepeating("${id.identityId}_reassure", context.seed + context.turnIndex, variants)
        val mood = if (mem.metrics.fear >= NpcRelationshipSocialSpec.FEAR_AVOIDANCE_THRESHOLD) {
            DialogueMood.GUARDED
        } else {
            DialogueMood.THOUGHTFUL
        }
        val options = ArrayList<NpcDialogueOptionUi>(3)
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_DISTRICT,
                label = "How's ${context.currentDistrict.displayName} feeling today?",
                category = DialogueTopicCategory.DISTRICT,
                tone = DialogueChoiceTone.FRIENDLY,
                nextNodeId = NODE_CASUAL_DISTRICT
            )
        )
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_DIRECTIONS,
                label = "Could you point me toward a nearby landmark?",
                category = DialogueTopicCategory.DIRECTIONS,
                tone = DialogueChoiceTone.DIRECT,
                nextNodeId = NODE_DIRECTIONS_OVERVIEW
            )
        )
        options.add(farewellOption(tone))
        return DialogueTurnResult(
            nodeId = NODE_REASSURE,
            speakerLine = line,
            mood = mood,
            gesture = DialogueGesture.TALK,
            options = options,
            rapportDeltaChange = 2
        )
    }

    private fun buildApologyTurn(context: DialogueEvaluationContext): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val mem = context.memorySnapshot ?: NpcMemorySnapshot(identityId = id.identityId)
        val line = NpcDialogueLibrary.apologyResponseLine(id, tone, mem)
        val mood = when {
            mem.tier == NpcRelationshipTier.HOSTILE -> DialogueMood.GUARDED
            mem.tier == NpcRelationshipTier.WARY -> DialogueMood.THOUGHTFUL
            else -> DialogueMood.ENGAGED
        }
        val options = ArrayList<NpcDialogueOptionUi>(3)
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_DISTRICT,
                label = "How's ${context.currentDistrict.displayName} been lately?",
                category = DialogueTopicCategory.DISTRICT,
                tone = DialogueChoiceTone.FRIENDLY,
                nextNodeId = NODE_CASUAL_DISTRICT
            )
        )
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_DIRECTIONS,
                label = "Could you point me to a nearby landmark?",
                category = DialogueTopicCategory.DIRECTIONS,
                tone = DialogueChoiceTone.DIRECT,
                nextNodeId = NODE_DIRECTIONS_OVERVIEW
            )
        )
        options.add(farewellOption(tone))

        return DialogueTurnResult(
            nodeId = NODE_APOLOGY,
            speakerLine = line,
            mood = mood,
            gesture = DialogueGesture.TALK,
            options = options,
            rapportDeltaChange = 2
        )
    }

    private fun buildIntroduceTurn(context: DialogueEvaluationContext): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val resident = NpcDialogueLibrary.importantResidentProfiles[id.identityId]
        val line = resident?.introLine ?: pickNonRepeating(
            "${id.identityId}_intro",
            context.seed + 17,
            NpcDialogueLibrary.introductionVariants(id, tone)
        )

        val mood = when (tone) {
            NpcInteractionTone.WARM -> DialogueMood.WELCOMING
            NpcInteractionTone.BLUNT -> DialogueMood.BRUSQUE
            NpcInteractionTone.HURRIED -> DialogueMood.IMPATIENT
            NpcInteractionTone.CAUTIOUS -> DialogueMood.ENGAGED
            NpcInteractionTone.COMPOSED -> DialogueMood.ENGAGED
        }
        val gesture = if (tone == NpcInteractionTone.HURRIED) DialogueGesture.CHECK_WATCH else DialogueGesture.TALK

        val options = ArrayList<NpcDialogueOptionUi>(4)
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_OCCUPATION,
                label = "What's it like being a ${id.occupation}?",
                category = DialogueTopicCategory.OCCUPATION,
                tone = DialogueChoiceTone.CURIOUS,
                nextNodeId = NODE_OCCUPATION
            )
        )
        if (!context.visitedNodeIds.contains(NODE_CASUAL_DISTRICT)) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_DISTRICT,
                    label = "How's ${context.currentDistrict.displayName} treating you?",
                    category = DialogueTopicCategory.DISTRICT,
                    tone = DialogueChoiceTone.FRIENDLY,
                    nextNodeId = NODE_CASUAL_DISTRICT
                )
            )
        }
        if (!context.visitedNodeIds.contains(NODE_DIRECTIONS_OVERVIEW)) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_DIRECTIONS,
                    label = "Any landmarks worth visiting nearby?",
                    category = DialogueTopicCategory.DIRECTIONS,
                    tone = DialogueChoiceTone.DIRECT,
                    nextNodeId = NODE_DIRECTIONS_OVERVIEW
                )
            )
        }
        options.add(farewellOption(tone))

        return DialogueTurnResult(
            nodeId = NODE_INTRODUCE,
            speakerLine = line,
            mood = mood,
            gesture = gesture,
            options = options,
            rapportDeltaChange = if (tone == NpcInteractionTone.CAUTIOUS || tone == NpcInteractionTone.WARM) 1 else 0
        )
    }

    private fun buildOccupationTurn(context: DialogueEvaluationContext): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val resident = NpcDialogueLibrary.importantResidentProfiles[id.identityId]
        val line = resident?.workInsight ?: NpcDialogueLibrary.occupationCommentary(
            archetype = id.archetype,
            occupation = id.occupation,
            tone = tone,
            seed = context.seed + context.turnIndex * 13
        )

        val options = ArrayList<NpcDialogueOptionUi>(4)
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_FOLLOWUP_WARM,
                label = "Sounds like real craft — respect the work.",
                category = DialogueTopicCategory.FOLLOW_UP,
                tone = DialogueChoiceTone.EMPATHETIC,
                nextNodeId = NODE_FOLLOW_UP
            )
        )
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_FOLLOWUP_DIRECT,
                label = "Got it — won't keep you from your shift.",
                category = DialogueTopicCategory.FOLLOW_UP,
                tone = DialogueChoiceTone.DIRECT,
                nextNodeId = NODE_FOLLOW_UP
            )
        )
        if (!context.visitedNodeIds.contains(NODE_DIRECTIONS_OVERVIEW)) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_DIRECTIONS,
                    label = "Before you go, need directions nearby.",
                    category = DialogueTopicCategory.DIRECTIONS,
                    tone = DialogueChoiceTone.DIRECT,
                    nextNodeId = NODE_DIRECTIONS_OVERVIEW
                )
            )
        }
        options.add(farewellOption(tone))

        val mood = when (tone) {
            NpcInteractionTone.WARM -> DialogueMood.WELCOMING
            NpcInteractionTone.BLUNT -> DialogueMood.THOUGHTFUL
            NpcInteractionTone.HURRIED -> DialogueMood.IMPATIENT
            else -> DialogueMood.ENGAGED
        }

        return DialogueTurnResult(
            nodeId = NODE_OCCUPATION,
            speakerLine = line,
            mood = mood,
            gesture = DialogueGesture.TALK,
            options = options,
            rapportDeltaChange = 1
        )
    }

    private fun buildDistrictTurn(context: DialogueEvaluationContext): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val resident = NpcDialogueLibrary.importantResidentProfiles[id.identityId]
        val line = if (resident != null && id.homeDistrict == context.currentDistrict) {
            resident.districtTake
        } else {
            NpcDialogueLibrary.districtCommentary(
                district = context.currentDistrict,
                tone = tone,
                seed = context.seed + context.turnIndex * 29
            )
        }

        val options = ArrayList<NpcDialogueOptionUi>(4)
        if (!context.visitedNodeIds.contains(NODE_OCCUPATION)) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_OCCUPATION,
                    label = "And what keeps you busy as a ${id.occupation}?",
                    category = DialogueTopicCategory.OCCUPATION,
                    tone = DialogueChoiceTone.CURIOUS,
                    nextNodeId = NODE_OCCUPATION
                )
            )
        }
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_FOLLOWUP_WARM,
                label = "Great atmosphere around here.",
                category = DialogueTopicCategory.CASUAL,
                tone = DialogueChoiceTone.FRIENDLY,
                nextNodeId = NODE_FOLLOW_UP
            )
        )
        if (!context.visitedNodeIds.contains(NODE_DIRECTIONS_OVERVIEW)) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_DIRECTIONS,
                    label = "Point me toward a landmark nearby.",
                    category = DialogueTopicCategory.DIRECTIONS,
                    tone = DialogueChoiceTone.DIRECT,
                    nextNodeId = NODE_DIRECTIONS_OVERVIEW
                )
            )
        }
        options.add(farewellOption(tone))

        val mood = if (tone == NpcInteractionTone.BLUNT) DialogueMood.BRUSQUE else DialogueMood.ENGAGED
        return DialogueTurnResult(
            nodeId = NODE_CASUAL_DISTRICT,
            speakerLine = line,
            mood = mood,
            gesture = DialogueGesture.LOOK_AROUND,
            options = options
        )
    }

    private fun buildFollowUpTurn(
        context: DialogueEvaluationContext,
        choiceTone: DialogueChoiceTone
    ): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val resident = NpcDialogueLibrary.importantResidentProfiles[id.identityId]

        val line = if (resident != null) {
            when (choiceTone) {
                DialogueChoiceTone.DIRECT -> resident.directFollowUp
                else -> resident.warmFollowUp
            }
        } else {
            NpcDialogueLibrary.followUpReaction(
                tone = tone,
                choiceTone = choiceTone,
                district = context.currentDistrict,
                seed = context.seed + context.turnIndex * 7
            )
        }

        val rapportShift = when {
            tone == NpcInteractionTone.BLUNT && choiceTone == DialogueChoiceTone.DIRECT -> 1
            tone == NpcInteractionTone.BLUNT && choiceTone == DialogueChoiceTone.FRIENDLY -> -1
            tone == NpcInteractionTone.WARM && (choiceTone == DialogueChoiceTone.FRIENDLY || choiceTone == DialogueChoiceTone.EMPATHETIC) -> 1
            tone == NpcInteractionTone.CAUTIOUS && choiceTone == DialogueChoiceTone.EMPATHETIC -> 1
            else -> 0
        }

        val mood = when {
            tone == NpcInteractionTone.BLUNT && choiceTone == DialogueChoiceTone.DIRECT -> DialogueMood.THOUGHTFUL
            tone == NpcInteractionTone.BLUNT -> DialogueMood.BRUSQUE
            tone == NpcInteractionTone.HURRIED -> DialogueMood.IMPATIENT
            rapportShift > 0 -> DialogueMood.WELCOMING
            else -> DialogueMood.ENGAGED
        }

        val options = ArrayList<NpcDialogueOptionUi>(3)
        if (!context.visitedNodeIds.contains(NODE_DIRECTIONS_OVERVIEW)) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_DIRECTIONS,
                    label = "Could you give me landmark directions?",
                    category = DialogueTopicCategory.DIRECTIONS,
                    tone = DialogueChoiceTone.DIRECT,
                    nextNodeId = NODE_DIRECTIONS_OVERVIEW
                )
            )
        }
        if (!context.visitedNodeIds.contains(NODE_INTRODUCE)) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_INTRODUCE,
                    label = "Wait — who did you say you were?",
                    category = DialogueTopicCategory.INTRODUCTION,
                    tone = DialogueChoiceTone.CURIOUS,
                    nextNodeId = NODE_INTRODUCE
                )
            )
        }
        options.add(farewellOption(tone))

        return DialogueTurnResult(
            nodeId = NODE_FOLLOW_UP,
            speakerLine = line,
            mood = mood,
            gesture = if (tone == NpcInteractionTone.HURRIED) DialogueGesture.CHECK_WATCH else DialogueGesture.TALK,
            options = options,
            rapportDeltaChange = rapportShift
        )
    }

    /**
     * Generates accurate real-world directions to a real WorldManager landmark, preserving
     * Phase 3.3.1 personality tone conventions while offering selectable alternate landmarks.
     */
    fun buildDirectionsTurn(
        context: DialogueEvaluationContext,
        specificLandmarkName: String?
    ): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val candidates = rankHelpfulLandmarks(context.landmarks, context.playerPosition)

        val chosen: WorldLandmark? = if (specificLandmarkName != null) {
            candidates.firstOrNull { it.name == specificLandmarkName } ?: candidates.firstOrNull()
        } else {
            if (candidates.isEmpty()) null
            else candidates[((context.seed + context.greetedCount + context.turnIndex) and 0x7FFFFFFF) % minOf(3, candidates.size)]
        }

        val msg = if (chosen != null) {
            val dx = chosen.position.x - context.playerPosition.x
            val dz = chosen.position.z - context.playerPosition.z
            val dist = sqrt(dx * dx + dz * dz).roundToInt()
            val compass = cardinalDirection(dx, dz)
            val flavor = NpcDialogueLibrary.landmarkFlavorNote(chosen.name)
            when (tone) {
                NpcInteractionTone.WARM ->
                    "Happy to help! ${chosen.name} is about ${dist}m $compass in ${chosen.district.displayName}. $flavor"
                NpcInteractionTone.BLUNT ->
                    "Quick answer: ${chosen.name}, roughly ${dist}m $compass in ${chosen.district.displayName}. Don't block the walk."
                NpcInteractionTone.HURRIED ->
                    "Head $compass for ${dist}m — ${chosen.name} is right in ${chosen.district.displayName}. Gotta keep moving."
                NpcInteractionTone.CAUTIOUS ->
                    "Um, I believe ${chosen.name} is about ${dist}m $compass toward ${chosen.district.displayName}. $flavor"
                NpcInteractionTone.COMPOSED ->
                    "${chosen.name} is about ${dist}m $compass of here in ${chosen.district.displayName}. $flavor"
            }
        } else {
            when (tone) {
                NpcInteractionTone.BLUNT -> "Keep straight on the main avenue. You'll figure it out."
                NpcInteractionTone.WARM -> "Happy to help! Follow the main sidewalk straight ahead toward Sunset Avenue."
                else -> "Follow the main sidewalk straight ahead — you'll reach Sunset Avenue shortly."
            }
        }

        val options = ArrayList<NpcDialogueOptionUi>(4)
        // Offer up to 2 alternate real landmarks so the player can genuinely ask about other destinations
        val alternates = candidates.filter { it.name != chosen?.name }.take(2)
        for (i in alternates.indices) {
            val alt = alternates[i]
            options.add(
                NpcDialogueOptionUi(
                    id = "${OPTION_DIRECTIONS_ALT_PREFIX}$i",
                    label = "How do I reach ${alt.name}?",
                    category = DialogueTopicCategory.DIRECTIONS,
                    tone = DialogueChoiceTone.CURIOUS,
                    nextNodeId = NODE_DIRECTIONS_LANDMARK,
                    payloadTag = alt.name
                )
            )
        }
        if (!context.visitedNodeIds.contains(NODE_CASUAL_DISTRICT) && options.size < 3) {
            options.add(
                NpcDialogueOptionUi(
                    id = OPTION_DISTRICT,
                    label = "What's ${context.currentDistrict.displayName} like?",
                    category = DialogueTopicCategory.DISTRICT,
                    tone = DialogueChoiceTone.FRIENDLY,
                    nextNodeId = NODE_CASUAL_DISTRICT
                )
            )
        }
        options.add(
            NpcDialogueOptionUi(
                id = OPTION_FAREWELL,
                label = "Thanks for the directions — see you!",
                category = DialogueTopicCategory.CLOSING,
                tone = DialogueChoiceTone.POLITE_EXIT,
                nextNodeId = NODE_CLOSING
            )
        )

        val mood = when (tone) {
            NpcInteractionTone.WARM -> DialogueMood.WELCOMING
            NpcInteractionTone.BLUNT -> DialogueMood.BRUSQUE
            NpcInteractionTone.HURRIED -> DialogueMood.IMPATIENT
            else -> DialogueMood.ENGAGED
        }

        return DialogueTurnResult(
            nodeId = if (specificLandmarkName != null) NODE_DIRECTIONS_LANDMARK else NODE_DIRECTIONS_OVERVIEW,
            speakerLine = msg,
            mood = mood,
            gesture = DialogueGesture.TALK,
            options = options,
            isClosing = false,
            isDirectionsResponse = true,
            referencedLandmarkName = chosen?.name
        )
    }

    private fun buildClosingTurn(
        context: DialogueEvaluationContext,
        fromDirections: Boolean
    ): DialogueTurnResult {
        val id = context.identity
        val tone = id.personality.interactionTone()
        val resident = NpcDialogueLibrary.importantResidentProfiles[id.identityId]
        val memory = context.memorySnapshot
        val relVariants = if (memory?.recognizedPlayer == true) {
            NpcDialogueLibrary.relationshipClosingVariants(id, tone, memory)
        } else {
            emptyList()
        }
        val relLine = if (relVariants.isNotEmpty()) {
            pickNonRepeating("${id.identityId}_relclose_${memory?.socialStance?.name}", context.seed + context.turnIndex, relVariants)
        } else {
            null
        }
        val line = relLine ?: resident?.closingLine ?: pickNonRepeating(
            "${id.identityId}_close",
            context.seed + context.turnIndex,
            NpcDialogueLibrary.closingVariants(id, tone, fromDirections)
        )
        val hostileOrBlunt = tone == NpcInteractionTone.BLUNT ||
            memory?.tier?.isNegative() == true ||
            memory?.socialStance == NpcSocialStance.FEARFUL_AVOIDANT
        return DialogueTurnResult(
            nodeId = NODE_CLOSING,
            speakerLine = line,
            mood = DialogueMood.FAREWELL,
            gesture = if (hostileOrBlunt) DialogueGesture.STAND_RELAXED else DialogueGesture.FAREWELL_WAVE,
            options = listOf(doneOption()),
            isClosing = true
        )
    }

    private fun farewellOption(tone: NpcInteractionTone): NpcDialogueOptionUi {
        val label = when (tone) {
            NpcInteractionTone.BLUNT, NpcInteractionTone.HURRIED -> "I'll let you get back to it."
            NpcInteractionTone.CAUTIOUS -> "Sorry to interrupt — take care."
            else -> "Good talking — take care!"
        }
        return NpcDialogueOptionUi(
            id = OPTION_FAREWELL,
            label = label,
            category = DialogueTopicCategory.CLOSING,
            tone = DialogueChoiceTone.POLITE_EXIT,
            nextNodeId = NODE_CLOSING
        )
    }

    private fun doneOption(): NpcDialogueOptionUi = NpcDialogueOptionUi(
        id = OPTION_DONE,
        label = "End Conversation",
        category = DialogueTopicCategory.CLOSING,
        tone = DialogueChoiceTone.POLITE_EXIT,
        nextNodeId = OPTION_DONE,
        endsConversation = true
    )

    private fun openingMoodFor(
        tone: NpcInteractionTone,
        rapportDelta: Int,
        memory: NpcMemorySnapshot? = null
    ): DialogueMood {
        if (memory?.recognizedPlayer == true) {
            if (memory.socialStance == NpcSocialStance.FEARFUL_AVOIDANT) return DialogueMood.GUARDED
            when (memory.tier) {
                NpcRelationshipTier.HOSTILE -> return DialogueMood.BRUSQUE
                NpcRelationshipTier.WARY -> return DialogueMood.GUARDED
                NpcRelationshipTier.TRUSTED_ALLY -> return DialogueMood.WELCOMING
                NpcRelationshipTier.FRIENDLY -> if (tone != NpcInteractionTone.BLUNT) return DialogueMood.WELCOMING
                else -> {}
            }
        }
        return when {
            tone == NpcInteractionTone.WARM || rapportDelta >= 2 -> DialogueMood.WELCOMING
            tone == NpcInteractionTone.BLUNT -> DialogueMood.BRUSQUE
            tone == NpcInteractionTone.HURRIED -> DialogueMood.IMPATIENT
            tone == NpcInteractionTone.CAUTIOUS -> DialogueMood.GUARDED
            else -> DialogueMood.ENGAGED
        }
    }

    private fun openingGestureFor(
        tone: NpcInteractionTone,
        memory: NpcMemorySnapshot? = null
    ): DialogueGesture {
        if (memory?.recognizedPlayer == true) {
            if (memory.socialStance == NpcSocialStance.FEARFUL_AVOIDANT) return DialogueGesture.LOOK_AROUND
            when (memory.tier) {
                NpcRelationshipTier.HOSTILE -> return DialogueGesture.STAND_RELAXED
                NpcRelationshipTier.WARY -> return DialogueGesture.LOOK_AROUND
                NpcRelationshipTier.TRUSTED_ALLY -> return DialogueGesture.WAVE
                NpcRelationshipTier.FRIENDLY -> if (tone != NpcInteractionTone.BLUNT) return DialogueGesture.WAVE
                else -> {}
            }
        }
        return when (tone) {
            NpcInteractionTone.WARM -> DialogueGesture.WAVE
            NpcInteractionTone.HURRIED -> DialogueGesture.CHECK_WATCH
            NpcInteractionTone.CAUTIOUS -> DialogueGesture.LOOK_AROUND
            NpcInteractionTone.BLUNT -> DialogueGesture.STAND_RELAXED
            NpcInteractionTone.COMPOSED -> DialogueGesture.WAVE
        }
    }

    private fun maxConversationTurns(
        personality: NpcPersonalityTraits,
        memory: NpcMemorySnapshot? = null
    ): Int {
        val base = when {
            personality.clampedPatience < 0.30f && personality.clampedAggression > 0.60f -> 3
            personality.clampedPatience < 0.38f -> 4
            else -> 7
        }
        val relBonus = when (memory?.tier) {
            NpcRelationshipTier.TRUSTED_ALLY -> 2
            NpcRelationshipTier.FRIENDLY -> 1
            NpcRelationshipTier.HOSTILE -> -1
            else -> 0
        }
        return (base + relBonus).coerceIn(2, 9)
    }

    private fun pickNonRepeating(key: String, baseSeed: Int, variants: List<String>): String {
        if (variants.isEmpty()) return ""
        if (variants.size == 1) return variants[0]
        val prevCursor = variantCursorByIdentity[key]
        val nextIdx = if (prevCursor == null) {
            (baseSeed and 0x7FFFFFFF) % variants.size
        } else {
            (prevCursor + 1) % variants.size
        }
        if (variantCursorByIdentity.size >= MAX_TRACKED_NPCS && !variantCursorByIdentity.containsKey(key)) {
            val oldest = variantCursorByIdentity.keys.firstOrNull()
            if (oldest != null) variantCursorByIdentity.remove(oldest)
        }
        variantCursorByIdentity[key] = nextIdx
        return variants[nextIdx]
    }

    private fun rankHelpfulLandmarks(
        landmarks: List<WorldLandmark>,
        playerPos: Vec3
    ): List<WorldLandmark> {
        val ranked = landmarks
            .map { lm -> lm to distXZ(playerPos.x, playerPos.z, lm.position.x, lm.position.z) }
            .filter { it.second in 28f..360f }
            .sortedBy { it.second }
            .map { it.first }
        return ranked.ifEmpty { landmarks }
    }

    private fun cardinalDirection(dx: Float, dz: Float): String {
        val angleDeg = (Math.toDegrees(atan2(dx.toDouble(), (-dz).toDouble())) + 360.0) % 360.0
        return when {
            angleDeg < 22.5 || angleDeg >= 337.5 -> "North"
            angleDeg < 67.5 -> "Northeast"
            angleDeg < 112.5 -> "East"
            angleDeg < 157.5 -> "Southeast"
            angleDeg < 202.5 -> "South"
            angleDeg < 247.5 -> "Southwest"
            angleDeg < 292.5 -> "West"
            else -> "Northwest"
        }
    }

    private fun distXZ(ax: Float, az: Float, bx: Float, bz: Float): Float {
        val dx = ax - bx
        val dz = az - bz
        return sqrt(dx * dx + dz * dz)
    }
}
