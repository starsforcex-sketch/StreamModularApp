package com.streammodular.app.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.Episode
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.MediaType
import com.streammodular.app.model.ModuleType
import com.streammodular.app.model.ResolverConfig
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.UrlScanResult
import com.streammodular.app.model.VideoServer
import com.streammodular.app.model.WatchedEntry
import com.streammodular.app.provider.ProviderManager
import com.streammodular.app.provider.StreamProvider
import com.streammodular.app.spec.SpecModule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.streammodular.app.util.intentarSeguro


data class StreamUiState(
    val catalogSections: List<CatalogSection> = emptyList(),
    val isLoadingCatalogs: Boolean = false,
    val searchQuery: String = "",
    val modules: List<UrlModuleConfig> = emptyList(),
    val resolvers: List<ResolverConfig> = emptyList(),
    val resolvingServerUrl: String? = null,
    val scanResult: UrlScanResult? = null,
    val selectedMedia: MediaItem? = null,
    /** La ficha está abierta. Vive acá para que la flecha y el "atrás" hagan lo mismo. */
    val fichaAbierta: Boolean = false,
    val isLoadingDetails: Boolean = false,
    val activeServers: List<VideoServer> = emptyList(),
    val expandedEpisodeId: String? = null,
    val extractingEpisodeIds: Set<String> = emptySet(),
    val playingServer: VideoServer? = null,
    val playingTitle: String = "",
    /** true mientras el motor busca el enlace del servidor tocado. */
    val isPreparingServer: Boolean = false,
    /** Aviso cuando el servidor no entregó un enlace reproducible. */
    val motorMensaje: String? = null,
    val intentosMotor: Int = 0,
    val favoriteIds: Set<String> = emptySet(),
    val watched: List<WatchedEntry> = emptyList(),
    val isSearchingRemote: Boolean = false,
    val statusMessage: String? = null
)

class StreamViewModel(application: Application) : AndroidViewModel(application) {
    private val providerManager = ProviderManager(application.applicationContext)

    /** Trabajo de búsqueda en curso: se cancela cuando el usuario sigue escribiendo. */
    private var busquedaAutomatica: Job? = null
    /** Carga de la ficha en curso, para poder cortarla al volver atrás. */
    private var cargandoFicha: Job? = null
    private val prefs = application.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        StreamUiState(
            modules = providerManager.getAllModules(),
            resolvers = providerManager.getAllResolvers(),
            favoriteIds = loadFavorites(),
            watched = loadWatched()
        )
    )
    val uiState: StateFlow<StreamUiState> = _uiState.asStateFlow()

    init {
        loadCatalogs()
    }

    private fun loadFavorites(): Set<String> =
        prefs.getStringSet(KEY_FAVORITES, null)?.toSet().orEmpty()

    private fun persistFavorites(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_FAVORITES, ids.toSet()).apply()
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun loadWatched(): List<WatchedEntry> {
        val raw = prefs.getString(KEY_WATCHED, null) ?: return emptyList()
        return intentarSeguro { json.decodeFromString<List<WatchedEntry>>(raw) }
            .getOrDefault(emptyList())
    }

    private fun persistWatched(entries: List<WatchedEntry>) {
        prefs.edit().putString(KEY_WATCHED, json.encodeToString(entries)).apply()
    }

    /**
     * Todo lo que lee el sitio (red, Jsoup, regex y armado de la lista de capítulos) se
     * hace fuera del hilo de la interfaz. Antes corría ahí mismo: mientras una serie
     * cargaba sus capítulos la pantalla quedaba sorda y el "atrás" no respondía hasta
     * que la lista terminaba de armarse.
     */
    private suspend fun <T> fueraDeLaPantalla(bloque: suspend () -> T): T =
        withContext(Dispatchers.Default) { bloque() }

    fun loadCatalogs(force: Boolean = false) {
        viewModelScope.launch {
            if (force) providerManager.invalidarCatalogo()
            _uiState.update { it.copy(isLoadingCatalogs = true) }
            val sections = fueraDeLaPantalla { providerManager.loadAllCatalogs(force) }
            _uiState.update {
                it.copy(
                    catalogSections = sections,
                    isLoadingCatalogs = false
                )
            }
        }
    }

    /**
     * El buscador trabaja mientras se escribe: cada pausa de 400 ms dispara la búsqueda
     * en el sitio, así no hace falta tocar "Buscar" para cada letra.
     */
    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        busquedaAutomatica?.cancel()
        val consulta = query.trim()
        if (consulta.length < 2) {
            // Menos de dos letras: se apaga el indicador y se limpian los resultados remotos.
            _uiState.update { state ->
                state.copy(
                    isSearchingRemote = false,
                    catalogSections = state.catalogSections
                        .filterNot { it.providerId == REMOTE_SECTION_ID }
                )
            }
            return
        }
        busquedaAutomatica = viewModelScope.launch {
            delay(DEBOUNCE_BUSQUEDA_MS)
            buscarEnElSitio(consulta)
        }
    }

            fun addModule(
        name: String,
        baseUrl: String,
        catalogPath: String = "",
        moduleType: ModuleType = ModuleType.HTML_AUTO,
        itemSelector: String = "",
        titleSelector: String = "",
        linkSelector: String = "",
        imageSelector: String = "",
        scriptCode: String = "",
        specJson: String = ""
    ) {
        if (moduleType == ModuleType.SPEC) {
            val error = SpecModule.validate(specJson)
            if (error != null) {
                _uiState.update { it.copy(statusMessage = error) }
                return
            }
        }

        val created = providerManager.addModule(
            name = name,
            baseUrl = baseUrl,
            catalogPath = catalogPath,
            moduleType = moduleType,
            itemSelector = itemSelector,
            titleSelector = titleSelector,
            linkSelector = linkSelector,
            imageSelector = imageSelector,
            scriptCode = scriptCode,
            specJson = specJson
        )

        if (created.moduleType == ModuleType.SPEC) {
            providerManager.activateOnlyModule(created.id)
            val parsed = SpecModule.parse(specJson)
            val resolvers = parsed?.resolvers?.size ?: 0
            _uiState.update {
                it.copy(
                    modules = providerManager.getAllModules(),
                    isLoadingCatalogs = true,
                    statusMessage = "Planilla '${created.name}' activada ($resolvers resolvers)"
                )
            }
            loadCatalogs()
            return
        }

        _uiState.update {
            it.copy(
                modules = providerManager.getAllModules(),
                isLoadingCatalogs = true,
                statusMessage = "Escaneando '${created.name}' y sus subdominios..."
            )
        }

        viewModelScope.launch {
            val scanRes = providerManager.scanner.scanUrl(created.fullCatalogUrl(), created)
            providerManager.updateModuleDiscovery(
                id = created.id,
                subdomains = scanRes.discoveredSubdomains,
                routes = scanRes.discoveredRoutes
            )
            val sections = providerManager.loadAllCatalogs()
            _uiState.update {
                it.copy(
                    modules = providerManager.getAllModules(),
                    catalogSections = sections,
                    scanResult = scanRes,
                    isLoadingCatalogs = false,
                    statusMessage = "Inicio actualizado con '${created.name}' (${scanRes.discoveredSubdomains.size} subdominios, ${scanRes.discoveredRoutes.size} rutas)"
                )
            }
        }
    }

    fun toggleModule(id: String) {
        // Un solo módulo activo: encender éste apaga el que estaba encendido.
        providerManager.toggleModule(id)
        providerManager.invalidarCatalogo()
        val modulos = providerManager.getAllModules()
        val activo = modulos.firstOrNull { it.enabled }
        _uiState.update {
            it.copy(
                modules = modulos,
                catalogSections = emptyList(),
                isLoadingCatalogs = activo != null,
                statusMessage = if (activo != null) {
                    "Activo: ${activo.name} · los demás quedan apagados"
                } else {
                    null
                }
            )
        }
        loadCatalogs()
    }

    fun removeModule(id: String) {
        providerManager.removeModule(id)
        _uiState.update { it.copy(modules = providerManager.getAllModules()) }
        loadCatalogs()
    }

    fun openMediaDetails(item: MediaItem) {
        _uiState.update {
            it.copy(
                selectedMedia = item,
                fichaAbierta = true,
                activeServers = item.servers,
                expandedEpisodeId = null,
                extractingEpisodeIds = emptySet(),
                isLoadingDetails = true
            )
        }
        fetchDetails(item)
    }

    /** Vuelve a leer la ficha del sitio (por si el sitio respondió a medias). */
    fun reloadDetails() {
        val media = _uiState.value.selectedMedia ?: return
        _uiState.update { it.copy(isLoadingDetails = true) }
        fetchDetails(media)
    }

    private fun fetchDetails(item: MediaItem) {
        cargandoFicha?.cancel()
        cargandoFicha = viewModelScope.launch {
            val provider = intentarSeguro { providerManager.getProvider(item.providerId) }.getOrNull()
            if (provider == null) {
                _uiState.update {
                    it.copy(
                        isLoadingDetails = false,
                        selectedMedia = item.copy(
                            diagnostic = "módulo ${item.providerId} no encontrado · volvé a pegar la planilla en Configuración"
                        ),
                        statusMessage = "El módulo de '${item.title}' ya no está cargado"
                    )
                }
                return@launch
            }
            val detailed = intentarSeguro {
                fueraDeLaPantalla { provider.loadDetails(item.url) }
            }.getOrElse { error ->
                item.copy(
                    diagnostic = "el módulo falló al leer la ficha: " +
                        "${error::class.simpleName}: ${error.message}"
                )
            }
            val merged = item.copy(
                posterUrl = item.posterUrl ?: detailed.posterUrl,
                description = detailed.description ?: item.description,
                totalEpisodes = detailed.totalEpisodes?.takeIf { it > 0 } ?: item.totalEpisodes,
                genre = item.genre ?: detailed.genre,
                type = if (detailed.type == MediaType.SERIES) MediaType.SERIES else item.type,
                episodes = detailed.episodes.ifEmpty { item.episodes },
                servers = detailed.servers.ifEmpty { item.servers },
                diagnostic = when {
                    !detailed.diagnostic.isNullOrBlank() -> detailed.diagnostic
                    !item.diagnostic.isNullOrBlank() -> item.diagnostic
                    else -> "sin lectura · ${provider.config.name} (${provider.config.baseUrl}) · id ${item.providerId}"
                }
            )
            currentCoroutineContext().ensureActive()
            val leerAlgo = merged.description != null ||
                merged.episodes.isNotEmpty() ||
                merged.servers.isNotEmpty() ||
                (merged.totalEpisodes ?: 0) > 0
            // La ficha y su lista de capítulos se muestran apenas están leídas: no esperan
            // a que se resuelvan los servidores, que es la parte más lenta de todas.
            _uiState.update {
                it.copy(
                    selectedMedia = merged,
                    activeServers = merged.servers,
                    isLoadingDetails = false,
                    statusMessage = if (leerAlgo) it.statusMessage else "No se pudo leer la ficha de '${item.title}'"
                )
            }
            val resolvedServers = fueraDeLaPantalla { applyResolversSafely(item.url, merged.servers) }
            currentCoroutineContext().ensureActive()
            _uiState.update { state ->
                val actual = state.selectedMedia ?: return@update state
                state.copy(
                    selectedMedia = actual.copy(servers = resolvedServers),
                    activeServers = resolvedServers
                )
            }
            // Serie sin servidores en la ficha: se buscan en el primer capítulo en segundo plano.
            val primerCapitulo = merged.episodes.firstOrNull()
            if (primerCapitulo != null && resolvedServers.isEmpty() && primerCapitulo.servers.isEmpty()) {
                prefetchServers(provider, item.providerId, primerCapitulo)
            }
        }
    }

    private fun prefetchServers(
        provider: StreamProvider,
        providerId: String,
        episode: Episode
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(extractingEpisodeIds = it.extractingEpisodeIds + episode.id) }
            val found = intentarSeguro {
                fueraDeLaPantalla { provider.extractServers(episode.url) }
            }.getOrDefault(emptyList())
            val servers = fueraDeLaPantalla { applyResolversSafely(episode.url, found) }
            _uiState.update { state ->
                if (servers.isEmpty()) {
                    state.copy(extractingEpisodeIds = state.extractingEpisodeIds - episode.id)
                } else {
                    val updatedMedia = state.selectedMedia?.let { media ->
                        media.copy(
                            episodes = media.episodes.map { ep ->
                                if (ep.id == episode.id) ep.copy(servers = servers) else ep
                            }
                        )
                    }
                    state.copy(
                        selectedMedia = updatedMedia,
                        extractingEpisodeIds = state.extractingEpisodeIds - episode.id
                    )
                }
            }
        }
    }

    fun extractServersForEpisode(episode: Episode, providerId: String) {
        val currentExpanded = _uiState.value.expandedEpisodeId
        if (episode.servers.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    expandedEpisodeId = if (currentExpanded == episode.id) null else episode.id,
                    activeServers = episode.servers,
                    playingTitle = episode.title
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    expandedEpisodeId = episode.id,
                    extractingEpisodeIds = it.extractingEpisodeIds + episode.id
                )
            }
            val provider = providerManager.getProvider(providerId)
            val found = intentarSeguro {
                fueraDeLaPantalla { provider.extractServers(episode.url) }
            }.getOrDefault(emptyList())
            // La lista se publica tal como llega: si la resolución de cada hosting tarda
            // (yt-dlp, captura), el usuario ya ve los servidores en vez de una pantalla vacía.
            if (found.isNotEmpty()) publicarServidores(episode, found)
            val servers = fueraDeLaPantalla { applyResolversSafely(episode.url, found) }
            _uiState.update { state ->
                val updatedMedia = state.selectedMedia?.let { media ->
                    media.copy(
                        episodes = media.episodes.map { ep ->
                            if (ep.id == episode.id) ep.copy(servers = servers) else ep
                        }
                    )
                }
                state.copy(
                    selectedMedia = updatedMedia,
                    activeServers = servers,
                    playingTitle = episode.title,
                    extractingEpisodeIds = state.extractingEpisodeIds - episode.id,
                    statusMessage = when {
                        servers.isEmpty() -> "No se encontraron servidores en ${episode.title}"
                        servidoresSonSoloRespaldo(servers, episode.url) ->
                            "${episode.title}: el sitio no publica sus servidores; se abre su reproductor"
                        else -> null
                    }
                )
            }
            // Se resuelven en silencio los primeros servidores que quedaron como embed:
            // cuando el usuario toca, el video directo ya está listo.
            prefetchServidores(episode, servers)
        }
    }

    /** Muestra de inmediato los servidores del capítulo, sin esperar la resolución. */
    private fun publicarServidores(episode: Episode, servers: List<VideoServer>) {
        if (servers.isEmpty()) return
        _uiState.update { state ->
            val media = state.selectedMedia?.let { actual ->
                actual.copy(
                    episodes = actual.episodes.map { ep ->
                        if (ep.id == episode.id) ep.copy(servers = servers) else ep
                    }
                )
            }
            state.copy(selectedMedia = media, activeServers = servers)
        }
    }

    /**
     * Deja listos (en segundo plano) los enlaces directos de los primeros servidores.
     * Si la extracción falla, la tarjeta se queda como estaba: no se toca nada visible.
     */
    private fun prefetchServidores(episode: Episode, servidores: List<VideoServer>) {
        val pendientes = servidores.filter { !it.isDirectPlayable }.take(2)
        if (pendientes.isEmpty()) return
        viewModelScope.launch {
            for (server in pendientes) {
                val resueltos = intentarSeguro {
                    fueraDeLaPantalla { providerManager.applyResolvers(episode.url, listOf(server)) }
                }.getOrDefault(emptyList())
                val directo = resueltos.firstOrNull {
                    it.isDirectPlayable && it.url != server.url
                } ?: continue
                _uiState.update { state ->
                    fun cambiar(lista: List<VideoServer>): List<VideoServer> = lista
                        .map { if (it.url == server.url) directo else it }
                        .distinctBy { it.url }
                    val media = state.selectedMedia?.let { actual ->
                        actual.copy(
                            episodes = actual.episodes.map { ep ->
                                if (ep.id == episode.id) ep.copy(servers = cambiar(ep.servers)) else ep
                            }
                        )
                    }
                    state.copy(
                        selectedMedia = media,
                        activeServers = cambiar(state.activeServers)
                    )
                }
            }
        }
    }

    fun extractAllEpisodeServers(providerId: String) {
        val episodes = _uiState.value.selectedMedia?.episodes.orEmpty()
        val pending = episodes.filter { it.servers.isEmpty() }
        if (pending.isEmpty()) return

        viewModelScope.launch {
            val provider = providerManager.getProvider(providerId)
            pending.forEach { ep ->
                _uiState.update { it.copy(extractingEpisodeIds = it.extractingEpisodeIds + ep.id) }
                val found = intentarSeguro {
                    fueraDeLaPantalla { provider.extractServers(ep.url) }
                }.getOrDefault(emptyList())
                val servers = fueraDeLaPantalla { applyResolversSafely(ep.url, found) }
                _uiState.update { state ->
                    val updatedMedia = state.selectedMedia?.let { media ->
                        media.copy(
                            episodes = media.episodes.map { existing ->
                                if (existing.id == ep.id) existing.copy(servers = servers) else existing
                            }
                        )
                    }
                    state.copy(
                        selectedMedia = updatedMedia,
                        extractingEpisodeIds = state.extractingEpisodeIds - ep.id
                    )
                }
            }
        }
    }

    fun playServer(server: VideoServer, title: String) {
        val state = _uiState.value
        val media = state.selectedMedia
        val episode = media?.episodes?.firstOrNull { it.id == state.expandedEpisodeId }
        recordWatched(
            WatchedEntry(
                mediaId = media?.id ?: server.url,
                title = media?.title ?: title,
                mediaUrl = media?.url ?: server.url,
                providerId = media?.providerId ?: "universal",
                posterUrl = media?.posterUrl ?: episode?.thumbnailUrl,
                episodeId = episode?.id,
                episodeTitle = episode?.title,
                seasonNumber = episode?.seasonNumber ?: 1,
                episodeNumber = episode?.episodeNumber ?: 0,
                serverName = server.name,
                timestamp = System.currentTimeMillis()
            )
        )
        // Si el servidor ya trae el video, se reproduce al instante en el reproductor propio.
        if (server.isDirectPlayable) {
            _uiState.update {
                it.copy(
                    playingServer = server,
                    playingTitle = title,
                    isPreparingServer = false,
                    motorMensaje = null
                )
            }
            return
        }

        // Si es un embed, se extrae el enlace y se reproduce con el ExoPlayer de la app.
        // La WebView del sitio no se muestra nunca: como mucho trabaja de forma invisible.
        _uiState.update {
            it.copy(
                playingServer = server,
                playingTitle = title,
                isPreparingServer = true,
                motorMensaje = null,
                intentosMotor = 0
            )
        }
        val pageUrl = episode?.url ?: media?.url ?: server.url
        viewModelScope.launch { buscarVideoDelServidor(server, pageUrl) }
    }

    /** Vuelve a intentar sacar el enlace del servidor que está sonando. */
    fun reintentarServidor() {
        val actual = _uiState.value
        val server = actual.playingServer ?: return
        if (actual.isPreparingServer) return
        val media = actual.selectedMedia
        val episodio = media?.episodes?.firstOrNull { it.id == actual.expandedEpisodeId }
        val pageUrl = episodio?.url ?: media?.url ?: server.url
        _uiState.update {
            it.copy(
                isPreparingServer = true,
                motorMensaje = null,
                intentosMotor = it.intentosMotor + 1
            )
        }
        viewModelScope.launch { buscarVideoDelServidor(server, pageUrl) }
    }

    /**
     * Cadena completa para un solo servidor: resolver del JSON → resolvers de la app →
     * extractores por hosting → motor invisible que deja correr el player del sitio.
     */
    private suspend fun buscarVideoDelServidor(server: VideoServer, pageUrl: String) {
        // Reintento automático: la primera pasada suele fallar porque el reproductor del
        // sitio todavía no pidió el video (el navegador está frío). Se reintenta sin
        // mostrar el error; el mensaje de fallo aparece sólo si se agotan los intentos.
        var directos: List<VideoServer> = emptyList()
        var intento = 0
        while (directos.isEmpty() && intento < INTENTOS_CAPTURA) {
            intento++
            directos = fueraDeLaPantalla {
                providerManager.resolverServidoresDirectos(server, pageUrl, LIMITE_CAPTURA_MS)
            }
            // Si mientras tanto eligió otro servidor, este resultado ya no sirve.
            if (_uiState.value.playingServer?.url != server.url) return
        }
        _uiState.update { actual ->
            // Si mientras tanto tocó otro servidor, este resultado ya no sirve.
            if (actual.playingServer?.url != server.url) {
                actual
            } else if (directos.isEmpty()) {
                actual.copy(
                    isPreparingServer = false,
                    motorMensaje = buildString {
                        append("No se pudo sacar el video de ")
                        append(server.name.ifBlank { "este servidor" })
                        append(". Probá otro servidor o reintentá.")
                        // El detalle va abajo: sirve para arreglar el sitio sin adivinar.
                        val informe = com.streammodular.app.spec.Diagnostico.ultimo.trim()
                        if (informe.isNotBlank()) {
                            append("\n\n")
                            append(informe.take(600))
                        }
                    }
                )
            } else {
                actual.copy(
                    isPreparingServer = false,
                    motorMensaje = null,
                    // Se arranca con la mejor calidad y las demás quedan como opciones.
                    playingServer = directos.first(),
                    activeServers = reemplazarServidor(actual.activeServers, server, directos)
                )
            }
        }
    }

    /**
     * Cambia la tarjeta del servidor por su enlace directo, en el mismo lugar de la lista
     * (así el usuario reconoce dónde estaba) y sin repetir entradas.
     */
    private fun reemplazarServidor(
        lista: List<VideoServer>,
        original: VideoServer,
        directos: List<VideoServer>
    ): List<VideoServer> {
        // El embed se cambia por todas sus calidades, en orden (la mejor primero).
        val resto = lista.filterNot { it.url == original.url }
        return (directos + resto).distinctBy { it.url }
    }

    private fun recordWatched(entry: WatchedEntry) {
        val current = _uiState.value.watched
        val updated = (listOf(entry) + current.filterNot {
            it.mediaId == entry.mediaId && it.episodeId == entry.episodeId
        }).take(100)
        _uiState.update { it.copy(watched = updated) }
        persistWatched(updated)
    }

    fun removeWatched(mediaId: String, episodeId: String?) {
        val updated = _uiState.value.watched.filterNot {
            it.mediaId == mediaId && it.episodeId == episodeId
        }
        _uiState.update { it.copy(watched = updated) }
        persistWatched(updated)
    }

    fun clearWatched() {
        _uiState.update { it.copy(watched = emptyList()) }
        persistWatched(emptyList())
    }

    fun openWatched(entry: WatchedEntry) {
        openMediaDetails(
            MediaItem(
                id = entry.mediaId,
                title = entry.title,
                url = entry.mediaUrl,
                posterUrl = entry.posterUrl,
                type = if (entry.episodeId != null) MediaType.SERIES else MediaType.MOVIE,
                providerId = entry.providerId
            )
        )
    }

    /** Agrega un módulo desde la planilla JSON (Configuración). */
    fun addSpecModule(rawJson: String) {
        val error = SpecModule.validate(rawJson)
        if (error != null) {
            _uiState.update { it.copy(statusMessage = error) }
            return
        }
        val spec = SpecModule.parse(rawJson) ?: return
        // Volver a pegar la planilla del mismo sitio actualiza el módulo (mismo id):
        // así no se rompen las fichas ni los episodios que ya estaban abiertos.
        val existente = providerManager.getAllModules().firstOrNull {
            it.moduleType == ModuleType.SPEC &&
                it.baseUrl.trimEnd('/').equals(spec.baseUrl.trimEnd('/'), ignoreCase = true)
        }
        if (existente != null) {
            providerManager.updatingSpecModule(existente.id, spec.nombre, spec.baseUrl, rawJson)
            providerManager.activateOnlyModule(existente.id)
            _uiState.update {
                it.copy(
                    modules = providerManager.getAllModules(),
                    catalogSections = emptyList(),
                    isLoadingCatalogs = true,
                    statusMessage = "Activo: ${spec.nombre} (planilla actualizada)"
                )
            }
            loadCatalogs()
            return
        }
        val creado = providerManager.addModule(
            name = spec.nombre,
            baseUrl = spec.baseUrl,
            moduleType = ModuleType.SPEC,
            specJson = rawJson
        )
        // Los catálogos de todos los módulos activos se suman en Inicio: si quedaba un
        // módulo viejo del mismo sitio, sus tarjetas abrían fichas que no se podían leer.
        providerManager.activateOnlyModule(creado.id)
        _uiState.update {
            it.copy(
                modules = providerManager.getAllModules(),
                isLoadingCatalogs = true,
                statusMessage = "Activo: ${spec.nombre}"
            )
        }
        loadCatalogs()
    }

    /** Una sola búsqueda en vuelo; si el texto cambió, la respuesta vieja se descarta. */
    private suspend fun buscarEnElSitio(consulta: String) {
        if (consulta.isBlank()) return
        _uiState.update { it.copy(isSearchingRemote = true) }
        val resultados = try {
            fueraDeLaPantalla { providerManager.searchSpecModules(consulta).distinctBy { it.url } }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            return
        } catch (e: Exception) {
            emptyList()
        } finally {
            // Si el texto ya cambió, otra búsqueda toma el control del indicador.
            if (_uiState.value.searchQuery.trim() == consulta) {
                _uiState.update { it.copy(isSearchingRemote = false) }
            }
        }
        if (_uiState.value.searchQuery.trim() != consulta) return
        _uiState.update { state ->
            val otros = state.catalogSections.filterNot { it.providerId == REMOTE_SECTION_ID }
            state.copy(
                isSearchingRemote = false,
                catalogSections = if (resultados.isEmpty()) {
                    otros
                } else {
                    listOf(CatalogSection("Resultados", REMOTE_SECTION_ID, resultados)) + otros
                },
                statusMessage = if (resultados.isEmpty()) "Sin resultados para '$consulta'" else null
            )
        }
    }

    /**
     * Cierra la ficha y corta lo que esté cargando. Así el "atrás" responde al instante,
     * aunque la serie siga trayendo capítulos, en vez de esperar a que termine la lista.
     */
    fun cerrarFicha() {
        cargandoFicha?.cancel()
        cargandoFicha = null
        _uiState.update {
            it.copy(
                selectedMedia = null,
                fichaAbierta = false,
                activeServers = emptyList(),
                expandedEpisodeId = null,
                extractingEpisodeIds = emptySet(),
                isLoadingDetails = false
            )
        }
    }

    fun closePlayer() {
        _uiState.update {
            it.copy(playingServer = null, isPreparingServer = false, motorMensaje = null)
        }
    }

    // ---------------- Resolvers de video ----------------

    /** Agrega uno o varios resolvers desde el JSON pegado (objeto, array o planilla). */
    fun addResolver(rawJson: String) {
        val parseados = ResolverConfig.parse(rawJson)
        if (parseados.isEmpty()) {
            _uiState.update {
                it.copy(
                    statusMessage = "JSON de resolver inválido: hacen falta \"coincide\" y \"patron\" (o \"script\")"
                )
            }
            return
        }
        val creados = providerManager.addResolvers(parseados)
        _uiState.update {
            it.copy(
                resolvers = providerManager.getAllResolvers(),
                statusMessage = if (creados.size == 1) {
                    "Resolver '${creados.first().name}' agregado (${creados.first().hostLabel})"
                } else {
                    "${creados.size} resolvers agregados"
                }
            )
        }
    }

    fun toggleResolver(id: String) {
        providerManager.toggleResolver(id)
        _uiState.update { it.copy(resolvers = providerManager.getAllResolvers()) }
    }

    fun removeResolver(id: String) {
        providerManager.removeResolver(id)
        _uiState.update { it.copy(resolvers = providerManager.getAllResolvers()) }
    }

    fun updateResolverScript(id: String, script: String) {
        providerManager.updateResolverScript(id, script)
        _uiState.update { it.copy(resolvers = providerManager.getAllResolvers()) }
    }

    /**
     * Intenta resolver el servidor que está sonando (útil cuando el reproductor muestra un error).
     */
    fun resolvePlayingServer() {
        val state = _uiState.value
        val server = state.playingServer ?: return
        if (state.resolvingServerUrl != null) return
        val pageUrl = state.selectedMedia?.url ?: state.scanResult?.scannedUrl ?: ""

        viewModelScope.launch {
            _uiState.update { it.copy(resolvingServerUrl = server.url) }
            val resolver = providerManager.resolverFor(server.url)
            val resolved = if (resolver == null) {
                emptyList()
            } else {
                intentarSeguro {
                    fueraDeLaPantalla { providerManager.runResolver(resolver, server, pageUrl) }
                }.getOrDefault(emptyList())
            }

            _uiState.update { current ->
                when {
                    resolved.isEmpty() && resolver == null -> current.copy(
                        resolvingServerUrl = null,
                        statusMessage = "No hay un resolver configurado para este servidor"
                    )
                    resolved.isEmpty() -> current.copy(
                        resolvingServerUrl = null,
                        statusMessage = "'${resolver?.name}' no encontró streams para este servidor"
                    )
                    else -> current.copy(
                        resolvingServerUrl = null,
                        activeServers = (resolved + current.activeServers).distinctBy { it.url },
                        // Si mientras se resolvía el usuario volvió atrás, el reproductor
                        // no se reabre solo: el enlace queda en la lista y nada más.
                        playingServer = if (current.playingServer == null) null else resolved.first(),
                        statusMessage = "Resolver aplicado: ${resolved.size} stream(s)"
                    )
                }
            }
        }
    }

        /** true si lo único que se pudo leer es el respaldo "reproductor del sitio". */
        private fun servidoresSonSoloRespaldo(
            servers: List<VideoServer>,
            episodeUrl: String
        ): Boolean = servers.isEmpty() ||
            (servers.size == 1 && servers.first().url == episodeUrl)

        private suspend fun applyResolversSafely(
        pageUrl: String,
        servers: List<VideoServer>
    ): List<VideoServer> = intentarSeguro {
        providerManager.applyResolvers(pageUrl, servers)
    }.getOrDefault(servers)

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun toggleFavorite(mediaId: String) {
        val current = _uiState.value.favoriteIds
        val updated = if (mediaId in current) current - mediaId else current + mediaId
        _uiState.update { it.copy(favoriteIds = updated) }
        persistFavorites(updated)
    }

    companion object {
        /** Dos rondas: la segunda arranca con el navegador ya caliente. */
        private const val INTENTOS_CAPTURA = 2

        /** Presupuesto por ronda: dos pasadas (celular y escritorio) más los extractores. */
        private const val LIMITE_CAPTURA_MS = 45_000L

        private const val PREFS_NAME = "stream_modular_prefs"

        /** Pausa antes de buscar en el sitio mientras se escribe. */
        private const val DEBOUNCE_BUSQUEDA_MS = 400L
        private const val KEY_FAVORITES = "favorite_ids"
        private const val KEY_WATCHED = "watched_history_json"
        const val REMOTE_SECTION_ID = "remote_search"
    }
}
