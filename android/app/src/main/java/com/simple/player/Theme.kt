package com.simple.player

import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*

internal val Serif = FontFamily(Font(R.font.serif))
internal val Sans = FontFamily(Font(R.font.sans), Font(R.font.sans_medium, FontWeight.Medium))

internal fun mono(dark: Boolean): ColorScheme {
    val bg = Color(if (dark) 0xFF14140F else 0xFFF5F2EA)
    val soft = Color(if (dark) 0xFF1C1C17 else 0xFFEFEBE1)
    val ink = Color(if (dark) 0xFFF0EDE4 else 0xFF1A1A17)
    val dim = Color(if (dark) 0xFF77746A else 0xFF8A877D)
    val line = Color(if (dark) 0xFF2C2C25 else 0xFFDCD8CC)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = ink, onPrimary = bg, primaryContainer = ink, onPrimaryContainer = bg,
        secondary = ink, onSecondary = bg, secondaryContainer = line, onSecondaryContainer = ink,
        tertiary = ink, onTertiary = bg, tertiaryContainer = line, onTertiaryContainer = ink,
        background = bg, onBackground = ink, surface = bg, onSurface = ink,
        surfaceVariant = soft, onSurfaceVariant = dim, surfaceTint = bg, outline = dim, outlineVariant = line,
        surfaceContainerLowest = bg, surfaceContainerLow = soft, surfaceContainer = soft,
        surfaceContainerHigh = soft, surfaceContainerHighest = line, inversePrimary = bg)
}
