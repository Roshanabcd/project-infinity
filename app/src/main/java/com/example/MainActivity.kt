package com.example

import android.Manifest
import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.game.npc.MicStartRequestResult
import com.example.game.core.GameManager
import com.example.game.core.GameScreen
import com.example.game.engine.DeviceHardwareProfile
import com.example.game.engine.MemoryPressureLevel
import com.example.game.ui.AboutScreen
import com.example.game.ui.CharacterCustomizationScreen
import com.example.game.ui.DrivingHudOverlay
import com.example.game.ui.GameViewport
import com.example.game.ui.HudOverlay
import com.example.game.ui.MainMenuScreen
import com.example.game.ui.PauseOverlay
import com.example.game.ui.SettingsScreen
import com.example.game.ui.VehicleCustomizationOverlay
import com.example.game.ui.WorldMapScreen
import com.example.game.vehicle.DrivingControlPreset
import com.example.ui.theme.ProjectInfinityTheme

class MainActivity : ComponentActivity(), SensorEventListener {
    lateinit var gameManager: GameManager
        private set

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var tiltSensorRegistered: Boolean = false
    private var wantTiltSensor: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureImmersiveLandscapeBars()

        sensorManager = getSystemService(SENSOR_SERVICE) as? SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val hwProfile = detectHardwareProfile()
        gameManager = GameManager(
            storageDir = filesDir,
            androidAssets = assets,
            hardwareProfile = hwProfile,
            appContext = applicationContext
        )
        gameManager.crashDiagnostics.installUncaughtExceptionHandler()

        setContent {
            ProjectInfinityTheme {
                ProjectInfinityApp(
                    gameManager = gameManager,
                    onExitGame = { finish() },
                    onTiltSteeringActiveChanged = { active ->
                        wantTiltSensor = active
                        updateTiltSensorRegistration(active)
                    }
                )
            }
        }
    }

    private fun detectHardwareProfile(): DeviceHardwareProfile {
        val am = getSystemService(ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val totalRamMb = if (am != null) {
            am.getMemoryInfo(memInfo)
            (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1024L)
        } else {
            4096L
        }
        val lowRam = am?.isLowRamDevice == true
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val refreshHz = runCatching {
            @Suppress("DEPRECATION")
            display?.refreshRate ?: windowManager.defaultDisplay.refreshRate
        }.getOrDefault(60f).coerceIn(30f, 240f)
        return DeviceHardwareProfile(
            totalRamMb = totalRamMb,
            cpuCores = cores,
            isLowRamDevice = lowRam,
            displayRefreshHz = refreshHz
        )
    }

    private fun updateTiltSensorRegistration(shouldListen: Boolean) {
        val mgr = sensorManager ?: return
        val accel = accelerometer ?: return
        if (shouldListen && !tiltSensorRegistered) {
            tiltSensorRegistered = mgr.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
        } else if (!shouldListen && tiltSensorRegistered) {
            mgr.unregisterListener(this)
            tiltSensorRegistered = false
            if (::gameManager.isInitialized) {
                gameManager.vehicleManager.inputManager.setTiltSteerAxis(0f)
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER || !::gameManager.isInitialized) return
        // Landscape orientation: tilting top-left/right tilts Y acceleration (~ +/-4.5 m/s^2 for full lock)
        val normalized = (-event.values[1] / 4.5f).coerceIn(-1f, 1f)
        gameManager.vehicleManager.inputManager.setTiltSteerAxis(normalized)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun configureImmersiveLandscapeBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
    }

    override fun onPause() {
        super.onPause()
        updateTiltSensorRegistration(false)
        if (::gameManager.isInitialized) {
            gameManager.onAppPaused()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::gameManager.isInitialized) {
            gameManager.onAppResumed()
        }
        if (wantTiltSensor) updateTiltSensorRegistration(true)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!::gameManager.isInitialized) return
        val pressure = when {
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> MemoryPressureLevel.CRITICAL
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> MemoryPressureLevel.WARNING
            else -> MemoryPressureLevel.NORMAL
        }
        if (pressure != MemoryPressureLevel.NORMAL) {
            gameManager.onMemoryPressure(pressure)
        }
    }

    @Deprecated("Deprecated in Android API; forwarded to critical memory pressure trim")
    override fun onLowMemory() {
        @Suppress("DEPRECATION")
        super.onLowMemory()
        if (::gameManager.isInitialized) {
            gameManager.onMemoryPressure(MemoryPressureLevel.CRITICAL)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        updateTiltSensorRegistration(false)
        if (::gameManager.isInitialized && isFinishing) {
            gameManager.release()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (!::gameManager.isInitialized) return super.onKeyDown(keyCode, event)
        if (event?.repeatCount == 0) {
            val inVehicle = gameManager.vehicleManager.isInVehicle()
            val vehInput = gameManager.vehicleManager.inputManager
            when (keyCode) {
                KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_DPAD_UP -> {
                    if (inVehicle) vehInput.setKeyboardState(accel = true)
                    else gameManager.inputManager.setKeyMovement(forward = true)
                    return true
                }
                KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (inVehicle) vehInput.setKeyboardState(brake = true)
                    else gameManager.inputManager.setKeyMovement(backward = true)
                    return true
                }
                KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (inVehicle) vehInput.setKeyboardState(left = true)
                    else gameManager.inputManager.setKeyMovement(left = true)
                    return true
                }
                KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (inVehicle) vehInput.setKeyboardState(right = true)
                    else gameManager.inputManager.setKeyMovement(right = true)
                    return true
                }
                KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                    if (!inVehicle) gameManager.inputManager.setKeyMovement(sprint = true)
                    return true
                }
                KeyEvent.KEYCODE_SPACE -> {
                    if (inVehicle) vehInput.setKeyboardState(handbrake = true)
                    else gameManager.inputManager.triggerJump()
                    return true
                }
                KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_F -> {
                    if (gameManager.uiState.value.screen == GameScreen.PLAYING) {
                        if (inVehicle) vehInput.triggerExitVehicle()
                        else gameManager.tryEnterNearestVehicle()
                        return true
                    }
                }
                KeyEvent.KEYCODE_H -> {
                    if (inVehicle) {
                        vehInput.setKeyboardState(horn = true)
                        return true
                    }
                }
                KeyEvent.KEYCODE_L -> {
                    if (inVehicle) {
                        vehInput.triggerToggleHeadlights()
                        return true
                    }
                }
                KeyEvent.KEYCODE_I -> {
                    if (inVehicle) {
                        vehInput.triggerToggleIgnition()
                        return true
                    }
                }
                KeyEvent.KEYCODE_V -> {
                    if (inVehicle) {
                        vehInput.triggerCameraSwitch()
                        return true
                    }
                }
                KeyEvent.KEYCODE_G -> {
                    if (gameManager.uiState.value.screen == GameScreen.PLAYING) {
                        gameManager.openVehicleCustomization()
                        return true
                    }
                }
                KeyEvent.KEYCODE_LEFT_BRACKET -> {
                    if (inVehicle) {
                        vehInput.triggerShiftDown()
                        return true
                    }
                }
                KeyEvent.KEYCODE_RIGHT_BRACKET -> {
                    if (inVehicle) {
                        vehInput.triggerShiftUp()
                        return true
                    }
                }
                KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_CTRL_LEFT -> {
                    if (!inVehicle) gameManager.inputManager.toggleCrouch()
                    else vehInput.triggerCameraSwitch()
                    return true
                }
                KeyEvent.KEYCODE_R -> {
                    if (inVehicle) vehInput.triggerRecoverVehicle()
                    else gameManager.inputManager.requestCameraReset()
                    return true
                }
                KeyEvent.KEYCODE_T -> {
                    if (gameManager.uiState.value.screen == GameScreen.PLAYING && !inVehicle) {
                        if (gameManager.npcDialogueSession.value != null) {
                            gameManager.greetActiveNpc()
                        } else {
                            gameManager.interactWithNearbyNpc()
                        }
                        return true
                    }
                }
                KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4 -> {
                    val activeDlg = gameManager.npcDialogueSession.value
                    if (gameManager.uiState.value.screen == GameScreen.PLAYING && !inVehicle && activeDlg != null) {
                        val idx = keyCode - KeyEvent.KEYCODE_1
                        val opt = activeDlg.options.getOrNull(idx)
                        if (opt != null) {
                            gameManager.selectNpcDialogueOption(opt.id)
                            return true
                        }
                    }
                }
                KeyEvent.KEYCODE_M -> {
                    when (gameManager.uiState.value.screen) {
                        GameScreen.PLAYING -> gameManager.openWorldMap(GameScreen.PLAYING)
                        GameScreen.WORLD_MAP -> gameManager.closeWorldMap()
                        else -> return super.onKeyDown(keyCode, event)
                    }
                    return true
                }
                KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_P -> {
                    when (gameManager.uiState.value.screen) {
                        GameScreen.PLAYING -> {
                            if (gameManager.npcDialogueSession.value != null) {
                                gameManager.endNpcInteraction()
                            } else {
                                gameManager.pauseGame()
                            }
                        }
                        GameScreen.PAUSED -> gameManager.resumeGame()
                        GameScreen.WORLD_MAP -> gameManager.closeWorldMap()
                        GameScreen.VEHICLE_CUSTOMIZE -> gameManager.closeVehicleCustomization()
                        else -> return super.onKeyDown(keyCode, event)
                    }
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (!::gameManager.isInitialized) return super.onKeyUp(keyCode, event)
        val vehInput = gameManager.vehicleManager.inputManager
        when (keyCode) {
            KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_DPAD_UP -> {
                gameManager.inputManager.setKeyMovement(forward = false)
                vehInput.setKeyboardState(accel = false)
                return true
            }
            KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_DPAD_DOWN -> {
                gameManager.inputManager.setKeyMovement(backward = false)
                vehInput.setKeyboardState(brake = false)
                return true
            }
            KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_DPAD_LEFT -> {
                gameManager.inputManager.setKeyMovement(left = false)
                vehInput.setKeyboardState(left = false)
                return true
            }
            KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                gameManager.inputManager.setKeyMovement(right = false)
                vehInput.setKeyboardState(right = false)
                return true
            }
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                gameManager.inputManager.setKeyMovement(sprint = false)
                return true
            }
            KeyEvent.KEYCODE_SPACE -> {
                vehInput.setKeyboardState(handbrake = false)
                return true
            }
            KeyEvent.KEYCODE_H -> {
                vehInput.setKeyboardState(horn = false)
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onGenericMotionEvent(event: MotionEvent?): Boolean {
        if (!::gameManager.isInitialized) return super.onGenericMotionEvent(event)
        if (event != null && event.action == MotionEvent.ACTION_SCROLL &&
            gameManager.uiState.value.screen == GameScreen.PLAYING
        ) {
            val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (vScroll != 0f) {
                gameManager.updateSettings {
                    it.copy(cameraDistance = (it.cameraDistance - vScroll * 0.45f).coerceIn(2.8f, 8.2f))
                }
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }
}

@Composable
fun ProjectInfinityApp(
    gameManager: GameManager,
    onExitGame: () -> Unit,
    enable3dViewport: Boolean = true,
    onTiltSteeringActiveChanged: (Boolean) -> Unit = {}
) {
    val uiState by gameManager.uiState.collectAsStateWithLifecycle()
    val hudTelemetry by gameManager.hudTelemetry.collectAsStateWithLifecycle()
    val vehicleTelemetry by gameManager.vehicleTelemetry.collectAsStateWithLifecycle()
    val navigationRoute by gameManager.navigationRoute.collectAsStateWithLifecycle()
    val vehicleCustomTarget by gameManager.vehicleCustomizationTarget.collectAsStateWithLifecycle()
    val vehicleCustomRev by gameManager.vehicleCustomizeRevision.collectAsStateWithLifecycle()
    val settings by gameManager.settingsFlow.collectAsStateWithLifecycle()
    val draftAppearance by gameManager.draftAppearance.collectAsStateWithLifecycle()
    val activeWaypoint by gameManager.activeWaypoint.collectAsStateWithLifecycle()
    val minimapZoomIdx by gameManager.minimapZoomIndex.collectAsStateWithLifecycle()
    val perfSnapshot by gameManager.performanceSnapshot.collectAsStateWithLifecycle()
    val npcPrompt by gameManager.npcInteractionPrompt.collectAsStateWithLifecycle()
    val npcDialogue by gameManager.npcDialogueSession.collectAsStateWithLifecycle()
    val npcDiagnostics by gameManager.npcDiagnostics.collectAsStateWithLifecycle()
    val trafficDiagnostics by gameManager.trafficDiagnostics.collectAsStateWithLifecycle()
    val trafficMapOverlay by gameManager.trafficMapOverlay.collectAsStateWithLifecycle()
    val vehicleMapPositions by gameManager.vehicleMapPositionsFlow.collectAsStateWithLifecycle()
    val crashDiagnostics by gameManager.crashDiagnosticsFlow.collectAsStateWithLifecycle()

    val tiltActive = settings.drivingControlPreset == DrivingControlPreset.TILT &&
        uiState.screen == GameScreen.PLAYING &&
        vehicleTelemetry.inVehicle
    LaunchedEffect(tiltActive) {
        onTiltSteeringActiveChanged(tiltActive)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        gameManager.onNpcMicPermissionResult(granted)
    }

    val minimapRadiusMeters = when (minimapZoomIdx) {
        0 -> 90f
        1 -> 150f
        else -> 230f
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if ((uiState.isSessionActive ||
                uiState.screen == GameScreen.CUSTOMIZE ||
                uiState.screen == GameScreen.VEHICLE_CUSTOMIZE) && enable3dViewport
        ) {
            GameViewport(
                gameManager = gameManager,
                modifier = Modifier.fillMaxSize()
            )
        }

        when (uiState.screen) {
            GameScreen.MAIN_MENU -> {
                MainMenuScreen(
                    uiState = uiState,
                    settings = settings,
                    onContinueClick = { gameManager.continueGame() },
                    onNewGameClick = { gameManager.startNewGame("New Game — Infinity Bay 600m") },
                    onFreeRoamClick = { gameManager.startNewGame("Full Free Roam — 8 Districts") },
                    onCustomizeClick = { gameManager.openCustomization(GameScreen.MAIN_MENU) },
                    onSettingsClick = { gameManager.openSettings(GameScreen.MAIN_MENU) },
                    onAboutClick = { gameManager.openAbout() },
                    onExitClick = onExitGame
                )
            }

            GameScreen.PLAYING -> {
                val vehPositions = vehicleMapPositions
                if (vehicleTelemetry.inVehicle) {
                    DrivingHudOverlay(
                        hudTelemetry = hudTelemetry,
                        vehicleTelemetry = vehicleTelemetry,
                        settings = settings,
                        worldData = gameManager.worldManager.minimapData,
                        vehicleInput = gameManager.vehicleManager.inputManager,
                        navigationRoute = navigationRoute,
                        vehiclePositions = vehPositions,
                        statusBanner = uiState.statusBanner,
                        onDismissBanner = { gameManager.showBanner(null) },
                        onPauseClick = { gameManager.pauseGame() },
                        onOpenWorldMap = { gameManager.openWorldMap(GameScreen.PLAYING) },
                        onOpenGarageCustomize = { gameManager.openVehicleCustomization() },
                        minimapRadiusMeters = (minimapRadiusMeters * 1.35f).coerceAtMost(260f),
                        performanceSnapshot = perfSnapshot,
                        trafficDiagnostics = trafficDiagnostics,
                        trafficOverlay = trafficMapOverlay
                    )
                } else {
                    HudOverlay(
                        telemetry = hudTelemetry,
                        settings = settings,
                        worldData = gameManager.worldManager.minimapData,
                        inputManager = gameManager.inputManager,
                        statusBanner = uiState.statusBanner,
                        onDismissBanner = { gameManager.showBanner(null) },
                        onPauseClick = { gameManager.pauseGame() },
                        onOpenWorldMap = { gameManager.openWorldMap(GameScreen.PLAYING) },
                        onCycleMinimapZoom = { gameManager.cycleMinimapZoom() },
                        minimapRadiusMeters = minimapRadiusMeters,
                        performanceSnapshot = perfSnapshot,
                        vehicleTelemetry = vehicleTelemetry,
                        navigationRoute = navigationRoute,
                        vehiclePositions = vehPositions,
                        onEnterVehicle = { gameManager.tryEnterNearestVehicle() },
                        onOpenGarageCustomize = { gameManager.openVehicleCustomization() },
                        npcInteractionPrompt = npcPrompt,
                        npcDialogueSession = npcDialogue,
                        npcDiagnostics = npcDiagnostics,
                        trafficDiagnostics = trafficDiagnostics,
                        trafficOverlay = trafficMapOverlay,
                        onInteractNpc = { gameManager.interactWithNearbyNpc() },
                        onSelectNpcDialogueOption = { optionId -> gameManager.selectNpcDialogueOption(optionId) },
                        onGreetNpc = { gameManager.greetActiveNpc() },
                        onAskNpcDirections = { gameManager.askNpcForDirections() },
                        onCloseNpcDialogue = { gameManager.endNpcInteraction() },
                        onSetNpcConversationMode = { mode -> gameManager.setNpcConversationMode(mode) },
                        onReplayNpcVoice = { gameManager.replayNpcDialogueVoice() },
                        onStopNpcVoice = { gameManager.stopNpcDialogueVoice() },
                        onRequestNpcMicListening = {
                            val result = gameManager.requestNpcVoiceListening()
                            if (result == MicStartRequestResult.NEEDS_PERMISSION) {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onCancelNpcMicListening = { gameManager.cancelNpcVoiceListening() },
                        onToggleNpcAutoTurn = { gameManager.toggleNpcAutoTurnListening() }
                    )
                }
            }

            GameScreen.PAUSED -> {
                PauseOverlay(
                    telemetry = hudTelemetry,
                    statusBanner = uiState.statusBanner,
                    onResumeClick = { gameManager.resumeGame() },
                    onWorldMapClick = { gameManager.openWorldMap(GameScreen.PAUSED) },
                    onCustomizeClick = { gameManager.openCustomization(GameScreen.PAUSED) },
                    onSaveClick = { gameManager.saveCurrentGame() },
                    onSettingsClick = { gameManager.openSettings(GameScreen.PAUSED) },
                    onMainMenuClick = { gameManager.returnToMainMenu() }
                )
            }

            GameScreen.WORLD_MAP -> {
                WorldMapScreen(
                    worldData = gameManager.worldManager.minimapData,
                    telemetry = hudTelemetry,
                    activeWaypoint = activeWaypoint,
                    onSetWaypoint = { x, z, label -> gameManager.setWaypoint(x, z, label) },
                    onClearWaypoint = { gameManager.clearWaypoint() },
                    onClose = { gameManager.closeWorldMap() },
                    navigationRoute = navigationRoute,
                    vehiclePositions = vehicleMapPositions,
                    trafficOverlay = trafficMapOverlay,
                    showMapTrafficCongestion = settings.showMapTrafficCongestion,
                    showTrafficDiagnostics = settings.showTrafficDiagnostics
                )
            }

            GameScreen.CUSTOMIZE -> {
                CharacterCustomizationScreen(
                    appearance = draftAppearance,
                    modelInfo = uiState.activeModelInfo,
                    initialZoom = gameManager.previewZoom,
                    onUpdateAppearance = { gameManager.updateDraftAppearance(it) },
                    onRotatePreview = { gameManager.rotatePreview(it) },
                    onZoomChanged = { gameManager.setPreviewZoom(it) },
                    onResetClick = { gameManager.resetDraftAppearance() },
                    onCancelClick = { gameManager.cancelCustomization() },
                    onApplyClick = { gameManager.applyCustomization() }
                )
            }

            GameScreen.VEHICLE_CUSTOMIZE -> {
                val target = vehicleCustomTarget
                if (target != null) {
                    key(vehicleCustomRev) {
                        VehicleCustomizationOverlay(
                            vehicle = target,
                            onSelectPaint = { gameManager.updateVehiclePaint(it) },
                            onSelectWheelFinish = { gameManager.updateVehicleWheelFinish(it) },
                            onToggleHeadlights = { gameManager.toggleVehicleHeadlights(it) },
                            onRepairAndReset = { gameManager.repairAndResetVehicle() },
                            onDone = { gameManager.closeVehicleCustomization() },
                            onRepairOnly = { gameManager.repairVehicleKeepAppearance() }
                        )
                    }
                }
            }

            GameScreen.SETTINGS -> {
                SettingsScreen(
                    settings = settings,
                    onUpdateSettings = { gameManager.updateSettings(it) },
                    onResetDefaults = {
                        val defaults = gameManager.settingsManager.resetDefaults()
                        gameManager.audioManager.applySettings(defaults)
                        gameManager.vehicleManager.applySettings(defaults)
                    },
                    onBack = { gameManager.closeSettings() },
                    deviceTierLabel = "${gameManager.devicePerformanceTier.displayName} (${gameManager.devicePerformanceTier.recommendedPreset.displayName} · ${gameManager.devicePerformanceTier.recommendedFpsLimit.label})",
                    onApplyRecommendedPreset = { gameManager.applyRecommendedDeviceSettings() },
                    crashDiagnostics = crashDiagnostics,
                    onClearCrashDiagnostics = { gameManager.clearCrashDiagnostics() }
                )
            }

            GameScreen.ABOUT -> {
                AboutScreen(onBack = { gameManager.closeAbout() })
            }
        }
    }
}
