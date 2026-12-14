package com.example.game.vehicle

import com.example.game.math.Vec3
import com.example.game.physics.PhysicsSystem
import com.example.game.settings.GameSettings
import com.example.game.world.NavigationRoute
import com.example.game.world.WorldManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

data class VehicleManagerStepResult(
    val transition: VehicleTransitionOutcome = VehicleTransitionOutcome(),
    val bannerMessage: String? = null,
    val distanceDrivenMeters: Float = 0f,
    val hornTriggeredAt: Vec3? = null
)

/**
 * Central Phase 2.3 Vehicle Subsystem coordinator owning:
 * - Deterministic parked vehicle world fleet (40 vehicles across all 8 districts)
 * - Lazy-cached GLB asset registry (`VehicleAssetManager`)
 * - Fixed-timestep vehicle physics & distance-based simulation activation
 * - Damage/health & safe recovery (`VehicleDamageSystem`)
 * - Multi-mode driving controls (`VehicleInputManager`), camera (`VehicleCameraManager`),
 *   animations & FX pool (`VehicleAnimationManager`), and pooled offline audio (`VehicleAudioManager`)
 * - Dealership & Garage vehicle customization (paint color, wheel finish, headlights, repair/reset)
 */
class VehicleManager(
    private val worldManager: WorldManager,
    assetBytesProvider: ((String) -> ByteArray?)? = null,
    enableAudioHardware: Boolean = true
) {
    companion object {
        const val PHYSICS_ACTIVATION_RADIUS_METERS = 75f
        const val GARAGE_INTERACT_RADIUS_METERS = 26f
        // Apex Auto Dealership Apron (East Transit Hub) + Sunset Market Service Bay
        private val GARAGE_LOCATIONS = listOf(
            Vec3(134f, 0f, 34f),
            Vec3(45f, 0f, 44f)
        )
    }

    val assetManager = VehicleAssetManager(assetBytesProvider)
    val damageSystem = VehicleDamageSystem()
    val physicsSystem = VehiclePhysicsSystem(
        terrain = worldManager.terrain,
        spatialGrid = worldManager.spatialGrid,
        worldHalfExtent = WorldManager.WORLD_HALF_EXTENT
    )
    val spawnManager = VehicleSpawnManager()
    val inputManager = VehicleInputManager()
    val cameraManager = VehicleCameraManager()
    val animationManager = VehicleAnimationManager()
    val audioManager = VehicleAudioManager(enableHardwarePlayback = enableAudioHardware)
    val controller = VehicleController(audioManager)

    private val _vehicles = ArrayList<VehicleInstance>()
    val vehicles: List<VehicleInstance> get() = _vehicles

    private val _telemetry = MutableStateFlow(VehicleHudTelemetry())
    val telemetry: StateFlow<VehicleHudTelemetry> = _telemetry.asStateFlow()

    private val _customizationTarget = MutableStateFlow<VehicleInstance?>(null)
    val customizationTarget: StateFlow<VehicleInstance?> = _customizationTarget.asStateFlow()

    init {
        resetWorldVehicles()
    }

    fun resetWorldVehicles() {
        controller.reset()
        inputManager.resetAll()
        animationManager.clearParticles()
        _vehicles.clear()
        _vehicles.addAll(spawnManager.createDeterministicWorldVehicles(worldManager))
        _customizationTarget.value = null
        publishTelemetry(playerPos = WorldManager.DEFAULT_SPAWN_POS, settings = GameSettings(), navRoute = null)
    }

    fun applySettings(settings: GameSettings) {
        audioManager.applySettings(settings)
        inputManager.setTiltEnabled(settings.drivingControlPreset == DrivingControlPreset.TILT)
    }

    fun isInVehicle(): Boolean = controller.isInOrTransitioningVehicle
    fun isSeatedDriving(): Boolean = controller.isSeatedDriving
    fun activeVehicle(): VehicleInstance? = controller.activeVehicle

    fun isNearGarageBay(pos: Vec3): Boolean {
        val rSq = GARAGE_INTERACT_RADIUS_METERS * GARAGE_INTERACT_RADIUS_METERS
        for (bay in GARAGE_LOCATIONS) {
            val dx = pos.x - bay.x
            val dz = pos.z - bay.z
            if (dx * dx + dz * dz <= rSq) return true
        }
        return false
    }

    private val combinedCollisionScratch = ArrayList<VehicleInstance>(80)

    fun tryEnterNearestVehicle(
        playerPos: Vec3,
        extraVehicles: List<VehicleInstance> = emptyList()
    ): VehicleInstance? {
        if (controller.isInOrTransitioningVehicle) return null
        val candidates = if (extraVehicles.isEmpty()) {
            _vehicles
        } else {
            combinedCollisionScratch.clear()
            combinedCollisionScratch.addAll(_vehicles)
            combinedCollisionScratch.addAll(extraVehicles)
            combinedCollisionScratch
        }
        val nearest = controller.findNearestEnterableVehicle(playerPos, candidates) ?: return null
        if (controller.requestEnter(nearest)) {
            inputManager.resetAll()
            cameraManager.snapToVehicle(nearest, cameraManager.mode)
            return nearest
        }
        return null
    }

    fun requestExitActiveVehicle(): VehicleTransitionOutcome =
        controller.requestExit(worldManager)

    fun selectVehicleForCustomization(playerPos: Vec3): VehicleInstance? {
        val target = controller.activeVehicle
            ?: controller.findNearestEnterableVehicle(playerPos, _vehicles)
        _customizationTarget.value = target
        return target
    }

    fun customizeVehicle(
        vehicle: VehicleInstance,
        paint: VehiclePaintColor = vehicle.appearance.paintColor,
        wheelFinish: VehicleWheelFinish = vehicle.appearance.wheelFinish,
        headlights: Boolean = vehicle.appearance.headlightsEnabled
    ) {
        vehicle.appearance = VehicleAppearance(
            paintColor = paint,
            wheelFinish = wheelFinish,
            headlightsEnabled = headlights
        )
        vehicle.hasBeenModifiedByPlayer = true
    }

    fun repairAndResetAppearance(vehicle: VehicleInstance) {
        damageSystem.repairVehicle(vehicle)
        vehicle.appearance = VehicleAppearance(
            paintColor = vehicle.category.defaultPaint,
            wheelFinish = VehicleWheelFinish.ALLOY_SILVER,
            headlightsEnabled = false
        )
        vehicle.hasBeenModifiedByPlayer = true
    }

    fun encodeSaveSection(): String =
        VehicleSaveManager.encode(
            activeVehicleId = controller.activeVehicle?.id,
            playerInVehicle = controller.isInOrTransitioningVehicle,
            vehicles = _vehicles
        )

    fun restoreFromSaveSection(encoded: String?): VehicleInstance? {
        resetWorldVehicles()
        val section = VehicleSaveManager.decode(encoded)
        val seated = VehicleSaveManager.applyToVehicles(section, _vehicles, damageSystem)
        if (seated != null) {
            // Re-validate restored vehicle isn't trapped in a building/water
            val safePos = worldManager.findNearestSafePosition(seated.position, radius = seated.category.halfLength)
            if ((safePos - seated.position).lengthXZ() > 1.5f) {
                seated.position = safePos
            }
            controller.restoreSeatedImmediate(seated)
            cameraManager.snapToVehicle(seated, VehicleCameraMode.CHASE_FAR)
        }
        return seated
    }

    fun step(
        playerPos: Vec3,
        settings: GameSettings,
        worldPhysics: PhysicsSystem,
        navRoute: NavigationRoute?,
        dt: Float,
        extraTrafficVehicles: List<VehicleInstance> = emptyList()
    ): VehicleManagerStepResult {
        val safeDt = dt.coerceIn(0f, 0.05f)
        var banner: String? = null
        var distanceDriven = 0f
        var hornTriggeredAt: Vec3? = null

        val collisionFleet = if (extraTrafficVehicles.isEmpty()) {
            _vehicles
        } else {
            combinedCollisionScratch.clear()
            combinedCollisionScratch.addAll(_vehicles)
            combinedCollisionScratch.addAll(extraTrafficVehicles)
            combinedCollisionScratch
        }

        // 1. Update enter/exit transition state machine
        val transition = controller.updateTransition(safeDt, worldManager)
        if (transition.bannerMessage != null) banner = transition.bannerMessage

        val active = controller.activeVehicle
        val refPos = active?.position ?: playerPos
        val activeRadiusSq = PHYSICS_ACTIVATION_RADIUS_METERS * PHYSICS_ACTIVATION_RADIUS_METERS

        // 2. Consume driving input & step active vehicle physics
        if (active != null && controller.isSeatedDriving) {
            val frameInput = inputManager.consumeFrameInput(settings.drivingSteerSensitivity)

            if (frameInput.exitVehiclePressed) {
                val exitRes = controller.requestExit(worldManager)
                if (exitRes.bannerMessage != null) banner = exitRes.bannerMessage
            } else {
                if (frameInput.switchCameraPressed) {
                    val newMode = cameraManager.cycleMode(active)
                    banner = "Camera: ${newMode.displayName}"
                }
                if (frameInput.toggleHeadlightsPressed) {
                    active.headlightsOn = !active.headlightsOn
                    active.hasBeenModifiedByPlayer = true
                }
                if (frameInput.toggleHazardsPressed) {
                    active.hazardsOn = !active.hazardsOn
                }
                if (frameInput.hornJustPressed) {
                    audioManager.playHorn(active.category)
                    hornTriggeredAt = active.position
                }
                if (frameInput.recoverVehiclePressed) {
                    damageSystem.recoverVehicle(active, worldManager)
                    banner = "${active.category.displayName} recovered to safe road"
                }
                if (settings.manualTransmission && active.category.hasEngine) {
                    if (frameInput.shiftUpPressed && active.currentGear < 6) {
                        active.currentGear = if (active.currentGear == -1) 1 else active.currentGear + 1
                        audioManager.playGearShift()
                    }
                    if (frameInput.shiftDownPressed && active.currentGear > -1) {
                        active.currentGear = if (active.currentGear == 1) -1 else active.currentGear - 1
                        audioManager.playGearShift()
                    }
                }

                val prevPos = active.position
                val stepRes = physicsSystem.stepVehicle(
                    vehicle = active,
                    cmd = frameInput.command,
                    allVehicles = collisionFleet,
                    manualTransmission = settings.manualTransmission,
                    dt = safeDt
                )
                distanceDriven = (active.position - prevPos).lengthXZ()

                if (stepRes.gearChanged && active.category.hasEngine) {
                    audioManager.playGearShift()
                }
                if (stepRes.skidding) {
                    audioManager.playTireSkidIfDue()
                }
                if (stepRes.impactSpeedMps > 2.4f) {
                    audioManager.playCollision(stepRes.impactSpeedMps)
                    val dmgEvent = damageSystem.applyImpact(active, stepRes.impactSpeedMps)
                    if (dmgEvent?.engineJustFailed == true) {
                        audioManager.stopEngineLoop()
                        banner = "Engine disabled! Tap Recover or visit Garage"
                    }
                }

                cameraManager.update(
                    vehicle = active,
                    lookDeltaX = frameInput.cameraLookYawDelta,
                    lookDeltaY = frameInput.cameraLookPitchDelta,
                    sensitivity = settings.cameraSensitivity,
                    invertY = settings.invertCameraY,
                    physics = worldPhysics,
                    dt = safeDt
                )
            }
        }

        // 3. Distance-based physics activation for nearby knocked/rolling parked vehicles (distant parked stay asleep!)
        for (i in _vehicles.indices) {
            val v = _vehicles[i]
            if (v === active) continue
            val dx = v.position.x - refPos.x
            val dz = v.position.z - refPos.z
            val withinRange = dx * dx + dz * dz <= activeRadiusSq
            val isMoving = abs(v.forwardSpeedMps) > 0.08f || v.velocity.lengthXZ() > 0.08f
            v.physicsActive = withinRange && isMoving
            if (v.physicsActive) {
                physicsSystem.stepVehicle(
                    vehicle = v,
                    cmd = VehicleControlCommand(handbrake = true),
                    allVehicles = collisionFleet,
                    manualTransmission = false,
                    dt = safeDt
                )
                if (v.velocity.lengthXZ() < 0.06f) {
                    v.velocity = Vec3.ZERO
                    v.forwardSpeedMps = 0f
                    v.lateralSpeedMps = 0f
                    v.physicsActive = false
                    v.handbrakeActive = true
                }
            }
        }

        // 4. Update procedural vehicle animations, FX particle pool & live engine audio
        animationManager.update(active, _vehicles, settings.graphicsQuality, safeDt)
        audioManager.updateEngineLoop(if (controller.isSeatedDriving) active else null)

        return VehicleManagerStepResult(
            transition = transition,
            bannerMessage = banner,
            distanceDrivenMeters = distanceDriven,
            hornTriggeredAt = hornTriggeredAt
        )
    }

    fun publishTelemetry(
        playerPos: Vec3,
        settings: GameSettings,
        navRoute: NavigationRoute?,
        extraTrafficVehicles: List<VehicleInstance> = emptyList()
    ) {
        val active = controller.activeVehicle
        val enterableList = if (extraTrafficVehicles.isEmpty()) {
            _vehicles
        } else {
            combinedCollisionScratch.clear()
            combinedCollisionScratch.addAll(_vehicles)
            combinedCollisionScratch.addAll(extraTrafficVehicles)
            combinedCollisionScratch
        }
        val nearby = if (active == null) controller.findNearestEnterableVehicle(playerPos, enterableList) else null
        val refPos = active?.position ?: playerPos
        val nearGarage = isNearGarageBay(refPos) && (active != null || nearby != null)

        _telemetry.value = VehicleHudTelemetry(
            inVehicle = controller.isInOrTransitioningVehicle,
            enterExitPhase = controller.phase,
            nearbyVehicleId = nearby?.id,
            nearbyVehicleName = nearby?.category?.displayName,
            nearbyVehicleCategory = nearby?.category,
            nearGarageBay = nearGarage,
            activeVehicleId = active?.id,
            activeVehicleName = active?.category?.displayName ?: "",
            activeVehicleCategory = active?.category,
            speedKmh = active?.speedKmh?.toInt() ?: 0,
            gearLabel = active?.gearLabel() ?: "1",
            engineRpm = active?.engineRpm ?: 0f,
            maxRpm = if (active?.category?.hasEngine == false) 120f else 7500f,
            health = active?.health ?: 100f,
            damageTier = active?.damageTier ?: VehicleDamageTier.PRISTINE,
            engineRunning = active?.engineRunning ?: false,
            headlightsOn = active?.headlightsOn ?: false,
            hazardsOn = active?.hazardsOn ?: false,
            handbrakeOn = active?.handbrakeActive ?: false,
            cameraMode = cameraManager.mode,
            manualTransmission = settings.manualTransmission,
            isSkidding = active?.isSkidding ?: false,
            surfaceLabel = active?.surfaceTypeName ?: "ASPHALT",
            navTurnInstruction = navRoute?.formatInstruction(),
            navNextTurnMeters = navRoute?.distanceToNextTurnMeters?.toInt(),
            navRemainingRoadMeters = navRoute?.totalDistanceMeters?.toInt()
        )
    }

    fun onPause() {
        inputManager.resetAll()
        audioManager.pause()
    }

    fun onResume() {
        val active = controller.activeVehicle
        if (active != null && controller.isSeatedDriving && (active.engineRunning || !active.category.hasEngine)) {
            audioManager.startEngineLoop(active.category.soundProfile)
        }
    }

    fun release() {
        controller.reset()
        audioManager.release()
        assetManager.release()
        animationManager.clearParticles()
    }
}
