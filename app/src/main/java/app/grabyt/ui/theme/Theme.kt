package app.grabyt.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val GrabYtColorScheme = darkColorScheme(
    primary = GrabYtPalette.Accent,
    onPrimary = GrabYtPalette.OnAccent,
    primaryContainer = GrabYtPalette.AccentContainer,
    onPrimaryContainer = Color(0xFFFFDADB),
    secondary = GrabYtPalette.Ink,
    onSecondary = GrabYtPalette.Obsidian,
    secondaryContainer = GrabYtPalette.SurfaceVariant,
    onSecondaryContainer = GrabYtPalette.Ink,
    tertiary = GrabYtPalette.Success,
    onTertiary = GrabYtPalette.Obsidian,
    background = GrabYtPalette.Obsidian,
    onBackground = GrabYtPalette.Ink,
    surface = GrabYtPalette.Graphite,
    onSurface = GrabYtPalette.Ink,
    surfaceVariant = GrabYtPalette.SurfaceVariant,
    onSurfaceVariant = GrabYtPalette.InkMuted,
    surfaceContainerLowest = GrabYtPalette.Obsidian,
    surfaceContainerLow = GrabYtPalette.Graphite,
    surfaceContainer = GrabYtPalette.Graphite,
    surfaceContainerHigh = GrabYtPalette.GraphiteElevated,
    surfaceContainerHighest = GrabYtPalette.SurfaceVariant,
    outline = GrabYtPalette.HairlineStrong,
    outlineVariant = GrabYtPalette.Hairline,
    error = GrabYtPalette.Error,
    onError = GrabYtPalette.Obsidian,
    errorContainer = GrabYtPalette.ErrorContainer,
    onErrorContainer = Color(0xFFFFDADB),
    scrim = GrabYtPalette.Scrim,
)

val GrabYtShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun GrabYtTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GrabYtColorScheme,
        typography = GrabYtTypography,
        shapes = GrabYtShapes,
        content = content,
    )
}
