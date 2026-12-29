package com.milocal.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milocal.app.datos.Dinero
import com.milocal.app.datos.Movimiento
import com.milocal.app.datos.Producto
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ficha del producto: sirve para cargar uno nuevo (foto → nombre → precio) y para
 * editar el que ya existe, incluido el stock.
 */
@Composable
fun PantallaFicha(
    estado: EstadoLocal,
    original: Producto?,
    onCerrar: () -> Unit
) {
    val contexto = LocalContext.current

    var nombre by remember { mutableStateOf(original?.nombre ?: "") }
    var precioTexto by remember {
        mutableStateOf(original?.let { Dinero.aTexto(it.precioCentavos) } ?: "")
    }
    var stockTexto by remember { mutableStateOf((original?.stock ?: 0).toString()) }
    var controlaStock by remember { mutableStateOf(original?.controlaStock ?: true) }
    var minimoTexto by remember { mutableStateOf((original?.minimo ?: 0).toString()) }
    var rutaFoto by remember { mutableStateOf(original?.foto) }
    var categoria by remember { mutableStateOf(original?.categoria ?: "") }
    var escribiendoCategoria by remember {
        mutableStateOf(original?.categoria?.let { it.isNotBlank() && it !in estado.categorias } == true)
    }

    var error by remember { mutableStateOf<String?>(null) }
    var eligiendoFoto by remember { mutableStateOf(false) }
    var confirmarBorrado by remember { mutableStateOf(false) }
    var guardando by remember { mutableStateOf(false) }
    var uriTemporal by remember { mutableStateOf<Uri?>(null) }

    // El producto que se muestra sale del catálogo en memoria: así, al tocar +1 o -1,
    // los números de la ficha se actualizan solos.
    val vivo = estado.todos.firstOrNull { it.id == original?.id } ?: original

    LaunchedEffect(original?.id) { estado.cargarMovimientos(original?.id ?: 0L) }

    fun mover(delta: Int) {
        val actual = vivo ?: return
        estado.moverStock(actual, delta)
        stockTexto = (actual.stock + delta).coerceAtLeast(0).toString()
    }

    val camara = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { exito ->
        val uri = uriTemporal
        if (exito && uri != null) {
            val ruta = Fotos.guardar(contexto, uri)
            if (ruta != null) {
                Fotos.borrar(rutaFoto)
                rutaFoto = ruta
            }
        }
    }
    val galeria = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val ruta = Fotos.guardar(contexto, uri)
            if (ruta != null) {
                Fotos.borrar(rutaFoto)
                rutaFoto = ruta
            }
        }
    }

    fun guardar() {
        val centavos = Dinero.aCentavos(precioTexto)
        if (centavos == null) {
            error = "Escribí el precio (sólo números, por ejemplo 25.50)"
            return
        }
        val producto = Producto(
            id = original?.id ?: 0L,
            nombre = nombre,
            precioCentavos = centavos,
            stock = stockTexto.toIntOrNull() ?: 0,
            controlaStock = controlaStock,
            foto = rutaFoto,
            vendidos = original?.vendidos ?: 0,
            minimo = minimoTexto.toIntOrNull() ?: 0,
            categoria = categoria.trim().ifEmpty { null }
        )
        guardando = true
        error = null
        estado.guardarProducto(producto) { fallo ->
            guardando = false
            if (fallo == null) onCerrar() else error = fallo
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Barra de arriba con la vuelta atrás.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCerrar) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Volver", tint = Color.White)
            }
            Text(
                text = if (original == null) "Nuevo producto" else "Editar producto",
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // ---------------------------------------------------------- foto
            Row(verticalAlignment = Alignment.CenterVertically) {
                FotoProducto(rutaFoto, Modifier.size(96.dp))
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text("Foto del producto", fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { eligiendoFoto = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("Poner foto", fontSize = 13.sp) }
                        if (!rutaFoto.isNullOrBlank()) {
                            TextButton(onClick = {
                                Fotos.borrar(rutaFoto)
                                rutaFoto = null
                            }) { Text("Quitar", fontSize = 13.sp) }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // -------------------------------------------------------- nombre
            OutlinedTextField(
                value = nombre,
                onValueChange = { nombre = it },
                label = { Text("Nombre del producto") },
                placeholder = { Text("Ej: Arroz 5 lb") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            // -------------------------------------------------------- precio
            OutlinedTextField(
                value = precioTexto,
                onValueChange = { precioTexto = it },
                label = { Text("Precio (L)") },
                placeholder = { Text("Ej: 25.50") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            // --------------------------------------------------------- stock
            OutlinedTextField(
                value = stockTexto,
                onValueChange = { stockTexto = it },
                label = { Text(if (original == null) "Cantidad que tenés (stock)" else "Stock actual") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                enabled = controlaStock
            )

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Llevar control de stock", fontWeight = FontWeight.Medium)
                    Text(
                        "Si lo apagás, se vende sin descontar unidades.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = controlaStock, onCheckedChange = { controlaStock = it })
            }

            if (controlaStock) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = minimoTexto,
                    onValueChange = { minimoTexto = it },
                    label = { Text("Avisar cuando queden menos de… (opcional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // ------------------------------------------------------ categoría
            Spacer(modifier = Modifier.height(16.dp))
            Text("Categoría", fontWeight = FontWeight.SemiBold)
            Text(
                "Sirve para agrupar los productos en el inicio (por ejemplo: Bebidas).",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))

            estado.categorias.chunked(3).forEach { fila ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    fila.forEach { guardada ->
                        FilterChip(
                            selected = !escribiendoCategoria && categoria == guardada,
                            onClick = {
                                categoria = guardada
                                escribiendoCategoria = false
                            },
                            label = {
                                Text(guardada, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(3 - fila.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = escribiendoCategoria,
                    onClick = {
                        escribiendoCategoria = true
                        if (categoria in estado.categorias) categoria = ""
                    },
                    label = { Text("Otra categoría", fontSize = 13.sp) }
                )
                if (categoria.isNotBlank() || escribiendoCategoria) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            categoria = ""
                            escribiendoCategoria = false
                        },
                        label = { Text("Quitar", fontSize = 13.sp) }
                    )
                }
            }

            if (escribiendoCategoria) {
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = categoria,
                    onValueChange = { categoria = it },
                    label = { Text("Nueva categoría") },
                    placeholder = { Text("Ej: Bebidas") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            error?.let { texto ->
                Spacer(modifier = Modifier.height(12.dp))
                Text(texto, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }

            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = { guardar() },
                enabled = !guardando,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(if (original == null) "Registrar producto" else "Guardar cambios", fontSize = 16.sp)
            }

            // --------------------------------------------------- solo al editar
            if (original != null) {
                Spacer(modifier = Modifier.height(24.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(16.dp))
                Text("Stock rápido", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { mover(-1) }) { Text("− 1") }
                    OutlinedButton(onClick = { mover(1) }) { Text("+ 1") }
                    OutlinedButton(onClick = { mover(10) }) { Text("+ 10") }
                    OutlinedButton(onClick = {
                        val nuevo = stockTexto.toIntOrNull()
                        val actual = vivo
                        if (nuevo != null && actual != null) estado.fijarStock(actual, nuevo)
                    }) { Text("Fijar") }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Se vendieron ${vivo?.vendidos ?: 0} en total.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(20.dp))
                Text("Historial", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                if (estado.movimientos.isEmpty()) {
                    Text("Sin movimientos todavía.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    estado.movimientos.forEach { mov -> LineaMovimiento(mov) }
                }

                Spacer(modifier = Modifier.height(24.dp))
                OutlinedButton(
                    onClick = { confirmarBorrado = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Borrar producto", color = MaterialTheme.colorScheme.error)
                }
                Spacer(modifier = Modifier.height(40.dp))
            }
        }
    }

    // ------------------------------------------------------------- diálogos
    if (eligiendoFoto) {
        AlertDialog(
            onDismissRequest = { eligiendoFoto = false },
            title = { Text("Foto del producto") },
            text = {
                Column {
                    Button(
                        onClick = {
                            eligiendoFoto = false
                            val archivo = Fotos.archivoTemporal(contexto)
                            uriTemporal = Fotos.uriParaCamara(contexto, archivo)
                            camara.launch(uriTemporal!!)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Sacar foto") }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            eligiendoFoto = false
                            galeria.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Elegir de la galería") }
                }
            },
            confirmButton = {
                TextButton(onClick = { eligiendoFoto = false }) { Text("Cancelar") }
            }
        )
    }

    if (confirmarBorrado && original != null) {
        AlertDialog(
            onDismissRequest = { confirmarBorrado = false },
            title = { Text("¿Borrar \"${original.nombre}\"?") },
            text = { Text("Se borra el producto y su historial de stock. Las ventas ya registradas quedan en la caja.") },
            confirmButton = {
                Button(onClick = {
                    confirmarBorrado = false
                    estado.borrarProducto(original)
                    onCerrar()
                }) { Text("Borrar") }
            },
            dismissButton = {
                TextButton(onClick = { confirmarBorrado = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun LineaMovimiento(mov: Movimiento) {
    val cuando = SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(mov.fechaMs))
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(mov.tipo.etiqueta, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                Text(cuando, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = if (mov.delta >= 0) "+${mov.delta}" else "${mov.delta}",
                fontWeight = FontWeight.Bold,
                color = if (mov.delta >= 0) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text("quedan ${mov.quedan}", fontSize = 12.sp)
        }
    }
}
