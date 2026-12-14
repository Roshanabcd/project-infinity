package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val InfinityDarkColorScheme = darkColorScheme(
    primary = SolarAmber,
    onPrimary = OnSolarAmber,
    secondary = ElectricCyan,
    onSecondary = OnElectricCyan,
    tertiary = SunsetCoral,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    error = StaminaExhausted
)

@Composable
fun ProjectInfinityTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = InfinityDarkColorScheme,
        typography = AppTypography,
        content = content
    )
}
