package com.example.game.npc

import com.example.game.future.NpcTrafficCrosswalkCoordinator
import com.example.game.math.Vec3
import com.example.game.player.AnimationState
import com.example.game.vehicle.VehicleInstance
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase 3.1 Hybrid FSM + Utility + Behavior Tree NPC Decision System:
 * Drives all 18+ pedestrian states, traffic-signal-synchronized crosswalk behavior,
 * district ambient activities, player & vehicle reactivity, crowd yielding, and stuck recovery.
 */
class NpcBehaviorSystem(
    private val navSystem: NpcNavigationSystem,
    private val scheduleManager: NpcScheduleManager,
    private val controller: NpcController,
    var crosswalkCoordinator: NpcTrafficCrosswalkCoordinator? = null,
    var signalWalkQuery: ((Float, Float, Boolean) -> Boolean)? = null,
    val emotionSystem: NpcEmotionSystem? = null,
    val memoryManager: NpcMemoryManager? = null,
    val socialController: NpcSocialBehaviorController = NpcSocialBehaviorController()
) {
    private val socialDirectiveScratch = NpcSocialDirective()

    /**
     * Evaluates one AI tick for [npc]. Supports variable staggered AI intervals ([aiDt]).
     * Returns true if this NPC triggered a startled reaction cue this tick (for subtle audio).
     */
    fun tickAi(
        npc: NpcInstance,
        aiDt: Float,
        elapsedWorldSec: Float,
        playerPos: Vec3,
        perception: NpcPerceptionSnapshot,
        vehicles: List<VehicleInstance>
    ): Boolean {
        val dt = aiDt.coerceIn(0f, 0.25f)
        if (npc.reactionCooldownSec > 0f) {
            npc.reactionCooldownSec = (npc.reactionCooldownSec - dt).coerceAtLeast(0f)
        }
        if (npc.memoryEventCooldownSec > 0f) {
            npc.memoryEventCooldownSec = (npc.memoryEventCooldownSec - dt).coerceAtLeast(0f)
        }
        if (npc.socialAvoidanceCooldownSec > 0f) {
            npc.socialAvoidanceCooldownSec = (npc.socialAvoidanceCooldownSec - dt).coerceAtLeast(0f)
        }
        if (npc.state != NpcBehaviorState.RECOVER_IMPACT) {
            npc.impactMemoryRecorded = false
        }

        var startledTriggered = false

        // 1. Active player interaction pauses the NPC's activity cleanly (unless an immediate safety threat intervenes)
        if (npc.isInteractingWithPlayer) {
            if (perception.oncomingVehicleThreat || npc.state == NpcBehaviorState.RECOVER_IMPACT) {
                // Safety always supersedes conversation
                npc.pausedActivitySnapshot = null
                npc.isInteractingWithPlayer = false
                emotionSystem?.applyGameplayStimulus(npc, NpcEmotionalStimulus.THREAT_INTERRUPTED, severity = 0.95f)
            } else {
                npc.interactionTimerSec += dt
                val wasSeated = npc.pausedActivitySnapshot?.state == NpcBehaviorState.SIT
                if (!wasSeated) {
                    npc.targetYawDeg = NpcNavigationSystem.yawTowardsDeg(npc.x, npc.z, playerPos.x, playerPos.z)
                }
                val activeBodyGesture = npc.emotionState.activeGesture
                npc.animState = if (activeBodyGesture != NpcBodyGesture.NONE &&
                    npc.emotionState.gestureDurationSec > 0f &&
                    npc.emotionState.gestureTimerSec < npc.emotionState.gestureDurationSec
                ) {
                    activeBodyGesture.toAnimationState(isSeated = wasSeated)
                } else if (npc.interactionTimerSec < 1.55f) {
                    npc.interactionGesture.toAnimationState(isSeated = wasSeated)
                } else if (wasSeated) {
                    AnimationState.NPC_SIT_IDLE
                } else {
                    AnimationState.NPC_TALK
                }
                updateHeadGaze(npc, playerPos.x, playerPos.z, 1.55f)
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                return false
            }
        }

        npc.stateTimerSec += dt

        // 2. High-priority safety interrupts (impact recovery -> oncoming vehicle -> horn -> sprinting player)
        if (npc.state == NpcBehaviorState.RECOVER_IMPACT) {
            if (!npc.impactMemoryRecorded) {
                npc.impactMemoryRecorded = true
                if (perception.playerInVehicle || perception.playerDist < 6.5f) {
                    memoryManager?.recordInteraction(
                        identity = npc.identity,
                        eventType = NpcMemoryEventType.VEHICLE_IMPACT,
                        districtName = npc.homeDistrict.displayName,
                        intensity = 1.0f
                    )
                    npc.memoryEventCooldownSec = 6.5f
                }
            }
            if (npc.emotionState.emotion != NpcEmotion.FEAR) {
                emotionSystem?.applyGameplayStimulus(npc, NpcEmotionalStimulus.VEHICLE_IMPACT, severity = 1.0f)
            }
            npc.impactRecoveryTimerSec -= dt
            npc.animState = AnimationState.NPC_STARTLED
            controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
            if (npc.impactRecoveryTimerSec <= 0f) {
                npc.transitionState(NpcBehaviorState.FLEE_DANGER, npc.nextRandRange(1.8f, 2.8f))
            }
            return false
        }

        val personality = npc.identity.personality
        // Phase 3.3.6: O(1) zero-allocation sync of cached 5-axis relationship state
        memoryManager?.syncCachedSocialState(npc)
        socialController.evaluateAmbientSocialReaction(npc, perception, socialDirectiveScratch)

        if (perception.oncomingVehicleThreat && npc.state != NpcBehaviorState.FLEE_DANGER) {
            npc.threatSourceX = perception.nearestVehicleX
            npc.threatSourceZ = perception.nearestVehicleZ
            npc.reservedActivity?.release(npc.npcId)
            npc.reservedActivity = null
            npc.crossingCommitted = false
            val fleeDur = npc.nextRandRange(2.0f, 3.2f) * personality.fleeDurationMultiplier()
            npc.transitionState(NpcBehaviorState.FLEE_DANGER, fleeDur)
            if (perception.oncomingVehicleIsPlayer && npc.memoryEventCooldownSec <= 0f) {
                memoryManager?.recordInteraction(
                    identity = npc.identity,
                    eventType = NpcMemoryEventType.VEHICLE_NEAR_MISS,
                    districtName = npc.homeDistrict.displayName,
                    intensity = 1.0f
                )
                npc.memoryEventCooldownSec = 5.5f
            }
            emotionSystem?.applyGameplayStimulus(npc, NpcEmotionalStimulus.ONCOMING_VEHICLE, severity = 0.95f)
            startledTriggered = true
        } else if (perception.hornHeardRecently && npc.reactionCooldownSec <= 0f &&
            npc.state != NpcBehaviorState.FLEE_DANGER && npc.state != NpcBehaviorState.REACT_VEHICLE
        ) {
            npc.threatSourceX = perception.hornOriginX
            npc.threatSourceZ = perception.hornOriginZ
            npc.reactionCooldownSec = 4.2f + personality.clampedConfidence * 1.4f
            val hornDist = distXZ(npc.x, npc.z, perception.hornOriginX, perception.hornOriginZ)
            val startleDist = personality.hornStartleDistanceMeters()
            if (hornDist < startleDist && (npc.state == NpcBehaviorState.CROSS_ROAD || personality.clampedConfidence < 0.42f)) {
                // Low-confidence pedestrians or those caught mid-crosswalk hurry out of the way
                npc.transitionState(NpcBehaviorState.FLEE_DANGER, 1.8f * personality.fleeDurationMultiplier())
            } else {
                // Composed or assertive pedestrians turn and glare/look steadily toward the horn
                val lookDur = npc.nextRandRange(1.0f, 1.7f) * (1.15f - personality.clampedConfidence * 0.25f)
                npc.transitionState(NpcBehaviorState.REACT_VEHICLE, lookDur)
            }
            if (perception.hornFromPlayer && npc.memoryEventCooldownSec <= 0f) {
                memoryManager?.recordInteraction(
                    identity = npc.identity,
                    eventType = NpcMemoryEventType.VEHICLE_HORN_STARTLE,
                    districtName = npc.homeDistrict.displayName,
                    intensity = (1f - (hornDist / 26f)).coerceIn(0.45f, 1.0f)
                )
                npc.memoryEventCooldownSec = 5.0f
            }
            emotionSystem?.applyGameplayStimulus(
                npc,
                NpcEmotionalStimulus.VEHICLE_HORN,
                severity = (1f - (hornDist / 24f)).coerceIn(0.45f, 1.0f)
            )
            startledTriggered = true
        } else if (perception.playerRunningNearby && perception.playerApproachSpeed > 2.2f &&
            perception.playerDist < 4.5f && npc.reactionCooldownSec <= 0f &&
            npc.state != NpcBehaviorState.FLEE_DANGER && npc.state != NpcBehaviorState.SIT
        ) {
            npc.threatSourceX = playerPos.x
            npc.threatSourceZ = playerPos.z
            npc.reactionCooldownSec = 3.2f
            if (npc.memoryEventCooldownSec <= 0f) {
                memoryManager?.recordInteraction(
                    identity = npc.identity,
                    eventType = NpcMemoryEventType.PLAYER_SPRINT_STARTLE,
                    districtName = npc.homeDistrict.displayName,
                    intensity = 0.85f
                )
                npc.memoryEventCooldownSec = 4.5f
            }
            emotionSystem?.applyGameplayStimulus(npc, NpcEmotionalStimulus.PLAYER_SPRINT_CLOSE, severity = 0.85f)
            if (npc.cachedFear >= NpcRelationshipSocialSpec.FEAR_AVOIDANCE_THRESHOLD ||
                npc.nextRand01() < personality.yieldToPlayerChance()
            ) {
                // Fearful / friendly / patient pedestrians step aside smoothly
                npc.transitionState(NpcBehaviorState.YIELD, npc.nextRandRange(0.95f, 1.45f))
            } else {
                // Bold / assertive pedestrians hold their ground with a brief sharp look (non-violent)
                npc.transitionState(NpcBehaviorState.REACT_PLAYER, npc.nextRandRange(0.75f, 1.2f))
            }
        } else if (socialDirectiveScratch.reaction == NpcSocialReactionType.FEARFUL_FLEE_SPRINT) {
            npc.threatSourceX = playerPos.x
            npc.threatSourceZ = playerPos.z
            npc.socialAvoidanceCooldownSec = NpcRelationshipSocialSpec.SOCIAL_AVOIDANCE_COOLDOWN_SEC
            emotionSystem?.applySocialDirective(npc, socialDirectiveScratch)
            npc.transitionState(NpcBehaviorState.FLEE_DANGER, socialDirectiveScratch.holdDurationSec)
        } else if (socialDirectiveScratch.reaction == NpcSocialReactionType.FEARFUL_AVOID_STEP_BACK ||
            socialDirectiveScratch.reaction == NpcSocialReactionType.HOSTILE_AVOID_DISTANCE
        ) {
            npc.threatSourceX = playerPos.x
            npc.threatSourceZ = playerPos.z
            npc.socialAvoidanceCooldownSec = NpcRelationshipSocialSpec.SOCIAL_AVOIDANCE_COOLDOWN_SEC
            emotionSystem?.applySocialDirective(npc, socialDirectiveScratch)
            npc.transitionState(NpcBehaviorState.YIELD, socialDirectiveScratch.holdDurationSec)
        } else if (socialDirectiveScratch.reaction == NpcSocialReactionType.HOSTILE_GLARE) {
            npc.threatSourceX = playerPos.x
            npc.threatSourceZ = playerPos.z
            npc.socialAvoidanceCooldownSec = NpcRelationshipSocialSpec.SOCIAL_AVOIDANCE_COOLDOWN_SEC
            npc.reactionCooldownSec = personality.greetingCooldownSec()
            emotionSystem?.applySocialDirective(npc, socialDirectiveScratch)
            npc.transitionState(NpcBehaviorState.LOOK_AROUND, socialDirectiveScratch.holdDurationSec)
        } else if (socialDirectiveScratch.reaction == NpcSocialReactionType.ASSISTANCE_READY_WAVE ||
            socialDirectiveScratch.reaction == NpcSocialReactionType.WARM_RECOGNITION_GREET ||
            socialDirectiveScratch.reaction == NpcSocialReactionType.POLITE_NOD_GREET
        ) {
            npc.reactionCooldownSec = maxOf(
                personality.greetingCooldownSec(),
                NpcRelationshipSocialSpec.AMBIENT_GREETING_COOLDOWN_SEC
            )
            emotionSystem?.applySocialDirective(npc, socialDirectiveScratch)
            if (npc.cachedRecognizedPlayer && npc.memoryEventCooldownSec <= 0f) {
                memoryManager?.recordInteraction(
                    identity = npc.identity,
                    eventType = NpcMemoryEventType.PLAYER_CALM_GREETING,
                    districtName = npc.homeDistrict.displayName,
                    intensity = 0.65f
                )
                npc.memoryEventCooldownSec = NpcRelationshipSocialSpec.POSITIVE_EVENT_REPEAT_COOLDOWN_SEC
            }
            npc.transitionState(NpcBehaviorState.REACT_PLAYER, socialDirectiveScratch.holdDurationSec)
        } else if (!perception.playerInVehicle &&
            perception.playerDist < personality.playerGreetingRadiusMeters() &&
            npc.reactionCooldownSec <= 0f &&
            (npc.state == NpcBehaviorState.STAND || npc.state == NpcBehaviorState.IDLE || npc.state == NpcBehaviorState.LOOK_AROUND)
        ) {
            // Unencountered stranger or guarded NPC calm approach evaluation
            npc.reactionCooldownSec = personality.greetingCooldownSec()
            if (socialDirectiveScratch.emotion != NpcEmotion.NEUTRAL) {
                emotionSystem?.applySocialDirective(npc, socialDirectiveScratch)
            } else {
                emotionSystem?.applyGameplayStimulus(
                    npc = npc,
                    stimulus = NpcEmotionalStimulus.PLAYER_CALM_APPROACH,
                    severity = 0.82f,
                    memorySnapshot = null
                )
            }
            val greetingChance = if (npc.cachedTier.isNegative() || npc.cachedShouldAvoidPlayer) {
                0.0f
            } else {
                personality.playerGreetingChance()
            }
            if (npc.nextRand01() < greetingChance) {
                npc.transitionState(NpcBehaviorState.REACT_PLAYER, npc.nextRandRange(1.4f, 2.2f))
            } else {
                npc.transitionState(NpcBehaviorState.LOOK_AROUND, npc.nextRandRange(1.0f, 1.8f))
            }
        }

        // 3. State execution
        when (npc.state) {
            NpcBehaviorState.IDLE,
            NpcBehaviorState.STAND,
            NpcBehaviorState.LOOK_AROUND -> {
                npc.animState = if (npc.state == NpcBehaviorState.LOOK_AROUND) {
                    AnimationState.NPC_LOOK_AROUND
                } else {
                    npc.ambientSubClip
                }
                updateAmbientGaze(npc, playerPos, perception)
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                if (npc.stateTimerSec >= npc.stateDurationSec) {
                    requestNewDestination(npc)
                }
            }

            NpcBehaviorState.WAIT -> {
                // Waiting at a crosswalk curb or bus stop
                if (npc.waitingCrosswalkLight) {
                    npc.crossingLookTimerSec += dt
                    npc.animState = when {
                        npc.crossingLookTimerSec < 1.6f -> AnimationState.NPC_LOOK_LR
                        personality.clampedPatience < 0.38f -> AnimationState.NPC_CHECK_WATCH
                        else -> AnimationState.NPC_WAIT
                    }
                    controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                    val signalWalk = signalWalkQuery?.invoke(npc.x, npc.z, npc.waitingCrosswalkAxisNS)
                        ?: TrafficSignalCycle.isPedestrianWalkGreen(npc.waitingCrosswalkAxisNS, elapsedWorldSec)
                    val intersectionId = npc.currentWaypoint()?.intersectionId ?: ""
                    val coordClear = crosswalkCoordinator?.isCrosswalkClearOfVehicles(
                        intersectionId,
                        npc.waitingCrosswalkAxisNS
                    ) ?: true
                    val vehicleClear = !perception.oncomingVehicleThreat &&
                        (perception.nearestVehicleDist > 8.0f || perception.nearestVehicleSpeed < 1.0f)
                    if (npc.stateTimerSec > 4.6f && npc.emotionState.emotion == NpcEmotion.NEUTRAL) {
                        emotionSystem?.applyGameplayStimulus(npc, NpcEmotionalStimulus.RED_LIGHT_WAIT_LONG, severity = 0.70f)
                    }
                    if (npc.crossingLookTimerSec >= 0.7f && signalWalk && coordClear && vehicleClear) {
                        npc.waitingCrosswalkLight = false
                        npc.crossingCommitted = true
                        if (intersectionId.isNotEmpty()) {
                            crosswalkCoordinator?.registerPedestrianCrossing(intersectionId, npc.npcId, true)
                        }
                        npc.transitionState(NpcBehaviorState.CROSS_ROAD, 10f)
                    } else if (npc.stateTimerSec > personality.crosswalkMaxWaitSec()) {
                        // Impatient pedestrians reroute sooner than patient ones if stuck waiting
                        npc.waitingCrosswalkLight = false
                        requestNewDestination(npc)
                    }
                } else {
                    npc.animState = npc.ambientSubClip
                    updateAmbientGaze(npc, playerPos, perception)
                    controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                    if (npc.stateTimerSec >= npc.stateDurationSec) {
                        finishActivityAndResume(npc)
                    }
                }
            }

            NpcBehaviorState.OBSERVE_ACTIVITY -> {
                npc.animState = npc.ambientSubClip
                updateAmbientGaze(npc, playerPos, perception)
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                if (npc.stateTimerSec >= npc.stateDurationSec) {
                    finishActivityAndResume(npc)
                }
            }

            NpcBehaviorState.SIT -> {
                npc.animState = if (npc.stateTimerSec > npc.stateDurationSec - 0.72f) {
                    AnimationState.NPC_STAND_UP
                } else {
                    AnimationState.NPC_SIT_IDLE
                }
                updateAmbientGaze(npc, playerPos, perception)
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                if (npc.stateTimerSec >= npc.stateDurationSec) {
                    finishActivityAndResume(npc)
                }
            }

            NpcBehaviorState.WALK,
            NpcBehaviorState.JOG,
            NpcBehaviorState.APPROACH_DESTINATION,
            NpcBehaviorState.CROSS_ROAD,
            NpcBehaviorState.AVOID_OBSTACLE -> {
                stepPathFollowing(npc, dt, elapsedWorldSec, playerPos, perception, vehicles)
            }

            NpcBehaviorState.REACH_DESTINATION -> {
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                enterDestinationActivityOrIdle(npc)
            }

            NpcBehaviorState.CHANGE_DIRECTION -> {
                npc.animState = AnimationState.NPC_LOOK_LR
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                if (npc.stateTimerSec >= npc.stateDurationSec) {
                    if (npc.hasActivePath()) {
                        npc.transitionState(
                            if (npc.wantsToJog) NpcBehaviorState.JOG else NpcBehaviorState.WALK,
                            24f
                        )
                    } else {
                        requestNewDestination(npc)
                    }
                }
            }

            NpcBehaviorState.YIELD -> {
                // Step slightly aside laterally away from oncoming person/player
                val dx = npc.x - npc.threatSourceX
                val dz = npc.z - npc.threatSourceZ
                val d = sqrt(dx * dx + dz * dz).coerceAtLeast(0.1f)
                // Lateral tangent to yield smoothly
                val sideX = -dz / d * 0.7f + dx / d * 0.5f
                val sideZ = dx / d * 0.7f + dz / d * 0.5f
                npc.animState = AnimationState.NPC_SIDESTEP
                updateHeadGaze(npc, npc.threatSourceX, npc.threatSourceZ, 1.5f)
                controller.stepMovement(npc, dt, sideX, sideZ, 1.35f, perception, vehicles, allowMove = true)
                if (npc.stateTimerSec >= npc.stateDurationSec) {
                    resumeAfterInterrupt(npc)
                }
            }

            NpcBehaviorState.REACT_PLAYER -> {
                npc.targetYawDeg = NpcNavigationSystem.yawTowardsDeg(npc.x, npc.z, playerPos.x, playerPos.z)
                val isNegativeRel = npc.cachedTier.isNegative() || npc.cachedShouldAvoidPlayer
                val isPositiveRel = npc.cachedTier.isPositive()
                val warmWave = !isNegativeRel && (
                    isPositiveRel ||
                        (personality.clampedFriendliness >= 0.52f && personality.clampedAggression < 0.65f)
                    )
                npc.animState = if (warmWave && npc.stateTimerSec < 1.15f) {
                    AnimationState.NPC_WAVE
                } else if (isNegativeRel || personality.clampedAggression >= 0.65f) {
                    AnimationState.NPC_LOOK_LR
                } else {
                    AnimationState.NPC_STAND_RELAXED
                }
                updateHeadGaze(npc, playerPos.x, playerPos.z, 1.55f)
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                if (npc.stateTimerSec >= npc.stateDurationSec || perception.playerDist > 8.0f) {
                    resumeAfterInterrupt(npc)
                }
            }

            NpcBehaviorState.REACT_VEHICLE -> {
                npc.targetYawDeg = NpcNavigationSystem.yawTowardsDeg(npc.x, npc.z, npc.threatSourceX, npc.threatSourceZ)
                npc.animState = if (npc.stateTimerSec < 0.65f) {
                    AnimationState.NPC_STARTLED
                } else {
                    AnimationState.NPC_LOOK_LR
                }
                updateHeadGaze(npc, npc.threatSourceX, npc.threatSourceZ, 1.2f)
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                if (npc.stateTimerSec >= npc.stateDurationSec) {
                    resumeAfterInterrupt(npc)
                }
            }

            NpcBehaviorState.FLEE_DANGER -> {
                val awayX = npc.x - npc.threatSourceX
                val awayZ = npc.z - npc.threatSourceZ
                val d = sqrt(awayX * awayX + awayZ * awayZ).coerceAtLeast(0.1f)
                val fleeSpeed = npc.preset.archetype.baseJogSpeed * 1.05f
                npc.animState = if (npc.stateTimerSec < 0.45f) AnimationState.NPC_STARTLED else AnimationState.JOG
                npc.headLookYawDeg = 0f
                npc.headLookPitchDeg = 0f
                controller.stepMovement(npc, dt, awayX / d, awayZ / d, fleeSpeed, perception, vehicles, allowMove = true)
                if (npc.stateTimerSec >= npc.stateDurationSec && !perception.oncomingVehicleThreat) {
                    npc.path.clear()
                    npc.transitionState(NpcBehaviorState.LOOK_AROUND, npc.nextRandRange(1.2f, 2.2f))
                }
            }

            NpcBehaviorState.RECOVER_STUCK -> {
                // Phase 3.3.4-R4: If persistently boxed in after max attempts, relocate cleanly to nearest sidewalk node
                if (npc.stuckRecoveryAttempts >= controller.collisionSolver.spec.maxStuckRecoveryAttemptsBeforeRelocate) {
                    controller.relocateStuckNpcSafely(npc, vehicles)
                    requestNewDestination(npc)
                } else {
                    if (!npc.hasEscapeHeading) {
                        npc.recoveryEscapeYawDeg = controller.chooseUnobstructedEscapeYawDeg(npc, vehicles)
                        npc.hasEscapeHeading = true
                    }
                    val turnRad = Math.toRadians(npc.recoveryEscapeYawDeg.toDouble())
                    val dx = sin(turnRad).toFloat()
                    val dz = cos(turnRad).toFloat()
                    npc.animState = AnimationState.WALK
                    controller.stepMovement(npc, dt, dx, dz, 1.35f, perception, vehicles, allowMove = true)
                    if (npc.stateTimerSec >= npc.stateDurationSec) {
                        npc.stuckAccumulatorSec = 0f
                        npc.hasEscapeHeading = false
                        requestNewDestination(npc)
                    }
                }
            }

            NpcBehaviorState.RECOVER_IMPACT -> {
                npc.animState = AnimationState.NPC_STARTLED
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                if (npc.stateTimerSec >= npc.stateDurationSec) {
                    npc.path.clear()
                    npc.transitionState(NpcBehaviorState.LOOK_AROUND, npc.nextRandRange(1.2f, 2.2f))
                }
            }
        }

        return startledTriggered
    }

    private fun stepPathFollowing(
        npc: NpcInstance,
        dt: Float,
        elapsedWorldSec: Float,
        playerPos: Vec3,
        perception: NpcPerceptionSnapshot,
        vehicles: List<VehicleInstance>
    ) {
        val wp = npc.currentWaypoint()
        if (wp == null) {
            if (!npc.waitingForPath) {
                npc.transitionState(NpcBehaviorState.REACH_DESTINATION, 0.2f)
            } else {
                npc.animState = AnimationState.NPC_STAND_RELAXED
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
            }
            return
        }

        // Before stepping onto a crosswalk, check traffic signal + approaching vehicles + look left/right
        if (wp.isCrosswalkStep && !npc.crossingCommitted) {
            val signalGreen = if (wp.hasTrafficLight) {
                signalWalkQuery?.invoke(npc.x, npc.z, wp.crosswalkAxisNS)
                    ?: TrafficSignalCycle.isPedestrianWalkGreen(wp.crosswalkAxisNS, elapsedWorldSec)
            } else {
                true
            }
            val intersectionId = wp.intersectionId ?: ""
            val coordClear = if (intersectionId.isNotEmpty()) {
                crosswalkCoordinator?.isCrosswalkClearOfVehicles(intersectionId, wp.crosswalkAxisNS) ?: true
            } else true
            val vehicleClear = !perception.oncomingVehicleThreat &&
                (perception.nearestVehicleDist > 8.5f || perception.nearestVehicleSpeed < 1.2f)
            if (!signalGreen || !coordClear || !vehicleClear) {
                npc.waitingCrosswalkAxisNS = wp.crosswalkAxisNS
                npc.waitingCrosswalkLight = true
                npc.crossingLookTimerSec = 0f
                npc.transitionState(NpcBehaviorState.WAIT, 14f)
                controller.stepMovement(npc, dt, 0f, 0f, 0f, perception, vehicles, allowMove = false)
                return
            } else {
                npc.crossingCommitted = true
                if (intersectionId.isNotEmpty()) {
                    crosswalkCoordinator?.registerPedestrianCrossing(intersectionId, npc.npcId, true)
                }
                npc.transitionState(NpcBehaviorState.CROSS_ROAD, 10f)
            }
        }

        val dx = wp.position.x - npc.x
        val dz = wp.position.z - npc.z
        val dist = sqrt(dx * dx + dz * dz)

        val arrivalRadius = if (npc.pathIndex == npc.path.lastIndex) 1.05f else 1.45f
        if (dist <= arrivalRadius) {
            if (wp.isCrosswalkStep) {
                npc.crossingCommitted = false
                wp.intersectionId?.let { crosswalkCoordinator?.registerPedestrianCrossing(it, npc.npcId, false) }
            }
            npc.pathIndex++
            if (!npc.hasActivePath()) {
                npc.transitionState(NpcBehaviorState.REACH_DESTINATION, 0.2f)
                return
            }
            val nextWp = npc.currentWaypoint()
            if (nextWp != null && !nextWp.isCrosswalkStep && npc.state == NpcBehaviorState.CROSS_ROAD) {
                npc.transitionState(
                    if (npc.wantsToJog) NpcBehaviorState.JOG else NpcBehaviorState.WALK,
                    25f
                )
            }
            return
        }

        // Switch to APPROACH_DESTINATION cleanly in final ~3.5m before an activity point
        if (npc.pathIndex == npc.path.lastIndex && dist < 3.5f && npc.reservedActivity != null &&
            npc.state != NpcBehaviorState.APPROACH_DESTINATION && npc.state != NpcBehaviorState.CROSS_ROAD
        ) {
            npc.transitionState(NpcBehaviorState.APPROACH_DESTINATION, 6f)
        }

        val dirX = dx / dist
        val dirZ = dz / dist

        // Determine locomotion speed (personality-modulated cadence + brisk crosswalk pace)
        val style = npc.preset.walkingStyle
        val arch = npc.preset.archetype
        val speedMul = npc.identity.personality.walkSpeedMultiplier()
        var speed = when (npc.state) {
            NpcBehaviorState.JOG -> arch.baseJogSpeed * style.speedFactor * (0.94f + (speedMul - 0.88f) * 0.45f)
            NpcBehaviorState.CROSS_ROAD -> arch.baseWalkSpeed * style.speedFactor * speedMul * 1.18f
            NpcBehaviorState.APPROACH_DESTINATION -> arch.baseWalkSpeed * 0.78f * speedMul
            else -> arch.baseWalkSpeed * style.speedFactor * speedMul
        }

        // Crowd yielding: patient pedestrians slow gently; impatient ones keep slightly firmer pace
        if (perception.blockingPedestrianAhead && npc.state != NpcBehaviorState.CROSS_ROAD) {
            val yieldFactor = 0.72f - npc.identity.personality.clampedPatience * 0.16f
            speed *= yieldFactor
        }
        npc.desiredSpeed = speed

        npc.animState = when {
            npc.state == NpcBehaviorState.JOG -> AnimationState.JOG
            speed >= 2.8f -> AnimationState.JOG
            else -> AnimationState.WALK
        }

        updateAmbientGaze(npc, playerPos, perception)
        val isStuck = controller.stepMovement(npc, dt, dirX, dirZ, speed, perception, vehicles, allowMove = true)
        if (isStuck) {
            npc.stuckRecoveryAttempts++
            npc.hasEscapeHeading = false
            npc.crossingCommitted = false
            npc.path.clear()
            npc.transitionState(NpcBehaviorState.RECOVER_STUCK, npc.nextRandRange(0.9f, 1.4f))
        }
    }

    private fun enterDestinationActivityOrIdle(npc: NpcInstance) {
        val act = npc.reservedActivity
        val durMul = npc.identity.personality.activityDurationMultiplier()
        if (act != null) {
            npc.targetYawDeg = act.facingYawDeg
            npc.lastActivityId = act.id
            val dur = npc.nextRandRange(act.activityType.defaultDurationMinSec, act.activityType.defaultDurationMaxSec) * durMul
            when (act.activityType) {
                NpcActivityType.BENCH_SIT -> {
                    npc.transitionState(NpcBehaviorState.SIT, dur)
                    emotionSystem?.applyGameplayStimulus(npc, NpcEmotionalStimulus.PLEASANT_ACTIVITY, severity = 0.75f)
                }
                NpcActivityType.BUS_STOP_WAIT, NpcActivityType.FUEL_STATION_WAIT -> {
                    npc.ambientSubClip = pickStandingWaitClip(npc)
                    npc.transitionState(NpcBehaviorState.WAIT, dur)
                }
                NpcActivityType.SOCIAL_CHAT -> {
                    npc.ambientSubClip = AnimationState.NPC_TALK
                    npc.transitionState(NpcBehaviorState.OBSERVE_ACTIVITY, dur)
                    emotionSystem?.applyGameplayStimulus(npc, NpcEmotionalStimulus.PLEASANT_ACTIVITY, severity = 0.85f)
                }
                NpcActivityType.SHOP_WINDOW, NpcActivityType.WATERFRONT_GAZE, NpcActivityType.WAREHOUSE_WORK -> {
                    npc.ambientSubClip = if (npc.nextRand01() < 0.55f) AnimationState.NPC_LOOK_AROUND else AnimationState.NPC_CHECK_WATCH
                    npc.transitionState(NpcBehaviorState.OBSERVE_ACTIVITY, dur)
                    if (act.activityType == NpcActivityType.WATERFRONT_GAZE) {
                        emotionSystem?.applyGameplayStimulus(npc, NpcEmotionalStimulus.PLEASANT_ACTIVITY, severity = 0.70f)
                    }
                }
                NpcActivityType.PARK_JOG -> {
                    // Brief stretch pause then resume jogging
                    npc.ambientSubClip = AnimationState.NPC_STRETCH
                    npc.wantsToJog = true
                    npc.transitionState(NpcBehaviorState.OBSERVE_ACTIVITY, npc.nextRandRange(2.2f, 3.6f) * durMul)
                }
                NpcActivityType.PARK_STROLL, NpcActivityType.PLAZA_STAND -> {
                    npc.ambientSubClip = pickStandingIdleClip(npc)
                    npc.transitionState(NpcBehaviorState.STAND, dur)
                }
            }
        } else {
            // Brief natural pause modulated by patience
            val roll = npc.nextRand01()
            val pauseThreshold = (0.58f + npc.identity.personality.clampedPatience * 0.25f).coerceIn(0.45f, 0.85f)
            if (roll < pauseThreshold * 0.48f) {
                npc.ambientSubClip = AnimationState.NPC_LOOK_AROUND
                npc.transitionState(NpcBehaviorState.LOOK_AROUND, npc.nextRandRange(2.4f, 4.8f) * durMul)
            } else if (roll < pauseThreshold) {
                npc.ambientSubClip = pickStandingIdleClip(npc)
                npc.transitionState(NpcBehaviorState.STAND, npc.nextRandRange(2.2f, 5.2f) * durMul)
            } else {
                // Impatient citizens continue moving without pausing
                requestNewDestination(npc)
            }
        }
    }

    private fun finishActivityAndResume(npc: NpcInstance) {
        npc.reservedActivity?.release(npc.npcId)
        npc.reservedActivity = null
        requestNewDestination(npc)
    }

    private fun resumeAfterInterrupt(npc: NpcInstance) {
        if (npc.hasActivePath()) {
            npc.transitionState(
                if (npc.wantsToJog) NpcBehaviorState.JOG else NpcBehaviorState.WALK,
                24f
            )
        } else {
            requestNewDestination(npc)
        }
    }

    fun requestNewDestination(npc: NpcInstance) {
        val goal = scheduleManager.chooseNextGoal(npc)
        if (goal == null) {
            npc.ambientSubClip = AnimationState.NPC_STAND_RELAXED
            npc.transitionState(NpcBehaviorState.IDLE, npc.nextRandRange(2.0f, 4.0f))
            return
        }
        npc.destinationPos = goal
        npc.waitingForPath = true
        npc.wantsToJog = npc.nextRand01() < npc.preset.walkingStyle.preferJogChance
        val priority = if (npc.lodLevel == NpcLodLevel.NEAR_HIGH) 1 else 0
        navSystem.enqueuePathRequest(npc.npcId, npc.positionVec(), goal, priority)
        npc.transitionState(
            if (npc.wantsToJog) NpcBehaviorState.JOG else NpcBehaviorState.WALK,
            npc.nextRandRange(20f, 32f)
        )
    }

    private fun pickStandingWaitClip(npc: NpcInstance): AnimationState {
        // Impatient NPCs check their watch/phone more often; patient ones stand calmly
        if (npc.identity.personality.clampedPatience < 0.36f && npc.nextRand01() < 0.55f) {
            return AnimationState.NPC_CHECK_WATCH
        }
        return when ((npc.nextRand01() * 4f).toInt()) {
            0 -> AnimationState.NPC_CHECK_WATCH
            1 -> AnimationState.NPC_PHONE_LOOK
            2 -> AnimationState.NPC_PHONE_CALL
            else -> AnimationState.NPC_WAIT
        }
    }

    private fun pickStandingIdleClip(npc: NpcInstance): AnimationState {
        return when ((npc.nextRand01() * 5f).toInt()) {
            0 -> AnimationState.NPC_PHONE_LOOK
            1 -> AnimationState.NPC_PHONE_CALL
            2 -> AnimationState.NPC_CHECK_WATCH
            3 -> AnimationState.NPC_STRETCH
            else -> AnimationState.NPC_STAND_RELAXED
        }
    }

    private fun updateAmbientGaze(npc: NpcInstance, playerPos: Vec3, perception: NpcPerceptionSnapshot) {
        if (npc.lodLevel != NpcLodLevel.NEAR_HIGH) {
            npc.headLookYawDeg = 0f
            npc.headLookPitchDeg = 0f
            return
        }
        if (perception.nearestVehicleDist < 12f && perception.nearestVehicleSpeed > 2.0f) {
            updateHeadGaze(npc, perception.nearestVehicleX, perception.nearestVehicleZ, 1.2f)
        } else if (perception.playerDist < 7.5f) {
            updateHeadGaze(npc, playerPos.x, playerPos.z, 1.55f)
        } else {
            npc.headLookYawDeg *= 0.85f
            npc.headLookPitchDeg *= 0.85f
        }
    }

    private fun updateHeadGaze(npc: NpcInstance, targetX: Float, targetZ: Float, targetY: Float) {
        val desiredYaw = NpcNavigationSystem.yawTowardsDeg(npc.x, npc.z, targetX, targetZ)
        var relYaw = ((desiredYaw - npc.yawDeg + 540f) % 360f) - 180f
        if (relYaw < -180f) relYaw += 360f
        if (abs(relYaw) > 78f) {
            npc.headLookYawDeg *= 0.85f
            npc.headLookPitchDeg *= 0.85f
            return
        }
        val dist = distXZ(npc.x, npc.z, targetX, targetZ).coerceAtLeast(0.5f)
        val eyeY = npc.y + 1.58f
        val pitch = Math.toDegrees(atan2((eyeY - targetY).toDouble(), dist.toDouble())).toFloat()
        npc.headLookYawDeg = relYaw.coerceIn(-46f, 46f)
        npc.headLookPitchDeg = pitch.coerceIn(-18f, 18f)
    }

    private fun distXZ(ax: Float, az: Float, bx: Float, bz: Float): Float {
        val dx = ax - bx
        val dz = az - bz
        return sqrt(dx * dx + dz * dz)
    }
}
