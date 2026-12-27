package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ForgeCrewDarkColorScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = ObsidianCanvas,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanOnContainer,
    secondary = CoralBeacon,
    onSecondary = ObsidianCanvas,
    secondaryContainer = CoralContainer,
    onSecondaryContainer = CoralOnContainer,
    tertiary = IndigoLogic,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = IndigoContainer,
    onTertiaryContainer = TextPrimary,
    background = ObsidianCanvas,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianElevated,
    surfaceContainerHigh = ObsidianHighest,
    surfaceContainerHighest = ObsidianHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSoft,
    error = RoseError,
    onError = ObsidianCanvas,
    errorContainer = RoseErrorContainer,
    onErrorContainer = TextPrimary,
)

private val ForgeCrewShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ForgeCrewTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ForgeCrewDarkColorScheme,
        typography = ForgeCrewTypography,
        shapes = ForgeCrewShapes,
        content = content,
    )
}
