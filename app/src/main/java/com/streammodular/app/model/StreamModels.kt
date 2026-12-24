package com.streammodular.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class MediaType {
    MOVIE,
    SERIES,
    LIVE,
    UNKNOWN
}

@Serializable
enum class StreamType {
    HLS,      // .m3u8
    DASH,     // .mpd
    MP4,      // .mp4
    WEBM,     // .webm
    EMBED,    // iframe / página de servidor externo
    UNKNOWN
}

@Serializable
data class VideoServer(
    val name: String,
    val url: String,
    val quality: String = "Auto",
    val streamType: StreamType = StreamType.UNKNOWN,
    val headers: Map<String, String> = emptyMap()
) {
    /**
     * Se calcula a partir de [streamType] para que nunca se desincronice
     * al deserializar configuraciones antiguas o al hacer copy().
     */
    val isDirectPlayable: Boolean
        get() = streamType in DIRECT_PLAYABLE_TYPES

    /** Servidores EMBED se reproducen en la WebView interna, no con ExoPlayer. */
    val isEmbedPlayable: Boolean
        get() = streamType == StreamType.EMBED

    /** Cualquier servidor que la app puede reproducir sin salir a un navegador externo. */
    val canPlayInApp: Boolean
        get() = isDirectPlayable || isEmbedPlayable

    companion object {
        private val DIRECT_PLAYABLE_TYPES = setOf(
            StreamType.HLS,
            StreamType.DASH,
            StreamType.MP4,
            StreamType.WEBM
        )
    }
}

@Serializable
data class Episode(
    val id: String,
    val title: String,
    val seasonNumber: Int = 1,
    val episodeNumber: Int = 1,
    val url: String,
    val thumbnailUrl: String? = null,
    val servers: List<VideoServer> = emptyList()
)

@Serializable
data class MediaItem(
    val id: String,
    val title: String,
    val url: String,
    val posterUrl: String? = null,
    val description: String? = null,
    val type: MediaType = MediaType.UNKNOWN,
    val year: String? = null,
    val rating: String? = null,
    val genre: String? = null,
    val providerId: String = "universal",
    val totalEpisodes: Int? = null,
    val episodes: List<Episode> = emptyList(),
    val servers: List<VideoServer> = emptyList(),
    /** Texto técnico de la última lectura de la ficha (HTTP, tamaño, pistas). */
    val diagnostic: String? = null
) {
    val effectiveEpisodeCount: Int
        get() = maxOf(episodes.size, totalEpisodes ?: 0)
}

@Serializable
data class CatalogSection(
    val title: String,
    val providerId: String,
    val items: List<MediaItem>
)

@Serializable
enum class ModuleType {
    HTML_AUTO,   // Escaneo automático inteligente de cualquier página web
    CSS_RULES,   // Escaneo usando selectores CSS personalizados
    JSON_API,    // Endpoint JSON (catálogos / streams)
    SCRIPT,      // Script JS propio: extrae catálogo, detalles, episodios y servidores
    SPEC         // Planilla JSON (streamer-modular/2): selectores, JS, endpoints y resolvers
}

@Serializable
data class UrlModuleConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val catalogPath: String = "",
    val moduleType: ModuleType = ModuleType.HTML_AUTO,
    val itemSelector: String = "",
    val titleSelector: String = "",
    val linkSelector: String = "",
    val imageSelector: String = "",
    val scriptCode: String = "",
    val specJson: String = "",
    val enabled: Boolean = true,
    val isBuiltIn: Boolean = false,
    val discoveredSubdomains: List<String> = emptyList(),
    val discoveredRoutes: List<String> = emptyList()
) {
    fun fullCatalogUrl(): String {
        if (catalogPath.isBlank()) return baseUrl
        if (catalogPath.startsWith("http://") || catalogPath.startsWith("https://")) {
            return catalogPath
        }
        val base = baseUrl.trimEnd('/')
        val path = catalogPath.trimStart('/')
        return "$base/$path"
    }
}

/**
 * Módulo "resolver": script JS que recibe la URL de un servidor de video (normalmente un embed
 * o una página intermedia) y devuelve los streams reproducibles (.m3u8 / .mp4 / .mpd...).
 * Se aplica por host, así un resolver sirve para todos los sitios que usen ese servidor.
 */
@Serializable
data class ResolverConfig(
    val id: String,
    val name: String,
    val hosts: List<String> = emptyList(),
    val script: String = "",
    val enabled: Boolean = true,
    val isBuiltIn: Boolean = false
) {
    val hostLabel: String
        get() = hosts.joinToString(", ")

    fun matches(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return false
        if (hosts.isEmpty()) return false
        return hosts.any { pattern ->
            val clean = pattern.trim().lowercase()
                .removePrefix("*.")
                .removePrefix(".")
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
            clean.isNotBlank() && (host == clean || host.endsWith(".$clean") || host.contains(clean))
        }
    }
}

data class UrlScanResult(
    val scannedUrl: String,
    val pageTitle: String,
    val detectedType: MediaType,
    val mediaDetails: MediaItem?,
    val catalogItems: List<MediaItem>,
    val episodes: List<Episode>,
    val videoServers: List<VideoServer>,
    val discoveredSubdomains: List<String> = emptyList(),
    val discoveredRoutes: List<String> = emptyList(),
    val error: String? = null
)

/** Entrada del historial "Vistos". */
@Serializable
data class WatchedEntry(
    val mediaId: String,
    val title: String,
    val mediaUrl: String,
    val providerId: String = "universal",
    val posterUrl: String? = null,
    val episodeId: String? = null,
    val episodeTitle: String? = null,
    val seasonNumber: Int = 1,
    val episodeNumber: Int = 0,
    val serverName: String = "",
    val timestamp: Long = 0L
)
