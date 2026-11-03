package com.samsung.health.mysteps.presentation.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF245B50), onPrimary = Color.White,
    primaryContainer = Color(0xFFDDEDE5), onPrimaryContainer = Color(0xFF163D34),
    secondary = Color(0xFF625B7B), secondaryContainer = Color(0xFFECE8F4), onSecondaryContainer = Color(0xFF39334C),
    background = Color(0xFFF7F8F4), onBackground = Color(0xFF202C27),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF202C27),
    surfaceVariant = Color(0xFFEDF1EB), onSurfaceVariant = Color(0xFF536159),
    outline = Color(0xFF737E77), outlineVariant = Color(0xFFD7DED6),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFA6D4BF), onPrimary = Color(0xFF12392D),
    primaryContainer = Color(0xFF244D3E), onPrimaryContainer = Color(0xFFD0EDDD),
    secondary = Color(0xFFCCC2E2), secondaryContainer = Color(0xFF413A53), onSecondaryContainer = Color(0xFFE8DFF8),
    background = Color(0xFF141C18), onBackground = Color(0xFFE2EAE3),
    surface = Color(0xFF1D2821), onSurface = Color(0xFFE2EAE3),
    surfaceVariant = Color(0xFF2D3A31), onSurfaceVariant = Color(0xFFBFCCC1),
    outline = Color(0xFF89988D), outlineVariant = Color(0xFF3D4C41),
)

@Composable
fun PhoneAppTheme(darkTheme: Boolean = isSystemInDarkTheme(), dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) Dark else Light, typography = Typography, content = content)
}
