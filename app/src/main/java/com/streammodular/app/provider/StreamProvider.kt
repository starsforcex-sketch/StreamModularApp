package com.streammodular.app.provider

import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.MediaType
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.VideoServer
import com.streammodular.app.scanner.UrlScanner

interface StreamProvider {
    val config: UrlModuleConfig
    suspend fun loadCatalog(): List<CatalogSection>
    suspend fun loadDetails(url: String): MediaItem
    suspend fun extractServers(url: String): List<VideoServer>
}

class DynamicUrlProvider(
    override val config: UrlModuleConfig,
    private val scanner: UrlScanner
) : StreamProvider {

    override suspend fun loadCatalog(): List<CatalogSection> {
        val mainResult = scanner.scanUrl(config.fullCatalogUrl(), config)
        val collected = linkedMapOf<String, MediaItem>()

        mainResult.catalogItems.forEach { collected[it.url] = it }
        if (collected.isEmpty() && mainResult.mediaDetails != null) {
            collected[mainResult.mediaDetails.url] = mainResult.mediaDetails
        }

        // Si la página de inicio tiene enlaces a /peliculas o /series, escanear hasta 2 rutas clave
        val extraRoutes = (mainResult.discoveredRoutes + config.discoveredRoutes)
            .distinct()
            .filter { it != config.fullCatalogUrl() }
            .sortedByDescending { route ->
                val lower = route.lowercase()
                when {
                    "serie" in lower || "/tv" in lower -> 2
                    "pelicula" in lower || "movie" in lower -> 1
                    else -> 0
                }
            }
            .take(2)

        for (routeUrl in extraRoutes) {
            runCatching {
                val routeResult = scanner.scanUrl(routeUrl, config)
                routeResult.catalogItems.forEach { item ->
                    val adjustedType = if (item.type == MediaType.UNKNOWN) {
                        val lower = routeUrl.lowercase()
                        when {
                            "serie" in lower || "/tv" in lower -> MediaType.SERIES
                            "pelicula" in lower || "movie" in lower -> MediaType.MOVIE
                            else -> item.type
                        }
                    } else {
                        item.type
                    }
                    collected.putIfAbsent(item.url, item.copy(type = adjustedType))
                }
            }
        }

        val items = collected.values.toList()
        return if (items.isNotEmpty()) {
            listOf(CatalogSection(title = config.name, providerId = config.id, items = items))
        } else {
            emptyList()
        }
    }

    override suspend fun loadDetails(url: String): MediaItem {
        val result = try {
            scanner.scanUrl(url, config)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            return MediaItem(
                id = url.hashCode().toString(),
                title = url.substringAfterLast('/').ifBlank { config.name },
                url = url,
                providerId = config.id,
                diagnostic = "error al leer la ficha: ${t::class.simpleName}: ${t.message}"
            )
        }
        val detalle = result.mediaDetails ?: MediaItem(
            id = url.hashCode().toString(),
            title = result.pageTitle,
            url = url,
            type = result.detectedType,
            providerId = config.id,
            episodes = result.episodes,
            servers = result.videoServers
        )
        // Este módulo no llenaba el diagnóstico: la pantalla quedaba en "sin lectura".
        return detalle.copy(
            diagnostic = detalle.diagnostic ?: (
                "escaneo ${result.detectedType} · ${result.episodes.size} capítulos · " +
                    "${result.videoServers.size} servidores · módulo ${config.name}"
                )
        )
    }

    override suspend fun extractServers(url: String): List<VideoServer> {
        return scanner.scanUrl(url, config).videoServers
    }
}
