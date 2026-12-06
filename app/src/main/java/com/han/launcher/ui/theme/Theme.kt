package com.han.launcher.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF4FD1C5)
val AccentBlue = Color(0xFF63B3ED)
val BgTop = Color(0xFF0B1116)
val BgBottom = Color(0xFF0E1A22)
val CardBg = Color(0x80101820)
val TextPrimary = Color(0xFFE6EDF3)
val TextSecondary = Color(0xFF8B9AAB)
val Warning = Color(0xFFFFB74D)
val Danger = Color(0xFFEF5350)
val Success = Color(0xFF4CD97B)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF04231F),
    secondary = AccentBlue,
    background = BgTop,
    onBackground = TextPrimary,
    surface = Color(0xFF121A21),
    onSurface = TextPrimary,
    surfaceVariant = Color(0xFF1B2630),
    onSurfaceVariant = TextSecondary,
    error = Danger
)

@Composable
fun HanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
