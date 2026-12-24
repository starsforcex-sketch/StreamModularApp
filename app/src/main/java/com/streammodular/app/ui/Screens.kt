package com.streammodular.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.streammodular.app.model.Episode
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.MediaType
import com.streammodular.app.model.ModuleType
import com.streammodular.app.model.ResolverConfig
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.WatchedEntry
import com.streammodular.app.spec.SpecModule
import com.streammodular.app.model.VideoServer
import kotlinx.coroutines.launch

val BgDark = Color(0xFF0D0E14)
val CardDark = Color(0xFF161722)
val SurfacePill = Color(0xFF1C1D2A)
val BorderDark = Color(0xFF282A3A)
val AccentPurple = Color(0xFF9D6BFF)
val AccentPurpleDeep = Color(0xFF7C4DFF)
val StarGold = Color(0xFFFFB800)
val TextMuted = Color(0xFF8E90A6)

@Composable
fun CatalogScreen(
    uiState: StreamUiState,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onSearchRemote: () -> Unit,
    onItemClick: (MediaItem) -> Unit
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()
    val tabs = listOf("Películas", "Series")

    val allItems = remember(uiState.catalogSections, uiState.searchQuery) {
        uiState.catalogSections.flatMap { it.items }.filter { item ->
            uiState.searchQuery.isBlank() || item.title.contains(uiState.searchQuery, ignoreCase = true)
        }
    }

    val haySeparacion = remember(allItems) {
        allItems.any { it.type != MediaType.SERIES } && allItems.any { it.type == MediaType.SERIES }
    }
    val movies = remember(allItems, haySeparacion) {
        if (haySeparacion) allItems.filter { it.type != MediaType.SERIES } else allItems
    }
    val series = remember(allItems, haySeparacion) {
        if (haySeparacion) allItems.filter { it.type == MediaType.SERIES } else allItems
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // Barra de búsqueda oscura redondeada estilo mockup
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shape = RoundedCornerShape(22.dp),
                color = SurfacePill,
                border = BorderStroke(1.dp, BorderDark)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Buscar",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (uiState.searchQuery.isEmpty()) {
                            Text(
                                text = "Buscar películas o series...",
                                color = TextMuted,
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = uiState.searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            cursorBrush = SolidColor(AccentPurple),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = "Recargar", tint = Color.White)
            }
        }

        val activeModuleNames = uiState.modules.filter { it.enabled }.joinToString(", ") { it.name }
        if (activeModuleNames.isNotBlank()) {
            Text(
                text = "Módulo en Inicio: $activeModuleNames",
                color = AccentPurple,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
            )
        } else {
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (uiState.searchQuery.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Buscar « ${uiState.searchQuery} » en el sitio",
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (uiState.isSearchingRemote) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = AccentPurple
                    )
                } else {
                    TextButton(onClick = onSearchRemote) {
                        Text("Buscar", color = AccentPurple, fontSize = 12.sp)
                    }
                }
            }
        }

        // Pestañas Películas | Series con indicador morado brillante (soporta tap y swipe)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            tabs.forEachIndexed { index, title ->
                val isSelected = pagerState.currentPage == index
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(index)
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = title,
                        color = if (isSelected) Color.White else TextMuted,
                        fontSize = 17.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    Box(
                        modifier = Modifier
                            .width(96.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (isSelected) {
                                    Brush.horizontalGradient(listOf(AccentPurpleDeep, AccentPurple))
                                } else {
                                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                                }
                            )
                    )
                }
            }
        }
        HorizontalDivider(color = BorderDark, thickness = 1.dp)

        if (uiState.isLoadingCatalogs) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = AccentPurple,
                trackColor = SurfacePill
            )
        }

        // HorizontalPager: deslizar a la derecha entra a Series, o picar "Series" arriba
        HorizontalPager(
            state = pagerState,
            reverseLayout = true,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val pageItems = if (page == 0) movies else series
            val emptyMsg = if (page == 0) {
                "No hay películas cargadas. Agrega un módulo URL o escanea una página."
            } else {
                "No hay series cargadas. Revisa el módulo JSON en Configuración."
            }

            if (pageItems.isEmpty() && !uiState.isLoadingCatalogs) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = emptyMsg,
                        color = TextMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(pageItems, key = { it.id + it.url }) { item ->
                        ModernMediaGridCard(item = item, onClick = { onItemClick(item) })
                    }
                }
            }
        }
    }
}

@Composable
fun ModernMediaGridCard(
    item: MediaItem,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, BorderDark)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.82f)
                    .background(SurfacePill)
            ) {
                if (!item.posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (item.type == MediaType.SERIES) Icons.Default.Tv else Icons.Default.Movie,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier
                            .size(42.dp)
                            .align(Alignment.Center)
                    )
                }

                // Degradado inferior sobre el póster
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Transparent,
                                    Color(0xCC0D0E14)
                                )
                            )
                        )
                )

                // Badge de calificación arriba a la derecha (★ 4.8)
                val ratingText = item.rating ?: "4.8"
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xB312131C)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = StarGold,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = ratingText,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Botón Play central translúcido
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(Color(0x9912131C)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Etiqueta de género abajo a la izquierda
                val badgeText = item.genre ?: if (item.type == MediaType.SERIES) "Serie" else "Película"
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xB31C1D2A),
                    border = BorderStroke(0.5.dp, BorderDark)
                ) {
                    Text(
                        text = badgeText,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            // Barra sutil morada si tiene servidores listos
            if (item.servers.isNotEmpty() || item.episodes.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(SurfacePill)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(2.dp)
                            .background(Brush.horizontalGradient(listOf(AccentPurpleDeep, AccentPurple)))
                    )
                }
            }

            Text(
                text = item.title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
fun FavoritesScreen(
    uiState: StreamUiState,
    onItemClick: (MediaItem) -> Unit
) {
    val favorites = remember(uiState.catalogSections, uiState.favoriteIds) {
        uiState.catalogSections
            .flatMap { it.items }
            .distinctBy { it.id }
            .filter { it.id in uiState.favoriteIds }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .padding(16.dp)
    ) {
        Text(
            text = "Favoritos",
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (favorites.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Aún no tienes favoritos. Toca el corazón en cualquier película o serie.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(favorites, key = { it.id }) { item ->
                    ModernMediaGridCard(item = item, onClick = { onItemClick(item) })
                }
            }
        }
    }
}

@Composable
fun ScannerScreen(
    uiState: StreamUiState,
    onUrlChange: (String) -> Unit,
    onScan: () -> Unit,
    onSaveAsModule: (String, String) -> Unit,
    onOpenMedia: (MediaItem) -> Unit,
    onScanEpisodeUrl: (String) -> Unit,
    onPlayServer: (VideoServer, String) -> Unit,
    onResolveServers: () -> Unit = {}
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var moduleName by remember { mutableStateOf("") }
    val result = uiState.scanResult

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .padding(16.dp)
    ) {
        Text(
            text = "Escáner Modular de URL",
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Pega cualquier URL de página, catálogo JSON o stream (.m3u8 / .mp4) para extraer catálogos, series y servidores de video.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
        )

        OutlinedTextField(
            value = uiState.scanUrlInput,
            onValueChange = onUrlChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("https://ejemplo.com/pelicula-o-catalogo") },
            leadingIcon = { Icon(Icons.Default.Link, contentDescription = null, tint = AccentPurple) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onScan,
                enabled = !uiState.isScanning && uiState.scanUrlInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = AccentPurpleDeep),
                modifier = Modifier.weight(1f)
            ) {
                if (uiState.isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Escaneando...")
                } else {
                    Text("Escanear URL")
                }
            }

            if (result != null && result.error == null) {
                OutlinedButton(onClick = {
                    moduleName = result.pageTitle.take(30)
                    showSaveDialog = true
                }) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Guardar")
                }
            }
        }

        val unresolved = result?.videoServers?.any { !it.isDirectPlayable } == true
        if (unresolved && uiState.resolvers.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onResolveServers,
                enabled = !uiState.isScanning,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Resolver servidores con scripts (${uiState.resolvers.count { it.enabled }})")
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (result != null) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (result.error != null) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            )
                        ) {
                            Text(
                                text = result.error,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                } else {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = CardDark),
                            border = BorderStroke(1.dp, BorderDark)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = result.pageTitle,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Tipo: ${result.detectedType.name} • Servidores: ${result.videoServers.size} • Episodios: ${result.episodes.size} • Catálogo: ${result.catalogItems.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentPurple,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }

                    if (result.videoServers.isNotEmpty()) {
                        item {
                            Text(
                                text = "Servidores de Video Extraídos",
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(result.videoServers) { server ->
                            ServerCard(
                                server = server,
                                onPlay = { onPlayServer(server, result.pageTitle) }
                            )
                        }
                    }

                    if (result.episodes.isNotEmpty()) {
                        item {
                            Text(
                                text = "Episodios / Capítulos Detectados",
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(result.episodes) { ep ->
                            EpisodeRow(
                                episode = ep,
                                onClick = { onScanEpisodeUrl(ep.url) }
                            )
                        }
                    }

                    if (result.catalogItems.isNotEmpty()) {
                        item {
                            Text(
                                text = "Catálogo Extraído (${result.catalogItems.size})",
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(result.catalogItems) { item ->
                            CatalogListRow(item = item, onClick = { onOpenMedia(item) })
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog && result != null) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Guardar como Módulo URL") },
            text = {
                OutlinedTextField(
                    value = moduleName,
                    onValueChange = { moduleName = it },
                    label = { Text("Nombre del módulo") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    onSaveAsModule(moduleName, result.scannedUrl)
                    showSaveDialog = false
                }) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
fun ModulesScreen(
    uiState: StreamUiState,
    onToggleModule: (String) -> Unit,
    onRemoveModule: (String) -> Unit,
    onAddSpecModule: (String) -> Unit,
    onAddResolver: (String) -> Unit,
    onToggleResolver: (String) -> Unit,
    onRemoveResolver: (String) -> Unit
) {
    var showModuleDialog by remember { mutableStateOf(false) }
    var showResolverDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Configuración",
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Agrega módulos JSON para leer cada sitio, y resolvers para convertir sus servidores en video directo.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Módulos JSON",
                        color = AccentPurple,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${uiState.modules.size} agregados · ${uiState.modules.count { it.enabled }} activos",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
                Button(
                    onClick = { showModuleDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPurpleDeep)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Agregar")
                }
            }
        }

        if (uiState.modules.isEmpty()) {
            item {
                Text(
                    text = "Todavía no hay módulos. Toca Agregar y pega la planilla JSON del sitio.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
            }
        }

        items(uiState.modules, key = { it.id }) { mod ->
            ModuleConfigCard(
                module = mod,
                onToggle = { onToggleModule(mod.id) },
                onRemove = { onRemoveModule(mod.id) }
            )
        }

        item {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Resolvers",
                        color = AccentPurple,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${uiState.resolvers.size} agregados · ${uiState.resolvers.count { it.enabled }} activos",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
                Button(
                    onClick = { showResolverDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPurpleDeep)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Agregar")
                }
            }
            Text(
                text = "Un resolver saca el video directo de un servidor concreto (se activa por host).",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (uiState.resolvers.isEmpty()) {
            item {
                Text(
                    text = "Todavía no hay resolvers.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
            }
        }

        items(uiState.resolvers, key = { it.id }) { resolver ->
            ResolverCard(
                resolver = resolver,
                onToggle = { onToggleResolver(resolver.id) },
                onRemove = { onRemoveResolver(resolver.id) }
            )
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    if (showModuleDialog) {
        AddSpecModuleDialog(
            onDismiss = { showModuleDialog = false },
            onConfirm = { rawJson ->
                onAddSpecModule(rawJson)
                showModuleDialog = false
            }
        )
    }

    if (showResolverDialog) {
        AddResolverDialog(
            onDismiss = { showResolverDialog = false },
            onConfirm = { name, hosts, script ->
                onAddResolver(rawJson)
                showResolverDialog = false
            }
        )
    }
}

@Composable
private fun ModuleConfigCard(
    module: UrlModuleConfig,
    onToggle: () -> Unit,
    onRemove: () -> Unit
) {
    val isSpec = module.moduleType == ModuleType.SPEC
    val resolverCount = remember(module.specJson) {
        if (isSpec) SpecModule.parse(module.specJson)?.resolvers?.size ?: 0 else 0
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, if (module.enabled) AccentPurple else BorderDark)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = module.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = module.baseUrl.ifBlank { module.fullCatalogUrl() },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isSpec) {
                        "Módulo JSON" + if (resolverCount > 0) " · $resolverCount resolvers" else ""
                    } else {
                        module.moduleType.name
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentPurple
                )
            }
            Switch(checked = module.enabled, onCheckedChange = { onToggle() })
            if (!module.isBuiltIn) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "Borrar", tint = TextMuted)
                }
            }
        }
    }
}

@Composable
fun AddSpecModuleDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var rawJson by remember { mutableStateOf("") }
    val error = SpecModule.validate(rawJson)
    val parsed = SpecModule.parse(rawJson)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Agregar módulo JSON") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Pega la planilla del sitio (formato streamer-modular/2). Con «Plantilla» se agrega una base mínima en modo automático: solo cambia modulo.baseUrl y inicio.peliculas por los del sitio.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { rawJson = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    label = { Text("Planilla JSON") },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    placeholder = { Text("{ \"formato\": \"streamer-modular/2\", ... }") }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { rawJson = SPEC_EXAMPLE_JSON }) {
                        Text("Ejemplo")
                    }
                    TextButton(onClick = { rawJson = SPEC_TEMPLATE_JSON }) {
                        Text("Plantilla")
                    }
                    TextButton(onClick = { rawJson = "" }) {
                        Text("Limpiar")
                    }
                }
                Text(
                    text = when {
                        rawJson.isBlank() -> "Pega la planilla o toca «Usar ejemplo»."
                        error != null -> "⚠ $error"
                        else -> "✓ ${parsed?.nombre.orEmpty()} · ${parsed?.baseUrl.orEmpty()}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (rawJson.isNotBlank() && error == null) AccentPurple else StarGold
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(rawJson) },
                enabled = rawJson.isNotBlank() && error == null
            ) {
                Text("Agregar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaDetailScreen(
    media: MediaItem,
    servers: List<VideoServer>,
    isLoading: Boolean,
    isFavorite: Boolean,
    expandedEpisodeId: String?,
    extractingEpisodeIds: Set<String>,
    onToggleFavorite: () -> Unit,
    onReload: () -> Unit,
    onBack: () -> Unit,
    onSelectEpisode: (Episode) -> Unit,
    onExtractAllEpisodes: () -> Unit,
    onPlayServer: (VideoServer, String) -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val seasons = remember(media.episodes) {
        media.episodes.map { it.seasonNumber }.distinct().sorted()
    }
    // La temporada se reinicia al abrir otra ficha: recordar(seasons) solo dejaba una
    // temporada inexistente seleccionada y la lista aparecia vacia.
    var selectedSeason by remember(media.url, seasons) { mutableStateOf<Int?>(null) }
    val activeSeason = selectedSeason?.takeIf { seasons.contains(it) }

    val visibleEpisodes = remember(media.episodes, activeSeason) {
        if (activeSeason == null) media.episodes else media.episodes.filter { it.seasonNumber == activeSeason }
    }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                title = {
                    Text(media.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                actions = {
                    IconButton(onClick = onReload) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Recargar ficha",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Favorito",
                            tint = if (isFavorite) AccentPurple else Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BgDark,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (!media.posterUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = media.posterUrl,
                            contentDescription = media.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(114.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = media.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!media.year.isNullOrBlank()) {
                                AssistChip(onClick = {}, label = { Text(media.year) })
                            }
                            if (!media.genre.isNullOrBlank()) {
                                AssistChip(onClick = {}, label = { Text(media.genre) })
                            }
                        }
                        if (media.effectiveEpisodeCount > 0) {
                            Spacer(modifier = Modifier.height(6.dp))
                            val seasonLabel = if (seasons.size > 1) " • ${seasons.size} temporadas" else ""
                            Text(
                                text = "${media.effectiveEpisodeCount} capítulos$seasonLabel",
                                style = MaterialTheme.typography.labelLarge,
                                color = AccentPurple,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (!media.description.isNullOrBlank()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        border = BorderStroke(1.dp, BorderDark)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Sinopsis",
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = media.description,
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }
            }

            if (media.description.isNullOrBlank() && !isLoading) {
                item {
                    Text(
                        text = "Sin sinopsis en esta página.",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            if (isLoading) {
                item {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = AccentPurple,
                        trackColor = SurfacePill
                    )
                }
            }

            if (servers.isNotEmpty() && media.episodes.isEmpty()) {
                item {
                    Text(
                        text = "Servidores de Video (${servers.size})",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                items(servers) { server ->
                    ServerCard(
                        server = server,
                        onPlay = { onPlayServer(server, media.title) }
                    )
                }
            }

            if (media.episodes.isEmpty() && (media.totalEpisodes ?: 0) > 0) {
                item {
                    Column {
                        Text(
                            text = "${media.totalEpisodes} capítulos en el sitio (la lista no se pudo leer).",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (!media.diagnostic.isNullOrBlank()) {
                            Text(
                                text = media.diagnostic,
                                color = TextMuted,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            if (!isLoading && media.episodes.isEmpty() && servers.isEmpty()) {
                item {
                    Column {
                        Text(
                            text = "No se pudieron leer episodios ni servidores de esta página.",
                            color = StarGold,
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (!media.diagnostic.isNullOrBlank()) {
                            Text(
                                text = media.diagnostic,
                                color = TextMuted,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = onReload) {
                                Text("Reintentar", color = AccentPurple)
                            }
                            TextButton(onClick = { uriHandler.openUri(media.url) }) {
                                Text("Abrir en navegador", color = TextMuted)
                            }
                        }
                    }
                }
            }

            if (media.episodes.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Capítulos (${media.effectiveEpisodeCount})",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (media.episodes.any { it.servers.isEmpty() }) {
                            TextButton(onClick = onExtractAllEpisodes) {
                                Text("Extraer todos", color = AccentPurple)
                            }
                        }
                    }

                    if (seasons.size > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            FilterChip(
                                selected = activeSeason == null,
                                onClick = { selectedSeason = null },
                                label = { Text("Todas") }
                            )
                            seasons.forEach { s ->
                                FilterChip(
                                    selected = activeSeason == s,
                                    onClick = { selectedSeason = s },
                                    label = { Text("Temp. $s") }
                                )
                            }
                        }
                    }
                }

                items(
                    visibleEpisodes,
                    key = { "${it.id}·${it.seasonNumber}·${it.episodeNumber}" }
                ) { ep ->
                    EpisodeRow(
                        episode = ep,
                        isExpanded = expandedEpisodeId == ep.id,
                        isExtracting = ep.id in extractingEpisodeIds,
                        onClick = { onSelectEpisode(ep) },
                        onPlayServer = { server ->
                            onPlayServer(server, "${media.title} · ${ep.title}")
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun ServerCard(
    server: VideoServer,
    onPlay: () -> Unit
) {
    val uriHandler = LocalUriHandler.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, BorderDark)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "${server.streamType.name} • ${server.quality}",
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentPurple
                )
                Text(
                    text = server.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (server.canPlayInApp) {
                Button(
                    onClick = onPlay,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPurpleDeep)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Ver")
                }
            } else {
                OutlinedButton(onClick = { runCatching { uriHandler.openUri(server.url) } }) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Abrir")
                }
            }
        }
    }
}

@Composable
fun EpisodeRow(
    episode: Episode,
    isExpanded: Boolean = false,
    isExtracting: Boolean = false,
    onClick: () -> Unit,
    onPlayServer: (VideoServer) -> Unit = {}
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, if (isExpanded) AccentPurple else BorderDark)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "T${episode.seasonNumber} · E${episode.episodeNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentPurple
                        )
                        if (episode.servers.isNotEmpty()) {
                            Text(
                                text = "${episode.servers.size} servidor(es)",
                                style = MaterialTheme.typography.labelSmall,
                                color = StarGold
                            )
                        }
                    }
                    Text(
                        text = episode.title,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isExtracting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = AccentPurple
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Extraer servidores",
                        tint = AccentPurple
                    )
                }
            }

            if (isExpanded && episode.servers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = BorderDark)
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    episode.servers.forEach { server ->
                        ServerCard(
                            server = server,
                            onPlay = { onPlayServer(server) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CatalogListRow(
    item: MediaItem,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, BorderDark)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!item.posterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = item.posterUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 52.dp, height = 74.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.type.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentPurple
                )
            }
        }
    }
}


/** Plantilla mínima: todo se deduce del HTML (tipo "auto"). Solo hay que poner el sitio. */
private val SPEC_TEMPLATE_JSON = """
{
  "formato": "streamer-modular/2",
  "modulo": { "nombre": "Mi sitio", "baseUrl": "https://ejemplo.com", "version": 1 },
  "inicio": {
    "peliculas": "/",
    "series": "/",
    "tarjeta": "article",
    "titulo": "h3",
    "poster": "img"
  },
  "buscador": { "ruta": "/buscar?q={q}", "tarjeta": "article" },
  "ficha": { "sinopsis": "", "generos": "", "portada": "" },
  "temporadas": { "bloque": "NO_APLICA" },
  "capitulos": { "tipo": "auto", "variable": "", "urlPatron": "", "endpoint": "", "enlace": "" },
  "servidores": { "tipo": "auto", "variable": "", "endpoint": "", "selector": "" },
  "resolvers": []
}
""".trimIndent()

/** Planilla de ejemplo ("streamer-modular/2") para probar el motor de módulos. */
private val RESOLVER_EXAMPLE_JSON = """
{
  "nombre": "Netu",
  "coincide": "netu.tv,netu.io,netu.cc,hqq.tv,hqq.ac,waaw.to",
  "selector": "",
  "patron": "(?:file|src)\\s*:\\s*[\"'](https?://[^\"']+\\.(?:m3u8|mp4)[^\"']*)[\"']",
  "atributo": ""
}
""".trimIndent()

private val SPEC_EXAMPLE_JSON = """
{
  "formato": "streamer-modular/2",
  "modulo": {
    "nombre": "TioAnime",
    "baseUrl": "https://tioanime.com",
    "version": 2
  },
  "inicio": {
    "peliculas": "/directorio",
    "series": "/directorio",
    "tarjeta": "article.anime",
    "titulo": "h3.title",
    "poster": "img"
  },
  "buscador": {
    "ruta": "/directorio?q={q}",
    "tarjeta": "article.anime"
  },
  "ficha": {
    "sinopsis": "p.sinopsis",
    "generos": "p.genres a",
    "portada": ".thumb img"
  },
  "temporadas": {
    "bloque": "NO_APLICA"
  },
  "capitulos": {
    "tipo": "javascript",
    "variable": "var episodes =",
    "urlPatron": "/ver/{slug}-{n}",
    "endpoint": "",
    "enlace": ""
  },
  "servidores": {
    "tipo": "javascript",
    "variable": "var videos =",
    "endpoint": "",
    "selector": ""
  },
  "resolvers": [
    {
      "nombre": "Netu",
      "coincide": "netu.tv,netu.io,netu.cc,hqq.tv,hqq.ac,waaw.to",
      "selector": "",
      "patron": "(?:file|src)\\s*:\\s*[\"'](https?://[^\"']+\\.(?:m3u8|mp4)[^\"']*)[\"']",
      "atributo": ""
    },
    {
      "nombre": "YourUpload",
      "coincide": "yourupload.com",
      "selector": "video source, video",
      "patron": "file\\s*:\\s*[\"']([^\"']+)[\"']",
      "atributo": "src"
    },
    {
      "nombre": "Okru",
      "coincide": "ok.ru",
      "selector": "",
      "patron": "videoSrc\\s*=\\s*[\"']([^\"']+)[\"']",
      "atributo": ""
    },
    {
      "nombre": "Voe",
      "coincide": "voe.sx",
      "selector": "",
      "patron": "\"hls\"\\s*:\\s*\"([^\"]+\\.m3u8[^\"]*)\"",
      "atributo": ""
    },
    {
      "nombre": "Streamtape",
      "coincide": "streamtape.com",
      "selector": "",
      "patron": "ideoooolink['\"]\\)\\.innerHTML\\s*=\\s*['\"]([^'\"]+)['\"]",
      "atributo": ""
    },
    {
      "nombre": "Filemoon",
      "coincide": "filemoon",
      "selector": "",
      "patron": "file\\s*:\\s*[\"']([^\"']+\\.m3u8[^\"']*)[\"']",
      "atributo": ""
    }
  ]
}
""".trimIndent()

// ---------------- Resolvers de video (scripts) ----------------

private val RESOLVER_EXAMPLE_SCRIPT = """
const html = input.html || await fetchText(input.url, { Referer: input.referer });
const match = html.match(/(https?:\/\/[^"'\s]+?\.m3u8[^"'\s]*)/i);
if (!match) return [];
return [{ name: "Principal", url: match[1], type: "hls", headers: { Referer: input.referer } }];
""".trimIndent()

@Composable
fun HistoryScreen(
    uiState: StreamUiState,
    onOpen: (WatchedEntry) -> Unit,
    onRemove: (WatchedEntry) -> Unit,
    onClear: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Vistos",
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${uiState.watched.size} títulos en el historial",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
                if (uiState.watched.isNotEmpty()) {
                    TextButton(onClick = onClear) {
                        Text("Vaciar", color = TextMuted, fontSize = 12.sp)
                    }
                }
            }
        }

        if (uiState.watched.isEmpty()) {
            item {
                Text(
                    text = "Aquí aparecerá lo que vayas reproduciendo, con temporada, episodio y servidor.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        }

        items(uiState.watched, key = { "${it.mediaId}-${it.episodeId}" }) { entry ->
            HistoryCard(
                entry = entry,
                onOpen = { onOpen(entry) },
                onRemove = { onRemove(entry) }
            )
        }
    }
}

@Composable
private fun HistoryCard(
    entry: WatchedEntry,
    onOpen: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, BorderDark)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!entry.posterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = entry.posterUrl,
                    contentDescription = entry.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(54.dp)
                        .height(78.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .width(54.dp)
                        .height(78.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfacePill),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = AccentPurple
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val detail = buildString {
                    if (entry.episodeNumber > 0) {
                        append("T${entry.seasonNumber} · E${entry.episodeNumber}")
                        val episodeTitle = entry.episodeTitle
                        if (!episodeTitle.isNullOrBlank()) append(" · $episodeTitle")
                    } else {
                        append("Película")
                    }
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentPurple,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${entry.serverName} · ${relativeTime(entry.timestamp)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Quitar del historial",
                    tint = TextMuted
                )
            }
        }
    }
}

private fun relativeTime(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    val diff = System.currentTimeMillis() - timestamp
    val minutes = diff / 60_000
    val hours = diff / 3_600_000
    val days = diff / 86_400_000
    return when {
        minutes < 1 -> "ahora"
        minutes < 60 -> "hace $minutes min"
        hours < 24 -> "hace $hours h"
        days < 30 -> "hace $days d"
        else -> "hace ${days / 30} meses"
    }
}

@Composable
private fun ResolverCard(
    resolver: ResolverConfig,
    onToggle: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, if (resolver.enabled) AccentPurple else BorderDark)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = resolver.name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (resolver.hosts.isEmpty()) {
                            "Sin hosts: no se aplica a ningún servidor"
                        } else {
                            resolver.hostLabel
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(checked = resolver.enabled, onCheckedChange = { onToggle() })
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = TextMuted)
                }
            }

            if (resolver.script.isBlank() && resolver.patron.isNotBlank()) {
                Surface(
                    color = SurfacePill,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "patrón: ${resolver.patron}",
                        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                        color = TextMuted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (resolver.script.isNotBlank()) {
                Surface(
                    color = SurfacePill,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = resolver.script.lines().take(4).joinToString("\n"),
                        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                        color = TextMuted,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddResolverDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var rawJson by remember { mutableStateOf("") }
    val parseados = remember(rawJson) { ResolverConfig.parse(rawJson) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuevo Resolver") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { rawJson = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    label = { Text("JSON del resolver") },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    placeholder = {
                        Text(
                            text = RESOLVER_EXAMPLE_JSON,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                )
                Text(
                    text = when {
                        rawJson.isBlank() -> "Pegá el JSON y listo: basta nombre, coincide (hosts) y patron o script."
                        parseados.isEmpty() -> "No pude leerlo: hacen falta \"coincide\" y \"patron\" (o \"script\")."
                        parseados.size == 1 -> "✓ ${parseados.first().name} · ${parseados.first().hostLabel}"
                        else -> "✓ ${parseados.size} resolvers: ${parseados.joinToString { it.name }}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (rawJson.isNotBlank() && parseados.isEmpty()) StarGold else TextMuted
                )
                TextButton(onClick = { rawJson = RESOLVER_EXAMPLE_JSON }) {
                    Text("Usar ejemplo (Netu)")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(rawJson) },
                enabled = parseados.isNotEmpty()
            ) {
                Text("Agregar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
