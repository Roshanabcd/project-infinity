package com.example.game.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.game.core.HudTelemetry
import com.example.game.engine.PerformanceSnapshot
import com.example.game.math.Vec3
import com.example.game.settings.GameSettings
import com.example.game.traffic.TrafficDiagnosticsSnapshot
import com.example.game.traffic.TrafficMapOverlayData
import com.example.game.vehicle.DrivingControlPreset
import com.example.game.vehicle.VehicleDamageTier
import com.example.game.vehicle.VehicleDriveType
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
import kotlin.math.min

/**
 * Dedicated Android Landscape Driving HUD & Multi-Touch Controls (Phase 2.3):
 * - 4 selectable steering presets (Left/Right Buttons, Virtual Steering Wheel, Analog Joystick, Device Tilt)
 * - Simultaneous multi-touch steering, Accelerator, Brake/Reverse, Handbrake, and Camera Look Pad
 * - Live Speedometer (km/h), Gear Indicator + Optional Manual Shifts, RPM Tachometer, Damage/Health Bar
 * - Road-graph Turn-by-Turn GPS Banner, Minimap with route overlay, Horn, Headlights, Hazards, Camera Switch, Recover & Exit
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
    modifier: Modifier = Modifier
) {
    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            delay(2600L)
            onDismissBanner()
        }
    }

    val isBicycle = vehicleTelemetry.activeVehicleCategory?.driveType == VehicleDriveType.BICYCLE

    Box(modifier = modifier.fillMaxSize().testTag("driving_hud_overlay")) {
        // Right-half invisible Camera Orbit Touch Pad
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.55f)
                .fillMaxHeight()
                .testTag("vehicle_camera_look_pad")
                .pointerInput(vehicleInput) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val pointerId: PointerId = down.id
                        var lastPos = down.position
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) break
                            val delta = change.position - lastPos
                            lastPos = change.position
                            if (delta != Offset.Zero) {
                                vehicleInput.addCameraLookDelta(delta.x, delta.y)
                                change.consume()
                            }
                        }
                    }
                }
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            // TOP-LEFT: Vehicle Speedometer, Gear, RPM, Damage/Health & Surface Telemetry
            Column(
                modifier = Modifier.align(Alignment.TopStart),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .width(238.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(GlassOverlay)
                        .border(1.dp, BorderSubtle.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("driving_dashboard_panel"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = vehicleTelemetry.activeVehicleName.uppercase(),
                            style = MaterialTheme.typography.labelLarge,
                            color = SolarAmber,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = vehicleTelemetry.surfaceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }

                    // Authoritative Engine Status Badge (Phase 3.3.4-R5 — never contradicts damage state)
                    val engineAccent = when (vehicleTelemetry.engineState) {
                        VehicleEngineState.RUNNING -> HealthEmerald
                        VehicleEngineState.OFF -> SolarAmber
                        VehicleEngineState.DISABLED -> StaminaExhausted
                        VehicleEngineState.HUMAN_POWERED -> ElectricCyan
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(engineAccent.copy(alpha = 0.18f))
                                .border(1.dp, engineAccent.copy(alpha = 0.78f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                .testTag("driving_engine_status_badge")
                        ) {
                            Text(
                                text = vehicleTelemetry.engineState.displayLabel.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = engineAccent
                            )
                        }
                        if (vehicleTelemetry.engineState == VehicleEngineState.DISABLED) {
                            Text(
                                text = "TAP RECOVER",
                                style = MaterialTheme.typography.labelSmall,
                                color = StaminaExhausted
                            )
                        } else if (vehicleTelemetry.engineState == VehicleEngineState.OFF) {
                            Text(
                                text = "IGNITION OFF",
                                style = MaterialTheme.typography.labelSmall,
                                color = SolarAmber
                            )
                        }
                    }

                    // Digital Speedometer + Gear Badge
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = "${vehicleTelemetry.speedKmh}",
                                fontSize = 30.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = TextPrimary,
                                modifier = Modifier.testTag("driving_speedometer_text")
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "KM/H",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                modifier = Modifier.padding(bottom = 5.dp)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (vehicleTelemetry.handbrakeOn) {
                                Text(
                                    text = "P",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StaminaExhausted,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(StaminaExhausted.copy(alpha = 0.2f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ObsidianBg)
                                    .border(1.5.dp, ElectricCyan, RoundedCornerShape(8.dp))
                                    .testTag("driving_gear_badge"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = vehicleTelemetry.gearLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = ElectricCyan
                                )
                            }
                        }
                    }

                    // RPM / Cadence Bar
                    val rpmRatio = (vehicleTelemetry.engineRpm / vehicleTelemetry.maxRpm.coerceAtLeast(100f)).coerceIn(0f, 1f)
                    val rpmColor = when {
                        rpmRatio > 0.85f -> StaminaExhausted
                        rpmRatio > 0.65f -> SolarAmber
                        else -> ElectricCyan
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFF1E293B))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(rpmRatio)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(rpmColor)
                        )
                    }

                    // Vehicle Structural Integrity / Damage Bar
                    val hpRatio = (vehicleTelemetry.health / 100f).coerceIn(0f, 1f)
                    val hpColor = when (vehicleTelemetry.damageTier) {
                        VehicleDamageTier.PRISTINE, VehicleDamageTier.LIGHT -> HealthEmerald
                        VehicleDamageTier.MODERATE -> SolarAmber
                        VehicleDamageTier.SEVERE, VehicleDamageTier.ENGINE_DISABLED -> StaminaExhausted
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val conditionLabel = if (vehicleTelemetry.damageTier == VehicleDamageTier.ENGINE_DISABLED) {
                            "CRITICAL DAMAGE"
                        } else {
                            vehicleTelemetry.damageTier.displayName.uppercase()
                        }
                        Text(
                            text = conditionLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = hpColor
                        )
                        Text(
                            text = "${vehicleTelemetry.health.toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFF1E293B))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(hpRatio)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(hpColor)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = hudTelemetry.districtName,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1
                        )
                        Text(
                            text = "${hudTelemetry.fps} FPS · ${vehicleTelemetry.cameraMode.displayName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                }

                if (settings.showPerformanceOverlay) {
                    DrivingPerfMiniCard(performanceSnapshot, trafficDiagnostics)
                }

                if (settings.showTrafficDiagnostics) {
                    DrivingTrafficDiagMiniCard(trafficDiagnostics)
                }
            }

            // TOP-CENTER: Road-Graph Turn-by-Turn GPS Banner & Status Toast
            Column(
                modifier = Modifier.align(Alignment.TopCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val turnText = vehicleTelemetry.navTurnInstruction
                if (turnText != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(ObsidianBg.copy(alpha = 0.88f))
                            .border(1.dp, ElectricCyan.copy(alpha = 0.78f), RoundedCornerShape(18.dp))
                            .clickable(onClick = onOpenWorldMap)
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .testTag("driving_nav_pill"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Navigation, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                        Text(
                            text = turnText,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            maxLines = 1
                        )
                        vehicleTelemetry.navRemainingRoadMeters?.let { rem ->
                            Text(
                                text = "${rem}m",
                                style = MaterialTheme.typography.labelLarge,
                                color = SolarAmber
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = statusBanner != null, enter = fadeIn(), exit = fadeOut()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(ObsidianBg.copy(alpha = 0.90f))
                            .border(1.dp, SolarAmber.copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 16.dp, vertical = 7.dp)
                            .testTag("driving_status_banner")
                    ) {
                        Text(
                            text = statusBanner.orEmpty(),
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                    }
                }
            }

            // TOP-RIGHT: Utility Cluster (Camera, Lights, Hazards, Recover, Garage, Map, Pause) + Minimap
            Row(
                modifier = Modifier.align(Alignment.TopEnd),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DrivingSmallIconBtn(
                            icon = Icons.Default.Videocam,
                            cd = stringResource(R.string.cd_driving_camera),
                            active = false,
                            accent = ElectricCyan,
                            tag = "driving_camera_button",
                            onClick = { vehicleInput.triggerCameraSwitch() }
                        )
                        DrivingSmallIconBtn(
                            icon = Icons.Default.Map,
                            cd = stringResource(R.string.cd_open_map),
                            active = false,
                            accent = ElectricCyan,
                            tag = "driving_map_button",
                            onClick = onOpenWorldMap
                        )
                        DrivingSmallIconBtn(
                            icon = Icons.Default.Pause,
                            cd = stringResource(R.string.cd_pause),
                            active = false,
                            accent = TextPrimary,
                            tag = "driving_pause_button",
                            onClick = onPauseClick
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            onClick = { vehicleInput.triggerRecoverVehicle() }
                        )
                        if (vehicleTelemetry.nearGarageBay) {
                            DrivingSmallIconBtn(
                                icon = Icons.Default.Build,
                                cd = stringResource(R.string.cd_vehicle_customize),
                                active = true,
                                accent = SolarAmber,
                                tag = "driving_garage_button",
                                onClick = onOpenGarageCustomize
                            )
                        }
                    }
                }

                MinimapCanvas(
                    worldData = worldData,
                    playerPos = hudTelemetry.playerPos,
                    playerYawDeg = hudTelemetry.playerYawDeg,
                    cameraYawDeg = hudTelemetry.cameraYawDeg,
                    diameter = 104.dp,
                    worldRadiusVisible = minimapRadiusMeters,
                    activeWaypoint = hudTelemetry.waypoint,
                    navigationRoute = navigationRoute,
                    vehiclePositions = vehiclePositions,
                    trafficOverlay = trafficOverlay,
                    showTrafficCongestion = settings.showMapTrafficCongestion,
                    showTrafficDiagnostics = settings.showTrafficDiagnostics,
                    onTapOpenMap = onOpenWorldMap
                )
            }

            // BOTTOM-LEFT: Active Steering Preset (Buttons / Virtual Wheel / Analog Stick / Device Tilt)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = 6.dp)
            ) {
                when (settings.drivingControlPreset) {
                    DrivingControlPreset.BUTTONS -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            HoldTouchButton(
                                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                label = "LEFT",
                                cd = stringResource(R.string.cd_steer_left),
                                width = 76.dp,
                                height = 68.dp,
                                accent = ElectricCyan,
                                tag = "driving_steer_left",
                                onHoldChange = { held -> vehicleInput.setSteerLeftHeld(held) }
                            )
                            HoldTouchButton(
                                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                label = "RIGHT",
                                cd = stringResource(R.string.cd_steer_right),
                                width = 76.dp,
                                height = 68.dp,
                                accent = ElectricCyan,
                                tag = "driving_steer_right",
                                onHoldChange = { held -> vehicleInput.setSteerRightHeld(held) }
                            )
                        }
                    }
                    DrivingControlPreset.VIRTUAL_WHEEL -> {
                        VirtualSteeringWheel(
                            onSteerChanged = { axis -> vehicleInput.setSteerAxis(axis) }
                        )
                    }
                    DrivingControlPreset.JOYSTICK -> {
                        DrivingAnalogSteerStick(
                            onSteerChanged = { axis -> vehicleInput.setSteerAxis(axis) }
                        )
                    }
                    DrivingControlPreset.TILT -> {
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(GlassOverlay)
                                .border(1.dp, ElectricCyan.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("driving_tilt_indicator"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(22.dp))
                            Text(text = "TILT STEERING ACTIVE", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                            Text(text = "Tilt device left / right", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }
                }
            }

            // BOTTOM-RIGHT: Exit, Horn, Optional Manual Gears, Handbrake, Brake/Reverse & Accelerator Pedals
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (settings.manualTransmission && !isBicycle) {
                        ManualShiftButton(label = "G-", tag = "driving_shift_down") { vehicleInput.triggerShiftDown() }
                        ManualShiftButton(label = "G+", tag = "driving_shift_up") { vehicleInput.triggerShiftUp() }
                    }

                    HoldTouchButton(
                        icon = Icons.Default.Campaign,
                        label = if (isBicycle) "BELL" else "HORN",
                        cd = stringResource(R.string.cd_driving_horn),
                        width = 58.dp,
                        height = 50.dp,
                        accent = SolarAmber,
                        tag = "driving_horn_button",
                        onHoldChange = { held -> vehicleInput.setHornHeld(held) }
                    )

                    // Exit Vehicle Pill (48dp+ touch target)
                    Row(
                        modifier = Modifier
                            .height(50.dp)
                            .clip(RoundedCornerShape(25.dp))
                            .background(SolarAmber.copy(alpha = 0.24f))
                            .border(1.5.dp, SolarAmber, RoundedCornerShape(25.dp))
                            .clickable { vehicleInput.triggerExitVehicle() }
                            .padding(horizontal = 14.dp)
                            .testTag("driving_exit_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = stringResource(R.string.cd_exit_vehicle), tint = SolarAmber, modifier = Modifier.size(20.dp))
                        Text(text = "EXIT", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    }
                }

                // Pedal Row: Handbrake + Brake/Reverse + Accelerator
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    HoldTouchButton(
                        icon = null,
                        label = "DRIFT",
                        cd = stringResource(R.string.cd_driving_handbrake),
                        width = 58.dp,
                        height = 58.dp,
                        accent = SolarAmber,
                        tag = "driving_handbrake_button",
                        onHoldChange = { held -> vehicleInput.setHandbrake(held) }
                    )
                    HoldTouchButton(
                        icon = null,
                        label = "BRAKE\nREV",
                        cd = stringResource(R.string.cd_driving_brake),
                        width = 68.dp,
                        height = 72.dp,
                        accent = StaminaExhausted,
                        tag = "driving_brake_button",
                        onHoldChange = { held -> vehicleInput.setBrakeReverse(if (held) 1f else 0f) }
                    )
                    val accelLabel = when {
                        isBicycle -> "PEDAL"
                        vehicleTelemetry.engineState == VehicleEngineState.DISABLED -> "DEAD"
                        vehicleTelemetry.engineState == VehicleEngineState.OFF -> "OFF"
                        else -> "GAS"
                    }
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
                        width = 74.dp,
                        height = 92.dp,
                        accent = accelAccent,
                        tag = "driving_accel_button",
                        onHoldChange = { held -> vehicleInput.setThrottle(if (held) 1f else 0f) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DrivingSmallIconBtn(
    icon: ImageVector,
    cd: String,
    active: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (active) accent.copy(alpha = 0.28f) else GlassOverlay)
            .border(1.5.dp, if (active) accent else BorderSubtle, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = cd }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = cd, tint = if (active) accent else TextPrimary, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun ManualShiftButton(label: String, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(GlassOverlay)
            .border(1.5.dp, ElectricCyan, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
    }
}

@Composable
private fun HoldTouchButton(
    icon: ImageVector?,
    label: String,
    cd: String,
    width: Dp,
    height: Dp,
    accent: Color,
    tag: String,
    onHoldChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) accent.copy(alpha = 0.40f) else GlassOverlay)
            .border(1.8.dp, if (pressed) accent else BorderSubtle, RoundedCornerShape(14.dp))
            .semantics { contentDescription = cd }
            .testTag(tag)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    onHoldChange(true)
                    val id = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == id } ?: break
                        if (!change.pressed) break
                    }
                    pressed = false
                    onHoldChange(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = if (pressed) accent else TextPrimary, modifier = Modifier.size(24.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (pressed) accent else TextPrimary
            )
        }
    }
}

@Composable
private fun VirtualSteeringWheel(
    onSteerChanged: (Float) -> Unit
) {
    var steerAxis by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .size(136.dp)
            .testTag("driving_virtual_wheel")
            .pointerInput(Unit) {
                val centerX = size.width * 0.5f
                val maxSpan = size.width * 0.44f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val id = down.id
                    fun update(pos: Offset) {
                        // Left of center -> +1 (left turn); right of center -> -1 (right turn)
                        val axis = ((centerX - pos.x) / maxSpan).coerceIn(-1f, 1f)
                        steerAxis = axis
                        onSteerChanged(axis)
                    }
                    update(down.position)
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == id } ?: break
                        if (!ch.pressed) break
                        update(ch.position)
                        ch.consume()
                    }
                    steerAxis = 0f
                    onSteerChanged(0f)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width * 0.5f, size.height * 0.5f)
            val r = size.minDimension * 0.42f
            drawCircle(ObsidianBg.copy(alpha = 0.62f), radius = r + 6f, center = c)
            rotate(degrees = -steerAxis * 95f, pivot = c) {
                drawCircle(ElectricCyan, radius = r, center = c, style = Stroke(width = 10f))
                drawCircle(SolarAmber, radius = r * 0.24f, center = c)
                drawLine(ElectricCyan, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = 7f)
                drawLine(ElectricCyan, c, Offset(c.x, c.y + r), strokeWidth = 7f)
                // Top center marker band
                drawCircle(SolarAmber, radius = 6f, center = Offset(c.x, c.y - r))
            }
        }
    }
}

@Composable
private fun DrivingAnalogSteerStick(
    onSteerChanged: (Float) -> Unit
) {
    var knobX by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .size(width = 152.dp, height = 78.dp)
            .testTag("driving_steer_joystick")
            .pointerInput(Unit) {
                val centerX = size.width * 0.5f
                val maxR = size.width * 0.36f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val id = down.id
                    fun update(pos: Offset) {
                        val dx = (pos.x - centerX).coerceIn(-maxR, maxR)
                        knobX = dx
                        onSteerChanged((-dx / maxR).coerceIn(-1f, 1f))
                    }
                    update(down.position)
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == id } ?: break
                        if (!ch.pressed) break
                        update(ch.position)
                        ch.consume()
                    }
                    knobX = 0f
                    onSteerChanged(0f)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width * 0.5f, size.height * 0.5f)
            val trackHalf = size.width * 0.38f
            drawLine(ObsidianBg.copy(alpha = 0.72f), Offset(c.x - trackHalf, c.y), Offset(c.x + trackHalf, c.y), strokeWidth = 34f)
            drawLine(BorderSubtle, Offset(c.x - trackHalf, c.y), Offset(c.x + trackHalf, c.y), strokeWidth = 4f)
            val knobPos = Offset(c.x + knobX, c.y)
            drawCircle(ElectricCyan.copy(alpha = 0.3f), radius = min(size.height * 0.42f, 30f), center = knobPos)
            drawCircle(ElectricCyan, radius = min(size.height * 0.32f, 22f), center = knobPos)
        }
    }
}

@Composable
private fun DrivingPerfMiniCard(
    snapshot: PerformanceSnapshot,
    traffic: TrafficDiagnosticsSnapshot
) {
    Column(
        modifier = Modifier
            .width(238.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.85f))
            .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = String.format("FPS: %d (%.1fms) · Draws: %d · Tris: %dk", snapshot.fps, snapshot.frameTimeMs, snapshot.drawCalls, snapshot.triangles / 1000),
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary
        )
        Text(
            text = String.format("Traffic: %d/%d · AI %.2fms · Q:%d", traffic.activeVehicles, traffic.budgetTarget, traffic.aiUpdateMs, traffic.totalIntersectionQueue),
            style = MaterialTheme.typography.labelSmall,
            color = ElectricCyan
        )
        Text(
            text = String.format("Sectors: %d/%d · GPU: %.1fMB · Scale: %d%%", snapshot.visibleSectors, snapshot.loadedSectors, snapshot.gpuMemoryMb, (snapshot.effectiveRenderScale * 100).toInt()),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
    }
}

@Composable
private fun DrivingTrafficDiagMiniCard(diag: TrafficDiagnosticsSnapshot) {
    Column(
        modifier = Modifier
            .width(238.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.88f))
            .border(1.dp, SolarAmber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("driving_traffic_diagnostics_overlay"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "TRAFFIC DEBUG (DEV ONLY)",
            style = MaterialTheme.typography.labelSmall,
            color = SolarAmber
        )
        Text(
            text = String.format("Active: %d/%d · Avg %.1f km/h · Inc:%d", diag.activeVehicles, diag.budgetTarget, diag.averageTrafficSpeedKmh, diag.activeIncidentCount),
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary
        )
        Text(
            text = "LOD N:${diag.nearLodCount} M:${diag.mediumLodCount} F:${diag.farLodCount} · Lights:${diag.stoppedAtLightsCount} · Fix:${diag.deadlockRecoveriesTotal}",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
    }
}
