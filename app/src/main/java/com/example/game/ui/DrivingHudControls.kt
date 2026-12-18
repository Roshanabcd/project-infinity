package com.example.game.ui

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.core.HudTelemetry
import com.example.game.engine.PerformanceSnapshot
import com.example.game.traffic.TrafficDiagnosticsSnapshot
import com.example.game.vehicle.VehicleDamageTier
import com.example.game.vehicle.VehicleEngineState
import com.example.game.vehicle.VehicleHudTelemetry
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassOverlay
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.StaminaExhausted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.min

/**
 * Modular Driving HUD UI components & multi-touch safe controls (Phase 3.3.4-R10).
 */

@Composable
internal fun DrivingSpeedometerCard(
    hudTelemetry: HudTelemetry,
    vehicleTelemetry: VehicleHudTelemetry,
    profile: HudScreenProfile,
    cameraAdjustment: CameraHudAdjustment,
    vehicleProfile: VehicleHudCategoryProfile,
    modifier: Modifier = Modifier
) {
    val compact = profile.screenClass == HudScreenClass.COMPACT_PHONE ||
        profile.screenClass == HudScreenClass.PORTRAIT_FALLBACK
    val engineAccent = when (vehicleTelemetry.engineState) {
        VehicleEngineState.RUNNING -> HealthEmerald
        VehicleEngineState.OFF -> SolarAmber
        VehicleEngineState.DISABLED -> StaminaExhausted
        VehicleEngineState.HUMAN_POWERED -> ElectricCyan
    }
    val shortEngineLabel = when (vehicleTelemetry.engineState) {
        VehicleEngineState.RUNNING -> "ON"
        VehicleEngineState.OFF -> "OFF"
        VehicleEngineState.DISABLED -> "DISABLED"
        VehicleEngineState.HUMAN_POWERED -> "PEDAL"
    }
    val hpRatio = (vehicleTelemetry.health / 100f).coerceIn(0f, 1f)
    val hpColor = when (vehicleTelemetry.damageTier) {
        VehicleDamageTier.PRISTINE, VehicleDamageTier.LIGHT -> HealthEmerald
        VehicleDamageTier.MODERATE -> SolarAmber
        VehicleDamageTier.SEVERE, VehicleDamageTier.ENGINE_DISABLED -> StaminaExhausted
    }
    val rpmRatio = (vehicleTelemetry.engineRpm / vehicleTelemetry.maxRpm.coerceAtLeast(100f)).coerceIn(0f, 1f)
    val rpmColor = when {
        rpmRatio > 0.85f -> StaminaExhausted
        rpmRatio > 0.65f -> SolarAmber
        else -> ElectricCyan
    }

    Column(
        modifier = modifier
            .width(profile.speedometerWidthDp.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(GlassOverlay)
            .border(1.dp, BorderSubtle.copy(alpha = 0.78f), RoundedCornerShape(12.dp))
            .padding(horizontal = if (compact) 9.dp else 11.dp, vertical = if (compact) 7.dp else 8.dp)
            .testTag("driving_dashboard_panel"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Row 1: Speed + KM/H + Gear + Authoritative Engine Status Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "${vehicleTelemetry.speedKmh}",
                    fontSize = if (compact) 24.sp else 28.sp,
                    lineHeight = if (compact) 26.sp else 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("driving_speedometer_text")
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = "KM/H",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (vehicleTelemetry.handbrakeOn) {
                    Text(
                        text = "P",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = StaminaExhausted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(StaminaExhausted.copy(alpha = 0.22f))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(if (compact) 26.dp else 28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(ObsidianBg)
                        .border(1.3.dp, ElectricCyan, RoundedCornerShape(7.dp))
                        .testTag("driving_gear_badge"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = vehicleTelemetry.gearLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan,
                        maxLines = 1
                    )
                }
            }
        }

        // Row 2: Slim RPM / Cadence Bar + Authoritative Engine Badge & Health %
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(engineAccent.copy(alpha = 0.18f))
                    .border(1.dp, engineAccent.copy(alpha = 0.78f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
                    .testTag("driving_engine_status_badge")
            ) {
                Text(
                    text = if (compact) shortEngineLabel else vehicleTelemetry.engineState.displayLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = engineAccent,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = if (vehicleTelemetry.damageTier == VehicleDamageTier.ENGINE_DISABLED) {
                    "CRIT ${vehicleTelemetry.health.toInt()}%"
                } else {
                    "HP ${vehicleTelemetry.health.toInt()}%"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = hpColor,
                maxLines = 1,
                softWrap = false
            )
        }

        // Dual Micro-Bars: RPM / Cadence (top) + Structural Health (bottom)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFF1E293B))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(rpmRatio)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (vehicleProfile.usesCadenceBar) HealthEmerald else rpmColor)
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFF1E293B))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(hpRatio)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(hpColor)
                )
            }
        }

        // Row 3: Minimal single-line Vehicle Name · Camera Mode / FPS
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = vehicleTelemetry.activeVehicleName.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = SolarAmber,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "${cameraAdjustment.badgeLabel} · ${hudTelemetry.fps}",
                style = MaterialTheme.typography.labelSmall,
                color = ElectricCyan,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun DrivingGpsBanner(
    gpsModel: DrivingGpsDisplayModel,
    maxWidthDp: Float,
    compactCamera: Boolean,
    onOpenWorldMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Sleek 36-44dp visual capsule with 48dp accessible tap target, strictly width-clamped so it NEVER overlaps side clusters
    Box(
        modifier = modifier
            .widthIn(max = maxWidthDp.dp)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenWorldMap)
            .testTag("driving_nav_pill"),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(18.dp))
                .background(ObsidianBg.copy(alpha = 0.88f))
                .border(1.dp, ElectricCyan.copy(alpha = 0.80f), RoundedCornerShape(18.dp))
                .padding(horizontal = 11.dp, vertical = if (compactCamera) 5.dp else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Navigation,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier
                    .size(15.dp)
                    .then(
                        if (gpsModel.isDirectWaypoint && gpsModel.relativeBearingDeg != null) {
                            Modifier.rotate(-gpsModel.relativeBearingDeg)
                        } else {
                            Modifier
                        }
                    )
            )
            Text(
                text = gpsModel.primaryText,
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (gpsModel.distanceText != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SolarAmber.copy(alpha = 0.18f))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = gpsModel.distanceText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = SolarAmber,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.testTag("driving_nav_distance_text")
                    )
                }
            }
        }
    }
}

@Composable
internal fun DrivingSmallIconBtn(
    icon: ImageVector,
    cd: String,
    active: Boolean,
    accent: Color,
    tag: String,
    sizeDp: Dp = 48.dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp.coerceAtLeast(48.dp))
            .clip(CircleShape)
            .background(if (active) accent.copy(alpha = 0.28f) else GlassOverlay)
            .border(1.5.dp, if (active) accent else BorderSubtle, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = cd }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = cd, tint = if (active) accent else TextPrimary, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun ManualShiftButton(label: String, tag: String, onClick: () -> Unit) {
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
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = ElectricCyan
        )
    }
}

/**
 * Multi-touch safe hold button:
 * - Tracks its own PointerId independently so simultaneous steering + gas + brake + horn never conflict
 * - Consumes down and all move events for its PointerId so background camera orbit never steals a held finger
 * - Guarantees release via try/finally and DisposableEffect so buttons can never get stuck on layout/state changes
 */
@Composable
internal fun HoldTouchButton(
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
    val latestOnHoldChange by rememberUpdatedState(onHoldChange)

    DisposableEffect(Unit) {
        onDispose {
            latestOnHoldChange(false)
        }
    }

    Box(
        modifier = Modifier
            .size(width = width.coerceAtLeast(48.dp), height = height.coerceAtLeast(48.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) accent.copy(alpha = 0.42f) else GlassOverlay)
            .border(1.8.dp, if (pressed) accent else BorderSubtle, RoundedCornerShape(14.dp))
            .semantics { contentDescription = cd }
            .testTag(tag)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    down.consume()
                    pressed = true
                    latestOnHoldChange(true)
                    val id = down.id
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == id } ?: break
                            change.consume()
                            if (!change.pressed) break
                        }
                    } finally {
                        pressed = false
                        latestOnHoldChange(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = if (pressed) accent else TextPrimary, modifier = Modifier.size(22.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                lineHeight = 13.sp,
                color = if (pressed) accent else TextPrimary
            )
        }
    }
}

@Composable
internal fun VirtualSteeringWheel(
    sizeDp: Dp,
    onSteerChanged: (Float) -> Unit
) {
    var steerAxis by remember { mutableFloatStateOf(0f) }
    val latestOnSteerChanged by rememberUpdatedState(onSteerChanged)

    DisposableEffect(Unit) {
        onDispose {
            latestOnSteerChanged(0f)
        }
    }

    Box(
        modifier = Modifier
            .size(sizeDp.coerceAtLeast(92.dp))
            .testTag("driving_virtual_wheel")
            .pointerInput(Unit) {
                val centerX = size.width * 0.5f
                val maxSpan = size.width * 0.44f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val id = down.id
                    fun update(pos: Offset) {
                        val axis = ((centerX - pos.x) / maxSpan).coerceIn(-1f, 1f)
                        steerAxis = axis
                        latestOnSteerChanged(axis)
                    }
                    update(down.position)
                    down.consume()
                    try {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == id } ?: break
                            if (!ch.pressed) {
                                ch.consume()
                                break
                            }
                            update(ch.position)
                            ch.consume()
                        }
                    } finally {
                        steerAxis = 0f
                        latestOnSteerChanged(0f)
                    }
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
                drawCircle(SolarAmber, radius = 6f, center = Offset(c.x, c.y - r))
            }
        }
    }
}

@Composable
internal fun DrivingAnalogSteerStick(
    widthDp: Dp,
    heightDp: Dp,
    onSteerChanged: (Float) -> Unit
) {
    var knobX by remember { mutableFloatStateOf(0f) }
    val latestOnSteerChanged by rememberUpdatedState(onSteerChanged)

    DisposableEffect(Unit) {
        onDispose {
            latestOnSteerChanged(0f)
        }
    }

    Box(
        modifier = Modifier
            .size(width = widthDp.coerceAtLeast(120.dp), height = heightDp.coerceAtLeast(56.dp))
            .testTag("driving_steer_joystick")
            .pointerInput(Unit) {
                val centerX = size.width * 0.5f
                val maxR = size.width * 0.36f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val id = down.id
                    fun update(pos: Offset) {
                        val dx = (pos.x - centerX).coerceIn(-maxR, maxR)
                        knobX = dx
                        latestOnSteerChanged((-dx / maxR).coerceIn(-1f, 1f))
                    }
                    update(down.position)
                    down.consume()
                    try {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == id } ?: break
                            if (!ch.pressed) {
                                ch.consume()
                                break
                            }
                            update(ch.position)
                            ch.consume()
                        }
                    } finally {
                        knobX = 0f
                        latestOnSteerChanged(0f)
                    }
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
internal fun DrivingPerfMiniCard(
    snapshot: PerformanceSnapshot,
    traffic: TrafficDiagnosticsSnapshot,
    widthDp: Dp
) {
    Column(
        modifier = Modifier
            .width(widthDp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.85f))
            .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = String.format("FPS:%d (%.1fms) D:%d T:%dk", snapshot.fps, snapshot.frameTimeMs, snapshot.drawCalls, snapshot.triangles / 1000),
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = String.format("Traffic:%d/%d AI:%.1fms Q:%d", traffic.activeVehicles, traffic.budgetTarget, traffic.aiUpdateMs, traffic.totalIntersectionQueue),
            style = MaterialTheme.typography.labelSmall,
            color = ElectricCyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun DrivingTrafficDiagMiniCard(
    diag: TrafficDiagnosticsSnapshot,
    widthDp: Dp
) {
    Column(
        modifier = Modifier
            .width(widthDp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.88f))
            .border(1.dp, SolarAmber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp)
            .testTag("driving_traffic_diagnostics_overlay"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "TRAFFIC DEBUG",
            style = MaterialTheme.typography.labelSmall,
            color = SolarAmber,
            maxLines = 1
        )
        Text(
            text = String.format("%d/%d · %.0f km/h · N:%d M:%d F:%d", diag.activeVehicles, diag.budgetTarget, diag.averageTrafficSpeedKmh, diag.nearLodCount, diag.mediumLodCount, diag.farLodCount),
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
