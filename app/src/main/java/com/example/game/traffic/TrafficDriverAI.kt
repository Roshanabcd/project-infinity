package com.example.game.traffic

import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.vehicle.VehicleDamageTier
import com.example.game.vehicle.VehicleStabilitySpec
import com.example.game.world.IntersectionType
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Lightweight, 100% offline Intelligent Driver Model (IDM) + 21-state FSM autonomous driving AI.
 *
 * Drives all autonomous traffic vehicles across lanes, signals, intersections, roundabouts,
 * multi-lane lane changes/overtaking, pedestrian/player yielding, parking maneuvers, and
 * collision/stuck recovery — with zero cloud AI dependencies.
 */
class TrafficDriverAI(
    private val laneManager: TrafficLaneManager,
    private val signalManager: TrafficSignalManager,
    private val intersectionManager: IntersectionManager,
    private val navigationSystem: TrafficNavigationSystem,
    private val perceptionSystem: TrafficPerceptionSystem
) {
    private val reusablePerception = TrafficPerceptionSystem.PerceptionResult()

    /**
     * Evaluates one AI decision tick for an active traffic entity, populating `driverState`,
     * `targetSpeedMps`, `desiredThrottle`, `desiredBrake`, `desiredSteerNorm`, indicators, and horn.
     */
    fun updateDriver(
        entity: TrafficVehicleEntity,
        dt: Float,
        playerPos: Vec3,
        playerInVehicle: Boolean,
        playerHornActive: Boolean,
        blockedSegmentIds: Set<String>,
        parkingSpotProvider: (String) -> TrafficParkingSpot?,
        tickSalt: Int
    ) {
        entity.stateTimerSec += dt
        entity.hornRequested = false
        if (entity.hornCooldownSec > 0f) entity.hornCooldownSec = (entity.hornCooldownSec - dt).coerceAtLeast(0f)
        if (entity.parkingCruiseCooldownSec > 0f) entity.parkingCruiseCooldownSec = (entity.parkingCruiseCooldownSec - dt).coerceAtLeast(0f)

        val v = entity.vehicle
        val profile = entity.driverProfile

        // Disabled/severely damaged vehicle stays stopped with hazards flashing
        if (v.damageTier == VehicleDamageTier.ENGINE_DISABLED) {
            setState(entity, TrafficDriverState.HANDLE_COLLISION)
            entity.targetSpeedMps = 0f
            entity.desiredThrottle = 0f
            entity.desiredBrake = 1f
            entity.desiredSteerNorm = 0f
            entity.wantsHazards = true
            entity.wantsLeftIndicator = false
            entity.wantsRightIndicator = false
            return
        }

        // Handle active post-collision pause & hazard recovery
        if (entity.incidentRecoveryTimerSec > 0f) {
            entity.incidentRecoveryTimerSec = (entity.incidentRecoveryTimerSec - dt).coerceAtLeast(0f)
            setState(entity, TrafficDriverState.HANDLE_COLLISION)
            entity.targetSpeedMps = 0f
            entity.desiredThrottle = 0f
            entity.desiredBrake = 1f
            entity.desiredSteerNorm = applyRateLimitedSteer(entity, 0f, dt)
            entity.wantsHazards = true
            entity.wantsLeftIndicator = false
            entity.wantsRightIndicator = false
            return
        } else {
            entity.wantsHazards = false
        }

        // Parking states are orchestrated smoothly with TrafficParkingManager / TrafficVehicleController
        if (entity.driverState == TrafficDriverState.PARK_VEHICLE ||
            entity.driverState == TrafficDriverState.EXIT_PARKING
        ) {
            updateParkingManeuver(entity, dt, parkingSpotProvider)
            return
        }

        // Stuck-vehicle recovery maneuver (brief reverse or reroute)
        if (entity.reverseRecoverTimerSec > 0f) {
            entity.reverseRecoverTimerSec = (entity.reverseRecoverTimerSec - dt).coerceAtLeast(0f)
            setState(entity, TrafficDriverState.RECOVER_STUCK)
            entity.targetSpeedMps = -2.2f
            entity.desiredThrottle = 0f
            entity.desiredBrake = 0.6f
            val recoverSteer = if (entity.trafficId % 2 == 0) 0.35f else -0.35f
            entity.desiredSteerNorm = applyRateLimitedSteer(entity, recoverSteer, dt)
            entity.wantsHazards = true
            return
        }

        val lane = laneManager.getLane(entity.currentLaneId) ?: return
        navigationSystem.ensureRouteLookahead(entity, minLookahead = 3, blockedSegmentIds = blockedSegmentIds, tickSalt = tickSalt)
        val nextLaneId = entity.plannedLaneRoute.firstOrNull()
        val nextLane = nextLaneId?.let { laneManager.getLane(it) }

        // Sense forward vehicles, pedestrians, player, and adjacent lanes
        perceptionSystem.senseForEntity(
            entity = entity,
            lane = lane,
            nextLane = nextLane,
            playerPos = playerPos,
            playerInVehicle = playerInVehicle,
            playerHornActive = playerHornActive,
            out = reusablePerception
        )

        // Desired free-flow cruise speed capped by vehicle capability, road speed limit, and individual profile
        val laneLimitMps = lane.speedLimitMps * profile.speedFactor
        val vehicleMaxMps = v.category.maxSpeedMps * 0.85f * v.damageTier.speedMultiplier
        var freeFlowMps = min(laneLimitMps, vehicleMaxMps)

        // Slow gently through curved roads, ramps, or upcoming sharp turns
        val turnType = nextLane?.let { lane.turnByTargetLane[it.laneId] } ?: TrafficTurnType.STRAIGHT
        val distToLaneEnd = (lane.lengthMeters - entity.laneProgressMeters).coerceAtLeast(0f)
        val distToStopLine = (distToLaneEnd - lane.stopLineDistanceFromEnd).coerceAtLeast(0f)

        // Reset indicators by default (set below for turns / lane changes)
        entity.wantsLeftIndicator = false
        entity.wantsRightIndicator = false

        // --- A. ACTIVE INTERSECTION / ROUNDABOUT TURN TRAVERSAL ---
        if (entity.inIntersectionTurn) {
            val isRoundabout = laneManager.roadNetwork.nodes[entity.intersectionNodeId]?.type == IntersectionType.ROUNDABOUT
            val turnSpeedCap = when {
                isRoundabout -> 7.5f
                entity.pendingTurnType == TrafficTurnType.U_TURN -> 4.6f
                entity.pendingTurnType == TrafficTurnType.LEFT || entity.pendingTurnType == TrafficTurnType.RIGHT -> 6.8f
                else -> freeFlowMps
            }
            var targetMps = min(freeFlowMps, turnSpeedCap)

            // Indicators during turns
            if (entity.pendingTurnType == TrafficTurnType.LEFT || entity.pendingTurnType == TrafficTurnType.U_TURN) {
                entity.wantsLeftIndicator = true
            } else if (entity.pendingTurnType == TrafficTurnType.RIGHT) {
                entity.wantsRightIndicator = true
            }

            // Still obey forward vehicle / pedestrian / player safety inside intersection!
            val safetyCap = computeHazardAndIdmSpeed(entity, targetMps, dt, reusablePerception)
            targetMps = min(targetMps, safetyCap.first)

            val desiredState = when {
                safetyCap.second != null -> safetyCap.second!!
                isRoundabout && entity.turnProgress < 0.65f -> TrafficDriverState.ENTER_ROUNDABOUT
                isRoundabout -> TrafficDriverState.EXIT_ROUNDABOUT
                entity.pendingTurnType == TrafficTurnType.LEFT || entity.pendingTurnType == TrafficTurnType.U_TURN -> TrafficDriverState.TURN_LEFT
                entity.pendingTurnType == TrafficTurnType.RIGHT -> TrafficDriverState.TURN_RIGHT
                else -> TrafficDriverState.PROCEED_ON_GREEN
            }
            setState(entity, desiredState)
            applyLongitudinalControl(entity, targetMps, dt)
            steerTowardBezierLookahead(entity, lookaheadStep = 0.24f, dt = dt)
            return
        }

        // --- B. SIGNAL & INTERSECTION APPROACH EVALUATION ---
        var mustStopAtStopLine = false
        var approachState: TrafficDriverState? = null
        val approachZone = (18f + v.forwardSpeedMps * 1.5f).coerceIn(18f, 40f)

        if (distToLaneEnd < approachZone && nextLane != null) {
            entity.intersectionNodeId = lane.toNodeId
            // Turn signals well ahead of intersection
            if (turnType == TrafficTurnType.LEFT || turnType == TrafficTurnType.U_TURN) {
                entity.wantsLeftIndicator = true
            } else if (turnType == TrafficTurnType.RIGHT) {
                entity.wantsRightIndicator = true
            }

            val decision = intersectionManager.canEnterIntersection(
                entity = entity,
                fromLane = lane,
                toLane = nextLane,
                turnType = turnType,
                exitLaneCongestedNearEntry = reusablePerception.exitLaneCongestedNearEntry
            )

            when (decision) {
                IntersectionManager.EntryDecision.STOP_RED -> {
                    mustStopAtStopLine = true
                    approachState = TrafficDriverState.STOP_FOR_RED_LIGHT
                }
                IntersectionManager.EntryDecision.STOP_YELLOW -> {
                    mustStopAtStopLine = true
                    approachState = TrafficDriverState.PREPARE_FOR_YELLOW_LIGHT
                }
                IntersectionManager.EntryDecision.YIELD_TRAFFIC,
                IntersectionManager.EntryDecision.YIELD_EXIT_BLOCKED -> {
                    if (distToStopLine < 14f) {
                        mustStopAtStopLine = true
                        approachState = TrafficDriverState.YIELD
                    }
                }
                IntersectionManager.EntryDecision.PROCEED -> {
                    if (distToLaneEnd < 16f) {
                        approachState = when {
                            lane.hasTrafficLight -> TrafficDriverState.PROCEED_ON_GREEN
                            turnType == TrafficTurnType.LEFT || turnType == TrafficTurnType.RIGHT -> TrafficDriverState.APPROACH_INTERSECTION
                            else -> null
                        }
                    }
                }
            }

            // Slow gracefully when preparing to turn or enter roundabout
            val cornerSpeedLimit = when {
                lane.isRoundabout -> 7.5f
                turnType == TrafficTurnType.U_TURN -> 4.8f
                turnType == TrafficTurnType.LEFT || turnType == TrafficTurnType.RIGHT -> 7.2f
                else -> freeFlowMps
            }
            if (distToLaneEnd < 20f) {
                val blend = (distToLaneEnd / 20f).coerceIn(0f, 1f)
                freeFlowMps = min(freeFlowMps, cornerSpeedLimit + (freeFlowMps - cornerSpeedLimit) * blend)
            }
        } else {
            entity.intersectionNodeId = null
        }

        // --- C. MULTI-LANE CHANGING & OVERTAKING EVALUATION ---
        if (entity.targetLaneId == null &&
            lane.sameDirLaneCount > 1 &&
            distToLaneEnd > 22f &&
            entity.laneProgressMeters > 8f &&
            !mustStopAtStopLine
        ) {
            val blockedBySlowLeader = reusablePerception.hasLeader &&
                reusablePerception.leaderGapMeters < 18f &&
                (reusablePerception.leaderStoppedOrObstacle ||
                    reusablePerception.leaderSpeedMps < freeFlowMps * 0.72f)

            if (blockedBySlowLeader && profile.laneChangeWillingness > 0.30f) {
                // Prefer passing on inner (left) lane, else right lane if clear
                val chosenTarget = when {
                    lane.adjacentLeftLaneId != null && reusablePerception.canChangeLeft -> lane.adjacentLeftLaneId
                    lane.adjacentRightLaneId != null && reusablePerception.canChangeRight -> lane.adjacentRightLaneId
                    else -> null
                }
                if (chosenTarget != null) {
                    beginLaneChange(entity, lane, chosenTarget, isOvertake = true)
                }
            } else if (entity.overtakeReturnLaneId != null &&
                entity.overtakeReturnLaneId == lane.adjacentRightLaneId &&
                reusablePerception.canChangeRight &&
                (!reusablePerception.hasLeader || reusablePerception.leaderGapMeters > 22f)
            ) {
                beginLaneChange(entity, lane, lane.adjacentRightLaneId!!, isOvertake = false)
                entity.overtakeReturnLaneId = null
            }
        }

        // Active lane change progression
        if (entity.targetLaneId != null) {
            val targetLane = laneManager.getLane(entity.targetLaneId!!)
            if (targetLane == null) {
                entity.targetLaneId = null
                entity.laneChangeProgress = 0f
                entity.isOvertaking = false
            } else {
                val isLeftMove = targetLane.laneId == lane.adjacentLeftLaneId
                entity.wantsLeftIndicator = isLeftMove
                entity.wantsRightIndicator = !isLeftMove
                val changeRate = (0.42f + (v.forwardSpeedMps / 22f) * 0.32f).coerceIn(0.35f, 0.85f)
                entity.laneChangeProgress += dt * changeRate
                if (entity.laneChangeProgress >= 1f) {
                    val prevId = entity.currentLaneId
                    entity.currentLaneId = targetLane.laneId
                    entity.laneProgressMeters = entity.laneProgressMeters.coerceIn(0f, targetLane.lengthMeters - 1f)
                    if (entity.isOvertaking && targetLane.adjacentRightLaneId == prevId) {
                        entity.overtakeReturnLaneId = prevId
                    }
                    entity.targetLaneId = null
                    entity.laneChangeProgress = 0f
                    entity.isOvertaking = false
                    // Refresh route lookahead from new lane
                    entity.plannedLaneRoute.clear()
                    navigationSystem.ensureRouteLookahead(entity, 3, blockedSegmentIds, tickSalt)
                }
            }
        }

        // --- D. COMBINE STOP LINE + IDM CAR-FOLLOWING + PEDESTRIAN/PLAYER SAFETY ---
        var desiredSpeedMps = freeFlowMps
        if (mustStopAtStopLine) {
            val stopSpeed = if (distToStopLine <= 1.2f) {
                0f
            } else {
                sqrt(2f * profile.comfortBrakeMps2 * (distToStopLine - 0.8f).coerceAtLeast(0f))
            }
            desiredSpeedMps = min(desiredSpeedMps, stopSpeed)
        }

        val (hazardSpeedMps, hazardState) = computeHazardAndIdmSpeed(entity, desiredSpeedMps, dt, reusablePerception)
        desiredSpeedMps = min(desiredSpeedMps, hazardSpeedMps)

        // Subtle polite horn if player or stopped obstacle blocks the road for > 2.8s while light is green
        if (!mustStopAtStopLine &&
            reusablePerception.hasLeader &&
            reusablePerception.leaderStoppedOrObstacle &&
            reusablePerception.leaderGapMeters < 9f &&
            entity.stateTimerSec > 2.8f &&
            entity.hornCooldownSec <= 0f
        ) {
            entity.hornRequested = true
            entity.hornCooldownSec = 5.5f + profile.reactionTimeSec * 4f
        }

        // React politely to player horn nearby (briefly yield or nudge forward if clear)
        if (reusablePerception.playerHonkingNearby && entity.driverState == TrafficDriverState.STOP_FOR_OBSTACLE) {
            entity.deadlockYieldBoost += 1.5f
        }

        // Resolve final FSM state label: critical safety stops take top priority, while active
        // lane-changes / overtakes remain visible over routine car-following
        val isCriticalHazard = hazardState == TrafficDriverState.REACT_TO_PLAYER ||
            hazardState == TrafficDriverState.STOP_FOR_PEDESTRIAN ||
            hazardState == TrafficDriverState.STOP_FOR_OBSTACLE
        val resolvedState = when {
            isCriticalHazard -> hazardState
            mustStopAtStopLine && approachState != null -> approachState
            entity.targetLaneId != null && entity.isOvertaking -> TrafficDriverState.OVERTAKE
            entity.targetLaneId != null -> TrafficDriverState.CHANGE_LANE
            hazardState != null -> hazardState
            reusablePerception.hasLeader && reusablePerception.leaderGapMeters < 22f -> TrafficDriverState.FOLLOW_VEHICLE
            approachState != null -> approachState
            else -> TrafficDriverState.CRUISE
        }
        setState(entity, resolvedState)

        applyLongitudinalControl(entity, desiredSpeedMps, dt)
        steerAlongCurrentLane(entity, lane, dt)

        // --- E. STUCK DETECTION & RECOVERY ---
        updateStuckDetection(entity, dt, mustStopAtStopLine, blockedSegmentIds, tickSalt)
    }

    private fun computeHazardAndIdmSpeed(
        entity: TrafficVehicleEntity,
        baseDesiredMps: Float,
        dt: Float,
        p: TrafficPerceptionSystem.PerceptionResult
    ): Pair<Float, TrafficDriverState?> {
        val v = entity.vehicle
        val curSpeed = v.forwardSpeedMps.coerceAtLeast(0f)
        val profile = entity.driverProfile
        var cappedSpeed = baseDesiredMps
        var overrideState: TrafficDriverState? = null

        // 1. Player on-foot safety (highest priority — brake immediately & cleanly)
        if (p.hasPlayerOnFootHazard) {
            val safeGap = p.playerOnFootDistMeters
            val playerStopSpeed = when {
                safeGap < 4.0f -> 0f
                safeGap < 12.0f -> sqrt(2f * 5.8f * (safeGap - 3.6f).coerceAtLeast(0f))
                else -> baseDesiredMps * 0.65f
            }
            if (playerStopSpeed < cappedSpeed) {
                cappedSpeed = playerStopSpeed
                overrideState = TrafficDriverState.REACT_TO_PLAYER
            }
        }

        // 2. Pedestrian / crosswalk safety
        if (p.hasPedestrianHazard) {
            val pedGap = p.pedestrianDistMeters
            val pedStopSpeed = when {
                pedGap < 3.6f -> 0f
                pedGap < 13.0f -> sqrt(2f * 5.4f * (pedGap - 3.2f).coerceAtLeast(0f))
                else -> baseDesiredMps * 0.70f
            }
            if (pedStopSpeed < cappedSpeed) {
                cappedSpeed = pedStopSpeed
                overrideState = TrafficDriverState.STOP_FOR_PEDESTRIAN
            }
        }

        // 3. Intelligent Driver Model (IDM) longitudinal car-following
        if (p.hasLeader) {
            val s = p.leaderGapMeters.coerceAtLeast(0.15f)
            val deltaV = curSpeed - p.leaderSpeedMps
            val a = profile.comfortAccelMps2
            val b = profile.comfortBrakeMps2
            val sStar = profile.minGapMeters +
                max(0f, curSpeed * profile.preferredHeadwaySec + (curSpeed * deltaV) / (2f * sqrt(a * b)))

            val vRatio = if (baseDesiredMps > 0.2f) (curSpeed / baseDesiredMps).coerceIn(0f, 1.5f) else 1f
            val idmAccel = a * (1f - vRatio.pow(4) - (sStar / s).pow(2))
            val idmNextSpeed = (curSpeed + idmAccel * dt.coerceIn(0.016f, 0.12f)).coerceAtLeast(0f)

            // Hard emergency brake if gap collapses below standstill bumper margin
            val finalFollowSpeed = if (s < profile.minGapMeters * 0.85f) {
                0f
            } else {
                min(cappedSpeed, idmNextSpeed)
            }

            if (finalFollowSpeed < cappedSpeed - 0.05f || s < profile.minGapMeters * 1.4f) {
                cappedSpeed = finalFollowSpeed
                if (overrideState == null) {
                    overrideState = when {
                        p.leaderIsPlayer && (s < 11f || p.leaderStoppedOrObstacle) -> TrafficDriverState.REACT_TO_PLAYER
                        p.leaderStoppedOrObstacle && s < 10f -> TrafficDriverState.STOP_FOR_OBSTACLE
                        else -> TrafficDriverState.FOLLOW_VEHICLE
                    }
                }
            }
        }

        return cappedSpeed to overrideState
    }

    private fun applyLongitudinalControl(entity: TrafficVehicleEntity, targetMps: Float, dt: Float) {
        val v = entity.vehicle
        val tCfg = VehicleStabilitySpec.DEFAULT.traffic
        entity.targetSpeedMps = targetMps.coerceAtLeast(0f)
        val err = entity.targetSpeedMps - v.forwardSpeedMps
        val rawThrottle: Float
        val rawBrake: Float
        when {
            entity.targetSpeedMps <= 0.15f -> {
                rawThrottle = 0f
                rawBrake = 1.0f
            }
            err > 0.25f -> {
                rawThrottle = (err / 5.8f).coerceIn(0.14f, 0.88f)
                rawBrake = 0f
            }
            err < -0.45f -> {
                rawThrottle = 0f
                rawBrake = ((-err) / 5.0f).coerceIn(0.14f, 1.0f)
            }
            else -> {
                // Smooth cruise maintenance without bang-bang pitch chatter
                rawThrottle = if (entity.targetSpeedMps > 1.0f) 0.14f else 0f
                rawBrake = 0f
            }
        }
        val safeDt = dt.coerceIn(0.004f, 0.16f)
        if (entity.targetSpeedMps <= 0.15f) {
            entity.desiredThrottle = 0f
            entity.desiredBrake = rawBrake
        } else if (rawBrake >= 0.35f && rawBrake > entity.desiredBrake) {
            // Immediate firm braking onset for red lights, pedestrian yields, and hazard stops
            entity.desiredThrottle = 0f
            entity.desiredBrake = rawBrake
        } else {
            entity.desiredThrottle = MathUtil.damp(entity.desiredThrottle, rawThrottle, tCfg.throttleSmoothRatePerSec, safeDt)
            entity.desiredBrake = MathUtil.damp(entity.desiredBrake, rawBrake, tCfg.brakeSmoothRatePerSec, safeDt)
        }
    }

    private fun steerAlongCurrentLane(entity: TrafficVehicleEntity, lane: TrafficLane, dt: Float) {
        val v = entity.vehicle
        val tCfg = VehicleStabilitySpec.DEFAULT.traffic
        val speed = abs(v.forwardSpeedMps)
        val lookahead = (tCfg.minLookaheadMeters + speed * tCfg.lookaheadSpeedGainSec)
            .coerceIn(tCfg.minLookaheadMeters, tCfg.maxLookaheadMeters)
        val sampleS = (entity.laneProgressMeters + lookahead).coerceAtMost(lane.lengthMeters)
        val baseTarget = lane.sampleCenterline(sampleS)

        val targetPos = if (entity.targetLaneId != null) {
            val destLane = laneManager.getLane(entity.targetLaneId!!)
            if (destLane != null) {
                val destPt = destLane.sampleCenterline(sampleS.coerceAtMost(destLane.lengthMeters))
                val t = smoothStep(entity.laneChangeProgress)
                Vec3(
                    baseTarget.x + (destPt.x - baseTarget.x) * t,
                    baseTarget.y,
                    baseTarget.z + (destPt.z - baseTarget.z) * t
                )
            } else baseTarget
        } else baseTarget

        // Pure-pursuit heading error toward lookahead point + gentle cross-track Stanley damping
        val dx = targetPos.x - v.position.x
        val dz = targetPos.z - v.position.z
        val distSq = dx * dx + dz * dz
        val targetYawDeg = if (distSq > 0.25f) {
            Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
        } else {
            lane.yawDeg
        }
        val headingErrRad = MathUtil.normalizeAngleDeg(targetYawDeg - v.yawDeg) * MathUtil.DEG_TO_RAD

        var crossTrackRad = 0f
        if (entity.targetLaneId == null) {
            val idealNow = lane.sampleCenterline(entity.laneProgressMeters.coerceIn(0f, lane.lengthMeters))
            // Engine left vector of lane (+X = left when facing +Z): left = (dirZ, -dirX)
            val laneLeftX = lane.dirZ
            val laneLeftZ = -lane.dirX
            val crossTrackErr = (idealNow.x - v.position.x) * laneLeftX + (idealNow.z - v.position.z) * laneLeftZ
            crossTrackRad = atan2(
                (tCfg.crossTrackGain * crossTrackErr).toDouble(),
                (speed + tCfg.crossTrackSofteningMps).toDouble()
            ).toFloat()
        }

        val combinedAngleDeg = (headingErrRad * tCfg.headingGain + crossTrackRad) * MathUtil.RAD_TO_DEG
        val rawSteer = computeNormalizedSteerFromAngleDelta(
            deltaYawDeg = combinedAngleDeg,
            maxSteerDeg = v.category.maxSteerDeg,
            forwardSpeedMps = v.forwardSpeedMps
        )
        entity.desiredSteerNorm = applyRateLimitedSteer(entity, rawSteer, dt)
    }

    private fun steerTowardBezierLookahead(entity: TrafficVehicleEntity, lookaheadStep: Float, dt: Float) {
        val v = entity.vehicle
        val (targetPos, _) = laneManager.evaluateBezierTurn(
            entity.turnStartPos,
            entity.turnControlPos,
            entity.turnEndPos,
            (entity.turnProgress + lookaheadStep).coerceAtMost(1f)
        )
        val rawSteer = computeSteerToPoint(v.position, v.yawDeg, targetPos, v.category.maxSteerDeg, v.forwardSpeedMps)
        entity.desiredSteerNorm = applyRateLimitedSteer(entity, rawSteer, dt)
    }

    /**
     * Authoritative coordinate contract (Phase 3.3.4-R8):
     * - Engine forward = (+sin(yaw), +cos(yaw)), +yaw turns LEFT.
     * - `VehiclePhysicsSystem`: positive `cmd.steer` -> positive `steerAngleDeg` -> positive `yawRate` -> turns LEFT.
     * - Therefore positive `delta = desiredYawDeg - yawDeg` (target is to the LEFT) MUST produce POSITIVE steer!
     */
    internal fun computeSteerToPoint(
        pos: Vec3,
        yawDeg: Float,
        target: Vec3,
        maxSteerDeg: Float = 32f,
        forwardSpeedMps: Float = 8f
    ): Float {
        val dx = target.x - pos.x
        val dz = target.z - pos.z
        if (dx * dx + dz * dz < 0.09f) return 0f
        val desiredYawDeg = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
        val delta = MathUtil.normalizeAngleDeg(desiredYawDeg - yawDeg)
        return computeNormalizedSteerFromAngleDelta(delta, maxSteerDeg, forwardSpeedMps)
    }

    private fun computeNormalizedSteerFromAngleDelta(
        deltaYawDeg: Float,
        maxSteerDeg: Float,
        forwardSpeedMps: Float
    ): Float {
        val tCfg = VehicleStabilitySpec.DEFAULT.traffic
        val denom = maxSteerDeg.coerceIn(22f, 42f)
        val speedFade = (abs(forwardSpeedMps) / tCfg.lowSpeedSteerFadeMps.coerceAtLeast(0.2f)).coerceIn(0f, 1f)
        val signedSteer = (deltaYawDeg / denom) * tCfg.steeringSign * speedFade
        if (abs(signedSteer) < tCfg.steerDeadzoneNorm) return 0f
        return signedSteer.coerceIn(-1f, 1f)
    }

    private fun applyRateLimitedSteer(entity: TrafficVehicleEntity, targetSteer: Float, dt: Float): Float {
        val tCfg = VehicleStabilitySpec.DEFAULT.traffic
        val safeDt = dt.coerceIn(0.004f, 0.16f)
        val maxStep = tCfg.maxSteerRatePerSec * safeDt
        val clampedTarget = targetSteer.coerceIn(-1f, 1f)
        val delta = (clampedTarget - entity.prevDesiredSteerNorm).coerceIn(-maxStep, maxStep)
        val next = (entity.prevDesiredSteerNorm + delta).coerceIn(-1f, 1f)
        entity.prevDesiredSteerNorm = next
        return next
    }

    private fun beginLaneChange(
        entity: TrafficVehicleEntity,
        fromLane: TrafficLane,
        toLaneId: String,
        isOvertake: Boolean
    ) {
        entity.targetLaneId = toLaneId
        entity.laneChangeProgress = 0f
        entity.isOvertaking = isOvertake
        entity.laneChangeFromOffsetX = fromLane.dirX
        entity.laneChangeFromOffsetZ = fromLane.dirZ
    }

    private fun updateParkingManeuver(
        entity: TrafficVehicleEntity,
        dt: Float,
        parkingSpotProvider: (String) -> TrafficParkingSpot?
    ) {
        val spotId = entity.targetParkingSpotId
        val spot = spotId?.let { parkingSpotProvider(it) }
        if (spot == null) {
            setState(entity, TrafficDriverState.CRUISE)
            return
        }
        val v = entity.vehicle
        if (entity.driverState == TrafficDriverState.PARK_VEHICLE) {
            val dx = spot.position.x - v.position.x
            val dz = spot.position.z - v.position.z
            val dist = sqrt(dx * dx + dz * dz)
            if (dist < 1.3f) {
                entity.targetSpeedMps = 0f
                entity.desiredThrottle = 0f
                entity.desiredBrake = 1f
                entity.desiredSteerNorm = 0f
                entity.wantsRightIndicator = false
                entity.wantsLeftIndicator = false
            } else {
                entity.wantsRightIndicator = true
                applyLongitudinalControl(entity, min(3.4f, dist * 0.9f), dt)
                val rawSteer = computeSteerToPoint(v.position, v.yawDeg, spot.position, v.category.maxSteerDeg, max(v.forwardSpeedMps, 1.5f))
                entity.desiredSteerNorm = applyRateLimitedSteer(entity, rawSteer, dt)
            }
        } else {
            // EXIT_PARKING
            val dx = spot.exitPos.x - v.position.x
            val dz = spot.exitPos.z - v.position.z
            val dist = sqrt(dx * dx + dz * dz)
            entity.wantsLeftIndicator = true
            applyLongitudinalControl(entity, 3.6f, dt)
            val rawSteer = computeSteerToPoint(v.position, v.yawDeg, spot.exitPos, v.category.maxSteerDeg, max(v.forwardSpeedMps, 1.5f))
            entity.desiredSteerNorm = applyRateLimitedSteer(entity, rawSteer, dt)
            if (dist < 2.4f) {
                entity.currentLaneId = spot.linkedLaneId
                val lane = laneManager.getLane(spot.linkedLaneId)
                if (lane != null) {
                    val pdx = v.position.x - lane.startPos.x
                    val pdz = v.position.z - lane.startPos.z
                    entity.laneProgressMeters = (pdx * lane.dirX + pdz * lane.dirZ).coerceIn(1f, lane.lengthMeters - 2f)
                }
                entity.targetParkingSpotId = null
                entity.parkingCruiseCooldownSec = 32f
                entity.wantsLeftIndicator = false
                setState(entity, TrafficDriverState.CRUISE)
            }
        }
    }

    private fun updateStuckDetection(
        entity: TrafficVehicleEntity,
        dt: Float,
        waitingLegallyForSignal: Boolean,
        blockedSegmentIds: Set<String>,
        tickSalt: Int
    ) {
        if (waitingLegallyForSignal ||
            entity.driverState == TrafficDriverState.STOP_FOR_RED_LIGHT ||
            entity.driverState == TrafficDriverState.STOP_FOR_PEDESTRIAN ||
            entity.driverState == TrafficDriverState.REACT_TO_PLAYER
        ) {
            entity.stuckTimerSec = (entity.stuckTimerSec - dt * 0.5f).coerceAtLeast(0f)
            return
        }

        val moved = entity.vehicle.position.distanceTo(entity.lastProgressPos)
        if (moved > 1.2f || entity.vehicle.speedKmh > 4.5f) {
            entity.lastProgressPos = entity.vehicle.position
            entity.stuckTimerSec = 0f
        } else {
            entity.stuckTimerSec += dt
            if (entity.stuckTimerSec > 5.5f) {
                // Attempt clean lane change or brief reverse recovery
                entity.stuckTimerSec = 0f
                entity.reverseRecoverTimerSec = 1.25f
                entity.plannedLaneRoute.clear()
                navigationSystem.ensureRouteLookahead(entity, 3, blockedSegmentIds, tickSalt + 7)
                setState(entity, TrafficDriverState.RECOVER_STUCK)
            }
        }
    }

    private fun setState(entity: TrafficVehicleEntity, next: TrafficDriverState) {
        if (entity.driverState != next) {
            entity.driverState = next
            entity.stateTimerSec = 0f
        }
    }

    private fun smoothStep(tRaw: Float): Float {
        val t = tRaw.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
