package dev.matrixportalx.picast

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Koyu, sakin bir tema; vurgu rengi kirmizi-mercan (TV/oynatma). */
private val Colors = darkColorScheme(
    primary = Color(0xFFFF5A5F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF4A1F22),
    onPrimaryContainer = Color(0xFFFFDAD8),
    secondary = Color(0xFF9DB7FF),
    onSecondary = Color(0xFF0D1B3D),
    secondaryContainer = Color(0xFF24304D),
    onSecondaryContainer = Color(0xFFDCE3FF),
    tertiary = Color(0xFF6FD6A8),
    background = Color(0xFF0E0F13),
    onBackground = Color(0xFFE8E9ED),
    surface = Color(0xFF0E0F13),
    onSurface = Color(0xFFE8E9ED),
    surfaceVariant = Color(0xFF22252D),
    onSurfaceVariant = Color(0xFFA6AAB5),
    surfaceContainerLowest = Color(0xFF0A0B0E),
    surfaceContainerLow = Color(0xFF15171C),
    surfaceContainer = Color(0xFF191B21),
    surfaceContainerHigh = Color(0xFF20232A),
    surfaceContainerHighest = Color(0xFF292C34),
    outline = Color(0xFF6B7080),
    outlineVariant = Color(0xFF30333C),
    error = Color(0xFFFF6B6B),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun PiCastTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, shapes = AppShapes, content = content)
}
