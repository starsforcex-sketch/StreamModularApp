package com.mesero.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mesero.app.datos.Complemento
import com.mesero.app.datos.FormaPago
import com.mesero.app.datos.LineaPedido
import com.mesero.app.datos.Plato
import com.mesero.app.datos.RestoDb

/**
 * El pedido de una mesa: lo que se pidió, cuánto va, los complementos y la nota.
 * Abajo, "Agregar plato" y "Cobrar la mesa".
 */
@Composable
fun PantallaPedido(estado: EstadoMesero) {
    val mesa = estado.mesaActual ?: return
    val pedido = estado.pedidoActual
    val lineas = pedido?.lineas ?: emptyList()
    val total = pedido?.totalCentavos ?: 0L

    var selectorAbierto by remember { mutableStateOf(false) }
    var platoElegido by remember { mutableStateOf<Plato?>(null) }
    var cobrando by remember { mutableStateOf(false) }

    BackHandler {
        if (selectorAbierto) selectorAbierto = false else estado.salirDeMesa()
    }

    // El selector del menú ocupa toda la pantalla: así se ve la lista completa.
    if (selectorAbierto) {
        SelectorDePlatos(
            estado = estado,
            onCerrar = { selectorAbierto = false },
            onElegir = { plato ->
                selectorAbierto = false
                platoElegido = plato
            }
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(start = 2.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { estado.salirDeMesa() }) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Volver a las mesas", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Mesa ${mesa.numero}",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${lineas.size} platos · ${tiempoAbierto(mesa.abiertaMs)}",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp
                )
            }
            Text(
                text = precio(total),
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (lineas.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "La mesa está abierta",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Tocá \"Agregar plato\" para empezar el pedido.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(lineas) { linea ->
                    FilaLinea(
                        linea = linea,
                        onMenos = { estado.cambiarCantidad(linea, -1) },
                        onMas = { estado.cambiarCantidad(linea, 1) },
                        onQuitar = { estado.quitarLinea(linea) }
                    )
                }
            }
        }

        Surface(shadowElevation = 8.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { selectorAbierto = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Agregar plato")
                }
                Button(
                    onClick = {
                        if (lineas.isEmpty()) estado.anotarPedidoVacio() else cobrando = true
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cobrar ${precio(total)}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }

    platoElegido?.let { plato ->
        DialogoAgregarPlato(
            plato = plato,
            complementos = estado.complementos,
            onCerrar = { platoElegido = null },
            onAgregar = { cantidad, extras, nota ->
                estado.agregarAlPedido(plato, cantidad, extras, nota) { platoElegido = null }
            }
        )
    }

    if (cobrando) {
        DialogoCobro(
            mesaNumero = mesa.numero,
            totalCentavos = total,
            onCerrar = { cobrando = false },
            onCobrar = { pago ->
                cobrando = false
                estado.cobrarMesa(pago)
            }
        )
    }
}

@Composable
private fun FilaLinea(
    linea: LineaPedido,
    onMenos: () -> Unit,
    onMas: () -> Unit,
    onQuitar: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${linea.cantidad} × ${linea.nombre}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                if (linea.complementos.isNotEmpty()) {
                    Text(
                        text = linea.textoComplementos,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (!linea.nota.isNullOrBlank()) {
                    Text(
                        text = "“${linea.nota}”",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = "${precio(linea.totalCentavos)} · c/u ${precio(linea.precioConExtras)}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onMenos, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.Remove, contentDescription = "Quitar uno", modifier = Modifier.size(18.dp))
            }
            Text(
                text = "${linea.cantidad}",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                modifier = Modifier.width(22.dp),
                textAlign = TextAlign.Center
            )
            IconButton(onClick = onMas, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.Add, contentDescription = "Agregar uno", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onQuitar, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Borrar del pedido",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/** Lista del menú para elegir qué agregar a la mesa. */
@Composable
private fun SelectorDePlatos(
    estado: EstadoMesero,
    onCerrar: () -> Unit,
    onElegir: (Plato) -> Unit
) {
    var texto by remember { mutableStateOf("") }
    var categoria by remember { mutableStateOf<String?>(null) }

    val buscado = RestoDb.buscable(texto)
    val visibles = estado.platos.filter { plato ->
        val okCategoria = categoria == null || plato.categoria == categoria
        val okTexto = buscado.isEmpty() || RestoDb.buscable(plato.nombre).contains(buscado)
        okCategoria && okTexto
    }

    BackHandler { onCerrar() }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Agregar plato",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onCerrar) {
                Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
            }
        }

        OutlinedTextField(
            value = texto,
            onValueChange = { texto = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            placeholder = { Text("Buscar plato (ej. pollo, sopa…)") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                AssistChip(
                    onClick = { categoria = null },
                    label = { Text(if (categoria == null) "• Todas" else "Todas") }
                )
            }
            items(estado.categorias) { nombre ->
                AssistChip(
                    onClick = { categoria = nombre },
                    label = { Text(if (categoria == nombre) "• $nombre" else nombre) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(visibles) { plato ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FotoPlato(
                            ruta = plato.foto,
                            modificador = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(plato.nombre, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            if (!plato.categoria.isNullOrBlank()) {
                                Text(
                                    plato.categoria ?: "",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                precio(plato.precioCentavos),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Button(onClick = { onElegir(plato) }) { Text("Agregar") }
                    }
                }
            }
            if (visibles.isEmpty()) {
                item {
                    Text(
                        "No hay platos con esa búsqueda.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}

/** Cantidad, complementos y nota antes de mandar el plato a la mesa. */
@Composable
private fun DialogoAgregarPlato(
    plato: Plato,
    complementos: List<Complemento>,
    onCerrar: () -> Unit,
    onAgregar: (Int, List<Complemento>, String?) -> Unit
) {
    var cantidad by remember { mutableStateOf(1) }
    var elegidos by remember { mutableStateOf(emptyList<Long>()) }
    var nota by remember { mutableStateOf("") }

    val extras = complementos.filter { elegidos.contains(it.id) }
    val unitario = plato.precioCentavos + extras.sumOf { it.precioCentavos }

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(plato.nombre, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    text = "Precio: ${precio(plato.precioCentavos)}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Cantidad", modifier = Modifier.weight(1f), fontSize = 13.sp)
                    IconButton(onClick = { if (cantidad > 1) cantidad-- }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Remove, contentDescription = "Menos", modifier = Modifier.size(16.dp))
                    }
                    Text(
                        "$cantidad",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier.width(26.dp),
                        textAlign = TextAlign.Center
                    )
                    IconButton(onClick = { cantidad++ }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Add, contentDescription = "Más", modifier = Modifier.size(16.dp))
                    }
                }

                if (complementos.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Text("Complementos", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    complementos.forEach { extra ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    elegidos = if (elegidos.contains(extra.id)) {
                                        elegidos - extra.id
                                    } else {
                                        elegidos + extra.id
                                    }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = elegidos.contains(extra.id),
                                onClick = {
                                    elegidos = if (elegidos.contains(extra.id)) {
                                        elegidos - extra.id
                                    } else {
                                        elegidos + extra.id
                                    }
                                },
                                label = { Text(extra.nombre, fontSize = 12.sp) }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "+ ${precio(extra.precioCentavos)}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = nota,
                    onValueChange = { nota = it },
                    label = { Text("Nota (sin cebolla, bien cocido…)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Total: ${precio(unitario * cantidad)}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(onClick = { onAgregar(cantidad, extras, nota) }) { Text("Agregar al pedido") }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } }
    )
}

/** Cerrar la mesa: se elige cómo pagó y queda en la caja del día. */
@Composable
private fun DialogoCobro(
    mesaNumero: Int,
    totalCentavos: Long,
    onCerrar: () -> Unit,
    onCobrar: (FormaPago) -> Unit
) {
    var pago by remember { mutableStateOf(FormaPago.EFECTIVO) }

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Cobrar mesa $mesaNumero", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    text = precio(totalCentavos),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text("¿Cómo pagó?", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(6.dp))
                FormaPago.entries.forEach { forma ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { pago = forma }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = pago == forma,
                            onClick = { pago = forma },
                            label = { Text(forma.etiqueta) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onCobrar(pago) }) { Text("Cobrar y liberar la mesa") }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Seguir con el pedido") } }
    )
}

/** Campo de precio usado en los formularios del menú. */
@Composable
fun CampoPrecio(valor: String, onCambio: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = valor,
        onValueChange = onCambio,
        modifier = modifier,
        label = { Text("Precio") },
        prefix = { Text("L ") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true
    )
}
