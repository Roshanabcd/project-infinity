package com.example.game.ui

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.core.GameUiState
import com.example.game.settings.GameSettings
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DisabledContent
import com.example.ui.theme.DisabledSurface
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassOverlay
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun MainMenuScreen(
    uiState: GameUiState,
    settings: GameSettings,
    onContinueClick: () -> Unit,
    onNewGameClick: () -> Unit,
    onFreeRoamClick: () -> Unit,
    onCustomizeClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAboutClick: () -> Unit,
    onExitClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("main_menu_screen")
    ) {
        // Cinematic key art backdrop
        Image(
            painter = painterResource(id = R.drawable.img_menu_backdrop_1797127670486),
            contentDescription = stringResource(R.string.cd_menu_backdrop),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // Asymmetric dark dusk gradient scrim for crisp legibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to ObsidianBg.copy(alpha = 0.96f),
                        0.46f to ObsidianBg.copy(alpha = 0.84f),
                        1.0f to ObsidianBg.copy(alpha = 0.35f)
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // LEFT COLUMN: Title & Vertical Menu Actions
            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(HealthEmerald.copy(alpha = 0.18f))
                            .border(1.dp, HealthEmerald.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.badge_offline),
                            style = MaterialTheme.typography.labelSmall,
                            color = HealthEmerald
                        )
                    }
                    Text(
                        text = stringResource(R.string.app_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan
                    )
                }

                Text(
                    text = "PROJECT INFINITY",
                    style = MaterialTheme.typography.displaySmall,
                    color = TextPrimary
                )

                Spacer(modifier = Modifier.height(2.dp))

                // Continue Game — enabled ONLY when a valid local save exists
                MenuActionRow(
                    title = stringResource(R.string.menu_continue),
                    subtitle = if (uiState.hasValidSave) uiState.saveSummary else stringResource(R.string.menu_continue_no_save),
                    icon = Icons.Default.Replay,
                    enabled = uiState.hasValidSave,
                    highlighted = uiState.hasValidSave,
                    badgeText = if (uiState.hasValidSave) "LOCAL SAVE" else null,
                    badgeColor = HealthEmerald,
                    tag = "menu_continue_button",
                    onClick = onContinueClick
                )

                // New Game
                MenuActionRow(
                    title = stringResource(R.string.menu_new_game),
                    subtitle = "Fresh start in Sunset District (200m × 200m)",
                    icon = Icons.Default.PlayArrow,
                    enabled = true,
                    highlighted = !uiState.hasValidSave,
                    tag = "menu_new_game_button",
                    onClick = onNewGameClick
                )

                // Full Free Roam
                MenuActionRow(
                    title = stringResource(R.string.menu_free_roam),
                    subtitle = "Explore roads, park, downtown & parking areas",
                    icon = Icons.Default.Explore,
                    enabled = true,
                    highlighted = false,
                    tag = "menu_free_roam_button",
                    onClick = onFreeRoamClick
                )

                // Customize Character — live 3D studio preview
                MenuActionRow(
                    title = stringResource(R.string.menu_customize),
                    subtitle = "Body type, outfits, skin tone, 3D hairstyles & colors",
                    icon = Icons.Default.Face,
                    enabled = true,
                    highlighted = false,
                    badgeText = "3D STUDIO",
                    badgeColor = ElectricCyan,
                    tag = "menu_customize_button",
                    onClick = onCustomizeClick
                )

                // Story Mode — honestly disabled & marked Planned
                MenuActionRow(
                    title = stringResource(R.string.menu_story_mode),
                    subtitle = "Cinematic story chapters scheduled for Phase 6",
                    icon = Icons.Default.Theaters,
                    enabled = false,
                    highlighted = false,
                    badgeText = stringResource(R.string.badge_planned),
                    badgeColor = DisabledContent,
                    tag = "menu_story_mode_button",
                    onClick = {}
                )

                // Online Mode — honestly disabled & marked Unavailable
                MenuActionRow(
                    title = stringResource(R.string.menu_online_mode),
                    subtitle = "World streaming & multiplayer scheduled for Phase 7",
                    icon = Icons.Default.Public,
                    enabled = false,
                    highlighted = false,
                    badgeText = stringResource(R.string.badge_unavailable),
                    badgeColor = DisabledContent,
                    tag = "menu_online_mode_button",
                    onClick = {}
                )

                // Compact utility row: Settings, About, Exit
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactUtilityButton(
                        label = stringResource(R.string.menu_settings),
                        icon = Icons.Default.Settings,
                        tag = "menu_settings_button",
                        modifier = Modifier.weight(1f),
                        onClick = onSettingsClick
                    )
                    CompactUtilityButton(
                        label = stringResource(R.string.menu_about),
                        icon = Icons.Default.Info,
                        tag = "menu_about_button",
                        modifier = Modifier.weight(1f),
                        onClick = onAboutClick
                    )
                    CompactUtilityButton(
                        label = stringResource(R.string.menu_exit),
                        icon = Icons.AutoMirrored.Filled.ExitToApp,
                        tag = "menu_exit_button",
                        modifier = Modifier.weight(0.85f),
                        onClick = onExitClick
                    )
                }
            }

            Spacer(modifier = Modifier.width(20.dp))

            // RIGHT COLUMN: Engine & World Brief Card
            Column(
                modifier = Modifier
                    .weight(0.42f)
                    .align(Alignment.Bottom)
                    .clip(RoundedCornerShape(14.dp))
                    .background(GlassOverlay)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "SUNSET DISTRICT · PHASE 2.1",
                    style = MaterialTheme.typography.titleMedium,
                    color = SolarAmber
                )
                Text(
                    text = "Native OpenGL ES 3.0 sandbox with GPU-skinned glTF 2.0 characters, 17 skeletal animations, live 3D customization, over-the-shoulder camera collision, and offline local saves.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SpecChip(label = "GRAPHICS", value = settings.graphicsQuality.displayName)
                    SpecChip(label = "FPS CAP", value = settings.frameRateLimit.label)
                    SpecChip(label = "CHARACTER", value = if (uiState.gltfLoaded) "glTF 2.0" else "Fallback")
                }
            }
        }
    }
}

@Composable
private fun MenuActionRow(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    enabled: Boolean,
    highlighted: Boolean,
    badgeText: String? = null,
    badgeColor: Color = SolarAmber,
    tag: String,
    onClick: () -> Unit
) {
    val bgColor = when {
        !enabled -> DisabledSurface.copy(alpha = 0.72f)
        highlighted -> SolarAmber.copy(alpha = 0.22f)
        else -> ObsidianSurface.copy(alpha = 0.86f)
    }
    val borderColor = when {
        !enabled -> BorderSubtle.copy(alpha = 0.35f)
        highlighted -> SolarAmber
        else -> BorderSubtle
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp)
            .alpha(if (enabled) 1f else 0.70f)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = if (enabled) icon else Icons.Default.Lock,
                contentDescription = null,
                tint = when {
                    !enabled -> DisabledContent
                    highlighted -> SolarAmber
                    else -> ElectricCyan
                },
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) TextPrimary else DisabledContent,
                    maxLines = 1
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) TextSecondary else DisabledContent.copy(alpha = 0.8f),
                        maxLines = 1
                    )
                }
            }
        }

        if (badgeText != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(badgeColor.copy(alpha = 0.16f))
                    .border(1.dp, badgeColor.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor
                )
            }
        }
    }
}

@Composable
private fun CompactUtilityButton(
    label: String,
    icon: ImageVector,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianSurface.copy(alpha = 0.88f))
            .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = TextPrimary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = TextPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun SpecChip(label: String, value: String) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Text(text = value, style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
    }
}
