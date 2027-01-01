package com.mesero.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Vino y mostaza: se diferencia de Mi Local y no encandila en el salón. */
private val Colores = lightColorScheme(
    primary = Color(0xFF6B1D1D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF3DEDE),
    onPrimaryContainer = Color(0xFF3A0C0C),
    secondary = Color(0xFF8A6D1F),
    onSecondary = Color.White,
    background = Color(0xFFFFFBF7),
    onBackground = Color(0xFF1F1F1F),
    surface = Color.White,
    onSurface = Color(0xFF1F1F1F),
    surfaceVariant = Color(0xFFF2EDE6),
    onSurfaceVariant = Color(0xFF5A554B),
    error = Color(0xFFB3261E),
    onError = Color.White
)

@Composable
fun TemaMesero(contenido: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colores, content = contenido)
}
