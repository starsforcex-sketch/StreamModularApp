package com.streammodular.app.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.Episode
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.ModuleType
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.UrlScanResult
import com.streammodular.app.model.VideoServer
import com.streammodular.app.provider.ProviderManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StreamUiState(
    val catalogSections: List<CatalogSection> = emptyList(),
    val isLoadingCatalogs: Boolean = false,
    val searchQuery: String = "",
    val modules: List<UrlModuleConfig> = emptyList(),
    val scanUrlInput: String = "",
    val isScanning: Boolean = false,
    val scanResult: UrlScanResult? = null,
    val selectedMedia: MediaItem? = null,
    val isLoadingDetails: Boolean = false,
    val activeServers: List<VideoServer> = emptyList(),
    val expandedEpisodeId: String? = null,
    val extractingEpisodeIds: Set<String> = emptySet(),
    val playingServer: VideoServer? = null,
    val playingTitle: String = "",
    val favoriteIds: Set<String> = emptySet(),
    val statusMessage: String? = null
)

class StreamViewModel(application: Application) : AndroidViewModel(application) {
    private val providerManager = ProviderManager(application.applicationContext)
    private val prefs = application.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        StreamUiState(
            modules = providerManager.getAllModules(),
            favoriteIds = loadFavorites()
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

    fun loadCatalogs() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingCatalogs = true) }
            val sections = providerManager.loadAllCatalogs()
            _uiState.update {
                it.copy(
                    catalogSections = sections,
                    isLoadingCatalogs = false
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun updateScanUrlInput(url: String) {
        _uiState.update { it.copy(scanUrlInput = url) }
    }

    fun scanUrl(url: String = _uiState.value.scanUrlInput) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, scanResult = null, scanUrlInput = url) }
            val result = providerManager.scanner.scanUrl(url)
            _uiState.update {
                it.copy(
                    isScanning = false,
                    scanResult = result
                )
            }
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
        imageSelector: String = ""
    ) {
        val created = providerManager.addModule(
            name = name,
            baseUrl = baseUrl,
            catalogPath = catalogPath,
            moduleType = moduleType,
            itemSelector = itemSelector,
            titleSelector = titleSelector,
            linkSelector = linkSelector,
            imageSelector = imageSelector
        )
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
                    scanUrlInput = created.fullCatalogUrl(),
                    isLoadingCatalogs = false,
                    statusMessage = "Inicio actualizado con '${created.name}' (${scanRes.discoveredSubdomains.size} subdominios, ${scanRes.discoveredRoutes.size} rutas)"
                )
            }
        }
    }

    fun activateModuleForHome(id: String) {
        providerManager.activateOnlyModule(id)
        _uiState.update { it.copy(modules = providerManager.getAllModules()) }
        loadCatalogs()
    }

    fun toggleModule(id: String) {
        providerManager.toggleModule(id)
        _uiState.update { it.copy(modules = providerManager.getAllModules()) }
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
                activeServers = item.servers,
                expandedEpisodeId = null,
                extractingEpisodeIds = emptySet(),
                isLoadingDetails = item.servers.isEmpty() && item.episodes.isEmpty()
            )
        }

        if (item.servers.isEmpty() && item.episodes.isEmpty()) {
            viewModelScope.launch {
                val provider = providerManager.getProvider(item.providerId)
                val detailed = runCatching { provider.loadDetails(item.url) }.getOrDefault(item)
                val merged = item.copy(
                    posterUrl = item.posterUrl ?: detailed.posterUrl,
                    description = detailed.description ?: item.description,
                    totalEpisodes = detailed.totalEpisodes ?: item.totalEpisodes,
                    episodes = detailed.episodes.ifEmpty { item.episodes },
                    servers = detailed.servers.ifEmpty { item.servers }
                )
                _uiState.update {
                    it.copy(
                        selectedMedia = merged,
                        activeServers = merged.servers,
                        isLoadingDetails = false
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
            val servers = runCatching { provider.extractServers(episode.url) }.getOrDefault(emptyList())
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
                    statusMessage = if (servers.isEmpty()) "No se encontraron servidores en ${episode.title}" else null
                )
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
                val servers = runCatching { provider.extractServers(ep.url) }.getOrDefault(emptyList())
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
        _uiState.update {
            it.copy(
                playingServer = server,
                playingTitle = title
            )
        }
    }

    fun closePlayer() {
        _uiState.update { it.copy(playingServer = null) }
    }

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
        private const val PREFS_NAME = "stream_modular_prefs"
        private const val KEY_FAVORITES = "favorite_ids"
    }
}
