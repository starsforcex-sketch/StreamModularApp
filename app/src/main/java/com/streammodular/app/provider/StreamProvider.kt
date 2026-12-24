package com.streammodular.app.provider

import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.Episode
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.MediaType
import com.streammodular.app.model.ModuleType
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

class DemoPublicCatalogProvider : StreamProvider {
    override val config: UrlModuleConfig = UrlModuleConfig(
        id = "demo_public",
        name = "Catálogo Demo (Streams Abiertos)",
        baseUrl = "https://commondatastorage.googleapis.com",
        moduleType = ModuleType.JSON_API,
        enabled = true,
        isBuiltIn = true
    )

    private val demoMovies = listOf(
        MediaItem(
            id = "demo_bbb",
            title = "Big Buck Bunny",
            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
            posterUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/BigBuckBunny.jpg",
            description = "Cortometraje animado de código abierto de Blender Foundation. Ideal para probar reproducción MP4 y HLS.",
            type = MediaType.MOVIE,
            year = "2008",
            rating = "4.8",
            genre = "Animación",
            providerId = config.id,
            servers = listOf(
                VideoServer(
                    name = "Servidor MP4 (Google CDN)",
                    url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                    quality = "1080p",
                    streamType = StreamType.MP4
                ),
                VideoServer(
                    name = "Servidor HLS (Mux Test)",
                    url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                    quality = "Auto",
                    streamType = StreamType.HLS
                )
            )
        ),
        MediaItem(
            id = "demo_sintel",
            title = "Sintel",
            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
            posterUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/Sintel.jpg",
            description = "Película de fantasía producida por Blender Institute.",
            type = MediaType.MOVIE,
            year = "2010",
            rating = "4.7",
            genre = "Fantasía",
            providerId = config.id,
            servers = listOf(
                VideoServer(
                    name = "Servidor MP4 Directo",
                    url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
                    quality = "1080p",
                    streamType = StreamType.MP4
                )
            )
        ),
        MediaItem(
            id = "demo_tos",
            title = "Tears of Steel",
            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4",
            posterUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/TearsOfSteel.jpg",
            description = "Cortometraje de ciencia ficción de Blender Foundation.",
            type = MediaType.MOVIE,
            year = "2012",
            rating = "4.8",
            genre = "Sci-Fi",
            providerId = config.id,
            servers = listOf(
                VideoServer(
                    name = "Servidor HLS (Unified Streaming)",
                    url = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
                    quality = "Auto",
                    streamType = StreamType.HLS
                ),
                VideoServer(
                    name = "Servidor MP4 Directo",
                    url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4",
                    quality = "1080p",
                    streamType = StreamType.MP4
                )
            )
        )
    )

    private val demoSeries = listOf(
        MediaItem(
            id = "demo_series_1",
            title = "Blender Open Anthology",
            url = "demo://series/blender-anthology",
            posterUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/ElephantsDream.jpg",
            description = "Serie de ejemplo con múltiples temporadas y episodios para probar la selección de capítulos y servidores.",
            type = MediaType.SERIES,
            year = "2024",
            rating = "4.9",
            genre = "Antología",
            providerId = config.id,
            episodes = listOf(
                Episode(
                    id = "ep_1",
                    title = "Episodio 1: Elephants Dream",
                    seasonNumber = 1,
                    episodeNumber = 1,
                    url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4",
                    servers = listOf(
                        VideoServer(
                            name = "Servidor Principal MP4",
                            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4",
                            quality = "1080p",
                            streamType = StreamType.MP4
                        )
                    )
                ),
                Episode(
                    id = "ep_2",
                    title = "Episodio 2: For Bigger Blazes",
                    seasonNumber = 1,
                    episodeNumber = 2,
                    url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
                    servers = listOf(
                        VideoServer(
                            name = "Servidor Principal MP4",
                            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
                            quality = "720p",
                            streamType = StreamType.MP4
                        )
                    )
                )
            )
        )
    )

    override suspend fun loadCatalog(): List<CatalogSection> {
        return listOf(
            CatalogSection("Películas Demo", config.id, demoMovies),
            CatalogSection("Series Demo", config.id, demoSeries)
        )
    }

    override suspend fun loadDetails(url: String): MediaItem {
        return (demoMovies + demoSeries).firstOrNull { it.url == url } ?: demoMovies.first()
    }

    override suspend fun extractServers(url: String): List<VideoServer> {
        val allEpisodes = demoSeries.flatMap { it.episodes }
        allEpisodes.firstOrNull { it.url == url }?.let { return it.servers }
        return (demoMovies + demoSeries).firstOrNull { it.url == url }?.servers ?: emptyList()
    }
}
