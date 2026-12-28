package com.streammodular.app

import android.os.Bundle
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import coil.Coil
import com.streammodular.app.network.WebViewFetcher
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streammodular.app.ui.AccentPurple
import com.streammodular.app.ui.AccentPurpleDeep
import com.streammodular.app.ui.BgDark
import com.streammodular.app.ui.BorderDark
import com.streammodular.app.ui.CatalogScreen
import com.streammodular.app.ui.FavoritesScreen
import com.streammodular.app.ui.HistoryScreen
import com.streammodular.app.ui.MediaDetailScreen
import com.streammodular.app.ui.ModulesScreen
import com.streammodular.app.ui.PlayerScreen
import com.streammodular.app.ui.StreamViewModel
import com.streammodular.app.ui.TextMuted

class MainActivity : ComponentActivity() {

    /**
     * Coil con caché de memoria y de disco: los pósters se reutilizan al volver a Inicio
     * y no se vuelven a descargar en cada desplazamiento.
     */
    private fun configurarImagenes() {
        val cargador = ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.2)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("posters"))
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
        Coil.setImageLoader(cargador)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configurarImagenes()
        WebViewFetcher.actividad = this
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgDark,
                    surface = BgDark,
                    primary = AccentPurple
                )
            ) {
                StreamModularAppRoot(onSalir = { finish() })
            }
        }
    }

    /**
     * El "atrás" se atiende acá, en la actividad, antes de que lo vea cualquier vista
     * (reproductor, WebView del servidor, campo de búsqueda). Si el evento llegara primero
     * a una vista que lo consume, el botón se sentiría muerto: parece que no hace nada.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            val cancelado = event.flags and KeyEvent.FLAG_CANCELED != 0
            if (event.action == KeyEvent.ACTION_UP && !cancelado) retroceder()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Un atrás nunca queda sin efecto: primero cierra el teclado si está abierto, después
     * deja que la pantalla decida a dónde volver y, si no hay a dónde, cierra la app.
     */
    private fun retroceder() {
        if (cerrarTecladoSiEstaAbierto()) return
        if (onBackPressedDispatcher.hasEnabledCallbacks()) {
            onBackPressedDispatcher.onBackPressed()
        } else {
            finish()
        }
    }

    private fun cerrarTecladoSiEstaAbierto(): Boolean {
        val raiz = window.decorView
        val abierto = ViewCompat.getRootWindowInsets(raiz)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (!abierto) return false
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(raiz.windowToken, 0)
        raiz.findFocus()?.clearFocus()
        return true
    }
}

private data class BottomNavTab(
    val label: String,
    val icon: ImageVector
)

@Composable
fun StreamModularAppRoot(
    viewModel: StreamViewModel = viewModel(),
    onSalir: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showDetailScreen by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    val navTabs = remember {
        listOf(
            BottomNavTab("Inicio", Icons.Default.Home),
            BottomNavTab("Favoritos", Icons.Default.FavoriteBorder),
            BottomNavTab("Vistos", Icons.Default.History),
            BottomNavTab("Config.", Icons.Default.Settings)
        )
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    // "Atrás" deshace lo último que se abrió, en este orden: reproductor, ficha,
    // búsqueda y pestaña. Sólo sale de la app cuando ya no queda nada que cerrar.
    BackHandler {
        when {
            uiState.playingServer != null -> viewModel.closePlayer()
            showDetailScreen == 1 -> {
                showDetailScreen = 0
                viewModel.cerrarFicha()
            }
            uiState.searchQuery.isNotBlank() -> viewModel.updateSearchQuery("")
            selectedTab != 0 -> selectedTab = 0
            else -> onSalir()
        }
    }

    val playingServer = uiState.playingServer
    if (playingServer != null) {
        PlayerScreen(
            title = uiState.playingTitle,
            currentServer = playingServer,
            availableServers = uiState.activeServers,
            isResolving = uiState.resolvingServerUrl != null,
            isPreparing = uiState.isPreparingServer,
            motorMensaje = uiState.motorMensaje,
            onSelectServer = { viewModel.playServer(it, uiState.playingTitle) },
            onResolve = { viewModel.resolvePlayingServer() },
            onReintentar = { viewModel.reintentarServidor() },
            onBack = { viewModel.closePlayer() }
        )
        return
    }

    val selectedMedia = uiState.selectedMedia
    if (showDetailScreen == 1 && selectedMedia != null) {
        MediaDetailScreen(
            media = selectedMedia,
            servers = uiState.activeServers,
            isLoading = uiState.isLoadingDetails,
            isFavorite = selectedMedia.id in uiState.favoriteIds,
            expandedEpisodeId = uiState.expandedEpisodeId,
            extractingEpisodeIds = uiState.extractingEpisodeIds,
            onToggleFavorite = { viewModel.toggleFavorite(selectedMedia.id) },
            onReload = viewModel::reloadDetails,
            onBack = {
                showDetailScreen = 0
                viewModel.cerrarFicha()
            },
            onSelectEpisode = { ep ->
                viewModel.extractServersForEpisode(ep, selectedMedia.providerId)
            },
            onExtractAllEpisodes = {
                viewModel.extractAllEpisodeServers(selectedMedia.providerId)
            },
            onPlayServer = { server, title ->
                viewModel.playServer(server, title)
            }
        )
        return
    }

    Scaffold(
        containerColor = BgDark,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column(modifier = Modifier.background(Color(0xFF12131C))) {
                HorizontalDivider(color = BorderDark, thickness = 1.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    navTabs.forEachIndexed { index, tab ->
                        val isSelected = selectedTab == index
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedTab = index },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(42.dp)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        if (isSelected) {
                                            Brush.horizontalGradient(listOf(AccentPurpleDeep, AccentPurple))
                                        } else {
                                            Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                                        }
                                    )
                            )
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (isSelected) AccentPurple else TextMuted,
                                modifier = Modifier
                                    .padding(top = 8.dp)
                                    .size(22.dp)
                            )
                            Text(
                                text = tab.label,
                                color = if (isSelected) AccentPurple else TextMuted,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> CatalogScreen(
                    uiState = uiState,
                    onSearchChange = viewModel::updateSearchQuery,
                    onRefresh = { viewModel.loadCatalogs(force = true) },
                    onItemClick = { item ->
                        viewModel.openMediaDetails(item)
                        showDetailScreen = 1
                    },
                    onGoToModules = { selectedTab = 3 }
                )
                1 -> FavoritesScreen(
                    uiState = uiState,
                    onItemClick = { item ->
                        viewModel.openMediaDetails(item)
                        showDetailScreen = 1
                    }
                )
                2 -> HistoryScreen(
                    uiState = uiState,
                    onOpen = { entry ->
                        viewModel.openWatched(entry)
                        showDetailScreen = 1
                    },
                    onRemove = { entry ->
                        viewModel.removeWatched(entry.mediaId, entry.episodeId)
                    },
                    onClear = viewModel::clearWatched
                )
                3 -> ModulesScreen(
                    uiState = uiState,
                    onToggleModule = viewModel::toggleModule,
                    onRemoveModule = viewModel::removeModule,
                    onAddSpecModule = { rawJson -> viewModel.addSpecModule(rawJson) },
                    onAddResolver = { rawJson -> viewModel.addResolver(rawJson) },
                    onToggleResolver = viewModel::toggleResolver,
                    onRemoveResolver = viewModel::removeResolver
                )
            }
        }
    }
}
