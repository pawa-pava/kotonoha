package com.pawapava.kotonoha.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Brand red of the app icon and the subscribe button. */
val BrandRed = Color(0xFFFF0033)

/** Colors the study layer uses on top of the Material scheme. */
data class StudyColors(
    /** Russian translation under a line, like the accent color on iOS. */
    val translation: Color,
    /** Translation on the dark plate over the video. */
    val overlayTranslation: Color = Color(0xFFA8D9FF),
    /** Small word meanings. */
    val gloss: Color = Color(0xFFFFC759),
    val secondaryText: Color,
    val card: Color,
)

val LocalStudyColors = staticCompositionLocalOf {
    StudyColors(translation = Color(0xFF3EA6FF), secondaryText = Color(0xFFAAAAAA), card = Color(0xFF212121))
}

private val Dark = darkColorScheme(
    primary = Color(0xFF3EA6FF),
    onPrimary = Color.Black,
    secondary = Color(0xFFAAAAAA),
    background = Color(0xFF0F0F0F),
    onBackground = Color(0xFFF1F1F1),
    surface = Color(0xFF0F0F0F),
    onSurface = Color(0xFFF1F1F1),
    surfaceVariant = Color(0xFF272727),
    onSurfaceVariant = Color(0xFFAAAAAA),
    surfaceContainer = Color(0xFF1F1F1F),
    surfaceContainerHigh = Color(0xFF282828),
    surfaceContainerHighest = Color(0xFF303030),
    surfaceContainerLow = Color(0xFF181818),
    outline = Color(0xFF3F3F3F),
    outlineVariant = Color(0xFF303030),
    error = Color(0xFFFF6B6B),
)

private val Light = lightColorScheme(
    primary = Color(0xFF065FD4),
    onPrimary = Color.White,
    secondary = Color(0xFF606060),
    background = Color.White,
    onBackground = Color(0xFF0F0F0F),
    surface = Color.White,
    onSurface = Color(0xFF0F0F0F),
    surfaceVariant = Color(0xFFF2F2F2),
    onSurfaceVariant = Color(0xFF606060),
    surfaceContainer = Color(0xFFF2F2F2),
    surfaceContainerHigh = Color(0xFFEAEAEA),
    surfaceContainerHighest = Color(0xFFE0E0E0),
    surfaceContainerLow = Color(0xFFF8F8F8),
    outline = Color(0xFFD0D0D0),
    outlineVariant = Color(0xFFE5E5E5),
)

@Composable
fun KotonohaTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (darkTheme) Dark else Light
    val study = if (darkTheme) {
        StudyColors(translation = Color(0xFF3EA6FF), secondaryText = Color(0xFFAAAAAA), card = Color(0xFF212121))
    } else {
        StudyColors(translation = Color(0xFF065FD4), secondaryText = Color(0xFF606060), card = Color(0xFFF2F2F2))
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalStudyColors provides study) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
