package com.auraband.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Colours that mean something in this app (not decoration): they are the same in light and dark. */
object StatusColors {
    val Ok = Color(0xFF1E8E4E)        // protected / sent
    val Info = Color(0xFF2F5BD6)      // searching / connecting
    val Warn = Color(0xFFD97706)      // pending / reconnecting
    val Alert = Color(0xFFC62828)     // alert
    val Idle = Color(0xFF5F6675)      // not connected
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF2F3E9E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE1FF),
    onPrimaryContainer = Color(0xFF0A1450),
    secondary = Color(0xFF5B6178),
    secondaryContainer = Color(0xFFE0E2F4),
    onSecondaryContainer = Color(0xFF181B2C),
    tertiaryContainer = Color(0xFFFFE9C2),
    onTertiaryContainer = Color(0xFF3B2600),
    background = Color(0xFFF6F7FB),
    surface = Color(0xFFF6F7FB),
    surfaceVariant = Color(0xFFE6E8F2),
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEFF0F7),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB9C3FF),
    onPrimary = Color(0xFF0E1C6E),
    primaryContainer = Color(0xFF2B3A8A),
    onPrimaryContainer = Color(0xFFDDE1FF),
    secondary = Color(0xFFC3C6DC),
    secondaryContainer = Color(0xFF2C3045),
    onSecondaryContainer = Color(0xFFE0E2F4),
    tertiaryContainer = Color(0xFF5C3F00),
    onTertiaryContainer = Color(0xFFFFE9C2),
    background = Color(0xFF12141C),
    surface = Color(0xFF12141C),
    surfaceVariant = Color(0xFF2A2D3A),
    surfaceContainerLow = Color(0xFF1A1D27),
    surfaceContainer = Color(0xFF1F2230),
    errorContainer = Color(0xFF7A1C17),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AuraShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
)

@Composable
fun AuraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = AuraShapes,
        content = content,
    )
}
