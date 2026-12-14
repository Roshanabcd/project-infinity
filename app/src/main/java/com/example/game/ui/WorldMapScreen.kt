package com.example.game.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.core.HudTelemetry
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.traffic.TrafficCongestionLevel
import com.example.game.traffic.TrafficDriverState
import com.example.game.traffic.TrafficMapOverlayData
import com.example.game.traffic.TrafficSignalColor
import com.example.game.world.MinimapCategory
import com.example.game.world.MinimapWorldData
import com.example.game.world.NavigationRoute
import com.example.game.world.Waypoint
import com.example.game.world.WorldLandmark
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Full-Screen Interactive 600m x 600m World Map (Phase 2.3):
 * - Smooth drag pan & pinch-to-zoom across all 8 districts
 * - Displays highways, streets, bridges, dirt roads, coastal ocean, beach, parks, buildings, 13 landmarks & 40 vehicles
 * - Tap anywhere to compute a road-following Dijkstra GPS route with turn-by-turn guidance
 */
@Composable
fun WorldMapScreen(
    worldData: MinimapWorldData,
    telemetry: HudTelemetry,
    activeWaypoint: Waypoint?,
    onSetWaypoint: (Float, Float, String) -> Unit,
    onClearWaypoint: () -> Unit,
    onClose: () -> Unit,
    navigationRoute: NavigationRoute? = null,
    vehiclePositions: List<Vec3> = emptyList(),
    trafficOverlay: TrafficMapOverlayData = TrafficMapOverlayData(),
    showMapTrafficCongestion: Boolean = true,
    showTrafficDiagnostics: Boolean = false
) {
    BackHandler(onBack = onClose)

    // Pan center in world meters (0,0 = Sunset District center) + zoom multiplier
    var camWorldX by remember { mutableFloatStateOf(telemetry.playerPos.x) }
    var camWorldZ by remember { mutableFloatStateOf(telemetry.playerPos.z) }
    var zoom by remember { mutableFloatStateOf(1.15f) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }

    val worldSpan = worldData.worldHalfExtent * 2f

    fun basePxPerMeter(): Float {
        val minDim = min(canvasSize.width, canvasSize.height).coerceAtLeast(1).toFloat()
        return (minDim * 0.92f / worldSpan) * zoom
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.96f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("world_map_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val backCd = stringResource(R.string.cd_back)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianSurface)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                            .clickable(onClick = onClose)
                            .semantics { contentDescription = backCd }
                            .testTag("world_map_close_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = backCd, tint = TextPrimary)
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.map_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = SolarAmber
                        )
                        Text(
                            text = stringResource(R.string.map_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                // Current location pill
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianSurface)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = telemetry.districtName.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = ElectricCyan
                    )
                    Text(
                        text = String.format("X:%+.0fm  Z:%+.0fm  Y:%+.1fm", telemetry.playerPos.x, telemetry.playerPos.z, telemetry.playerPos.y),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // LEFT: Interactive Pannable / Pinch-Zoomable 600m x 600m Map Canvas
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0E1626))
                        .border(1.5.dp, BorderSubtle, RoundedCornerShape(14.dp))
                        .onSizeChanged { canvasSize = it }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                val newZoom = (zoom * gestureZoom).coerceIn(0.85f, 4.2f)
                                val pxPerM = basePxPerMeter().coerceAtLeast(0.1f)
                                camWorldX = (camWorldX - pan.x / pxPerM).coerceIn(-260f, 260f)
                                camWorldZ = (camWorldZ - pan.y / pxPerM).coerceAtLeast(-260f).coerceAtMost(260f)
                                zoom = newZoom
                            }
                        }
                        .pointerInput(worldData) {
                            detectTapGestures { tapOffset ->
                                val pxPerM = basePxPerMeter().coerceAtLeast(0.1f)
                                val cx = canvasSize.width * 0.5f
                                val cz = canvasSize.height * 0.5f
                                val wx = camWorldX + (tapOffset.x - cx) / pxPerM
                                val wz = camWorldZ + (tapOffset.y - cz) / pxPerM
                                // Snap to nearby landmark if tapped within 18m
                                val snapped = worldData.landmarks.minByOrNull { lm ->
                                    val dx = lm.position.x - wx
                                    val dz = lm.position.z - wz
                                    dx * dx + dz * dz
                                }?.takeIf { lm ->
                                    val dx = lm.position.x - wx
                                    val dz = lm.position.z - wz
                                    sqrt(dx * dx + dz * dz) < 18f
                                }
                                if (snapped != null) {
                                    onSetWaypoint(snapped.position.x, snapped.position.z, snapped.name)
                                } else {
                                    onSetWaypoint(wx, wz, "Custom Waypoint")
                                }
                            }
                        }
                        .testTag("world_map_canvas")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val pxPerM = (min(size.width, size.height) * 0.92f / worldSpan) * zoom
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f

                        fun toScreen(wx: Float, wz: Float): Offset =
                            Offset(cx + (wx - camWorldX) * pxPerM, cy + (wz - camWorldZ) * pxPerM)

                        // 1. District colored background zones
                        for (d in worldData.districts) {
                            val tl = toScreen(d.minX, d.minZ)
                            val w = (d.maxX - d.minX) * pxPerM
                            val h = (d.maxZ - d.minZ) * pxPerM
                            drawRect(
                                color = Color(d.id.mapColorHex).copy(alpha = 0.42f),
                                topLeft = tl,
                                size = Size(w, h)
                            )
                            drawRect(
                                color = Color.White.copy(alpha = 0.14f),
                                topLeft = tl,
                                size = Size(w, h),
                                style = Stroke(width = 1.5f)
                            )
                        }

                        // 2. Subtle 100m streaming sector grid lines
                        val gridColor = Color.White.copy(alpha = 0.08f)
                        for (g in -300..300 step 100) {
                            val gf = g.toFloat()
                            drawLine(gridColor, toScreen(gf, -300f), toScreen(gf, 300f), strokeWidth = 1f)
                            drawLine(gridColor, toScreen(-300f, gf), toScreen(300f, gf), strokeWidth = 1f)
                        }

                        // 3. World terrain/road/water/building footprints
                        for (rect in worldData.rects) {
                            val tl = toScreen(rect.minX, rect.minZ)
                            val w = ((rect.maxX - rect.minX) * pxPerM).coerceAtLeast(1.2f)
                            val h = ((rect.maxZ - rect.minZ) * pxPerM).coerceAtLeast(1.2f)
                            drawRect(
                                color = colorForMinimapCategory(rect.category),
                                topLeft = tl,
                                size = Size(w, h)
                            )
                        }

                        // 4. Outer 600m world perimeter frame
                        val b = worldData.worldHalfExtent
                        drawRect(
                            color = SolarAmber.copy(alpha = 0.75f),
                            topLeft = toScreen(-b, -b),
                            size = Size(b * 2f * pxPerM, b * 2f * pxPerM),
                            style = Stroke(width = 2.5f)
                        )

                        // 5. Landmark diamond markers
                        for (lm in worldData.landmarks) {
                            val p = toScreen(lm.position.x, lm.position.z)
                            val r = (6.5f * zoom.coerceIn(0.9f, 1.5f))
                            val accent = Color(lm.type.accentHex)
                            val diamond = Path().apply {
                                moveTo(p.x, p.y - r)
                                lineTo(p.x + r, p.y)
                                lineTo(p.x, p.y + r)
                                lineTo(p.x - r, p.y)
                                close()
                            }
                            drawPath(diamond, color = ObsidianBg)
                            drawPath(diamond, color = accent, style = Stroke(width = 2.4f))
                            drawCircle(color = accent, radius = r * 0.42f, center = p)
                        }

                        // 5b. Phase 3.2 Live Road Traffic Congestion Flow Overlay
                        if (showMapTrafficCongestion && trafficOverlay.segments.isNotEmpty()) {
                            for (seg in trafficOverlay.segments) {
                                val p0 = toScreen(seg.startX, seg.startZ)
                                val p1 = toScreen(seg.endX, seg.endZ)
                                val segColor = when (seg.level) {
                                    TrafficCongestionLevel.FREE_FLOW -> Color(0xFF22C55E).copy(alpha = 0.55f)
                                    TrafficCongestionLevel.MODERATE -> Color(0xFFF59E0B).copy(alpha = 0.82f)
                                    TrafficCongestionLevel.HEAVY -> Color(0xFFF97316).copy(alpha = 0.90f)
                                    TrafficCongestionLevel.BLOCKED -> Color(0xFFEF4444).copy(alpha = 0.96f)
                                }
                                drawLine(
                                    color = segColor,
                                    start = p0,
                                    end = p1,
                                    strokeWidth = (if (seg.isBlocked) 5.2f else 3.2f) * zoom.coerceIn(0.85f, 1.8f)
                                )
                            }
                        }

                        // 5c. Parked & world vehicles
                        for (vp in vehiclePositions) {
                            val p = toScreen(vp.x, vp.z)
                            drawCircle(color = ObsidianBg, radius = 4.0f, center = p)
                            drawCircle(color = Color(0xFFE2E8F0), radius = 2.4f, center = p)
                        }

                        // 5d. Live autonomous traffic vehicles & active incidents
                        if (showMapTrafficCongestion || showTrafficDiagnostics) {
                            for (tv in trafficOverlay.vehicles) {
                                val p = toScreen(tv.x, tv.z)
                                val blipColor = when (tv.state) {
                                    TrafficDriverState.HANDLE_COLLISION -> Color(0xFFEF4444)
                                    TrafficDriverState.STOP_FOR_RED_LIGHT,
                                    TrafficDriverState.STOP_FOR_PEDESTRIAN -> Color(0xFFF59E0B)
                                    TrafficDriverState.PARK_VEHICLE,
                                    TrafficDriverState.EXIT_PARKING -> Color(0xFFA855F7)
                                    else -> Color(0xFF38BDF8)
                                }
                                if (showTrafficDiagnostics && tv.targetX != null && tv.targetZ != null) {
                                    drawLine(
                                        color = blipColor.copy(alpha = 0.65f),
                                        start = p,
                                        end = toScreen(tv.targetX, tv.targetZ),
                                        strokeWidth = 1.6f
                                    )
                                }
                                drawCircle(color = ObsidianBg, radius = 4.6f, center = p)
                                drawCircle(color = blipColor, radius = 3.1f, center = p)
                            }

                            for (inc in trafficOverlay.incidentPositions) {
                                val ip = toScreen(inc.x, inc.z)
                                drawCircle(color = Color(0xFFEF4444).copy(alpha = 0.30f), radius = 12f, center = ip)
                                drawCircle(color = Color(0xFFEF4444), radius = 5f, center = ip)
                            }
                        }

                        // 5e. Developer-only signal & parking overlay
                        if (showTrafficDiagnostics) {
                            for (spot in trafficOverlay.parkingSpots) {
                                val sp = toScreen(spot.x, spot.z)
                                val spotCol = when {
                                    spot.occupied -> Color(0xFFEF4444)
                                    spot.reserved -> Color(0xFFF59E0B)
                                    else -> Color(0xFF22C55E)
                                }
                                drawRect(
                                    color = spotCol,
                                    topLeft = Offset(sp.x - 3f, sp.y - 3f),
                                    size = Size(6f, 6f)
                                )
                            }
                            for (sig in trafficOverlay.signals) {
                                val sp = toScreen(sig.x, sig.z)
                                val nsCol = when (sig.nsColor) {
                                    TrafficSignalColor.GREEN -> Color(0xFF22C55E)
                                    TrafficSignalColor.YELLOW -> Color(0xFFFACC15)
                                    TrafficSignalColor.RED -> Color(0xFFEF4444)
                                }
                                val ewCol = when (sig.ewColor) {
                                    TrafficSignalColor.GREEN -> Color(0xFF22C55E)
                                    TrafficSignalColor.YELLOW -> Color(0xFFFACC15)
                                    TrafficSignalColor.RED -> Color(0xFFEF4444)
                                }
                                drawCircle(color = ObsidianBg, radius = 6.5f, center = sp)
                                drawCircle(color = nsCol, radius = 4.5f, center = sp)
                                drawCircle(color = ewCol, radius = 6.2f, center = sp, style = Stroke(width = 1.6f))
                            }
                        }

                        // 6. Road-Graph GPS Navigation Route Polyline & Active Waypoint Beacon
                        val playerScreen = toScreen(telemetry.playerPos.x, telemetry.playerPos.z)
                        if (activeWaypoint != null) {
                            val wpScreen = toScreen(activeWaypoint.x, activeWaypoint.z)
                            val routePts = navigationRoute?.waypoints
                            if (routePts != null && routePts.size >= 2) {
                                val routePath = Path()
                                for (idx in routePts.indices) {
                                    val sp = toScreen(routePts[idx].x, routePts[idx].z)
                                    if (idx == 0) routePath.moveTo(sp.x, sp.y) else routePath.lineTo(sp.x, sp.y)
                                }
                                drawPath(routePath, color = ElectricCyan.copy(alpha = 0.30f), style = Stroke(width = 8f))
                                drawPath(routePath, color = ElectricCyan, style = Stroke(width = 3.8f))
                            } else {
                                drawLine(
                                    color = ElectricCyan.copy(alpha = 0.85f),
                                    start = playerScreen,
                                    end = wpScreen,
                                    strokeWidth = 3f,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                                )
                            }
                            drawCircle(color = ElectricCyan.copy(alpha = 0.24f), radius = 16f, center = wpScreen)
                            drawCircle(color = ElectricCyan, radius = 7f, center = wpScreen)
                            drawCircle(color = ObsidianBg, radius = 3f, center = wpScreen)
                        }

                        // 7. Player camera FOV cone & directional arrow
                        val coneLen = 30f
                        val leftA = telemetry.cameraYawDeg - 26f
                        val rightA = telemetry.cameraYawDeg + 26f
                        val cone = Path().apply {
                            moveTo(playerScreen.x, playerScreen.y)
                            lineTo(playerScreen.x + MathUtil.sinDeg(leftA) * coneLen, playerScreen.y + MathUtil.cosDeg(leftA) * coneLen)
                            lineTo(playerScreen.x + MathUtil.sinDeg(telemetry.cameraYawDeg) * coneLen * 1.05f, playerScreen.y + MathUtil.cosDeg(telemetry.cameraYawDeg) * coneLen * 1.05f)
                            lineTo(playerScreen.x + MathUtil.sinDeg(rightA) * coneLen, playerScreen.y + MathUtil.cosDeg(rightA) * coneLen)
                            close()
                        }
                        drawPath(cone, color = ElectricCyan.copy(alpha = 0.25f))

                        val pDirX = MathUtil.sinDeg(telemetry.playerYawDeg)
                        val pDirY = MathUtil.cosDeg(telemetry.playerYawDeg)
                        val pRightX = -pDirY
                        val pRightY = pDirX
                        val arrow = Path().apply {
                            moveTo(playerScreen.x + pDirX * 13f, playerScreen.y + pDirY * 13f)
                            lineTo(playerScreen.x - pDirX * 7f - pRightX * 8f, playerScreen.y - pDirY * 7f - pRightY * 8f)
                            lineTo(playerScreen.x - pDirX * 3f, playerScreen.y - pDirY * 3f)
                            lineTo(playerScreen.x - pDirX * 7f + pRightX * 8f, playerScreen.y - pDirY * 7f + pRightY * 8f)
                            close()
                        }
                        drawPath(arrow, color = SolarAmber)
                    }

                    // District name badges floating cleanly inside top-left legend
                    if (showMapTrafficCongestion) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ObsidianBg.copy(alpha = 0.84f))
                                .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("world_map_traffic_legend"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(text = "TRAFFIC", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                            TrafficLegendDot(color = Color(0xFF22C55E), label = "Free")
                            TrafficLegendDot(color = Color(0xFFF59E0B), label = "Mod")
                            TrafficLegendDot(color = Color(0xFFEF4444), label = "Heavy")
                        }
                    }

                    Text(
                        text = "N ↑",
                        style = MaterialTheme.typography.labelLarge,
                        color = SolarAmber,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(ObsidianBg.copy(alpha = 0.78f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )

                    // Zoom & Center-on-Player Map Controls (bottom-right of canvas)
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MapControlButton(
                            icon = Icons.Default.Add,
                            cd = stringResource(R.string.cd_zoom_in),
                            tag = "world_map_zoom_in",
                            onClick = { zoom = (zoom * 1.28f).coerceAtMost(4.2f) }
                        )
                        MapControlButton(
                            icon = Icons.Default.Remove,
                            cd = stringResource(R.string.cd_zoom_out),
                            tag = "world_map_zoom_out",
                            onClick = { zoom = (zoom / 1.28f).coerceAtLeast(0.85f) }
                        )
                        MapControlButton(
                            icon = Icons.Default.MyLocation,
                            cd = stringResource(R.string.cd_center_player),
                            tag = "world_map_center_player",
                            accent = SolarAmber,
                            onClick = {
                                camWorldX = telemetry.playerPos.x
                                camWorldZ = telemetry.playerPos.z
                                zoom = 1.6f
                            }
                        )
                    }
                }

                // RIGHT: Waypoint Status & Quick-Navigate Landmarks Sidebar
                Column(
                    modifier = Modifier
                        .width(248.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianSurface)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Active Waypoint Card
                    if (activeWaypoint != null) {
                        val dx = activeWaypoint.x - telemetry.playerPos.x
                        val dz = activeWaypoint.z - telemetry.playerPos.z
                        val distM = sqrt(dx * dx + dz * dz).toInt()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ElectricCyan.copy(alpha = 0.14f))
                                .border(1.dp, ElectricCyan.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                .padding(10.dp)
                                .testTag("world_map_waypoint_card"),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Place, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                                Text(
                                    text = activeWaypoint.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary,
                                    maxLines = 1
                                )
                            }
                            val roadDistM = navigationRoute?.totalDistanceMeters?.toInt() ?: distM
                            Text(
                                text = "Road Route: ${roadDistM}m · X:${activeWaypoint.x.toInt()} Z:${activeWaypoint.z.toInt()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan
                            )
                            navigationRoute?.let { route ->
                                Text(
                                    text = route.formatInstruction(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SolarAmber,
                                    maxLines = 2
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ObsidianBg)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .clickable(onClick = onClearWaypoint)
                                    .testTag("world_map_clear_waypoint"),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.map_clear_waypoint),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianBg.copy(alpha = 0.7f))
                                .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "Tap map or pick a landmark below to place a waypoint.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    Text(
                        text = "${stringResource(R.string.map_landmarks_title)} (${worldData.landmarks.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = SolarAmber
                    )

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(worldData.landmarks, key = { it.id }) { lm ->
                            LandmarkRow(
                                landmark = lm,
                                playerX = telemetry.playerPos.x,
                                playerZ = telemetry.playerPos.z,
                                onSelect = {
                                    onSetWaypoint(lm.position.x, lm.position.z, lm.name)
                                    camWorldX = lm.position.x
                                    camWorldZ = lm.position.z
                                    zoom = 1.65f
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LandmarkRow(
    landmark: WorldLandmark,
    playerX: Float,
    playerZ: Float,
    onSelect: () -> Unit
) {
    val dx = landmark.position.x - playerX
    val dz = landmark.position.z - playerZ
    val distM = sqrt(dx * dx + dz * dz).toInt()
    val accent = Color(landmark.type.accentHex)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianBg.copy(alpha = 0.8f))
            .border(1.dp, BorderSubtle.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .clickable(onClick = onSelect)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("landmark_${landmark.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Column {
                Text(
                    text = landmark.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    maxLines = 1
                )
                Text(
                    text = landmark.district.shortName,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
        Text(
            text = "${distM}m",
            style = MaterialTheme.typography.labelSmall,
            color = HealthEmerald
        )
    }
}

@Composable
private fun MapControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    cd: String,
    tag: String,
    accent: Color = TextPrimary,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(ObsidianBg.copy(alpha = 0.88f))
            .border(1.5.dp, BorderSubtle, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = cd }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = cd, tint = accent, modifier = Modifier.size(22.dp))
    }
}

internal fun colorForMinimapCategory(category: MinimapCategory): Color = when (category) {
    MinimapCategory.ROAD -> Color(0xFF2B3650)
    MinimapCategory.HIGHWAY -> Color(0xFF3E4C6E)
    MinimapCategory.DIRT_ROAD -> Color(0xFF6B563E)
    MinimapCategory.BRIDGE -> Color(0xFF64748B)
    MinimapCategory.PARK -> Color(0xFF1F5B3E)
    MinimapCategory.WATER -> Color(0xFF0E7FA8)
    MinimapCategory.SAND -> Color(0xFFB39B6D)
    MinimapCategory.PARKING -> Color(0xFF334155)
    MinimapCategory.BUILDING_COMMERCIAL -> Color(0xFF537096)
    MinimapCategory.BUILDING_RESIDENTIAL -> Color(0xFF8C5A4C)
    MinimapCategory.BUILDING_SHOP -> Color(0xFF7B6B4F)
    MinimapCategory.BUILDING_INDUSTRIAL -> Color(0xFF6B6E75)
    MinimapCategory.BUILDING_CIVIC -> Color(0xFF9AA3B5)
}

@Composable
private fun TrafficLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
    }
}
