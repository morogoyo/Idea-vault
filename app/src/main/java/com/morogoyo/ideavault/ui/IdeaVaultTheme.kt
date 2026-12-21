package com.morogoyo.ideavault.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF3B4A8C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE1FF),
    onPrimaryContainer = Color(0xFF1A2659),
    secondaryContainer = Color(0xFFDCE2F9),
    onSecondaryContainer = Color(0xFF1C2544),
    tertiaryContainer = Color(0xFFB9EBEF),
    onTertiaryContainer = Color(0xFF00363A),
    surface = Color(0xFFF8F8FC),
    surfaceContainer = Color(0xFFEEEFF4),
    surfaceContainerHigh = Color(0xFFE8E9EF),
    onSurface = Color(0xFF1B1C22),
    onSurfaceVariant = Color(0xFF45464F),
    outline = Color(0xFF767781),
    outlineVariant = Color(0xFFC6C6D0),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB7C4FF),
    onPrimary = Color(0xFF22305F),
    primaryContainer = Color(0xFF37467F),
    onPrimaryContainer = Color(0xFFDCE1FF),
    tertiaryContainer = Color(0xFF1E4D51),
    onTertiaryContainer = Color(0xFFB9EBEF),
    surface = Color(0xFF121318),
    surfaceContainer = Color(0xFF1E1F25),
    surfaceContainerHigh = Color(0xFF282A30),
    onSurface = Color(0xFFE3E2E9),
    onSurfaceVariant = Color(0xFFC5C6D0),
    outline = Color(0xFF8F909A),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

val InkCanvasLight = Color(0xFFFFFDF8)
val InkStrokeLight = Color(0xFF1B1C22)
val RecordingContainerLight = Color(0xFFF9DEDC)
val OnRecordingContainerLight = Color(0xFF8C1D18)

@Composable
fun IdeaVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
