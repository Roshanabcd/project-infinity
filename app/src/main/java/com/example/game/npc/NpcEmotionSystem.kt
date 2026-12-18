package com.example.game.npc

import com.example.game.math.Vec3
import com.example.game.player.AnimationState
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase 3.3.3 Offline NPC Emotion, Facial Expression, Eye Contact, Blink & Gesture Controller.
 *
 * Responsibilities:
 * - Evaluates personality- and behavior-driven transitions across all 6 emotions
 *   (Happiness, Sadness, Anger, Fear, Surprise, Neutral) with smooth exponential blending & decay
 * - Synchronizes conversation gestures & emotional reactions with Phase 3.3.2 branching dialogue turns
 * - Generates natural, randomized blinking, subtle eye-contact iris gaze, and organic head micro-movements
 * - Computes strictly clamped facial expression uniforms and safe anatomical upper-body posture overlays
 *   (LOD-gated for NEAR_HIGH NPCs so distant crowds remain ultra-lightweight on mobile GPUs)
 */
class NpcEmotionSystem {

    companion object {
        const val BLINK_DURATION_SEC = 0.165f
        const val MAX_EYE_GAZE_U = 0.011f
        const val MAX_EYE_GAZE_V = 0.006f
        const val MAX_HEAD_ROLL_DEG = 12f
        const val MAX_SPINE_PITCH_DEG = 8f
        const val MAX_CHEST_PITCH_DEG = 9f
        const val MAX_CHEST_YAW_DEG = 10f
        const val MAX_ARM_ACCENT_DEG = 14f
    }

    /**
     * Triggers an immediate context- and personality-modulated emotional reaction during gameplay.
     */
    fun applyGameplayStimulus(
        npc: NpcInstance,
        stimulus: NpcEmotionalStimulus,
        severity: Float = 1.0f,
        memorySnapshot: NpcMemorySnapshot? = null
    ) {
        val p = npc.identity.personality
        val sev = severity.coerceIn(0.15f, 1.0f)

        when (stimulus) {
            NpcEmotionalStimulus.VEHICLE_IMPACT -> {
                val intensity = (0.82f + (1f - p.clampedConfidence) * 0.18f) * sev
                setEmotionTarget(npc, NpcEmotion.FEAR, intensity, holdSec = 4.6f)
                triggerGesture(npc, NpcBodyGesture.DEFENSIVE_RECOIL, 1.45f)
            }

            NpcEmotionalStimulus.ONCOMING_VEHICLE,
            NpcEmotionalStimulus.THREAT_INTERRUPTED -> {
                if (p.clampedConfidence < 0.68f) {
                    val fearLevel = (0.72f + (1f - p.clampedConfidence) * 0.28f) * sev
                    setEmotionTarget(npc, NpcEmotion.FEAR, fearLevel, holdSec = 4.2f)
                    triggerGesture(npc, NpcBodyGesture.STEP_BACK_STARTLED, 1.2f)
                } else {
                    val shockLevel = (0.68f + p.clampedAggression * 0.22f) * sev
                    setEmotionTarget(npc, NpcEmotion.SURPRISE, shockLevel, holdSec = 2.4f)
                    triggerGesture(npc, NpcBodyGesture.STEP_BACK_STARTLED, 1.0f)
                }
            }

            NpcEmotionalStimulus.VEHICLE_HORN -> {
                when {
                    p.clampedAggression >= 0.62f && p.clampedConfidence >= 0.45f -> {
                        val anger = (0.58f + p.clampedAggression * 0.34f) * sev
                        setEmotionTarget(npc, NpcEmotion.ANGER, anger, holdSec = 4.5f)
                        triggerGesture(npc, NpcBodyGesture.EMPHATIC_TALK, 1.5f)
                    }
                    p.clampedConfidence < 0.44f -> {
                        val fear = (0.58f + (1f - p.clampedConfidence) * 0.32f) * sev
                        setEmotionTarget(npc, NpcEmotion.FEAR, fear, holdSec = 3.8f)
                        triggerGesture(npc, NpcBodyGesture.STEP_BACK_STARTLED, 1.15f)
                    }
                    else -> {
                        setEmotionTarget(npc, NpcEmotion.SURPRISE, 0.66f * sev, holdSec = 2.2f)
                        triggerGesture(npc, NpcBodyGesture.LOOK_CURIOUS, 1.4f)
                    }
                }
            }

            NpcEmotionalStimulus.PLAYER_SPRINT_CLOSE -> {
                when {
                    p.clampedAggression >= 0.58f || p.clampedPatience < 0.32f -> {
                        val anger = (0.52f + p.clampedAggression * 0.32f) * sev
                        setEmotionTarget(npc, NpcEmotion.ANGER, anger, holdSec = 3.8f)
                        triggerGesture(npc, NpcBodyGesture.EMPHATIC_TALK, 1.25f)
                    }
                    p.clampedConfidence < 0.42f -> {
                        val fear = (0.48f + (1f - p.clampedConfidence) * 0.32f) * sev
                        setEmotionTarget(npc, NpcEmotion.FEAR, fear, holdSec = 3.0f)
                        triggerGesture(npc, NpcBodyGesture.DEFENSIVE_RECOIL, 1.1f)
                    }
                    else -> {
                        setEmotionTarget(npc, NpcEmotion.SURPRISE, 0.52f * sev, holdSec = 2.0f)
                        triggerGesture(npc, NpcBodyGesture.STEP_BACK_STARTLED, 0.95f)
                    }
                }
            }

            NpcEmotionalStimulus.PLAYER_CALM_APPROACH -> {
                val tier = if (memorySnapshot?.recognizedPlayer == true) memorySnapshot.tier else null
                val stance = if (memorySnapshot?.recognizedPlayer == true) memorySnapshot.socialStance else null
                when {
                    stance == NpcSocialStance.FEARFUL_AVOIDANT -> {
                        val fear = (0.58f + (memorySnapshot?.metrics?.fear ?: 45f) / 100f * 0.34f).coerceIn(0.50f, 0.94f)
                        setEmotionTarget(npc, NpcEmotion.FEAR, fear, holdSec = 4.4f)
                        triggerGesture(npc, NpcBodyGesture.DEFENSIVE_RECOIL, 1.35f)
                    }
                    tier == NpcRelationshipTier.HOSTILE -> {
                        val anger = (0.64f + p.clampedAggression * 0.24f) * sev
                        setEmotionTarget(npc, NpcEmotion.ANGER, anger, holdSec = 4.6f)
                        triggerGesture(npc, NpcBodyGesture.EMPHATIC_TALK, 1.4f)
                    }
                    tier == NpcRelationshipTier.WARY -> {
                        val emo = if ((memorySnapshot?.metrics?.fear ?: 0f) >= 34f || p.clampedConfidence < 0.48f) {
                            NpcEmotion.FEAR
                        } else {
                            NpcEmotion.SURPRISE
                        }
                        setEmotionTarget(npc, emo, 0.54f * sev, holdSec = 3.8f)
                        triggerGesture(npc, NpcBodyGesture.LOOK_CURIOUS, 1.35f)
                    }
                    tier == NpcRelationshipTier.TRUSTED_ALLY -> {
                        val happy = (0.72f + p.clampedFriendliness * 0.22f) * sev
                        setEmotionTarget(npc, NpcEmotion.HAPPINESS, happy, holdSec = 5.2f)
                        triggerGesture(npc, NpcBodyGesture.WARM_WAVE, 1.6f)
                    }
                    tier == NpcRelationshipTier.FRIENDLY -> {
                        val happy = (0.58f + p.clampedFriendliness * 0.26f) * sev
                        setEmotionTarget(npc, NpcEmotion.HAPPINESS, happy, holdSec = 4.6f)
                        triggerGesture(npc, NpcBodyGesture.WARM_WAVE, 1.45f)
                    }
                    p.clampedFriendliness >= 0.54f && p.clampedAggression < 0.62f -> {
                        val happy = (0.45f + p.clampedFriendliness * 0.35f) * sev
                        setEmotionTarget(npc, NpcEmotion.HAPPINESS, happy, holdSec = 4.2f)
                        triggerGesture(npc, NpcBodyGesture.WARM_WAVE, 1.4f)
                    }
                    p.clampedAggression >= 0.68f -> {
                        setEmotionTarget(npc, NpcEmotion.ANGER, 0.34f * sev, holdSec = 2.8f)
                        triggerGesture(npc, NpcBodyGesture.LOOK_CURIOUS, 1.1f)
                    }
                    p.clampedConfidence < 0.38f -> {
                        setEmotionTarget(npc, NpcEmotion.SURPRISE, 0.36f * sev, holdSec = 2.0f)
                        triggerGesture(npc, NpcBodyGesture.LOOK_CURIOUS, 1.3f)
                    }
                    else -> {
                        setEmotionTarget(npc, NpcEmotion.NEUTRAL, 0.15f, holdSec = 1.5f)
                        triggerGesture(npc, NpcBodyGesture.RELAXED_LISTEN, 1.2f)
                    }
                }
            }

            NpcEmotionalStimulus.RED_LIGHT_WAIT_LONG -> {
                when {
                    p.clampedPatience < 0.40f && p.clampedAggression >= 0.45f -> {
                        setEmotionTarget(npc, NpcEmotion.ANGER, 0.48f * sev, holdSec = 3.6f)
                        triggerGesture(npc, NpcBodyGesture.CHECK_WATCH_IMPATIENT, 2.0f)
                    }
                    p.clampedPatience < 0.48f -> {
                        setEmotionTarget(npc, NpcEmotion.SADNESS, 0.38f * sev, holdSec = 4.0f)
                        triggerGesture(npc, NpcBodyGesture.SLUMP_DEJECTED, 2.1f)
                    }
                    else -> {
                        setEmotionTarget(npc, NpcEmotion.NEUTRAL, 0.10f, holdSec = 2.0f)
                    }
                }
            }

            NpcEmotionalStimulus.PLEASANT_ACTIVITY -> {
                if (p.clampedFriendliness >= 0.48f) {
                    val happy = (0.34f + p.clampedFriendliness * 0.30f) * sev
                    setEmotionTarget(npc, NpcEmotion.HAPPINESS, happy, holdSec = 5.0f)
                } else if (p.clampedPatience >= 0.65f && p.clampedConfidence < 0.45f) {
                    // Quiet contemplative / slightly wistful bench or waterfront moment
                    setEmotionTarget(npc, NpcEmotion.SADNESS, 0.28f * sev, holdSec = 4.5f)
                }
            }

            else -> {
                // Conversation stimuli are handled with richer context via applyDialogueTurn()
            }
        }
    }

    /**
     * Synchronizes NPC emotion, intensity, facial expression targets, and body gesture
     * with a Phase 3.3.2 branching dialogue turn and the player's conversational tone.
     */
    fun applyDialogueTurn(
        npc: NpcInstance,
        turn: DialogueTurnResult,
        choiceTone: DialogueChoiceTone?,
        rapportDelta: Int,
        isOpening: Boolean,
        memorySnapshot: NpcMemorySnapshot? = null
    ): Pair<NpcEmotion, NpcBodyGesture> {
        val p = npc.identity.personality
        val tone = p.interactionTone()
        val relTier = if (memorySnapshot?.recognizedPlayer == true) memorySnapshot.tier else null
        val relStance = if (memorySnapshot?.recognizedPlayer == true) memorySnapshot.socialStance else null

        val resolvedEmotion: NpcEmotion
        val resolvedIntensity: Float
        val resolvedGesture: NpcBodyGesture

        when {
            turn.nodeId == NpcDialogueEngine.NODE_REASSURE -> {
                if ((memorySnapshot?.metrics?.fear ?: 0f) >= NpcRelationshipSocialSpec.FEAR_AVOIDANCE_THRESHOLD) {
                    resolvedEmotion = NpcEmotion.SURPRISE
                    resolvedIntensity = 0.36f
                    resolvedGesture = NpcBodyGesture.LOOK_CURIOUS
                } else {
                    resolvedEmotion = NpcEmotion.HAPPINESS
                    resolvedIntensity = 0.52f
                    resolvedGesture = NpcBodyGesture.NOD_AGREE
                }
            }

            turn.nodeId == NpcDialogueEngine.NODE_ASSISTANCE -> {
                resolvedEmotion = NpcEmotion.HAPPINESS
                resolvedIntensity = (0.62f + p.clampedFriendliness * 0.24f).coerceIn(0.55f, 0.92f)
                resolvedGesture = NpcBodyGesture.OPEN_TALK
            }

            turn.nodeId == NpcDialogueEngine.NODE_APOLOGY -> {
                if (relTier == NpcRelationshipTier.HOSTILE) {
                    resolvedEmotion = NpcEmotion.ANGER
                    resolvedIntensity = 0.42f
                    resolvedGesture = NpcBodyGesture.LOOK_CURIOUS
                } else if (relTier == NpcRelationshipTier.WARY) {
                    resolvedEmotion = NpcEmotion.NEUTRAL
                    resolvedIntensity = 0.22f
                    resolvedGesture = NpcBodyGesture.NOD_AGREE
                } else {
                    resolvedEmotion = NpcEmotion.HAPPINESS
                    resolvedIntensity = 0.56f
                    resolvedGesture = NpcBodyGesture.NOD_AGREE
                }
            }

            isOpening && relTier == NpcRelationshipTier.HOSTILE -> {
                resolvedEmotion = NpcEmotion.ANGER
                resolvedIntensity = (0.68f + p.clampedAggression * 0.24f).coerceIn(0.60f, 0.94f)
                resolvedGesture = NpcBodyGesture.EMPHATIC_TALK
            }

            isOpening && relStance == NpcSocialStance.FEARFUL_AVOIDANT -> {
                resolvedEmotion = NpcEmotion.FEAR
                resolvedIntensity = (0.58f + (memorySnapshot?.metrics?.fear ?: 45f) / 100f * 0.32f).coerceIn(0.52f, 0.92f)
                resolvedGesture = NpcBodyGesture.DEFENSIVE_RECOIL
            }

            isOpening && relTier == NpcRelationshipTier.TRUSTED_ALLY -> {
                resolvedEmotion = NpcEmotion.HAPPINESS
                resolvedIntensity = (0.70f + p.clampedFriendliness * 0.22f).coerceIn(0.64f, 0.95f)
                resolvedGesture = NpcBodyGesture.WARM_WAVE
            }

            turn.isClosing && turn.mood == DialogueMood.IMPATIENT -> {
                if (p.clampedAggression >= 0.50f) {
                    resolvedEmotion = NpcEmotion.ANGER
                    resolvedIntensity = (0.58f + p.clampedAggression * 0.28f).coerceIn(0.45f, 0.90f)
                    resolvedGesture = NpcBodyGesture.CHECK_WATCH_IMPATIENT
                } else {
                    resolvedEmotion = NpcEmotion.SADNESS
                    resolvedIntensity = 0.46f
                    resolvedGesture = NpcBodyGesture.SLUMP_DEJECTED
                }
            }

            turn.isClosing -> {
                if (tone == NpcInteractionTone.WARM || rapportDelta > 0) {
                    resolvedEmotion = NpcEmotion.HAPPINESS
                    resolvedIntensity = (0.56f + p.clampedFriendliness * 0.26f).coerceIn(0.45f, 0.88f)
                    resolvedGesture = NpcBodyGesture.FAREWELL_WAVE
                } else if (tone == NpcInteractionTone.CAUTIOUS && rapportDelta < 0) {
                    resolvedEmotion = NpcEmotion.SADNESS
                    resolvedIntensity = 0.44f
                    resolvedGesture = NpcBodyGesture.SLUMP_DEJECTED
                } else if (tone == NpcInteractionTone.BLUNT && rapportDelta < 0) {
                    resolvedEmotion = NpcEmotion.ANGER
                    resolvedIntensity = 0.42f
                    resolvedGesture = NpcBodyGesture.CHECK_WATCH_IMPATIENT
                } else {
                    resolvedEmotion = NpcEmotion.NEUTRAL
                    resolvedIntensity = 0.20f
                    resolvedGesture = if (turn.gesture == DialogueGesture.FAREWELL_WAVE) {
                        NpcBodyGesture.FAREWELL_WAVE
                    } else {
                        NpcBodyGesture.NOD_AGREE
                    }
                }
            }

            turn.mood == DialogueMood.WELCOMING -> {
                resolvedEmotion = NpcEmotion.HAPPINESS
                resolvedIntensity = (0.58f + p.clampedFriendliness * 0.30f + (rapportDelta * 0.08f))
                    .coerceIn(0.45f, 0.94f)
                resolvedGesture = when {
                    isOpening -> NpcBodyGesture.WARM_WAVE
                    choiceTone == DialogueChoiceTone.EMPATHETIC -> NpcBodyGesture.NOD_AGREE
                    else -> NpcBodyGesture.OPEN_TALK
                }
            }

            turn.mood == DialogueMood.BRUSQUE -> {
                if (choiceTone == DialogueChoiceTone.FRIENDLY && tone == NpcInteractionTone.BLUNT) {
                    // Blunt NPC visibly irritated by overly chatty tone
                    resolvedEmotion = NpcEmotion.ANGER
                    resolvedIntensity = (0.58f + p.clampedAggression * 0.28f).coerceIn(0.45f, 0.90f)
                    resolvedGesture = NpcBodyGesture.EMPHATIC_TALK
                } else {
                    resolvedEmotion = NpcEmotion.ANGER
                    resolvedIntensity = (0.42f + p.clampedAggression * 0.26f).coerceIn(0.35f, 0.78f)
                    resolvedGesture = if (isOpening) NpcBodyGesture.CHECK_WATCH_IMPATIENT else NpcBodyGesture.EMPHATIC_TALK
                }
            }

            turn.mood == DialogueMood.IMPATIENT -> {
                if (p.clampedAggression >= 0.48f) {
                    resolvedEmotion = NpcEmotion.ANGER
                    resolvedIntensity = (0.46f + (1f - p.clampedPatience) * 0.32f).coerceIn(0.38f, 0.82f)
                } else {
                    resolvedEmotion = NpcEmotion.SADNESS
                    resolvedIntensity = (0.38f + (1f - p.clampedPatience) * 0.24f).coerceIn(0.30f, 0.68f)
                }
                resolvedGesture = NpcBodyGesture.CHECK_WATCH_IMPATIENT
            }

            turn.mood == DialogueMood.GUARDED -> {
                if (isOpening && p.clampedConfidence < 0.38f) {
                    resolvedEmotion = NpcEmotion.FEAR
                    resolvedIntensity = (0.42f + (1f - p.clampedConfidence) * 0.28f).coerceIn(0.34f, 0.72f)
                    resolvedGesture = NpcBodyGesture.LOOK_CURIOUS
                } else {
                    resolvedEmotion = NpcEmotion.SURPRISE
                    resolvedIntensity = (0.44f + (1f - p.clampedConfidence) * 0.24f).coerceIn(0.32f, 0.72f)
                    resolvedGesture = NpcBodyGesture.LOOK_CURIOUS
                }
            }

            turn.mood == DialogueMood.THOUGHTFUL -> {
                if (choiceTone == DialogueChoiceTone.DIRECT && tone != NpcInteractionTone.BLUNT) {
                    resolvedEmotion = NpcEmotion.SADNESS
                    resolvedIntensity = 0.42f
                    resolvedGesture = NpcBodyGesture.SLUMP_DEJECTED
                } else if (rapportDelta > 0) {
                    resolvedEmotion = NpcEmotion.HAPPINESS
                    resolvedIntensity = 0.44f
                    resolvedGesture = NpcBodyGesture.NOD_AGREE
                } else {
                    resolvedEmotion = NpcEmotion.NEUTRAL
                    resolvedIntensity = 0.26f
                    resolvedGesture = NpcBodyGesture.SHRUG_UNSURE
                }
            }

            else -> {
                // ENGAGED turns vary organically with player's chosen tone and NPC personality
                when {
                    choiceTone == DialogueChoiceTone.EMPATHETIC || choiceTone == DialogueChoiceTone.FRIENDLY -> {
                        resolvedEmotion = NpcEmotion.HAPPINESS
                        resolvedIntensity = (0.44f + p.clampedFriendliness * 0.30f).coerceIn(0.35f, 0.82f)
                        resolvedGesture = if (choiceTone == DialogueChoiceTone.EMPATHETIC) {
                            NpcBodyGesture.NOD_AGREE
                        } else {
                            NpcBodyGesture.OPEN_TALK
                        }
                    }
                    choiceTone == DialogueChoiceTone.CURIOUS && turn.nodeId == NpcDialogueEngine.NODE_CASUAL_DISTRICT -> {
                        resolvedEmotion = if (p.clampedConfidence < 0.50f) NpcEmotion.SURPRISE else NpcEmotion.HAPPINESS
                        resolvedIntensity = 0.48f
                        resolvedGesture = NpcBodyGesture.LOOK_CURIOUS
                    }
                    choiceTone == DialogueChoiceTone.DIRECT && p.clampedFriendliness >= 0.65f && p.clampedConfidence < 0.55f -> {
                        // Warm, sensitive NPC feels a little brushed off by abrupt directness
                        resolvedEmotion = NpcEmotion.SADNESS
                        resolvedIntensity = 0.46f
                        resolvedGesture = NpcBodyGesture.SLUMP_DEJECTED
                    }
                    turn.isDirectionsResponse -> {
                        resolvedEmotion = if (p.clampedFriendliness >= 0.50f) NpcEmotion.HAPPINESS else NpcEmotion.NEUTRAL
                        resolvedIntensity = if (p.clampedFriendliness >= 0.50f) 0.52f else 0.22f
                        resolvedGesture = NpcBodyGesture.OPEN_TALK
                    }
                    else -> {
                        resolvedEmotion = if (isOpening && p.clampedFriendliness >= 0.55f) {
                            NpcEmotion.HAPPINESS
                        } else {
                            NpcEmotion.NEUTRAL
                        }
                        resolvedIntensity = if (resolvedEmotion == NpcEmotion.HAPPINESS) 0.46f else 0.22f
                        resolvedGesture = mapDialogueGesture(turn.gesture)
                    }
                }
            }
        }

        val holdSec = if (turn.isClosing) 3.2f else 8.0f
        setEmotionTarget(npc, resolvedEmotion, resolvedIntensity, holdSec)
        triggerGesture(npc, resolvedGesture, resolvedGesture.defaultDurationSec)
        return resolvedEmotion to resolvedGesture
    }

    /**
     * Zero-allocation ambient social emotion/gesture trigger called from [NpcBehaviorSystem].
     */
    fun applySocialDirective(npc: NpcInstance, directive: NpcSocialDirective) {
        if (directive.emotion == NpcEmotion.NEUTRAL && directive.gesture == NpcBodyGesture.NONE) return
        val holdSec = maxOf(directive.holdDurationSec + 1.8f, 3.2f)
        setEmotionTarget(npc, directive.emotion, directive.emotionIntensity, holdSec)
        if (directive.gesture != NpcBodyGesture.NONE) {
            triggerGesture(npc, directive.gesture, directive.gesture.defaultDurationSec)
        }
    }

    /**
     * Direct emotion target setter with defensive finite clamping and smooth transition initiation.
     */
    fun setEmotionTarget(
        npc: NpcInstance,
        emotion: NpcEmotion,
        intensity: Float,
        holdSec: Float = emotion.defaultHoldSec
    ) {
        val es = npc.emotionState
        val clamped = if (intensity.isFinite()) intensity.coerceIn(0f, 1f) else 0f
        val safeHold = if (holdSec.isFinite()) holdSec.coerceIn(0f, 30f) else emotion.defaultHoldSec

        if (es.targetEmotion != emotion) {
            es.targetEmotion = emotion
            es.emotionTransitionAlpha = 0f
        }
        es.targetIntensity = if (emotion == NpcEmotion.NEUTRAL) clamped.coerceAtMost(0.25f) else clamped
        es.holdTimerSec = safeHold
        // Immediate logical state reflects the new dominant emotion cleanly when intensity is meaningful
        if (emotion != NpcEmotion.NEUTRAL && clamped >= 0.22f) {
            es.emotion = emotion
        } else if (emotion == NpcEmotion.NEUTRAL) {
            es.emotion = NpcEmotion.NEUTRAL
        }
    }

    /**
     * Triggers a synchronized body gesture on the NPC with bounded duration.
     */
    fun triggerGesture(
        npc: NpcInstance,
        gesture: NpcBodyGesture,
        durationSec: Float = gesture.defaultDurationSec
    ) {
        val es = npc.emotionState
        es.activeGesture = gesture
        es.gestureTimerSec = 0f
        es.gesturePhaseSec = 0f
        es.gestureDurationSec = if (durationSec.isFinite()) durationSec.coerceIn(0f, 8f) else gesture.defaultDurationSec
    }

    /**
     * Advances emotional transitions, decay, natural blinking, eye contact, head micro-movements,
     * facial shader parameters, and safe posture overlays for one active NPC.
     *
     * Mobile optimization: full facial/blink/micro-gaze/posture evaluation runs ONLY for NEAR_HIGH
     * or currently conversing NPCs; MID/FAR NPCs run only lightweight scalar emotion decay.
     */
    fun updateNpc(
        npc: NpcInstance,
        dt: Float,
        playerPos: Vec3,
        playerInVehicle: Boolean,
        voiceLipSyncAmplitude: Float? = null
    ) {
        if (!npc.active) return
        val safeDt = dt.coerceIn(0f, 0.1f)
        if (safeDt <= 0f) return

        val es = npc.emotionState
        val personality = npc.identity.personality

        // 1. Advance gesture timer
        if (es.activeGesture != NpcBodyGesture.NONE) {
            es.gestureTimerSec += safeDt
            es.gesturePhaseSec += safeDt
            if (es.gestureDurationSec > 0f && es.gestureTimerSec >= es.gestureDurationSec) {
                es.activeGesture = if (npc.isInteractingWithPlayer) {
                    NpcBodyGesture.RELAXED_LISTEN
                } else {
                    NpcBodyGesture.NONE
                }
                es.gestureTimerSec = 0f
                es.gestureDurationSec = if (npc.isInteractingWithPlayer) 2.6f else 0f
            }
        }

        // 2. Smooth emotion transition & natural decay back toward personality baseline
        if (es.holdTimerSec > 0f) {
            es.holdTimerSec = (es.holdTimerSec - safeDt).coerceAtLeast(0f)
        } else if (!npc.isInteractingWithPlayer) {
            val warmBaseline = personality.clampedFriendliness >= 0.78f && personality.clampedAggression < 0.35f
            val baseEmotion = if (warmBaseline) NpcEmotion.HAPPINESS else NpcEmotion.NEUTRAL
            val baseIntensity = if (warmBaseline) 0.20f else 0f
            val decayRate = es.emotion.decayRatePerSec * (0.85f + personality.clampedConfidence * 0.30f)

            if (es.targetEmotion != baseEmotion) {
                es.targetIntensity = (es.targetIntensity - decayRate * safeDt).coerceAtLeast(0f)
                if (es.targetIntensity <= 0.14f) {
                    es.targetEmotion = baseEmotion
                    es.targetIntensity = baseIntensity
                    es.emotion = baseEmotion
                }
            } else {
                es.targetIntensity = approach(es.targetIntensity, baseIntensity, decayRate * safeDt)
            }
        }

        val blendFactor = 1f - exp(-safeDt * 4.8f)
        es.intensity = (es.intensity + (es.targetIntensity - es.intensity) * blendFactor).coerceIn(0f, 1f)
        es.emotionTransitionAlpha = (es.emotionTransitionAlpha + safeDt * 3.2f).coerceIn(0f, 1f)
        if (es.intensity < 0.10f && es.targetEmotion == NpcEmotion.NEUTRAL) {
            es.emotion = NpcEmotion.NEUTRAL
        }

        // LOD gate: skip facial shader, blink, micro-gaze, and posture math for distant crowds
        val needsFullDetail = npc.lodLevel == NpcLodLevel.NEAR_HIGH || npc.isInteractingWithPlayer
        if (!needsFullDetail) {
            es.blinkAmount = 0f
            es.eyeContactStrength = 0f
            es.smoothedHeadYawDeg *= 0.85f
            es.smoothedHeadPitchDeg *= 0.85f
            es.smoothedHeadRollDeg *= 0.85f
            es.spinePitchDeg *= 0.85f
            es.chestPitchDeg *= 0.85f
            es.chestYawDeg *= 0.85f
            es.armAccentDeg *= 0.85f
            return
        }

        // 3. Natural eyelid blinking (randomized intervals, smooth rapid close & open)
        updateNaturalBlinking(es, safeDt)

        // 4. Micro-motion clock & natural eye-contact / glance rhythm
        es.microMotionClockSec = (es.microMotionClockSec + safeDt) % 628.3185f
        updateEyeContactAndHeadMotion(npc, es, safeDt, playerPos, playerInVehicle)

        // 5. Compute smooth target facial expression parameters & interpolate
        updateFacialExpressionTargets(npc, es, safeDt, voiceLipSyncAmplitude)

        // 6. Compute strictly clamped anatomical posture overlay & interpolate
        updatePostureOverlay(npc, es, safeDt)
    }

    private fun updateNaturalBlinking(es: NpcEmotionState, dt: Float) {
        if (es.blinkPhaseSec >= 0f) {
            es.blinkPhaseSec += dt
            val t = es.blinkPhaseSec / BLINK_DURATION_SEC
            if (t >= 1f) {
                es.blinkPhaseSec = -1f
                es.blinkAmount = 0f
                es.completedBlinkCount++
                val rateMul = es.emotion.blinkRateMultiplier.coerceIn(0.45f, 1.6f)
                // Occasional natural double-blink (~12% chance) or standard 2.5..5.6s interval
                val isDouble = es.nextUnitRand() < 0.12f
                es.nextBlinkIntervalSec = if (isDouble) {
                    0.26f + es.nextUnitRand() * 0.14f
                } else {
                    ((2.5f + es.nextUnitRand() * 3.1f) / rateMul).coerceIn(1.4f, 7.2f)
                }
                es.blinkTimerSec = 0f
            } else {
                // Fast eyelid close (first 38%), smooth gentle open (remaining 62%)
                val raw = if (t < 0.38f) {
                    val u = t / 0.38f
                    u * u * (3f - 2f * u)
                } else {
                    val u = (t - 0.38f) / 0.62f
                    1f - u * u * (3f - 2f * u)
                }
                // Suppress deep closure slightly during peak SURPRISE
                val surpriseCap = if (es.emotion == NpcEmotion.SURPRISE && es.intensity > 0.55f) 0.55f else 1.0f
                es.blinkAmount = (raw * surpriseCap).coerceIn(0f, 1f)
            }
        } else {
            es.blinkTimerSec += dt
            if (es.blinkTimerSec >= es.nextBlinkIntervalSec) {
                es.blinkPhaseSec = 0f
                es.blinkAmount = 0f
            }
        }
    }

    private fun updateEyeContactAndHeadMotion(
        npc: NpcInstance,
        es: NpcEmotionState,
        dt: Float,
        playerPos: Vec3,
        playerInVehicle: Boolean
    ) {
        val p = npc.identity.personality
        es.microGazeTimerSec += dt
        if (es.microGazeTimerSec >= es.nextGazeShiftSec) {
            es.microGazeTimerSec = 0f
            es.nextGazeShiftSec = 1.6f + es.nextUnitRand() * 2.4f
            // Shy/sad/guarded NPCs break direct eye contact subtly more often than confident/warm ones
            val shyBreak = (1f - p.clampedConfidence) * 0.65f +
                if (es.emotion == NpcEmotion.SADNESS || es.emotion == NpcEmotion.FEAR) 0.45f else 0f
            val shouldGlanceAway = es.nextUnitRand() < shyBreak.coerceIn(0.12f, 0.78f)
            if (shouldGlanceAway) {
                val side = if (es.nextUnitRand() < 0.5f) -1f else 1f
                es.microGazeYawOffsetDeg = side * (4f + es.nextUnitRand() * 8f)
                es.microGazePitchOffsetDeg = if (es.emotion == NpcEmotion.SADNESS) {
                    5f + es.nextUnitRand() * 4f
                } else {
                    (es.nextUnitRand() - 0.5f) * 6f
                }
            } else {
                es.microGazeYawOffsetDeg = (es.nextUnitRand() - 0.5f) * 3.0f
                es.microGazePitchOffsetDeg = (es.nextUnitRand() - 0.5f) * 2.4f
            }
        }

        // Compute direct eye-contact strength toward player
        val dx = playerPos.x - npc.x
        val dz = playerPos.z - npc.z
        val dist = sqrt(dx * dx + dz * dz)
        val facingPlayer = !playerInVehicle && (npc.isInteractingWithPlayer || dist < 6.5f) &&
            npc.state != NpcBehaviorState.FLEE_DANGER && npc.state != NpcBehaviorState.RECOVER_IMPACT

        val desiredContact = when {
            npc.isInteractingWithPlayer -> (0.72f + p.clampedConfidence * 0.24f).coerceIn(0.55f, 0.98f)
            facingPlayer -> (1f - (dist / 6.5f)).coerceIn(0f, 1f) * (0.45f + p.clampedFriendliness * 0.35f)
            else -> 0f
        }
        val contactAlpha = 1f - exp(-dt * 4.5f)
        es.eyeContactStrength = (es.eyeContactStrength + (desiredContact - es.eyeContactStrength) * contactAlpha)
            .coerceIn(0f, 1f)

        // Subtle emotion & gesture head tilt + listening nod / head shake
        val clock = es.microMotionClockSec
        val gestureWave = if (es.gestureDurationSec > 0.1f) {
            val gProg = (es.gestureTimerSec / es.gestureDurationSec).coerceIn(0f, 1f)
            sin(gProg * Math.PI.toFloat())
        } else {
            0f
        }

        var targetRoll = when (es.emotion) {
            NpcEmotion.HAPPINESS -> sin(clock * 1.1f) * 2.5f + 2.8f * es.intensity
            NpcEmotion.SADNESS -> -4.5f * es.intensity
            NpcEmotion.SURPRISE -> 3.2f * es.intensity
            NpcEmotion.ANGER -> -2.2f * es.intensity
            NpcEmotion.FEAR -> -3.0f * es.intensity
            NpcEmotion.NEUTRAL -> sin(clock * 0.7f) * 1.2f
        }
        var targetNodPitch = when (es.emotion) {
            NpcEmotion.SADNESS -> 7.5f * es.intensity
            NpcEmotion.ANGER -> 2.8f * es.intensity
            NpcEmotion.SURPRISE -> -4.5f * es.intensity
            NpcEmotion.FEAR -> -2.5f * es.intensity
            NpcEmotion.HAPPINESS -> -1.5f * es.intensity
            NpcEmotion.NEUTRAL -> 0f
        }
        var targetYawAccent = 0f

        when (es.activeGesture) {
            NpcBodyGesture.NOD_AGREE -> {
                targetNodPitch += sin(es.gesturePhaseSec * 6.8f) * 6.5f * gestureWave
            }
            NpcBodyGesture.LOOK_CURIOUS -> {
                targetRoll += 6.0f * gestureWave
                targetYawAccent += sin(es.gesturePhaseSec * 2.4f) * 5.0f * gestureWave
            }
            NpcBodyGesture.SHRUG_UNSURE -> {
                targetRoll += 5.5f * gestureWave
                targetNodPitch -= 2.0f * gestureWave
            }
            NpcBodyGesture.EMPHATIC_TALK -> {
                targetNodPitch += sin(es.gesturePhaseSec * 5.4f) * 4.2f * gestureWave
            }
            NpcBodyGesture.OPEN_TALK -> {
                targetNodPitch += sin(es.gesturePhaseSec * 3.8f) * 2.8f * gestureWave
                targetRoll += sin(es.gesturePhaseSec * 2.1f) * 2.4f * gestureWave
            }
            NpcBodyGesture.SLUMP_DEJECTED -> {
                targetNodPitch += 5.5f * gestureWave
                targetRoll -= 3.5f * gestureWave
            }
            NpcBodyGesture.RELAXED_LISTEN -> {
                if (npc.isInteractingWithPlayer) {
                    targetNodPitch += sin(clock * 1.8f) * 2.2f
                    targetRoll += sin(clock * 0.9f) * 1.8f
                }
            }
            else -> {}
        }

        val desiredHeadYaw = (npc.headLookYawDeg + es.microGazeYawOffsetDeg * 0.45f + targetYawAccent)
            .coerceIn(-46f, 46f)
        val desiredHeadPitch = (npc.headLookPitchDeg + es.microGazePitchOffsetDeg * 0.35f + targetNodPitch)
            .coerceIn(-20f, 20f)
        val desiredHeadRoll = targetRoll.coerceIn(-MAX_HEAD_ROLL_DEG, MAX_HEAD_ROLL_DEG)

        // Smooth critically-damped interpolation so head motion never snaps
        val headAlpha = 1f - exp(-dt * 6.5f)
        es.smoothedHeadYawDeg = (es.smoothedHeadYawDeg + (desiredHeadYaw - es.smoothedHeadYawDeg) * headAlpha)
            .coerceIn(-46f, 46f)
        es.smoothedHeadPitchDeg = (es.smoothedHeadPitchDeg + (desiredHeadPitch - es.smoothedHeadPitchDeg) * headAlpha)
            .coerceIn(-20f, 20f)
        es.smoothedHeadRollDeg = (es.smoothedHeadRollDeg + (desiredHeadRoll - es.smoothedHeadRollDeg) * headAlpha)
            .coerceIn(-MAX_HEAD_ROLL_DEG, MAX_HEAD_ROLL_DEG)

        // Eye-socket iris UV shift tracks residual angle toward player for convincing eye contact
        val residualYaw = (npc.headLookYawDeg - es.smoothedHeadYawDeg * 0.65f) + es.microGazeYawOffsetDeg * 0.35f
        val residualPitch = (npc.headLookPitchDeg - es.smoothedHeadPitchDeg * 0.60f) + es.microGazePitchOffsetDeg * 0.30f
        val gazeScale = if (es.eyeContactStrength > 0.1f) es.eyeContactStrength else 0.35f
        val targetGazeU = (residualYaw / 38f * MAX_EYE_GAZE_U * gazeScale).coerceIn(-MAX_EYE_GAZE_U, MAX_EYE_GAZE_U)
        val targetGazeV = (residualPitch / 26f * MAX_EYE_GAZE_V * gazeScale).coerceIn(-MAX_EYE_GAZE_V, MAX_EYE_GAZE_V)

        val eyeAlpha = 1f - exp(-dt * 11.0f)
        es.eyeGazeU = (es.eyeGazeU + (targetGazeU - es.eyeGazeU) * eyeAlpha).coerceIn(-MAX_EYE_GAZE_U, MAX_EYE_GAZE_U)
        es.eyeGazeV = (es.eyeGazeV + (targetGazeV - es.eyeGazeV) * eyeAlpha).coerceIn(-MAX_EYE_GAZE_V, MAX_EYE_GAZE_V)
    }

    private fun updateFacialExpressionTargets(
        npc: NpcInstance,
        es: NpcEmotionState,
        dt: Float,
        voiceLipSyncAmplitude: Float? = null
    ) {
        val k = es.intensity.coerceIn(0f, 1f)

        var targetSmile = 0f
        var targetBrowHeight = 0f
        var targetBrowFurrow = 0f
        var targetEyeWiden = 0f
        var targetMouthOpen = 0f

        when (es.emotion) {
            NpcEmotion.NEUTRAL -> {
                targetSmile = 0.04f * k
                targetBrowHeight = 0f
                targetBrowFurrow = 0f
                targetEyeWiden = 0f
                targetMouthOpen = 0f
            }
            NpcEmotion.HAPPINESS -> {
                targetSmile = 0.92f * k
                targetBrowHeight = 0.34f * k
                targetBrowFurrow = -0.08f * k
                targetEyeWiden = -0.18f * k // warm smiling cheek squint
                targetMouthOpen = 0.18f * k
            }
            NpcEmotion.SADNESS -> {
                targetSmile = -0.78f * k
                targetBrowHeight = -0.20f * k
                targetBrowFurrow = -0.82f * k // inner eyebrows upturned in empathy/sadness
                targetEyeWiden = -0.22f * k
                targetMouthOpen = 0.05f * k
            }
            NpcEmotion.ANGER -> {
                targetSmile = -0.68f * k
                targetBrowHeight = -0.58f * k
                targetBrowFurrow = 0.95f * k // furrowed inward brow
                targetEyeWiden = -0.26f * k
                targetMouthOpen = 0.14f * k
            }
            NpcEmotion.FEAR -> {
                targetSmile = -0.56f * k
                targetBrowHeight = 0.72f * k
                targetBrowFurrow = -0.64f * k
                targetEyeWiden = 0.88f * k
                targetMouthOpen = 0.56f * k
            }
            NpcEmotion.SURPRISE -> {
                targetSmile = 0.08f * k
                targetBrowHeight = 0.96f * k
                targetBrowFurrow = -0.14f * k
                targetEyeWiden = 0.95f * k
                targetMouthOpen = 0.74f * k
            }
        }

        // Speech lip articulation synchronized with live offline voice playback when conversing,
        // falling back to natural gentle cadence during Text mode or ambient social chat
        val speechTarget = if (npc.isInteractingWithPlayer && voiceLipSyncAmplitude != null) {
            voiceLipSyncAmplitude.coerceIn(0f, 0.55f)
        } else {
            val isSpeaking = (npc.isInteractingWithPlayer && npc.interactionTimerSec < 2.25f) ||
                npc.animState == AnimationState.NPC_TALK
            if (isSpeaking) {
                val cadence = 0.5f + 0.5f * sin(es.microMotionClockSec * 11.5f) *
                    (0.65f + 0.35f * sin(es.microMotionClockSec * 4.7f))
                (0.14f + cadence * 0.34f).coerceIn(0f, 0.52f)
            } else {
                0f
            }
        }
        val speechAlpha = 1f - exp(-dt * 14f)
        es.speechEnvelope = (es.speechEnvelope + (speechTarget - es.speechEnvelope) * speechAlpha).coerceIn(0f, 0.55f)
        targetMouthOpen = maxOf(targetMouthOpen, es.speechEnvelope).coerceIn(0f, 1f)

        val faceAlpha = 1f - exp(-dt * 7.5f)
        es.smileCurve = (es.smileCurve + (targetSmile - es.smileCurve) * faceAlpha).coerceIn(-1f, 1f)
        es.browHeight = (es.browHeight + (targetBrowHeight - es.browHeight) * faceAlpha).coerceIn(-1f, 1f)
        es.browFurrow = (es.browFurrow + (targetBrowFurrow - es.browFurrow) * faceAlpha).coerceIn(-1f, 1f)
        es.eyeWiden = (es.eyeWiden + (targetEyeWiden - es.eyeWiden) * faceAlpha).coerceIn(-0.45f, 1f)
        es.mouthOpen = (es.mouthOpen + (targetMouthOpen - es.mouthOpen) * faceAlpha).coerceIn(0f, 1f)
    }

    private fun updatePostureOverlay(
        npc: NpcInstance,
        es: NpcEmotionState,
        dt: Float
    ) {
        val k = es.intensity.coerceIn(0f, 1f)
        val isSeated = npc.state == NpcBehaviorState.SIT || npc.animState == AnimationState.NPC_SIT_IDLE

        var targetSpine = when (es.emotion) {
            NpcEmotion.HAPPINESS -> -2.2f * k // slightly open, upright posture
            NpcEmotion.SADNESS -> 5.4f * k    // gentle downcast slump
            NpcEmotion.ANGER -> 2.8f * k      // firm forward lean
            NpcEmotion.FEAR -> 4.2f * k       // defensive hunch
            NpcEmotion.SURPRISE -> -3.8f * k  // brief lean back
            NpcEmotion.NEUTRAL -> 0f
        }
        var targetChestPitch = when (es.emotion) {
            NpcEmotion.HAPPINESS -> -1.8f * k
            NpcEmotion.SADNESS -> 4.6f * k
            NpcEmotion.ANGER -> 3.4f * k
            NpcEmotion.FEAR -> 3.8f * k
            NpcEmotion.SURPRISE -> -4.2f * k
            NpcEmotion.NEUTRAL -> 0f
        }
        var targetChestYaw = 0f
        var targetArmAccent = 0f

        val gWave = if (es.gestureDurationSec > 0.1f) {
            val p = (es.gestureTimerSec / es.gestureDurationSec).coerceIn(0f, 1f)
            sin(p * Math.PI.toFloat())
        } else {
            0f
        }

        when (es.activeGesture) {
            NpcBodyGesture.OPEN_TALK -> {
                targetChestYaw += sin(es.gesturePhaseSec * 2.5f) * 5.0f * gWave
                targetArmAccent += (5.0f + sin(es.gesturePhaseSec * 4.2f) * 4.5f) * gWave
            }
            NpcBodyGesture.EMPHATIC_TALK -> {
                targetChestPitch += 3.0f * gWave
                targetArmAccent += (8.0f + sin(es.gesturePhaseSec * 5.5f) * 4.0f) * gWave
            }
            NpcBodyGesture.SHRUG_UNSURE -> {
                targetArmAccent += 10.5f * gWave
                targetChestPitch -= 2.0f * gWave
            }
            NpcBodyGesture.STEP_BACK_STARTLED,
            NpcBodyGesture.DEFENSIVE_RECOIL -> {
                targetSpine -= 4.0f * gWave
                targetArmAccent -= 9.0f * gWave
            }
            NpcBodyGesture.SLUMP_DEJECTED -> {
                targetSpine += 3.0f * gWave
                targetChestPitch += 3.5f * gWave
            }
            else -> {}
        }

        // Reduce lower-spine tilt when seated so bench alignment remains exact
        if (isSeated) {
            targetSpine *= 0.45f
            targetChestYaw *= 0.65f
        }

        val clampedSpine = targetSpine.coerceIn(-MAX_SPINE_PITCH_DEG, MAX_SPINE_PITCH_DEG)
        val clampedChestPitch = targetChestPitch.coerceIn(-MAX_CHEST_PITCH_DEG, MAX_CHEST_PITCH_DEG)
        val clampedChestYaw = targetChestYaw.coerceIn(-MAX_CHEST_YAW_DEG, MAX_CHEST_YAW_DEG)
        val clampedArm = targetArmAccent.coerceIn(-MAX_ARM_ACCENT_DEG, MAX_ARM_ACCENT_DEG)

        val alpha = 1f - exp(-dt * 6.0f)
        es.spinePitchDeg = (es.spinePitchDeg + (clampedSpine - es.spinePitchDeg) * alpha)
            .coerceIn(-MAX_SPINE_PITCH_DEG, MAX_SPINE_PITCH_DEG)
        es.chestPitchDeg = (es.chestPitchDeg + (clampedChestPitch - es.chestPitchDeg) * alpha)
            .coerceIn(-MAX_CHEST_PITCH_DEG, MAX_CHEST_PITCH_DEG)
        es.chestYawDeg = (es.chestYawDeg + (clampedChestYaw - es.chestYawDeg) * alpha)
            .coerceIn(-MAX_CHEST_YAW_DEG, MAX_CHEST_YAW_DEG)
        es.armAccentDeg = (es.armAccentDeg + (clampedArm - es.armAccentDeg) * alpha)
            .coerceIn(-MAX_ARM_ACCENT_DEG, MAX_ARM_ACCENT_DEG)
    }

    private fun mapDialogueGesture(gesture: DialogueGesture): NpcBodyGesture = when (gesture) {
        DialogueGesture.WAVE -> NpcBodyGesture.WARM_WAVE
        DialogueGesture.TALK -> NpcBodyGesture.OPEN_TALK
        DialogueGesture.LOOK_AROUND -> NpcBodyGesture.LOOK_CURIOUS
        DialogueGesture.CHECK_WATCH -> NpcBodyGesture.CHECK_WATCH_IMPATIENT
        DialogueGesture.STAND_RELAXED -> NpcBodyGesture.RELAXED_LISTEN
        DialogueGesture.FAREWELL_WAVE -> NpcBodyGesture.FAREWELL_WAVE
    }

    private fun approach(current: Float, target: Float, maxDelta: Float): Float {
        val diff = target - current
        return if (abs(diff) <= maxDelta) target else current + if (diff > 0f) maxDelta else -maxDelta
    }
}
