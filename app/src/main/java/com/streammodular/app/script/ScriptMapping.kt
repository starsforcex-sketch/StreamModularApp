package com.streammodular.app.script

import com.streammodular.app.model.Episode
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.MediaType
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.scanner.StreamUrlUtils
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Convierte el JSON que devuelve un script de usuario en los modelos de la app.
 * Todo es tolerante: si un campo falta o tiene otro tipo se ignora en lugar de fallar.
 */
object ScriptMapping {

    // ---------- Servidores ----------

    fun servers(payload: JsonElement?, referer: String?): List<VideoServer> {
        val elements = serverElements(payload)
        val servers = mutableListOf<VideoServer>()
        elements.forEachIndexed { index, element ->
            when (element) {
                is JsonPrimitive -> {
                    val url = element.contentOrNull?.trim().orEmpty()
                    if (url.isNotBlank()) servers.add(buildServer(url, null, index, referer))
                }
                is JsonObject -> {
                    val url = element.string("url", "file", "src", "link", "stream", "player")
                    if (!url.isNullOrBlank()) servers.add(buildServer(url, element, index, referer))
                }
                else -> Unit
            }
        }
        return servers.distinctBy { it.url }
    }

    private fun serverElements(payload: JsonElement?): List<JsonElement> {
        return when (payload) {
            is JsonArray -> payload.toList()
            is JsonObject -> {
                val listKey = SERVER_LIST_KEYS.firstOrNull { payload[it] is JsonArray }
                when {
                    listKey != null -> (payload[listKey] as JsonArray).toList()
                    payload.string("url", "file", "src", "link") != null -> listOf(payload)
                    else -> listOf("data", "result", "response", "details", "detail")
                        .firstNotNullOfOrNull { key ->
                            (payload[key] as? JsonObject)?.let { inner -> serverElements(inner) }
                        }
                        .orEmpty()
                }
            }
            else -> emptyList()
        }
    }

    private fun buildServer(
        url: String,
        obj: JsonObject?,
        index: Int,
        referer: String?
    ): VideoServer {
        val name = obj?.string("name", "label", "server", "title", "lang") ?: "Servidor ${index + 1}"
        val quality = obj?.string("quality", "resolution", "res", "height")
            ?: StreamUrlUtils.detectQuality(url)
        val explicitType = obj?.string("type", "streamType", "format", "mime")
        val headers = buildMap {
            if (!referer.isNullOrBlank()) put("Referer", referer)
            val rawHeaders = obj?.get("headers")
            if (rawHeaders is JsonObject) {
                rawHeaders.forEach { (key, value) ->
                    value.stringValue()?.let { headerValue -> put(key, headerValue) }
                }
            }
        }
        return VideoServer(
            name = name,
            url = url,
            quality = quality,
            streamType = streamTypeFrom(explicitType, url),
            headers = headers
        )
    }

    private fun streamTypeFrom(explicit: String?, url: String): StreamType {
        val type = explicit?.lowercase().orEmpty()
        return when {
            type.contains("m3u8") || type.contains("hls") -> StreamType.HLS
            type.contains("mpd") || type.contains("dash") -> StreamType.DASH
            type.contains("webm") -> StreamType.WEBM
            type.contains("mp4") -> StreamType.MP4
            type.contains("embed") || type.contains("iframe") || type.contains("html") ->
                StreamType.EMBED
            else -> {
                val detected = StreamUrlUtils.detectStreamType(url)
                when {
                    detected != StreamType.UNKNOWN -> detected
                    url.startsWith("http") -> StreamType.EMBED
                    else -> StreamType.UNKNOWN
                }
            }
        }
    }

    // ---------- Catálogo ----------

    fun catalog(payload: JsonElement?, providerId: String, baseUrl: String): List<MediaItem> {
        val elements = catalogElements(payload)
        return elements
            .mapNotNull { element -> item(element, providerId, baseUrl) }
            .distinctBy { it.url }
            .take(200)
    }

    private fun catalogElements(payload: JsonElement?): List<JsonElement> {
        return when (payload) {
            is JsonArray -> payload.toList()
            is JsonObject -> {
                val listKey = CATALOG_LIST_KEYS.firstOrNull { payload[it] is JsonArray }
                when {
                    listKey != null -> (payload[listKey] as JsonArray).toList()
                    else -> listOf("data", "result", "response")
                        .firstNotNullOfOrNull { key ->
                            (payload[key] as? JsonObject)?.let { inner -> catalogElements(inner) }
                        }
                        .orEmpty()
                }
            }
            else -> emptyList()
        }
    }

    private fun item(element: JsonElement, providerId: String, baseUrl: String): MediaItem? {
        if (element is JsonPrimitive) {
            val rawUrl = element.contentOrNull?.trim().orEmpty()
            if (rawUrl.isBlank()) return null
            val url = StreamUrlUtils.resolveUrl(baseUrl, rawUrl) ?: rawUrl
            return MediaItem(
                id = url.hashCode().toString(),
                title = url.substringAfterLast('/').ifBlank { url },
                url = url,
                providerId = providerId,
                type = inferType(null, url)
            )
        }

        val obj = element as? JsonObject ?: return null
        val rawUrl = obj.string("url", "link", "href", "path", "permalink", "slug") ?: return null
        val url = StreamUrlUtils.resolveUrl(baseUrl, rawUrl) ?: rawUrl
        val title = obj.string("title", "name", "label") ?: url.substringAfterLast('/').ifBlank { url }
        val poster = obj.string("poster", "image", "thumb", "thumbnail", "cover", "img")
            ?.let { StreamUrlUtils.resolveUrl(baseUrl, it) ?: it }

        return MediaItem(
            id = url.hashCode().toString(),
            title = title,
            url = url,
            posterUrl = poster,
            description = obj.string("description", "synopsis", "sinopsis", "overview", "plot"),
            type = inferType(obj.string("type", "mediaType", "kind", "category"), "$title $url"),
            year = obj.string("year", "date", "releaseYear", "released"),
            rating = obj.string("rating", "score", "vote", "stars"),
            genre = obj.string("genre", "tags"),
            providerId = providerId,
            totalEpisodes = obj.int("totalEpisodes", "episodesCount", "count")
                ?: obj.array("episodes")?.size,
            episodes = episodes(obj["episodes"], url),
            servers = servers(obj["servers"], url)
        )
    }

    // ---------- Episodios ----------

    fun episodes(payload: JsonElement?, baseUrl: String): List<Episode> {
        val array = when (payload) {
            is JsonArray -> payload
            is JsonObject -> payload.array("episodes", "episodios", "capitulos", "capítulos", "items")
            else -> null
        } ?: return emptyList()

        return array.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val rawUrl = obj.string("url", "link", "href") ?: return@mapIndexedNotNull null
            val url = StreamUrlUtils.resolveUrl(baseUrl, rawUrl) ?: rawUrl
            Episode(
                id = url.hashCode().toString(),
                title = obj.string("title", "name") ?: "Episodio ${index + 1}",
                seasonNumber = obj.int("season", "seasonNumber", "temporada") ?: 1,
                episodeNumber = obj.int("episode", "episodeNumber", "number", "capitulo", "ep")
                    ?: (index + 1),
                url = url,
                thumbnailUrl = obj.string("thumbnail", "poster", "image")
                    ?.let { StreamUrlUtils.resolveUrl(baseUrl, it) ?: it },
                servers = servers(obj["servers"], url)
            )
        }.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
    }

    // ---------- Detalle de una película / serie ----------

    fun mediaItem(payload: JsonElement?, providerId: String, pageUrl: String): MediaItem? {
        val obj = when (payload) {
            is JsonObject -> (payload["details"] as? JsonObject)
                ?: (payload["media"] as? JsonObject)
                ?: (payload["item"] as? JsonObject)
                ?: payload
            is JsonArray -> (payload.firstOrNull { it is JsonObject } as? JsonObject)
            else -> null
        } ?: return null

        // Sin título el script no está devolviendo un detalle utilizable.
        val title = obj.string("title", "name", "label") ?: return null

        val servers = servers(obj["servers"], pageUrl)
            .ifEmpty { servers(payload, pageUrl) }
        val episodes = episodes(obj["episodes"], pageUrl)
            .ifEmpty { episodes(payload, pageUrl) }

        return MediaItem(
            id = pageUrl.hashCode().toString(),
            title = title,
            url = obj.string("pageUrl", "url") ?: pageUrl,
            posterUrl = obj.string("poster", "image", "thumb", "thumbnail", "cover")
                ?.let { StreamUrlUtils.resolveUrl(pageUrl, it) ?: it },
            description = obj.string("description", "synopsis", "sinopsis", "overview", "plot"),
            type = if (episodes.isNotEmpty()) {
                MediaType.SERIES
            } else {
                inferType(obj.string("type", "mediaType", "kind"), "$title $pageUrl")
            },
            year = obj.string("year", "date", "releaseYear"),
            rating = obj.string("rating", "score", "vote"),
            genre = obj.string("genre", "category"),
            providerId = providerId,
            totalEpisodes = obj.int("totalEpisodes", "episodesCount")
                ?: episodes.size.takeIf { it > 0 },
            episodes = episodes,
            servers = servers
        )
    }

    private fun inferType(raw: String?, hint: String): MediaType {
        val type = raw?.lowercase().orEmpty()
        val lower = hint.lowercase()
        return when {
            type.contains("serie") || type == "tv" || type == "show" || type.contains("anime") ->
                MediaType.SERIES
            type.contains("movie") || type.contains("pelicula") || type.contains("film") ->
                MediaType.MOVIE
            type.contains("live") || type.contains("channel") -> MediaType.LIVE
            lower.contains("serie") || lower.contains("temporada") || lower.contains("/tv/") ->
                MediaType.SERIES
            else -> MediaType.MOVIE
        }
    }

    // ---------- Helpers JSON ----------

    private val SERVER_LIST_KEYS = listOf(
        "servers", "sources", "streams", "links", "videos", "players", "options"
    )

    private val CATALOG_LIST_KEYS = listOf(
        "items", "catalog", "results", "movies", "series", "list", "posts", "entries"
    )

    private fun JsonObject.string(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key] ?: continue
            val text = (value as? JsonPrimitive)?.contentOrNull?.trim()
            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    private fun JsonObject.int(vararg keys: String): Int? {
        for (key in keys) {
            val value = this[key] ?: continue
            if (value !is JsonPrimitive) continue
            val text = value.contentOrNull?.trim() ?: continue
            text.toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun JsonObject.array(vararg keys: String): JsonArray? {
        for (key in keys) {
            val value = this[key]
            if (value is JsonArray) return value
        }
        return null
    }

    private fun JsonElement.stringValue(): String? =
        (this as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
}
