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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.core.HudTelemetry
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun PauseOverlay(
    telemetry: HudTelemetry,
    statusBanner: String?,
    onResumeClick: () -> Unit,
    onWorldMapClick: () -> Unit = {},
    onCustomizeClick: () -> Unit,
    onSaveClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onMainMenuClick: () -> Unit
) {
    BackHandler(onBack = onResumeClick)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.78f))
            .testTag("pause_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(360.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ObsidianSurface)
                .border(1.5.dp, BorderSubtle, RoundedCornerShape(16.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.pause_title),
                style = MaterialTheme.typography.headlineMedium,
                color = SolarAmber
            )
            Text(
                text = "${telemetry.districtName} · HP ${telemetry.health.toInt()} · Distance ${telemetry.distanceTraveledMeters.toInt()}m",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            if (!statusBanner.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(HealthEmerald.copy(alpha = 0.16f))
                        .border(1.dp, HealthEmerald.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("pause_status_banner")
                ) {
                    Text(
                        text = statusBanner,
                        style = MaterialTheme.typography.labelSmall,
                        color = HealthEmerald
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            PauseMenuButton(
                label = stringResource(R.string.pause_resume),
                icon = Icons.Default.PlayArrow,
                accent = SolarAmber,
                tag = "pause_resume_button",
                onClick = onResumeClick
            )
            PauseMenuButton(
                label = stringResource(R.string.pause_world_map),
                icon = Icons.Default.Map,
                accent = ElectricCyan,
                tag = "pause_world_map_button",
                onClick = onWorldMapClick
            )
            PauseMenuButton(
                label = stringResource(R.string.pause_customize),
                icon = Icons.Default.Face,
                accent = ElectricCyan,
                tag = "pause_customize_button",
                onClick = onCustomizeClick
            )
            PauseMenuButton(
                label = stringResource(R.string.pause_save),
                icon = Icons.Default.Save,
                accent = HealthEmerald,
                tag = "pause_save_button",
                onClick = onSaveClick
            )
            PauseMenuButton(
                label = stringResource(R.string.pause_settings),
                icon = Icons.Default.Settings,
                accent = ElectricCyan,
                tag = "pause_settings_button",
                onClick = onSettingsClick
            )
            PauseMenuButton(
                label = stringResource(R.string.pause_main_menu),
                icon = Icons.Default.Home,
                accent = TextSecondary,
                tag = "pause_main_menu_button",
                onClick = onMainMenuClick
            )
        }
    }
}

@Composable
private fun PauseMenuButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg.copy(alpha = 0.8f))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary
        )
    }
}
