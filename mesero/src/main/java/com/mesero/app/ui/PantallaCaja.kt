package com.mesero.app.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mesero.app.datos.Pedido
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Caja del día: lo cobrado, por forma de pago, y el detalle de cada mesa. */
@Composable
fun PantallaCaja(estado: EstadoMesero) {
    var detalleHoy by remember { mutableStateOf(false) }
    var pedidoAbierto by remember { mutableStateOf<Long?>(null) }

    val hoy = SimpleDateFormat("EEEE d 'de' MMMM", Locale.forLanguageTag("es-HN"))
        .format(Date())
        .replaceFirstChar { it.uppercase() }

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
                    text = "Caja de hoy",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(text = hoy, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
            }
            IconButton(onClick = { estado.compartirCierre() }) {
                Icon(Icons.Default.Share, contentDescription = "Compartir el cierre", tint = Color.White)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 90.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Total del día", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = precio(estado.resumenHoy.totalCentavos),
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${estado.resumenHoy.mesasCerradas} mesas cobradas · " +
                                "${estado.resumenHoy.platosVendidos} platos",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniTotal("Efectivo", estado.resumenHoy.efectivoCentavos, Modifier.weight(1f))
                    MiniTotal("Transferencia", estado.resumenHoy.transferenciaCentavos, Modifier.weight(1f))
                    if (estado.resumenHoy.tarjetaCentavos > 0) {
                        MiniTotal("Tarjeta", estado.resumenHoy.tarjetaCentavos, Modifier.weight(1f))
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { detalleHoy = !detalleHoy }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Mesas cobradas de hoy", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(
                            if (detalleHoy) "Ocultar" else "Ver detalle",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (detalleHoy) {
                if (estado.pedidosHoy.isEmpty()) {
                    item {
                        Text(
                            "Todavía no se cobró ninguna mesa hoy.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
                items(estado.pedidosHoy, key = { "pedido-${it.id}" }) { pedido ->
                    FilaMesaCobrada(
                        pedido = pedido,
                        abierto = pedidoAbierto == pedido.id,
                        onTocar = { pedidoAbierto = if (pedidoAbierto == pedido.id) null else pedido.id }
                    )
                }
            }

            if (estado.platosVendidosHoy.isNotEmpty()) {
                item {
                    Text(
                        "Lo más vendido hoy",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                items(estado.platosVendidosHoy.take(6), key = { "plato-${it.nombre}" }) { plato ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(plato.nombre, modifier = Modifier.weight(1f), fontSize = 13.sp)
                        Text("${plato.unidades}×", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            precio(plato.totalCentavos),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (estado.dias.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            "Días anteriores",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                items(estado.dias, key = { "dia-${it.dia}" }) { dia ->
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.White, RoundedCornerShape(10.dp))
                                .clickable { estado.alternarDia(dia.dia) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fechaLegible(dia.dia),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "${dia.mesas} mesas",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(precio(dia.totalCentavos), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        if (estado.diaAbierto == dia.dia) {
                            Column(modifier = Modifier.padding(start = 12.dp, top = 6.dp)) {
                                if (estado.platosDelDia.isEmpty()) {
                                    Text(
                                        "Sin platos registrados.",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                estado.platosDelDia.forEach { plato ->
                                    Row(modifier = Modifier.padding(vertical = 2.dp)) {
                                        Text(
                                            "• ${plato.nombre}",
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text("${plato.unidades}×", fontSize = 12.sp)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(precio(plato.totalCentavos), fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniTotal(titulo: String, centavos: Long, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(titulo, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(precio(centavos), fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun FilaMesaCobrada(pedido: Pedido, abierto: Boolean, onTocar: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White, RoundedCornerShape(10.dp))
                .clickable { onTocar() }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Mesa ${pedido.mesaNumero}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    text = "${horaDe(pedido.cerradoMs ?: pedido.abiertoMs)} · " +
                        "${pedido.pago?.etiqueta ?: "Efectivo"} · ${pedido.unidades} platos",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(precio(pedido.totalCentavos), fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        if (abierto) {
            Column(modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 4.dp)) {
                pedido.lineas.forEach { linea ->
                    Row(modifier = Modifier.padding(vertical = 2.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${linea.cantidad} × ${linea.nombre}", fontSize = 12.sp)
                            if (linea.complementos.isNotEmpty()) {
                                Text(
                                    linea.textoComplementos,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            if (!linea.nota.isNullOrBlank()) {
                                Text(
                                    "“${linea.nota}”",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Text(precio(linea.totalCentavos), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
