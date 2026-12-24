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

    val movies = remember(allItems) {
        allItems.filter { it.type != MediaType.SERIES }
    }
    val series = remember(allItems) {
        allItems.filter { it.type == MediaType.SERIES }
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
                "No hay series cargadas. Desliza o agrega una URL de series."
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
    onActivateModuleForHome: (String) -> Unit,
    onScanSubdomainOrRoute: (String) -> Unit,
    onRemoveModule: (String) -> Unit,
    onRefresh: () -> Unit,
    onAddModule: (String, String, ModuleType, String, String, String, String, String, String) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showSpecDialog by remember { mutableStateOf(false) }
    var quickUrl by remember { mutableStateOf("") }
    var quickName by remember { mutableStateOf("") }

    Scaffold(
        containerColor = BgDark,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = AccentPurpleDeep,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = "Opciones avanzadas")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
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
                    text = "Las planillas JSON dicen cómo leer cada sitio: catálogo, búsqueda, ficha, capítulos, servidores y sus resolvers. La página se toma de la planilla activa, así que no hace falta pegar URLs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
                )

                val specCount = uiState.modules.count { it.moduleType == ModuleType.SPEC }
                val specActive = uiState.modules.count { it.moduleType == ModuleType.SPEC && it.enabled }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Scripts · planillas JSON",
                            color = AccentPurple,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$specCount agregadas · $specActive activas",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = { showSpecDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPurpleDeep),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Agregar planilla JSON")
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !uiState.isLoadingCatalogs,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (uiState.isLoadingCatalogs) "Conectando..." else "Conectar y extraer todo")
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "¿Sitio sin planilla? Escaneo automático por URL",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )

                // Tarjeta directa para ingresar el URL del módulo
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderDark)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = quickName,
                            onValueChange = { quickName = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Nombre del módulo (opcional)") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = quickUrl,
                            onValueChange = { quickUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("URL de la página") },
                            placeholder = { Text("https://tupagina.com") },
                            leadingIcon = { Icon(Icons.Default.Link, contentDescription = null, tint = AccentPurple) },
                            singleLine = true
                        )
                        Button(
                            onClick = {
                                if (quickUrl.isNotBlank()) {
                                    onAddModule(
                                        quickName.ifBlank { quickUrl },
                                        quickUrl,
                                        ModuleType.HTML_AUTO,
                                        "",
                                        "",
                                        "",
                                        "",
                                        "",
                                        ""
                                    )
                                    quickUrl = ""
                                    quickName = ""
                                }
                            },
                            enabled = quickUrl.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentPurpleDeep),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Agregar, Escanear Subdominios y Actualizar Inicio")
                        }
                    }
                }
            }

            items(uiState.modules, key = { it.id }) { mod ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, if (mod.enabled) AccentPurple else BorderDark)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mod.name,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = mod.fullCatalogUrl(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = mod.enabled,
                                onCheckedChange = { onToggleModule(mod.id) }
                            )
                            if (!mod.isBuiltIn) {
                                IconButton(onClick = { onRemoveModule(mod.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = TextMuted)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AssistChip(
                                onClick = {},
                                label = { Text(mod.moduleType.name) }
                            )
                            if (mod.moduleType == ModuleType.SPEC) {
                                val specResolvers = remember(mod.specJson) {
                                    SpecModule.parse(mod.specJson)?.resolvers?.size ?: 0
                                }
                                AssistChip(
                                    onClick = {},
                                    label = { Text("$specResolvers resolvers") }
                                )
                            }
                            OutlinedButton(onClick = { onActivateModuleForHome(mod.id) }) {
                                Text("Usar solo este en Inicio", fontSize = 12.sp)
                            }
                        }

                        if (mod.discoveredSubdomains.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Subdominios encontrados (${mod.discoveredSubdomains.size}) — toca para escanear:",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentPurple
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                mod.discoveredSubdomains.take(4).forEach { sub ->
                                    AssistChip(
                                        onClick = { onScanSubdomainOrRoute(sub) },
                                        label = {
                                            Text(
                                                sub.removePrefix("https://").removePrefix("http://"),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        if (mod.discoveredRoutes.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Rutas de inicio/películas/series (${mod.discoveredRoutes.size}):",
                                style = MaterialTheme.typography.labelSmall,
                                color = StarGold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                mod.discoveredRoutes.take(5).forEach { route ->
                                    Text(
                                        text = "• $route",
                                        color = TextMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onScanSubdomainOrRoute(route) }
                                            .padding(vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSpecDialog) {
        AddModuleDialog(
            initialType = ModuleType.SPEC,
            onDismiss = { showSpecDialog = false },
            onConfirm = { name, url, type, itemSel, titleSel, linkSel, imgSel, script, spec ->
                onAddModule(name, url, type, itemSel, titleSel, linkSel, imgSel, script, spec)
                showSpecDialog = false
            }
        )
    }

    if (showAddDialog) {
        AddModuleDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { name, url, type, itemSel, titleSel, linkSel, imgSel, script, spec ->
                onAddModule(name, url, type, itemSel, titleSel, linkSel, imgSel, script, spec)
                showAddDialog = false
            }
        )
    }
}

@Composable
fun AddModuleDialog(
    initialType: ModuleType = ModuleType.HTML_AUTO,
    onDismiss: () -> Unit,
    onConfirm: (String, String, ModuleType, String, String, String, String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(initialType) }
    var itemSelector by remember { mutableStateOf("") }
    var titleSelector by remember { mutableStateOf("") }
    var linkSelector by remember { mutableStateOf("") }
    var imageSelector by remember { mutableStateOf("") }
    var scriptCode by remember { mutableStateOf("") }
    var specJson by remember { mutableStateOf("") }

    val specError = if (type == ModuleType.SPEC) SpecModule.validate(specJson) else null
    val parsedSpec = if (type == ModuleType.SPEC) SpecModule.parse(specJson) else null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuevo Módulo URL") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL Base / Catálogo") },
                    placeholder = { Text("https://...") },
                    singleLine = true
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ModuleType.entries.forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = { type = t },
                            label = { Text(t.name.replace("_", " "), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                if (type == ModuleType.CSS_RULES) {
                    OutlinedTextField(
                        value = itemSelector,
                        onValueChange = { itemSelector = it },
                        label = { Text("Selector CSS de tarjeta (ej. article.card)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = titleSelector,
                        onValueChange = { titleSelector = it },
                        label = { Text("Selector título (opcional)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = linkSelector,
                        onValueChange = { linkSelector = it },
                        label = { Text("Selector enlace (opcional)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = imageSelector,
                        onValueChange = { imageSelector = it },
                        label = { Text("Selector imagen (opcional)") },
                        singleLine = true
                    )
                }
                if (type == ModuleType.SCRIPT) {
                    Text(
                        text = "Script de página: recibe input.url, input.html, input.mode y debe devolver { items, episodes, servers, title, poster }. Usa fetchText(url, headers) para pedir más páginas.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    OutlinedTextField(
                        value = scriptCode,
                        onValueChange = { scriptCode = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp),
                        label = { Text("Código JS") },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                        placeholder = { Text("return { items: [] };") }
                    )
                }
                if (type == ModuleType.SPEC) {
                    Text(
                        text = "Planilla JSON: define inicio, buscador, ficha, capítulos y servidores (DOM, variable JS o endpoint) y sus resolvers con regex. El nombre y la URL se toman de la propia planilla.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    OutlinedTextField(
                        value = specJson,
                        onValueChange = { specJson = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp),
                        label = { Text("Planilla JSON") },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                        placeholder = { Text("{ \"formato\": \"streamer-modular/2\", ... }") }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { specJson = SPEC_EXAMPLE_JSON }) {
                            Text("Usar ejemplo")
                        }
                        TextButton(onClick = { specJson = "" }) {
                            Text("Limpiar")
                        }
                    }
                    val statusText = when {
                        specJson.isBlank() -> "Pega la planilla o toca \"Usar ejemplo\"."
                        specError != null -> "⚠ $specError"
                        else -> "✓ ${parsedSpec?.nombre.orEmpty()} · ${parsedSpec?.baseUrl.orEmpty()}"
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (specJson.isNotBlank() && specError == null) AccentPurple else StarGold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (type == ModuleType.SPEC) {
                        onConfirm(
                            parsedSpec?.nombre ?: name,
                            parsedSpec?.baseUrl ?: url,
                            type,
                            "",
                            "",
                            "",
                            "",
                            "",
                            specJson
                        )
                    } else {
                        onConfirm(
                            name,
                            url,
                            type,
                            itemSelector,
                            titleSelector,
                            linkSelector,
                            imageSelector,
                            scriptCode,
                            ""
                        )
                    }
                },
                enabled = if (type == ModuleType.SPEC) {
                    specJson.isNotBlank() && specError == null
                } else {
                    url.isNotBlank()
                }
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
    onBack: () -> Unit,
    onSelectEpisode: (Episode) -> Unit,
    onExtractAllEpisodes: () -> Unit,
    onPlayServer: (VideoServer, String) -> Unit
) {
    val seasons = remember(media.episodes) {
        media.episodes.map { it.seasonNumber }.distinct().sorted()
    }
    var selectedSeason by remember(seasons) { mutableStateOf<Int?>(null) }

    val visibleEpisodes = remember(media.episodes, selectedSeason) {
        if (selectedSeason == null) media.episodes else media.episodes.filter { it.seasonNumber == selectedSeason }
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
                                selected = selectedSeason == null,
                                onClick = { selectedSeason = null },
                                label = { Text("Todas") }
                            )
                            seasons.forEach { s ->
                                FilterChip(
                                    selected = selectedSeason == s,
                                    onClick = { selectedSeason = s },
                                    label = { Text("Temp. $s") }
                                )
                            }
                        }
                    }
                }

                items(visibleEpisodes, key = { it.id }) { ep ->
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


/** Planilla de ejemplo ("streamer-modular/2") para probar el motor de módulos. */
private val SPEC_EXAMPLE_JSON = """
{
  "formato": "streamer-modular/2",
  "modulo": {
    "nombre": "TioAnime",
    "baseUrl": "https://tioanime.com",
    "version": 1
  },
  "inicio": {
    "peliculas": "/directorio",
    "series": "/directorio",
    "tarjeta": "article",
    "titulo": "h3",
    "poster": "img"
  },
  "buscador": {
    "ruta": "/directorio?q={q}",
    "tarjeta": "article"
  },
  "ficha": {
    "sinopsis": ".sinopsis, .Description p",
    "generos": ".generos a, .genres a",
    "portada": ".poster img, .AnimeCover img"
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
      "nombre": "YourUpload",
      "coincide": "yourupload.com",
      "selector": "video source, video",
      "patron": "file\\s*:\\s*[\\"']([^\\"']+)[\\"']",
      "atributo": "src"
    },
    {
      "nombre": "Okru",
      "coincide": "ok.ru",
      "selector": "",
      "patron": "videoSrc\\s*=\\s*[\\"']([^\\"']+)[\\"']",
      "atributo": ""
    },
    {
      "nombre": "Streamtape",
      "coincide": "streamtape.com",
      "selector": "",
      "patron": "ideoooolink['\\"]\\)\\.innerHTML\\s*=\\s*['\\"]([^'\\"]+)['\\"]",
      "atributo": ""
    },
    {
      "nombre": "Mega",
      "coincide": "mega.nz",
      "selector": "",
      "patron": "file\\s*:\\s*[\\"']([^\\"']+\\.(?:mp4|m3u8)[^\\"']*)[\\"']",
      "atributo": ""
    },
    {
      "nombre": "Voe",
      "coincide": "voe.sx",
      "selector": "",
      "patron": "json\\">\\[\\"([^\\"]+)\\"\\]</script>",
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
fun ResolversScreen(
    uiState: StreamUiState,
    onAddResolver: (String, String, String) -> Unit,
    onToggleResolver: (String) -> Unit,
    onRemoveResolver: (String) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = BgDark,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = AccentPurpleDeep,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = "Nuevo resolver")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "Resolvers de Video",
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Un resolver es un script JS que convierte la página de un servidor (embed) en streams reproducibles. Se aplica solo cuando el host del servidor coincide con los hosts del resolver.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderDark)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Contrato del script",
                            color = AccentPurple,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Disponibles: input.url, input.html, input.referer, input.pageUrl, fetchText(url, headers) y fetchJson(url, headers). Devuelve un array de streams o { servers: [...] }.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                        Surface(
                            color = SurfacePill,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = RESOLVER_EXAMPLE_SCRIPT,
                                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                color = Color.White,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Text(
                            text = "Los scripts usan la conexión de la app: instala solo scripts de fuentes que conozcas.",
                            style = MaterialTheme.typography.labelSmall,
                            color = StarGold
                        )
                    }
                }
            }

            if (uiState.resolvers.isEmpty()) {
                item {
                    Text(
                        text = "Todavía no hay resolvers. Toca + para agregar el primero.",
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
        }
    }

    if (showAddDialog) {
        AddResolverDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { name, hosts, script ->
                onAddResolver(name, hosts, script)
                showAddDialog = false
            }
        )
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
    onConfirm: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var hosts by remember { mutableStateOf("") }
    var script by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuevo Resolver") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Nombre") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = hosts,
                    onValueChange = { hosts = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Hosts del servidor (separados por coma)") },
                    placeholder = { Text("waaw.to, netu.tv, filemoon.sx") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = script,
                    onValueChange = { script = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    label = { Text("Script JS") },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    placeholder = { Text("return [{ url: 'https://...m3u8' }];") }
                )
                Text(
                    text = "Se usa también el botón \"Resolver\" del reproductor cuando un servidor falla.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, hosts, script) },
                enabled = hosts.isNotBlank() && script.isNotBlank()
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
