package com.example.game.core

import android.content.Context
import android.content.res.AssetManager as AndroidAssetManager
import com.example.game.audio.AudioManager
import com.example.game.camera.CameraManager
import com.example.game.engine.DeviceHardwareProfile
import com.example.game.engine.DevicePerformanceTier
import com.example.game.engine.MemoryPressureLevel
import com.example.game.engine.PerformanceSnapshot
import com.example.game.engine.PerformanceStabilitySpec
import com.example.game.gltf.GltfAsset
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.input.InputManager
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.npc.MicStartRequestResult
import com.example.game.npc.NpcConversationMode
import com.example.game.npc.NpcDiagnosticsSnapshot
import com.example.game.npc.NpcDialogueSession
import com.example.game.npc.NpcInteractionPrompt
import com.example.game.npc.NpcManager
import com.example.game.npc.NpcSpeechRecognitionBackend
import com.example.game.npc.SpokenIntentAction
import com.example.game.npc.SpokenInterpretationResult
import com.example.game.physics.DynamicCapsuleCollider
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.PhysicsSystem
import com.example.game.physics.VehicleCollisionSpecs
import com.example.game.player.AnimationManager
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.player.CharacterAppearance
import com.example.game.player.CustomizationManager
import com.example.game.player.PlayerController
import com.example.game.save.GameSaveData
import com.example.game.save.SaveLoadResult
import com.example.game.save.SaveManager
import com.example.game.settings.GameSettings
import com.example.game.settings.SettingsManager
import com.example.game.traffic.TrafficDiagnosticsSnapshot
import com.example.game.traffic.TrafficManager
import com.example.game.traffic.TrafficMapOverlayData
import com.example.game.vehicle.VehicleDriveType
import com.example.game.vehicle.VehicleEngineState
import com.example.game.vehicle.VehicleEnterExitPhase
import com.example.game.vehicle.VehicleHudTelemetry
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleManager
import com.example.game.vehicle.VehiclePaintColor
import com.example.game.vehicle.VehicleWheelFinish
import com.example.game.world.DistrictId
import com.example.game.world.EnvironmentPropAssetManager
import com.example.game.world.NavigationRoute
import com.example.game.world.Waypoint
import com.example.game.world.WorldManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.atan2
import kotlin.math.sqrt

enum class GameScreen {
    MAIN_MENU,
    PLAYING,
    PAUSED,
    WORLD_MAP,
    SETTINGS,
    CUSTOMIZE,
    VEHICLE_CUSTOMIZE,
    ABOUT
}

data class HudTelemetry(
    val playerPos: Vec3 = WorldManager.DEFAULT_SPAWN_POS,
    val playerYawDeg: Float = WorldManager.DEFAULT_SPAWN_YAW,
    val cameraYawDeg: Float = WorldManager.DEFAULT_SPAWN_YAW,
    val health: Float = 100f,
    val stamina: Float = 100f,
    val isExhausted: Boolean = false,
    val isCrouching: Boolean = false,
    val isSprinting: Boolean = false,
    val grounded: Boolean = true,
    val speedMetersPerSec: Float = 0f,
    val animationState: AnimationState = AnimationState.IDLE,
    val districtName: String = "Central Intersection",
    val primaryDistrict: DistrictId = DistrictId.SUNSET_DISTRICT,
    val fps: Int = 60,
    val playtimeSeconds: Float = 0f,
    val distanceTraveledMeters: Float = 0f,
    val waypoint: Waypoint? = null,
    val waypointDistanceMeters: Float? = null,
    val waypointRelativeBearingDeg: Float? = null
)

data class GameUiState(
    val screen: GameScreen = GameScreen.MAIN_MENU,
    val settingsReturnScreen: GameScreen = GameScreen.MAIN_MENU,
    val customizeReturnScreen: GameScreen = GameScreen.MAIN_MENU,
    val mapReturnScreen: GameScreen = GameScreen.PLAYING,
    val hasValidSave: Boolean = false,
    val saveSummary: String? = null,
    val statusBanner: String? = null,
    val isSessionActive: Boolean = false,
    val gltfLoaded: Boolean = false,
    val activeModelInfo: String = "Loading 3D Character..."
)

/**
 * Central GameManager coordinating all Phase 1, Phase 2.1-R1, Phase 2.2, and Phase 2.3 subsystems:
 * 600m x 600m WorldManager (8 districts, TerrainSystem, RoadNetwork + Dijkstra GPS routing,
 * 36-sector predictive streaming), Spatial PhysicsSystem, PlayerController, Skeletal AnimationManager,
 * CameraManager, InputManager, District AudioManager, Advanced VehicleManager (8 sculpted GLBs,
 * 40 parked vehicles, driving physics, camera, audio, damage, customization), SaveManager (v1/v2->v3),
 * SettingsManager (v4), CustomizationManager, and live Performance Diagnostics.
 */
class GameManager(
    storageDir: File,
    private val assetBytesProvider: ((String) -> ByteArray?)? = null,
    enableAudioHardware: Boolean = true,
    hardwareProfile: DeviceHardwareProfile? = null,
    appContext: Context? = null,
    customSpeechBackend: NpcSpeechRecognitionBackend? = null
) {
    constructor(
        storageDir: File,
        androidAssets: AndroidAssetManager,
        enableAudioHardware: Boolean = true,
        hardwareProfile: DeviceHardwareProfile? = null,
        appContext: Context? = null,
        customSpeechBackend: NpcSpeechRecognitionBackend? = null
    ) : this(
        storageDir = storageDir,
        assetBytesProvider = { path ->
            runCatching { androidAssets.open(path).use { it.readBytes() } }.getOrNull()
        },
        enableAudioHardware = enableAudioHardware,
        hardwareProfile = hardwareProfile,
        appContext = appContext,
        customSpeechBackend = customSpeechBackend
    )

    val crashDiagnostics = CrashDiagnosticsManager(storageDir)
    val deviceHardwareProfile: DeviceHardwareProfile = hardwareProfile ?: DeviceHardwareProfile(
        totalRamMb = (Runtime.getRuntime().maxMemory() / (1024L * 1024L)).coerceAtLeast(1024L) * 4L,
        cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
    )
    val devicePerformanceTier: DevicePerformanceTier =
        PerformanceStabilitySpec.classifyDeviceTier(deviceHardwareProfile)

    val worldManager = WorldManager()
    val physicsSystem = PhysicsSystem(
        worldHalfExtent = WorldManager.WORLD_HALF_EXTENT,
        solidColliders = worldManager.solidColliders,
        walkableSurfaces = worldManager.walkableSurfaces,
        terrain = worldManager.terrain,
        spatialGrid = worldManager.spatialGrid
    )
    val playerController = PlayerController()
    val animationManager = AnimationManager()
    val cameraManager = CameraManager()
    val inputManager = InputManager()
    val settingsManager = SettingsManager(storageDir)
    val saveManager = SaveManager(storageDir)
    val customizationManager = CustomizationManager(storageDir)
    val audioManager = AudioManager(
        enableHardwarePlayback = enableAudioHardware,
        assetBytesProvider = assetBytesProvider
    )
    val vehicleManager = VehicleManager(
        worldManager = worldManager,
        assetBytesProvider = assetBytesProvider,
        enableAudioHardware = enableAudioHardware
    )
    val environmentPropAssetManager = EnvironmentPropAssetManager(
        assetBytesProvider = assetBytesProvider
    )
    val npcManager = NpcManager(
        world = worldManager,
        filesDir = storageDir,
        enableAudioHardware = enableAudioHardware,
        sharedAudioManager = audioManager,
        appContext = appContext,
        customSpeechBackend = customSpeechBackend
    ).apply {
        applySettings(settingsManager.current)
        setSpokenActionCallback { result -> handleSpokenNpcConversationAction(result) }
        setMicStateChangedCallback { updated ->
            if (updated != null) {
                _npcDialogueSession.value = updated
            }
        }
    }
    val trafficManager = TrafficManager(
        world = worldManager,
        physicsSystem = vehicleManager.physicsSystem,
        filesDir = storageDir
    )

    private val combinedVehiclesScratch = ArrayList<VehicleInstance>(80)
    private val vehicleColliderPool = ArrayList<OrientedBoxCollider>(80)
    private val activeVehicleCollidersScratch = ArrayList<OrientedBoxCollider>(80)
    private val npcColliderPool = ArrayList<DynamicCapsuleCollider>(64)
    private val activeNpcCollidersScratch = ArrayList<DynamicCapsuleCollider>(64)

    private fun populateActiveVehicleColliders(
        includeTraffic: Boolean = true,
        excludeVehicle: VehicleInstance? = null,
        centerFilter: Vec3? = null,
        maxRadiusMeters: Float = Float.MAX_VALUE
    ): List<OrientedBoxCollider> {
        activeVehicleCollidersScratch.clear()
        var poolIdx = 0
        val useDistCull = centerFilter != null && maxRadiusMeters < 10_000f
        val maxDistSq = if (useDistCull) maxRadiusMeters * maxRadiusMeters else Float.MAX_VALUE
        val cx = centerFilter?.x ?: 0f
        val cz = centerFilter?.z ?: 0f

        fun appendFleet(fleet: List<VehicleInstance>) {
            for (i in fleet.indices) {
                val v = fleet[i]
                if (v === excludeVehicle || v.isOccupiedByPlayer) continue
                if (useDistCull) {
                    val dx = v.position.x - cx
                    val dz = v.position.z - cz
                    if (dx * dx + dz * dz > maxDistSq) continue
                }
                val box = if (poolIdx < vehicleColliderPool.size) {
                    vehicleColliderPool[poolIdx]
                } else {
                    OrientedBoxCollider().also { vehicleColliderPool.add(it) }
                }
                poolIdx++
                VehicleCollisionSpecs.buildCollider(v, box)
                activeVehicleCollidersScratch.add(box)
            }
        }

        appendFleet(vehicleManager.vehicles)
        if (includeTraffic) {
            appendFleet(trafficManager.activeTrafficVehicles)
        }
        return activeVehicleCollidersScratch
    }

    private val _uiState = MutableStateFlow(GameUiState())
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    private val _hudTelemetry = MutableStateFlow(HudTelemetry())
    val hudTelemetry: StateFlow<HudTelemetry> = _hudTelemetry.asStateFlow()

    val vehicleTelemetry: StateFlow<VehicleHudTelemetry> = vehicleManager.telemetry
    val vehicleCustomizationTarget: StateFlow<VehicleInstance?> = vehicleManager.customizationTarget

    private val _npcInteractionPrompt = MutableStateFlow<NpcInteractionPrompt?>(null)
    val npcInteractionPrompt: StateFlow<NpcInteractionPrompt?> = _npcInteractionPrompt.asStateFlow()

    private val _npcDialogueSession = MutableStateFlow<NpcDialogueSession?>(null)
    val npcDialogueSession: StateFlow<NpcDialogueSession?> = _npcDialogueSession.asStateFlow()

    private val _npcDiagnostics = MutableStateFlow(NpcDiagnosticsSnapshot())
    val npcDiagnostics: StateFlow<NpcDiagnosticsSnapshot> = _npcDiagnostics.asStateFlow()

    private val _trafficDiagnostics = MutableStateFlow(trafficManager.latestDiagnostics)
    val trafficDiagnostics: StateFlow<TrafficDiagnosticsSnapshot> = _trafficDiagnostics.asStateFlow()

    private val _trafficMapOverlay = MutableStateFlow(TrafficMapOverlayData())
    val trafficMapOverlay: StateFlow<TrafficMapOverlayData> = _trafficMapOverlay.asStateFlow()

    private val _vehicleCustomizeRevision = MutableStateFlow(0)
    val vehicleCustomizeRevision: StateFlow<Int> = _vehicleCustomizeRevision.asStateFlow()

    private val _draftAppearance = MutableStateFlow(customizationManager.current)
    val draftAppearance: StateFlow<CharacterAppearance> = _draftAppearance.asStateFlow()

    private val _activeWaypoint = MutableStateFlow<Waypoint?>(null)
    val activeWaypoint: StateFlow<Waypoint?> = _activeWaypoint.asStateFlow()

    private val _navigationRoute = MutableStateFlow<NavigationRoute?>(null)
    val navigationRoute: StateFlow<NavigationRoute?> = _navigationRoute.asStateFlow()

    private val _minimapZoomIndex = MutableStateFlow(0) // 0=Close(90m), 1=Mid(150m), 2=Wide(230m)
    val minimapZoomIndex: StateFlow<Int> = _minimapZoomIndex.asStateFlow()

    private val _performanceSnapshot = MutableStateFlow(PerformanceSnapshot())
    val performanceSnapshot: StateFlow<PerformanceSnapshot> = _performanceSnapshot.asStateFlow()

    private val _crashDiagnosticsSnapshot = MutableStateFlow(crashDiagnostics.snapshot())
    val crashDiagnosticsFlow: StateFlow<CrashDiagnosticsSnapshot> = _crashDiagnosticsSnapshot.asStateFlow()

    private val _vehicleMapPositions = MutableStateFlow<List<Vec3>>(emptyList())
    val vehicleMapPositionsFlow: StateFlow<List<Vec3>> = _vehicleMapPositions.asStateFlow()

    val settingsFlow: StateFlow<GameSettings> = settingsManager.settings
    val savedAppearanceFlow: StateFlow<CharacterAppearance> = customizationManager.appearance

    private val parsedCharacterAssets = EnumMap<BodyPreset, GltfAsset>(BodyPreset::class.java)
    @Volatile private var cachedMaleCharacterAsset: GltfAsset? = null
    @Volatile private var cachedFemaleCharacterAsset: GltfAsset? = null
    private var boundBodyPreset: BodyPreset? = null

    @Volatile
    var memoryPressureLevel: MemoryPressureLevel = MemoryPressureLevel.NORMAL
        private set
    private val pendingGpuMemoryTrim = AtomicInteger(0)
    private val released = AtomicBoolean(false)

    @Volatile
    var previewYawDeg: Float = 18f
        private set
    @Volatile
    var previewZoom: Float = 0.0f
        private set

    @Volatile
    private var latestFps: Int = 60
    @Volatile
    private var latestAdaptivePopMultiplier: Float = 1.0f
    @Volatile
    private var latestAdaptiveTrafficMultiplier: Float = 1.0f
    @Volatile
    private var simulationElapsedSec: Float = 0f
    val worldClockSec: Float get() = simulationElapsedSec

    private var hudPublishAccum: Float = 0f
    private var hudPublishCount: Int = 0
    private var navRouteRefreshAccum: Float = 0f
    private var lastRoutedOrigin: Vec3 = Vec3.ZERO

    init {
        val diagSnap = crashDiagnostics.beginSession()
        if (diagSnap.safeModeRecommended) {
            // Crash-loop recovery: apply safe LOW graphics preset without touching local saves
            settingsManager.update {
                it.withGraphicsPreset(com.example.game.settings.GraphicsQuality.LOW).copy(
                    frameRateLimit = com.example.game.settings.FrameRateLimit.FPS_30,
                    adaptiveResolution = true,
                    adaptivePopulationManagement = true,
                    adaptiveTrafficDensity = true
                )
            }
            crashDiagnostics.markSafeModeApplied()
        } else if (hardwareProfile != null) {
            // Fresh install only: match device tier (low-end / mid-range / high-end) without altering saved settings
            settingsManager.applyDeviceRecommendationIfFresh(devicePerformanceTier)
        }
        val postInitDiag = crashDiagnostics.snapshot()
        _crashDiagnosticsSnapshot.value = postInitDiag

        // Connect authoritative Phase 3.2 traffic signals & crosswalk coordinator to Phase 3.1 pedestrians
        npcManager.behaviorSystem.crosswalkCoordinator = trafficManager
        npcManager.behaviorSystem.signalWalkQuery = { x, z, axisNS ->
            trafficManager.signalManager.isPedestrianWalkGreenAt(x, z, axisNS)
        }
        audioManager.applySettings(settingsManager.current)
        vehicleManager.applySettings(settingsManager.current)
        cameraManager.snapBehind(
            playerPos = playerController.position,
            playerYawDeg = playerController.yawDeg,
            distance = settingsManager.current.cameraDistance,
            shoulderOffset = settingsManager.current.cameraShoulderOffset
        )
        ensureCharacterBound(customizationManager.current.bodyPreset)
        npcManager.bindCharacterAssets(
            male = getOrLoadCharacterAsset(BodyPreset.MALE),
            female = getOrLoadCharacterAsset(BodyPreset.FEMALE)
        )
        refreshSaveStatus()
        if (postInitDiag.recoveryBanner != null) {
            _uiState.value = _uiState.value.copy(statusBanner = postInitDiag.recoveryBanner)
        }
        refreshVehicleMapPositions()
        publishHudTelemetry()
    }

    fun getOrLoadCharacterAsset(preset: BodyPreset): GltfAsset? {
        // Lock-free volatile fast path (avoids monitor contention every GL frame)
        val fast = if (preset == BodyPreset.MALE) cachedMaleCharacterAsset else cachedFemaleCharacterAsset
        if (fast != null) return fast

        synchronized(parsedCharacterAssets) {
            parsedCharacterAssets[preset]?.let { existing ->
                if (preset == BodyPreset.MALE) cachedMaleCharacterAsset = existing else cachedFemaleCharacterAsset = existing
                return existing
            }
            val bytes = assetBytesProvider?.invoke(preset.assetPath) ?: return null
            return when (val result = GltfLoader.loadGlb(bytes, preset.assetPath)) {
                is GltfLoadResult.Success -> {
                    parsedCharacterAssets[preset] = result.asset
                    if (preset == BodyPreset.MALE) cachedMaleCharacterAsset = result.asset else cachedFemaleCharacterAsset = result.asset
                    result.asset
                }
                is GltfLoadResult.Error -> null
            }
        }
    }

    private fun ensureCharacterBound(preset: BodyPreset) {
        if (boundBodyPreset == preset && animationManager.skeletalAnimator != null) return
        val asset = getOrLoadCharacterAsset(preset)
        if (asset != null) {
            animationManager.bindGltfAsset(asset)
            boundBodyPreset = preset
            _uiState.value = _uiState.value.copy(
                gltfLoaded = true,
                activeModelInfo = "${preset.displayName} · ${asset.totalTriangleCount} tris · ${asset.skin?.jointCount ?: 0} bones"
            )
        } else {
            _uiState.value = _uiState.value.copy(
                gltfLoaded = false,
                activeModelInfo = "Diagnostic Fallback"
            )
        }
    }

    fun activeRenderAppearance(): CharacterAppearance {
        return if (_uiState.value.screen == GameScreen.CUSTOMIZE) {
            _draftAppearance.value
        } else {
            customizationManager.current
        }
    }

    fun refreshSaveStatus() {
        when (val result = saveManager.loadSave()) {
            is SaveLoadResult.Success -> {
                val mins = (result.data.playtimeSeconds / 60f).toInt()
                val secs = (result.data.playtimeSeconds % 60f).toInt()
                val summary = "${result.data.districtName} · ${mins}m ${secs}s · ${result.data.distanceTraveledMeters.toInt()}m"
                _uiState.value = _uiState.value.copy(hasValidSave = true, saveSummary = summary)
            }
            SaveLoadResult.NotFound -> {
                _uiState.value = _uiState.value.copy(hasValidSave = false, saveSummary = null)
            }
            is SaveLoadResult.Corrupted -> {
                _uiState.value = _uiState.value.copy(hasValidSave = false, saveSummary = "Corrupted save detected")
            }
        }
    }

    fun startNewGame(modeLabel: String = "Infinity Bay · 600m Free Roam") {
        audioManager.playUiClick(confirm = true)
        inputManager.resetAll()
        _activeWaypoint.value = null
        _navigationRoute.value = null
        ensureCharacterBound(customizationManager.current.bodyPreset)
        playerController.resetToNewGame()
        animationManager.reset()
        vehicleManager.resetWorldVehicles()
        vehicleManager.applySettings(settingsManager.current)
        cameraManager.snapBehind(
            playerPos = playerController.position,
            playerYawDeg = playerController.yawDeg,
            distance = settingsManager.current.cameraDistance,
            shoulderOffset = settingsManager.current.cameraShoulderOffset
        )
        audioManager.updateDistrictAmbience(
            worldManager.getPrimaryDistrictAt(playerController.position.x, playerController.position.z).audioZone,
            dt = 1f
        )
        audioManager.resumeAmbience()
        npcManager.resetPopulation(
            playerPos = playerController.position,
            cameraPos = cameraManager.eyePosition,
            cameraYawDeg = cameraManager.yawDeg,
            settings = settingsManager.current,
            vehicles = vehicleManager.vehicles,
            playerAppearance = customizationManager.current
        )
        trafficManager.resetTraffic(
            playerPos = playerController.position,
            cameraPos = cameraManager.eyePosition,
            cameraYawDeg = cameraManager.yawDeg,
            worldVehicles = vehicleManager.vehicles,
            pedestrians = npcManager.populationManager.pool,
            settings = settingsManager.current,
            playerAppearance = customizationManager.current
        )
        npcManager.onResume()
        _npcInteractionPrompt.value = null
        _npcDialogueSession.value = null
        _uiState.value = _uiState.value.copy(
            screen = GameScreen.PLAYING,
            isSessionActive = true,
            statusBanner = modeLabel
        )
        publishHudTelemetry()
    }

    fun continueGame(): Boolean {
        return when (val result = saveManager.loadSave()) {
            is SaveLoadResult.Success -> {
                audioManager.playUiClick(confirm = true)
                inputManager.resetAll()
                ensureCharacterBound(customizationManager.current.bodyPreset)
                val d = result.data
                // Validate & safely relocate if an older Phase 1 / Phase 2.1 save overlaps an expanded structure
                val safePos = worldManager.findNearestSafePosition(d.playerPosition)
                val relocated = (safePos - d.playerPosition).lengthXZ() > 1.2f

                playerController.restoreState(
                    pos = safePos,
                    yaw = d.playerYawDeg,
                    savedHealth = d.health,
                    savedStamina = d.stamina,
                    savedCrouch = d.isCrouching,
                    savedPlaytime = d.playtimeSeconds,
                    savedDistance = d.distanceTraveledMeters
                )
                animationManager.reset()

                val restoredVehicle = vehicleManager.restoreFromSaveSection(d.vehicleStateEncoded)
                vehicleManager.applySettings(settingsManager.current)
                if (restoredVehicle != null) {
                    playerController.syncExternalVehiclePose(
                        pos = restoredVehicle.position,
                        yaw = restoredVehicle.yawDeg,
                        dt = 0f,
                        distanceDeltaMeters = 0f
                    )
                    vehicleManager.onResume()
                } else {
                    // Ensure legacy or edge-case on-foot saves never spawn trapped inside a parked vehicle
                    val parkedBoxes = populateActiveVehicleColliders(includeTraffic = false)
                    val vehicleSafePos = physicsSystem.resolveDynamicBoxOverlapXZ(
                        pos = playerController.position,
                        radius = PlayerController.RADIUS,
                        dynamicBoxes = parkedBoxes,
                        characterHeight = playerController.currentHeight
                    )
                    if ((vehicleSafePos - playerController.position).lengthXZ() > 0.01f) {
                        playerController.restoreState(
                            pos = vehicleSafePos,
                            yaw = d.playerYawDeg,
                            savedHealth = d.health,
                            savedStamina = d.stamina,
                            savedCrouch = d.isCrouching,
                            savedPlaytime = d.playtimeSeconds,
                            savedDistance = d.distanceTraveledMeters
                        )
                    }
                    cameraManager.restore(
                        yaw = d.cameraYawDeg,
                        pitch = d.cameraPitchDeg,
                        playerPos = playerController.position,
                        distance = settingsManager.current.cameraDistance,
                        shoulderOffset = settingsManager.current.cameraShoulderOffset
                    )
                }

                _activeWaypoint.value = d.waypoint
                recomputeNavigationRoute(force = true)

                val activePos = restoredVehicle?.position ?: safePos
                val actualDistrict = worldManager.getDistrictAt(activePos.x, activePos.z)
                val primaryDist = worldManager.getPrimaryDistrictAt(activePos.x, activePos.z)
                audioManager.updateDistrictAmbience(primaryDist.audioZone, dt = 1f)
                audioManager.resumeAmbience()
                npcManager.initializeWorldPopulation(
                    playerPos = activePos,
                    cameraPos = if (restoredVehicle != null) vehicleManager.cameraManager.eyePosition else cameraManager.eyePosition,
                    cameraYawDeg = if (restoredVehicle != null) vehicleManager.cameraManager.yawDeg else cameraManager.yawDeg,
                    settings = settingsManager.current,
                    vehicles = vehicleManager.vehicles,
                    playerAppearance = customizationManager.current,
                    restorePersisted = true
                )
                trafficManager.initializeWorldTraffic(
                    playerPos = activePos,
                    cameraPos = if (restoredVehicle != null) vehicleManager.cameraManager.eyePosition else cameraManager.eyePosition,
                    cameraYawDeg = if (restoredVehicle != null) vehicleManager.cameraManager.yawDeg else cameraManager.yawDeg,
                    worldVehicles = vehicleManager.vehicles,
                    pedestrians = npcManager.populationManager.pool,
                    settings = settingsManager.current,
                    playerAppearance = customizationManager.current,
                    restorePersisted = true
                )
                npcManager.onResume()
                _npcInteractionPrompt.value = null
                _npcDialogueSession.value = null

                val msg = when {
                    restoredVehicle != null && restoredVehicle.isEngineDisabled ->
                        "Resumed in ${restoredVehicle.category.displayName} · Engine Disabled — Tap Recover"
                    restoredVehicle != null && restoredVehicle.engineState == VehicleEngineState.OFF ->
                        "Resumed in ${restoredVehicle.category.displayName} · Engine Off ($actualDistrict)"
                    restoredVehicle != null ->
                        "Resumed driving ${restoredVehicle.category.displayName} ($actualDistrict)"
                    result.recoveredFromBackup -> "Recovered save from backup"
                    result.migratedFromVersion != null && relocated -> "Migrated save & relocated to safe spot ($actualDistrict)"
                    result.migratedFromVersion != null -> "Migrated save v${result.migratedFromVersion} to Phase 3.1 ($actualDistrict)"
                    relocated -> "Relocated to nearest safe spot ($actualDistrict)"
                    else -> "Resumed in $actualDistrict"
                }
                _uiState.value = _uiState.value.copy(
                    screen = GameScreen.PLAYING,
                    isSessionActive = true,
                    statusBanner = msg
                )
                publishHudTelemetry()
                true
            }
            SaveLoadResult.NotFound -> {
                refreshSaveStatus()
                showBanner("No local save found")
                false
            }
            is SaveLoadResult.Corrupted -> {
                refreshSaveStatus()
                showBanner("Save file corrupted — please start New Game")
                false
            }
        }
    }

    // =========================================================================
    // VEHICLE ACTIONS & GARAGE CUSTOMIZATION (Phase 2.3)
    // =========================================================================

    fun tryEnterNearestVehicle(): Boolean {
        if (_uiState.value.screen != GameScreen.PLAYING) return false
        val entered = vehicleManager.tryEnterNearestVehicle(
            playerPos = playerController.position,
            extraVehicles = trafficManager.activeTrafficVehicles
        )
        if (entered != null) {
            npcManager.endInteraction()
            _npcDialogueSession.value = null
            inputManager.resetAll()
            showBanner("Entering ${entered.category.displayName}")
            publishHudTelemetry()
            return true
        }
        return false
    }

    fun openVehicleCustomization() {
        if (!_uiState.value.isSessionActive) return
        val target = vehicleManager.selectVehicleForCustomization(playerController.position) ?: return
        npcManager.revokeVoiceMicrophone()
        audioManager.playUiClick(confirm = true)
        inputManager.resetAll()
        vehicleManager.onPause()
        _vehicleCustomizeRevision.value = _vehicleCustomizeRevision.value + 1
        _uiState.value = _uiState.value.copy(
            screen = GameScreen.VEHICLE_CUSTOMIZE,
            statusBanner = "Customizing ${target.category.displayName}"
        )
    }

    fun closeVehicleCustomization() {
        audioManager.playUiClick(confirm = false)
        _uiState.value = _uiState.value.copy(screen = GameScreen.PLAYING)
        vehicleManager.onResume()
        publishHudTelemetry()
    }

    fun updateVehiclePaint(paint: VehiclePaintColor) {
        val target = vehicleManager.customizationTarget.value ?: return
        vehicleManager.customizeVehicle(target, paint = paint)
        audioManager.playUiClick(confirm = true)
        _vehicleCustomizeRevision.value = _vehicleCustomizeRevision.value + 1
        publishHudTelemetry()
    }

    fun updateVehicleWheelFinish(finish: VehicleWheelFinish) {
        val target = vehicleManager.customizationTarget.value ?: return
        vehicleManager.customizeVehicle(target, wheelFinish = finish)
        audioManager.playUiClick(confirm = true)
        _vehicleCustomizeRevision.value = _vehicleCustomizeRevision.value + 1
        publishHudTelemetry()
    }

    fun toggleVehicleHeadlights(enabled: Boolean) {
        val target = vehicleManager.customizationTarget.value ?: return
        vehicleManager.customizeVehicle(target, headlights = enabled)
        audioManager.playUiClick(confirm = false)
        _vehicleCustomizeRevision.value = _vehicleCustomizeRevision.value + 1
        publishHudTelemetry()
    }

    fun repairVehicleKeepAppearance() {
        val target = vehicleManager.customizationTarget.value ?: return
        vehicleManager.repairVehicleOnly(target)
        audioManager.playUiClick(confirm = true)
        _vehicleCustomizeRevision.value = _vehicleCustomizeRevision.value + 1
        showBanner("${target.category.displayName} repaired to 100%")
        publishHudTelemetry()
    }

    fun repairAndResetVehicle() {
        val target = vehicleManager.customizationTarget.value ?: return
        vehicleManager.repairAndResetAppearance(target)
        audioManager.playUiClick(confirm = true)
        _vehicleCustomizeRevision.value = _vehicleCustomizeRevision.value + 1
        showBanner("${target.category.displayName} repaired & restored to stock")
        publishHudTelemetry()
    }

    fun vehicleMapPositions(): List<Vec3> = _vehicleMapPositions.value

    private fun refreshVehicleMapPositions() {
        val list = ArrayList<Vec3>(vehicleManager.vehicles.size)
        for (i in vehicleManager.vehicles.indices) {
            list.add(vehicleManager.vehicles[i].position)
        }
        _vehicleMapPositions.value = list
    }

    // =========================================================================
    // LIVING CITY NPC INTERACTIONS (Phase 3.1)
    // =========================================================================

    fun interactWithNearbyNpc(): Boolean {
        if (_uiState.value.screen != GameScreen.PLAYING || vehicleManager.isInVehicle()) return false
        val session = npcManager.interactWithNearbyNpc(playerController.position, settingsManager.current)
        if (session != null) {
            audioManager.playUiClick(confirm = true)
            _npcDialogueSession.value = session
            _npcInteractionPrompt.value = null
            return true
        }
        return false
    }

    fun selectNpcDialogueOption(optionId: String) {
        val session = npcManager.selectDialogueOption(
            playerPos = playerController.position,
            optionId = optionId,
            settings = settingsManager.current
        )
        audioManager.playUiClick(confirm = session != null && !session.isClosing)
        _npcDialogueSession.value = session
    }

    fun greetActiveNpc() {
        val session = npcManager.greetActiveNpc(settingsManager.current, playerController.position)
        if (session != null) {
            audioManager.playUiClick(confirm = true)
            _npcDialogueSession.value = session
        }
    }

    fun askNpcForDirections() {
        val session = npcManager.askDirections(playerController.position, settingsManager.current)
        if (session != null) {
            audioManager.playUiClick(confirm = true)
            _npcDialogueSession.value = session
        }
    }

    fun setNpcConversationMode(mode: NpcConversationMode) {
        val updatedSettings = settingsManager.update { it.copy(npcConversationMode = mode) }
        val updatedSession = npcManager.setConversationMode(mode, updatedSettings)
        if (updatedSession != null) {
            _npcDialogueSession.value = updatedSession
        }
        audioManager.playUiClick(confirm = true)
    }

    fun replayNpcDialogueVoice() {
        val updatedSettings = if (settingsManager.current.npcConversationMode != NpcConversationMode.VOICE) {
            settingsManager.update { it.copy(npcConversationMode = NpcConversationMode.VOICE) }
        } else {
            settingsManager.current
        }
        val updatedSession = npcManager.replayActiveVoiceLine(updatedSettings)
        if (updatedSession != null) {
            _npcDialogueSession.value = updatedSession
        }
    }

    fun stopNpcDialogueVoice() {
        val updatedSession = npcManager.stopActiveVoiceLine()
        if (updatedSession != null) {
            _npcDialogueSession.value = updatedSession
        }
    }

    /**
     * Phase 3.3.5-B: Explicitly authorizes and activates offline microphone listening during an active
     * Voice conversation (handling barge-in interruption, permission prompts, and text fallback).
     */
    fun requestNpcVoiceListening(): MicStartRequestResult {
        val result = npcManager.requestStartVoiceListening(
            isPlayingScreen = _uiState.value.screen == GameScreen.PLAYING,
            isPlayerInVehicle = vehicleManager.isInVehicle()
        )
        _npcDialogueSession.value = npcManager.interactionSystem.activeSession
        return result
    }

    fun onNpcMicPermissionResult(granted: Boolean): MicStartRequestResult {
        val result = npcManager.onMicPermissionResult(
            granted = granted,
            isPlayingScreen = _uiState.value.screen == GameScreen.PLAYING,
            isPlayerInVehicle = vehicleManager.isInVehicle()
        )
        _npcDialogueSession.value = npcManager.interactionSystem.activeSession
        return result
    }

    fun cancelNpcVoiceListening() {
        val updated = npcManager.cancelVoiceListening()
        _npcDialogueSession.value = updated
    }

    fun toggleNpcAutoTurnListening() {
        val updated = npcManager.toggleAutoTurnListening()
        _npcDialogueSession.value = updated
        audioManager.playUiClick(confirm = updated?.autoTurnEnabled == true)
    }

    private fun handleSpokenNpcConversationAction(result: SpokenInterpretationResult) {
        when (result.action) {
            SpokenIntentAction.SELECT_OPTION -> {
                val matched = result.matchedOption ?: return
                val session = npcManager.selectDialogueOption(
                    playerPos = playerController.position,
                    optionId = matched.id,
                    settings = settingsManager.current,
                    spokenTranscriptOverride = result.transcript
                )
                audioManager.playUiClick(confirm = session != null && !session.isClosing)
                _npcDialogueSession.value = session
            }
            SpokenIntentAction.REPLAY_NPC_LINE -> {
                replayNpcDialogueVoice()
            }
            SpokenIntentAction.SWITCH_TO_TEXT -> {
                setNpcConversationMode(NpcConversationMode.TEXT)
            }
            SpokenIntentAction.END_CONVERSATION -> {
                endNpcInteraction()
            }
            SpokenIntentAction.CANCEL_LISTENING -> {
                _npcDialogueSession.value = npcManager.interactionSystem.syncVoiceState(
                    npcManager.voiceManager.playbackState,
                    npcManager.voiceConversationCoordinator.state
                )
            }
            SpokenIntentAction.ECHO_REJECTED,
            SpokenIntentAction.UNRECOGNIZED -> {
                _npcDialogueSession.value = npcManager.interactionSystem.syncVoiceState(
                    npcManager.voiceManager.playbackState,
                    npcManager.voiceConversationCoordinator.state
                )
            }
        }
    }

    fun endNpcInteraction() {
        npcManager.endInteraction()
        _npcDialogueSession.value = null
        audioManager.playUiClick(confirm = false)
    }

    // =========================================================================
    // WORLD MAP & DIJKSTRA ROAD-GRAPH WAYPOINT NAVIGATION (Phase 2.2 + 2.3)
    // =========================================================================

    fun openWorldMap(fromScreen: GameScreen = GameScreen.PLAYING) {
        if (!_uiState.value.isSessionActive) return
        npcManager.revokeVoiceMicrophone()
        audioManager.playUiClick(confirm = false)
        inputManager.resetAll()
        vehicleManager.inputManager.resetAll()
        recomputeNavigationRoute(force = true)
        _uiState.value = _uiState.value.copy(
            screen = GameScreen.WORLD_MAP,
            mapReturnScreen = fromScreen
        )
    }

    fun closeWorldMap() {
        audioManager.playUiClick(confirm = false)
        _uiState.value = _uiState.value.copy(screen = _uiState.value.mapReturnScreen)
    }

    fun setWaypoint(worldX: Float, worldZ: Float, label: String = "Custom Waypoint") {
        val clampMax = WorldManager.WORLD_HALF_EXTENT - 2f
        val wp = Waypoint(
            x = worldX.coerceIn(-clampMax, clampMax),
            z = worldZ.coerceIn(-clampMax, clampMax),
            label = label
        )
        _activeWaypoint.value = wp
        recomputeNavigationRoute(force = true)
        audioManager.playUiClick(confirm = true)
        publishHudTelemetry()
    }

    fun clearWaypoint() {
        if (_activeWaypoint.value != null) {
            _activeWaypoint.value = null
            _navigationRoute.value = null
            audioManager.playUiClick(confirm = false)
            publishHudTelemetry()
        }
    }

    private fun recomputeNavigationRoute(force: Boolean) {
        val wp = _activeWaypoint.value
        if (wp == null) {
            _navigationRoute.value = null
            return
        }
        val origin = vehicleManager.activeVehicle()?.position ?: playerController.position
        val movedSq = (origin.x - lastRoutedOrigin.x) * (origin.x - lastRoutedOrigin.x) +
            (origin.z - lastRoutedOrigin.z) * (origin.z - lastRoutedOrigin.z)
        if (!force && movedSq < 64f && _navigationRoute.value != null) return
        lastRoutedOrigin = origin
        _navigationRoute.value = worldManager.roadNetwork.computeRoute(
            startPos = origin,
            targetPos = Vec3(wp.x, 0f, wp.z),
            segmentWeightMultipliers = trafficManager.getSegmentRoutingWeightMultipliers()
        )
    }

    fun cycleMinimapZoom() {
        _minimapZoomIndex.value = (_minimapZoomIndex.value + 1) % 3
        audioManager.playUiClick(confirm = false)
    }

    fun minimapRadiusMeters(): Float = when (_minimapZoomIndex.value) {
        0 -> 90f
        1 -> 150f
        else -> 230f
    }

    // =========================================================================
    // CHARACTER CUSTOMIZATION STUDIO (Preserved from Phase 2.1-R1)
    // =========================================================================

    fun openCustomization(fromScreen: GameScreen) {
        npcManager.revokeVoiceMicrophone()
        audioManager.playUiClick(confirm = false)
        inputManager.resetAll()
        vehicleManager.inputManager.resetAll()
        _draftAppearance.value = customizationManager.current
        previewYawDeg = 18f
        previewZoom = 0.0f
        ensureCharacterBound(_draftAppearance.value.bodyPreset)
        _uiState.value = _uiState.value.copy(
            screen = GameScreen.CUSTOMIZE,
            customizeReturnScreen = fromScreen
        )
    }

    fun updateDraftAppearance(transform: (CharacterAppearance) -> CharacterAppearance) {
        val next = transform(_draftAppearance.value)
        _draftAppearance.value = next
        if (next.bodyPreset != boundBodyPreset) {
            ensureCharacterBound(next.bodyPreset)
        }
    }

    fun rotatePreview(deltaDegrees: Float) {
        previewYawDeg = MathUtil.normalizeAngleDeg(previewYawDeg + deltaDegrees)
    }

    fun setPreviewZoom(zoom: Float) {
        previewZoom = zoom.coerceIn(0f, 1f)
    }

    fun resetDraftAppearance() {
        audioManager.playUiClick(confirm = false)
        val defaults = CharacterAppearance()
        _draftAppearance.value = defaults
        ensureCharacterBound(defaults.bodyPreset)
    }

    fun applyCustomization() {
        audioManager.playUiClick(confirm = true)
        val chosen = _draftAppearance.value
        customizationManager.applyAppearance(chosen)
        ensureCharacterBound(chosen.bodyPreset)
        val returnTo = _uiState.value.customizeReturnScreen
        _uiState.value = _uiState.value.copy(
            screen = returnTo,
            statusBanner = "Character appearance saved"
        )
    }

    fun cancelCustomization() {
        audioManager.playUiClick(confirm = false)
        _draftAppearance.value = customizationManager.current
        ensureCharacterBound(customizationManager.current.bodyPreset)
        _uiState.value = _uiState.value.copy(
            screen = _uiState.value.customizeReturnScreen
        )
    }

    // =========================================================================
    // SESSION FLOW & SETTINGS
    // =========================================================================

    fun pauseGame() {
        if (_uiState.value.screen != GameScreen.PLAYING) return
        audioManager.playUiClick(confirm = false)
        inputManager.resetAll()
        vehicleManager.onPause()
        npcManager.endInteraction()
        npcManager.onPause()
        trafficManager.onPause()
        _npcDialogueSession.value = null
        audioManager.pauseAmbience()
        _uiState.value = _uiState.value.copy(screen = GameScreen.PAUSED)
    }

    fun resumeGame() {
        if (!_uiState.value.isSessionActive) return
        audioManager.playUiClick(confirm = true)
        audioManager.resumeAmbience()
        vehicleManager.onResume()
        npcManager.onResume()
        trafficManager.onResume()
        _uiState.value = _uiState.value.copy(screen = GameScreen.PLAYING)
    }

    fun openSettings(fromScreen: GameScreen) {
        npcManager.revokeVoiceMicrophone()
        audioManager.playUiClick(confirm = false)
        _uiState.value = _uiState.value.copy(
            screen = GameScreen.SETTINGS,
            settingsReturnScreen = fromScreen
        )
    }

    fun closeSettings() {
        audioManager.playUiClick(confirm = false)
        _uiState.value = _uiState.value.copy(screen = _uiState.value.settingsReturnScreen)
    }

    fun openAbout() {
        audioManager.playUiClick(confirm = false)
        _uiState.value = _uiState.value.copy(screen = GameScreen.ABOUT)
    }

    fun closeAbout() {
        audioManager.playUiClick(confirm = false)
        _uiState.value = _uiState.value.copy(screen = GameScreen.MAIN_MENU)
    }

    fun returnToMainMenu() {
        audioManager.playUiClick(confirm = false)
        inputManager.resetAll()
        vehicleManager.onPause()
        npcManager.endInteraction()
        npcManager.onPause()
        trafficManager.onPause()
        _npcInteractionPrompt.value = null
        _npcDialogueSession.value = null
        audioManager.pauseAmbience()
        refreshSaveStatus()
        _uiState.value = _uiState.value.copy(
            screen = GameScreen.MAIN_MENU,
            isSessionActive = false
        )
    }

    fun saveCurrentGame(): Boolean {
        val snap = playerController.snapshot()
        val activeVeh = vehicleManager.activeVehicle()
        val savePos = if (vehicleManager.isInVehicle() && activeVeh != null) activeVeh.position else snap.position
        val saveYaw = if (vehicleManager.isInVehicle() && activeVeh != null) activeVeh.yawDeg else snap.yawDeg
        val saveCamYaw = if (vehicleManager.isInVehicle() && activeVeh != null) vehicleManager.cameraManager.yawDeg else cameraManager.yawDeg
        val district = worldManager.getDistrictAt(savePos.x, savePos.z)
        val saveData = GameSaveData(
            playerPosition = savePos,
            playerYawDeg = saveYaw,
            cameraYawDeg = saveCamYaw,
            cameraPitchDeg = cameraManager.pitchDeg,
            health = snap.health,
            stamina = snap.stamina,
            isCrouching = snap.isCrouching,
            playtimeSeconds = snap.playtimeSeconds,
            distanceTraveledMeters = snap.distanceTraveledMeters,
            districtName = district,
            worldRegionId = WorldManager.OFFLINE_REGION_ID,
            waypoint = _activeWaypoint.value,
            vehicleStateEncoded = vehicleManager.encodeSaveSection()
        )
        val ok = saveManager.saveGame(saveData)
        npcManager.saveNotableState()
        trafficManager.saveTrafficState()
        audioManager.playUiClick(confirm = ok)
        refreshSaveStatus()
        showBanner(if (ok) "Progress saved locally ($district)" else "Failed to save progress")
        return ok
    }

    fun updateSettings(transform: (GameSettings) -> GameSettings) {
        val updated = settingsManager.update(transform)
        audioManager.applySettings(updated)
        vehicleManager.applySettings(updated)
        npcManager.applySettings(updated)
        _npcDialogueSession.value = npcManager.interactionSystem.activeSession
    }

    fun applyRecommendedDeviceSettings() {
        updateSettings { it.withDeviceTierRecommendation(devicePerformanceTier) }
        showBanner("Applied ${devicePerformanceTier.displayName} preset (${devicePerformanceTier.recommendedPreset.displayName} · ${devicePerformanceTier.recommendedFpsLimit.label})")
    }

    fun clearCrashDiagnostics() {
        crashDiagnostics.clearReports()
        _crashDiagnosticsSnapshot.value = crashDiagnostics.snapshot()
        showBanner("Local crash diagnostics cleared")
    }

    fun recordRecoverableSubsystemFault(subsystem: String, throwable: Throwable, context: String) {
        if (crashDiagnostics.recordRecoverableError(subsystem, throwable, context)) {
            _crashDiagnosticsSnapshot.value = crashDiagnostics.snapshot()
        }
    }

    /**
     * Phase 3.3.4-R7: Responds to Android `onTrimMemory` / `onLowMemory` or critical heap pressure
     * by trimming duplicated CPU sector caches immediately and signaling the GL thread to trim GPU memory.
     */
    fun onMemoryPressure(level: MemoryPressureLevel) {
        memoryPressureLevel = level
        when (level) {
            MemoryPressureLevel.NORMAL -> Unit
            MemoryPressureLevel.WARNING -> {
                worldManager.streamer.trimCpuCache(aggressive = false)
                pendingGpuMemoryTrim.accumulateAndGet(1) { cur, req -> maxOf(cur, req) }
            }
            MemoryPressureLevel.CRITICAL -> {
                worldManager.streamer.trimCpuCache(aggressive = true)
                pendingGpuMemoryTrim.set(2)
            }
        }
    }

    fun consumePendingGpuMemoryTrim(): Int = pendingGpuMemoryTrim.getAndSet(0)

    fun showBanner(message: String?) {
        _uiState.value = _uiState.value.copy(statusBanner = message)
    }

    fun reportFps(fps: Int) {
        latestFps = fps.coerceIn(1, 240)
    }

    fun reportAdaptiveNpcMultiplier(multiplier: Float) {
        latestAdaptivePopMultiplier = multiplier.coerceIn(0.4f, 1.0f)
    }

    fun reportAdaptiveTrafficMultiplier(multiplier: Float) {
        latestAdaptiveTrafficMultiplier = multiplier.coerceIn(0.45f, 1.0f)
    }

    fun reportPerformance(snapshot: PerformanceSnapshot) {
        latestFps = snapshot.fps.coerceIn(1, 240)
        _performanceSnapshot.value = snapshot
    }

    fun stepCustomizationPreview(dt: Float) {
        ensureCharacterBound(_draftAppearance.value.bodyPreset)
        animationManager.updatePreviewIdle(dt)
    }

    fun stepSimulation(dt: Float) {
        if (_uiState.value.screen != GameScreen.PLAYING) return

        val safeDt = dt.coerceIn(0f, 0.05f)
        simulationElapsedSec += safeDt
        val settings = settingsManager.current

        // 1. Step Vehicle Subsystem (handles seated driving, transitions, nearby physics & FX pool)
        val vehRes = vehicleManager.step(
            playerPos = playerController.position,
            settings = settings,
            worldPhysics = physicsSystem,
            navRoute = _navigationRoute.value,
            dt = safeDt,
            extraTrafficVehicles = trafficManager.activeTrafficVehicles
        )
        if (vehRes.bannerMessage != null) {
            showBanner(vehRes.bannerMessage)
        }
        if (vehRes.hornTriggeredAt != null) {
            npcManager.notifyVehicleHorn(vehRes.hornTriggeredAt.x, vehRes.hornTriggeredAt.z)
            trafficManager.notifyPlayerHorn()
        }
        if (vehRes.transition.exitedVehicle) {
            val exitPos = vehRes.transition.exitWorldPosition ?: playerController.position
            val exitYaw = vehRes.transition.exitYawDeg ?: playerController.yawDeg
            playerController.placeOnVehicleExit(
                pos = exitPos,
                yaw = exitYaw
            )
            cameraManager.snapBehind(
                playerPos = playerController.position,
                playerYawDeg = playerController.yawDeg,
                distance = settings.cameraDistance,
                shoulderOffset = settings.cameraShoulderOffset
            )
            inputManager.resetAll()
        }

        val activeVeh = vehicleManager.activeVehicle()
        if (vehicleManager.isInVehicle() && activeVeh != null) {
            // Seated or transitioning in/out of vehicle: genuine vehicle skeletal animations + procedural IK
            playerController.syncExternalVehiclePose(
                pos = activeVeh.position,
                yaw = activeVeh.yawDeg,
                dt = safeDt,
                distanceDeltaMeters = vehRes.distanceDrivenMeters
            )
            val vehAnimState = resolveVehicleAnimationState(
                vehicle = activeVeh,
                phase = vehicleManager.controller.phase
            )
            val steerNorm = if (activeVeh.category.maxSteerDeg > 1f) {
                (activeVeh.steerAngleDeg / activeVeh.category.maxSteerDeg).coerceIn(-1f, 1f)
            } else {
                0f
            }
            if (vehicleManager.controller.phase == VehicleEnterExitPhase.SEATED) {
                animationManager.setVehicleIk(
                    steerNormalized = steerNorm,
                    isTwoWheeler = activeVeh.category.isTwoWheeler,
                    isBicycle = activeVeh.category.driveType == VehicleDriveType.BICYCLE,
                    leanDeg = activeVeh.rollDeg,
                    pedalPhaseRad = Math.toRadians(activeVeh.pedalSpinDeg.toDouble()).toFloat()
                )
            } else {
                animationManager.clearVehicleIk()
            }
            animationManager.setGroundSlopePitch(0f)
            animationManager.update(
                targetState = vehAnimState,
                horizontalSpeed = kotlin.math.abs(activeVeh.forwardSpeedMps),
                grounded = true,
                dt = safeDt
            )
            val primaryDistrict = worldManager.getPrimaryDistrictAt(activeVeh.position.x, activeVeh.position.z)
            audioManager.updateDistrictAmbience(primaryDistrict.audioZone, safeDt)
        } else {
            // On-foot exploration: preserve full Phase 1 -> Phase 2.2 movement, animation & camera + slope IK
            // + Phase 3.3.4-R1 solid vehicle OBB collision + Phase 3.3.4-R4 solid NPC capsule collision
            // (Phase 3.3.4-R7: cull distant >48m vehicles during on-foot OBB build)
            animationManager.clearVehicleIk()
            val input = inputManager.consumeFrameInput()
            val vehicleColliders = populateActiveVehicleColliders(
                includeTraffic = true,
                centerFilter = playerController.position,
                maxRadiusMeters = PerformanceStabilitySpec.ON_FOOT_VEHICLE_COLLIDER_RADIUS_METERS
            )
            val npcColliders = npcManager.populateNearbyPlayerNpcColliders(
                playerPos = playerController.position,
                outList = activeNpcCollidersScratch,
                scratchPool = npcColliderPool
            )
            val playerEvents = playerController.update(
                input = input,
                cameraYawDeg = cameraManager.yawDeg,
                controlSensitivity = settings.controlSensitivity,
                physics = physicsSystem,
                dt = safeDt,
                vehicleColliders = vehicleColliders,
                npcColliders = npcColliders
            )

            val playerSurface = worldManager.sampleFootstepSurface(
                playerController.position.x,
                playerController.position.y,
                playerController.position.z
            )
            if (playerEvents.jumped) {
                audioManager.playCharacterJump(
                    surface = playerSurface,
                    simTimeSec = simulationElapsedSec
                )
            }
            if (playerEvents.landed) {
                audioManager.playCharacterLand(
                    surface = playerSurface,
                    impactSpeedMps = playerEvents.landedImpactSpeed,
                    simTimeSec = simulationElapsedSec
                )
            }

            // Sample gentle terrain slope ahead of player for realistic ankle/spine slope alignment
            val sinY = MathUtil.sinDeg(playerController.yawDeg)
            val cosY = MathUtil.cosDeg(playerController.yawDeg)
            val hAhead = worldManager.terrain.sampleGroundHeight(
                playerController.position.x + sinY * 0.6f,
                playerController.position.z + cosY * 0.6f,
                playerController.position.y
            )
            val hHere = worldManager.terrain.sampleGroundHeight(
                playerController.position.x,
                playerController.position.z,
                playerController.position.y
            )
            val slopeDeg = Math.toDegrees(kotlin.math.atan2((hAhead - hHere).toDouble(), 0.6)).toFloat()
            animationManager.setGroundSlopePitch(if (playerController.grounded) slopeDeg else 0f)

            val animState = playerController.resolveAnimationState()
            val animResult = animationManager.update(
                targetState = animState,
                horizontalSpeed = playerController.horizontalSpeed,
                grounded = playerController.grounded,
                dt = safeDt
            )
            if (animResult.footstepTriggered && playerController.grounded) {
                val speedRatio = if (animState.nominalSpeed > 0.1f) {
                    (playerController.horizontalSpeed / animState.nominalSpeed).coerceIn(0.55f, 1.40f)
                } else 1.0f
                audioManager.playCharacterFootstep(
                    surface = playerSurface,
                    gait = animResult.movementGait,
                    footSide = animResult.footSide,
                    speedRatio = speedRatio,
                    simTimeSec = simulationElapsedSec
                )
            }

            val primaryDistrict = worldManager.getPrimaryDistrictAt(playerController.position.x, playerController.position.z)
            audioManager.updateDistrictAmbience(primaryDistrict.audioZone, safeDt)

            cameraManager.update(
                input = input,
                playerPos = playerController.position,
                playerYawDeg = playerController.yawDeg,
                isCrouching = playerController.isCrouching,
                isSprinting = playerController.isSprinting,
                playerSpeed = playerController.horizontalSpeed,
                sensitivity = settings.cameraSensitivity,
                settingsDistance = settings.cameraDistance,
                shoulderOffset = settings.cameraShoulderOffset,
                autoCenterEnabled = settings.cameraAutoCenter,
                invertY = settings.invertCameraY,
                physics = physicsSystem,
                dt = safeDt
            )
        }

        // 2. Step Phase 3.2 Autonomous Traffic & Road Simulation (signals, intersections, IDM AI, streaming)
        val inVehNow = vehicleManager.isInVehicle() && activeVeh != null
        val npcRefPos = if (inVehNow) activeVeh!!.position else playerController.position
        val npcRefVel = if (inVehNow) activeVeh!!.velocity else playerController.horizontalVelocity
        val npcCamPos = if (inVehNow) vehicleManager.cameraManager.eyePosition else cameraManager.eyePosition
        val npcCamYaw = if (inVehNow) vehicleManager.cameraManager.yawDeg else cameraManager.yawDeg

        val trafficHornPos = trafficManager.stepSimulation(
            dt = safeDt,
            elapsedWorldSec = simulationElapsedSec,
            playerPos = npcRefPos,
            playerInVehicle = inVehNow,
            playerVehicle = if (inVehNow) activeVeh else null,
            cameraPos = npcCamPos,
            cameraYawDeg = npcCamYaw,
            worldVehicles = vehicleManager.vehicles,
            pedestrians = npcManager.populationManager.pool,
            settings = settings,
            adaptiveTrafficMultiplier = latestAdaptiveTrafficMultiplier,
            playerAppearance = customizationManager.current,
            audioManager = vehicleManager.audioManager
        )
        if (trafficHornPos != null) {
            npcManager.notifyVehicleHorn(trafficHornPos.x, trafficHornPos.z, fromPlayer = false)
        }

        // 3. Step Phase 3.1 Living City Pedestrians & NPC Population (aware of ALL parked + traffic vehicles)
        combinedVehiclesScratch.clear()
        combinedVehiclesScratch.addAll(vehicleManager.vehicles)
        combinedVehiclesScratch.addAll(trafficManager.activeTrafficVehicles)

        npcManager.stepSimulation(
            dt = safeDt,
            elapsedWorldSec = simulationElapsedSec,
            playerPos = npcRefPos,
            playerVel = npcRefVel,
            playerInVehicle = inVehNow,
            cameraPos = npcCamPos,
            cameraYawDeg = npcCamYaw,
            vehicles = combinedVehiclesScratch,
            settings = settings,
            adaptivePopulationMultiplier = latestAdaptivePopMultiplier,
            playerAppearance = customizationManager.current,
            isPlayingScreen = _uiState.value.screen == GameScreen.PLAYING
        )

        // 3b. Phase 3.3.4-R4: Mutual on-foot Player-to-NPC separation after NPC step so walking
        // pedestrians cannot step into a stationary player and sprinting players never clip NPCs
        // (Phase 3.3.4-R7: cull >24m vehicles for this local overlap check)
        if (!inVehNow) {
            val vehicleCollidersPost = populateActiveVehicleColliders(
                includeTraffic = true,
                centerFilter = playerController.position,
                maxRadiusMeters = 24f
            )
            val resolvedPlayerPos = npcManager.resolvePlayerVsNpcOverlap(
                playerPos = playerController.position,
                playerVel = playerController.horizontalVelocity,
                playerRadius = PlayerController.RADIUS,
                playerHeight = playerController.currentHeight,
                vehicles = combinedVehiclesScratch,
                physics = physicsSystem,
                vehicleColliders = vehicleCollidersPost
            )
            if ((resolvedPlayerPos - playerController.position).lengthXZ() > 1e-4f) {
                playerController.applyExternalPositionCorrection(resolvedPlayerPos)
            }
        }

        // Waypoint arrival & periodic road-graph GPS route refresh
        val wp = _activeWaypoint.value
        if (wp != null) {
            val activePos = activeVeh?.position ?: playerController.position
            val dx = wp.x - activePos.x
            val dz = wp.z - activePos.z
            val arrivalThresholdSq = if (vehicleManager.isInVehicle()) 144f else 64f
            if (dx * dx + dz * dz < arrivalThresholdSq) {
                _activeWaypoint.value = null
                _navigationRoute.value = null
                audioManager.playUiClick(confirm = true)
                showBanner("Arrived at ${wp.label}")
            } else {
                navRouteRefreshAccum += safeDt
                if (navRouteRefreshAccum >= 0.45f) {
                    navRouteRefreshAccum = 0f
                    recomputeNavigationRoute(force = false)
                }
            }
        }

        hudPublishAccum += safeDt
        if (hudPublishAccum >= 0.05f) {
            hudPublishAccum = 0f
            publishHudTelemetry()
        }
    }

    fun publishHudTelemetry() {
        val snap = playerController.snapshot()
        val activeVeh = vehicleManager.activeVehicle()
        val inVeh = vehicleManager.isInVehicle() && activeVeh != null

        val refPos = if (inVeh) activeVeh!!.position else snap.position
        val refYaw = if (inVeh) activeVeh!!.yawDeg else snap.yawDeg
        val refCamYaw = if (inVeh) vehicleManager.cameraManager.yawDeg else cameraManager.yawDeg
        val refSpeed = if (inVeh) kotlin.math.abs(activeVeh!!.forwardSpeedMps) else snap.horizontalSpeed

        val wp = _activeWaypoint.value
        var wpDist: Float? = null
        var wpRelBearing: Float? = null
        if (wp != null) {
            val dx = wp.x - refPos.x
            val dz = wp.z - refPos.z
            wpDist = sqrt(dx * dx + dz * dz)
            // World bearing in degrees where 0 = +Z, 180 = -Z (matching playerYawDeg / cameraYawDeg convention)
            val worldBearingDeg = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
            wpRelBearing = MathUtil.normalizeAngleDeg(worldBearingDeg - refCamYaw)
        }
        _hudTelemetry.value = HudTelemetry(
            playerPos = refPos,
            playerYawDeg = refYaw,
            cameraYawDeg = refCamYaw,
            health = snap.health,
            stamina = snap.stamina,
            isExhausted = snap.isExhausted,
            isCrouching = snap.isCrouching,
            isSprinting = snap.isSprinting,
            grounded = snap.grounded,
            speedMetersPerSec = refSpeed,
            animationState = if (inVeh) animationManager.currentState else snap.animationState,
            districtName = worldManager.getDistrictAt(refPos.x, refPos.z),
            primaryDistrict = worldManager.getPrimaryDistrictAt(refPos.x, refPos.z),
            fps = latestFps,
            playtimeSeconds = snap.playtimeSeconds,
            distanceTraveledMeters = snap.distanceTraveledMeters,
            waypoint = wp,
            waypointDistanceMeters = wpDist,
            waypointRelativeBearingDeg = wpRelBearing
        )
        vehicleManager.publishTelemetry(
            playerPos = snap.position,
            settings = settingsManager.current,
            navRoute = _navigationRoute.value,
            extraTrafficVehicles = trafficManager.activeTrafficVehicles
        )
        _npcInteractionPrompt.value = npcManager.interactionSystem.currentPrompt
        _npcDialogueSession.value = npcManager.interactionSystem.activeSession
        _npcDiagnostics.value = npcManager.latestDiagnostics
        _trafficDiagnostics.value = trafficManager.latestDiagnostics
        _trafficMapOverlay.value = trafficManager.latestMapOverlay
        hudPublishCount++
        if (hudPublishCount == 1 || hudPublishCount % 5 == 0) {
            refreshVehicleMapPositions()
        }
    }

    fun onAppPaused() {
        crashDiagnostics.markCleanPauseOrExit()
        audioManager.pauseAmbience()
        inputManager.resetAll()
        vehicleManager.onPause()
        npcManager.onPause()
        trafficManager.onPause()
    }

    fun onAppResumed() {
        if (released.get()) return
        crashDiagnostics.markSessionResumed()
        if (_uiState.value.screen == GameScreen.PLAYING) {
            audioManager.resumeAmbience()
            vehicleManager.onResume()
            npcManager.onResume()
            trafficManager.onResume()
        }
    }

    /**
     * Resolves genuine Phase 2.4 vehicle skeletal animation clips by drive type, transition phase,
     * and real steering angle (eliminating the Phase 2.3 temporary CROUCH_IDLE driving hack).
     */
    fun resolveVehicleAnimationState(
        vehicle: VehicleInstance,
        phase: VehicleEnterExitPhase
    ): AnimationState {
        return when (vehicle.category.driveType) {
            VehicleDriveType.MOTORCYCLE -> when (phase) {
                VehicleEnterExitPhase.OPENING_DOOR, VehicleEnterExitPhase.ENTERING -> AnimationState.MOTO_MOUNT
                VehicleEnterExitPhase.EXITING -> AnimationState.MOTO_DISMOUNT
                else -> AnimationState.MOTO_RIDE
            }
            VehicleDriveType.BICYCLE -> when (phase) {
                VehicleEnterExitPhase.OPENING_DOOR, VehicleEnterExitPhase.ENTERING -> AnimationState.BIKE_MOUNT
                VehicleEnterExitPhase.EXITING -> AnimationState.BIKE_DISMOUNT
                else -> AnimationState.BIKE_PEDAL
            }
            VehicleDriveType.FOUR_WHEEL -> when (phase) {
                VehicleEnterExitPhase.OPENING_DOOR -> AnimationState.VEHICLE_DOOR_OPEN
                VehicleEnterExitPhase.ENTERING -> AnimationState.VEHICLE_ENTER
                VehicleEnterExitPhase.EXITING -> AnimationState.VEHICLE_EXIT
                else -> {
                    val normSteer = if (vehicle.category.maxSteerDeg > 1f) {
                        vehicle.steerAngleDeg / vehicle.category.maxSteerDeg
                    } else 0f
                    when {
                        normSteer > 0.28f -> AnimationState.VEHICLE_STEER_LEFT
                        normSteer < -0.28f -> AnimationState.VEHICLE_STEER_RIGHT
                        else -> AnimationState.VEHICLE_DRIVE_IDLE
                    }
                }
            }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        crashDiagnostics.markCleanPauseOrExit()
        runCatching { audioManager.release() }
        runCatching { vehicleManager.release() }
        runCatching { npcManager.release() }
        runCatching { trafficManager.release() }
        runCatching { worldManager.streamer.shutdown() }
        synchronized(parsedCharacterAssets) {
            parsedCharacterAssets.clear()
            cachedMaleCharacterAsset = null
            cachedFemaleCharacterAsset = null
        }
    }
}
