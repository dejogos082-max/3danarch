package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val BioRuinDarkColorScheme = darkColorScheme(
    primary = AmberFloodlight,
    onPrimary = ObsidianBg,
    primaryContainer = AmberContainer,
    onPrimaryContainer = AmberFloodlight,
    secondary = BioEmerald,
    onSecondary = ObsidianBg,
    secondaryContainer = BioContainer,
    onSecondaryContainer = BioEmerald,
    tertiary = BioCyan,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = FogWhite,
    surface = AsphaltSurface,
    onSurface = FogWhite,
    surfaceVariant = SteelCard,
    onSurfaceVariant = ConcreteSlate,
    outline = SteelBorder,
    error = NecroticCrimson,
    onError = FogWhite,
    errorContainer = NecroticContainer,
    onErrorContainer = NecroticCrimson
)

@Composable
fun BioRuinTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = BioRuinDarkColorScheme,
        typography = BioRuinTypography,
        content = content
    )
}
