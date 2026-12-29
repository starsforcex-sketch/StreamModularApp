package com.milocal.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ShoppingCart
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
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.milocal.app.datos.Producto
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Foto del producto; si no tiene, queda el ícono de bolsa sobre un fondo suave. */
@Composable
fun FotoProducto(ruta: String?, modificador: Modifier = Modifier) {
    Box(
        modificador
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFEDE8DE)),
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
                imageVector = Icons.Default.ShoppingCart,
                contentDescription = null,
                tint = Color(0xFF9C9484)
            )
        }
    }
}

/** "Quedan 8" en gris, "Quedan 2" en ámbar y "Agotado" en rojo. */
@Composable
fun TextoStock(producto: Producto, modificador: Modifier = Modifier) {
    val color = when {
        producto.agotado -> MaterialTheme.colorScheme.error
        producto.porAgotarse -> Color(0xFFB26A00)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text = producto.textoStock,
        color = color,
        fontSize = 12.sp,
        fontWeight = if (producto.agotado) FontWeight.Bold else FontWeight.Normal,
        modifier = modificador
    )
}

fun horaDe(ms: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))

/** "L 1,234.50" con separador de miles: en el local se lee de un vistazo. */
fun precio(centavos: Long): String = com.milocal.app.datos.Dinero.formatear(centavos)
