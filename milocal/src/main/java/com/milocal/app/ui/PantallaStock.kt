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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milocal.app.datos.FilaStock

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

            // ------------------------------------------------------ divisiones
            item(key = "unidades") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Unidades",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            DatoGrande(
                                titulo = "Vendidas",
                                valor = "${estado.historicos.unidadesVendidas}",
                                modificador = Modifier.weight(1f)
                            )
                            DatoGrande(
                                titulo = "En stock",
                                valor = "${estado.historicos.unidadesEnStock}",
                                modificador = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            DatoGrande(
                                titulo = "Productos cargados",
                                valor = "${estado.filasStock.size}",
                                modificador = Modifier.weight(1f)
                            )
                            DatoGrande(
                                titulo = "Valor del inventario",
                                valor = precio(estado.historicos.valorInventarioCentavos),
                                modificador = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item(key = "titulo-inventario") {
                Text(
                    text = "Inventario por producto",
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
private fun DatoGrande(titulo: String, valor: String, modificador: Modifier = Modifier) {
    Column(modifier = modificador) {
        Text(titulo, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(valor, fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
