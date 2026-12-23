package com.streamer.app

import android.content.Context
import android.os.Bundle
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import android.content.pm.ActivityInfo
import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.streamer.extractor.*
import com.streamer.model.*
import com.streamer.player.InternalPlayer
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

// Paleta de la referencia: fondo casi negro, acento degradado cian -> morado
private val Bg = Color(0xFF07070D)
private val SurfaceDark = Color(0xFF14141E)
private val SearchBg = Color(0xFF1B1B27)
private val Cyan = Color(0xFF22D3EE)
private val Purple = Color(0xFFA855F7)
private val GrayText = Color(0xFF9CA3AF)
private val AccentGradient = Brush.horizontalGradient(listOf(Cyan, Purple))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Purple, secondary = Cyan, background = Bg,
                surface = SurfaceDark, onBackground = Color.White, onSurface = Color.White
            )) { Surface(Modifier.fillMaxSize(), color = Bg) { StreamerApp() } }
        }
    }
}

private sealed interface Screen {
    data object Home : Screen
    data object Downloads : Screen
    data object Favorites : Screen
    data object Settings : Screen
    data class Detail(val detail: MediaDetail) : Screen
    data class Player(val title: String, val servers: List<VideoServer>) : Screen
}

/** Un script o resolver guardado en Config., con su interruptor. */
private data class SavedEntry(val id: Long, val json: String, val enabled: Boolean)

private fun encodeEntries(entries: List<SavedEntry>): String {
    val array = JSONArray()
    entries.forEach { entry ->
        array.put(JSONObject()
            .put("id", entry.id)
            .put("json", entry.json)
            .put("enabled", entry.enabled))
    }
    return array.toString()
}

private fun decodeEntries(raw: String?): List<SavedEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).map { i ->
            val obj = array.getJSONObject(i)
            SavedEntry(
                id = obj.optLong("id", i.toLong()),
                json = obj.optString("json", ""),
                enabled = obj.optBoolean("enabled", true)
            )
        }
    }.getOrDefault(emptyList())
}

@Composable
private fun StreamerApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("source", Context.MODE_PRIVATE) }
    var config by remember {
        mutableStateOf(SourceConfig(
            baseUrl = prefs.getString("baseUrl", "") ?: "",
            moduleScript = prefs.getString("moduleScript", "") ?: "",
            subdomains = (prefs.getString("subdomains", "") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() },
            homePath = prefs.getString("homePath", "/") ?: "/",
            moviesPath = prefs.getString("moviesPath", "/peliculas") ?: "/peliculas",
            seriesPath = prefs.getString("seriesPath", "/series") ?: "/series"
        ))
    }
    var scripts by remember {
        mutableStateOf(
            decodeEntries(prefs.getString("scripts", null)).ifEmpty {
                val old = prefs.getString("moduleScript", "") ?: ""
                if (old.isBlank()) emptyList()
                else listOf(SavedEntry(1L, old, true))
            }
        )
    }
    var resolvers by remember {
        mutableStateOf(decodeEntries(prefs.getString("resolvers", null)))
    }
    var favorites by remember {
        mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet())
    }
    fun toggleFavorite(item: MediaItem) {
        favorites = if (item.id in favorites) favorites - item.id else favorites + item.id
        prefs.edit().putStringSet("favorites", favorites).apply()
    }

    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var sections by remember { mutableStateOf<List<CatalogSection>>(emptyList()) }
    var searchResults by remember { mutableStateOf<List<MediaItem>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun extractorFor(cfg: SourceConfig): SourceExtractor {
        val activeScripts = scripts.filter { it.enabled }
            .mapNotNull { ModuleScriptParser.parse(it.json) }
        val activeResolvers = resolvers.filter { it.enabled }
            .flatMap { ModuleScriptParser.parseResolvers(it.json) }
        val script = ModuleScriptParser.merge(activeScripts, activeResolvers)
        return if (cfg.baseUrl.isBlank() && script == null) SampleExtractor()
        else GenericHtmlExtractor(script)
    }

    fun load(cfg: SourceConfig = config) {
        loading = true; error = null
        scope.launch {
            runCatching { extractorFor(cfg).home(cfg) }
                .onSuccess { sections = it }
                .onFailure { error = it.message ?: "No se pudo cargar la fuente" }
            loading = false
        }
    }
    fun open(item: MediaItem) {
        loading = true; error = null
        scope.launch {
            runCatching { extractorFor(config).detail(config, item) }
                .onSuccess { screen = Screen.Detail(it) }
                .onFailure { error = it.message ?: "No se pudo abrir la ficha" }
            loading = false
        }
    }
    fun search(query: String) {
        if (query.isBlank()) { searchResults = null; searching = false; return }
        searching = true
        scope.launch {
            runCatching { extractorFor(config).search(config, query) }
                .onSuccess { searchResults = it }
                .onFailure { searchResults = emptyList(); error = it.message }
            searching = false
        }
    }
    LaunchedEffect(Unit) { load() }

    val allItems = sections.flatMap { it.items }.distinctBy { it.id }
    val showBottomBar = screen !is Screen.Player && screen !is Screen.Detail

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            if (showBottomBar) BottomBar(screen) { screen = it }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().background(Bg)) {
            when (val current = screen) {
                Screen.Home -> HomeScreen(
                    items = allItems, favorites = favorites, error = error,
                    searchResults = searchResults, searching = searching,
                    onSearch = ::search,
                    onRetry = { load() }, onOpen = ::open, onToggleFavorite = ::toggleFavorite
                )
                Screen.Downloads -> DownloadsScreen()
                Screen.Favorites -> FavoritesScreen(
                    items = allItems.filter { it.id in favorites },
                    favorites = favorites, onOpen = ::open, onToggleFavorite = ::toggleFavorite
                )
                Screen.Settings -> Settings(config, scripts, resolvers) { newConfig, newScripts, newResolvers ->
                    config = newConfig
                    scripts = newScripts
                    resolvers = newResolvers
                    prefs.edit()
                        .putString("baseUrl", newConfig.baseUrl)
                        .putString("moduleScript", newConfig.moduleScript)
                        .putString("scripts", encodeEntries(newScripts))
                        .putString("resolvers", encodeEntries(newResolvers))
                        .putString("subdomains", newConfig.subdomains.joinToString(","))
                        .putString("homePath", newConfig.homePath)
                        .putString("moviesPath", newConfig.moviesPath)
                        .putString("seriesPath", newConfig.seriesPath)
                        .apply()
                    screen = Screen.Home
                    load(newConfig)
                }
                is Screen.Detail -> Detail(
                    detail = current.detail,
                    isFavorite = current.detail.item.id in favorites,
                    onToggleFavorite = { toggleFavorite(current.detail.item) },
                    onBack = { screen = Screen.Home },
                    onPlay = { title, servers -> screen = Screen.Player(title, servers) },
                    onLoadServers = { pageUrl, done ->
                        scope.launch {
                            runCatching { extractorFor(config).servers(config, pageUrl) }
                                .onSuccess(done)
                                .onFailure { error = it.message }
                        }
                    }
                )
                is Screen.Player -> PlayerScreen(current.title, current.servers) { screen = Screen.Home }
            }
            if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Cyan)
        }
    }
}

/** Barra inferior como la referencia: Inicio · Descargas · Favoritos · Config. */
@Composable
private fun BottomBar(screen: Screen, onSelect: (Screen) -> Unit) {
    val entries = listOf(
        Triple("⌂", "Inicio", Screen.Home as Screen),
        Triple("⇩", "Descargas", Screen.Downloads as Screen),
        Triple("♡", "Favoritos", Screen.Favorites as Screen),
        Triple("⚙", "Config.", Screen.Settings as Screen)
    )
    Column(Modifier.background(Color(0xFF0D0D15))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF23232F)))
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            entries.forEach { (icon, label, target) ->
                val selected = screen == target
                Column(
                    Modifier.weight(1f).clickable { onSelect(target) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(icon, fontSize = 24.sp, color = if (selected) Cyan else GrayText)
                    Text(label, fontSize = 12.sp, color = if (selected) Color.White else GrayText)
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.width(36.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(if (selected) AccentGradient else Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.Transparent)))
                    )
                }
            }
        }
    }
}

/** Inicio como la referencia: buscador, pestañas Películas/Series y cuadrícula de tarjetas. */
@Composable
private fun HomeScreen(
    items: List<MediaItem>, favorites: Set<String>, error: String?,
    searchResults: List<MediaItem>?, searching: Boolean,
    onSearch: (String) -> Unit,
    onRetry: () -> Unit, onOpen: (MediaItem) -> Unit, onToggleFavorite: (MediaItem) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(MediaType.MOVIE) }
    LaunchedEffect(query) {
        if (query.isBlank()) { onSearch(""); return@LaunchedEffect }
        kotlinx.coroutines.delay(600)
        onSearch(query)
    }
    val visible = if (query.isNotBlank()) {
        (searchResults ?: items.filter { it.title.contains(query, ignoreCase = true) })
    } else {
        items.filter { it.type == tab }
    }

    Column(Modifier.fillMaxSize()) {
        // Buscador en píldora
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            placeholder = { Text("Buscar películas y series", color = GrayText) },
            leadingIcon = { Text("⌕", fontSize = 22.sp, color = GrayText) },
            singleLine = true, shape = RoundedCornerShape(28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = SearchBg, unfocusedContainerColor = SearchBg,
                focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                focusedTextColor = Color.White, unfocusedTextColor = Color.White
            )
        )
        // Pestañas con subrayado degradado
        Row(Modifier.fillMaxWidth()) {
            listOf(MediaType.MOVIE to "Películas", MediaType.SERIES to "Series").forEach { (type, label) ->
                val selected = tab == type
                Column(
                    Modifier.weight(1f).clickable { tab = type },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(label, fontSize = 22.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (selected) Color.White else GrayText)
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier.width(110.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(if (selected) AccentGradient else Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.Transparent)))
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF23232F)))

        if (error != null) {
            Column(Modifier.padding(18.dp)) {
                Text("No se pudo cargar: $error", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(8.dp))
                Button(onClick = onRetry) { Text("Reintentar") }
            }
        } else if (searching) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Cyan, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Buscando «$query» en la página…", color = GrayText)
            }
        } else if (visible.isEmpty()) {
            Text(
                if (query.isBlank()) "Sin títulos todavía. Agrega un script en Config."
                else "Nada coincide con «$query» en la página.",
                color = GrayText, modifier = Modifier.padding(18.dp)
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(18.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(visible) { item ->
                    PosterCard(item, item.id in favorites, { onToggleFavorite(item) }) { onOpen(item) }
                }
            }
        }
    }
}

/** Tarjeta de la referencia: póster completo, ★ arriba, género, título y progreso abajo. */
@Composable
private fun PosterCard(item: MediaItem, isFavorite: Boolean,
                       onToggleFavorite: () -> Unit, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(0.78f).clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF262633)).clickable(onClick = onClick)
    ) {
        if (item.posterUrl != null) {
            AsyncImage(model = item.posterUrl, contentDescription = item.title,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(item.title.take(1), Modifier.align(Alignment.Center),
                fontSize = 56.sp, fontWeight = FontWeight.Black, color = Purple)
        }
        // Degradado inferior para leer el título sobre el póster
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.55f).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))))
        )
        // Favorito
        Box(
            Modifier.align(Alignment.TopStart).padding(10.dp).size(34.dp).clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onToggleFavorite),
            contentAlignment = Alignment.Center
        ) {
            Text(if (isFavorite) "♥" else "♡", fontSize = 18.sp,
                color = if (isFavorite) Color(0xFFF472B6) else Color.White)
        }
        // Nota ★ 4.8
        item.rating?.let { rating ->
            Box(
                Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(String.format(Locale.US, "★ %.1f", rating), fontSize = 13.sp,
                    color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold)
            }
        }
        // Botón de reproducción si va empezada
        if (item.progress > 0f) {
            Box(
                Modifier.align(Alignment.Center).size(52.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("▶", color = Color.White, fontSize = 20.sp) }
        }
        // Género + título + progreso
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp)) {
            item.genres.firstOrNull()?.let { genre ->
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.18f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) { Text(genre, fontSize = 12.sp, color = Color.White) }
                Spacer(Modifier.height(6.dp))
            }
            Text(item.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.progress > 0f) {
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.25f))) {
                    Box(
                        Modifier.fillMaxWidth(item.progress.coerceIn(0f, 1f)).fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp)).background(AccentGradient)
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoritesScreen(items: List<MediaItem>, favorites: Set<String>,
                            onOpen: (MediaItem) -> Unit, onToggleFavorite: (MediaItem) -> Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Text("Favoritos", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        if (items.isEmpty()) {
            Text("Toca el ♡ de una tarjeta y aparecerá aquí.", color = GrayText)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2), modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(items) { item ->
                    PosterCard(item, item.id in favorites, { onToggleFavorite(item) }) { onOpen(item) }
                }
            }
        }
    }
}

@Composable
private fun DownloadsScreen() {
    Column(
        Modifier.fillMaxSize().padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("⇩", fontSize = 52.sp, color = Cyan)
        Spacer(Modifier.height(10.dp))
        Text("Descargas", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Aquí aparecerán los títulos que descargues para ver sin conexión.",
            color = GrayText, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Detail(detail: MediaDetail, isFavorite: Boolean, onToggleFavorite: () -> Unit,
                   onBack: () -> Unit, onPlay: (String, List<VideoServer>) -> Unit,
                   onLoadServers: (String, (List<VideoServer>) -> Unit) -> Unit) {
    var seasonIndex by remember { mutableIntStateOf(0) }
    var selectedEpisodeId by remember { mutableStateOf<String?>(null) }
    var episodeServers by remember { mutableStateOf<Pair<String, List<VideoServer>>?>(null) }
    var loadingServersFor by remember { mutableStateOf<String?>(null) }
    var synopsisExpanded by remember { mutableStateOf(false) }
    var episodesDescending by remember { mutableStateOf(false) }
    val item = detail.item
    val totalEpisodes = detail.seasons.sumOf { it.episodes.size }
    val percentage = (item.progress.coerceIn(0f, 1f) * 100).toInt()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Portada grande con botones circulares, como la referencia
        Box(Modifier.fillMaxWidth().aspectRatio(0.92f).background(Color(0xFF262633))) {
            val image = item.backdropUrl ?: item.posterUrl
            if (image != null) {
                AsyncImage(model = image, contentDescription = item.title,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Box(Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))))
            Box(
                Modifier.align(Alignment.TopStart).padding(16.dp).size(42.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) { Text("←", color = Color(0xFFF472B6), fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            Row(
                Modifier.align(Alignment.BottomEnd).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf("◎", "👁").forEach { icon ->
                    Box(
                        Modifier.size(42.dp).clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) { Text(icon, color = Color.White, fontSize = 16.sp) }
                }
                Box(
                    Modifier.size(42.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (isFavorite) "♥" else "♡", fontSize = 19.sp,
                        color = if (isFavorite) Color(0xFFF472B6) else Color.White)
                }
            }
        }

        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Géneros en chips
            if (item.genres.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(item.genres) { genre ->
                        Box(
                            Modifier.clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF23232F))
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) { Text(genre, fontSize = 14.sp, color = Color.White) }
                    }
                }
            }

            // Descripción con Ver más
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Descripción", fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                Text(if (synopsisExpanded) "Ver menos" else "Ver más",
                    fontSize = 13.sp, color = GrayText,
                    modifier = Modifier.clickable { synopsisExpanded = !synopsisExpanded })
            }
            Text(
                item.synopsis.ifBlank { "Sin sinopsis disponible." },
                color = Color(0xFFD1D5DB), lineHeight = 21.sp,
                maxLines = if (synopsisExpanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis
            )

            // Título
            Column {
                Text("Título", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(item.title, color = GrayText, fontSize = 15.sp)
            }

            // Datos: Tipo · Episodios · Estado · Último visto
            Row(Modifier.fillMaxWidth()) {
                InfoCell("▦", "Tipo",
                    if (item.type == MediaType.MOVIE) "Película" else "TV",
                    Modifier.weight(1f))
                InfoCell("▤", "Episodios",
                    if (item.type == MediaType.MOVIE) "1" else totalEpisodes.toString(),
                    Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth()) {
                InfoCell("○", "Estado",
                    item.status.ifBlank { item.year?.toString() ?: "—" },
                    Modifier.weight(1f))
                InfoCell("▶", "Último visto",
                    item.lastSeenEpisode?.toString() ?: "—",
                    Modifier.weight(1f))
            }

            // Porcentaje visto
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Porcentaje", fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text("$percentage%", fontSize = 14.sp, color = GrayText)
            }
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.18f))) {
                Box(
                    Modifier.fillMaxWidth(item.progress.coerceIn(0f, 1f)).fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp)).background(AccentGradient)
                )
            }

            // Película: un episodio con carátula; al tocarlo salen los servidores
            if (item.type == MediaType.MOVIE) {
                Text("Episodios", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                val expanded = selectedEpisodeId == "pelicula"
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (expanded) Color(0xFF1E1E30) else SurfaceDark)
                        .clickable { selectedEpisodeId = if (expanded) null else "pelicula" }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EpisodeCover(item.backdropUrl ?: item.posterUrl, item.title)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Episodio 1 · ${item.title}", fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("Toca para ver los servidores", fontSize = 12.sp, color = GrayText)
                        }
                        Text(if (expanded) "▾" else "▸", color = Cyan, fontSize = 18.sp)
                    }
                    if (expanded) {
                        Text("Servidores", fontWeight = FontWeight.Bold, color = Cyan)
                        if (detail.servers.isEmpty()) {
                            Text("No se encontraron servidores de video en esta página.",
                                fontSize = 13.sp, color = GrayText)
                        }
                        detail.servers.forEach { server ->
                            Button(onClick = { onPlay(item.title, detail.servers) },
                                Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
                                Text("▶  ${server.name} · ${server.quality}",
                                    fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Temporadas y episodios
            if (item.type == MediaType.SERIES && detail.seasons.isEmpty()) {
                Text("Episodios", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("No se encontraron temporadas ni episodios en esta página.", color = GrayText)
            }
            if (detail.seasons.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Episodios", fontSize = 19.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF23232F))
                            .clickable { episodesDescending = !episodesDescending },
                        contentAlignment = Alignment.Center
                    ) { Text("⇅", color = Color.White, fontSize = 15.sp) }
                }
                if (detail.seasons.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(detail.seasons) { index, season ->
                            FilterChip(selected = seasonIndex == index,
                                onClick = { seasonIndex = index; selectedEpisodeId = null },
                                label = { Text(season.title) })
                        }
                    }
                }
                val episodes = detail.seasons.getOrNull(seasonIndex)?.episodes.orEmpty()
                    .let { if (episodesDescending) it.reversed() else it }
                episodes.forEach { episode ->
                    val expanded = selectedEpisodeId == episode.id
                    val seen = episode.number <= (item.lastSeenEpisode ?: 0)
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(if (expanded) Color(0xFF1E1E30) else SurfaceDark)
                            .clickable {
                                selectedEpisodeId = episode.id
                                episodeServers = null
                                if (episode.servers.isNotEmpty()) {
                                    episodeServers = episode.title to episode.servers
                                } else if (episode.detailUrl.isNotBlank()) {
                                    loadingServersFor = episode.id
                                    onLoadServers(episode.detailUrl) { servers ->
                                        loadingServersFor = null
                                        episodeServers = episode.title to servers
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            EpisodeCover(
                                episode.thumbnailUrl ?: item.backdropUrl ?: item.posterUrl,
                                episode.title
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                if (episode.title.startsWith("Episodio", true) ||
                                    episode.title.startsWith("Capítulo", true)
                                ) episode.title else "Episodio ${episode.number} · ${episode.title}",
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                            Text("👁", fontSize = 15.sp,
                                color = if (seen) Cyan else GrayText)
                        }
                        if (episode.synopsis.isNotBlank() && expanded) {
                            Text(episode.synopsis, fontSize = 13.sp, color = GrayText)
                        }
                        if (expanded && loadingServersFor == episode.id) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp),
                                    color = Cyan, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Extrayendo servidores…", fontSize = 13.sp, color = GrayText)
                            }
                        }
                        if (expanded) {
                            episodeServers?.let { (title, servers) ->
                                Text("Servidores del episodio",
                                    fontWeight = FontWeight.Bold, color = Cyan)
                                if (servers.isEmpty()) {
                                    Text("No se encontraron servidores en la página de este episodio.",
                                        fontSize = 13.sp, color = GrayText)
                                }
                                servers.forEach { server ->
                                    Button(onClick = { onPlay(title, servers) },
                                        Modifier.fillMaxWidth().height(50.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
                                        Text("▶  ${server.name} · ${server.quality}",
                                            fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

/** Carátula de un episodio con botón de reproducir encima. */
@Composable
private fun EpisodeCover(image: String?, title: String) {
    Box(
        Modifier.width(104.dp).height(60.dp).clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF262633)),
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            AsyncImage(model = image, contentDescription = title,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(
            Modifier.size(30.dp).clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center
        ) { Text("▶", color = Color.White, fontSize = 13.sp) }
    }
}

@Composable
private fun InfoCell(icon: String, label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = 22.sp, color = GrayText)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(value, fontSize = 14.sp, color = GrayText)
        }
    }
}

@Composable
private fun PlayerScreen(title: String, servers: List<VideoServer>, onBack: () -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var message by remember { mutableStateOf<String?>(null) }
    var buffering by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    val selected = servers.getOrNull(index)
    val context = LocalContext.current
    val activity = context as? Activity

    fun setFullscreen(value: Boolean) {
        fullscreen = value
        val act = activity ?: return
        act.requestedOrientation = if (value) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val controller = WindowInsetsControllerCompat(act.window, act.window.decorView)
        if (value) {
            WindowCompat.setDecorFitsSystemWindows(act.window, false)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            WindowCompat.setDecorFitsSystemWindows(act.window, true)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) { onDispose { if (fullscreen) setFullscreen(false) } }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        if (!fullscreen) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("← Volver", color = Cyan) }
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            }
        }
        Box(
            if (fullscreen) Modifier.fillMaxSize()
            else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        ) {
            if (selected != null && index !in failed) {
                InternalPlayer(
                    selected,
                    Modifier.fillMaxSize(),
                    isFullscreen = fullscreen,
                    onToggleFullscreen = { setFullscreen(!fullscreen) },
                    onError = {
                        val nowFailed = failed + index
                        failed = nowFailed
                        val next = servers.indices.firstOrNull { it !in nowFailed }
                        if (next != null) {
                            message = "Servidor no soportado, probando siguiente…"
                            index = next
                        } else {
                            message = "No se pudo reproducir ningún servidor."
                        }
                    },
                    onBuffering = { buffering = it }
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        message ?: "Sin servidor disponible.",
                        color = GrayText, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            if (buffering) {
                CircularProgressIndicator(
                    Modifier.align(Alignment.Center), color = Cyan
                )
            }
        }
        if (!fullscreen) {
            message?.let {
                Text(it, color = Cyan, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            Spacer(Modifier.height(4.dp))
            Text("Cambiar servidor", Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.Bold)
            LazyRow(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(servers) { i, server ->
                    FilterChip(
                        selected = index == i,
                        onClick = {
                            index = i
                            failed = failed - i
                            message = null
                        },
                        label = {
                            Text(
                                "${server.name} · ${server.quality}" +
                                    if (i in failed) " ✕" else ""
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun Settings(
    config: SourceConfig,
    initialScripts: List<SavedEntry>,
    initialResolvers: List<SavedEntry>,
    onSave: (SourceConfig, List<SavedEntry>, List<SavedEntry>) -> Unit
) {
    var scripts by remember { mutableStateOf(initialScripts) }
    var resolvers by remember { mutableStateOf(initialResolvers) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Configuración", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Agrega tus scripts y resolvers. La página se toma del script " +
            "activado, no tienes que pegar ninguna URL.", color = GrayText, lineHeight = 21.sp)

        // Scripts de módulos: varios, con interruptor, + para agregar y borrar
        EntrySection(
            title = "Scripts",
            description = "Scripts JSON de módulos de página. Puedes agregar varios, " +
                "activar o desactivar cada uno y borrar los que no uses.",
            entries = scripts,
            addLabel = "Agregar script",
            placeholder = "{ \"formato\": \"streamer-modular/2\", \"modulo\": { ... }, ... }",
            nameOf = { entry, index ->
                ModuleScriptParser.parse(entry.json)?.name?.ifBlank { null }
                    ?: "Script ${index + 1}"
            },
            onChange = { scripts = it }
        )

        // Resolvers: apartado aparte, igual que los scripts
        EntrySection(
            title = "Resolver",
            description = "Resolvers para extraer el video directo de los servidores. " +
                "Puedes agregar varios, activarlos o desactivarlos y borrarlos.",
            entries = resolvers,
            addLabel = "Agregar resolver",
            placeholder = "{ \"resolvers\": [ { \"nombre\": \"...\", \"coincide\": \"...\" } ] }",
            nameOf = { entry, index ->
                ModuleScriptParser.parseResolvers(entry.json).firstOrNull()?.name
                    ?.ifBlank { null } ?: "Resolver ${index + 1}"
            },
            onChange = { resolvers = it }
        )

        Button(onClick = {
            val firstActive = scripts.firstOrNull { it.enabled }
                ?.let { ModuleScriptParser.parse(it.json) }
            onSave(
                SourceConfig(
                    baseUrl = UrlResolver.normalizeBase(firstActive?.baseUrl.orEmpty()),
                    moduleScript = scripts.firstOrNull { it.enabled }?.json.orEmpty()
                ),
                scripts, resolvers
            )
        }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp),
            enabled = scripts.any { it.enabled && it.json.isNotBlank() },
            colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
            Text("Conectar y extraer todo", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        OutlinedButton(onClick = {
            onSave(SourceConfig(baseUrl = "", moduleScript = ""), scripts, resolvers)
        }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
            Text("Usar catálogo de ejemplo", color = Color.White)
        }
        Text("Usa solo páginas propias o fuentes que tengas permiso de usar. " +
            "La app lee el HTML público de la URL; no inicia sesión ni salta protecciones.",
            fontSize = 12.sp, color = GrayText, lineHeight = 17.sp)
    }
}

/** Apartado de Config. con lista de entradas: +, interruptor y borrar. */
@Composable
private fun EntrySection(
    title: String,
    description: String,
    entries: List<SavedEntry>,
    addLabel: String,
    placeholder: String,
    nameOf: (SavedEntry, Int) -> String,
    onChange: (List<SavedEntry>) -> Unit
) {
    var expandedId by remember { mutableStateOf<Long?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Cyan,
            modifier = Modifier.weight(1f))
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(AccentGradient)
                .clickable {
                    val entry = SavedEntry(System.currentTimeMillis(), "", true)
                    onChange(entries + entry)
                    expandedId = entry.id
                },
            contentAlignment = Alignment.Center
        ) { Text("+", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
    }
    Text(description, color = GrayText, lineHeight = 20.sp)
    if (entries.isEmpty()) {
        Text("Todavía no hay ninguno. Toca + para agregar.", fontSize = 13.sp, color = GrayText)
    }
    entries.forEachIndexed { index, entry ->
        val expanded = expandedId == entry.id
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(SurfaceDark).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f).clickable {
                        expandedId = if (expanded) null else entry.id
                    }
                ) {
                    Text(nameOf(entry, index), fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (entry.enabled) "Activado" else "Desactivado",
                        fontSize = 12.sp, color = if (entry.enabled) Cyan else GrayText)
                }
                Switch(
                    checked = entry.enabled,
                    onCheckedChange = { checked ->
                        onChange(entries.map {
                            if (it.id == entry.id) it.copy(enabled = checked) else it
                        })
                    }
                )
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .background(Color(0xFF2A1620))
                        .clickable { onChange(entries.filter { it.id != entry.id }) },
                    contentAlignment = Alignment.Center
                ) { Text("🗑", fontSize = 15.sp) }
            }
            if (expanded) {
                OutlinedTextField(
                    entry.json,
                    { value ->
                        onChange(entries.map {
                            if (it.id == entry.id) it.copy(json = value) else it
                        })
                    },
                    Modifier.fillMaxWidth().height(150.dp),
                    label = { Text("JSON") },
                    placeholder = { Text(placeholder) },
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = SearchBg, unfocusedContainerColor = SearchBg,
                        focusedBorderColor = Cyan, unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White
                    )
                )
            }
        }
    }
    OutlinedButton(
        onClick = {
            val entry = SavedEntry(System.currentTimeMillis(), "", true)
            onChange(entries + entry)
            expandedId = entry.id
        },
        Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(16.dp)
    ) { Text("+  $addLabel", color = Color.White, fontWeight = FontWeight.Bold) }
}
