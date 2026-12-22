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
    val progress: Float = 0f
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
    val servers: List<VideoServer> = emptyList()
)

data class Season(val number: Int, val title: String = "Temporada $number", val episodes: List<Episode> = emptyList())

data class MediaDetail(val item: MediaItem, val seasons: List<Season> = emptyList(), val servers: List<VideoServer> = emptyList())

data class CatalogSection(val title: String, val items: List<MediaItem>)

data class SourceConfig(
    val baseUrl: String = "",
    val subdomains: List<String> = emptyList(),
    val homePath: String = "/",
    val moviesPath: String = "/peliculas",
    val seriesPath: String = "/series"
)
