package com.example.game.npc

import java.util.Locale

/**
 * High-level interpreted action produced offline from a player's recognized speech transcript.
 */
enum class SpokenIntentAction {
    SELECT_OPTION,
    CANCEL_LISTENING,
    REPLAY_NPC_LINE,
    SWITCH_TO_TEXT,
    END_CONVERSATION,
    ECHO_REJECTED,
    UNRECOGNIZED
}

/**
 * Deterministic interpretation result mapping spoken player words onto existing branching dialogue
 * options, voice conversation commands, echo-rejection guards, or personality clarification.
 */
data class SpokenInterpretationResult(
    val action: SpokenIntentAction,
    val transcript: String,
    val matchedOption: NpcDialogueOptionUi? = null,
    val confidence: Float = 0f,
    val clarificationPrompt: String = "",
    val reason: String = ""
)

/**
 * Phase 3.3.5-B 100% Offline Spoken Response Interpreter:
 * - Zero cloud/LLM/paid APIs; pure deterministic Kotlin running in < 1 ms per turn
 * - Filters speaker-bleed self-echo against the NPC's currently spoken line
 * - Supports natural voice commands (cancel, repeat, switch to text, goodbye)
 * - Maps free-form spoken player responses onto the active branching dialogue options using
 *   topic intent keywords, lexical overlap, dynamic entity matching (NPC occupation, district,
 *   real landmark names), ordinal cues, and 4-axis NPC personality tie-breaking
 */
object NpcSpokenResponseInterpreter {

    private val stopWords: Set<String> = setOf(
        "a", "an", "the", "is", "are", "was", "were", "am", "be", "been",
        "to", "of", "in", "on", "at", "for", "with", "about", "from",
        "i", "me", "my", "you", "your", "we", "our", "it", "this", "that",
        "and", "or", "but", "so", "just", "please", "can", "could", "would",
        "do", "does", "did", "have", "has", "im", "id", "ive", "uh", "um"
    )

    private val ordinalPatterns: List<Pair<Int, List<String>>> = listOf(
        0 to listOf("option one", "option 1", "number one", "number 1", "first option", "first one", "first", "one", "1"),
        1 to listOf("option two", "option 2", "number two", "number 2", "second option", "second one", "second", "two", "2"),
        2 to listOf("option three", "option 3", "number three", "number 3", "third option", "third one", "third", "three", "3"),
        3 to listOf("option four", "option 4", "number four", "number 4", "fourth option", "fourth one", "fourth", "four", "4")
    )

    fun interpret(
        candidates: List<String>,
        session: NpcDialogueSession,
        npcPersonality: NpcPersonalityTraits? = null,
        currentDistrictName: String = session.homeDistrictName
    ): SpokenInterpretationResult {
        val cleanedCandidates = candidates
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val tone = npcPersonality?.interactionTone() ?: NpcInteractionTone.COMPOSED
        val hasDirections = session.options.any { it.category == DialogueTopicCategory.DIRECTIONS }

        if (cleanedCandidates.isEmpty()) {
            return SpokenInterpretationResult(
                action = SpokenIntentAction.UNRECOGNIZED,
                transcript = "",
                confidence = 0f,
                clarificationPrompt = NpcVoiceConversationSpec.clarificationPromptFor(tone, hasDirections),
                reason = "empty_transcript"
            )
        }

        val primaryRaw = cleanedCandidates.first()

        // 1. Barrier #3 — Self-Echo Rejection: reject transcripts that mirror the NPC's own line
        if (isSelfEchoOfNpcLine(primaryRaw, session.message)) {
            return SpokenInterpretationResult(
                action = SpokenIntentAction.ECHO_REJECTED,
                transcript = primaryRaw,
                confidence = 0f,
                reason = "npc_self_echo_rejected"
            )
        }

        // 2. Explicit Voice Control Commands (Cancel, Replay, Switch to Text)
        for (raw in cleanedCandidates) {
            val norm = normalizePhrase(raw)
            if (matchesCommandPhrase(norm, NpcVoiceConversationSpec.cancelListeningCommands)) {
                return SpokenInterpretationResult(
                    action = SpokenIntentAction.CANCEL_LISTENING,
                    transcript = raw,
                    confidence = 0.98f,
                    reason = "voice_cancel_command"
                )
            }
            if (matchesCommandPhrase(norm, NpcVoiceConversationSpec.replayNpcLineCommands)) {
                return SpokenInterpretationResult(
                    action = SpokenIntentAction.REPLAY_NPC_LINE,
                    transcript = raw,
                    confidence = 0.96f,
                    reason = "voice_replay_command"
                )
            }
            if (matchesCommandPhrase(norm, NpcVoiceConversationSpec.switchToTextModeCommands)) {
                return SpokenInterpretationResult(
                    action = SpokenIntentAction.SWITCH_TO_TEXT,
                    transcript = raw,
                    confidence = 0.96f,
                    reason = "voice_switch_text_command"
                )
            }
        }

        val options = session.options

        // 3. Explicit Goodbye / End Conversation command -> prefer natural farewell option if present
        for (raw in cleanedCandidates) {
            val norm = normalizePhrase(raw)
            if (matchesCommandPhrase(norm, NpcVoiceConversationSpec.endConversationCommands)) {
                val closingOpt = options.firstOrNull {
                    it.id == NpcDialogueEngine.OPTION_FAREWELL ||
                        it.id == NpcDialogueEngine.OPTION_DONE ||
                        it.category == DialogueTopicCategory.CLOSING
                }
                return if (closingOpt != null) {
                    SpokenInterpretationResult(
                        action = SpokenIntentAction.SELECT_OPTION,
                        transcript = raw,
                        matchedOption = closingOpt,
                        confidence = 0.94f,
                        reason = "voice_farewell_option"
                    )
                } else {
                    SpokenInterpretationResult(
                        action = SpokenIntentAction.END_CONVERSATION,
                        transcript = raw,
                        confidence = 0.94f,
                        reason = "voice_end_conversation"
                    )
                }
            }
        }

        if (options.isEmpty()) {
            return SpokenInterpretationResult(
                action = SpokenIntentAction.UNRECOGNIZED,
                transcript = primaryRaw,
                confidence = 0f,
                clarificationPrompt = NpcVoiceConversationSpec.clarificationPromptFor(tone, hasDirections),
                reason = "no_active_options"
            )
        }

        // 4. Ordinal Option Selection ("option one", "second", etc.)
        for (raw in cleanedCandidates) {
            val norm = normalizePhrase(raw)
            val ordIndex = matchOrdinalIndex(norm)
            if (ordIndex != null && ordIndex in options.indices) {
                return SpokenInterpretationResult(
                    action = SpokenIntentAction.SELECT_OPTION,
                    transcript = raw,
                    matchedOption = options[ordIndex],
                    confidence = NpcVoiceConversationSpec.ORDINAL_SELECTION_CONFIDENCE,
                    reason = "ordinal_selection_${ordIndex + 1}"
                )
            }
        }

        // 5. Score every active branching dialogue option across all n-best hypotheses
        val scores = FloatArray(options.size)
        val bestTranscriptForOption = Array(options.size) { primaryRaw }

        val npcOccupationTokens = meaningfulTokens(session.occupation)
        val npcDistrictTokens = meaningfulTokens("${session.homeDistrictName} $currentDistrictName")

        for (rankIdx in cleanedCandidates.indices) {
            val raw = cleanedCandidates[rankIdx]
            val norm = normalizePhrase(raw)
            if (norm.isEmpty()) continue
            val tokens = meaningfulTokens(norm)
            val rankPenalty = rankIdx * NpcVoiceConversationSpec.N_BEST_RANK_DECAY

            for (optIdx in options.indices) {
                val opt = options[optIdx]
                val rawScore = scoreOptionAgainstUtterance(
                    normUtterance = norm,
                    utteranceTokens = tokens,
                    option = opt,
                    npcOccupationTokens = npcOccupationTokens,
                    npcDistrictTokens = npcDistrictTokens,
                    tone = tone
                )
                val adjusted = (rawScore - rankPenalty).coerceAtLeast(0f)
                if (adjusted > scores[optIdx]) {
                    scores[optIdx] = adjusted
                    bestTranscriptForOption[optIdx] = raw
                }
            }
        }

        // Find top-1 and top-2 options
        var bestIdx = -1
        var bestScore = 0f
        var secondIdx = -1
        var secondScore = 0f
        for (i in options.indices) {
            val s = scores[i]
            if (s > bestScore) {
                secondScore = bestScore
                secondIdx = bestIdx
                bestScore = s
                bestIdx = i
            } else if (s > secondScore) {
                secondScore = s
                secondIdx = i
            }
        }

        // Personality tie-break when top two options are within AMBIGUITY_TIE_MARGIN
        if (bestIdx >= 0 && secondIdx >= 0 && (bestScore - secondScore) <= NpcVoiceConversationSpec.AMBIGUITY_TIE_MARGIN) {
            val b1 = personalityPreferenceBonus(options[bestIdx], tone)
            val b2 = personalityPreferenceBonus(options[secondIdx], tone)
            if (secondScore + b2 > bestScore + b1) {
                bestIdx = secondIdx
                bestScore = (secondScore + b2).coerceAtMost(1f)
            } else {
                bestScore = (bestScore + b1).coerceAtMost(1f)
            }
        }

        if (bestIdx >= 0 && bestScore >= NpcVoiceConversationSpec.MIN_ACCEPT_CONFIDENCE) {
            val chosen = options[bestIdx]
            return SpokenInterpretationResult(
                action = SpokenIntentAction.SELECT_OPTION,
                transcript = bestTranscriptForOption[bestIdx],
                matchedOption = chosen,
                confidence = bestScore.coerceIn(0f, 1f),
                reason = "branch_intent_match:${chosen.id}"
            )
        }

        return SpokenInterpretationResult(
            action = SpokenIntentAction.UNRECOGNIZED,
            transcript = primaryRaw,
            confidence = bestScore,
            clarificationPrompt = NpcVoiceConversationSpec.clarificationPromptFor(tone, hasDirections),
            reason = "below_confidence_threshold"
        )
    }

    /**
     * Checks whether a recognized transcript is actually speaker-bleed self-echo of the NPC's own spoken line.
     */
    fun isSelfEchoOfNpcLine(transcript: String, npcSpokenLine: String): Boolean {
        val tNorm = normalizePhrase(transcript)
        val nNorm = normalizePhrase(npcSpokenLine)
        if (tNorm.isEmpty() || nNorm.isEmpty()) return false
        val tWords = tNorm.split(' ').filter { it.isNotEmpty() }
        if (tWords.size < NpcVoiceConversationSpec.SELF_ECHO_MIN_WORD_COUNT) return false
        if (nNorm.contains(tNorm)) return true
        val nWordSet = nNorm.split(' ').filter { it.isNotEmpty() }.toHashSet()
        if (nWordSet.isEmpty()) return false
        val overlapCount = tWords.count { it in nWordSet }
        val overlapRatio = overlapCount.toFloat() / tWords.size.toFloat()
        return overlapRatio >= NpcVoiceConversationSpec.SELF_ECHO_OVERLAP_REJECT_THRESHOLD
    }

    private fun scoreOptionAgainstUtterance(
        normUtterance: String,
        utteranceTokens: Set<String>,
        option: NpcDialogueOptionUi,
        npcOccupationTokens: Set<String>,
        npcDistrictTokens: Set<String>,
        tone: NpcInteractionTone
    ): Float {
        val normLabel = normalizePhrase(option.label)
        if (normUtterance == normLabel) {
            return NpcVoiceConversationSpec.EXACT_LABEL_BONUS
        }

        var score = 0f

        // A. Topic intent keyword matching from portable spec
        var bestRuleHit = 0f
        for (rule in NpcVoiceConversationSpec.topicIntentRules) {
            val optionMatchesRule = option.id in rule.optionIds ||
                (option.id.startsWith(NpcDialogueEngine.OPTION_DIRECTIONS_ALT_PREFIX) && rule.topicKey == "DIRECTIONS") ||
                option.category in rule.categories
            if (!optionMatchesRule) continue

            var keywordHits = 0
            var strongPhraseHit = false
            for (kw in rule.keywords) {
                if (kw.contains(' ')) {
                    if (normUtterance.contains(kw)) {
                        strongPhraseHit = true
                        keywordHits += 2
                    }
                } else {
                    if (kw in utteranceTokens || normUtterance.split(' ').any { it == kw }) {
                        keywordHits += 1
                    }
                }
            }
            if (keywordHits > 0) {
                val baseHit = if (strongPhraseHit) {
                    (0.84f + (keywordHits - 2).coerceAtLeast(0) * 0.08f).coerceAtMost(1.0f)
                } else {
                    (0.68f + (keywordHits - 1) * 0.14f).coerceAtMost(0.95f)
                }
                // Boost exact option-ID rule match over broad category match
                val specificity = if (option.id in rule.optionIds) 1.0f else 0.78f
                bestRuleHit = maxOf(bestRuleHit, baseHit * specificity)
            }
        }
        score += bestRuleHit * NpcVoiceConversationSpec.INTENT_KEYWORD_WEIGHT

        // B. Lexical overlap with option label tokens
        val labelTokens = meaningfulTokens(normLabel)
        if (utteranceTokens.isNotEmpty() && labelTokens.isNotEmpty()) {
            val shared = utteranceTokens.count { u ->
                u in labelTokens || labelTokens.any { l -> l.length >= 4 && u.length >= 4 && (l.startsWith(u) || u.startsWith(l)) }
            }
            if (shared > 0) {
                val recall = shared.toFloat() / minOf(utteranceTokens.size, labelTokens.size).toFloat()
                score += recall.coerceIn(0f, 1f) * NpcVoiceConversationSpec.LEXICAL_OVERLAP_WEIGHT
            }
        }

        // C. Dynamic entity matching: real landmarks (payloadTag), NPC occupation, and district name
        var entityBonus = 0f
        if (option.payloadTag.isNotBlank()) {
            val normTag = normalizePhrase(option.payloadTag)
            val tagTokens = meaningfulTokens(normTag)
            if (normUtterance.contains(normTag)) {
                entityBonus = 1.0f
            } else if (tagTokens.isNotEmpty()) {
                val hits = tagTokens.count { it in utteranceTokens }
                if (hits > 0) {
                    entityBonus = maxOf(entityBonus, (0.60f + 0.40f * (hits.toFloat() / tagTokens.size.toFloat())).coerceAtMost(0.98f))
                }
            }
        }
        if (option.category == DialogueTopicCategory.OCCUPATION && npcOccupationTokens.isNotEmpty()) {
            val hits = npcOccupationTokens.count { it in utteranceTokens }
            if (hits > 0) {
                entityBonus = maxOf(entityBonus, 0.85f)
            }
        }
        if (option.category == DialogueTopicCategory.DISTRICT && npcDistrictTokens.isNotEmpty()) {
            val hits = npcDistrictTokens.count { it in utteranceTokens }
            if (hits > 0) {
                entityBonus = maxOf(entityBonus, 0.82f)
            }
        }
        score += entityBonus * NpcVoiceConversationSpec.ENTITY_MATCH_WEIGHT

        // Mild natural personality alignment for ambiguous conversational turns
        if (score >= 0.25f) {
            score += personalityPreferenceBonus(option, tone) * 0.4f
        }

        return score.coerceIn(0f, 1f)
    }

    private fun personalityPreferenceBonus(
        option: NpcDialogueOptionUi,
        tone: NpcInteractionTone
    ): Float {
        val bonus = NpcVoiceConversationSpec.PERSONALITY_TIE_BREAK_BONUS
        return when (tone) {
            NpcInteractionTone.WARM -> when (option.tone) {
                DialogueChoiceTone.FRIENDLY, DialogueChoiceTone.EMPATHETIC -> bonus
                else -> 0f
            }
            NpcInteractionTone.BLUNT, NpcInteractionTone.HURRIED -> when (option.tone) {
                DialogueChoiceTone.DIRECT, DialogueChoiceTone.POLITE_EXIT -> bonus
                else -> 0f
            }
            NpcInteractionTone.CAUTIOUS -> when (option.tone) {
                DialogueChoiceTone.EMPATHETIC, DialogueChoiceTone.CURIOUS -> bonus
                else -> 0f
            }
            NpcInteractionTone.COMPOSED -> when (option.tone) {
                DialogueChoiceTone.CURIOUS, DialogueChoiceTone.FRIENDLY -> bonus * 0.6f
                else -> 0f
            }
        }
    }

    private fun matchesCommandPhrase(normUtterance: String, phrases: List<String>): Boolean {
        if (normUtterance.isEmpty()) return false
        for (phrase in phrases) {
            if (normUtterance == phrase) return true
            if (phrase.contains(' ') && normUtterance.contains(phrase)) return true
            val words = normUtterance.split(' ')
            if (words.size <= 3 && phrase in words) return true
        }
        return false
    }

    private fun matchOrdinalIndex(normUtterance: String): Int? {
        for ((index, patterns) in ordinalPatterns) {
            for (p in patterns) {
                if (normUtterance == p) return index
            }
        }
        return null
    }

    internal fun normalizePhrase(raw: String): String {
        val sb = StringBuilder(raw.length)
        var lastWasSpace = true
        for (ch in raw.lowercase(Locale.ROOT)) {
            when {
                ch.isLetterOrDigit() -> {
                    sb.append(ch)
                    lastWasSpace = false
                }
                ch == '\'' || ch == '\u2019' -> {
                    // Collapse contractions ("didn't" -> "didnt", "won't" -> "wont")
                }
                else -> {
                    if (!lastWasSpace) {
                        sb.append(' ')
                        lastWasSpace = true
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    private fun meaningfulTokens(raw: String): Set<String> {
        val norm = normalizePhrase(raw)
        if (norm.isEmpty()) return emptySet()
        return norm.split(' ')
            .filter { it.length >= 2 && it !in stopWords }
            .toHashSet()
    }
}
