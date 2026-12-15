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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun AboutScreen(
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.96f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .testTag("about_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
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
                        .testTag("about_back_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = TextPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "ABOUT PROJECT INFINITY", style = MaterialTheme.typography.headlineMedium, color = SolarAmber)
                    Text(
                        text = "Phase 3.3.4-R6 — Character Footstep & Movement Audio Repair",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianSurface)
                        .border(1.dp, ElectricCyan.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("about_build_revision_badge")
                ) {
                    Text(
                        text = "${BuildConfig.BUILD_REVISION} · v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                InfoCard(
                    title = "MEMORY, EMOTIONS & ENGINE",
                    lines = listOf(
                        "Build Revision: ${BuildConfig.BUILD_REVISION} (v${BuildConfig.VERSION_NAME}, build ${BuildConfig.VERSION_CODE})",
                        "Character Footstep & Movement Audio Repair (Phase 3.3.4-R6): 33 original offline 16-bit WAV assets, 5 surface profiles (Asphalt, Concrete, Grass, Sand, Indoor Flooring), gait-scaled crouch/walk/jog/run/sprint acoustics, exact 0.25/0.75 left/right animation heel-strike sync, anti-repetition pitch/variant randomization, realistic broadband jump & impact-scaled landing audio, equal-power stereo spatial NPC footsteps via pooled offline stereo mixer, and portable cross-platform specs for Android, Linux & Windows",
                        "Vehicle Engine Status & Recovery Repair (Phase 3.3.4-R5): Single-source-of-truth VehicleEngineState (OFF / RUNNING / DISABLED / HUMAN_POWERED) across all 8 vehicle categories, zero contradictory Engine On / Engine Disabled banners, per-category condition-based engine failure, strict disabled-vehicle drive lockout, synchronized engine/failure/starter-fail audio, OBB-safe roadside recovery (55% health + engine restart) & Garage full repair (100%), full save/load state preservation, and portable JSON spec reusable across Android, Linux & Windows",
                        "NPC & Pedestrian Collision Repair (Phase 3.3.4-R4): Hard player-to-NPC, O(1) spatial-hash crowded NPC-to-NPC, and swept anti-tunneling vehicle-to-NPC collisions across all 8 vehicle hulls, speed- and direction-dependent knockback & grounded recovery, wall/vehicle-safe separation order, dynamic OBB/wall obstacle avoidance, smart stuck escape & portable JSON spec reusable across Android, Linux & Windows",
                        "Vehicle-to-Vehicle Collision Repair (Phase 3.3.4-R3): Exact 2D SAT OBB collision boundaries across all 8 vehicle categories (player, parked & autonomous traffic), dynamic anti-tunneling sub-stepping (<= 0.30 m/step), mass- and direction-aware momentum transfer, inelastic anti-bounce impulse & directional damage, and portable JSON impact spec reusable across Android, Linux & Windows",
                        "Motorcycle Physics & Handling Repair (Phase 3.3.4-R2): Smooth progressive throttle & launch traction, physical speed-dependent steering envelope, critically-damped centripetal leaning & balance, realistic 9.0 m/s² braking & engine compression braking, 162 km/h top-speed cap, and engine-independent JSON spec reusable across Android, Linux & Windows",
                        "Player-to-Vehicle Collision Repair (Phase 3.3.4-R1): Yaw-oriented vehicle OBB collision across all 8 vehicle categories (parked & autonomous traffic) with anti-tunneling sub-stepping for walking, sprinting, crouching & jumping, safe exit clearance validation, and portable cross-platform collision specs",
                        "MeshOptimizer Offline Pipeline (Phase 3.3.4-O1 / O2): Uses MIT-licensed zeux/meshoptimizer v1.3 (gltfpack -noq) offline for vertex-cache & vertex-fetch optimization of the static Infinity Park Monumental Fountain GLB and Veloce Apex GT Sports Car GLB with 100% preserved geometry, materials, animations & PNG textures",
                        "NPC Memory & Relationships (Phase 3.3.4): Persistent per-NPC friendship, trust, respect & hostility axes, personality-dependent relationship progression, returning NPC recognition across dialogue/emotions/ambient reactions, apology & trust repair, and bounded offline storage (Schema v3)",
                        "NPC Emotions, Expressions & Gestures (Phase 3.3.3): Six core emotions (Happiness, Sadness, Anger, Fear, Surprise, Neutral), GPU facial expressions, natural eyelid blinking, eye contact gaze, smooth head micro-movement, synchronized conversation gestures & anatomically clamped posture overlays",
                        "Interactive Conversations (Phase 3.3.2): Offline multi-turn branching dialogue trees across greetings, introductions, occupation & district banter, multi-landmark directions, personality-driven reactions & moods, activity pause/resume, and reusable DialogueGraphProvider hooks",
                        "NPC Identity & Personality (Phase 3.3.1): Unique names, district-authentic occupations & backgrounds, 4-axis personality traits (friendliness, confidence, patience, aggression), 16 persistent district residents + deterministic ambient generation",
                        "Autonomous Traffic (Phase 3.2): Directed right-hand lane graph across all 8 districts & 8 vehicle categories, authoritative mutual-exclusion signals, roundabout priority, IDM car-following, multi-lane overtaking, crosswalk yielding, live congestion map & GPS rerouting",
                        "Living City Pedestrians (Phase 3.1): 28 visual presets across 10 archetypes, sidewalk & crosswalk A* navigation, signal-synced crossings, ambient activities & vehicle/horn reactions",
                        "Skeletal Animation & PBR: 43 clips per character GLB, linear Cook-Torrance GGX lighting, stabilized PCF shadows, 600m × 600m Infinity Bay & 8 drivable vehicles",
                        "Privacy & Offline First: 100% offline simulation, Save v1–v3, Settings v1–v7 & NPC State v1–v3 migration, zero network permissions, zero ads"
                    ),
                    modifier = Modifier.weight(1f)
                )

                InfoCard(
                    title = "CONTROLS & ROADMAP",
                    lines = listOf(
                        "On-Foot Touch: Virtual Joystick + Camera Drag + Jump / Sprint / Crouch / Cam Reset + Contextual Talk button opening branching mobile dialogue responses, Enter Parked Vehicle & Garage buttons",
                        "Driving Touch: 4 steering presets (Buttons, Steering Wheel, Analog Stick, Device Tilt), Gas, Brake/Reverse, Handbrake, Horn (pedestrians & traffic react!), Ignition, Headlights, Hazards, 4 Cameras & Recover",
                        "Keyboard (Testing): WASD/Arrows move or drive · T Talk/Greet NPC · 1–4 Choose Dialogue Reply · E/F Enter/Exit Vehicle · Space Jump/Handbrake · H Horn · I Ignition · L Headlights · R Recover · V Camera · M World Map · Esc Close/Pause",
                        "World Map GPS: Live traffic congestion overlay & incident-aware road GPS routing with turn-by-turn driving instructions",
                        "Planned Future Phases: Phase 3.3.5+ Social & Group Reactivity · Phase 3.4 Daily Routines · Police & Emergency Services · Combat · Economy & Interiors · Dynamic Weather/Time · Story & Online"
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun InfoCard(
    title: String,
    lines: List<String>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianSurface)
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium, color = ElectricCyan)
        lines.forEach { line ->
            Text(text = "• $line", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        }
    }
}
