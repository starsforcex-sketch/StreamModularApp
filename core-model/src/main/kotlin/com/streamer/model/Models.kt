package com.streamer.model

enum class MediaType { MOVIE, SERIES }

data class MediaItem(
    val id: String,
    val title: String,
    val type: MediaType,
    val detailUrl: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    val synopsis: String = "",
    val genres: List<String> = emptyList(),
    val progress: Float = 0f,
    val status: String = "",
    val lastSeenEpisode: Int? = null
)

data class VideoServer(
    val name: String,
    val url: String,
    val quality: String = "Auto",
    val headers: Map<String, String> = emptyMap()
) {
    val isHls: Boolean get() = url.contains(".m3u8", ignoreCase = true)
}

data class Episode(
    val id: String,
    val number: Int,
    val title: String,
    val synopsis: String = "",
    val durationMinutes: Int? = null,
    val detailUrl: String = "",
    val servers: List<VideoServer> = emptyList(),
    val thumbnailUrl: String? = null
)

data class Season(val number: Int, val title: String = "Temporada $number", val episodes: List<Episode> = emptyList())

data class MediaDetail(val item: MediaItem, val seasons: List<Season> = emptyList(), val servers: List<VideoServer> = emptyList())

data class CatalogSection(val title: String, val items: List<MediaItem>)

data class SourceConfig(
    val baseUrl: String = "",
    val moduleScript: String = "",
    val subdomains: List<String> = emptyList(),
    val homePath: String = "/",
    val moviesPath: String = "/peliculas",
    val seriesPath: String = "/series"
)

/**
 * Script de módulo de una página: la app lo lee y sabe cómo extraer
 * inicio, sinopsis, temporadas, capítulos y servidores de ese sitio.
 * Se escribe en JSON; todos los campos son opcionales menos baseUrl.
 */
data class ModuleScript(
    val name: String = "",
    val baseUrl: String = "",
    val moviesPath: String = "",
    val seriesPath: String = "",
    val searchPath: String = "",          // usa {q} para la búsqueda
    val itemSelector: String = "",        // tarjeta de película/serie
    val titleSelector: String = "",
    val posterSelector: String = "",
    val synopsisSelector: String = "",
    val seasonSelector: String = "",      // bloque de cada temporada
    val episodeSelector: String = "",     // enlace de cada capítulo
    val serverSelector: String = "",      // iframe/enlace de cada servidor
    // Formato propio StreamerModular por secciones (v2):
    val searchItemSelector: String = "",  // tarjeta en resultados de búsqueda
    val genreSelector: String = "",       // géneros en la ficha
    val backdropSelector: String = "",    // portada grande en la ficha
    val episodeType: String = "",         // capitulos.tipo: "" | "dom" | "javascript" | "api"
    val episodeVariable: String = "",     // capitulos.variable, ej. "var capitulos ="
    val episodeUrlPattern: String = "",   // capitulos.urlPatron, ej. "/ver/{slug}-{n}"
    val episodeEndpoint: String = "",     // capitulos.endpoint con {slug} y {url}
    val serverType: String = "",          // servidores.tipo: "" | "javascript" | "api"
    val serverVariable: String = "",      // servidores.variable, ej. "var videos ="
    val serverEndpoint: String = "",      // servidores.endpoint con {slug}
    val resolvers: List<ModuleResolver> = emptyList()
)

/**
 * Resolver de servidor: cuando la URL de un servidor coincide con
 * [match] (parte del dominio), la app abre esa página y extrae el
 * video directo con el selector CSS o con el patrón (regex, grupo 1).
 */
data class ModuleResolver(
    val name: String = "",
    val match: String = "",
    val selector: String = "",
    val pattern: String = "",
    val attribute: String = ""
)
