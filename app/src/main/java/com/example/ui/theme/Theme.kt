package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudyGlowColorScheme = darkColorScheme(
    primary = LampAmber,
    onPrimary = StudyCobaltDeep,
    primaryContainer = StudyCobalt,
    onPrimaryContainer = StudyTextPrimary,
    secondary = StudyCobaltMid,
    onSecondary = StudyTextPrimary,
    secondaryContainer = StudySurfaceElevated,
    onSecondaryContainer = StudyTextPrimary,
    tertiary = DeskAccentCoral,
    onTertiary = StudyCobaltDeep,
    background = StudyCobaltDeep,
    onBackground = StudyTextPrimary,
    surface = StudySurface,
    onSurface = StudyTextPrimary,
    surfaceVariant = StudySurfaceElevated,
    onSurfaceVariant = StudyTextSecondary,
    outline = StudyOutline,
    outlineVariant = StudyOutline.copy(alpha = 0.45f),
)

private val StudyGlowShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(28.dp),
)

@Composable
fun StudyGlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudyGlowColorScheme,
        typography = Typography,
        shapes = StudyGlowShapes,
        content = content,
    )
}
