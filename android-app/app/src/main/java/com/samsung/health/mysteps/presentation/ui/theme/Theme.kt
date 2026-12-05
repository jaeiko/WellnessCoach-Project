package com.samsung.health.mysteps.presentation.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF34594B), onPrimary = Color.White,
    primaryContainer = Color(0xFFE5ECDE), onPrimaryContainer = Color(0xFF263E32),
    secondary = Color(0xFF73634D), secondaryContainer = Color(0xFFF1E9DB), onSecondaryContainer = Color(0xFF443A2C),
    background = Color(0xFFFAF8F3), onBackground = Color(0xFF272B25),
    surface = Color(0xFFFDF8FF), onSurface = Color(0xFF272B25),
    surfaceVariant = Color(0xFFF0EEE7), onSurfaceVariant = Color(0xFF595D52),
    outline = Color(0xFF737E77), outlineVariant = Color(0xFFDDDAD1),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFA6D4BF), onPrimary = Color(0xFF12392D),
    primaryContainer = Color(0xFF244D3E), onPrimaryContainer = Color(0xFFD0EDDD),
    secondary = Color(0xFFD2C3A6), secondaryContainer = Color(0xFF4B4233), onSecondaryContainer = Color(0xFFF1E5D0),
    background = Color(0xFF1B1E19), onBackground = Color(0xFFE2EAE3),
    surface = Color(0xFF252922), onSurface = Color(0xFFE2EAE3),
    surfaceVariant = Color(0xFF2D3A31), onSurfaceVariant = Color(0xFFBFCCC1),
    outline = Color(0xFF89988D), outlineVariant = Color(0xFF3D4C41),
)

@Composable
fun PhoneAppTheme(darkTheme: Boolean = isSystemInDarkTheme(), dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) Dark else Light, typography = Typography, content = content)
}
