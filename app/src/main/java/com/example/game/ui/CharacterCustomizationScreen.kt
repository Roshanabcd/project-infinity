package com.example.game.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.player.BodyPreset
import com.example.game.player.CharacterAppearance
import com.example.game.player.CharacterPalettes
import com.example.game.player.ColorSwatch
import com.example.game.player.HairstylePreset
import com.example.game.player.OutfitPreset
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassOverlay
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CharacterCustomizationScreen(
    appearance: CharacterAppearance,
    modelInfo: String,
    initialZoom: Float,
    onUpdateAppearance: ((CharacterAppearance) -> CharacterAppearance) -> Unit,
    onRotatePreview: (Float) -> Unit,
    onZoomChanged: (Float) -> Unit,
    onResetClick: () -> Unit,
    onCancelClick: () -> Unit,
    onApplyClick: () -> Unit
) {
    BackHandler(onBack = onCancelClick)

    var zoomLevel by remember(initialZoom) { mutableFloatStateOf(initialZoom) }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("character_customization_screen"),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // LEFT HALF: Transparent interactive 3D preview viewport overlay
        Box(
            modifier = Modifier
                .weight(0.47f)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onRotatePreview(dragAmount.x * 0.65f)
                    }
                }
                .testTag("custom_preview_stage")
        ) {
            // Top-left studio badge & active glTF telemetry
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GlassOverlay)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = SolarAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.customize_studio_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = SolarAmber
                    )
                }
                Text(
                    text = modelInfo,
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricCyan,
                    modifier = Modifier.testTag("custom_model_info")
                )
            }

            // Bottom-left rotation hint & zoom controls
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassOverlay)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.RotateRight,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.customize_drag_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = if (zoomLevel < 0.35f) "FULL BODY" else if (zoomLevel > 0.7f) "CLOSE-UP" else "MEDIUM",
                        style = MaterialTheme.typography.labelSmall,
                        color = SolarAmber
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianSurface.copy(alpha = 0.9f))
                            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                            .clickable {
                                zoomLevel = (zoomLevel - 0.25f).coerceIn(0f, 1f)
                                onZoomChanged(zoomLevel)
                            }
                            .testTag("custom_zoom_out_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.ZoomOut,
                            contentDescription = stringResource(R.string.cd_zoom_out),
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Slider(
                        value = zoomLevel,
                        onValueChange = {
                            zoomLevel = it
                            onZoomChanged(it)
                        },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = SolarAmber,
                            activeTrackColor = SolarAmber,
                            inactiveTrackColor = BorderSubtle
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_zoom_slider")
                    )

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianSurface.copy(alpha = 0.9f))
                            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                            .clickable {
                                zoomLevel = (zoomLevel + 0.25f).coerceIn(0f, 1f)
                                onZoomChanged(zoomLevel)
                            }
                            .testTag("custom_zoom_in_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.ZoomIn,
                            contentDescription = stringResource(R.string.cd_zoom_in),
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // RIGHT HALF: Sleek frosted glass customization drawer
        Column(
            modifier = Modifier
                .weight(0.53f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianBg.copy(alpha = 0.90f))
                .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Drawer Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.customize_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Text(
                        text = "${appearance.bodyPreset.displayName} · ${appearance.outfitPreset.displayName} · ${appearance.hairstyle.displayName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(HealthEmerald.copy(alpha = 0.16f))
                        .border(1.dp, HealthEmerald.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "LIVE 3D",
                        style = MaterialTheme.typography.labelSmall,
                        color = HealthEmerald
                    )
                }
            }

            // Scrollable customization options
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Body Preset
                SectionHeader("BODY TYPE")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BodyPreset.entries.forEach { preset ->
                        val selected = appearance.bodyPreset == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) SolarAmber.copy(alpha = 0.24f) else ObsidianSurface)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) SolarAmber else BorderSubtle,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    onUpdateAppearance { it.copy(bodyPreset = preset) }
                                }
                                .testTag("custom_body_${preset.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) SolarAmber else TextPrimary
                            )
                        }
                    }
                }

                // 2. Outfit Presets
                SectionHeader("OUTFIT PRESETS")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutfitPreset.entries.forEach { outfit ->
                        val selected = appearance.outfitPreset == outfit
                        val shirtC = CharacterPalettes.findSwatch(CharacterPalettes.shirtColors, outfit.shirtColorId)
                        val trouserC = CharacterPalettes.findSwatch(CharacterPalettes.trouserColors, outfit.trouserColorId)
                        val shoeC = CharacterPalettes.findSwatch(CharacterPalettes.shoeColors, outfit.shoeColorId)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) ElectricCyan.copy(alpha = 0.16f) else ObsidianSurface)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) ElectricCyan else BorderSubtle,
                                    shape = RoundedCornerShape(9.dp)
                                )
                                .clickable {
                                    onUpdateAppearance { it.withOutfitPreset(outfit) }
                                }
                                .padding(horizontal = 12.dp)
                                .testTag("custom_outfit_${outfit.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = outfit.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) ElectricCyan else TextPrimary,
                                    maxLines = 1
                                )
                                Text(
                                    text = outfit.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MiniDot(shirtC)
                                MiniDot(trouserC)
                                MiniDot(shoeC)
                            }
                        }
                    }
                }

                // 3. Skin Tone
                SectionHeader("SKIN TONE · ${appearance.skinSwatch.label.uppercase()}")
                SwatchPaletteRow(
                    swatches = CharacterPalettes.skinTones,
                    selectedId = appearance.skinToneId,
                    tagPrefix = "custom_skin",
                    onSelect = { swatch -> onUpdateAppearance { it.copy(skinToneId = swatch.id) } }
                )

                // 4. Hairstyle
                SectionHeader("HAIRSTYLE")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HairstylePreset.entries.forEach { hair ->
                        val selected = appearance.hairstyle == hair
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) SolarAmber.copy(alpha = 0.22f) else ObsidianSurface)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) SolarAmber else BorderSubtle,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    onUpdateAppearance { it.copy(hairstyle = hair) }
                                }
                                .testTag("custom_hair_${hair.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = hair.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) SolarAmber else TextPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }

                // 5. Hair Color
                SectionHeader("HAIR COLOR · ${appearance.hairSwatch.label.uppercase()}")
                SwatchPaletteRow(
                    swatches = CharacterPalettes.hairColors,
                    selectedId = appearance.hairColorId,
                    tagPrefix = "custom_haircolor",
                    onSelect = { swatch -> onUpdateAppearance { it.copy(hairColorId = swatch.id) } }
                )

                // 6. Shirt / Jacket Color
                SectionHeader("JACKET / SHIRT COLOR · ${appearance.shirtSwatch.label.uppercase()}")
                SwatchPaletteRow(
                    swatches = CharacterPalettes.shirtColors,
                    selectedId = appearance.shirtColorId,
                    tagPrefix = "custom_shirt",
                    onSelect = { swatch -> onUpdateAppearance { it.copy(shirtColorId = swatch.id) } }
                )

                // 7. Trouser Color
                SectionHeader("TROUSERS COLOR · ${appearance.trouserSwatch.label.uppercase()}")
                SwatchPaletteRow(
                    swatches = CharacterPalettes.trouserColors,
                    selectedId = appearance.trouserColorId,
                    tagPrefix = "custom_trouser",
                    onSelect = { swatch -> onUpdateAppearance { it.copy(trouserColorId = swatch.id) } }
                )

                // 8. Shoe Color
                SectionHeader("SHOES COLOR · ${appearance.shoeSwatch.label.uppercase()}")
                SwatchPaletteRow(
                    swatches = CharacterPalettes.shoeColors,
                    selectedId = appearance.shoeColorId,
                    tagPrefix = "custom_shoe",
                    onSelect = { swatch -> onUpdateAppearance { it.copy(shoeColorId = swatch.id) } }
                )

                Spacer(modifier = Modifier.height(4.dp))
            }

            // Pinned Bottom Action Bar: Reset / Cancel / Apply
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(0.9f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianSurface)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .clickable(onClick = onResetClick)
                        .testTag("custom_reset_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.customize_reset),
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(0.9f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianSurface)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .clickable(onClick = onCancelClick)
                        .testTag("custom_cancel_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.customize_cancel),
                        style = MaterialTheme.typography.labelLarge,
                        color = TextSecondary
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SolarAmber)
                        .clickable(onClick = onApplyClick)
                        .testTag("custom_apply_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = ObsidianBg,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.customize_apply),
                        style = MaterialTheme.typography.labelLarge,
                        color = ObsidianBg
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = ElectricCyan
    )
}

@Composable
private fun MiniDot(swatch: ColorSwatch) {
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(Color(swatch.hexArgb))
            .border(1.dp, BorderSubtle, CircleShape)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchPaletteRow(
    swatches: List<ColorSwatch>,
    selectedId: String,
    tagPrefix: String,
    onSelect: (ColorSwatch) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        swatches.forEach { swatch ->
            val selected = swatch.id == selectedId
            val luminance = 0.299f * swatch.r + 0.587f * swatch.g + 0.114f * swatch.b
            val checkTint = if (luminance > 0.55f) ObsidianBg else Color.White

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (selected) 2.5.dp else 1.dp,
                        color = if (selected) SolarAmber else BorderSubtle,
                        shape = CircleShape
                    )
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Color(swatch.hexArgb))
                    .clickable { onSelect(swatch) }
                    .testTag("${tagPrefix}_${swatch.id}"),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = swatch.label,
                        tint = checkTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
