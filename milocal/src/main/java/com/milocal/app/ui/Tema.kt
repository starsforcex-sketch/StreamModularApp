package com.milocal.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Verde de local + papel crema: se lee bien con luz de día y no encandila. */
private val Colores = lightColorScheme(
    primary = Color(0xFF1B4332),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E8DF),
    onPrimaryContainer = Color(0xFF0B2318),
    secondary = Color(0xFF8A5A2B),
    onSecondary = Color.White,
    background = Color(0xFFFFFDF8),
    onBackground = Color(0xFF1F1F1F),
    surface = Color.White,
    onSurface = Color(0xFF1F1F1F),
    surfaceVariant = Color(0xFFF1EDE4),
    onSurfaceVariant = Color(0xFF5A554B),
    error = Color(0xFFB3261E),
    onError = Color.White
)

@Composable
fun TemaMilocal(contenido: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colores, content = contenido)
}
