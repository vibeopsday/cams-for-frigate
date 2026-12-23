package app.cams.client.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Dark = darkColorScheme(
    primary = Color(0xFF5B9DFF), onPrimary = Color(0xFF00214D),
    primaryContainer = Color(0xFF1E3A66), onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = Color(0xFF9DB2CE), onSecondary = Color(0xFF14243A),
    secondaryContainer = Color(0xFF26364A), onSecondaryContainer = Color(0xFFD8E4F5),
    background = Color(0xFF0F1318), onBackground = Color(0xFFE6EAF0),
    surface = Color(0xFF0F1318), onSurface = Color(0xFFE6EAF0),
    surfaceVariant = Color(0xFF232B35), onSurfaceVariant = Color(0xFF9AA6B5),
    surfaceContainerLowest = Color(0xFF0B0E12), surfaceContainerLow = Color(0xFF141A21),
    surfaceContainer = Color(0xFF18202A), surfaceContainerHigh = Color(0xFF1F2833),
    surfaceContainerHighest = Color(0xFF26313E),
    outline = Color(0xFF3A4552), outlineVariant = Color(0xFF2A333E),
    error = Color(0xFFFF6B6B), onError = Color(0xFF4A0A0A),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1E5FD0), onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E4FF), onPrimaryContainer = Color(0xFF00214D),
    secondary = Color(0xFF4F6580), secondaryContainer = Color(0xFFD8E4F5), onSecondaryContainer = Color(0xFF14243A),
    background = Color(0xFFF6F8FB), surface = Color(0xFFF6F8FB),
    surfaceVariant = Color(0xFFE3E8EF), onSurfaceVariant = Color(0xFF55616F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF0F3F8),
    surfaceContainer = Color(0xFFEAEEF4), surfaceContainerHigh = Color(0xFFE4E9F0), surfaceContainerHighest = Color(0xFFDDE3EB),
    outline = Color(0xFF8995A3), outlineVariant = Color(0xFFCBD3DD),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Colours with a fixed meaning in the UI (not part of the Material scheme). */
object Status {
    val live = Color(0xFFFF4D4D)
    val alert = Color(0xFFE5534B)
    val motion = Color(0xFFE5A93B)
    /** Marks a camera with an alert going on. */
    val activeAlert = Color(0xFFF5A524)
    val recorded = Color(0xFF35608F)
}

@Composable
fun CamsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, shapes = AppShapes, content = content)
}
