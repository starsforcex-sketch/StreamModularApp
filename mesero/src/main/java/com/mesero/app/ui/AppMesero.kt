package com.mesero.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mesero.app.datos.Plato

/**
 * Estructura de la app: Mesas (entrada), Menú y Caja.
 * El pedido de una mesa y la ficha del plato se abren encima, a pantalla completa.
 */
@Composable
fun AppMesero() {
    val estado: EstadoMesero = viewModel()

    var pestana by rememberSaveable { mutableStateOf(0) }
    var fichaVisible by remember { mutableStateOf(false) }
    var platoEnFicha by remember { mutableStateOf<Plato?>(null) }

    val avisos = remember { SnackbarHostState() }

    LaunchedEffect(estado.mensaje) {
        val texto = estado.mensaje
        if (texto != null) {
            avisos.showSnackbar(texto)
            estado.mensaje = null
        }
    }

    estado.falla?.let { detalle ->
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text(
                "No se pudieron cargar los datos",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
            Text(
                "Mandame este texto por favor:",
                fontSize = 13.sp
            )
            SelectionContainer {
                Text(
                    text = detalle,
                    fontSize = 11.sp,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        return
    }

    if (fichaVisible) {
        BackHandler { fichaVisible = false }
        PantallaFichaPlato(
            estado = estado,
            original = platoEnFicha,
            onCerrar = { fichaVisible = false }
        )
        return
    }

    if (estado.mesaActual != null) {
        PantallaPedido(estado = estado)
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(avisos) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = pestana == 0,
                    onClick = { pestana = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text("Mesas") }
                )
                NavigationBarItem(
                    selected = pestana == 1,
                    onClick = { pestana = 1 },
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("Menú") }
                )
                NavigationBarItem(
                    selected = pestana == 2,
                    onClick = { pestana = 2 },
                    icon = { Icon(Icons.Default.ShoppingCart, contentDescription = null) },
                    label = { Text("Caja") }
                )
            }
        },
        floatingActionButton = {
            if (pestana == 1) {
                ExtendedFloatingActionButton(
                    onClick = {
                        platoEnFicha = null
                        fichaVisible = true
                    },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("Plato") }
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
                0 -> PantallaMesas(estado)
                1 -> PantallaMenu(
                    estado = estado,
                    onEditarPlato = { plato ->
                        platoEnFicha = plato
                        fichaVisible = true
                    }
                )
                else -> PantallaCaja(estado)
            }
        }
    }
}
