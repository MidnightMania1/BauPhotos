package de.bauphoto.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Blueprint look: deep dark blue paper, light-blue "drawn lines", amber for warnings. */
private val Blueprint = darkColorScheme(
    primary = Color(0xFF8FC3FF),
    onPrimary = Color(0xFF002E5C),
    primaryContainer = Color(0xFF1F4A80),
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Color(0xFFA9C7EB),
    onSecondary = Color(0xFF10304F),
    secondaryContainer = Color(0xFF24466E),
    onSecondaryContainer = Color(0xFFD6E6FF),
    tertiary = Color(0xFFFFC857),
    onTertiary = Color(0xFF3D2E00),
    background = Color(0xFF0A1F3D),
    onBackground = Color(0xFFE6EEF8),
    surface = Color(0xFF0A1F3D),
    onSurface = Color(0xFFE6EEF8),
    surfaceVariant = Color(0xFF16365F),
    onSurfaceVariant = Color(0xFFB3C5DB),
    surfaceContainerLowest = Color(0xFF081A33),
    surfaceContainerLow = Color(0xFF0C2346),
    surfaceContainer = Color(0xFF10294F),
    surfaceContainerHigh = Color(0xFF153158),
    surfaceContainerHighest = Color(0xFF1A3A64),
    outline = Color(0xFF5B7AA0),
    outlineVariant = Color(0xFF2E4A70),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    inverseSurface = Color(0xFFE6EEF8),
    inverseOnSurface = Color(0xFF0F2A52),
)

@Composable
fun BauPhotoTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Blueprint, content = content)
