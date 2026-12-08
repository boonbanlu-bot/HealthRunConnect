package com.example.healthrunconnect

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Scheme = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF05201C),
    secondaryContainer = Color(0xFF1F3B38),
    onSecondaryContainer = Color(0xFFE6FFFA),
    background = Color(0xFF101418),
    onBackground = Color(0xFFEEF2F6),
    surface = Color(0xFF101418),
    onSurface = Color(0xFFEEF2F6),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainer = Color(0xFF181E25),
    surfaceContainerHighest = Color(0xFF222A33)
)

/** ธีมมืดแบบคงที่ */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
