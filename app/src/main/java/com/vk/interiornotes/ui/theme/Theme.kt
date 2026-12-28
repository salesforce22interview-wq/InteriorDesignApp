package com.vk.interiornotes.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val lightColors = lightColorScheme(
    primary = Color(0xFF1F3A5F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E4F5),
    onPrimaryContainer = Color(0xFF0B1F36),
    secondary = Color(0xFFE8590C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE3D1),
    onSecondaryContainer = Color(0xFF4A1C00),
    background = Color(0xFFF6F8FB),
    surface = Color(0xFFFFFFFF),
)

private val darkColors = darkColorScheme(
    primary = Color(0xFFA9C7EC),
    onPrimary = Color(0xFF0B1F36),
    primaryContainer = Color(0xFF2A4A70),
    onPrimaryContainer = Color(0xFFD6E4F5),
    secondary = Color(0xFFFFB68F),
    onSecondary = Color(0xFF4A1C00),
    secondaryContainer = Color(0xFF7A3510),
    onSecondaryContainer = Color(0xFFFFE3D1),
    background = Color(0xFF111418),
    onBackground = Color(0xFFE2E6EB),
    surface = Color(0xFF171B20),
    onSurface = Color(0xFFE2E6EB),
    surfaceVariant = Color(0xFF2B3138),
    onSurfaceVariant = Color(0xFFC1C8D0),
    outline = Color(0xFF8B939C),
    outlineVariant = Color(0xFF3F464E),
)

/** Follows the phone's dark / light (day) display setting. */
@Composable
fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) darkColors else lightColors, content = content)
}
