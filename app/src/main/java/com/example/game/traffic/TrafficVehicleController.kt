package com.example.game.traffic

import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.physics.VehicleCollisionResolution
import com.example.game.vehicle.VehicleControlCommand
import com.example.game.vehicle.VehicleDamageTier
import com.example.game.vehicle.VehicleDriveType
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleOccupancyState
import com.example.game.vehicle.VehiclePhysicsSystem
import com.example.game.vehicle.VehicleStabilitySpec
import com.example.game.world.WorldManager
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bridges autonomous AI driving commands into smooth, coherent vehicle motion across all LOD tiers:
 * - NEAR LOD: Uses the real Phase 2.3 VehiclePhysicsSystem (4-wheel suspension, slope pitch/roll,
 *   2-wheel lean, gearboxes, tire spin, collision response) blended gently with lane centering so
 *   nearby vehicles look and collide identically to player vehicles.
 * - MEDIUM / FAR LOD: Smooth terrain-sampled kinematic lane progression with wheel spin, brake/turn
 *   lights, and pitch alignment — guaranteeing zero teleports or popping during LOD transitions.
 * - NPC Driver Choreography: Handles NPC walking to/from vehicle, door open/close, seated posture,
 *   and explicit VehicleOccupancyState transitions with strict single-seat exclusivity.
 */
class TrafficVehicleController(
    private val world: WorldManager,
    private val laneManager: TrafficLaneManager,
    private val intersectionManager: IntersectionManager,
    private val parkingManager: TrafficParkingManager,
    private val incidentManager: TrafficIncidentManager,
    private val physicsSystem: VehiclePhysicsSystem
) {
    private val kinematicCollisionRes = VehicleCollisionResolution()

    /**
     * Steps physical motion, lane progress, intersection transitions, lights, and NPC driver choreography.
     * Returns impact speed in m/s if a notable collision occurred this frame.
     */
    fun stepEntity(
        entity: TrafficVehicleEntity,
        dt: Float,
        elapsedWorldSec: Float,
        allVehicles: List<VehicleInstance>,
        playerVehicle: VehicleInstance?,
        perception: TrafficPerceptionSystem
    ): Float {
        val v = entity.vehicle
        val tCfg = VehicleStabilitySpec.DEFAULT.traffic
        entity.prevPosition = v.position
        if (entity.collisionGraceTimerSec > 0f) {
            entity.collisionGraceTimerSec = (entity.collisionGraceTimerSec - dt).coerceAtLeast(0f)
        }

        // Consume any vehicle-to-vehicle impact already resolved against this traffic car by VehicleManager
        val pendingImpact = v.pendingTrafficImpactSpeedMps
        val pendingInvolvedPlayer = v.pendingTrafficImpactInvolvedPlayer
        v.pendingTrafficImpactSpeedMps = 0f
        v.pendingTrafficImpactInvolvedPlayer = false
        if (pendingImpact > 0.1f) {
            entity.collisionGraceTimerSec = max(entity.collisionGraceTimerSec, tCfg.postCollisionGraceSec)
        }

        // 1. Handle parked & NPC driver entry/exit choreography before moving the vehicle
        if (entity.driverPhase != NpcDriverPhase.SEATED_DRIVING) {
            stepDriverChoreography(entity, dt, perception)
            return pendingImpact
        }

        // Ensure occupancy stays explicitly NPC_CONTROLLED while driving
        if (v.occupancyState != VehicleOccupancyState.DISABLED_DAMAGED) {
            v.occupancyState = VehicleOccupancyState.NPC_CONTROLLED
            v.driverNpcId = entity.driverNpcId
        }

        // Sync AI indicator & hazard intent onto VehicleInstance
        v.hazardsOn = entity.wantsHazards
        v.leftIndicatorOn = entity.wantsHazards || entity.wantsLeftIndicator
        v.rightIndicatorOn = entity.wantsHazards || entity.wantsRightIndicator
        v.headlightsOn = true // Daylight running / golden-hour visibility for oncoming traffic

        var impactSpeed = pendingImpact

        // 2. Step vehicle kinematics based on LOD tier
        if (entity.lodLevel.fullPhysics && !entity.inIntersectionTurn && entity.driverState != TrafficDriverState.PARK_VEHICLE) {
            // NEAR LOD: Real VehiclePhysicsSystem + gentle non-conflicting lateral & heading stabilization
            v.engineRunning = v.category.hasEngine && v.damageTier != VehicleDamageTier.ENGINE_DISABLED
            v.physicsActive = true
            val cmd = VehicleControlCommand(
                throttle = entity.desiredThrottle,
                brakeReverse = entity.desiredBrake,
                steer = entity.desiredSteerNorm,
                handbrake = entity.targetSpeedMps <= 0.1f && abs(v.forwardSpeedMps) < 0.4f
            )
            val stepRes = physicsSystem.stepVehicle(
                vehicle = v,
                cmd = cmd,
                allVehicles = allVehicles,
                manualTransmission = false,
                dt = dt
            )
            if (stepRes.impactSpeedMps > impactSpeed) impactSpeed = stepRes.impactSpeedMps
            if (impactSpeed > 0.1f || stepRes.vehicleImpactSpeedMps > 0.05f) {
                entity.collisionGraceTimerSec = max(entity.collisionGraceTimerSec, tCfg.postCollisionGraceSec)
            }

            // Update lane progress from real integrated world position
            updateLaneProgressFromWorldPosition(entity)

            // Gentle lateral-only centering & yaw alignment assist (never overwrites Y elevation or fights collisions)
            if (entity.collisionGraceTimerSec <= 0f &&
                impactSpeed <= 0.1f &&
                entity.targetLaneId == null &&
                abs(v.forwardSpeedMps) > 0.5f &&
                entity.driverState != TrafficDriverState.HANDLE_COLLISION &&
                entity.driverState != TrafficDriverState.RECOVER_STUCK &&
                entity.driverState != TrafficDriverState.EXIT_PARKING
            ) {
                val lane = laneManager.getLane(entity.currentLaneId)
                if (lane != null) {
                    val ideal = lane.sampleCenterline(entity.laneProgressMeters.coerceIn(0f, lane.lengthMeters))
                    val laneLeftX = lane.dirZ
                    val laneLeftZ = -lane.dirX
                    val latErr = (ideal.x - v.position.x) * laneLeftX + (ideal.z - v.position.z) * laneLeftZ
                    val headingErr = abs(shortestAngleDelta(v.yawDeg, lane.yawDeg))
                    if (abs(latErr) <= tCfg.nearLaneCenterAssistMaxMeters && headingErr < 22f) {
                        val latCorr = latErr * (1f - kotlin.math.exp((-tCfg.nearLaneCenterAssistRatePerSec * dt).toDouble()).toFloat())
                        v.position = Vec3(
                            v.position.x + laneLeftX * latCorr,
                            v.position.y,
                            v.position.z + laneLeftZ * latCorr
                        )
                        if (headingErr < 14f && abs(latErr) < 0.55f) {
                            v.yawDeg = dampAngleDeg(v.yawDeg, lane.yawDeg, tCfg.nearLaneYawAssistRatePerSec, dt)
                            val sY = MathUtil.sinDeg(v.yawDeg)
                            val cY = MathUtil.cosDeg(v.yawDeg)
                            v.velocity = Vec3(
                                sY * v.forwardSpeedMps + cY * v.lateralSpeedMps,
                                v.velocity.y,
                                cY * v.forwardSpeedMps - sY * v.lateralSpeedMps
                            )
                        }
                    }
                }
            }

            if (impactSpeed > 3.2f) {
                val nearPlayerCar = pendingInvolvedPlayer || (playerVehicle != null &&
                    playerVehicle.position.distanceTo(v.position) < (v.category.halfLength + playerVehicle.category.halfLength + 1.8f))
                incidentManager.recordVehicleImpact(
                    entity = entity,
                    impactSpeedMps = impactSpeed,
                    involvedPlayer = nearPlayerCar,
                    elapsedWorldSec = elapsedWorldSec,
                    damageAlreadyApplied = stepRes.vehicleDamageApplied || pendingImpact >= 3.2f
                )
            }
        } else {
            // MEDIUM/FAR LOD or smooth Bezier intersection turn / parking glide
            v.physicsActive = false
            val kinImpact = stepKinematicMotion(entity, dt, allVehicles, playerVehicle, elapsedWorldSec, pendingImpact, pendingInvolvedPlayer)
            if (kinImpact > impactSpeed) impactSpeed = kinImpact
        }

        // 3. Check intersection entry / exit & parking arrival transitions
        advanceLaneAndIntersectionTransitions(entity, perception)

        // 4. Keep seated NPC driver anchored precisely to the smoothed driver seat
        syncSeatedDriverTransform(entity)
        return impactSpeed
    }

    private fun stepKinematicMotion(
        entity: TrafficVehicleEntity,
        dt: Float,
        allVehicles: List<VehicleInstance>,
        playerVehicle: VehicleInstance?,
        elapsedWorldSec: Float,
        pendingImpact: Float,
        pendingInvolvedPlayer: Boolean
    ): Float {
        val v = entity.vehicle
        val cat = v.category
        val profile = entity.driverProfile
        val stability = VehicleStabilitySpec.profileFor(cat)
        val tCfg = VehicleStabilitySpec.DEFAULT.traffic
        val safeDt = dt.coerceIn(0.004f, 0.05f)
        val maxAccel = profile.comfortAccelMps2 * 1.15f
        val maxBrake = profile.comfortBrakeMps2 * 1.55f

        val curSpeed = v.forwardSpeedMps
        val inCollisionPause = entity.driverState == TrafficDriverState.HANDLE_COLLISION || pendingImpact > 0.5f || v.isEngineDisabled
        val target = if (inCollisionPause) 0f else entity.targetSpeedMps
        val nextSpeed = when {
            target > curSpeed -> (curSpeed + maxAccel * safeDt).coerceAtMost(target)
            target < curSpeed -> (curSpeed - maxBrake * safeDt).coerceAtLeast(target)
            else -> target
        }

        v.forwardSpeedMps = nextSpeed
        v.lateralSpeedMps = 0f
        v.engineRunning = cat.hasEngine && !v.isEngineDisabled
        v.brakeLightsOn = (target < curSpeed - 0.5f) || (abs(nextSpeed) < 0.25f && entity.desiredBrake > 0.3f)
        v.reverseLightsOn = nextSpeed < -0.1f

        val travelDist = nextSpeed * safeDt
        val prevYaw = v.yawDeg
        val wheelbase = (cat.wheelFrontZ - cat.wheelRearZ).coerceAtLeast(1.0f)

        if (inCollisionPause) {
            // Decelerate cleanly without snapping back onto lane rails
            val decelX = v.position.x + v.velocity.x * safeDt * 0.35f
            val decelZ = v.position.z + v.velocity.z * safeDt * 0.35f
            val decelY = physicsSystem.sampleSupportHeight(decelX, decelZ, v.position.y)
            v.position = Vec3(decelX, decelY, decelZ)
            v.yawRateDegPerSec = MathUtil.damp(v.yawRateDegPerSec, 0f, stability.yawRateDamping, safeDt)
            v.steerAngleDeg = MathUtil.damp(v.steerAngleDeg, 0f, stability.steerSelfCenterRate, safeDt)
        } else if (entity.driverState == TrafficDriverState.PARK_VEHICLE ||
            entity.driverState == TrafficDriverState.EXIT_PARKING
        ) {
            val spot = entity.targetParkingSpotId?.let { parkingManager.getSpot(it) }
            if (spot != null) {
                val dest = if (entity.driverState == TrafficDriverState.PARK_VEHICLE) spot.position else spot.exitPos
                val dx = dest.x - v.position.x
                val dz = dest.z - v.position.z
                val dist = sqrt(dx * dx + dz * dz)
                if (dist > 0.15f) {
                    val step = travelDist.coerceAtMost(dist)
                    val nx = v.position.x + (dx / dist) * step
                    val nz = v.position.z + (dz / dist) * step
                    val ny = physicsSystem.sampleSupportHeight(nx, nz, v.position.y)
                    v.position = Vec3(nx, ny, nz)
                    val targetYaw = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
                    v.yawDeg = stepRateLimitedYaw(v.yawDeg, targetYaw, 6.5f, tCfg.kinematicMaxYawRateDegPerSec, safeDt)
                }
                if (entity.driverState == TrafficDriverState.PARK_VEHICLE && dist < 1.35f) {
                    // Completed parking approach -> transition to parked state + NPC driver exit choreography
                    val parkY = physicsSystem.sampleSupportHeight(spot.position.x, spot.position.z, v.position.y)
                    v.position = Vec3(spot.position.x, parkY, spot.position.z)
                    v.yawDeg = spot.yawDeg
                    v.forwardSpeedMps = 0f
                    v.velocity = Vec3.ZERO
                    v.yawRateDegPerSec = 0f
                    v.steerAngleDeg = 0f
                    v.handbrakeActive = true
                    v.engineRunning = false
                    v.occupancyState = VehicleOccupancyState.PARKED
                    parkingManager.markOccupied(spot.spotId, entity.trafficId)
                    entity.parkingWaitSec = 10f + (entity.trafficId % 8) * 1.8f
                    entity.driverPhase = NpcDriverPhase.EXITING_VEHICLE
                    entity.driverPhaseTimerSec = 0f
                }
            }
        } else if (entity.inIntersectionTurn) {
            // Advance smoothly along Bezier turn arc with walkable bridge/ground elevation
            val arcLen = entity.turnArcLengthMeters.coerceAtLeast(4f)
            entity.turnProgress = (entity.turnProgress + (travelDist / arcLen)).coerceIn(0f, 1.05f)
            val (pos, tangent) = laneManager.evaluateBezierTurn(
                entity.turnStartPos,
                entity.turnControlPos,
                entity.turnEndPos,
                entity.turnProgress.coerceAtMost(1f)
            )
            val turnY = physicsSystem.sampleSupportHeight(pos.x, pos.z, v.position.y)
            v.position = Vec3(pos.x, MathUtil.damp(v.position.y, turnY, stability.groundFollowRatePerSec, safeDt), pos.z)
            val targetYaw = Math.toDegrees(atan2(tangent.x.toDouble(), tangent.z.toDouble())).toFloat()
            v.yawDeg = stepRateLimitedYaw(v.yawDeg, targetYaw, 9.0f, tCfg.kinematicMaxYawRateDegPerSec, safeDt)
        } else if (entity.collisionGraceTimerSec > 0f) {
            // Post-collision grace window: glide smoothly along current heading instead of snapping back into obstacle
            val sinCur = MathUtil.sinDeg(v.yawDeg)
            val cosCur = MathUtil.cosDeg(v.yawDeg)
            val nx = v.position.x + sinCur * travelDist * 0.65f
            val nz = v.position.z + cosCur * travelDist * 0.65f
            val ny = physicsSystem.sampleSupportHeight(nx, nz, v.position.y)
            v.position = Vec3(nx, MathUtil.damp(v.position.y, ny, stability.groundFollowRatePerSec, safeDt), nz)
            updateLaneProgressFromWorldPosition(entity)
        } else {
            val lane = laneManager.getLane(entity.currentLaneId)
            if (lane != null) {
                entity.laneProgressMeters = (entity.laneProgressMeters + travelDist).coerceIn(0f, lane.lengthMeters + 1.5f)
                val basePt = lane.sampleCenterline(entity.laneProgressMeters.coerceAtMost(lane.lengthMeters))
                var desiredPos = basePt
                var targetYaw = lane.yawDeg

                if (entity.targetLaneId != null) {
                    val destLane = laneManager.getLane(entity.targetLaneId!!)
                    if (destLane != null) {
                        val t = entity.laneChangeProgress.coerceIn(0f, 1f)
                        val smooth = t * t * (3f - 2f * t)
                        val destPt = destLane.sampleCenterline(entity.laneProgressMeters.coerceAtMost(destLane.lengthMeters))
                        desiredPos = Vec3(
                            basePt.x + (destPt.x - basePt.x) * smooth,
                            basePt.y,
                            basePt.z + (destPt.z - basePt.z) * smooth
                        )
                        // Lookahead along lane-change curve (avoids jittery frame-to-frame chord atan2 at low speed)
                        val lookS = (entity.laneProgressMeters + 6.0f).coerceAtMost(lane.lengthMeters)
                        val lookBase = lane.sampleCenterline(lookS)
                        val lookDest = destLane.sampleCenterline(lookS.coerceAtMost(destLane.lengthMeters))
                        val tAhead = (t + 0.22f).coerceIn(0f, 1f)
                        val smoothAhead = tAhead * tAhead * (3f - 2f * tAhead)
                        val aheadX = lookBase.x + (lookDest.x - lookBase.x) * smoothAhead
                        val aheadZ = lookBase.z + (lookDest.z - lookBase.z) * smoothAhead
                        val mdx = aheadX - desiredPos.x
                        val mdz = aheadZ - desiredPos.z
                        if (mdx * mdx + mdz * mdz > 0.25f) {
                            targetYaw = Math.toDegrees(atan2(mdx.toDouble(), mdz.toDouble())).toFloat()
                        }
                    }
                }

                // Blend smoothly toward desired lane point to avoid single-frame jumps after LOD transitions
                val posBlend = 1f - kotlin.math.exp((-14f * safeDt).toDouble()).toFloat()
                val nx = MathUtil.lerp(v.position.x, desiredPos.x, posBlend)
                val nz = MathUtil.lerp(v.position.z, desiredPos.z, posBlend)
                val ny = physicsSystem.sampleSupportHeight(nx, nz, v.position.y)
                val smoothY = MathUtil.damp(v.position.y, ny, stability.groundFollowRatePerSec, safeDt)
                v.position = Vec3(nx, smoothY, nz)
                v.yawDeg = stepRateLimitedYaw(v.yawDeg, targetYaw, 8.5f, tCfg.kinematicMaxYawRateDegPerSec, safeDt)
            }
        }

        // Physical Ackermann curvature-based yaw rate & front steering (frame-rate independent at 30/45/60 FPS)
        val actualYawDelta = shortestAngleDelta(prevYaw, v.yawDeg)
        val instantaneousYawRate = (actualYawDelta / safeDt).coerceIn(-tCfg.kinematicMaxYawRateDegPerSec, tCfg.kinematicMaxYawRateDegPerSec)
        v.yawRateDegPerSec = MathUtil.damp(v.yawRateDegPerSec, instantaneousYawRate, stability.yawRateDamping, safeDt)
        if (!inCollisionPause) {
            val steerTargetDeg = if (abs(nextSpeed) > 0.6f) {
                val yawRateRad = v.yawRateDegPerSec * MathUtil.DEG_TO_RAD
                val ackermannSteerRad = atan(((wheelbase * yawRateRad) / abs(nextSpeed).coerceAtLeast(2.2f)).toDouble()).toFloat()
                (ackermannSteerRad * MathUtil.RAD_TO_DEG * tCfg.kinematicSteerCurvatureGain)
                    .coerceIn(-cat.maxSteerDeg * 0.85f, cat.maxSteerDeg * 0.85f)
            } else {
                0f
            }
            v.steerAngleDeg = MathUtil.damp(v.steerAngleDeg, steerTargetDeg, 9.0f, safeDt)
            if (abs(v.steerAngleDeg) < 0.04f && abs(steerTargetDeg) < 0.04f) v.steerAngleDeg = 0f
        }

        // Update velocity vector, wheel rotation, bicycle pedals, slope pitch, and physical body roll / 2-wheel lean
        val sinY = MathUtil.sinDeg(v.yawDeg)
        val cosY = MathUtil.cosDeg(v.yawDeg)
        v.velocity = Vec3(sinY * nextSpeed, 0f, cosY * nextSpeed)

        val wheelCirc = (2.0 * Math.PI * cat.wheelRadius).toFloat().coerceAtLeast(0.5f)
        val rawSpin = (v.wheelSpinDeg + (travelDist / wheelCirc) * 360f) % 360f
        v.wheelSpinDeg = if (rawSpin < 0f) rawSpin + 360f else rawSpin
        if (cat.driveType == VehicleDriveType.BICYCLE && abs(nextSpeed) > 0.2f) {
            val rawPedal = (v.pedalSpinDeg + nextSpeed * safeDt * 145f) % 360f
            v.pedalSpinDeg = if (rawPedal < 0f) rawPedal + 360f else rawPedal
        }
        v.engineRpm = if (cat.hasEngine && v.engineRunning) {
            (950f + abs(nextSpeed) * 180f).coerceIn(850f, 6500f)
        } else 0f

        // Bridge-aware terrain slope pitch alignment with rate limiting
        val frontY = physicsSystem.sampleSupportHeight(v.position.x + sinY * cat.wheelFrontZ, v.position.z + cosY * cat.wheelFrontZ, v.position.y)
        val rearY = physicsSystem.sampleSupportHeight(v.position.x + sinY * cat.wheelRearZ, v.position.z + cosY * cat.wheelRearZ, v.position.y)
        val targetPitch = -Math.toDegrees(atan2((frontY - rearY).toDouble(), wheelbase.toDouble())).toFloat()
            .coerceIn(-stability.maxPitchAngleDeg, stability.maxPitchAngleDeg)
        v.pitchDeg = stability.stepRateLimitedAngle(
            currentDeg = v.pitchDeg,
            targetDeg = targetPitch,
            dampingRatePerSec = stability.pitchDampingRatePerSec,
            maxRateDegPerSec = stability.maxPitchRateDegPerSec,
            minAngleDeg = -stability.maxPitchAngleDeg,
            maxAngleDeg = stability.maxPitchAngleDeg,
            dt = safeDt
        )

        val latAccel = nextSpeed * (v.yawRateDegPerSec * MathUtil.DEG_TO_RAD)
        if (cat.isTwoWheeler) {
            val speedBlend = ((abs(nextSpeed) - 0.6f) / 3.0f).coerceIn(0f, 1f)
            val eqLean = -Math.toDegrees(atan((latAccel / 9.81f).toDouble())).toFloat() * speedBlend
            v.leanDeg = stability.stepRateLimitedAngle(
                currentDeg = v.leanDeg,
                targetDeg = eqLean,
                dampingRatePerSec = stability.rollDampingRatePerSec,
                maxRateDegPerSec = stability.maxRollRateDegPerSec,
                minAngleDeg = -stability.maxRollAngleDeg,
                maxAngleDeg = stability.maxRollAngleDeg,
                dt = safeDt
            )
            v.rollDeg = v.leanDeg
        } else {
            val cornerRoll = (latAccel * stability.cornerRollLatAccelGain)
                .coerceIn(-stability.maxCornerRollDeg, stability.maxCornerRollDeg)
            v.rollDeg = stability.stepRateLimitedAngle(
                currentDeg = v.rollDeg,
                targetDeg = cornerRoll,
                dampingRatePerSec = stability.rollDampingRatePerSec,
                maxRateDegPerSec = stability.maxRollRateDegPerSec,
                minAngleDeg = -stability.maxRollAngleDeg,
                maxAngleDeg = stability.maxRollAngleDeg,
                dt = safeDt
            )
            v.leanDeg = 0f
        }
        for (c in 0 until 4) {
            v.wheelCompression[c] = MathUtil.damp(v.wheelCompression[c], 0f, stability.wheelCompressionDamping, safeDt)
        }

        // Exact 2D SAT OBB separation & impact resolution against player, parked, and other traffic vehicles
        var impactSpeed = pendingImpact
        var involvedPlayer = pendingInvolvedPlayer
        var separatedAny = false
        val solver = physicsSystem.vehicleCollisionSolver

        for (iter in 0 until 2) {
            var hitIter = false
            for (i in allVehicles.indices) {
                val other = allVehicles[i]
                if (other === v) continue
                val hit = solver.resolvePair(
                    a = v,
                    b = other,
                    worldMinBound = -WorldManager.WORLD_HALF_EXTENT,
                    worldMaxBound = WorldManager.WORLD_HALF_EXTENT,
                    applyDamage = true,
                    out = kinematicCollisionRes
                )
                if (hit) {
                    hitIter = true
                    separatedAny = true
                    if (kinematicCollisionRes.normalClosingSpeedMps > impactSpeed) {
                        impactSpeed = kinematicCollisionRes.normalClosingSpeedMps
                    }
                    if (playerVehicle != null && other.id == playerVehicle.id) {
                        involvedPlayer = true
                    }
                }
            }
            if (!hitIter) break
        }

        if (separatedAny) {
            entity.collisionGraceTimerSec = max(entity.collisionGraceTimerSec, tCfg.postCollisionGraceSec)
            val ny = physicsSystem.sampleSupportHeight(v.position.x, v.position.z, v.position.y)
            v.position = Vec3(v.position.x, ny, v.position.z)
            if (!entity.inIntersectionTurn) {
                updateLaneProgressFromWorldPosition(entity)
            }
        }

        if (impactSpeed > 3.2f) {
            incidentManager.recordVehicleImpact(
                entity = entity,
                impactSpeedMps = impactSpeed,
                involvedPlayer = involvedPlayer,
                elapsedWorldSec = elapsedWorldSec,
                damageAlreadyApplied = true
            )
        }
        v.updateRenderPose(safeDt)
        return impactSpeed
    }

    private fun advanceLaneAndIntersectionTransitions(
        entity: TrafficVehicleEntity,
        perception: TrafficPerceptionSystem
    ) {
        if (entity.driverState == TrafficDriverState.PARK_VEHICLE ||
            entity.driverState == TrafficDriverState.EXIT_PARKING
        ) return

        // Finish active intersection turn
        if (entity.inIntersectionTurn) {
            if (entity.turnProgress >= 0.99f) {
                val nextId = entity.pendingNextLaneId
                intersectionManager.releaseReservation(entity)
                entity.inIntersectionTurn = false
                entity.intersectionNodeId = null
                entity.turnProgress = 0f
                entity.pendingNextLaneId = null
                val v = entity.vehicle
                v.lateralSpeedMps = 0f
                v.yawRateDegPerSec *= 0.35f
                if (nextId != null && laneManager.getLane(nextId) != null) {
                    entity.currentLaneId = nextId
                    entity.laneProgressMeters = 0.5f
                    entity.currentDistrict = laneManager.getLane(nextId)!!.district
                }
            }
            return
        }

        val lane = laneManager.getLane(entity.currentLaneId) ?: return

        // Occasional realistic civilian parking initiation on curb/lot-linked streets
        if (entity.parkingCruiseCooldownSec <= 0f &&
            entity.targetParkingSpotId == null &&
            !entity.vehicle.category.isTwoWheeler &&
            lane.parkingSpotIds.isNotEmpty() &&
            entity.vehicle.speedKmh < 42f &&
            (entity.trafficId + (entity.aiTickCounter / 20)) % 9 == 0
        ) {
            val reserved = parkingManager.findAndReserveNearbySpot(entity, lane, perception)
            if (reserved != null) {
                entity.targetParkingSpotId = reserved.spotId
                entity.driverState = TrafficDriverState.PARK_VEHICLE
                entity.stateTimerSec = 0f
                return
            }
        }

        // Transition into intersection Bezier curve when reaching the end of the current lane
        if (entity.laneProgressMeters >= lane.lengthMeters - 0.6f) {
            val nextLaneId = entity.plannedLaneRoute.removeFirstOrNull()
            val nextLane = nextLaneId?.let { laneManager.getLane(it) }
                ?: lane.connectedLaneIds.firstOrNull()?.let { laneManager.getLane(it) }
                ?: return

            val turnType = lane.turnByTargetLane[nextLane.laneId] ?: TrafficTurnType.STRAIGHT
            intersectionManager.acquireReservation(entity, lane, nextLane, turnType)

            entity.inIntersectionTurn = true
            entity.intersectionNodeId = lane.toNodeId
            entity.pendingNextLaneId = nextLane.laneId
            entity.pendingTurnType = turnType
            entity.turnStartPos = entity.vehicle.position
            entity.turnEndPos = nextLane.startPos
            entity.turnControlPos = laneManager.computeTurnControlPoint(lane, nextLane)
            entity.turnProgress = 0f

            val d01 = entity.turnStartPos.distanceTo(entity.turnControlPos)
            val d12 = entity.turnControlPos.distanceTo(entity.turnEndPos)
            entity.turnArcLengthMeters = (d01 + d12).coerceAtLeast(4.5f)
        }
    }

    /**
     * Choreographs NPC driver door opening, exiting after parking, brief sidewalk pause,
     * walking back to driver door, opening door, entering, closing door, and resuming driving.
     * Ensures strict single-seat occupancy and never duplicates the NPC.
     */
    private fun stepDriverChoreography(
        entity: TrafficVehicleEntity,
        dt: Float,
        perception: TrafficPerceptionSystem
    ) {
        val v = entity.vehicle
        val cat = v.category
        entity.driverPhaseTimerSec += dt
        v.forwardSpeedMps = 0f
        v.velocity = Vec3.ZERO
        v.handbrakeActive = true

        val sinY = MathUtil.sinDeg(v.yawDeg)
        val cosY = MathUtil.cosDeg(v.yawDeg)
        val leftX = cosY
        val leftZ = -sinY
        val doorStandDist = cat.halfWidth + 0.95f
        val doorStandPos = Vec3(
            v.position.x + leftX * doorStandDist,
            world.getTerrainHeight(v.position.x + leftX * doorStandDist, v.position.z + leftZ * doorStandDist),
            v.position.z + leftZ * doorStandDist
        )
        val sidewalkWaitPos = Vec3(
            v.position.x + leftX * (doorStandDist + 2.2f),
            world.getTerrainHeight(v.position.x + leftX * (doorStandDist + 2.2f), v.position.z + leftZ * (doorStandDist + 2.2f)),
            v.position.z + leftZ * (doorStandDist + 2.2f)
        )

        when (entity.driverPhase) {
            NpcDriverPhase.EXITING_VEHICLE -> {
                v.doorOpenAmount = (entity.driverPhaseTimerSec / 0.45f).coerceIn(0f, 1f)
                entity.driverWorldPos = doorStandPos
                entity.driverYawDeg = MathUtil.normalizeAngleDeg(v.yawDeg + 90f)
                if (entity.driverPhaseTimerSec >= 0.65f) {
                    v.doorOpenAmount = 0f
                    v.driverNpcId = -1
                    v.occupancyState = VehicleOccupancyState.PARKED
                    entity.driverPhase = NpcDriverPhase.WALKING_AWAY
                    entity.driverPhaseTimerSec = 0f
                }
            }
            NpcDriverPhase.WALKING_AWAY -> {
                val frac = (entity.driverPhaseTimerSec / 1.8f).coerceIn(0f, 1f)
                entity.driverWorldPos = Vec3(
                    MathUtil.lerp(doorStandPos.x, sidewalkWaitPos.x, frac),
                    sidewalkWaitPos.y,
                    MathUtil.lerp(doorStandPos.z, sidewalkWaitPos.z, frac)
                )
                entity.driverYawDeg = MathUtil.normalizeAngleDeg(v.yawDeg + 90f)
                if (entity.driverPhaseTimerSec >= entity.parkingWaitSec.coerceIn(6f, 22f)) {
                    // If the player climbed into the parked vehicle while NPC was away, gracefully abandon it
                    if (v.isOccupiedByPlayer || v.occupancyState == VehicleOccupancyState.PLAYER_CONTROLLED) {
                        entity.driverPhase = NpcDriverPhase.NONE
                    } else {
                        v.occupancyState = VehicleOccupancyState.RESERVED
                        entity.driverPhase = NpcDriverPhase.WALKING_TO_VEHICLE
                        entity.driverPhaseTimerSec = 0f
                    }
                }
            }
            NpcDriverPhase.WALKING_TO_VEHICLE -> {
                val frac = (entity.driverPhaseTimerSec / 1.5f).coerceIn(0f, 1f)
                entity.driverWorldPos = Vec3(
                    MathUtil.lerp(sidewalkWaitPos.x, doorStandPos.x, frac),
                    doorStandPos.y,
                    MathUtil.lerp(sidewalkWaitPos.z, doorStandPos.z, frac)
                )
                entity.driverYawDeg = MathUtil.normalizeAngleDeg(v.yawDeg - 90f)
                if (frac >= 1f) {
                    entity.driverPhase = NpcDriverPhase.OPENING_DOOR
                    entity.driverPhaseTimerSec = 0f
                }
            }
            NpcDriverPhase.OPENING_DOOR -> {
                v.doorOpenAmount = (entity.driverPhaseTimerSec / 0.35f).coerceIn(0f, 1f)
                entity.driverWorldPos = doorStandPos
                if (entity.driverPhaseTimerSec >= 0.4f) {
                    entity.driverPhase = NpcDriverPhase.ENTERING_VEHICLE
                    entity.driverPhaseTimerSec = 0f
                }
            }
            NpcDriverPhase.ENTERING_VEHICLE -> {
                v.doorOpenAmount = (1f - entity.driverPhaseTimerSec / 0.35f).coerceIn(0f, 1f)
                syncSeatedDriverTransform(entity)
                if (entity.driverPhaseTimerSec >= 0.45f) {
                    v.doorOpenAmount = 0f
                    v.driverNpcId = entity.driverNpcId
                    v.occupancyState = if (v.isEngineDisabled) {
                        VehicleOccupancyState.DISABLED_DAMAGED
                    } else {
                        VehicleOccupancyState.NPC_CONTROLLED
                    }
                    v.engineRunning = v.category.hasEngine && !v.isEngineDisabled
                    v.handbrakeActive = v.isEngineDisabled
                    entity.driverPhase = NpcDriverPhase.SEATED_DRIVING
                    entity.driverPhaseTimerSec = 0f
                    parkingManager.releaseByTrafficId(entity.trafficId)
                    entity.driverState = TrafficDriverState.EXIT_PARKING
                    entity.stateTimerSec = 0f
                }
            }
            NpcDriverPhase.PARKED_SEATED -> {
                syncSeatedDriverTransform(entity)
                if (entity.driverPhaseTimerSec >= entity.parkingWaitSec.coerceIn(5f, 15f)) {
                    val spot = entity.targetParkingSpotId?.let { parkingManager.getSpot(it) }
                    val lane = spot?.let { laneManager.getLane(it.linkedLaneId) }
                    val clearToMerge = spot == null || lane == null ||
                        perception.isPointClearOfVehicles(spot.exitPos.x, spot.exitPos.z, 6.5f, v.id)
                    if (clearToMerge && !v.isEngineDisabled) {
                        v.occupancyState = VehicleOccupancyState.NPC_CONTROLLED
                        v.engineRunning = v.category.hasEngine && !v.isEngineDisabled
                        v.handbrakeActive = false
                        entity.driverPhase = NpcDriverPhase.SEATED_DRIVING
                        parkingManager.releaseByTrafficId(entity.trafficId)
                        entity.driverState = TrafficDriverState.EXIT_PARKING
                        entity.stateTimerSec = 0f
                    }
                }
            }
            NpcDriverPhase.SEATED_DRIVING, NpcDriverPhase.NONE -> Unit
        }
        v.updateRenderPose(dt)
    }

    private fun updateLaneProgressFromWorldPosition(entity: TrafficVehicleEntity) {
        val lane = laneManager.getLane(entity.currentLaneId) ?: return
        val dx = entity.vehicle.position.x - lane.startPos.x
        val dz = entity.vehicle.position.z - lane.startPos.z
        entity.laneProgressMeters = (dx * lane.dirX + dz * lane.dirZ).coerceIn(0f, lane.lengthMeters + 2f)
    }

    fun syncSeatedDriverTransform(entity: TrafficVehicleEntity) {
        val v = entity.vehicle
        val seat = v.category.seatOffset
        val pos = if (v.renderPoseInitialized) v.renderPosition else v.position
        val yaw = if (v.renderPoseInitialized) v.renderYawDeg else v.yawDeg
        val sinY = MathUtil.sinDeg(yaw)
        val cosY = MathUtil.cosDeg(yaw)
        entity.driverWorldPos = Vec3(
            pos.x + sinY * seat.z + cosY * seat.x,
            pos.y + seat.y,
            pos.z + cosY * seat.z - sinY * seat.x
        )
        entity.driverYawDeg = yaw
    }

    private fun stepRateLimitedYaw(
        current: Float,
        target: Float,
        rate: Float,
        maxYawRateDegPerSec: Float,
        dt: Float
    ): Float {
        val damped = dampAngleDeg(current, target, rate, dt)
        val step = shortestAngleDelta(current, damped).coerceIn(-maxYawRateDegPerSec * dt, maxYawRateDegPerSec * dt)
        return MathUtil.normalizeAngleDeg(current + step)
    }

    private fun dampAngleDeg(current: Float, target: Float, rate: Float, dt: Float): Float {
        val delta = shortestAngleDelta(current, target)
        val step = delta * (1f - kotlin.math.exp((-rate * dt).toDouble()).toFloat())
        return MathUtil.normalizeAngleDeg(current + step)
    }

    private fun shortestAngleDelta(from: Float, to: Float): Float {
        var d = to - from
        while (d > 180f) d -= 360f
        while (d < -180f) d += 360f
        return d
    }
}
