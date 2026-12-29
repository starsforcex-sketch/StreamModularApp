package com.milocal.app.ui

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milocal.app.datos.Producto

/**
 * Pantalla principal: arriba el buscador (siempre visible) y abajo TODO el catálogo.
 * No hay que entrar a ningún lado para ver los productos que ya están cargados.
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "resumen") { ResumenMini(estado) }
                item(key = "titulo") {
                    Column(modifier = Modifier.padding(top = 4.dp)) {
                    Text(
                        text = when {
                            estado.busqueda.isNotBlank() && estado.categoriaActiva != null ->
                                "${estado.visibles.size} en ${estado.categoriaActiva} · \"${estado.busqueda}\""
                            estado.busqueda.isNotBlank() ->
                                "${estado.visibles.size} resultado(s) para \"${estado.busqueda}\""
                            estado.categoriaActiva != null ->
                                "${estado.categoriaActiva} (${estado.visibles.size})"
                            else -> "Catálogo (${estado.todos.size})"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                    )
                    // Las categorías van justo acá, arriba de los productos y en filas de tres.
                    FilaCategorias(estado)
                    }
                }
                if (estado.visibles.isEmpty()) {
                    item(key = "vacio") { CatalogoVacio(sinProductos = estado.todos.isEmpty()) }
                } else {
                    items(estado.visibles, key = { it.id }) { producto ->
                        FilaProducto(
                            producto = producto,
                            onAbrir = { onAbrir(producto) },
                            onAgregar = { onAgregar(producto) }
                        )
                    }
                }
            }
        }
    }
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

/**
 * Categorías en filas de tres. "Todas" muestra el catálogo completo; las demás filtran.
 */
@Composable
private fun FilaCategorias(estado: EstadoLocal) {
    if (estado.categorias.isEmpty()) return
    val opciones: List<String?> = listOf(null) + estado.categorias
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        opciones.chunked(3).forEach { fila ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                fila.forEach { categoria ->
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
                        modifier = Modifier.weight(1f)
                    )
                }
                // Huecos para que las filas incompletas no se estiren.
                repeat(3 - fila.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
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

@Composable
private fun FilaProducto(
    producto: Producto,
    onAbrir: () -> Unit,
    onAgregar: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onAbrir),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FotoProducto(producto.foto, Modifier.size(58.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = producto.nombre,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = precio(producto.precioCentavos),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                TextoStock(producto)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(onClick = onAgregar) { Text("Agregar") }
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
