package com.example.game.npc

/**
 * Phase 3.3.6 Zero-Allocation Offline Social Behaviour Controller.
 *
 * Evaluates natural greetings, player recognition, assistance readiness, and calm fearful/hostile
 * avoidance directly from each pooled [NpcInstance]'s O(1) cached 5-axis relationship state
 * (`friendship`, `trust`, `respect`, `fear`, `hostility`) and 4-axis personality traits.
 *
 * Designed for low-end mobile devices: populates a reusable [NpcSocialDirective] in place with
 * zero per-frame heap allocations.
 */
class NpcSocialBehaviorController {

    /**
     * Populates [out] with the ambient social reaction [npc] should take toward the player
     * during this AI tick (or [NpcSocialReactionType.NONE] when no social override is needed).
     */
    fun evaluateAmbientSocialReaction(
        npc: NpcInstance,
        perception: NpcPerceptionSnapshot,
        out: NpcSocialDirective
    ) {
        out.clear()
        if (perception.playerInVehicle) return
        if (npc.state == NpcBehaviorState.SIT ||
            npc.state == NpcBehaviorState.CROSS_ROAD ||
            npc.state == NpcBehaviorState.FLEE_DANGER ||
            npc.state == NpcBehaviorState.RECOVER_IMPACT
        ) {
            return
        }

        val p = npc.identity.personality
        val stance = npc.cachedSocialStance
        val dist = perception.playerDist

        // 1. Fearful avoidance (widens personal space, steps aside calmly; flees only if fear is extreme + player rushes)
        if (stance == NpcSocialStance.FEARFUL_AVOIDANT) {
            val fearIntensity = (0.48f + (npc.cachedFear / 100f) * 0.44f).coerceIn(0.45f, 0.94f)
            if (npc.cachedFear >= NpcRelationshipSocialSpec.FEAR_FLEE_THRESHOLD &&
                dist < NpcRelationshipSocialSpec.AVOIDANCE_TRIGGER_RADIUS_M &&
                perception.playerApproachSpeed >= NpcRelationshipSocialSpec.FLEE_SPRINT_PLAYER_SPEED_THRESHOLD_MPS
            ) {
                out.reaction = NpcSocialReactionType.FEARFUL_FLEE_SPRINT
                out.emotion = NpcEmotion.FEAR
                out.emotionIntensity = fearIntensity
                out.gesture = NpcBodyGesture.STEP_BACK_STARTLED
                out.avoidanceSpeedMps = npc.preset.archetype.baseJogSpeed.coerceAtMost(3.2f)
                out.holdDurationSec = 1.8f
                return
            }
            if (dist < NpcRelationshipSocialSpec.FEAR_PERSONAL_SPACE_RADIUS_M && npc.socialAvoidanceCooldownSec <= 0f) {
                out.reaction = NpcSocialReactionType.FEARFUL_AVOID_STEP_BACK
                out.emotion = NpcEmotion.FEAR
                out.emotionIntensity = fearIntensity
                out.gesture = NpcBodyGesture.DEFENSIVE_RECOIL
                out.avoidanceSpeedMps = NpcRelationshipSocialSpec.MAX_AVOIDANCE_SPEED_MPS
                out.holdDurationSec = 1.4f
                return
            }
        }

        // 2. Hostile distancing / cold glare (refuses warmth, widens space when player steps close)
        if (stance == NpcSocialStance.HOSTILE_COLD || npc.cachedTier == NpcRelationshipTier.HOSTILE) {
            val angerIntensity = (0.62f + (npc.cachedHostility / 100f) * 0.28f + p.clampedAggression * 0.10f)
                .coerceIn(0.55f, 0.95f)
            if (dist < NpcRelationshipSocialSpec.HOSTILE_PERSONAL_SPACE_RADIUS_M && npc.socialAvoidanceCooldownSec <= 0f) {
                out.reaction = if (dist < 2.2f && npc.state != NpcBehaviorState.WAIT) {
                    NpcSocialReactionType.HOSTILE_AVOID_DISTANCE
                } else {
                    NpcSocialReactionType.HOSTILE_GLARE
                }
                out.emotion = NpcEmotion.ANGER
                out.emotionIntensity = angerIntensity
                out.gesture = NpcBodyGesture.EMPHATIC_TALK
                out.avoidanceSpeedMps = 1.40f
                out.holdDurationSec = 1.5f
                return
            }
        }

        // 3. Natural recognition greetings & proactive assistance readiness (idle/standing/looking NPCs)
        val canStopToGreet = npc.state == NpcBehaviorState.STAND ||
            npc.state == NpcBehaviorState.IDLE ||
            npc.state == NpcBehaviorState.LOOK_AROUND
        if (!canStopToGreet || npc.reactionCooldownSec > 0f) return

        val effectiveGreetingRadius = maxOf(
            p.playerGreetingRadiusMeters(),
            if (npc.cachedRecognizedPlayer) stance.greetingRadiusM else p.playerGreetingRadiusMeters()
        )
        if (dist >= effectiveGreetingRadius) return

        when (stance) {
            NpcSocialStance.TRUSTED_CONFIDANT -> {
                out.reaction = NpcSocialReactionType.ASSISTANCE_READY_WAVE
                out.emotion = NpcEmotion.HAPPINESS
                out.emotionIntensity = (0.72f + p.clampedFriendliness * 0.22f).coerceIn(0.65f, 0.95f)
                out.gesture = NpcBodyGesture.WARM_WAVE
                out.holdDurationSec = 2.0f
            }

            NpcSocialStance.HELPFUL_FRIEND -> {
                out.reaction = if (npc.cachedCanOfferAssistance) {
                    NpcSocialReactionType.ASSISTANCE_READY_WAVE
                } else {
                    NpcSocialReactionType.WARM_RECOGNITION_GREET
                }
                out.emotion = NpcEmotion.HAPPINESS
                out.emotionIntensity = (0.58f + p.clampedFriendliness * 0.26f).coerceIn(0.52f, 0.90f)
                out.gesture = NpcBodyGesture.WARM_WAVE
                out.holdDurationSec = 1.8f
            }

            NpcSocialStance.POLITE_ACQUAINTANCE -> {
                if (npc.cachedRecognizedPlayer) {
                    out.reaction = NpcSocialReactionType.POLITE_NOD_GREET
                    out.emotion = if (p.clampedFriendliness >= 0.50f) NpcEmotion.HAPPINESS else NpcEmotion.NEUTRAL
                    out.emotionIntensity = if (out.emotion == NpcEmotion.HAPPINESS) 0.46f else 0.20f
                    out.gesture = if (p.clampedFriendliness >= 0.58f) NpcBodyGesture.WARM_WAVE else NpcBodyGesture.NOD_AGREE
                    out.holdDurationSec = 1.5f
                }
            }

            NpcSocialStance.GUARDED_STRANGER -> {
                if (npc.cachedTier == NpcRelationshipTier.WARY) {
                    out.reaction = NpcSocialReactionType.NONE
                    out.emotion = if (npc.cachedFear >= 24f || p.clampedConfidence < 0.45f) NpcEmotion.FEAR else NpcEmotion.SURPRISE
                    out.emotionIntensity = 0.52f
                    out.gesture = NpcBodyGesture.LOOK_CURIOUS
                    out.holdDurationSec = 1.4f
                }
            }

            else -> Unit
        }
    }
}
