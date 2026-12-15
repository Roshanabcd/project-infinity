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
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.South
import androidx.compose.material.icons.filled.ZoomIn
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.core.HudTelemetry
import com.example.game.engine.PerformanceSnapshot
import com.example.game.input.InputManager
import com.example.game.math.Vec3
import com.example.game.npc.NpcDiagnosticsSnapshot
import com.example.game.npc.NpcDialogueSession
import com.example.game.npc.NpcInteractionPrompt
import com.example.game.settings.GameSettings
import com.example.game.traffic.TrafficDiagnosticsSnapshot
import com.example.game.traffic.TrafficMapOverlayData
import com.example.game.vehicle.VehicleHudTelemetry
import com.example.game.world.MinimapWorldData
import com.example.game.world.NavigationRoute
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassOverlay
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.StaminaExhausted
import com.example.ui.theme.StaminaSky
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Landscape Gameplay HUD & Simultaneous Multi-Touch Controls (Phase 2.3):
 * - Independent pointer tracking on Left Virtual Joystick, Right Camera Look Pad, and Action Cluster
 * - Contextual ENTER VEHICLE & GARAGE CUSTOMIZE prompts when standing near any vehicle
 * - Live Health, Stamina, District, Coordinates, Waypoint Compass Banner, Upgraded Radar Minimap + Full Map trigger
 */
@Composable
fun HudOverlay(
    telemetry: HudTelemetry,
    settings: GameSettings,
    worldData: MinimapWorldData,
    inputManager: InputManager,
    statusBanner: String?,
    onDismissBanner: () -> Unit,
    onPauseClick: () -> Unit,
    onOpenWorldMap: () -> Unit = {},
    onCycleMinimapZoom: () -> Unit = {},
    minimapRadiusMeters: Float = 90f,
    performanceSnapshot: PerformanceSnapshot = PerformanceSnapshot(),
    vehicleTelemetry: VehicleHudTelemetry = VehicleHudTelemetry(),
    navigationRoute: NavigationRoute? = null,
    vehiclePositions: List<Vec3> = emptyList(),
    onEnterVehicle: () -> Unit = {},
    onOpenGarageCustomize: () -> Unit = {},
    npcInteractionPrompt: NpcInteractionPrompt? = null,
    npcDialogueSession: NpcDialogueSession? = null,
    npcDiagnostics: NpcDiagnosticsSnapshot = NpcDiagnosticsSnapshot(),
    trafficDiagnostics: TrafficDiagnosticsSnapshot = TrafficDiagnosticsSnapshot(),
    trafficOverlay: TrafficMapOverlayData = TrafficMapOverlayData(),
    onInteractNpc: () -> Unit = {},
    onSelectNpcDialogueOption: (String) -> Unit = {},
    onGreetNpc: () -> Unit = {},
    onAskNpcDirections: () -> Unit = {},
    onCloseNpcDialogue: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            delay(2600L)
            onDismissBanner()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Dedicated Right-Side Camera Touch Look Pad
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.58f)
                .fillMaxHeight()
                .testTag("camera_look_pad")
                .pointerInput(inputManager) {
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
                                inputManager.addCameraLookDelta(delta.x, delta.y)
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
            // TOP-LEFT: Vitals, District, Coordinates + Optional Developer Diagnostics
            Column(
                modifier = Modifier.align(Alignment.TopStart),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .width(226.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(GlassOverlay)
                        .border(1.dp, BorderSubtle.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("hud_vitals_panel"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = telemetry.districtName.uppercase(),
                            style = MaterialTheme.typography.labelLarge,
                            color = SolarAmber,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = telemetry.animationState.displayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan,
                            modifier = Modifier.testTag("hud_player_status")
                        )
                    }

                    VitalBar(
                        label = stringResource(R.string.hud_health),
                        value = telemetry.health,
                        maxValue = 100f,
                        fillColor = HealthEmerald,
                        tag = "hud_health_bar"
                    )

                    VitalBar(
                        label = if (telemetry.isExhausted) "EXHAUSTED" else stringResource(R.string.hud_stamina),
                        value = telemetry.stamina,
                        maxValue = 100f,
                        fillColor = if (telemetry.isExhausted) StaminaExhausted else StaminaSky,
                        tag = "hud_stamina_bar"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = String.format("X:%+.0f  Z:%+.0f  Y:%+.1f", telemetry.playerPos.x, telemetry.playerPos.z, telemetry.playerPos.y),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        Text(
                            text = String.format("%.1f m/s", telemetry.speedMetersPerSec),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }

                // Optional Developer Performance Diagnostics Overlay (toggled in Settings)
                if (settings.showPerformanceOverlay) {
                    PerformanceDiagnosticsCard(
                        snapshot = performanceSnapshot,
                        npcDiagnostics = npcDiagnostics,
                        trafficDiagnostics = trafficDiagnostics
                    )
                }

                // Developer-Only NPC Debug Diagnostics Card (disabled by default)
                if (settings.showNpcDiagnostics) {
                    NpcDiagnosticsCard(diag = npcDiagnostics)
                }

                // Developer-Only Traffic Simulation Diagnostics Card (disabled by default)
                if (settings.showTrafficDiagnostics) {
                    TrafficDiagnosticsCard(diag = trafficDiagnostics)
                }
            }

            // TOP-CENTER: Waypoint Navigation Compass Bar + Transient Status Toast
            Column(
                modifier = Modifier.align(Alignment.TopCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val wp = telemetry.waypoint
                val wpDist = telemetry.waypointDistanceMeters
                val wpRel = telemetry.waypointRelativeBearingDeg
                if (wp != null && wpDist != null && wpRel != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(ObsidianBg.copy(alpha = 0.86f))
                            .border(1.dp, ElectricCyan.copy(alpha = 0.72f), RoundedCornerShape(18.dp))
                            .clickable(onClick = onOpenWorldMap)
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .testTag("hud_waypoint_pill"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Navigation,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier
                                .size(16.dp)
                                .rotate(-wpRel)
                        )
                        Text(
                            text = wp.label.uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = "${wpDist.toInt()}m",
                            style = MaterialTheme.typography.labelLarge,
                            color = SolarAmber
                        )
                    }
                }

                AnimatedVisibility(
                    visible = statusBanner != null,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(ObsidianBg.copy(alpha = 0.90f))
                            .border(1.dp, SolarAmber.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 16.dp, vertical = 7.dp)
                            .testTag("hud_status_banner")
                    ) {
                        Text(
                            text = statusBanner.orEmpty(),
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                    }
                }
            }

            // TOP-RIGHT: Live Minimap + Pause / World Map / Zoom / FPS Strip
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
                        // World Map Quick Button (48dp)
                        val mapCd = stringResource(R.string.cd_open_map)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(GlassOverlay)
                                .border(1.5.dp, ElectricCyan.copy(alpha = 0.65f), CircleShape)
                                .clickable(onClick = onOpenWorldMap)
                                .semantics { contentDescription = mapCd }
                                .testTag("hud_map_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Map,
                                contentDescription = mapCd,
                                tint = ElectricCyan,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // Pause Button (48dp)
                        val pauseCd = stringResource(R.string.cd_pause)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(GlassOverlay)
                                .border(1.5.dp, BorderSubtle, CircleShape)
                                .clickable(onClick = onPauseClick)
                                .semantics { contentDescription = pauseCd }
                                .testTag("pause_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = pauseCd,
                                tint = TextPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Minimap Zoom Cycle Pill
                        val zoomCd = stringResource(R.string.cd_minimap_zoom)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(GlassOverlay)
                                .border(1.dp, BorderSubtle.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .clickable(onClick = onCycleMinimapZoom)
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                                .semantics { contentDescription = zoomCd }
                                .testTag("hud_minimap_zoom_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Default.ZoomIn, contentDescription = null, tint = SolarAmber, modifier = Modifier.size(13.dp))
                            Text(
                                text = "${minimapRadiusMeters.toInt()}m",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }

                        // Live FPS & Active Graphics Preset readout
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(GlassOverlay)
                                .border(1.dp, BorderSubtle.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "${telemetry.fps} FPS",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan,
                                modifier = Modifier.testTag("hud_fps_counter")
                            )
                            Text(
                                text = settings.graphicsQuality.displayName.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }

                MinimapCanvas(
                    worldData = worldData,
                    playerPos = telemetry.playerPos,
                    playerYawDeg = telemetry.playerYawDeg,
                    cameraYawDeg = telemetry.cameraYawDeg,
                    diameter = 108.dp,
                    worldRadiusVisible = minimapRadiusMeters,
                    activeWaypoint = telemetry.waypoint,
                    navigationRoute = navigationRoute,
                    vehiclePositions = vehiclePositions,
                    npcDebugEntries = if (settings.showNpcDiagnostics) npcDiagnostics.debugEntries else emptyList(),
                    trafficOverlay = trafficOverlay,
                    showTrafficCongestion = settings.showMapTrafficCongestion,
                    showTrafficDiagnostics = settings.showTrafficDiagnostics,
                    onTapOpenMap = onOpenWorldMap
                )
            }

            // BOTTOM-CENTER: Active Phase 3.3.2 Branching NPC Conversation OR Contextual Vehicle / NPC Action Prompts
            val nearbyName = vehicleTelemetry.nearbyVehicleName
            if (npcDialogueSession != null && !vehicleTelemetry.inVehicle) {
                NpcBranchingDialogueCard(
                    session = npcDialogueSession,
                    onSelectOption = onSelectNpcDialogueOption,
                    onClose = onCloseNpcDialogue,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                )
            } else if (!vehicleTelemetry.inVehicle && (nearbyName != null || npcInteractionPrompt != null)) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (npcInteractionPrompt != null) {
                        val talkCd = stringResource(R.string.cd_talk_npc)
                        Row(
                            modifier = Modifier
                                .height(50.dp)
                                .clip(RoundedCornerShape(25.dp))
                                .background(ObsidianBg.copy(alpha = 0.90f))
                                .border(1.8.dp, ElectricCyan, RoundedCornerShape(25.dp))
                                .clickable(onClick = onInteractNpc)
                                .padding(horizontal = 16.dp)
                                .semantics { contentDescription = talkCd }
                                .testTag("npc_interact_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(19.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "TALK · ${npcInteractionPrompt.npcName.uppercase()}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary
                                )
                                val subtitle = buildString {
                                    if (npcInteractionPrompt.isImportantNpc) {
                                        append("LOCAL · ")
                                    }
                                    append(npcInteractionPrompt.occupation)
                                    if (npcInteractionPrompt.recognizedPlayer) {
                                        append(" · ")
                                        append(npcInteractionPrompt.relationshipTier.displayLabel)
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (npcInteractionPrompt.isImportantNpc) SolarAmber else TextSecondary
                                )
                            }
                        }
                    }

                    if (nearbyName != null) {
                        val enterCd = stringResource(R.string.cd_enter_vehicle)
                        val nearbyDisabled = vehicleTelemetry.nearbyVehicleEngineDisabled
                        val enterAccent = if (nearbyDisabled) StaminaExhausted else SolarAmber
                        Row(
                            modifier = Modifier
                                .height(50.dp)
                                .clip(RoundedCornerShape(25.dp))
                                .background(ObsidianBg.copy(alpha = 0.90f))
                                .border(1.8.dp, enterAccent, RoundedCornerShape(25.dp))
                                .clickable(onClick = onEnterVehicle)
                                .padding(horizontal = 18.dp)
                                .semantics { contentDescription = enterCd }
                                .testTag("enter_vehicle_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = enterAccent, modifier = Modifier.size(20.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "ENTER ${nearbyName.uppercase()}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary
                                )
                                if (nearbyDisabled) {
                                    Text(
                                        text = "ENGINE DISABLED · ${vehicleTelemetry.nearbyVehicleHealth.toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StaminaExhausted
                                    )
                                }
                            }
                        }

                        if (vehicleTelemetry.nearGarageBay) {
                            val garCd = stringResource(R.string.cd_vehicle_customize)
                            Row(
                                modifier = Modifier
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(25.dp))
                                    .background(ObsidianBg.copy(alpha = 0.90f))
                                    .border(1.5.dp, ElectricCyan, RoundedCornerShape(25.dp))
                                    .clickable(onClick = onOpenGarageCustomize)
                                    .padding(horizontal = 14.dp)
                                    .semantics { contentDescription = garCd }
                                    .testTag("garage_customize_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Build, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                                Text(text = "GARAGE", style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
                            }
                        }
                    }
                }
            }

            // BOTTOM-LEFT: Simultaneous Multi-Touch Virtual Joystick
            VirtualJoystick(
                onMoveChanged = { x, y -> inputManager.setTouchMove(x, y) },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = 6.dp)
            )

            // BOTTOM-RIGHT: Ergonomic Mobile Action Cluster
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HudActionButton(
                        icon = Icons.Default.CenterFocusStrong,
                        label = stringResource(R.string.btn_cam_reset),
                        contentDesc = stringResource(R.string.cd_camera_reset),
                        size = 50.dp,
                        active = false,
                        accentColor = ElectricCyan,
                        tag = "camera_reset_button",
                        onTap = { inputManager.requestCameraReset() }
                    )

                    HudActionButton(
                        icon = Icons.Default.South,
                        label = stringResource(R.string.btn_crouch),
                        contentDesc = stringResource(R.string.cd_crouch),
                        size = 54.dp,
                        active = telemetry.isCrouching,
                        accentColor = ElectricCyan,
                        tag = "crouch_button",
                        onTap = { inputManager.toggleCrouch() }
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    HudHoldOrToggleSprintButton(
                        isSprinting = telemetry.isSprinting || inputManager.isSprintToggled(),
                        isExhausted = telemetry.isExhausted,
                        onSprintHeldChange = { held -> inputManager.setTouchSprintHeld(held) },
                        onSprintTapToggle = { inputManager.toggleTouchSprint() }
                    )

                    HudActionButton(
                        icon = Icons.Default.ArrowUpward,
                        label = stringResource(R.string.btn_jump),
                        contentDesc = stringResource(R.string.cd_jump),
                        size = 64.dp,
                        active = !telemetry.grounded,
                        accentColor = SolarAmber,
                        tag = "jump_button",
                        onTap = { inputManager.triggerJump() }
                    )
                }
            }
        }
    }
}

@Composable
private fun PerformanceDiagnosticsCard(
    snapshot: PerformanceSnapshot,
    npcDiagnostics: NpcDiagnosticsSnapshot,
    trafficDiagnostics: TrafficDiagnosticsSnapshot
) {
    Column(
        modifier = Modifier
            .width(236.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.86f))
            .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag("hud_perf_overlay"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "DEV DIAGNOSTICS",
            style = MaterialTheme.typography.labelSmall,
            color = ElectricCyan
        )
        Text(
            text = String.format(
                "FPS: %d  (avg %.1f · p95 %.1f ms · CPU %.1f ms)",
                snapshot.fps,
                snapshot.frameTimeMs,
                snapshot.p95FrameTimeMs,
                snapshot.cpuRenderMs
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary
        )
        Text(
            text = String.format(
                "Spike: %.1f ms · Jank: %.0f%% · ShStride: %dx",
                snapshot.maxFrameSpikeMs,
                snapshot.jankFramePercent,
                snapshot.shadowPassStride
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = "Draws: ${snapshot.drawCalls}  ·  Tris: ${snapshot.triangles / 1000}k",
            style = MaterialTheme.typography.labelSmall,
            color = SolarAmber
        )
        Text(
            text = "Sectors: ${snapshot.visibleSectors} vis / ${snapshot.loadedSectors} gpu / ${snapshot.totalSectors}",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = String.format(
                "NPCs: %d/%d (%d vis) · Q:%d",
                npcDiagnostics.activeCount,
                npcDiagnostics.budgetTarget,
                npcDiagnostics.visibleCount,
                npcDiagnostics.navQueueLength
            ),
            style = MaterialTheme.typography.labelSmall,
            color = ElectricCyan
        )
        Text(
            text = String.format(
                "NPC ms: AI %.2f · Anim %.2f · Rnd %.2f",
                npcDiagnostics.aiUpdateMs,
                npcDiagnostics.animUpdateMs,
                npcDiagnostics.renderUpdateMs
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = String.format(
                "Traffic: %d/%d (%d vis) · N:%d M:%d F:%d",
                trafficDiagnostics.activeVehicles,
                trafficDiagnostics.budgetTarget,
                trafficDiagnostics.visibleCount,
                trafficDiagnostics.nearLodCount,
                trafficDiagnostics.mediumLodCount,
                trafficDiagnostics.farLodCount
            ),
            style = MaterialTheme.typography.labelSmall,
            color = ElectricCyan
        )
        Text(
            text = String.format(
                "Traffic ms: AI %.2f · Phys %.2f · Q:%d",
                trafficDiagnostics.aiUpdateMs,
                trafficDiagnostics.physicsUpdateMs,
                trafficDiagnostics.totalIntersectionQueue
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = String.format(
                "GPU: %.1f MB (Tex %.1f MB) · Scale: %d%%",
                snapshot.gpuMemoryMb,
                snapshot.textureBudgetMb,
                (snapshot.effectiveRenderScale * 100).toInt()
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = String.format(
                "Heap: %.0f/%.0f MB (%s) · Phys: %.2fms",
                snapshot.heapUsedMb,
                snapshot.heapMaxMb,
                snapshot.memoryPressureLabel,
                snapshot.collisionMs
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = "Adaptive: ${snapshot.adaptiveStatusLabel}",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
    }
}

@Composable
private fun TrafficDiagnosticsCard(diag: TrafficDiagnosticsSnapshot) {
    Column(
        modifier = Modifier
            .width(244.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.88f))
            .border(1.dp, ElectricCyan.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag("hud_traffic_diagnostics_overlay"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "TRAFFIC DEBUG (DEV ONLY)",
            style = MaterialTheme.typography.labelSmall,
            color = ElectricCyan
        )
        Text(
            text = String.format(
                "Active: %d/%d · Avg %.1f km/h · Scale %.0f%%",
                diag.activeVehicles,
                diag.budgetTarget,
                diag.averageTrafficSpeedKmh,
                diag.densityScaleFactor * 100f
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary
        )
        Text(
            text = "LOD: Near ${diag.nearLodCount} · Med ${diag.mediumLodCount} · Far ${diag.farLodCount} · Park ${diag.parkedTrafficCount}",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = "Lights: ${diag.stoppedAtLightsCount} stop · Q:${diag.totalIntersectionQueue} · LC:${diag.laneChangingCount} · Inc:${diag.activeIncidentCount}",
            style = MaterialTheme.typography.labelSmall,
            color = SolarAmber
        )
        Text(
            text = "Grid: ${diag.laneCount} lanes · ${diag.signalizedIntersectionCount} sigs · Spots ${diag.parkingSpotOccupied}/${diag.parkingSpotTotal}",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = "Deadlocks fixed: ${diag.deadlockRecoveriesTotal} · Spatial: ${diag.spatialQueryChecks}",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
    }
}

@Composable
private fun NpcDiagnosticsCard(diag: NpcDiagnosticsSnapshot) {
    Column(
        modifier = Modifier
            .width(236.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.88f))
            .border(1.dp, SolarAmber.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag("hud_npc_diagnostics_overlay"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "NPC DEBUG (DEV ONLY)",
            style = MaterialTheme.typography.labelSmall,
            color = SolarAmber
        )
        Text(
            text = "LOD: Near ${diag.nearLodCount} · Mid ${diag.midLodCount} · Far ${diag.farLodCount}",
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary
        )
        Text(
            text = "Nav: ${diag.navNodeCount} nodes · ${diag.crosswalkCount} xwalks · ${diag.activityPointCount} pts",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = "IDs: ${diag.uniqueIdentityCount} unique · ${diag.activeImportantNpcCount} local residents",
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary
        )
        Text(
            text = "Radar: Cyan=Near · Amber=Mid · Grn=Xwalk · Red=Flee",
            style = MaterialTheme.typography.labelSmall,
            color = ElectricCyan
        )
    }
}


@Composable
private fun VitalBar(
    label: String,
    value: Float,
    maxValue: Float,
    fillColor: Color,
    tag: String
) {
    val ratio = (value / maxValue).coerceIn(0f, 1f)
    Column(modifier = Modifier.fillMaxWidth().testTag(tag)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(text = "${value.toInt()}", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
        }
        Spacer(modifier = Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF1E293B))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(fillColor)
            )
        }
    }
}

@Composable
private fun VirtualJoystick(
    onMoveChanged: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 132.dp
) {
    var knobOffset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .size(size)
            .testTag("virtual_joystick")
            .pointerInput(Unit) {
                val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
                val maxRadius = min(this.size.width, this.size.height) * 0.38f

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id

                    fun updateFromPos(pos: Offset) {
                        val delta = pos - center
                        val dist = sqrt(delta.x * delta.x + delta.y * delta.y)
                        val clamped = if (dist > maxRadius && dist > 1e-3f) {
                            Offset(delta.x / dist * maxRadius, delta.y / dist * maxRadius)
                        } else {
                            delta
                        }
                        knobOffset = clamped
                        onMoveChanged(clamped.x / maxRadius, -clamped.y / maxRadius)
                    }

                    updateFromPos(down.position)
                    down.consume()

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) break
                        updateFromPos(change.position)
                        change.consume()
                    }
                    knobOffset = Offset.Zero
                    onMoveChanged(0f, 0f)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
            val outerR = this.size.minDimension * 0.46f
            val knobR = this.size.minDimension * 0.20f

            drawCircle(color = ObsidianBg.copy(alpha = 0.55f), radius = outerR, center = center)
            drawCircle(color = BorderSubtle.copy(alpha = 0.85f), radius = outerR, center = center, style = Stroke(width = 3f))
            drawCircle(color = Color.White.copy(alpha = 0.10f), radius = outerR * 0.5f, center = center, style = Stroke(width = 1.5f))

            val knobCenter = center + knobOffset
            drawCircle(color = SolarAmber.copy(alpha = 0.30f), radius = knobR * 1.18f, center = knobCenter)
            drawCircle(color = SolarAmber.copy(alpha = 0.90f), radius = knobR, center = knobCenter)
        }
    }
}

@Composable
private fun HudActionButton(
    icon: ImageVector,
    label: String,
    contentDesc: String,
    size: Dp,
    active: Boolean,
    accentColor: Color,
    tag: String,
    onTap: () -> Unit
) {
    val bg = if (active) accentColor.copy(alpha = 0.32f) else GlassOverlay
    val border = if (active) accentColor else BorderSubtle

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .border(1.5.dp, border, CircleShape)
            .semantics { contentDescription = contentDesc }
            .testTag(tag)
            .pointerInput(onTap) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    onTap()
                    val id = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == id } ?: break
                        if (!change.pressed) break
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) accentColor else TextPrimary,
                modifier = Modifier.size(if (size >= 60.dp) 24.dp else 18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) accentColor else TextSecondary
            )
        }
    }
}

@Composable
private fun HudHoldOrToggleSprintButton(
    isSprinting: Boolean,
    isExhausted: Boolean,
    onSprintHeldChange: (Boolean) -> Unit,
    onSprintTapToggle: () -> Unit
) {
    val cd = stringResource(R.string.cd_sprint)
    val accent = if (isExhausted) StaminaExhausted else SolarAmber
    val bg = if (isSprinting) accent.copy(alpha = 0.34f) else GlassOverlay
    val border = if (isSprinting) accent else BorderSubtle

    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.5.dp, border, CircleShape)
            .semantics { contentDescription = cd }
            .testTag("sprint_button")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = System.currentTimeMillis()
                    down.consume()
                    onSprintHeldChange(true)
                    val id = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == id } ?: break
                        if (!change.pressed) break
                    }
                    onSprintHeldChange(false)
                    if (System.currentTimeMillis() - downTime < 230L) {
                        onSprintTapToggle()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.DirectionsRun,
                contentDescription = null,
                tint = if (isSprinting) accent else TextPrimary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.btn_sprint),
                style = MaterialTheme.typography.labelSmall,
                color = if (isSprinting) accent else TextSecondary
            )
        }
    }
}
