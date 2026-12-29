package com.milocal.app.ui

import androidx.compose.foundation.background
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milocal.app.datos.Producto
import kotlin.math.roundToInt

/**
 * Pantalla principal: buscador arriba y el catálogo en grillas de tres productos.
 *
 * Si no hay categoría elegida, se muestran todas las categorías una debajo de otra:
 * bajando aparecen las demás con sus productos. Al elegir una categoría (o buscar),
 * queda una sola grilla con lo que coincide.
 */
@Composable
fun PantallaInicio(
    estado: EstadoLocal,
    onAbrir: (Producto) -> Unit,
    onAgregar: (Producto) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        BarraBuscador(estado)
        if (estado.cargando) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            val secciones = seccionesDe(estado)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 110.dp)
            ) {
                item(key = "resumen") { ResumenMini(estado) }

                item(key = "encabezado") {
                    Column(modifier = Modifier.padding(top = 8.dp)) {
                        Text(
                            text = tituloCatalogo(estado),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                        )
                        FilaCategorias(estado)
                    }
                }

                if (secciones.isEmpty()) {
                    item(key = "vacio") { CatalogoVacio(sinProductos = estado.todos.isEmpty()) }
                } else {
                    items(secciones, key = { it.first }) { seccion ->
                        SeccionCategoria(
                            titulo = seccion.first,
                            productos = seccion.second,
                            onAbrir = onAbrir,
                            onAgregar = onAgregar,
                            onReordenar = { ids -> estado.reordenar(ids) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Arma las secciones que se ven en el inicio.
 * Filtrando (categoría elegida o búsqueda): una sola sección con los resultados.
 * Sin filtro: una sección por categoría, en el orden en que se crearon.
 */
private fun seccionesDe(estado: EstadoLocal): List<Pair<String, List<Producto>>> {
    val filtrando = estado.busqueda.isNotBlank() || estado.categoriaActiva != null
    if (filtrando) {
        if (estado.visibles.isEmpty()) return emptyList()
        val titulo = estado.categoriaActiva ?: "Resultados"
        return listOf(titulo to estado.visibles)
    }
    if (estado.todos.isEmpty()) return emptyList()

    val porCategoria = estado.todos
        .filter { !it.categoria.isNullOrBlank() }
        .groupBy { it.categoria!!.lowercase() }

    val secciones = estado.categorias.mapNotNull { categoria ->
        val productos = porCategoria[categoria.lowercase()]
        if (productos.isNullOrEmpty()) null else categoria to productos
    }.toMutableList()

    val sinCategoria = estado.todos.filter { it.categoria.isNullOrBlank() }
    if (sinCategoria.isNotEmpty()) secciones += "Sin categoría" to sinCategoria
    return secciones
}

private fun tituloCatalogo(estado: EstadoLocal): String = when {
    estado.busqueda.isNotBlank() && estado.categoriaActiva != null ->
        "${estado.visibles.size} en ${estado.categoriaActiva} · \"${estado.busqueda}\""
    estado.busqueda.isNotBlank() -> "${estado.visibles.size} resultado(s) para \"${estado.busqueda}\""
    estado.categoriaActiva != null -> "${estado.categoriaActiva} (${estado.visibles.size})"
    else -> "Catálogo (${estado.todos.size})"
}

@Composable
private fun BarraBuscador(estado: EstadoLocal) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primary)
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = estado.nombreLocal,
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = estado.busqueda,
            onValueChange = { estado.busqueda = it },
            placeholder = { Text("Buscar producto o precio…") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (estado.busqueda.isNotEmpty()) {
                    IconButton(onClick = { estado.busqueda = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Borrar búsqueda")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                focusedBorderColor = Color.White,
                unfocusedBorderColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ResumenMini(estado: EstadoLocal) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Vendido hoy",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = precio(estado.resumenHoy.totalCentavos),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${estado.resumenHoy.cantidadVentas} venta(s)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "${estado.resumenHoy.unidades} unidad(es)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

/**
 * Categorías en filas de tres. "Todas" va siempre primera y fija; las demás se pueden
 * mantener apretadas y arrastrar para cambiar el orden del inicio (queda guardado).
 */
@Composable
private fun FilaCategorias(estado: EstadoLocal) {
    val categorias = estado.categorias
    if (categorias.isEmpty()) return

    var categoriaArrastrada by remember { mutableStateOf<String?>(null) }
    var indiceDestino by remember { mutableStateOf(-1) }
    var desplazamiento by remember { mutableStateOf(Offset.Zero) }
    var anchoCelda by remember { mutableStateOf(0f) }
    var altoCelda by remember { mutableStateOf(0f) }

    val separacionPx = with(LocalDensity.current) { 6.dp.toPx() }
    val opciones: List<String?> = listOf(null) + categorias

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        opciones.chunked(3).forEachIndexed { indiceFila, fila ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                fila.forEachIndexed { indiceColumna, categoria ->
                    val indice = indiceFila * 3 + indiceColumna
                    val arrastrada = categoria != null && categoriaArrastrada == categoria
                    val esDestino = categoriaArrastrada != null &&
                        indiceDestino == indice &&
                        !arrastrada

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .onSizeChanged { tamano ->
                                if (anchoCelda == 0f && tamano.width > 0) {
                                    anchoCelda = tamano.width.toFloat()
                                    altoCelda = tamano.height.toFloat()
                                }
                            }
                            .zIndex(if (arrastrada) 2f else 0f)
                            .graphicsLayer {
                                if (arrastrada) {
                                    translationX = desplazamiento.x
                                    translationY = desplazamiento.y
                                    scaleX = 1.05f
                                    scaleY = 1.05f
                                }
                            }
                            .then(
                                if (esDestino) {
                                    Modifier.border(
                                        width = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(50)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .then(
                                if (categoria == null) {
                                    Modifier
                                } else {
                                    Modifier.pointerInput(categoria, categorias, anchoCelda, altoCelda) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                categoriaArrastrada = categoria
                                                indiceDestino = indice
                                                desplazamiento = Offset.Zero
                                            },
                                            onDrag = { cambio, delta ->
                                                cambio.consume()
                                                desplazamiento += delta
                                                indiceDestino = casillaDestino(
                                                    origen = indice,
                                                    desplazamiento = desplazamiento,
                                                    pasoX = anchoCelda + separacionPx,
                                                    pasoY = altoCelda + separacionPx,
                                                    total = opciones.size
                                                )
                                            },
                                            onDragEnd = {
                                                val desde = opciones.indexOfFirst { it == categoria }
                                                val hasta = indiceDestino
                                                categoriaArrastrada = null
                                                desplazamiento = Offset.Zero
                                                indiceDestino = -1
                                                if (desde > 0 && hasta in opciones.indices && desde != hasta) {
                                                    val nuevo = opciones.toMutableList()
                                                    val movida = nuevo.removeAt(desde)
                                                    nuevo.add(hasta.coerceIn(1, nuevo.size - 1), movida)
                                                    estado.reordenarCategorias(nuevo.filterNotNull())
                                                }
                                            },
                                            onDragCancel = {
                                                categoriaArrastrada = null
                                                desplazamiento = Offset.Zero
                                                indiceDestino = -1
                                            }
                                        )
                                    }
                                }
                            )
                    ) {
                        FilterChip(
                            selected = estado.categoriaActiva == categoria,
                            onClick = { estado.filtrarPorCategoria(categoria) },
                            label = {
                                Text(
                                    text = categoria ?: "Todas",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.sp
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                repeat(3 - fila.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}

/**
 * Una categoría con sus productos en filas de tres.
 *
 * Manteniendo apretado un producto se puede arrastrar a otra posición: mientras se
 * arrastra, la casilla de destino queda marcada con un borde y al soltar se guarda el
 * orden nuevo (vale sólo dentro de la categoría).
 */
@Composable
private fun SeccionCategoria(
    titulo: String,
    productos: List<Producto>,
    onAbrir: (Producto) -> Unit,
    onAgregar: (Producto) -> Unit,
    onReordenar: (List<Long>) -> Unit
) {
    var idArrastrado by remember { mutableStateOf<Long?>(null) }
    var indiceOrigen by remember { mutableStateOf(-1) }
    var indiceDestino by remember { mutableStateOf(-1) }
    var desplazamiento by remember { mutableStateOf(Offset.Zero) }
    var anchoCelda by remember { mutableStateOf(0f) }
    var altoCelda by remember { mutableStateOf(0f) }

    val separacionPx = with(LocalDensity.current) { 8.dp.toPx() }

    Column(modifier = Modifier.padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = titulo,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp)
            )
            Text(
                text = "${productos.size}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        productos.chunked(3).forEachIndexed { indiceFila, fila ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                fila.forEachIndexed { indiceColumna, producto ->
                    val indice = indiceFila * 3 + indiceColumna
                    val arrastrado = idArrastrado == producto.id
                    val esDestino = idArrastrado != null && indiceDestino == indice && !arrastrado

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .onSizeChanged { tamano ->
                                if (anchoCelda == 0f && tamano.width > 0) {
                                    anchoCelda = tamano.width.toFloat()
                                    altoCelda = tamano.height.toFloat()
                                }
                            }
                            .zIndex(if (arrastrado) 2f else 0f)
                            .graphicsLayer {
                                if (arrastrado) {
                                    translationX = desplazamiento.x
                                    translationY = desplazamiento.y
                                    scaleX = 1.04f
                                    scaleY = 1.04f
                                    alpha = 0.95f
                                }
                            }
                            .then(
                                if (esDestino) {
                                    Modifier.border(
                                        width = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .pointerInput(producto.id, productos.size, anchoCelda, altoCelda, separacionPx) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        idArrastrado = producto.id
                                        indiceOrigen = indice
                                        indiceDestino = indice
                                        desplazamiento = Offset.Zero
                                    },
                                    onDrag = { cambio, delta ->
                                        cambio.consume()
                                        desplazamiento += delta
                                        indiceDestino = casillaDestino(
                                            origen = indice,
                                            desplazamiento = desplazamiento,
                                            pasoX = anchoCelda + separacionPx,
                                            pasoY = altoCelda + separacionPx,
                                            total = productos.size
                                        )
                                    },
                                    onDragEnd = {
                                        val desde = indiceOrigen
                                        val hasta = indiceDestino
                                        idArrastrado = null
                                        desplazamiento = Offset.Zero
                                        indiceOrigen = -1
                                        indiceDestino = -1
                                        if (desde in productos.indices &&
                                            hasta in productos.indices &&
                                            desde != hasta
                                        ) {
                                            val nuevo = productos.toMutableList()
                                            val movido = nuevo.removeAt(desde)
                                            nuevo.add(hasta.coerceIn(0, nuevo.size), movido)
                                            onReordenar(nuevo.map { it.id })
                                        }
                                    },
                                    onDragCancel = {
                                        idArrastrado = null
                                        desplazamiento = Offset.Zero
                                        indiceOrigen = -1
                                        indiceDestino = -1
                                    }
                                )
                            }
                    ) {
                        TarjetaProducto(
                            producto = producto,
                            modificador = Modifier.fillMaxWidth(),
                            onAbrir = { onAbrir(producto) },
                            onAgregar = { onAgregar(producto) }
                        )
                    }
                }
                repeat(3 - fila.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/** A qué casilla de la grilla (de 3 por fila) corresponde el arrastre. */
private fun casillaDestino(
    origen: Int,
    desplazamiento: Offset,
    pasoX: Float,
    pasoY: Float,
    total: Int
): Int {
    if (pasoX <= 0f || pasoY <= 0f || total <= 0) return origen
    val filaOrigen = origen / 3
    val columnaOrigen = origen % 3
    val filas = (desplazamiento.y / pasoY).roundToInt()
    val columnas = (desplazamiento.x / pasoX).roundToInt()
    val fila = (filaOrigen + filas).coerceAtLeast(0)
    val columna = (columnaOrigen + columnas).coerceIn(0, 2)
    return (fila * 3 + columna).coerceIn(0, total - 1)
}

/**
 * Producto en la grilla: foto cuadrada, nombre, precio y stock.
 * Sólo el botón "Agregar" lo suma a la venta (tocar la tarjeta no hace nada);
 * el lápiz abre la ficha para editarlo.
 */
@Composable
private fun TarjetaProducto(
    producto: Producto,
    modificador: Modifier = Modifier,
    onAbrir: () -> Unit,
    onAgregar: () -> Unit
) {
    Card(
        // La tarjeta NO agrega: sólo el botón. Así un toque al pasar no carga el producto.
        modifier = modificador,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column {
            Box {
                FotoProducto(
                    ruta = producto.foto,
                    modificador = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                )
                IconButton(
                    onClick = onAbrir,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(28.dp)
                        .padding(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Editar ${producto.nombre}",
                        tint = Color.White,
                        modifier = Modifier
                            .size(16.dp)
                            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .padding(2.dp)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text(
                    text = producto.nombre,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    // Siempre dos líneas reservadas: así todas las tarjetas miden igual,
                    // aunque el nombre sea corto.
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 14.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = precio(producto.precioCentavos),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = producto.textoStock,
                    fontSize = 10.sp,
                    color = when {
                        producto.agotado -> MaterialTheme.colorScheme.error
                        producto.porAgotarse -> Color(0xFFB26A00)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                // El botón de agregar, visible en cada producto.
                Button(
                    onClick = onAgregar,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("Agregar", fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun CatalogoVacio(sinProductos: Boolean) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (sinProductos) "Todavía no cargaste productos" else "No hay nada con ese nombre",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (sinProductos) {
                    "Toca el botón \"Producto\" para cargar el primero: foto, nombre y precio."
                } else {
                    "Probá con otra palabra. Se busca sin importar mayúsculas ni acentos."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
