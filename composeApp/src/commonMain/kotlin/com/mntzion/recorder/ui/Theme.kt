package com.mntzion.recorder.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

internal val Background = Color(0xFF0F1115)
internal val Panel = Color(0xFF181B21)
internal val PanelHigh = Color(0xFF22262F)
internal val Outline = Color(0xFF2E333D)
internal val TextMain = Color(0xFFF2F3F5)
internal val TextDim = Color(0xFF9AA1AD)
internal val Accent = Color(0xFF4A7DF0)
internal val RecordRed = Color(0xFFE5484D)
internal val Good = Color(0xFF30C48D)
internal val Warn = Color(0xFFF5B942)

@Composable
internal fun RecorderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color.White,
            background = Background,
            onBackground = TextMain,
            surface = Panel,
            onSurface = TextMain,
            surfaceVariant = PanelHigh,
            onSurfaceVariant = TextDim,
            surfaceContainer = PanelHigh,
            outline = Outline,
            error = RecordRed,
        ),
        // The default fixed 24sp line height spreads the small captions far apart.
        typography = Typography(bodyLarge = TextStyle(fontSize = 14.sp, lineHeight = 1.35.em)),
        content = content,
    )
}
