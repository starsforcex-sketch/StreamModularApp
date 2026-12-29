package com.streammodular.app.scanner

import com.streammodular.app.model.Episode
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.MediaType
import com.streammodular.app.model.ModuleType
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.UrlScanResult
import com.streammodular.app.model.VideoServer
import com.streammodular.app.network.HttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import com.streammodular.app.util.intentarSeguro

class UrlScanner(
    private val httpClient: HttpClient = HttpClient(),
    private val extractorRegistry: ServerExtractorRegistry = ServerExtractorRegistry.createDefault(httpClient)
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val seasonEpisodeRegex = Regex(
        """(?:s(\d{1,2})\s*[ex](\d{1,3})|(\d{1,2})x(\d{1,3})|(?:episodio|episode|cap[ií]tulo|cap|ep)\.?\s*(\d{1,3}))""",
        RegexOption.IGNORE_CASE
    )

    suspend fun scanUrl(
        rawUrl: String,
        moduleConfig: UrlModuleConfig? = null
    ): UrlScanResult {
        val url = normalizeInputUrl(rawUrl)
        if (url.isBlank()) {
            return UrlScanResult(
                scannedUrl = rawUrl,
                pageTitle = "URL inválida",
                detectedType = MediaType.UNKNOWN,
                mediaDetails = null,
                catalogItems = emptyList(),
                episodes = emptyList(),
                videoServers = emptyList(),
                error = "Ingresa una URL válida (http:// o https://)"
            )
        }

        // 1. Si la URL apunta directamente a un stream (.m3u8, .mp4, .mpd, .webm)
        val directType = StreamUrlUtils.detectStreamType(url)
        if (directType != StreamType.UNKNOWN) {
            val server = VideoServer(
                name = "Stream Directo (${directType.name})",
                url = url,
                quality = StreamUrlUtils.detectQuality(url),
                streamType = directType
            )
            val title = url.substringAfterLast('/').substringBefore('?').ifBlank { "Stream Directo" }
            return UrlScanResult(
                scannedUrl = url,
                pageTitle = title,
                detectedType = MediaType.MOVIE,
                mediaDetails = MediaItem(
                    id = url.hashCode().toString(),
                    title = title,
                    url = url,
                    type = MediaType.MOVIE,
                    providerId = moduleConfig?.id ?: "universal",
                    servers = listOf(server)
                ),
                catalogItems = emptyList(),
                episodes = emptyList(),
                videoServers = listOf(server)
            )
        }

        return try {
            val response = httpClient.fetchText(url)
            if (response.statusCode !in 200..299) {
                return UrlScanResult(
                    scannedUrl = url,
                    pageTitle = "Error HTTP ${response.statusCode}",
                    detectedType = MediaType.UNKNOWN,
                    mediaDetails = null,
                    catalogItems = emptyList(),
                    episodes = emptyList(),
                    videoServers = emptyList(),
                    error = "El servidor respondió con código HTTP ${response.statusCode}"
                )
            }

            val isJson = response.contentType.contains("application/json", ignoreCase = true) ||
                response.body.trimStart().startsWith("{") ||
                response.body.trimStart().startsWith("[") ||
                moduleConfig?.moduleType == ModuleType.JSON_API

            if (isJson) {
                parseJsonResponse(response.url, response.body, moduleConfig?.id ?: "universal")
            } else {
                parseHtmlResponse(response.url, response.body, moduleConfig)
            }
        } catch (e: Exception) {
            UrlScanResult(
                scannedUrl = url,
                pageTitle = "Error de conexión",
                detectedType = MediaType.UNKNOWN,
                mediaDetails = null,
                catalogItems = emptyList(),
                episodes = emptyList(),
                videoServers = emptyList(),
                error = e.message ?: "Error desconocido al escanear la URL"
            )
        }
    }

    suspend fun parseHtmlResponse(
        pageUrl: String,
        html: String,
        moduleConfig: UrlModuleConfig? = null
    ): UrlScanResult {
        val doc = Jsoup.parse(html, pageUrl)
        val jsonLdMeta = extractJsonLdMetadata(doc)

        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
        val pageTitle = ogTitle?.takeIf { it.isNotBlank() }
            ?: jsonLdMeta.title
            ?: doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.title().ifBlank { StreamUrlUtils.hostLabel(pageUrl) }

        val posterUrl = doc.selectFirst("meta[property=og:image]")?.attr("content")
            ?.let { StreamUrlUtils.resolveUrl(pageUrl, it) }
            ?: jsonLdMeta.posterUrl?.let { StreamUrlUtils.resolveUrl(pageUrl, it) }

        val description = extractSynopsis(doc, jsonLdMeta)

        val videoServers = extractorRegistry.extractAll(pageUrl, doc)
        val episodes = extractEpisodes(pageUrl, doc)
        val totalEpisodes = maxOf(episodes.size, jsonLdMeta.numberOfEpisodes ?: 0).takeIf { it > 0 }
        val catalogItems = if (moduleConfig?.moduleType == ModuleType.CSS_RULES && moduleConfig.itemSelector.isNotBlank()) {
            extractCatalogWithCssRules(pageUrl, doc, moduleConfig)
        } else {
            extractCatalogAuto(pageUrl, doc, moduleConfig?.id ?: "universal")
        }

        val detectedType = when {
            episodes.isNotEmpty() || jsonLdMeta.type == MediaType.SERIES -> MediaType.SERIES
            videoServers.isNotEmpty() || jsonLdMeta.type == MediaType.MOVIE -> MediaType.MOVIE
            catalogItems.isNotEmpty() -> MediaType.UNKNOWN
            else -> MediaType.UNKNOWN
        }

        val mediaDetails = if (videoServers.isNotEmpty() || episodes.isNotEmpty() || posterUrl != null || !description.isNullOrBlank()) {
            MediaItem(
                id = pageUrl.hashCode().toString(),
                title = pageTitle,
                url = pageUrl,
                posterUrl = posterUrl,
                description = description,
                type = if (episodes.isNotEmpty() || jsonLdMeta.type == MediaType.SERIES) MediaType.SERIES else MediaType.MOVIE,
                providerId = moduleConfig?.id ?: "universal",
                totalEpisodes = totalEpisodes,
                episodes = episodes,
                servers = videoServers
            )
        } else {
            null
        }

        val (subdomains, routes) = extractSubdomainsAndRoutes(pageUrl, doc)

        return UrlScanResult(
            scannedUrl = pageUrl,
            pageTitle = pageTitle,
            detectedType = detectedType,
            mediaDetails = mediaDetails,
            catalogItems = catalogItems,
            episodes = episodes,
            videoServers = videoServers,
            discoveredSubdomains = subdomains,
            discoveredRoutes = routes
        )
    }

    fun parseJsonResponse(
        sourceUrl: String,
        rawJson: String,
        providerId: String
    ): UrlScanResult {
        return try {
            val root = json.parseToJsonElement(rawJson)
            val items = mutableListOf<MediaItem>()
            val servers = mutableListOf<VideoServer>()

            val arrayElement: JsonArray? = when (root) {
                is JsonArray -> root
                is JsonObject -> {
                    val key = listOf("items", "catalog", "results", "metas", "videos", "data", "movies", "series")
                        .firstOrNull { root[it] is JsonArray }
                    key?.let { root[it]?.jsonArray }
                }
                else -> null
            }

            val listaStreams = (root as? JsonObject)?.get("streams") as? JsonArray
            if (listaStreams != null) {
                listaStreams.forEachIndexed { idx, el ->
                    val obj = el.jsonObject
                    val streamUrl = obj.str("url") ?: obj.str("file") ?: obj.str("src")
                    if (streamUrl != null) {
                        val type = StreamUrlUtils.detectStreamType(streamUrl)
                        servers.add(
                            VideoServer(
                                name = obj.str("name") ?: obj.str("title") ?: "Stream #${idx + 1}",
                                url = streamUrl,
                                quality = obj.str("quality") ?: StreamUrlUtils.detectQuality(streamUrl),
                                streamType = if (type == StreamType.UNKNOWN) StreamType.MP4 else type
                            )
                        )
                    }
                }
            }

            arrayElement?.forEachIndexed { idx, el ->
                if (el is JsonObject) {
                    val title = el.str("title") ?: el.str("name") ?: "Elemento #${idx + 1}"
                    val itemUrl = el.str("url") ?: el.str("link") ?: el.str("streamUrl") ?: sourceUrl
                    val poster = el.str("poster") ?: el.str("posterUrl") ?: el.str("image") ?: el.str("thumbnail")
                    val desc = el.str("description") ?: el.str("overview") ?: el.str("synopsis")
                    val typeStr = (el.str("type") ?: "").lowercase()
                    val mediaType = when {
                        "series" in typeStr || "tv" in typeStr -> MediaType.SERIES
                        "movie" in typeStr || "film" in typeStr -> MediaType.MOVIE
                        else -> MediaType.MOVIE
                    }

                    val directStream = el.str("streamUrl") ?: el.str("videoUrl") ?: el.str("file")
                    val itemServers = if (directStream != null) {
                        listOf(
                            VideoServer(
                                name = "JSON Stream",
                                url = directStream,
                                quality = el.str("quality") ?: StreamUrlUtils.detectQuality(directStream),
                                streamType = StreamUrlUtils.detectStreamType(directStream)
                                    .let { if (it == StreamType.UNKNOWN) StreamType.MP4 else it }
                            )
                        )
                    } else {
                        emptyList()
                    }

                    items.add(
                        MediaItem(
                            id = el.str("id") ?: "${sourceUrl.hashCode()}_$idx",
                            title = title,
                            url = StreamUrlUtils.resolveUrl(sourceUrl, itemUrl) ?: itemUrl,
                            posterUrl = poster?.let { StreamUrlUtils.resolveUrl(sourceUrl, it) },
                            description = desc,
                            type = mediaType,
                            year = el.str("year"),
                            providerId = providerId,
                            servers = itemServers
                        )
                    )
                }
            }

            UrlScanResult(
                scannedUrl = sourceUrl,
                pageTitle = "Catálogo JSON (${StreamUrlUtils.hostLabel(sourceUrl)})",
                detectedType = MediaType.UNKNOWN,
                mediaDetails = null,
                catalogItems = items,
                episodes = emptyList(),
                videoServers = servers
            )
        } catch (e: Exception) {
            UrlScanResult(
                scannedUrl = sourceUrl,
                pageTitle = "Error JSON",
                detectedType = MediaType.UNKNOWN,
                mediaDetails = null,
                catalogItems = emptyList(),
                episodes = emptyList(),
                videoServers = emptyList(),
                error = "No se pudo interpretar el JSON: ${e.message}"
            )
        }
    }

    private fun extractCatalogWithCssRules(
        pageUrl: String,
        doc: Document,
        config: UrlModuleConfig
    ): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        doc.select(config.itemSelector).forEachIndexed { idx, el ->
            val linkEl = if (config.linkSelector.isNotBlank()) el.selectFirst(config.linkSelector) else el.selectFirst("a[href]") ?: el
            val rawLink = linkEl?.attr("href").orEmpty()
            val resolvedLink = StreamUrlUtils.resolveUrl(pageUrl, rawLink) ?: return@forEachIndexed

            val title = if (config.titleSelector.isNotBlank()) {
                el.selectFirst(config.titleSelector)?.text()?.trim()
            } else {
                linkEl?.attr("title")?.takeIf { it.isNotBlank() } ?: el.text().trim()
            }.orEmpty().ifBlank { "Título #${idx + 1}" }

            val imgEl = if (config.imageSelector.isNotBlank()) el.selectFirst(config.imageSelector) else el.selectFirst("img")
            val rawImg = imgEl?.let { it.attr("data-src").ifBlank { it.attr("src") } }
            val resolvedImg = rawImg?.let { StreamUrlUtils.resolveUrl(pageUrl, it) }

            items.add(
                MediaItem(
                    id = resolvedLink.hashCode().toString(),
                    title = title,
                    url = resolvedLink,
                    posterUrl = resolvedImg,
                    type = inferMediaType(title, resolvedLink),
                    providerId = config.id
                )
            )
        }
        return items.distinctBy { it.url }
    }

    private fun extractSynopsis(doc: Document, jsonLdMeta: JsonLdMeta): String? {
        val selectors = listOf(
            "[itemprop=description]",
            ".synopsis",
            ".sinopsis",
            "#synopsis",
            "#sinopsis",
            ".plot",
            ".storyline",
            ".overview",
            ".description",
            ".entry-content > p"
        )
        for (selector in selectors) {
            val text = doc.selectFirst(selector)?.text()?.trim()
            if (!text.isNullOrBlank() && text.length >= 20) {
                return text
            }
        }
        return jsonLdMeta.description
            ?: doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[name=description]")?.attr("content")?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun extractCatalogAuto(
        pageUrl: String,
        doc: Document,
        providerId: String
    ): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        val candidates = doc.select("article, .card, .movie, .serie, .item, .post, li a[href], div a[href]")

        for (el in candidates) {
            val anchor = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: continue
            val href = StreamUrlUtils.resolveUrl(pageUrl, anchor.attr("href")) ?: continue
            if (href == pageUrl || href.startsWith("#")) continue

            val img = el.selectFirst("img") ?: anchor.selectFirst("img") ?: continue
            val rawImg = img.attr("data-src").ifBlank {
                img.attr("data-lazy-src").ifBlank { img.attr("src") }
            }
            val poster = StreamUrlUtils.resolveUrl(pageUrl, rawImg) ?: continue

            val title = listOf(
                el.selectFirst("h2, h3, h4, .title, .name")?.text(),
                anchor.attr("title"),
                img.attr("alt"),
                anchor.text()
            ).firstOrNull { !it.isNullOrBlank() }?.trim() ?: continue

            if (title.length < 2 || title.length > 120) continue
            // Evitar enlaces que ya son episodios directos
            if (seasonEpisodeRegex.containsMatchIn(title) || seasonEpisodeRegex.containsMatchIn(href)) continue

            val sectionHint = detectSectionHint(el)
            val inferredType = when {
                sectionHint == MediaType.SERIES -> MediaType.SERIES
                sectionHint == MediaType.MOVIE -> MediaType.MOVIE
                else -> inferMediaType(title, href)
            }

            val cardRating = el.selectFirst(".rating, .score, .imdb, .vote")?.text()?.trim()?.take(6)
            val cardGenre = el.selectFirst(".genre, .category, .tag")?.text()?.trim()?.take(24)
            val cardYear = el.selectFirst(".year, .date")?.text()?.trim()?.take(4)
            val cardSynopsis = el.selectFirst(".synopsis, .sinopsis, .description, p")?.text()?.trim()?.takeIf { it.length >= 20 }

            items.add(
                MediaItem(
                    id = href.hashCode().toString(),
                    title = title,
                    url = href,
                    posterUrl = poster,
                    description = cardSynopsis,
                    type = inferredType,
                    year = cardYear,
                    rating = cardRating,
                    genre = cardGenre,
                    providerId = providerId
                )
            )
        }
        return items.distinctBy { it.url }.take(80)
    }

    private fun detectSectionHint(el: Element): MediaType {
        val section = el.closest("section, .section, .catalog-section, .row, .block") ?: return MediaType.UNKNOWN
        val heading = section.selectFirst("h1, h2, h3, .section-title")?.text()?.lowercase().orEmpty()
        val idClass = "${section.id()} ${section.className()}".lowercase()
        val combined = "$heading $idClass"
        return when {
            "serie" in combined || "tv" in combined || "capítulo" in combined -> MediaType.SERIES
            "película" in combined || "pelicula" in combined || "movie" in combined -> MediaType.MOVIE
            else -> MediaType.UNKNOWN
        }
    }

    private fun extractEpisodes(pageUrl: String, doc: Document): List<Episode> {
        val episodes = mutableListOf<Episode>()
        val links = doc.select("a[href]")
        val seasonHintRegex = Regex("""(?:temporada|season)\s*(\d{1,2})""", RegexOption.IGNORE_CASE)

        for (a in links) {
            val href = StreamUrlUtils.resolveUrl(pageUrl, a.attr("href")) ?: continue
            val text = a.text().trim().ifBlank { a.attr("title").trim() }
            val match = seasonEpisodeRegex.find(text) ?: seasonEpisodeRegex.find(href) ?: continue

            val containerSeason = a.closest("[data-season], .season, .temporada, section")?.let { container ->
                container.attr("data-season").toIntOrNull()
                    ?: seasonHintRegex.find(container.selectFirst("h2, h3, h4, .season-title")?.text().orEmpty())
                        ?.groupValues?.get(1)?.toIntOrNull()
                    ?: seasonHintRegex.find(container.id())?.groupValues?.get(1)?.toIntOrNull()
            }

            val season = match.groupValues[1].toIntOrNull()
                ?: match.groupValues[3].toIntOrNull()
                ?: containerSeason
                ?: 1
            val epNum = match.groupValues[2].toIntOrNull()
                ?: match.groupValues[4].toIntOrNull()
                ?: match.groupValues[5].toIntOrNull()
                ?: (episodes.size + 1)

            val thumb = a.selectFirst("img")?.let {
                StreamUrlUtils.resolveUrl(pageUrl, it.attr("data-src").ifBlank { it.attr("src") })
            }

            episodes.add(
                Episode(
                    id = href.hashCode().toString(),
                    title = text.ifBlank { "Episodio $epNum" },
                    seasonNumber = season,
                    episodeNumber = epNum,
                    url = href,
                    thumbnailUrl = thumb
                )
            )
        }

        return episodes
            .distinctBy { it.url }
            .sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
    }

    private fun inferMediaType(title: String, url: String): MediaType {
        val combined = "$title $url".lowercase()
        return when {
            "serie" in combined || "series" in combined || "/tv/" in combined || "temporada" in combined -> MediaType.SERIES
            else -> MediaType.MOVIE
        }
    }

    private data class JsonLdMeta(
        val title: String? = null,
        val posterUrl: String? = null,
        val description: String? = null,
        val type: MediaType = MediaType.UNKNOWN,
        val numberOfEpisodes: Int? = null
    )

    private fun extractJsonLdMetadata(doc: Document): JsonLdMeta {
        val scripts = doc.select("script[type=application/ld+json]")
        for (script in scripts) {
            try {
                val el = json.parseToJsonElement(script.data())
                if (el is JsonObject) {
                    val schemaType = el.str("@type")?.lowercase().orEmpty()
                    val mediaType = when {
                        "tvseries" in schemaType || "episode" in schemaType -> MediaType.SERIES
                        "movie" in schemaType || "videoobject" in schemaType -> MediaType.MOVIE
                        else -> MediaType.UNKNOWN
                    }
                    return JsonLdMeta(
                        title = el.str("name") ?: el.str("headline"),
                        posterUrl = el.str("image") ?: (el["image"] as? JsonObject)?.str("url"),
                        description = el.str("description"),
                        type = mediaType,
                        numberOfEpisodes = el.str("numberOfEpisodes")?.toIntOrNull()
                    )
                }
            } catch (_: Exception) {
                // Ignorar JSON-LD mal formado
            }
        }
        return JsonLdMeta()
    }

    private fun JsonObject.str(key: String): String? {
        val value: JsonElement = this[key] ?: return null
        return intentarSeguro { value.jsonPrimitive.content }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun extractSubdomainsAndRoutes(
        pageUrl: String,
        doc: Document
    ): Pair<List<String>, List<String>> {
        val baseUri = intentarSeguro { java.net.URI(pageUrl) }.getOrNull() ?: return emptyList<String>() to emptyList()
        val baseHost = baseUri.host?.lowercase()?.removePrefix("www.") ?: return emptyList<String>() to emptyList()
        val hostParts = baseHost.split(".")
        val rootDomain = if (hostParts.size >= 2) {
            hostParts.takeLast(2).joinToString(".")
        } else {
            baseHost
        }

        val subdomains = linkedSetOf<String>()
        val routes = linkedSetOf<String>()
        val urlInTextRegex = Regex("""https?://[a-zA-Z0-9.-]+(?:/[^\s"'<>\\)]*)?""")
        val routeKeywords = listOf(
            "pelicula", "peliculas", "movie", "movies", "serie", "series",
            "tv", "inicio", "catalogo", "estrenos", "anime", "populares"
        )

        val candidateUrls = linkedSetOf<String>()
        doc.select("a[href], iframe[src], script[src], link[href], img[src]").forEach { el ->
            val raw = el.attr("href").ifBlank { el.attr("src") }
            StreamUrlUtils.resolveUrl(pageUrl, raw)?.let { candidateUrls.add(it) }
        }
        doc.select("script").forEach { script ->
            urlInTextRegex.findAll(script.data()).forEach { match ->
                candidateUrls.add(match.value)
            }
        }

        for (url in candidateUrls) {
            val uri = intentarSeguro { java.net.URI(url) }.getOrNull() ?: continue
            val host = uri.host?.lowercase() ?: continue
            val cleanHost = host.removePrefix("www.")

            if (cleanHost != baseHost && cleanHost.endsWith(".$rootDomain")) {
                val scheme = uri.scheme ?: "https"
                subdomains.add("$scheme://$host")
            }

            if (cleanHost == baseHost || cleanHost.endsWith(".$rootDomain")) {
                val path = uri.path?.lowercase().orEmpty()
                if (path.isNotBlank() && path != "/" && routeKeywords.any { it in path }) {
                    val cleanRoute = "${uri.scheme ?: "https"}://$host${uri.path}"
                    if (cleanRoute.length <= 120) {
                        routes.add(cleanRoute)
                    }
                }
            }
        }

        return subdomains.take(25) to routes.take(20)
    }

    private fun normalizeInputUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }
}
