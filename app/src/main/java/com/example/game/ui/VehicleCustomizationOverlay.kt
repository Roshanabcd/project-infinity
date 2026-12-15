package com.example.game.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehiclePaintColor
import com.example.game.vehicle.VehicleWheelFinish
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Live 3D Dealership & Garage Vehicle Customization Overlay (Phase 2.3):
 * Leaves the left ~58% of the viewport completely open so the orbiting live 3D camera showcases
 * paint color, wheel rim finish, headlight glow, and repair updates instantaneously.
 */
@Composable
fun VehicleCustomizationOverlay(
    vehicle: VehicleInstance,
    onSelectPaint: (VehiclePaintColor) -> Unit,
    onSelectWheelFinish: (VehicleWheelFinish) -> Unit,
    onToggleHeadlights: (Boolean) -> Unit,
    onRepairAndReset: () -> Unit,
    onDone: () -> Unit,
    onRepairOnly: () -> Unit = {}
) {
    BackHandler(onBack = onDone)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(14.dp)
            .testTag("vehicle_customize_overlay")
    ) {
        // Left-side showcase badge
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(12.dp))
                .background(ObsidianBg.copy(alpha = 0.82f))
                .border(1.dp, SolarAmber.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = "APEX AUTO GARAGE",
                style = MaterialTheme.typography.labelSmall,
                color = ElectricCyan
            )
            Text(
                text = vehicle.category.displayName.uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = SolarAmber
            )
            Text(
                text = "${vehicle.engineStatusLabel} · Health ${vehicle.health.toInt()}% · Top ${vehicle.category.maxSpeedKmh.toInt()} km/h",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }

        // Right-side compact customization drawer
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(310.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .background(ObsidianSurface.copy(alpha = 0.94f))
                .border(1.5.dp, BorderSubtle, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, tint = SolarAmber, modifier = Modifier.size(20.dp))
                    Text(
                        text = stringResource(R.string.garage_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(HealthEmerald.copy(alpha = 0.24f))
                        .border(1.dp, HealthEmerald, RoundedCornerShape(8.dp))
                        .clickable(onClick = onDone)
                        .padding(horizontal = 14.dp)
                        .testTag("vehicle_customize_done"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "DONE", style = MaterialTheme.typography.labelLarge, color = HealthEmerald)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Metallic Paint Swatches (2 rows of 5)
                Text(
                    text = "BODY PAINT · ${vehicle.appearance.paintColor.displayName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
                val paints = VehiclePaintColor.entries
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    paints.chunked(5).forEach { rowPaints ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowPaints.forEach { paint ->
                                val selected = vehicle.appearance.paintColor == paint
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color(paint.swatchHex))
                                        .border(
                                            width = if (selected) 3.dp else 1.5.dp,
                                            color = if (selected) SolarAmber else BorderSubtle,
                                            shape = CircleShape
                                        )
                                        .clickable { onSelectPaint(paint) }
                                        .testTag("vehicle_paint_${paint.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Wheel Rim Finishes
                Text(
                    text = "WHEEL RIM FINISH",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    VehicleWheelFinish.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { finish ->
                                val selected = vehicle.appearance.wheelFinish == finish
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) ElectricCyan.copy(alpha = 0.22f) else ObsidianBg)
                                        .border(1.dp, if (selected) ElectricCyan else BorderSubtle, RoundedCornerShape(10.dp))
                                        .clickable { onSelectWheelFinish(finish) }
                                        .testTag("vehicle_rim_${finish.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = finish.displayName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) ElectricCyan else TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Headlights Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBg)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Headlights", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Switch(
                        checked = vehicle.appearance.headlightsEnabled,
                        onCheckedChange = onToggleHeadlights,
                        colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = SolarAmber),
                        modifier = Modifier.testTag("vehicle_customize_headlights")
                    )
                }

                // 4. Repair Vehicle (100%) — preserves custom paint & rims (Phase 3.3.4-R5)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(HealthEmerald.copy(alpha = 0.16f))
                        .border(1.dp, HealthEmerald.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onRepairOnly)
                        .padding(horizontal = 12.dp)
                        .testTag("vehicle_customize_repair"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, tint = HealthEmerald, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.garage_repair_only),
                        style = MaterialTheme.typography.labelLarge,
                        color = HealthEmerald
                    )
                }

                // 5. Repair & Reset to Stock
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBg)
                        .border(1.dp, SolarAmber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onRepairAndReset)
                        .padding(horizontal = 12.dp)
                        .testTag("vehicle_customize_reset"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, tint = SolarAmber, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.garage_repair_reset),
                        style = MaterialTheme.typography.labelLarge,
                        color = SolarAmber
                    )
                }
            }
        }
    }
}
