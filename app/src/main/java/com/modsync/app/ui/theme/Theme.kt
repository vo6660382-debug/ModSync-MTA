package com.modsync.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Color(0xFF1B6B45),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA5F3C4),
    onPrimaryContainer = Color(0xFF00210F),
    secondary = Color(0xFF4E6355),
    tertiary = Color(0xFF3B6470),
    background = Color(0xFFF6FBF4),
    surface = Color(0xFFF6FBF4),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AD7A6),
    onPrimary = Color(0xFF00391F),
    primaryContainer = Color(0xFF00522F),
    onPrimaryContainer = Color(0xFFA5F3C4),
    secondary = Color(0xFFB5CCB9),
    tertiary = Color(0xFFA3CDDA),
    background = Color(0xFF101410),
    surface = Color(0xFF101410),
)

@Composable
fun ModSyncTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(colorScheme = colorScheme, content = content)
}
