package com.streammodular.app.spec

import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.Episode
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.MediaType
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.network.HttpClient
import com.streammodular.app.scanner.StreamUrlUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Motor que aplica una planilla [SpecModule] a páginas reales.
 *
 * Las funciones `parse*` son puras (reciben HTML) para poder probarlas sin red;
 * las funciones `load*` descargan y delegan en ellas.
 */
class SpecEngine(
    private val httpClient: HttpClient = HttpClient()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ---------------------------------------------------------------- red

    suspend fun fetch(url: String, headers: Map<String, String> = emptyMap()): String =
        runCatching { httpClient.fetchText(url, headers).body }.getOrDefault("")

    suspend fun loadCatalog(spec: SpecModule): List<CatalogSection> {
        val cache = mutableMapOf<String, String>()

        suspend fun load(path: String): String {
            if (path.isBlank()) return ""
            cache[path]?.let { return it }
            val url = spec.absolute(path)
            val body = fetch(url, mapOf("Referer" to spec.baseUrl))
            cache[path] = body
            return body
        }

        val sections = mutableListOf<CatalogSection>()
        val moviePath = spec.inicio.peliculas.trim()
        val seriesPath = spec.inicio.series.trim()

        if (moviePath.isNotBlank() && seriesPath.isNotBlank() && moviePath == seriesPath) {
            val html = load(moviePath)
            if (html.isNotBlank()) {
                val items = parseCatalog(spec, spec.absolute(moviePath), html, MediaType.SERIES)
                    .map { it.copy(providerId = spec.modulo.nombre) }
                if (items.isNotEmpty()) {
                    sections += CatalogSection(
                        title = spec.nombre,
                        providerId = spec.modulo.nombre,
                        items = items
                    )
                }
            }
            return sections
        }

        if (moviePath.isNotBlank()) {
            val html = load(moviePath)
            if (html.isNotBlank()) {
                val items = parseCatalog(spec, spec.absolute(moviePath), html, MediaType.MOVIE)
                if (items.isNotEmpty()) {
                    sections += CatalogSection("Películas · ${spec.nombre}", spec.nombre, items)
                }
            }
        }
        if (seriesPath.isNotBlank()) {
            val html = load(seriesPath)
            if (html.isNotBlank()) {
                val items = parseCatalog(spec, spec.absolute(seriesPath), html, MediaType.SERIES)
                if (items.isNotEmpty()) {
                    sections += CatalogSection("Series · ${spec.nombre}", spec.nombre, items)
                }
            }
        }
        return sections
    }

    suspend fun searchCatalog(spec: SpecModule, query: String): List<MediaItem> {
        val route = spec.buscador.ruta
        if (route.isBlank() || query.isBlank()) return emptyList()
        val url = spec.absolute(route.replace("{q}", java.net.URLEncoder.encode(query, "UTF-8")))
        val html = fetch(url, mapOf("Referer" to spec.baseUrl))
        if (html.isBlank()) return emptyList()
        val cardSelector = spec.buscador.tarjeta.ifBlank { spec.inicio.tarjeta }
        return parseCatalog(spec, url, html, MediaType.MOVIE, cardSelector)
    }

    suspend fun loadDetails(spec: SpecModule, pageUrl: String): MediaItem {
        val html = fetch(pageUrl, mapOf("Referer" to spec.baseUrl))
        val fromHtml = parseDetails(spec, pageUrl, html)
        val episodes = when (spec.capitulos.tipoNormalizado) {
            "endpoint" -> loadEpisodesFromEndpoint(spec, pageUrl)
            else -> fromHtml.episodes
        }
        val servers = when (spec.servidores.tipoNormalizado) {
            "endpoint" -> loadServersFromEndpoint(spec, pageUrl)
            else -> fromHtml.servers
        }
        return fromHtml.copy(
            episodes = episodes.ifEmpty { fromHtml.episodes },
            servers = servers.ifEmpty { fromHtml.servers },
            totalEpisodes = maxOf(episodes.size, fromHtml.totalEpisodes ?: 0).takeIf { it > 0 }
        )
    }

    suspend fun loadServers(spec: SpecModule, pageUrl: String): List<VideoServer> {
        val html = fetch(pageUrl, mapOf("Referer" to spec.baseUrl))
        val raw = when (spec.servidores.tipoNormalizado) {
            "endpoint" -> loadServersFromEndpoint(spec, pageUrl)
            else -> parseServers(spec, pageUrl, html)
        }
        return resolveServers(spec, raw)
    }

    /** Aplica los resolvers de la planilla a cada servidor embed. */
    suspend fun resolveServers(spec: SpecModule, servers: List<VideoServer>): List<VideoServer> {
        if (servers.isEmpty() || spec.resolvers.isEmpty()) return servers
        val output = mutableListOf<VideoServer>()
        for (server in servers) {
            if (server.isDirectPlayable) {
                output += server
                continue
            }
            val resolver = spec.resolvers.firstOrNull { it.matches(server.url) }
            if (resolver == null) {
                output += server
                continue
            }
            val html = fetch(server.url, mapOf("Referer" to server.headers["Referer"].orEmpty()))
            val resolved = if (html.isBlank()) null else resolveEmbed(resolver, server.url, html)
            if (resolved == null) output += server else output += resolved
        }
        return output.distinctBy { it.url }
    }

    private suspend fun loadEpisodesFromEndpoint(spec: SpecModule, pageUrl: String): List<Episode> {
        val endpoint = spec.capitulos.endpoint
        if (endpoint.isBlank()) return emptyList()
        val url = spec.absolute(endpoint.replace("{url}", pageUrl).replace("{slug}", slugOf(pageUrl)))
        val body = fetch(url, mapOf("Referer" to pageUrl))
        if (body.isBlank()) return emptyList()
        val element = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val array = element as? JsonArray ?: (element as? JsonObject)?.get("episodes") as? JsonArray
            ?: return emptyList()
        return array.mapIndexedNotNull { index, item ->
            episodeFrom(item, index, slugOf(pageUrl), spec.capitulos.urlPatron, pageUrl)
        }.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
    }

    private suspend fun loadServersFromEndpoint(spec: SpecModule, pageUrl: String): List<VideoServer> {
        val endpoint = spec.servidores.endpoint
        if (endpoint.isBlank()) return emptyList()
        val url = spec.absolute(endpoint.replace("{url}", pageUrl).replace("{slug}", slugOf(pageUrl)))
        val body = fetch(url, mapOf("Referer" to pageUrl))
        if (body.isBlank()) return emptyList()
        val element = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val array = element as? JsonArray ?: (element as? JsonObject)?.get("servers") as? JsonArray
            ?: return emptyList()
        return array.mapIndexedNotNull { index, item -> serverFrom(item, index, pageUrl) }
            .distinctBy { it.url }
    }

    // ---------------------------------------------------------------- catálogo

    fun parseCatalog(
        spec: SpecModule,
        pageUrl: String,
        html: String,
        forcedType: MediaType,
        cardSelectorOverride: String = ""
    ): List<MediaItem> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, pageUrl)
        val cardSelector = cardSelectorOverride.ifBlank { spec.inicio.tarjeta }.ifBlank { "article" }
        val titleSelector = spec.inicio.titulo.ifBlank { "h3" }
        val posterSelector = spec.inicio.poster.ifBlank { "img" }

        val items = mutableListOf<MediaItem>()
        for (card in doc.select(cardSelector)) {
            val anchor = card.selectFirst("a[href]") ?: continue
            val href = StreamUrlUtils.resolveUrl(pageUrl, anchor.attr("href")) ?: continue

            val title = card.selectFirst(titleSelector)?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: anchor.attr("title").trim().takeIf { it.isNotBlank() }
                ?: anchor.text().trim().takeIf { it.isNotBlank() }
                ?: href.substringAfterLast('/').ifBlank { href }

            val poster = card.selectFirst(posterSelector)
                ?.let { imageUrl(it) }
                ?.let { StreamUrlUtils.resolveUrl(pageUrl, it) }

            items += MediaItem(
                id = href.hashCode().toString(),
                title = title,
                url = href,
                posterUrl = poster,
                type = refineType(forcedType, href),
                providerId = spec.nombre
            )
        }
        return items.distinctBy { it.url }.take(150)
    }

    // ---------------------------------------------------------------- ficha

    fun parseDetails(spec: SpecModule, pageUrl: String, html: String): MediaItem {
        val doc = Jsoup.parse(html, pageUrl)
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
        val title = ogTitle?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.title().ifBlank { pageUrl.substringAfterLast('/') }

        val poster = selectFirstNonBlank(doc, spec.ficha.portada)?.let { imageUrl(it) }
            ?.let { StreamUrlUtils.resolveUrl(pageUrl, it) }
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
                ?.let { StreamUrlUtils.resolveUrl(pageUrl, it) }

        val synopsis = selectFirstNonBlank(doc, spec.ficha.sinopsis)?.text()?.trim()
            ?.takeIf { it.length > 10 }

        val genres = if (spec.ficha.generos.isBlank()) {
            null
        } else {
            doc.select(spec.ficha.generos).map { it.text().trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
                .takeIf { it.isNotBlank() }
        }

        val episodes = parseEpisodes(spec, pageUrl, html)
        val servers = parseServers(spec, pageUrl, html)

        return MediaItem(
            id = pageUrl.hashCode().toString(),
            title = title,
            url = pageUrl,
            posterUrl = poster,
            description = synopsis,
            type = if (episodes.isNotEmpty()) MediaType.SERIES else MediaType.MOVIE,
            genre = genres,
            providerId = spec.nombre,
            totalEpisodes = episodes.size.takeIf { it > 0 },
            episodes = episodes,
            servers = servers
        )
    }

    // ---------------------------------------------------------------- capítulos

    fun parseEpisodes(spec: SpecModule, pageUrl: String, html: String): List<Episode> {
        if (html.isBlank()) return emptyList()
        return when (spec.capitulos.tipoNormalizado) {
            "javascript" -> {
                val array = extractJsArray(html, spec.capitulos.variable) ?: return emptyList()
                array.mapIndexedNotNull { index, item ->
                    episodeFrom(item, index, slugOf(pageUrl), spec.capitulos.urlPatron, pageUrl)
                }.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
            }
            "dom" -> {
                if (spec.capitulos.enlace.isBlank()) return emptyList()
                val doc = Jsoup.parse(html, pageUrl)
                if (spec.temporadas.activa) {
                    val collected = mutableListOf<Episode>()
                    doc.select(spec.temporadas.bloque).forEachIndexed { blockIndex, block ->
                        val season = seasonOf(block, blockIndex + 1)
                        block.select(spec.capitulos.enlace).forEachIndexed { index, element ->
                            val url = StreamUrlUtils.resolveUrl(pageUrl, element.attr("href"))
                                ?: return@forEachIndexed
                            collected += Episode(
                                id = url.hashCode().toString(),
                                title = element.text().trim().ifBlank { "Episodio ${index + 1}" },
                                seasonNumber = season,
                                episodeNumber = index + 1,
                                url = url
                            )
                        }
                    }
                    return collected.sortedWith(
                        compareBy({ it.seasonNumber }, { it.episodeNumber })
                    )
                }
                doc.select(spec.capitulos.enlace).mapIndexedNotNull { index, element ->
                    val href = element.attr("href")
                    val url = StreamUrlUtils.resolveUrl(pageUrl, href) ?: return@mapIndexedNotNull null
                    Episode(
                        id = url.hashCode().toString(),
                        title = element.text().trim().ifBlank { "Episodio ${index + 1}" },
                        seasonNumber = 1,
                        episodeNumber = index + 1,
                        url = url
                    )
                }
            }
            else -> emptyList()
        }
    }

    private fun seasonOf(block: Element, fallback: Int): Int {
        block.attr("data-season").toIntOrNull()?.let { return it }
        val heading = block
            .selectFirst("h1, h2, h3, h4, .title, .temporada, .season")
            ?.text()
            .orEmpty()
        val named = Regex("""(?:temporada|season)\s*(\d{1,2})""", RegexOption.IGNORE_CASE)
            .find(heading)
        if (named != null) {
            named.groupValues[1].toIntOrNull()?.let { return it }
        }
        val bare = Regex("""(\d{1,2})""").find(heading)
        return bare?.groupValues?.get(1)?.toIntOrNull() ?: fallback
    }

    private fun episodeFrom(
        element: JsonElement,
        index: Int,
        slug: String,
        urlTemplate: String,
        pageUrl: String
    ): Episode? {
        if (element is JsonPrimitive) {
            val raw = element.contentOrNull?.trim().orEmpty()
            if (raw.isBlank()) return null
            val url = StreamUrlUtils.resolveUrl(pageUrl, raw) ?: raw
            return Episode(
                id = url.hashCode().toString(),
                title = "Episodio ${index + 1}",
                seasonNumber = 1,
                episodeNumber = index + 1,
                url = url
            )
        }

        val obj = element as? JsonObject ?: return null
        val number = obj.intOf("number", "episode", "episodio", "ep", "n", "capitulo") ?: (index + 1)
        val season = obj.intOf("season", "temporada") ?: 1
        val episodeSlug = obj.stringOf("slug", "slugUrl") ?: slug

        val explicitUrl = obj.stringOf("url", "link", "enlace")
        val url = when {
            !explicitUrl.isNullOrBlank() -> StreamUrlUtils.resolveUrl(pageUrl, explicitUrl) ?: explicitUrl
            urlTemplate.isNotBlank() -> {
                val path = urlTemplate
                    .replace("{slug}", episodeSlug)
                    .replace("{n}", number.toString())
                    .replace("{episode}", number.toString())
                absoluteFrom(pageUrl, path)
            }
            else -> pageUrl
        }

        val title = obj.stringOf("title", "name", "titulo") ?: "Episodio $number"
        val thumb = obj.stringOf("thumbnail", "image", "poster", "img")
            ?.let { StreamUrlUtils.resolveUrl(pageUrl, it) }

        return Episode(
            id = url.hashCode().toString(),
            title = title,
            seasonNumber = season,
            episodeNumber = number,
            url = url,
            thumbnailUrl = thumb
        )
    }

    // ---------------------------------------------------------------- servidores

    fun parseServers(spec: SpecModule, pageUrl: String, html: String): List<VideoServer> {
        if (html.isBlank()) return emptyList()
        return when (spec.servidores.tipoNormalizado) {
            "javascript" -> {
                val array = extractJsArray(html, spec.servidores.variable) ?: return emptyList()
                array.mapIndexedNotNull { index, item -> serverFrom(item, index, pageUrl) }
                    .distinctBy { it.url }
            }
            "dom" -> {
                val doc = Jsoup.parse(html, pageUrl)
                val selector = spec.servidores.selector.ifBlank { "a[href], iframe[src]" }
                doc.select(selector).mapNotNull { element ->
                    val raw = element.attr("href").ifBlank { element.attr("src") }
                        .ifBlank { element.attr("data-src") }
                    if (raw.isBlank()) return@mapNotNull null
                    val url = StreamUrlUtils.resolveUrl(pageUrl, raw) ?: return@mapNotNull null
                    val type = StreamUrlUtils.detectStreamType(url)
                    VideoServer(
                        name = element.text().trim().ifBlank { StreamUrlUtils.hostLabel(url) },
                        url = url,
                        quality = StreamUrlUtils.detectQuality(url),
                        streamType = if (type == StreamType.UNKNOWN) StreamType.EMBED else type,
                        headers = mapOf("Referer" to pageUrl)
                    )
                }.distinctBy { it.url }
            }
            else -> emptyList()
        }
    }

    private fun serverFrom(element: JsonElement, index: Int, pageUrl: String): VideoServer? {
        if (element is JsonPrimitive) {
            val raw = element.contentOrNull?.trim().orEmpty()
            if (raw.isBlank()) return null
            return buildServer("Servidor ${index + 1}", raw, pageUrl)
        }
        val obj = element as? JsonObject ?: return null
        val raw = obj.stringOf("url", "file", "link", "embed", "src", "video") ?: return null
        val name = obj.stringOf("server", "name", "label", "title", "servidor") ?: "Servidor ${index + 1}"
        return buildServer(name, raw, pageUrl)
    }

    private fun buildServer(name: String, rawUrl: String, pageUrl: String): VideoServer? {
        val clean = rawUrl.replace("\\/", "/").trim()
        val url = StreamUrlUtils.resolveUrl(pageUrl, clean) ?: return null
        if (!url.startsWith("http")) return null
        val type = StreamUrlUtils.detectStreamType(url)
        return VideoServer(
            name = name,
            url = url,
            quality = StreamUrlUtils.detectQuality(url),
            streamType = if (type == StreamType.UNKNOWN) StreamType.EMBED else type,
            headers = mapOf("Referer" to pageUrl)
        )
    }

    /** Convierte la página de un servidor (embed) en el stream directo. */
    fun resolveEmbed(resolver: SpecResolver, embedUrl: String, html: String): VideoServer? {
        if (html.isBlank()) return null
        var candidate: String? = null

        if (resolver.selector.isNotBlank()) {
            val doc = Jsoup.parse(html, embedUrl)
            val attribute = resolver.atributo.ifBlank { "src" }
            for (element in doc.select(resolver.selector)) {
                val value = element.attr(attribute).trim()
                    .ifBlank { element.selectFirst("img, source")?.attr(attribute).orEmpty() }
                if (value.startsWith("http") || value.startsWith("//") || value.startsWith("/")) {
                    candidate = value
                    break
                }
            }
        }

        val selectorCandidate = candidate
        val patternCandidate = if (resolver.patron.isNotBlank()) {
            val regex = runCatching { Regex(resolver.patron) }.getOrNull()
            regex?.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        } else {
            null
        }

        // El patrón suele ser más específico que el selector genérico del <video>.
        candidate = when {
            !patternCandidate.isNullOrBlank() &&
                StreamUrlUtils.detectStreamType(patternCandidate) != StreamType.UNKNOWN ->
                patternCandidate
            !selectorCandidate.isNullOrBlank() -> selectorCandidate
            else -> patternCandidate
        }

        val raw = candidate?.replace("\\/", "/")?.trim().orEmpty()
        if (raw.isBlank()) return null

        val url = StreamUrlUtils.resolveUrl(embedUrl, raw) ?: return null
        if (!url.startsWith("http")) return null

        val type = StreamUrlUtils.detectStreamType(url)
        return VideoServer(
            name = resolver.nombre.ifBlank { "Resolver" },
            url = url,
            quality = StreamUrlUtils.detectQuality(url),
            // Muchos resolvers sirven MP4 sin extensión: MP4 es el mejor intento.
            streamType = if (type == StreamType.UNKNOWN) StreamType.MP4 else type,
            headers = mapOf("Referer" to embedUrl)
        )
    }

    // ---------------------------------------------------------------- utilidades

    private fun selectFirstNonBlank(doc: org.jsoup.nodes.Document, selectors: String): Element? {
        if (selectors.isBlank()) return null
        return runCatching {
            doc.select(selectors).firstOrNull { it.text().isNotBlank() || it.tagName() == "img" }
        }.getOrNull()
    }

    private fun imageUrl(element: Element): String? {
        val target = if (element.tagName() == "img") element else element.selectFirst("img") ?: element
        val attrs = listOf("data-src", "data-original", "data-lazy-src", "src", "data-url")
        for (attr in attrs) {
            val value = target.attr(attr).trim()
            if (value.isNotBlank() && !value.startsWith("data:")) return value
        }
        val srcset = target.attr("srcset").trim()
        if (srcset.isNotBlank()) return srcset.substringBefore(' ').trim()
        val style = target.attr("style")
        val match = Regex("""url\((['"]?)(.+?)\1\)""").find(style)
        return match?.groupValues?.getOrNull(2)?.trim()
    }

    private fun refineType(forced: MediaType, url: String): MediaType {
        if (forced == MediaType.SERIES) return MediaType.SERIES
        val lower = url.lowercase()
        return when {
            "/anime/" in lower || "/serie" in lower || "/tv/" in lower || "/capitulo" in lower ->
                MediaType.SERIES
            else -> forced
        }
    }

    /** Último segmento de la URL: /anime/one-piece -> one-piece */
    private fun slugOf(pageUrl: String): String {
        val path = runCatching { java.net.URI(pageUrl).path.orEmpty() }.getOrNull().orEmpty()
        return path.trimEnd('/').substringAfterLast('/').substringBefore('?')
    }

    private fun absoluteFrom(pageUrl: String, path: String): String {
        if (path.startsWith("http")) return path
        val host = runCatching {
            val uri = java.net.URI(pageUrl)
            "${uri.scheme}://${uri.host}"
        }.getOrNull().orEmpty()
        return if (path.startsWith("/")) "$host$path" else "$host/$path"
    }

    /**
     * Extrae el array JS que sigue a un marcador (p. ej. "var episodes =").
     * Tolera literales JS: comillas simples, comas finales y claves sin comillas.
     */
    fun extractJsArray(html: String, marker: String): List<JsonElement>? {
        if (marker.isBlank()) return null
        val markerIndex = html.indexOf(marker)
        if (markerIndex < 0) return null

        val start = html.indexOf('[', markerIndex)
        if (start < 0) return null

        var depth = 0
        var inSingle = false
        var inDouble = false
        var escaped = false
        var end = -1
        for (i in start until html.length) {
            val ch = html[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\') {
                escaped = true
                continue
            }
            if (inSingle) {
                if (ch == '\'') inSingle = false
                continue
            }
            if (inDouble) {
                if (ch == '"') inDouble = false
                continue
            }
            when (ch) {
                '\'' -> inSingle = true
                '"' -> inDouble = true
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) {
                        end = i
                        break
                    }
                }
            }
        }
        if (end <= start) return null

        val literal = normalizeJsLiteral(html.substring(start, end + 1))
        val element = runCatching { json.parseToJsonElement(literal) }.getOrNull()
        return (element as? JsonArray)?.toList()
    }

    /** Convierte un literal JS en JSON válido (comillas simples -> dobles, comas finales). */
    internal fun normalizeJsLiteral(literal: String): String {
        val out = StringBuilder(literal.length + 16)
        var inSingle = false
        var inDouble = false
        var escaped = false

        for (ch in literal) {
            if (escaped) {
                out.append(ch)
                escaped = false
                continue
            }
            when {
                ch == '\\' -> {
                    out.append(ch)
                    escaped = true
                }
                inSingle -> {
                    when (ch) {
                        '\'' -> {
                            out.append('"')
                            inSingle = false
                        }
                        '"' -> out.append("\\\"")
                        else -> out.append(ch)
                    }
                }
                inDouble -> {
                    if (ch == '"') inDouble = false
                    out.append(ch)
                }
                ch == '\'' -> {
                    out.append('"')
                    inSingle = true
                }
                ch == '"' -> {
                    out.append(ch)
                    inDouble = true
                }
                else -> out.append(ch)
            }
        }

        return out.toString()
            .replace(Regex(""",\s*]"""), "]")
            .replace(Regex(""",\s*}"""), "}")
    }

    private fun JsonObject.stringOf(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key] ?: continue
            val text = (value as? JsonPrimitive)?.contentOrNull?.trim()
            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    private fun JsonObject.intOf(vararg keys: String): Int? {
        for (key in keys) {
            val value = this[key] ?: continue
            if (value !is JsonPrimitive) continue
            val text = value.contentOrNull?.trim() ?: continue
            text.toIntOrNull()?.let { return it }
        }
        return null
    }
}
