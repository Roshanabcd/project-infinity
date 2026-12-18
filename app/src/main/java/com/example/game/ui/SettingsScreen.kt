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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.core.CrashDiagnosticsSnapshot
import com.example.game.npc.NpcConversationMode
import com.example.game.settings.CameraShoulderOffset
import com.example.game.settings.FrameRateLimit
import com.example.game.settings.GameSettings
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.QualityTier
import com.example.game.vehicle.DrivingControlPreset
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    settings: GameSettings,
    onUpdateSettings: ((GameSettings) -> GameSettings) -> Unit,
    onResetDefaults: () -> Unit,
    onBack: () -> Unit,
    deviceTierLabel: String? = null,
    onApplyRecommendedPreset: (() -> Unit)? = null,
    crashDiagnostics: CrashDiagnosticsSnapshot = CrashDiagnosticsSnapshot(),
    onClearCrashDiagnostics: (() -> Unit)? = null
) {
    BackHandler(onBack = onBack)
    val gfx = settings.effectiveGraphics

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.96f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .testTag("settings_screen")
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
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianSurface)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                            .clickable(onClick = onBack)
                            .testTag("settings_back_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = TextPrimary
                        )
                    }
                    Column {
                        Text(
                            text = "SETTINGS",
                            style = MaterialTheme.typography.headlineMedium,
                            color = SolarAmber
                        )
                        Text(
                            text = "All graphics, controls & audio changes apply live and save locally",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianSurface)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .clickable(onClick = onResetDefaults)
                        .padding(horizontal = 14.dp)
                        .testTag("settings_reset_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(text = "Reset Defaults", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Two-column landscape layout: Graphics & Custom Tuning on Left, Controls & Audio on Right
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // LEFT COLUMN: Graphics Presets, Frame Rate, Adaptive Performance, and 13 Granular Knobs
                Column(
                    modifier = Modifier
                        .weight(1.15f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianSurface)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = "GRAPHICS PRESET", style = MaterialTheme.typography.titleMedium, color = ElectricCyan)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GraphicsQuality.entries.forEach { preset ->
                            val selected = settings.graphicsQuality == preset
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) SolarAmber.copy(alpha = 0.24f) else ObsidianBg)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) SolarAmber else BorderSubtle,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        onUpdateSettings { it.withGraphicsPreset(preset) }
                                    }
                                    .testTag("graphics_preset_${preset.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) SolarAmber else TextPrimary
                                )
                            }
                        }
                    }

                    Text(
                        text = if (settings.graphicsQuality == GraphicsQuality.CUSTOM) {
                            "Custom · ${(gfx.renderResolutionScale * 100).toInt()}% Res · ${gfx.drawDistance.toInt()}m Draw · ${gfx.shadowQuality.displayName} Shadows · ${gfx.textureQuality.displayName} Tex"
                        } else {
                            settings.graphicsQuality.summary
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.testTag("graphics_preset_summary")
                    )

                    if (deviceTierLabel != null && onApplyRecommendedPreset != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ElectricCyan.copy(alpha = 0.14f))
                                .border(1.dp, ElectricCyan.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                .clickable(onClick = onApplyRecommendedPreset)
                                .padding(horizontal = 12.dp)
                                .testTag("settings_apply_recommended_preset"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Apply Recommended · $deviceTierLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricCyan
                            )
                            Text(
                                text = "AUTO",
                                style = MaterialTheme.typography.labelSmall,
                                color = SolarAmber
                            )
                        }
                    }

                    Text(text = "FRAME-RATE LIMIT", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FrameRateLimit.entries.forEach { cap ->
                            val selected = settings.frameRateLimit == cap
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) ElectricCyan.copy(alpha = 0.22f) else ObsidianBg)
                                    .border(1.dp, if (selected) ElectricCyan else BorderSubtle, RoundedCornerShape(8.dp))
                                    .clickable {
                                        onUpdateSettings { it.copy(frameRateLimit = cap) }
                                    }
                                    .testTag("fps_limit_${cap.fps}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = cap.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) ElectricCyan else TextPrimary
                                )
                            }
                        }
                    }

                    SettingToggleRow(
                        label = stringResource(R.string.settings_adaptive_res),
                        subtitle = "Dynamically trims scale & LOD on frame drops without altering saved settings",
                        checked = settings.adaptivePerformanceMode,
                        accentCyan = true,
                        tag = "toggle_adaptive_resolution",
                        onCheckedChange = { v -> onUpdateSettings { it.copy(adaptiveResolution = v) } }
                    )

                    SettingToggleRow(
                        label = stringResource(R.string.settings_perf_overlay),
                        subtitle = "Shows real-time FPS, frame time, draw calls, triangles & GPU budget",
                        checked = settings.showPerformanceOverlay,
                        accentCyan = false,
                        tag = "toggle_perf_overlay",
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showPerformanceOverlay = v) } }
                    )

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "ADVANCED GRAPHICS TUNING (AUTO-CUSTOM)",
                        style = MaterialTheme.typography.titleSmall,
                        color = ElectricCyan
                    )

                    QualityTierSelectorRow(
                        label = "Texture Quality",
                        selected = gfx.textureQuality,
                        tagPrefix = "gfx_texture",
                        onSelect = { tier -> onUpdateSettings { it.withCustomGraphics { copy(textureQuality = tier) } } }
                    )

                    SettingSliderRow(
                        label = "Render Resolution Scale",
                        valueLabel = "${(gfx.renderResolutionScale * 100).toInt()}%",
                        value = gfx.renderResolutionScale.coerceIn(0.55f, 1.0f),
                        range = 0.55f..1.0f,
                        tag = "slider_render_resolution",
                        onValueChange = { v ->
                            onUpdateSettings { it.withCustomGraphics { copy(renderResolutionScale = v) } }
                        }
                    )

                    QualityTierSelectorRow(
                        label = "Shadow Quality",
                        selected = gfx.shadowQuality,
                        tagPrefix = "gfx_shadow",
                        onSelect = { tier -> onUpdateSettings { it.withCustomGraphics { copy(shadowQuality = tier) } } }
                    )

                    QualityTierSelectorRow(
                        label = "Reflection Quality",
                        selected = gfx.reflectionQuality,
                        tagPrefix = "gfx_reflection",
                        onSelect = { tier -> onUpdateSettings { it.withCustomGraphics { copy(reflectionQuality = tier) } } }
                    )

                    QualityTierSelectorRow(
                        label = "Vegetation Density",
                        selected = gfx.vegetationDensity,
                        tagPrefix = "gfx_vegetation",
                        onSelect = { tier -> onUpdateSettings { it.withCustomGraphics { copy(vegetationDensity = tier) } } }
                    )

                    SettingSliderRow(
                        label = "Draw Distance",
                        valueLabel = "${gfx.drawDistance.toInt()} m",
                        value = gfx.drawDistance.coerceIn(110f, 300f),
                        range = 110f..300f,
                        tag = "slider_draw_distance",
                        onValueChange = { v ->
                            onUpdateSettings { it.withCustomGraphics { copy(drawDistance = v) } }
                        }
                    )

                    QualityTierSelectorRow(
                        label = "Character Detail",
                        selected = gfx.characterDetail,
                        tagPrefix = "gfx_character",
                        onSelect = { tier -> onUpdateSettings { it.withCustomGraphics { copy(characterDetail = tier) } } }
                    )

                    QualityTierSelectorRow(
                        label = "Vehicle Detail",
                        selected = gfx.vehicleDetail,
                        tagPrefix = "gfx_vehicle",
                        onSelect = { tier -> onUpdateSettings { it.withCustomGraphics { copy(vehicleDetail = tier) } } }
                    )

                    QualityTierSelectorRow(
                        label = "Water Quality",
                        selected = gfx.waterQuality,
                        tagPrefix = "gfx_water",
                        onSelect = { tier -> onUpdateSettings { it.withCustomGraphics { copy(waterQuality = tier) } } }
                    )

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 2.dp))
                    Text(text = "POST-PROCESSING EFFECTS", style = MaterialTheme.typography.titleSmall, color = ElectricCyan)

                    SettingToggleRow(
                        label = "Anti-Aliasing (FXAA)",
                        subtitle = "Smooths jagged geometry edges across skyline and vehicles",
                        checked = gfx.antiAliasingFxaa,
                        accentCyan = true,
                        tag = "toggle_fxaa",
                        onCheckedChange = { v -> onUpdateSettings { it.withCustomGraphics { copy(antiAliasingFxaa = v) } } }
                    )

                    SettingToggleRow(
                        label = "Bloom & Headlight Glow",
                        subtitle = "Soft sun highlight and emissive headlight / brake-light halo",
                        checked = gfx.bloomEnabled,
                        accentCyan = false,
                        tag = "toggle_bloom",
                        onCheckedChange = { v -> onUpdateSettings { it.withCustomGraphics { copy(bloomEnabled = v) } } }
                    )

                    SettingToggleRow(
                        label = "Ambient Occlusion",
                        subtitle = "Subtle crevice & ground contact darkening for extra depth",
                        checked = gfx.ambientOcclusionEnabled,
                        accentCyan = true,
                        tag = "toggle_ao",
                        onCheckedChange = { v -> onUpdateSettings { it.withCustomGraphics { copy(ambientOcclusionEnabled = v) } } }
                    )

                    SettingToggleRow(
                        label = "Motion Blur",
                        subtitle = "Subtle directional blur during fast driving (off by default)",
                        checked = gfx.motionBlurEnabled,
                        accentCyan = false,
                        tag = "toggle_motion_blur",
                        onCheckedChange = { v -> onUpdateSettings { it.withCustomGraphics { copy(motionBlurEnabled = v) } } }
                    )
                }

                // RIGHT COLUMN: Camera, Controls, Driving & Audio
                Column(
                    modifier = Modifier
                        .weight(0.95f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianSurface)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = "CAMERA & CONTROLS", style = MaterialTheme.typography.titleMedium, color = ElectricCyan)

                    SettingSliderRow(
                        label = "Camera Distance",
                        valueLabel = String.format("%.1fm", settings.cameraDistance),
                        value = settings.cameraDistance.coerceIn(2.8f, 8.2f),
                        range = 2.8f..8.2f,
                        tag = "slider_camera_distance",
                        onValueChange = { v -> onUpdateSettings { it.copy(cameraDistance = v) } }
                    )

                    Text(
                        text = stringResource(R.string.settings_shoulder_offset),
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CameraShoulderOffset.entries.forEach { offset ->
                            val selected = settings.cameraShoulderOffset == offset
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) SolarAmber.copy(alpha = 0.22f) else ObsidianBg)
                                    .border(1.dp, if (selected) SolarAmber else BorderSubtle, RoundedCornerShape(8.dp))
                                    .clickable {
                                        onUpdateSettings { it.copy(cameraShoulderOffset = offset) }
                                    }
                                    .testTag("camera_shoulder_${offset.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = offset.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) SolarAmber else TextPrimary
                                )
                            }
                        }
                    }

                    SettingSliderRow(
                        label = "Camera Sensitivity",
                        valueLabel = "${(settings.cameraSensitivity * 100).toInt()}%",
                        value = settings.cameraSensitivity,
                        range = 0.3f..2.5f,
                        tag = "slider_camera_sensitivity",
                        onValueChange = { v -> onUpdateSettings { it.copy(cameraSensitivity = v) } }
                    )

                    SettingSliderRow(
                        label = "Control Sensitivity",
                        valueLabel = "${(settings.controlSensitivity * 100).toInt()}%",
                        value = settings.controlSensitivity,
                        range = 0.5f..2.0f,
                        tag = "slider_control_sensitivity",
                        onValueChange = { v -> onUpdateSettings { it.copy(controlSensitivity = v) } }
                    )

                    SettingToggleRow(
                        label = "Invert Camera Vertical Axis",
                        subtitle = null,
                        checked = settings.invertCameraY,
                        accentCyan = false,
                        tag = "toggle_invert_y",
                        onCheckedChange = { inv -> onUpdateSettings { it.copy(invertCameraY = inv) } }
                    )

                    SettingToggleRow(
                        label = stringResource(R.string.settings_camera_autocenter),
                        subtitle = null,
                        checked = settings.cameraAutoCenter,
                        accentCyan = true,
                        tag = "toggle_camera_autocenter",
                        onCheckedChange = { auto -> onUpdateSettings { it.copy(cameraAutoCenter = auto) } }
                    )

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 4.dp))
                    Text(text = "DRIVING CONTROLS", style = MaterialTheme.typography.titleMedium, color = ElectricCyan)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DrivingControlPreset.entries.forEach { preset ->
                            val selected = settings.drivingControlPreset == preset
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) SolarAmber.copy(alpha = 0.24f) else ObsidianBg)
                                    .border(1.dp, if (selected) SolarAmber else BorderSubtle, RoundedCornerShape(8.dp))
                                    .clickable {
                                        onUpdateSettings { it.copy(drivingControlPreset = preset) }
                                    }
                                    .testTag("driving_preset_${preset.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = preset.shortLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) SolarAmber else TextPrimary
                                )
                            }
                        }
                    }

                    SettingSliderRow(
                        label = "Steering Sensitivity",
                        valueLabel = "${(settings.drivingSteerSensitivity * 100).toInt()}%",
                        value = settings.drivingSteerSensitivity,
                        range = 0.5f..1.8f,
                        tag = "slider_steering_sensitivity",
                        onValueChange = { v -> onUpdateSettings { it.copy(drivingSteerSensitivity = v) } }
                    )

                    SettingToggleRow(
                        label = "Manual Gear Shifting",
                        subtitle = null,
                        checked = settings.manualTransmission,
                        accentCyan = false,
                        tag = "toggle_manual_transmission",
                        onCheckedChange = { manual -> onUpdateSettings { it.copy(manualTransmission = manual) } }
                    )

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 4.dp))
                    Text(text = "LIVING CITY & NPC POPULATION", style = MaterialTheme.typography.titleMedium, color = ElectricCyan)

                    QualityTierSelectorRow(
                        label = "Population Density (Low 10 · Med 20 · High 35 · Ultra 50)",
                        selected = settings.npcPopulationDensity,
                        tagPrefix = "npc_density",
                        onSelect = { tier -> onUpdateSettings { it.copy(npcPopulationDensity = tier) } }
                    )

                    QualityTierSelectorRow(
                        label = "NPC Detail Level",
                        selected = settings.npcDetailLevel,
                        tagPrefix = "npc_detail",
                        onSelect = { tier -> onUpdateSettings { it.copy(npcDetailLevel = tier) } }
                    )

                    QualityTierSelectorRow(
                        label = "Crowd Animation Quality",
                        selected = settings.crowdAnimationQuality,
                        tagPrefix = "npc_anim",
                        onSelect = { tier -> onUpdateSettings { it.copy(crowdAnimationQuality = tier) } }
                    )

                    QualityTierSelectorRow(
                        label = "NPC Shadow Quality",
                        selected = settings.npcShadowQuality,
                        tagPrefix = "npc_shadow",
                        onSelect = { tier -> onUpdateSettings { it.copy(npcShadowQuality = tier) } }
                    )

                    Text(
                        text = stringResource(R.string.settings_npc_conversation_mode),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NpcConversationMode.entries.forEach { mode ->
                            val selected = settings.npcConversationMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) ElectricCyan.copy(alpha = 0.22f) else ObsidianBg)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) ElectricCyan else BorderSubtle,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        onUpdateSettings { it.copy(npcConversationMode = mode) }
                                    }
                                    .testTag("settings_npc_mode_${mode.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.displayLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) ElectricCyan else TextPrimary
                                )
                            }
                        }
                    }

                    SettingToggleRow(
                        label = stringResource(R.string.settings_npc_audio),
                        subtitle = "Soft distance-attenuated pedestrian footsteps, greetings & gentle crowd ambience",
                        checked = settings.ambientPedestrianAudio,
                        accentCyan = true,
                        tag = "toggle_npc_audio",
                        onCheckedChange = { v -> onUpdateSettings { it.copy(ambientPedestrianAudio = v) } }
                    )

                    SettingToggleRow(
                        label = stringResource(R.string.settings_npc_adaptive),
                        subtitle = "Gradually adjusts active pedestrian budget under heavy load without sudden pop-out",
                        checked = settings.adaptivePopulationManagement,
                        accentCyan = true,
                        tag = "toggle_npc_adaptive",
                        onCheckedChange = { v -> onUpdateSettings { it.copy(adaptivePopulationManagement = v) } }
                    )

                    SettingToggleRow(
                        label = stringResource(R.string.settings_npc_diagnostics),
                        subtitle = "Developer-only HUD & radar overlay showing NPC LOD tiers, AI states & path lines",
                        checked = settings.showNpcDiagnostics,
                        accentCyan = false,
                        tag = "toggle_npc_diagnostics",
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showNpcDiagnostics = v) } }
                    )

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 4.dp))
                    Text(text = "AUTONOMOUS TRAFFIC & ROAD SIMULATION", style = MaterialTheme.typography.titleMedium, color = ElectricCyan)

                    QualityTierSelectorRow(
                        label = "Traffic Density (Low 6 · Med 12 · High 20 · Ultra 30)",
                        selected = settings.trafficDensity,
                        tagPrefix = "traffic_density",
                        onSelect = { tier -> onUpdateSettings { it.copy(trafficDensity = tier) } }
                    )

                    SettingToggleRow(
                        label = stringResource(R.string.settings_traffic_adaptive),
                        subtitle = "Smoothly scales active traffic budget under heavy GPU/CPU load without sudden pop-out",
                        checked = settings.adaptiveTrafficDensity,
                        accentCyan = true,
                        tag = "toggle_traffic_adaptive",
                        onCheckedChange = { v -> onUpdateSettings { it.copy(adaptiveTrafficDensity = v) } }
                    )

                    SettingToggleRow(
                        label = stringResource(R.string.settings_traffic_audio),
                        subtitle = "Distance-attenuated traffic horns, vehicle pass-by ambience & fender-bender cues",
                        checked = settings.trafficAudioEnabled,
                        accentCyan = true,
                        tag = "toggle_traffic_audio",
                        onCheckedChange = { v -> onUpdateSettings { it.copy(trafficAudioEnabled = v) } }
                    )

                    SettingToggleRow(
                        label = stringResource(R.string.settings_map_traffic_congestion),
                        subtitle = "Shows live road congestion flow colors, traffic markers & incidents on Map & Minimap",
                        checked = settings.showMapTrafficCongestion,
                        accentCyan = true,
                        tag = "toggle_map_traffic_congestion",
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showMapTrafficCongestion = v) } }
                    )

                    SettingToggleRow(
                        label = stringResource(R.string.settings_traffic_diagnostics),
                        subtitle = "Developer-only HUD, map & radar overlay for traffic LODs, signals, parking & lane vectors",
                        checked = settings.showTrafficDiagnostics,
                        accentCyan = false,
                        tag = "toggle_traffic_diagnostics",
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showTrafficDiagnostics = v) } }
                    )

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 4.dp))
                    Text(text = "AUDIO MIXER", style = MaterialTheme.typography.titleMedium, color = ElectricCyan)

                    SettingSliderRow(
                        label = "Master Volume",
                        valueLabel = "${(settings.masterVolume * 100).toInt()}%",
                        value = settings.masterVolume,
                        range = 0f..1f,
                        tag = "slider_master_volume",
                        onValueChange = { v -> onUpdateSettings { it.copy(masterVolume = v) } }
                    )

                    SettingSliderRow(
                        label = "Music / Ambience Volume",
                        valueLabel = "${(settings.musicVolume * 100).toInt()}%",
                        value = settings.musicVolume,
                        range = 0f..1f,
                        tag = "slider_music_volume",
                        onValueChange = { v -> onUpdateSettings { it.copy(musicVolume = v) } }
                    )

                    SettingSliderRow(
                        label = "Sound Effects Volume",
                        valueLabel = "${(settings.sfxVolume * 100).toInt()}%",
                        value = settings.sfxVolume,
                        range = 0f..1f,
                        tag = "slider_sfx_volume",
                        onValueChange = { v -> onUpdateSettings { it.copy(sfxVolume = v) } }
                    )

                    SettingSliderRow(
                        label = stringResource(R.string.settings_npc_voice_volume),
                        valueLabel = "${(settings.npcVoiceVolume * 100).toInt()}%",
                        value = settings.npcVoiceVolume,
                        range = 0f..1f,
                        tag = "slider_npc_voice_volume",
                        onValueChange = { v -> onUpdateSettings { it.copy(npcVoiceVolume = v) } }
                    )

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "STABILITY & OFFLINE DIAGNOSTICS",
                        style = MaterialTheme.typography.titleMedium,
                        color = ElectricCyan
                    )
                    Text(
                        text = "Local crash/fault reports: ${crashDiagnostics.reportCount} stored offline" +
                            if (crashDiagnostics.safeModeApplied) " · Safe recovery active" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.testTag("settings_crash_diag_status")
                    )
                    if (crashDiagnostics.lastReportSummary != null) {
                        Text(
                            text = crashDiagnostics.lastReportSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = SolarAmber,
                            maxLines = 2
                        )
                    }
                    if (onClearCrashDiagnostics != null && crashDiagnostics.reportCount > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ObsidianBg)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                .clickable(onClick = onClearCrashDiagnostics)
                                .testTag("settings_clear_crash_diag"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Clear Local Crash Diagnostics",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityTierSelectorRow(
    label: String,
    selected: QualityTier,
    tagPrefix: String,
    onSelect: (QualityTier) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QualityTier.entries.forEach { tier ->
                val isSelected = selected == tier
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) ElectricCyan.copy(alpha = 0.22f) else ObsidianBg)
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) ElectricCyan else BorderSubtle,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onSelect(tier) }
                        .testTag("${tagPrefix}_${tier.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tier.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) ElectricCyan else TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    label: String,
    subtitle: String?,
    checked: Boolean,
    accentCyan: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            if (subtitle != null) {
                Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = if (accentCyan) ElectricCyan else SolarAmber
            ),
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun SettingSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    tag: String,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(text = valueLabel, style = MaterialTheme.typography.labelSmall, color = SolarAmber)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = SolarAmber,
                activeTrackColor = SolarAmber,
                inactiveTrackColor = BorderSubtle
            ),
            modifier = Modifier.fillMaxWidth().testTag(tag)
        )
    }
}
