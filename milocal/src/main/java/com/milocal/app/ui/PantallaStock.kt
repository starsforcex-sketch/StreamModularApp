package com.milocal.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milocal.app.datos.FilaStock
import com.milocal.app.datos.Respaldo

/**
 * Pestaña Stock: el dinero vendido en total y, producto por producto, cuántas unidades
 * se registraron, cuántas se vendieron y cuántas quedan.
 *
 * Arriba a la derecha está el menú de la copia de seguridad (guardar / restaurar).
 */
@Composable
fun PantallaStock(estado: EstadoLocal, onAbrir: (com.milocal.app.datos.Producto) -> Unit) {
    val contexto = LocalContext.current
    var jsonPendiente by remember { mutableStateOf<String?>(null) }
    var menuAbierto by remember { mutableStateOf(false) }

    // Guardar: se arma el JSON y se abre el selector de Android para elegir dónde va.
    val guardarCopia = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = jsonPendiente
        jsonPendiente = null
        if (uri == null || json == null) return@rememberLauncherForActivityResult
        val guardado = runCatching {
            contexto.contentResolver.openOutputStream(uri)?.use { salida ->
                salida.write(json.toByteArray())
            }
        }.isSuccess
        estado.notificar(
            if (guardado) {
                "Copia guardada. Conviene mandarla también fuera del teléfono."
            } else {
                "No pude guardar la copia"
            }
        )
    }

    // Restaurar: se elige el archivo y se cargan los productos de nuevo.
    val restaurarCopia = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val texto = runCatching {
            contexto.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (texto == null) {
            estado.notificar("No pude leer ese archivo")
        } else {
            estado.restaurarRespaldo(texto)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Stock y ventas",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = estado.nombreLocal,
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp
                )
            }
            // El botón de la copia de seguridad: un toque y salen las dos opciones.
            IconButton(onClick = { menuAbierto = true }) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "Copia de seguridad",
                    tint = Color.White
                )
            }
            DropdownMenu(
                expanded = menuAbierto,
                onDismissRequest = { menuAbierto = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Guardar copia de seguridad") },
                    onClick = {
                        menuAbierto = false
                        estado.generarRespaldo { json ->
                            if (json != null) {
                                jsonPendiente = json
                                guardarCopia.launch(Respaldo.nombreArchivo())
                            }
                        }
                    }
                )
                DropdownMenuItem(
                    text = { Text("Restaurar copia") },
                    onClick = {
                        menuAbierto = false
                        restaurarCopia.launch(arrayOf("application/json"))
                    }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "dinero") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Dinero vendido en total", fontSize = 13.sp)
                        Text(
                            text = precio(estado.historicos.dineroCentavos),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${estado.historicos.ventas} venta(s) registrada(s)",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            item(key = "titulo-inventario") {
                Text(
                    text = "Inventario por producto (${estado.filasStock.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 10.dp)
                )
            }

            if (estado.filasStock.isEmpty()) {
                item(key = "vacio-stock") {
                    Text(
                        "Todavía no hay productos. Cargalos desde la pestaña Productos.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(4.dp)
                    )
                }
            } else {
                items(estado.filasStock, key = { it.producto.id }) { fila ->
                    FilaStockCard(fila = fila, onAbrir = { onAbrir(fila.producto) })
                }
            }
        }
    }
}

@Composable
private fun FilaStockCard(fila: FilaStock, onAbrir: () -> Unit) {
    val producto = fila.producto
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onAbrir),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FotoProducto(producto.foto, Modifier.size(44.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = producto.nombre,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = precio(producto.precioCentavos),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(textoBoton(fila), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (producto.controlaStock) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    MiniNumero("Registradas", "${fila.registradas}", Modifier.weight(1f))
                    MiniNumero("Vendidas", "${fila.vendidas}", Modifier.weight(1f))
                    MiniNumero(
                        "Quedan",
                        "${fila.quedan}",
                        Modifier.weight(1f),
                        resaltar = producto.porAgotarse || producto.agotado
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { fila.avance },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            } else {
                Row(modifier = Modifier.fillMaxWidth()) {
                    MiniNumero("Vendidas", "${fila.vendidas}", Modifier.weight(1f))
                    Text(
                        "Sin control de stock",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(2f)
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniNumero(
    titulo: String,
    valor: String,
    modificador: Modifier = Modifier,
    resaltar: Boolean = false
) {
    Column(modifier = modificador) {
        Text(titulo, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = valor,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = if (resaltar) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun textoBoton(fila: FilaStock): String =
    when {
        !fila.producto.controlaStock -> "Ver"
        fila.quedan <= 0 -> "Agotado"
        else -> "Quedan ${fila.quedan}"
    }
