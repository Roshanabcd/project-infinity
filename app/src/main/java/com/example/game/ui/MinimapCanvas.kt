package com.example.game.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcDebugEntry
import com.example.game.npc.NpcLodLevel
import com.example.game.traffic.TrafficCongestionLevel
import com.example.game.traffic.TrafficDriverState
import com.example.game.traffic.TrafficLodLevel
import com.example.game.traffic.TrafficMapOverlayData
import com.example.game.traffic.TrafficSignalColor
import com.example.game.world.MinimapWorldData
import com.example.game.world.NavigationRoute
import com.example.game.world.Waypoint
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SolarAmber
import kotlin.math.sqrt

/**
 * Upgraded Phase 2.3 Live 2D Open-World Radar Minimap:
 * - Covers the full 600m x 600m world with adjustable zoom radius (90m / 150m / 230m)
 * - Renders district tints, highways, roads, bridges, dirt trails, beach, ocean, buildings, landmarks & vehicles
 * - Draws live Dijkstra road-following GPS route polyline and active waypoint beacon
 * - Tapping opens the full-screen interactive World Map
 */
@Composable
fun MinimapCanvas(
    worldData: MinimapWorldData,
    playerPos: Vec3,
    playerYawDeg: Float,
    cameraYawDeg: Float,
    modifier: Modifier = Modifier,
    diameter: Dp = 112.dp,
    worldRadiusVisible: Float = 90f,
    activeWaypoint: Waypoint? = null,
    navigationRoute: NavigationRoute? = null,
    vehiclePositions: List<Vec3> = emptyList(),
    npcDebugEntries: List<NpcDebugEntry> = emptyList(),
    trafficOverlay: TrafficMapOverlayData = TrafficMapOverlayData(),
    showTrafficCongestion: Boolean = true,
    showTrafficDiagnostics: Boolean = false,
    onTapOpenMap: (() -> Unit)? = null
) {
    val cd = stringResource(R.string.cd_minimap)

    Box(
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .background(ObsidianBg.copy(alpha = 0.88f))
            .border(2.dp, BorderSubtle, CircleShape)
            .then(if (onTapOpenMap != null) Modifier.clickable(onClick = onTapOpenMap) else Modifier)
            .semantics { contentDescription = cd }
            .testTag("hud_minimap")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension * 0.5f
            val center = Offset(radius, radius)
            val scale = radius / worldRadiusVisible.coerceAtLeast(40f)

            val clipCircle = Path().apply {
                addOval(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
            }

            clipPath(clipCircle) {
                drawRect(Color(0xFF101829))

                // District backdrop shading
                for (d in worldData.districts) {
                    val left = center.x + (d.minX - playerPos.x) * scale
                    val top = center.y + (d.minZ - playerPos.z) * scale
                    val w = (d.maxX - d.minX) * scale
                    val h = (d.maxZ - d.minZ) * scale
                    if (left + w < 0f || top + h < 0f || left > size.width || top > size.height) continue
                    drawRect(
                        color = Color(d.id.mapColorHex).copy(alpha = 0.35f),
                        topLeft = Offset(left, top),
                        size = Size(w, h)
                    )
                }

                // World geometry footprints (culled to radar bounds)
                for (rect in worldData.rects) {
                    val left = center.x + (rect.minX - playerPos.x) * scale
                    val top = center.y + (rect.minZ - playerPos.z) * scale
                    val w = (rect.maxX - rect.minX) * scale
                    val h = (rect.maxZ - rect.minZ) * scale
                    if (left + w < -2f || top + h < -2f || left > size.width + 2f || top > size.height + 2f) continue

                    drawRect(
                        color = colorForMinimapCategory(rect.category),
                        topLeft = Offset(left, top),
                        size = Size(w.coerceAtLeast(1f), h.coerceAtLeast(1f))
                    )
                }

                // Landmark dots inside visible radar ring
                for (lm in worldData.landmarks) {
                    val lx = center.x + (lm.position.x - playerPos.x) * scale
                    val ly = center.y + (lm.position.z - playerPos.z) * scale
                    if (lx < 0f || lx > size.width || ly < 0f || ly > size.height) continue
                    drawCircle(color = ObsidianBg, radius = 4.2f, center = Offset(lx, ly))
                    drawCircle(color = Color(lm.type.accentHex), radius = 2.8f, center = Offset(lx, ly))
                }

                // Phase 3.2 Live road congestion overlay on minimap (amber moderate, coral heavy, red blocked)
                if (showTrafficCongestion && trafficOverlay.segments.isNotEmpty()) {
                    for (seg in trafficOverlay.segments) {
                        if (seg.level == TrafficCongestionLevel.FREE_FLOW && !showTrafficDiagnostics) continue
                        val sx = center.x + (seg.startX - playerPos.x) * scale
                        val sy = center.y + (seg.startZ - playerPos.z) * scale
                        val ex = center.x + (seg.endX - playerPos.x) * scale
                        val ey = center.y + (seg.endZ - playerPos.z) * scale
                        val segColor = when (seg.level) {
                            TrafficCongestionLevel.FREE_FLOW -> Color(0xFF22C55E).copy(alpha = 0.42f)
                            TrafficCongestionLevel.MODERATE -> Color(0xFFF59E0B).copy(alpha = 0.72f)
                            TrafficCongestionLevel.HEAVY -> Color(0xFFF97316).copy(alpha = 0.85f)
                            TrafficCongestionLevel.BLOCKED -> Color(0xFFEF4444).copy(alpha = 0.95f)
                        }
                        drawLine(
                            color = segColor,
                            start = Offset(sx, sy),
                            end = Offset(ex, ey),
                            strokeWidth = if (seg.isBlocked) 3.4f else 2.2f
                        )
                    }
                }

                // Parked & active vehicle blips inside radar range
                for (vp in vehiclePositions) {
                    val vx = center.x + (vp.x - playerPos.x) * scale
                    val vy = center.y + (vp.z - playerPos.z) * scale
                    if (vx < 0f || vx > size.width || vy < 0f || vy > size.height) continue
                    drawCircle(color = Color(0xFFE2E8F0).copy(alpha = 0.78f), radius = 2.1f, center = Offset(vx, vy))
                }

                // Phase 3.2 Autonomous moving traffic blips & incident cues
                if (showTrafficCongestion || showTrafficDiagnostics) {
                    for (tv in trafficOverlay.vehicles) {
                        val tx = center.x + (tv.x - playerPos.x) * scale
                        val ty = center.y + (tv.z - playerPos.z) * scale
                        if (tx < -4f || tx > size.width + 4f || ty < -4f || ty > size.height + 4f) continue
                        val blipColor = when {
                            tv.state == TrafficDriverState.HANDLE_COLLISION -> Color(0xFFEF4444)
                            tv.state == TrafficDriverState.STOP_FOR_RED_LIGHT ||
                                tv.state == TrafficDriverState.STOP_FOR_PEDESTRIAN -> Color(0xFFF59E0B)
                            showTrafficDiagnostics && tv.lod == TrafficLodLevel.NEAR -> ElectricCyan
                            showTrafficDiagnostics && tv.lod == TrafficLodLevel.MEDIUM -> SolarAmber
                            else -> Color(0xFF38BDF8)
                        }
                        if (showTrafficDiagnostics && tv.targetX != null && tv.targetZ != null) {
                            val destX = center.x + (tv.targetX - playerPos.x) * scale
                            val destY = center.y + (tv.targetZ - playerPos.z) * scale
                            drawLine(
                                color = blipColor.copy(alpha = 0.55f),
                                start = Offset(tx, ty),
                                end = Offset(destX, destY),
                                strokeWidth = 1.1f
                            )
                        }
                        drawCircle(color = ObsidianBg, radius = 3.2f, center = Offset(tx, ty))
                        drawCircle(color = blipColor, radius = 2.2f, center = Offset(tx, ty))
                    }

                    for (inc in trafficOverlay.incidentPositions) {
                        val ix = center.x + (inc.x - playerPos.x) * scale
                        val iy = center.y + (inc.z - playerPos.z) * scale
                        if (ix < -4f || ix > size.width + 4f || iy < -4f || iy > size.height + 4f) continue
                        drawCircle(color = Color(0xFFEF4444).copy(alpha = 0.35f), radius = 6.5f, center = Offset(ix, iy))
                        drawCircle(color = Color(0xFFEF4444), radius = 3.0f, center = Offset(ix, iy))
                    }
                }

                // Developer-only intersection signal indicators on minimap
                if (showTrafficDiagnostics) {
                    for (sig in trafficOverlay.signals) {
                        val sx = center.x + (sig.x - playerPos.x) * scale
                        val sy = center.y + (sig.z - playerPos.z) * scale
                        if (sx < -4f || sx > size.width + 4f || sy < -4f || sy > size.height + 4f) continue
                        val nsCol = when (sig.nsColor) {
                            TrafficSignalColor.GREEN -> Color(0xFF22C55E)
                            TrafficSignalColor.YELLOW -> Color(0xFFFACC15)
                            TrafficSignalColor.RED -> Color(0xFFEF4444)
                        }
                        drawCircle(color = ObsidianBg, radius = 3.5f, center = Offset(sx, sy))
                        drawCircle(color = nsCol, radius = 2.4f, center = Offset(sx, sy))
                    }
                }

                // Developer-only NPC Diagnostics radar blips & path vectors (disabled in normal play)
                for (n in npcDebugEntries) {
                    val nx = center.x + (n.x - playerPos.x) * scale
                    val ny = center.y + (n.z - playerPos.z) * scale
                    if (nx < -4f || nx > size.width + 4f || ny < -4f || ny > size.height + 4f) continue
                    val dotColor = when {
                        n.state == NpcBehaviorState.FLEE_DANGER || n.state == NpcBehaviorState.RECOVER_IMPACT -> Color(0xFFEF4444)
                        n.state == NpcBehaviorState.CROSS_ROAD || n.state == NpcBehaviorState.WAIT -> Color(0xFF22C55E)
                        n.lod == NpcLodLevel.NEAR_HIGH -> ElectricCyan
                        n.lod == NpcLodLevel.MID_MEDIUM -> SolarAmber
                        else -> Color(0xFF94A3B8)
                    }
                    val tx = n.targetX
                    val tz = n.targetZ
                    if (tx != null && tz != null) {
                        val destX = center.x + (tx - playerPos.x) * scale
                        val destY = center.y + (tz - playerPos.z) * scale
                        drawLine(
                            color = dotColor.copy(alpha = 0.50f),
                            start = Offset(nx, ny),
                            end = Offset(destX, destY),
                            strokeWidth = 1.2f
                        )
                    }
                    drawCircle(color = dotColor, radius = 2.6f, center = Offset(nx, ny))
                }

                // Road-following GPS navigation route polyline
                val pts = navigationRoute?.waypoints
                if (pts != null && pts.size >= 2) {
                    val routePath = Path()
                    for (idx in pts.indices) {
                        val px = center.x + (pts[idx].x - playerPos.x) * scale
                        val py = center.y + (pts[idx].z - playerPos.z) * scale
                        if (idx == 0) routePath.moveTo(px, py) else routePath.lineTo(px, py)
                    }
                    drawPath(routePath, color = ElectricCyan, style = Stroke(width = 3.2f))
                }

                // World perimeter outline
                val b = worldData.worldHalfExtent
                drawRect(
                    color = SolarAmber.copy(alpha = 0.55f),
                    topLeft = Offset(center.x + (-b - playerPos.x) * scale, center.y + (-b - playerPos.z) * scale),
                    size = Size(b * 2f * scale, b * 2f * scale),
                    style = Stroke(width = 2.5f)
                )

                // Active Waypoint indicator (in-radar beacon or clamped rim pointer)
                if (activeWaypoint != null) {
                    val dx = (activeWaypoint.x - playerPos.x) * scale
                    val dy = (activeWaypoint.z - playerPos.z) * scale
                    val distPx = sqrt(dx * dx + dy * dy)
                    val maxEdge = radius - 7f
                    val wpOffset = if (distPx > maxEdge && distPx > 1e-3f) {
                        Offset(center.x + dx / distPx * maxEdge, center.y + dy / distPx * maxEdge)
                    } else {
                        Offset(center.x + dx, center.y + dy)
                    }
                    drawCircle(color = ElectricCyan.copy(alpha = 0.32f), radius = 8.5f, center = wpOffset)
                    drawCircle(color = ElectricCyan, radius = 4.5f, center = wpOffset)
                    drawCircle(color = ObsidianBg, radius = 1.8f, center = wpOffset)
                }

                // Camera field-of-view cone
                val camDirX = MathUtil.sinDeg(cameraYawDeg)
                val camDirY = MathUtil.cosDeg(cameraYawDeg)
                val coneLen = radius * 0.58f
                val leftAngle = cameraYawDeg - 26f
                val rightAngle = cameraYawDeg + 26f
                val conePath = Path().apply {
                    moveTo(center.x, center.y)
                    lineTo(center.x + MathUtil.sinDeg(leftAngle) * coneLen, center.y + MathUtil.cosDeg(leftAngle) * coneLen)
                    lineTo(center.x + camDirX * coneLen * 1.06f, center.y + camDirY * coneLen * 1.06f)
                    lineTo(center.x + MathUtil.sinDeg(rightAngle) * coneLen, center.y + MathUtil.cosDeg(rightAngle) * coneLen)
                    close()
                }
                drawPath(conePath, color = ElectricCyan.copy(alpha = 0.22f))

                // Player directional arrow
                val pDirX = MathUtil.sinDeg(playerYawDeg)
                val pDirY = MathUtil.cosDeg(playerYawDeg)
                val pRightX = -pDirY
                val pRightY = pDirX
                val arrowTip = Offset(center.x + pDirX * 11f, center.y + pDirY * 11f)
                val arrowLeft = Offset(center.x - pDirX * 6f - pRightX * 6.5f, center.y - pDirY * 6f - pRightY * 6.5f)
                val arrowRight = Offset(center.x - pDirX * 6f + pRightX * 6.5f, center.y - pDirY * 6f + pRightY * 6.5f)
                val playerPath = Path().apply {
                    moveTo(arrowTip.x, arrowTip.y)
                    lineTo(arrowLeft.x, arrowLeft.y)
                    lineTo(center.x - pDirX * 2.5f, center.y - pDirY * 2.5f)
                    lineTo(arrowRight.x, arrowRight.y)
                    close()
                }
                drawPath(playerPath, color = SolarAmber)
            }
        }

        Text(
            text = "N",
            style = MaterialTheme.typography.labelSmall,
            color = SolarAmber,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 3.dp)
        )
    }
}
