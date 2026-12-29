package com.milocal.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.milocal.app.datos.Producto

/**
 * Estructura de la app: Productos (inicio) y Caja.
 * La ficha del producto se abre encima, a pantalla completa, para que el teclado
 * no tape los campos.
 */
@Composable
fun AppMilocal() {
    val estado: EstadoLocal = viewModel()

    var pestana by rememberSaveable { mutableStateOf(0) }
    var fichaVisible by remember { mutableStateOf(false) }
    var productoEnFicha by remember { mutableStateOf<Producto?>(null) }
    var carritoAbierto by remember { mutableStateOf(false) }

    val avisos = remember { SnackbarHostState() }

    LaunchedEffect(estado.mensaje) {
        val texto = estado.mensaje
        if (texto != null) {
            avisos.showSnackbar(texto)
            estado.mensaje = null
        }
    }

    if (fichaVisible) {
        BackHandler { fichaVisible = false }
        PantallaFicha(
            estado = estado,
            original = productoEnFicha,
            onCerrar = { fichaVisible = false }
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(avisos) },
        bottomBar = {
            Column {
            if (estado.carrito.isNotEmpty()) {
                BarraCarrito(
                    unidades = estado.unidadesCarrito,
                    totalCentavos = estado.totalCarrito,
                    onAbrir = { carritoAbierto = true }
                )
            }
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = pestana == 0,
                    onClick = { pestana = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text("Productos") }
                )
                NavigationBarItem(
                    selected = pestana == 1,
                    onClick = { pestana = 1 },
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("Stock") }
                )
                NavigationBarItem(
                    selected = pestana == 2,
                    onClick = { pestana = 2 },
                    icon = { Icon(Icons.Default.ShoppingCart, contentDescription = null) },
                    label = { Text("Caja") }
                )
            }
            }
        },
        floatingActionButton = {
            if (pestana == 0) {
                ExtendedFloatingActionButton(
                    onClick = {
                        productoEnFicha = null
                        fichaVisible = true
                    },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("Producto") }
                )
            }
        }
    ) { relleno ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(relleno)
        ) {
            when (pestana) {
                0 -> PantallaInicio(
                    estado = estado,
                    onAbrir = { producto ->
                        productoEnFicha = producto
                        fichaVisible = true
                    },
                    onAgregar = { producto ->
                        estado.agregarAlCarrito(producto)
                    }
                )
                1 -> PantallaStock(
                    estado = estado,
                    onAbrir = { producto ->
                        productoEnFicha = producto
                        fichaVisible = true
                    }
                )
                else -> PantallaCaja(estado = estado)
            }
        }
    }

    if (carritoAbierto) {
        DialogoCarrito(
            items = estado.carrito,
            onCerrar = { carritoAbierto = false },
            onCantidad = { productoId, delta -> estado.cambiarCantidadCarrito(productoId, delta) },
            onQuitar = { productoId -> estado.quitarDelCarrito(productoId) },
            onVaciar = {
                estado.vaciarCarrito()
                carritoAbierto = false
            },
            onCobrar = { pago, cambio ->
                estado.cobrar(pago, cambio)
                carritoAbierto = false
            }
        )
    }
}
