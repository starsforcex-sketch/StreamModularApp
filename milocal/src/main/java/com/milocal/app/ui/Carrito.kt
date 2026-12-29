package com.milocal.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milocal.app.datos.Dinero
import com.milocal.app.datos.FormaPago
import com.milocal.app.datos.ItemCarrito

/** Billetes con los que se suele pagar: un toque y ya queda el "paga con". */
private val BILLETES = listOf(20_00L, 50_00L, 100_00L, 200_00L, 500_00L)

@Composable
private fun BotonBillete(centavos: Long, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
    ) { Text("${centavos / 100}", fontSize = 12.sp) }
}

/**
 * Barra fija abajo mientras hay algo en la venta: se ve el total que va sumando sin
 * tener que abrir nada.
 */
@Composable
fun BarraCarrito(unidades: Int, totalCentavos: Long, onAbrir: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (unidades == 1) "1 artículo en la venta" else "$unidades artículos en la venta",
                    fontSize = 12.sp
                )
                Text(
                    text = precio(totalCentavos),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Button(onClick = onAbrir) { Text("Ver y cobrar") }
        }
    }
}

/**
 * La venta que se está armando: cantidades, total, forma de pago y —cuando es en
 * efectivo— con cuánto paga el cliente y cuánto hay que devolverle.
 */
@Composable
fun DialogoCarrito(
    items: List<ItemCarrito>,
    onCerrar: () -> Unit,
    onCantidad: (Long, Int) -> Unit,
    onQuitar: (Long) -> Unit,
    onVaciar: () -> Unit,
    onCobrar: (FormaPago, Long?) -> Unit
) {
    var pago by remember { mutableStateOf(FormaPago.EFECTIVO) }
    var pagaConTexto by remember { mutableStateOf("") }

    val total = items.sumOf { it.totalCentavos }
    val unidades = items.sumOf { it.cantidad }
    val pagaCon = Dinero.aCentavos(pagaConTexto)
    val cambio = if (pagaCon != null && pagaCon >= total) pagaCon - total else null
    val falta = if (pagaCon != null && pagaCon < total) total - pagaCon else null
    val puedeCobrar = items.isNotEmpty() && (pago != FormaPago.EFECTIVO || falta == null)

    AlertDialog(
        onDismissRequest = onCerrar,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Vuelve a la lista de productos sin perder lo que ya está en la venta.
                IconButton(onClick = onCerrar, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Default.ArrowBack,
                        contentDescription = "Volver a los productos",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text("Venta actual")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (items.isEmpty()) {
                    Text(
                        "Todavía no agregaste nada. Buscá un producto y toca \"Agregar\".",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    items.forEach { item ->
                        FilaCarrito(
                            item = item,
                            onCantidad = { delta -> onCantidad(item.productoId, delta) },
                            onQuitar = { onQuitar(item.productoId) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onVaciar) { Text("Vaciar la venta", fontSize = 12.sp) }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Text("Forma de pago", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormaPago.entries.forEach { forma ->
                        FilterChip(
                            selected = pago == forma,
                            onClick = { pago = forma },
                            label = { Text(forma.etiqueta) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (unidades == 1) "Total (1 unidad)" else "Total ($unidades unidades)",
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = precio(total),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Sólo tiene sentido cuando pagan en efectivo.
                if (pago == FormaPago.EFECTIVO && items.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pagaConTexto,
                        onValueChange = { pagaConTexto = it },
                        label = { Text("Paga con (L)") },
                        placeholder = { Text(Dinero.aTexto(total)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { pagaConTexto = "" },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("Justo", fontSize = 12.sp) }
                            BILLETES.take(2).forEach { billete ->
                                BotonBillete(billete) { pagaConTexto = Dinero.aTexto(billete) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BILLETES.drop(2).forEach { billete ->
                                BotonBillete(billete) { pagaConTexto = Dinero.aTexto(billete) }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    when {
                        falta != null -> Text(
                            text = "Falta ${precio(falta)}",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        cambio != null -> Text(
                            text = if (cambio == 0L) "Pago justo, sin cambio" else "Cambio: ${precio(cambio)}",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                        else -> Text(
                            text = "Escribí con cuánto paga para calcular el cambio.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCobrar(pago, cambio) },
                enabled = puedeCobrar
            ) { Text("Cobrar ${precio(total)}") }
        },
        dismissButton = {
            TextButton(onClick = onCerrar) {
                Icon(
                    Icons.Default.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Seguir agregando")
            }
        }
    )
}

@Composable
private fun FilaCarrito(item: ItemCarrito, onCantidad: (Int) -> Unit, onQuitar: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.nombre,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${precio(item.precioCentavos)} c/u",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedButton(
            onClick = { onCantidad(-1) },
            modifier = Modifier.size(34.dp),
            contentPadding = PaddingValues(0.dp)
        ) { Text("−", fontSize = 16.sp) }
        Text(
            text = "${item.cantidad}",
            modifier = Modifier.width(30.dp),
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
        )
        OutlinedButton(
            onClick = { onCantidad(1) },
            modifier = Modifier.size(34.dp),
            contentPadding = PaddingValues(0.dp)
        ) { Text("+", fontSize = 16.sp) }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = precio(item.totalCentavos),
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            modifier = Modifier.width(66.dp),
            textAlign = TextAlign.End
        )
        IconButton(onClick = onQuitar, modifier = Modifier.size(28.dp)) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Quitar",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
