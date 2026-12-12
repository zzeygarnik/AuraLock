package com.auralock.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Midnight = darkColorScheme(
    primary = Color(0xFFFFB785),
    onPrimary = Color(0xFF4D260C),
    primaryContainer = Color(0xFF58351F),
    onPrimaryContainer = Color(0xFFFFDCC5),
    background = Color(0xFF161310),
    onBackground = Color(0xFFF4EAE4),
    surface = Color(0xFF161310),
    onSurface = Color(0xFFF4EAE4),
    surfaceContainer = Color(0xFF251F1B),
    surfaceContainerHigh = Color(0xFF302822),
    onSurfaceVariant = Color(0xFFD8C5BA),
    outline = Color(0xFFA38B7C),
    outlineVariant = Color(0xFF55463E),
)

private val Daylight = lightColorScheme(
    primary = Color(0xFF8A4219),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDDCA),
    onPrimaryContainer = Color(0xFF381605),
    background = Color(0xFFFFF8F3),
    onBackground = Color(0xFF261B15),
    surface = Color(0xFFFFF8F3),
    onSurface = Color(0xFF261B15),
    surfaceContainer = Color(0xFFF6EBE3),
    surfaceContainerHigh = Color(0xFFEFE1D6),
    onSurfaceVariant = Color(0xFF58443A),
    outline = Color(0xFF846C5F),
    outlineVariant = Color(0xFFD6C1B5),
)

@Composable
fun AuraLockTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Midnight else Daylight, content = content)
}
