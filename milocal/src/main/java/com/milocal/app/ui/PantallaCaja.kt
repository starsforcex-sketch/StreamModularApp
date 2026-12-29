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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milocal.app.datos.DiaConTotal
import com.milocal.app.datos.VentaAgrupada

/** Caja del día: lo vendido, separado por forma de pago, y todas las ventas de hoy. */
@Composable
fun PantallaCaja(estado: EstadoLocal) {
    var ventaAAnular by remember { mutableStateOf<VentaAgrupada?>(null) }
    var detalleHoy by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Caja de hoy",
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
            IconButton(onClick = { estado.compartirCierre() }) {
                Icon(Icons.Default.Share, contentDescription = "Compartir el cierre", tint = Color.White)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "total") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { detalleHoy = !detalleHoy },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        // El día bien grande: es lo primero que se mira al cerrar.
                        Text(
                            text = fechaLegible(java.time.LocalDate.now().toString()),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Total del día", fontSize = 13.sp)
                        Text(
                            text = precio(estado.resumenHoy.totalCentavos),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            DatoCaja("Efectivo", precio(estado.resumenHoy.efectivoCentavos), Modifier.weight(1f))
                            DatoCaja("Transferencia", precio(estado.resumenHoy.transferenciaCentavos), Modifier.weight(1f))
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        DatoCaja("Ventas", "${estado.resumenHoy.cantidadVentas}", Modifier.fillMaxWidth())
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (detalleHoy) "Ocultar detalle" else "Ver detalle (qué se vendió hoy)",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )

                        if (detalleHoy) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                            if (estado.ventasHoy.isEmpty()) {
                                Text(
                                    text = "Todavía no hay ventas hoy.",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = "Productos vendidos hoy",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                resumirProductos(estado.ventasHoy).forEach { (nombre, unidades, plata) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(nombre, modifier = Modifier.weight(1f), fontSize = 13.sp)
                                        Text(
                                            "x$unidades",
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            precio(plata),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "titulo") {
                Text(
                    text = "Ventas de hoy (${estado.ventasHoy.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp)
                )
            }

            if (estado.ventasHoy.isEmpty()) {
                item(key = "sinventas") {
                    Text(
                        "Todavía no hay ventas hoy. Buscá un producto en la pestaña Productos y tocá Agregar.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(4.dp)
                    )
                }
            } else {
                items(estado.ventasHoy, key = { it.grupo }) { venta ->
                    FilaVenta(venta, onAnular = { ventaAAnular = venta })
                }
            }

            if (estado.dias.isNotEmpty()) {
                item(key = "dias") {
                    Text(
                        text = "Días anteriores (tocar para ver qué se vendió)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp)
                    )
                }
                items(estado.dias, key = { it.dia }) { dia ->
                    FilaDia(
                        dia = dia,
                        abierto = estado.diaAbierto == dia.dia,
                        ventas = if (estado.diaAbierto == dia.dia) {
                            estado.ventasDelDiaAbierto
                        } else {
                            emptyList()
                        },
                        onTocar = { estado.alternarDia(dia.dia) }
                    )
                }
            }
        }
    }

    ventaAAnular?.let { venta ->
        AlertDialog(
            onDismissRequest = { ventaAAnular = null },
            title = { Text("¿Anular esta venta?") },
            text = {
                Text(
                    "${venta.resumen} — ${precio(venta.totalCentavos)}\n\n" +
                        venta.detalle + "\n\n" +
                        "El stock de todos esos productos vuelve a como estaba y la venta deja " +
                        "de contar en la caja."
                )
            },
            confirmButton = {
                Button(onClick = {
                    estado.anularVenta(venta)
                    ventaAAnular = null
                }) { Text("Anular") }
            },
            dismissButton = {
                TextButton(onClick = { ventaAAnular = null }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun DatoCaja(titulo: String, valor: String, modificador: Modifier = Modifier) {
    Column(modifier = modificador) {
        Text(titulo, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(valor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun FilaVenta(venta: VentaAgrupada, onAnular: () -> Unit) {
    var abierta by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = venta.lineas.size > 1) { abierta = !abierta },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = venta.resumen,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "${horaDe(venta.fechaMs)} · ${venta.pago.etiqueta} · ${venta.unidades} unidad(es)",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // Siempre hay una tercera línea: todas las tarjetas miden lo mismo.
                    Text(
                        text = if (venta.lineas.size > 1) {
                            if (abierta) {
                                "Tocar para ocultar el detalle"
                            } else {
                                "Tocar para ver los ${venta.lineas.size} productos"
                            }
                        } else {
                            "1 producto"
                        },
                        fontSize = 11.sp,
                        color = if (venta.lineas.size > 1) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = precio(venta.totalCentavos),
                        fontWeight = FontWeight.Bold,
                        color = if (venta.anulada) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    if (venta.anulada) {
                        Text("anulada", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                    } else {
                        TextButton(onClick = onAnular, contentPadding = PaddingValues(0.dp)) {
                            Text("Anular", fontSize = 12.sp)
                        }
                    }
                }
            }
            if (abierta && venta.lineas.size > 1) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                venta.lineas.forEach { linea ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(
                            "${linea.productoNombre} x${linea.cantidad}",
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(precio(linea.totalCentavos), fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/**
 * Un día cerrado: el total y, al tocarlo, qué productos se vendieron y por cuánto.
 * Es el resumen que se mira al final de la jornada.
 */
@Composable
private fun FilaDia(
    dia: DiaConTotal,
    abierto: Boolean,
    ventas: List<VentaAgrupada>,
    onTocar: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTocar),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = fechaLegible(dia.dia),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "${dia.cantidadVentas} venta(s)",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = precio(dia.totalCentavos),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (abierto) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                if (ventas.isEmpty()) {
                    Text(
                        "Cargando…",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "Productos vendidos",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    resumirProductos(ventas).forEach { (nombre, unidades, plata) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(nombre, modifier = Modifier.weight(1f), fontSize = 13.sp)
                            Text(
                                "x$unidades",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(precio(plata), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

/** Junta lo vendido en el día por producto: nombre, unidades y plata. */
private fun resumirProductos(ventas: List<VentaAgrupada>): List<Triple<String, Int, Long>> =
    ventas.flatMap { it.lineas }
        .groupBy { it.productoNombre }
        .map { (nombre, lineas) ->
            Triple(nombre, lineas.sumOf { it.cantidad }, lineas.sumOf { it.totalCentavos })
        }
        .sortedByDescending { it.third }

/** "2026-12-29" → "29/12/2026". */
private fun fechaLegible(iso: String): String = try {
    java.time.LocalDate.parse(iso).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
} catch (e: Exception) {
    iso
}
