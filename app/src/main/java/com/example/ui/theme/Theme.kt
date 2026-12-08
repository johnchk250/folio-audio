package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val ObsidianColorScheme = darkColorScheme(
    primary = BurnishedGold,
    onPrimary = OnBurnishedGold,
    primaryContainer = BurnishedGoldContainer,
    onPrimaryContainer = BurnishedGoldLight,
    secondary = TerracottaCopper,
    onSecondary = OnTerracotta,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = WarmAlabaster,
    tertiary = SagePatina,
    onTertiary = OnSage,
    tertiaryContainer = SageContainer,
    onTertiaryContainer = WarmAlabaster,
    background = ObsidianBg,
    onBackground = WarmAlabaster,
    surface = ObsidianSurface,
    onSurface = WarmAlabaster,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = MutedParchment,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = SoftErrorRed
)

private val VellumColorScheme = lightColorScheme(
    primary = EspressoAmber,
    onPrimary = OnEspressoAmber,
    primaryContainer = EspressoAmberContainer,
    onPrimaryContainer = InkCharcoal,
    secondary = SiennaCopper,
    onSecondary = OnEspressoAmber,
    secondaryContainer = SiennaContainer,
    onSecondaryContainer = InkCharcoal,
    tertiary = ForestPatina,
    onTertiary = OnEspressoAmber,
    tertiaryContainer = ForestContainer,
    onTertiaryContainer = InkCharcoal,
    background = VellumBg,
    onBackground = InkCharcoal,
    surface = VellumSurface,
    onSurface = InkCharcoal,
    surfaceVariant = VellumSurfaceVariant,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = VellumSurface,
    surfaceContainerLow = VellumBg,
    surfaceContainer = VellumSurfaceVariant,
    surfaceContainerHigh = VellumSurfaceHighest,
    surfaceContainerHighest = VellumSurfaceHighest,
    outline = VellumOutline,
    outlineVariant = VellumSurfaceHighest
)

val FolioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun FolioAudioTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ObsidianColorScheme else VellumColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = FolioShapes,
        content = content
    )
}
