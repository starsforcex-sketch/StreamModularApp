package com.mesero.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mesero.app.datos.Dinero
import com.mesero.app.datos.Mesa
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Foto del plato; si no tiene, queda un ícono sobre un fondo suave. */
@Composable
fun FotoPlato(ruta: String?, modificador: Modifier = Modifier) {
    Box(
        modificador
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFEDE7DF)),
        contentAlignment = Alignment.Center
    ) {
        if (!ruta.isNullOrBlank() && File(ruta).exists()) {
            AsyncImage(
                model = File(ruta),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.Place,
                contentDescription = null,
                tint = Color(0xFF9C9484)
            )
        }
    }
}

/** "L 1,234.50" */
fun precio(centavos: Long): String = Dinero.formatear(centavos)

fun horaDe(ms: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))

fun fechaLegible(iso: String): String = try {
    java.time.LocalDate.parse(iso).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
} catch (e: Exception) {
    iso
}

/** "hace 12 min" para saber cuánto lleva sentada la mesa. */
fun tiempoAbierto(desdeMs: Long?): String {
    if (desdeMs == null) return ""
    val minutos = (System.currentTimeMillis() - desdeMs) / 60000
    return when {
        minutos < 1 -> "recién abierta"
        minutos < 60 -> "hace ${minutos} min"
        else -> "hace ${minutos / 60} h ${minutos % 60} min"
    }
}

@Composable
fun EtiquetaMesa(mesa: Mesa, modifier: Modifier = Modifier) {
    Text(
        text = if (mesa.ocupada) "Ocupada" else "Libre",
        color = if (mesa.ocupada) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = if (mesa.ocupada) FontWeight.Bold else FontWeight.Normal,
        modifier = modifier
    )
}
