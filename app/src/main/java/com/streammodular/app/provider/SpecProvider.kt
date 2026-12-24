package com.streammodular.app.provider

import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.VideoServer
import com.streammodular.app.spec.SpecEngine
import com.streammodular.app.spec.SpecModule

/**
 * Módulo basado en una planilla JSON ("streamer-modular/2"): la propia planilla
 * define selectores, variables JS, endpoints y resolvers del sitio.
 */
class SpecProvider(
    override val config: UrlModuleConfig,
    private val engine: SpecEngine = SpecEngine()
) : StreamProvider {

    private val spec: SpecModule? = SpecModule.parse(config.specJson)

    override suspend fun loadCatalog(): List<CatalogSection> {
        val current = spec ?: return emptyList()
        return engine.loadCatalog(current).map { section ->
            section.copy(
                providerId = config.id,
                items = section.items.map { it.copy(providerId = config.id) }
            )
        }
    }

    override suspend fun loadDetails(url: String): MediaItem {
        val current = spec ?: return MediaItem(
            id = url.hashCode().toString(),
            title = url.substringAfterLast('/').ifBlank { config.name },
            url = url,
            providerId = config.id
        )
        val media = engine.loadDetails(current, url)
        return media.copy(
            providerId = config.id,
            servers = engine.resolveServers(current, media.servers)
        )
    }

    override suspend fun extractServers(url: String): List<VideoServer> {
        val current = spec ?: return emptyList()
        return engine.loadServers(current, url)
    }

    /** Búsqueda remota usando la ruta del buscador de la planilla. */
    suspend fun search(query: String): List<MediaItem> {
        val current = spec ?: return emptyList()
        return engine.searchCatalog(current, query).map { it.copy(providerId = config.id) }
    }
}
