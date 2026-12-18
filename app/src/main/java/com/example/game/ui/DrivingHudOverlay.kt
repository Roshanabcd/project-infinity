package com.example.game.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.core.HudTelemetry
import com.example.game.engine.PerformanceSnapshot
import com.example.game.math.Vec3
import com.example.game.settings.GameSettings
import com.example.game.traffic.TrafficDiagnosticsSnapshot
import com.example.game.traffic.TrafficMapOverlayData
import com.example.game.vehicle.DrivingControlPreset
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleEngineState
import com.example.game.vehicle.VehicleHudTelemetry
import com.example.game.vehicle.VehicleInputManager
import com.example.game.world.MinimapWorldData
import com.example.game.world.NavigationRoute
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassOverlay
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.StaminaExhausted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.hypot

/**
 * Responsive Android Driving HUD & Multi-Touch Controls (Phase 3.3.4-R10):
 * - Structural 3-slot top flex band (Speedometer | Flexible GPS Banner | Core Utilities + Minimap)
 *   backed by `DrivingHudLayoutSpec` so GPS banners NEVER overlap speedometer or driving controls
 * - Automatically falls back to a clean 2-tier top band on narrow/portrait multi-window layouts
 * - Integrated waypoint distance badge on both the top GPS banner and directly beneath the Minimap
 * - Relocates EXIT safely beneath the speedometer away from GAS/BRAKE/DRIFT pedals to prevent accidental exits
 * - Collapses secondary motorized toggles (Ignition, Headlights, Hazards, Recover) into a clean 1-tap drawer
 *   while auto-surfacing contextual 1-tap pills when engine is disabled/off or near a garage bay
 * - Preserves simultaneous multi-touch across all 8 vehicle categories, 4 camera modes, and 4 steering presets
 */
@Composable
fun DrivingHudOverlay(
    hudTelemetry: HudTelemetry,
    vehicleTelemetry: VehicleHudTelemetry,
    settings: GameSettings,
    worldData: MinimapWorldData,
    vehicleInput: VehicleInputManager,
    navigationRoute: NavigationRoute?,
    vehiclePositions: List<Vec3>,
    statusBanner: String?,
    onDismissBanner: () -> Unit,
    onPauseClick: () -> Unit,
    onOpenWorldMap: () -> Unit,
    onOpenGarageCustomize: () -> Unit,
    minimapRadiusMeters: Float = 130f,
    performanceSnapshot: PerformanceSnapshot = PerformanceSnapshot(),
    trafficDiagnostics: TrafficDiagnosticsSnapshot = TrafficDiagnosticsSnapshot(),
    trafficOverlay: TrafficMapOverlayData = TrafficMapOverlayData(),
    layoutSpec: DrivingHudLayoutSpec = DrivingHudLayoutSpec.DEFAULT,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            delay(2600L)
            onDismissBanner()
        }
    }

    var utilitiesExpanded by remember { mutableStateOf(false) }

    val activeCategory = vehicleTelemetry.activeVehicleCategory ?: VehicleCategory.SPORTS_CAR
    val vehicleProfile = remember(activeCategory, layoutSpec) { layoutSpec.vehicleProfileFor(activeCategory) }
    val isBicycle = !vehicleProfile.hasEngine

    val gpsModel = remember(
        vehicleTelemetry.navTurnInstruction,
        vehicleTelemetry.navRemainingRoadMeters,
        hudTelemetry.waypoint,
        hudTelemetry.waypointDistanceMeters,
        hudTelemetry.waypointRelativeBearingDeg,
        layoutSpec
    ) {
        layoutSpec.resolveGpsDisplay(
            navTurnInstruction = vehicleTelemetry.navTurnInstruction,
            navRemainingRoadMeters = vehicleTelemetry.navRemainingRoadMeters,
            waypointLabel = hudTelemetry.waypoint?.label,
            waypointDistanceMeters = hudTelemetry.waypointDistanceMeters,
            waypointRelativeBearingDeg = hudTelemetry.waypointRelativeBearingDeg
        )
    }

    val hasContextualPill = vehicleTelemetry.engineState == VehicleEngineState.DISABLED ||
        vehicleTelemetry.engineState == VehicleEngineState.OFF ||
        vehicleTelemetry.nearGarageBay

    val density = LocalDensity.current
    val cameraLookSlopPx = remember(density, layoutSpec) {
        with(density) { layoutSpec.touchSafety.cameraLookTouchSlopDp.dp.toPx() }
    }

    Box(modifier = modifier.fillMaxSize().testTag("driving_hud_overlay")) {
        // Background Camera Orbit Pad:
        // Strictly `requireUnconsumed = true` + touch slop so taps/holds on controls NEVER cause camera drift
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.62f)
                .fillMaxHeight()
                .testTag("vehicle_camera_look_pad")
                .pointerInput(vehicleInput, cameraLookSlopPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val pointerId: PointerId = down.id
                        var lastPos = down.position
                        var slopPassed = false
                        var accumX = 0f
                        var accumY = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) break
                            if (change.isConsumed) break
                            val delta = change.position - lastPos
                            lastPos = change.position
                            if (!slopPassed) {
                                accumX += delta.x
                                accumY += delta.y
                                if (hypot(accumX, accumY) >= cameraLookSlopPx) {
                                    slopPassed = true
                                    vehicleInput.addCameraLookDelta(accumX, accumY)
                                    change.consume()
                                }
                            } else if (delta != Offset.Zero) {
                                vehicleInput.addCameraLookDelta(delta.x, delta.y)
                                change.consume()
                            }
                        }
                    }
                }
        )

        // Safe-Area Responsive Layout Container (respects display cutouts, status bar & nav bar)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val safeW = maxWidth.value
            val safeH = maxHeight.value
            val computed = remember(
                safeW,
                safeH,
                activeCategory,
                vehicleTelemetry.cameraMode,
                settings.drivingControlPreset,
                settings.manualTransmission,
                gpsModel != null,
                hasContextualPill,
                layoutSpec
            ) {
                layoutSpec.computeLayout(
                    safeWidthDp = safeW,
                    safeHeightDp = safeH,
                    category = activeCategory,
                    cameraMode = vehicleTelemetry.cameraMode,
                    controlPreset = settings.drivingControlPreset,
                    manualTransmission = settings.manualTransmission,
                    hasActiveGps = gpsModel != null,
                    hasContextualActionPill = hasContextualPill
                )
            }
            val p = computed.profile
            val camAdj = computed.cameraAdjustment

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = p.outerHorizontalPadDp.dp, vertical = p.outerVerticalPadDp.dp)
            ) {
                // =====================================================================
                // TOP BAND: Guaranteed Non-Overlapping Speedometer | GPS | Utility+Map
                // =====================================================================
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(p.zoneGapDp.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        // TOP-LEFT: Compact Speedometer + Safe Isolated EXIT + Contextual Pill
                        Column(
                            horizontalAlignment = Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DrivingSpeedometerCard(
                                hudTelemetry = hudTelemetry,
                                vehicleTelemetry = vehicleTelemetry,
                                profile = p,
                                cameraAdjustment = camAdj,
                                vehicleProfile = vehicleProfile
                            )

                            if (!p.useStackedTopBand) {
                                SafeExitAndContextualRow(
                                    vehicleTelemetry = vehicleTelemetry,
                                    isBicycle = isBicycle,
                                    exitHeightDp = p.exitHeightDp,
                                    onExitVehicle = { vehicleInput.triggerExitVehicle() },
                                    onRecoverVehicle = { vehicleInput.triggerRecoverVehicle() },
                                    onToggleIgnition = { vehicleInput.triggerToggleIgnition() },
                                    onOpenGarageCustomize = onOpenGarageCustomize
                                )
                            }

                            if (settings.showPerformanceOverlay && !p.useStackedTopBand) {
                                DrivingPerfMiniCard(
                                    snapshot = performanceSnapshot,
                                    traffic = trafficDiagnostics,
                                    widthDp = p.speedometerWidthDp.dp
                                )
                            }

                            if (settings.showTrafficDiagnostics && !p.useStackedTopBand) {
                                DrivingTrafficDiagMiniCard(
                                    diag = trafficDiagnostics,
                                    widthDp = p.speedometerWidthDp.dp
                                )
                            }
                        }

                        // TOP-CENTER (Landscape): Dedicated weight(1f) slot so GPS banner can NEVER touch sides
                        if (!p.useStackedTopBand) {
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (gpsModel != null && computed.gpsMaxUsableWidthDp >= 96f) {
                                    DrivingGpsBanner(
                                        gpsModel = gpsModel,
                                        maxWidthDp = computed.gpsMaxUsableWidthDp,
                                        compactCamera = camAdj.compactGpsBanner,
                                        onOpenWorldMap = onOpenWorldMap
                                    )
                                }
                                DrivingStatusToast(
                                    statusBanner = statusBanner,
                                    maxWidthDp = computed.gpsMaxUsableWidthDp.coerceAtLeast(140f)
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }

                        // TOP-RIGHT: Clean Minimal Utility Cluster + Minimap with Waypoint Distance Chip
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(p.utilityButtonGapDp.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                // Core Utility Buttons (2x2 on landscape, 1x2 on narrow portrait)
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(p.utilityButtonGapDp.dp)
                                ) {
                                    if (p.useStackedTopBand) {
                                        DrivingSmallIconBtn(
                                            icon = Icons.Default.Videocam,
                                            cd = stringResource(R.string.cd_driving_camera),
                                            active = false,
                                            accent = ElectricCyan,
                                            tag = "driving_camera_button",
                                            sizeDp = p.utilityButtonSizeDp.dp,
                                            onClick = { vehicleInput.triggerCameraSwitch() }
                                        )
                                        DrivingSmallIconBtn(
                                            icon = Icons.Default.Pause,
                                            cd = stringResource(R.string.cd_pause),
                                            active = false,
                                            accent = TextPrimary,
                                            tag = "driving_pause_button",
                                            sizeDp = p.utilityButtonSizeDp.dp,
                                            onClick = onPauseClick
                                        )
                                    } else {
                                        Row(horizontalArrangement = Arrangement.spacedBy(p.utilityButtonGapDp.dp)) {
                                            DrivingSmallIconBtn(
                                                icon = Icons.Default.Videocam,
                                                cd = stringResource(R.string.cd_driving_camera),
                                                active = false,
                                                accent = ElectricCyan,
                                                tag = "driving_camera_button",
                                                sizeDp = p.utilityButtonSizeDp.dp,
                                                onClick = { vehicleInput.triggerCameraSwitch() }
                                            )
                                            DrivingSmallIconBtn(
                                                icon = Icons.Default.Pause,
                                                cd = stringResource(R.string.cd_pause),
                                                active = false,
                                                accent = TextPrimary,
                                                tag = "driving_pause_button",
                                                sizeDp = p.utilityButtonSizeDp.dp,
                                                onClick = onPauseClick
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(p.utilityButtonGapDp.dp)) {
                                            DrivingSmallIconBtn(
                                                icon = Icons.Default.Map,
                                                cd = stringResource(R.string.cd_open_map),
                                                active = false,
                                                accent = ElectricCyan,
                                                tag = "driving_map_button",
                                                sizeDp = p.utilityButtonSizeDp.dp,
                                                onClick = onOpenWorldMap
                                            )
                                            DrivingSmallIconBtn(
                                                icon = Icons.Default.Tune,
                                                cd = stringResource(R.string.cd_driving_controls_drawer),
                                                active = utilitiesExpanded ||
                                                    vehicleTelemetry.headlightsOn ||
                                                    vehicleTelemetry.hazardsOn,
                                                accent = SolarAmber,
                                                tag = "driving_utilities_toggle",
                                                sizeDp = p.utilityButtonSizeDp.dp,
                                                onClick = { utilitiesExpanded = !utilitiesExpanded }
                                            )
                                        }
                                    }
                                }

                                // Minimap + Dedicated Waypoint Distance / Scale Chip
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    MinimapCanvas(
                                        worldData = worldData,
                                        playerPos = hudTelemetry.playerPos,
                                        playerYawDeg = hudTelemetry.playerYawDeg,
                                        cameraYawDeg = hudTelemetry.cameraYawDeg,
                                        diameter = p.minimapDiameterDp.dp,
                                        worldRadiusVisible = minimapRadiusMeters,
                                        activeWaypoint = hudTelemetry.waypoint,
                                        navigationRoute = navigationRoute,
                                        vehiclePositions = vehiclePositions,
                                        trafficOverlay = trafficOverlay,
                                        showTrafficCongestion = settings.showMapTrafficCongestion,
                                        showTrafficDiagnostics = settings.showTrafficDiagnostics,
                                        onTapOpenMap = onOpenWorldMap
                                    )
                                    MinimapWaypointDistanceChip(
                                        distanceText = gpsModel?.distanceText,
                                        minimapRadiusMeters = minimapRadiusMeters,
                                        widthDp = p.minimapDiameterDp,
                                        heightDp = p.minimapDistanceChipHeightDp
                                    )
                                }
                            }

                            // Expandable Secondary Vehicle Systems Tray (Ignition, Headlights, Hazards, Recover)
                            AnimatedVisibility(
                                visible = utilitiesExpanded,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(28.dp))
                                        .background(ObsidianBg.copy(alpha = 0.88f))
                                        .border(1.dp, BorderSubtle.copy(alpha = 0.75f), RoundedCornerShape(28.dp))
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                        .testTag("driving_utilities_tray"),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!isBicycle) {
                                        val ignitionAccent = when (vehicleTelemetry.engineState) {
                                            VehicleEngineState.RUNNING -> HealthEmerald
                                            VehicleEngineState.DISABLED -> StaminaExhausted
                                            VehicleEngineState.OFF, VehicleEngineState.HUMAN_POWERED -> SolarAmber
                                        }
                                        DrivingSmallIconBtn(
                                            icon = Icons.Default.PowerSettingsNew,
                                            cd = stringResource(R.string.cd_driving_ignition),
                                            active = vehicleTelemetry.engineState != VehicleEngineState.OFF,
                                            accent = ignitionAccent,
                                            tag = "driving_ignition_button",
                                            onClick = { vehicleInput.triggerToggleIgnition() }
                                        )
                                        DrivingSmallIconBtn(
                                            icon = Icons.Default.Highlight,
                                            cd = stringResource(R.string.cd_driving_headlights),
                                            active = vehicleTelemetry.headlightsOn,
                                            accent = SolarAmber,
                                            tag = "driving_headlights_button",
                                            onClick = { vehicleInput.triggerToggleHeadlights() }
                                        )
                                        DrivingSmallIconBtn(
                                            icon = Icons.Default.Warning,
                                            cd = stringResource(R.string.cd_driving_hazards),
                                            active = vehicleTelemetry.hazardsOn,
                                            accent = SolarAmber,
                                            tag = "driving_hazards_button",
                                            onClick = { vehicleInput.triggerToggleHazards() }
                                        )
                                    }
                                    DrivingSmallIconBtn(
                                        icon = Icons.Default.Refresh,
                                        cd = stringResource(R.string.cd_driving_recover),
                                        active = vehicleTelemetry.engineState == VehicleEngineState.DISABLED,
                                        accent = HealthEmerald,
                                        tag = "driving_recover_button",
                                        onClick = {
                                            vehicleInput.triggerRecoverVehicle()
                                            utilitiesExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // PORTRAIT / NARROW SPLIT-SCREEN TIER-2: Full-width GPS Banner + Safe Exit below Top Row
                    if (p.useStackedTopBand) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (gpsModel != null) {
                                DrivingGpsBanner(
                                    gpsModel = gpsModel,
                                    maxWidthDp = computed.gpsMaxUsableWidthDp,
                                    compactCamera = camAdj.compactGpsBanner,
                                    onOpenWorldMap = onOpenWorldMap
                                )
                            }
                            DrivingStatusToast(
                                statusBanner = statusBanner,
                                maxWidthDp = computed.gpsMaxUsableWidthDp
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SafeExitAndContextualRow(
                                vehicleTelemetry = vehicleTelemetry,
                                isBicycle = isBicycle,
                                exitHeightDp = p.exitHeightDp,
                                onExitVehicle = { vehicleInput.triggerExitVehicle() },
                                onRecoverVehicle = { vehicleInput.triggerRecoverVehicle() },
                                onToggleIgnition = { vehicleInput.triggerToggleIgnition() },
                                onOpenGarageCustomize = onOpenGarageCustomize
                            )
                            DrivingSmallIconBtn(
                                icon = Icons.Default.Tune,
                                cd = stringResource(R.string.cd_driving_controls_drawer),
                                active = utilitiesExpanded,
                                accent = SolarAmber,
                                tag = "driving_utilities_toggle",
                                onClick = { utilitiesExpanded = !utilitiesExpanded }
                            )
                        }
                    }
                }

                // =====================================================================
                // BOTTOM-LEFT: Active Steering Preset (Buttons / Wheel / Stick / Tilt)
                // =====================================================================
                Box(
                    modifier = Modifier.align(Alignment.BottomStart)
                ) {
                    when (settings.drivingControlPreset) {
                        DrivingControlPreset.BUTTONS -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(p.steerButtonGapDp.dp)) {
                                HoldTouchButton(
                                    icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    label = "LEFT",
                                    cd = stringResource(R.string.cd_steer_left),
                                    width = p.steerButtonWidthDp.dp,
                                    height = p.steerButtonHeightDp.dp,
                                    accent = ElectricCyan,
                                    tag = "driving_steer_left",
                                    onHoldChange = { held -> vehicleInput.setSteerLeftHeld(held) }
                                )
                                HoldTouchButton(
                                    icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    label = "RIGHT",
                                    cd = stringResource(R.string.cd_steer_right),
                                    width = p.steerButtonWidthDp.dp,
                                    height = p.steerButtonHeightDp.dp,
                                    accent = ElectricCyan,
                                    tag = "driving_steer_right",
                                    onHoldChange = { held -> vehicleInput.setSteerRightHeld(held) }
                                )
                            }
                        }
                        DrivingControlPreset.VIRTUAL_WHEEL -> {
                            VirtualSteeringWheel(
                                sizeDp = computed.steeringRect.height.dp,
                                onSteerChanged = { axis -> vehicleInput.setSteerAxis(axis) }
                            )
                        }
                        DrivingControlPreset.JOYSTICK -> {
                            DrivingAnalogSteerStick(
                                widthDp = p.steerStickWidthDp.dp,
                                heightDp = p.steerStickHeightDp.dp,
                                onSteerChanged = { axis -> vehicleInput.setSteerAxis(axis) }
                            )
                        }
                        DrivingControlPreset.TILT -> {
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(GlassOverlay)
                                    .border(1.dp, ElectricCyan.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("driving_tilt_indicator"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                                Text(text = "TILT ACTIVE", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                            }
                        }
                    }
                }

                // =====================================================================
                // BOTTOM-RIGHT: Pure Driving Controls (Horn/Shifts + Drift/Brake/Gas)
                // EXIT is strictly isolated away from pedals to eliminate accidental taps
                // =====================================================================
                Column(
                    modifier = Modifier.align(Alignment.BottomEnd),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Secondary Driving Action Row offset left of the GAS pedal
                    Row(
                        modifier = Modifier.padding(end = (p.accelWidthDp + p.pedalGapDp * 0.5f).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (settings.manualTransmission && vehicleProfile.supportsManualTransmission) {
                            ManualShiftButton(label = "G-", tag = "driving_shift_down") { vehicleInput.triggerShiftDown() }
                            ManualShiftButton(label = "G+", tag = "driving_shift_up") { vehicleInput.triggerShiftUp() }
                        }

                        HoldTouchButton(
                            icon = Icons.Default.Campaign,
                            label = vehicleProfile.hornLabel,
                            cd = stringResource(R.string.cd_driving_horn),
                            width = p.hornWidthDp.dp,
                            height = p.hornHeightDp.dp,
                            accent = SolarAmber,
                            tag = "driving_horn_button",
                            onHoldChange = { held -> vehicleInput.setHornHeld(held) }
                        )
                    }

                    // Primary Pedal Row: Handbrake + Brake/Reverse + Accelerator
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(p.pedalGapDp.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        HoldTouchButton(
                            icon = null,
                            label = "DRIFT",
                            cd = stringResource(R.string.cd_driving_handbrake),
                            width = p.driftWidthDp.dp,
                            height = p.driftHeightDp.dp,
                            accent = SolarAmber,
                            tag = "driving_handbrake_button",
                            onHoldChange = { held -> vehicleInput.setHandbrake(held) }
                        )
                        HoldTouchButton(
                            icon = null,
                            label = "BRAKE\nREV",
                            cd = stringResource(R.string.cd_driving_brake),
                            width = p.brakeWidthDp.dp,
                            height = p.brakeHeightDp.dp,
                            accent = StaminaExhausted,
                            tag = "driving_brake_button",
                            onHoldChange = { held -> vehicleInput.setBrakeReverse(if (held) 1f else 0f) }
                        )
                        val accelLabel = layoutSpec.accelLabelFor(activeCategory, vehicleTelemetry.engineState)
                        val accelAccent = when {
                            isBicycle -> HealthEmerald
                            vehicleTelemetry.engineState == VehicleEngineState.DISABLED -> StaminaExhausted
                            vehicleTelemetry.engineState == VehicleEngineState.OFF -> SolarAmber
                            else -> HealthEmerald
                        }
                        HoldTouchButton(
                            icon = null,
                            label = accelLabel,
                            cd = stringResource(R.string.cd_driving_accel),
                            width = p.accelWidthDp.dp,
                            height = p.accelHeightDp.dp,
                            accent = accelAccent,
                            tag = "driving_accel_button",
                            onHoldChange = { held -> vehicleInput.setThrottle(if (held) 1f else 0f) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SafeExitAndContextualRow(
    vehicleTelemetry: VehicleHudTelemetry,
    isBicycle: Boolean,
    exitHeightDp: Float,
    onExitVehicle: () -> Unit,
    onRecoverVehicle: () -> Unit,
    onToggleIgnition: () -> Unit,
    onOpenGarageCustomize: () -> Unit
) {
    val speedLocked = vehicleTelemetry.speedKmh > 18
    val exitBorderColor = if (speedLocked) BorderSubtle.copy(alpha = 0.7f) else SolarAmber
    val exitBgColor = if (speedLocked) GlassOverlay else SolarAmber.copy(alpha = 0.22f)

    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Isolated EXIT pill (>= 48dp height, safely parked beneath speedometer away from pedals)
        val exitCd = stringResource(R.string.cd_exit_vehicle)
        Row(
            modifier = Modifier
                .height(exitHeightDp.coerceAtLeast(48f).dp)
                .clip(RoundedCornerShape(24.dp))
                .background(exitBgColor)
                .border(1.5.dp, exitBorderColor, RoundedCornerShape(24.dp))
                .clickable(onClick = onExitVehicle)
                .padding(horizontal = 12.dp)
                .semantics { contentDescription = exitCd }
                .testTag("driving_exit_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ExitToApp,
                contentDescription = exitCd,
                tint = if (speedLocked) TextSecondary else SolarAmber,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "EXIT",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (speedLocked) TextSecondary else TextPrimary
            )
        }

        // Contextual 1-tap action pill (only surfaces when immediately helpful)
        when {
            vehicleTelemetry.engineState == VehicleEngineState.DISABLED -> {
                val recoverCd = stringResource(R.string.cd_driving_recover)
                Row(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(HealthEmerald.copy(alpha = 0.24f))
                        .border(1.5.dp, HealthEmerald, RoundedCornerShape(24.dp))
                        .clickable(onClick = onRecoverVehicle)
                        .padding(horizontal = 10.dp)
                        .semantics { contentDescription = recoverCd }
                        .testTag("driving_recover_quick_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = HealthEmerald, modifier = Modifier.size(18.dp))
                    Text(text = "RECOVER", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
            }
            !isBicycle && vehicleTelemetry.engineState == VehicleEngineState.OFF -> {
                val ignCd = stringResource(R.string.cd_driving_ignition)
                Row(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(SolarAmber.copy(alpha = 0.24f))
                        .border(1.5.dp, SolarAmber, RoundedCornerShape(24.dp))
                        .clickable(onClick = onToggleIgnition)
                        .padding(horizontal = 10.dp)
                        .semantics { contentDescription = ignCd }
                        .testTag("driving_ignition_quick_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = null, tint = SolarAmber, modifier = Modifier.size(18.dp))
                    Text(text = "START", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
            }
            vehicleTelemetry.nearGarageBay -> {
                val garCd = stringResource(R.string.cd_vehicle_customize)
                Row(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(ElectricCyan.copy(alpha = 0.22f))
                        .border(1.5.dp, ElectricCyan, RoundedCornerShape(24.dp))
                        .clickable(onClick = onOpenGarageCustomize)
                        .padding(horizontal = 10.dp)
                        .semantics { contentDescription = garCd }
                        .testTag("driving_garage_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                    Text(text = "GARAGE", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun MinimapWaypointDistanceChip(
    distanceText: String?,
    minimapRadiusMeters: Float,
    widthDp: Float,
    heightDp: Float
) {
    val hasWaypoint = distanceText != null
    Row(
        modifier = Modifier
            .width(widthDp.dp)
            .height(heightDp.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.86f))
            .border(
                width = 1.dp,
                color = if (hasWaypoint) ElectricCyan.copy(alpha = 0.78f) else BorderSubtle.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 6.dp)
            .testTag("driving_minimap_distance_chip"),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasWaypoint) {
            Icon(
                imageVector = Icons.Default.Navigation,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = distanceText.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = SolarAmber,
                maxLines = 1,
                softWrap = false
            )
        } else {
            Text(
                text = "${minimapRadiusMeters.toInt()}m",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun DrivingStatusToast(
    statusBanner: String?,
    maxWidthDp: Float
) {
    AnimatedVisibility(visible = statusBanner != null, enter = fadeIn(), exit = fadeOut()) {
        Box(
            modifier = Modifier
                .widthIn(max = maxWidthDp.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(ObsidianBg.copy(alpha = 0.90f))
                .border(1.dp, SolarAmber.copy(alpha = 0.75f), RoundedCornerShape(18.dp))
                .padding(horizontal = 13.dp, vertical = 5.dp)
                .testTag("driving_status_banner")
        ) {
            Text(
                text = statusBanner.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
