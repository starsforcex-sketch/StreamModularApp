package com.milocal.app.ui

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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milocal.app.datos.FilaStock
import com.milocal.app.datos.Respaldo

/**
 * Pestaña Stock: el dinero total, las ventas registradas y, producto por producto,
 * cuántas unidades se registraron, cuántas se vendieron y cuántas quedan.
 */
@Composable
fun PantallaStock(estado: EstadoLocal, onAbrir: (com.milocal.app.datos.Producto) -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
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

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // ------------------------------------------------------- dinero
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

            item(key = "respaldo") { TarjetaRespaldo(estado) }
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
                // Tres números: registradas, vendidas y quedan.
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

/**
 * Copia de seguridad en un archivo del teléfono: los productos con su foto y las ventas.
 * Si se borra la app, se restaura desde este archivo y no hay que cargar nada de nuevo.
 */
@Composable
private fun TarjetaRespaldo(estado: EstadoLocal) {
    val contexto = LocalContext.current
    var jsonPendiente by remember { mutableStateOf<String?>(null) }

    val guardar = rememberLauncherForActivityResult(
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
            if (guardado) "Copia guardada. Guardala también fuera del teléfono." else "No pude guardar la copia"
        )
    }

    val abrir = rememberLauncherForActivityResult(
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

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Copia de seguridad",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Guarda todos los productos (con foto) y las ventas en un archivo del " +
                    "teléfono. Si borrás la app, restaurás ese archivo y no tenés que cargar nada otra vez.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    estado.generarRespaldo { json ->
                        if (json != null) {
                            jsonPendiente = json
                            guardar.launch(Respaldo.nombreArchivo())
                        }
                    }
                }) { Text("Guardar copia") }
                OutlinedButton(onClick = {
                    abrir.launch(arrayOf("application/json"))
                }) { Text("Restaurar") }
            }
        }
    }
}
