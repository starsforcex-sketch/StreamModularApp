package com.mesero.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mesero.app.datos.Complemento
import com.mesero.app.datos.Dinero
import com.mesero.app.datos.Plato
import com.mesero.app.datos.RestoDb

/**
 * El menú: los platos con su precio grande, agrupados por categoría, y la lista
 * de complementos. Desde acá se edita todo y se guarda la copia de seguridad.
 */
@Composable
fun PantallaMenu(
    estado: EstadoMesero,
    onEditarPlato: (Plato?) -> Unit
) {
    val contexto = LocalContext.current
    var menuAbierto by remember { mutableStateOf(false) }
    var jsonPendiente by remember { mutableStateOf<String?>(null) }
    var extraEnEdicion by remember { mutableStateOf<Complemento?>(null) }
    var extraNuevo by remember { mutableStateOf(false) }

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
        estado.mensaje = if (guardado) {
            "Copia guardada. Conviene mandarla también fuera del teléfono."
        } else {
            "No pude guardar la copia"
        }
    }

    val restaurarCopia = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val texto = runCatching {
            contexto.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (texto == null) {
            estado.mensaje = "No pude leer ese archivo"
        } else {
            estado.restaurarRespaldo(texto)
        }
    }

    val buscado = RestoDb.buscable(estado.busqueda)
    val visibles = estado.platos.filter { plato ->
        val okCategoria = estado.categoriaActiva == null || plato.categoria == estado.categoriaActiva
        val okTexto = buscado.isEmpty() || RestoDb.buscable(plato.nombre).contains(buscado)
        okCategoria && okTexto
    }
    val grupos = if (estado.categoriaActiva == null) {
        visibles.groupBy { it.categoria?.takeIf { c -> c.isNotBlank() } ?: "Sin categoría" }
            .toList()
            .sortedBy { (nombre, _) ->
                val indice = estado.categorias.indexOf(nombre)
                if (indice >= 0) indice else Int.MAX_VALUE
            }
    } else {
        listOf((estado.categoriaActiva ?: "") to visibles)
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
                    text = "Menú",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${estado.platos.size} platos · ${estado.complementos.size} complementos",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp
                )
            }
            Box {
                IconButton(onClick = { menuAbierto = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Opciones", tint = Color.White)
                }
                DropdownMenu(expanded = menuAbierto, onDismissRequest = { menuAbierto = false }) {
                    DropdownMenuItem(
                        text = { Text("Guardar copia de seguridad") },
                        onClick = {
                            menuAbierto = false
                            estado.respaldoJson { json ->
                                if (json == null) {
                                    estado.mensaje = "No pude armar la copia"
                                } else {
                                    jsonPendiente = json
                                    guardarCopia.launch("mesero-copia.json")
                                }
                            }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Restaurar copia") },
                        onClick = {
                            menuAbierto = false
                            restaurarCopia.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                    )
                }
            }
        }

        OutlinedTextField(
            value = estado.busqueda,
            onValueChange = { estado.busqueda = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            placeholder = { Text("Buscar plato") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                AssistChip(
                    onClick = { estado.filtrarPorCategoria(null) },
                    label = { Text(if (estado.categoriaActiva == null) "• Todas" else "Todas") }
                )
            }
            items(estado.categorias) { nombre ->
                AssistChip(
                    onClick = { estado.filtrarPorCategoria(nombre) },
                    label = { Text(if (estado.categoriaActiva == nombre) "• $nombre" else nombre) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            grupos.forEach { (nombre, platos) ->
                item(key = "titulo-$nombre") {
                    Text(
                        text = nombre,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                    )
                }
                items(platos, key = { "plato-${it.id}" }) { plato ->
                    FilaPlato(plato) { onEditarPlato(plato) }
                }
            }

            if (visibles.isEmpty()) {
                item {
                    Text(
                        "Todavía no hay platos. Tocá \"＋ Plato\" para cargar el primero.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            item(key = "complementos") {
                Column(modifier = Modifier.padding(top = 18.dp)) {
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Complementos", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                "Extras que se le pueden sumar a cualquier plato",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { extraNuevo = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Agregar", fontSize = 12.sp)
                        }
                    }
                }
            }
            if (estado.complementos.isEmpty()) {
                item(key = "sin-extras") {
                    Text(
                        "Sin complementos todavía (ej. queso +L 10, aguacate +L 15).",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            items(estado.complementos, key = { "extra-${it.id}" }) { extra ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White, RoundedCornerShape(10.dp))
                        .clickable { extraEnEdicion = extra }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(extra.nombre, modifier = Modifier.weight(1f), fontSize = 14.sp)
                    Text(
                        "+ ${precio(extra.precioCentavos)}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    IconButton(onClick = { extraEnEdicion = extra }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Editar complemento",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }

    if (extraNuevo || extraEnEdicion != null) {
        DialogoComplemento(
            original = extraEnEdicion,
            onCerrar = {
                extraNuevo = false
                extraEnEdicion = null
            },
            onGuardar = { id, nombre, precioCentavos, alFallar ->
                estado.guardarComplemento(id, nombre, precioCentavos) { error ->
                    if (error == null) {
                        extraNuevo = false
                        extraEnEdicion = null
                    } else {
                        alFallar(error)
                    }
                }
            },
            onBorrar = { complemento ->
                estado.borrarComplemento(complemento)
                extraEnEdicion = null
            }
        )
    }
}

@Composable
private fun FilaPlato(plato: Plato, onEditar: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onEditar() }
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FotoPlato(ruta = plato.foto, modificador = Modifier.size(54.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(plato.nombre, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    precio(plato.precioCentavos),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onEditar) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Editar plato",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun DialogoComplemento(
    original: Complemento?,
    onCerrar: () -> Unit,
    onGuardar: (Long, String, Long, (String) -> Unit) -> Unit,
    onBorrar: (Complemento) -> Unit
) {
    var nombre by remember { mutableStateOf(original?.nombre ?: "") }
    var precioTexto by remember {
        mutableStateOf(original?.let { Dinero.aTexto(it.precioCentavos) } ?: "")
    }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (original == null) "Nuevo complemento" else "Editar complemento") },
        text = {
            Column {
                OutlinedTextField(
                    value = nombre,
                    onValueChange = { nombre = it },
                    label = { Text("Nombre (queso, aguacate…)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                CampoPrecio(valor = precioTexto, onCambio = { precioTexto = it }, modifier = Modifier.fillMaxWidth())
                if (error != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(error ?: "", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                if (original != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = { if (original.id > 0) onBorrar(original) }
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Borrar este complemento", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val centavos = Dinero.aCentavos(precioTexto)
                if (centavos == null) {
                    error = "Escribí el precio del complemento."
                } else {
                    error = null
                    onGuardar(original?.id ?: 0L, nombre, centavos) { mensaje -> error = mensaje }
                }
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } }
    )
}

/** Ficha del plato: foto, nombre, precio y categoría. */
@Composable
fun PantallaFichaPlato(
    estado: EstadoMesero,
    original: Plato?,
    onCerrar: () -> Unit
) {
    val contexto = LocalContext.current

    var nombre by remember { mutableStateOf(original?.nombre ?: "") }
    var precioTexto by remember {
        mutableStateOf(original?.let { Dinero.aTexto(it.precioCentavos) } ?: "")
    }
    var categoria by remember { mutableStateOf(original?.categoria ?: "") }
    var rutaFoto by remember { mutableStateOf(original?.foto) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmarBorrado by remember { mutableStateOf(false) }
    var uriTemporal by remember { mutableStateOf<Uri?>(null) }

    BackHandler { onCerrar() }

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

    Column(modifier = Modifier.fillMaxSize()) {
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
                text = if (original == null) "Nuevo plato" else "Editar plato",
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                FotoPlato(ruta = rutaFoto, modificador = Modifier.size(96.dp))
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text("Foto del plato", fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val archivo = Fotos.archivoTemporal(contexto)
                                uriTemporal = Fotos.uriParaCamara(contexto, archivo)
                                camara.launch(uriTemporal!!)
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("Tomar foto", fontSize = 13.sp) }
                        OutlinedButton(
                            onClick = {
                                galeria.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("Galería", fontSize = 13.sp) }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            OutlinedTextField(
                value = nombre,
                onValueChange = { nombre = it },
                label = { Text("Nombre del plato") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(10.dp))
            CampoPrecio(valor = precioTexto, onCambio = { precioTexto = it }, modifier = Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = categoria,
                onValueChange = { categoria = it },
                label = { Text("Categoría (entradas, pollo, bebidas…)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (estado.categorias.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(estado.categorias) { existente ->
                        AssistChip(
                            onClick = { categoria = existente },
                            label = { Text(existente, fontSize = 12.sp) }
                        )
                    }
                }
            }

            if (error != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(error ?: "", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }

            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = {
                    val centavos = Dinero.aCentavos(precioTexto)
                    if (centavos == null) {
                        error = "Escribí el precio (sólo números, por ejemplo 85.50)"
                        return@Button
                    }
                    error = null
                    estado.guardarPlato(
                        Plato(
                            id = original?.id ?: 0L,
                            nombre = nombre,
                            precioCentavos = centavos,
                            categoria = categoria.trim().ifEmpty { null },
                            foto = rutaFoto,
                            orden = original?.orden ?: 0
                        )
                    ) { fallo ->
                        if (fallo == null) onCerrar() else error = fallo
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Guardar plato", fontWeight = FontWeight.Bold) }

            if (original != null) {
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = { confirmarBorrado = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Borrar este plato", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(modifier = Modifier.height(28.dp))
        }
    }

    if (confirmarBorrado && original != null) {
        AlertDialog(
            onDismissRequest = { confirmarBorrado = false },
            title = { Text("¿Borrar ${original.nombre}?") },
            text = { Text("Se saca del menú. Las mesas ya cobradas no cambian.") },
            confirmButton = {
                Button(onClick = {
                    confirmarBorrado = false
                    estado.borrarPlato(original)
                    onCerrar()
                }) { Text("Borrar") }
            },
            dismissButton = {
                TextButton(onClick = { confirmarBorrado = false }) { Text("Mejor no") }
            }
        )
    }
}
