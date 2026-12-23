package com.streamer.extractor

import com.streamer.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Extractor automático: con solo la URL base de la página descubre el inicio,
 * las secciones de películas y series, el buscador, la sinopsis, las
 * temporadas, los episodios y los servidores de video.
 *
 * Solo lee HTML público de fuentes que tengas permiso de usar. No inicia
 * sesión, no salta DRM ni protecciones.
 */
class GenericHtmlExtractor(
    private val script: ModuleScript? = null,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) : SourceExtractor {
    override val id = "generic-html"
    override val name = "Fuente automática por URL"

    private val ua = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

    private suspend fun fetch(url: String): Document = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.7")
            .build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code} al leer $url" }
            val finalUrl = response.request.url.toString()
            Jsoup.parse(response.body?.string().orEmpty(), finalUrl)
        }
    }

    private suspend fun fetchOrNull(url: String): Document? =
        runCatching { fetch(url) }.getOrNull()

    private val junkHref = Regex(
        "(?i)(^#|javascript:|mailto:|/category/|/categoria/|/genre/|/genero/|/tag/|/etiqueta/" +
            "|/page/|/author/|/login|/register|/wp-admin|/wp-login|/feed|/comment|facebook\\.com" +
            "|twitter\\.com|x\\.com|instagram\\.com|youtube\\.com|t\\.me|whatsapp)"
    )

    private fun typeFromUrl(url: String): MediaType? {
        val u = url.lowercase()
        return when {
            Regex("/(series|serie|tvshows|tv-shows|tv|shows|animes|anime)/").containsMatchIn(u) -> MediaType.SERIES
            Regex("/(peliculas|pelicula|movies|movie|cine|films|film)/").containsMatchIn(u) -> MediaType.MOVIE
            else -> null
        }
    }

    private fun cleanTitle(raw: String): String = raw
        .replace(Regex("(?i)\\b(ver|online|gratis|hd|full\\s*hd|latino|castellano|subtitulado|pel[ií]cula|serie)\\b"), " ")
        .replace(Regex("\\s+"), " ").trim().trim('-', '|', '·', ':')

    private fun posterOf(el: Element): String? {
        val img = el.selectFirst("img") ?: return null
        val candidates = listOf("data-src", "data-lazy-src", "data-original", "src")
            .map { img.absUrl(it) }.filter { it.isNotBlank() && !it.contains("data:image") }
        val srcset = img.attr("abs:data-srcset").ifBlank { img.attr("abs:srcset") }
            .split(",").map { it.trim().substringBefore(" ") }.filter { it.isNotBlank() }
        return (candidates + srcset).firstOrNull { !it.contains("blank") && !it.contains("placeholder") }
    }

    private fun itemFrom(link: Element, fallbackType: MediaType): MediaItem? {
        val href = link.absUrl("href")
        if (href.isBlank() || junkHref.containsMatchIn(href)) return null
        val card = link.closest("article, .item, .TPost, .poster, .card, li, .result-item") ?: link
        val poster = script?.posterSelector?.takeIf { it.isNotBlank() }
            ?.let { sel -> runCatching { card.selectFirst(sel) }.getOrNull() }
            ?.let { img -> listOf("data-src", "data-lazy-src", "src")
                .map { img.absUrl(it) }.firstOrNull { it.isNotBlank() } }
            ?: posterOf(card) ?: posterOf(link)
        val rawTitle = listOf(
            script?.titleSelector?.takeIf { it.isNotBlank() }
                ?.let { sel -> runCatching { card.selectFirst(sel)?.text() }.getOrNull() },
            card.selectFirst("h2, h3, .title, .name, .entry-title")?.text(),
            link.attr("title"),
            card.selectFirst("img")?.attr("alt"),
            link.text()
        ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
        val title = cleanTitle(rawTitle)
        if (title.length < 2) return null
        if (poster == null && card.selectFirst("h2, h3, .title") == null) return null
        val cardText = card.text()
        val year = Regex("\\b(19\\d{2}|20\\d{2})\\b").find(cardText)?.value?.toIntOrNull()
        val rating = Regex("(\\d[.,]\\d)\\s*(/\\s*10)?").find(
            card.selectFirst(".rating, .nota, .imdb, .vote")?.text().orEmpty()
        )?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()
            ?.let { if (it > 5) it / 2 else it }
        val genre = card.selectFirst(".genre, .genero, .genres a")?.text()?.trim()
            ?.substringBefore(",")?.takeIf { it.isNotBlank() }
        return MediaItem(
            id = href, title = title,
            type = typeFromUrl(href) ?: fallbackType,
            detailUrl = href, posterUrl = poster,
            year = year, rating = rating,
            genres = listOfNotNull(genre)
        )
    }

    private fun items(
        doc: Document,
        fallbackType: MediaType,
        selectorOverride: String = ""
    ): List<MediaItem> {
        fun scriptItems(selector: String): List<MediaItem>? =
            selector.takeIf { it.isNotBlank() }?.let { sel ->
                runCatching {
                    doc.select(sel).mapNotNull { el ->
                        val link = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: el
                        itemFrom(link, fallbackType)
                    }.distinctBy { it.detailUrl }.take(80)
                }.getOrNull()
            }
        val scriptItems = scriptItems(selectorOverride)
            ?: scriptItems(script?.itemSelector.orEmpty())
        if (!scriptItems.isNullOrEmpty()) return scriptItems
        val links = doc.select(
            "article a[href], .item a[href], .TPost a[href], .poster a[href], " +
                ".result-item a[href], .movies-list a[href], .list a[href], a[href]:has(img)"
        )
        return links.mapNotNull { itemFrom(it, fallbackType) }
            .distinctBy { it.detailUrl }
            .filter { it.posterUrl != null || it.title.length > 3 }
            .take(80)
    }

    private fun discoverSectionUrl(doc: Document, base: String, keywords: List<String>): String? {
        val host = runCatching { URI(base).host }.getOrNull()
        return doc.select("a[href]").firstNotNullOfOrNull { a ->
            val href = a.absUrl("href")
            if (href.isBlank() || junkHref.containsMatchIn(href)) return@firstNotNullOfOrNull null
            if (host != null && runCatching { URI(href).host }.getOrNull() != host) return@firstNotNullOfOrNull null
            val path = runCatching { URI(href).path.lowercase() }.getOrDefault("")
            val text = a.text().trim().lowercase()
            val hit = keywords.any { k -> path.trim('/').split("/").any { it == k } || text == k }
            if (hit) href else null
        }
    }

    private fun baseOf(config: SourceConfig): String =
        UrlResolver.normalizeBase(config.baseUrl.ifBlank { script?.baseUrl.orEmpty() })

    override suspend fun home(config: SourceConfig): List<CatalogSection> {
        val base = baseOf(config)
        val homeDoc = fetch(base)
        val moviesUrl = script?.moviesPath?.takeIf { it.isNotBlank() }
            ?.let { UrlResolver.join(base, it) }
            ?: discoverSectionUrl(homeDoc, base,
                listOf("peliculas", "pelicula", "movies", "movie", "cine", "films"))
            ?: UrlResolver.join(base, "/peliculas")
        val seriesUrl = script?.seriesPath?.takeIf { it.isNotBlank() }
            ?.let { UrlResolver.join(base, it) }
            ?: discoverSectionUrl(homeDoc, base,
                listOf("series", "serie", "tvshows", "tv-shows", "shows", "animes"))
            ?: UrlResolver.join(base, "/series")

        val movies = fetchOrNull(moviesUrl)?.let { items(it, MediaType.MOVIE) }
            ?.filter { it.type == MediaType.MOVIE }.orEmpty()
        val series = fetchOrNull(seriesUrl)?.let { items(it, MediaType.SERIES) }
            ?.filter { it.type == MediaType.SERIES }.orEmpty()

        val homeItems = items(homeDoc, MediaType.MOVIE)
        val finalMovies = (movies + homeItems.filter { it.type == MediaType.MOVIE })
            .distinctBy { it.detailUrl }.take(80)
        val finalSeries = (series + homeItems.filter { it.type == MediaType.SERIES })
            .distinctBy { it.detailUrl }.take(80)

        val sections = mutableListOf<CatalogSection>()
        if (finalMovies.isNotEmpty()) sections += CatalogSection("Películas", finalMovies)
        if (finalSeries.isNotEmpty()) sections += CatalogSection("Series", finalSeries)
        if (sections.isEmpty() && homeItems.isNotEmpty()) {
            sections += CatalogSection("Inicio", homeItems)
        }
        check(sections.isNotEmpty()) {
            "La página respondió, pero no encontré películas ni series en su HTML. " +
                "Verifica que la URL sea la principal del sitio."
        }
        return sections
    }

    override suspend fun search(config: SourceConfig, query: String): List<MediaItem> {
        val base = baseOf(config)
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        if (q.isBlank()) return emptyList()
        val scriptSearch = script?.searchPath?.takeIf { it.isNotBlank() }
            ?.let { listOf(UrlResolver.join(base, it.replace("{q}", q))) }.orEmpty()
        val candidates = scriptSearch + listOf(
            "$base/?s=$q", "$base/search/$q", "$base/buscar/$q",
            "$base/?q=$q", "$base/search?q=$q", "$base/buscar?q=$q"
        )
        for (url in candidates) {
            val doc = fetchOrNull(url) ?: continue
            val found = items(doc, MediaType.MOVIE, script?.searchItemSelector.orEmpty())
                .filter { !it.detailUrl.contains("?s=") && !it.detailUrl.contains("/search") }
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    private val episodeHref = Regex(
        "(?i)(episodio|episode|capitulo|cap[ií]tulo|/ep[-_/]|[-_/]ep[-_/]?\\d|s\\d{1,2}e\\d{1,2}|\\d{1,2}x\\d{1,2})"
    )

    private fun seasonEpisodeNumbers(text: String): Pair<Int, Int>? {
        val t = text.lowercase()
        Regex("s(\\d{1,2})\\s*e(\\d{1,3})").find(t)?.let {
            return it.groupValues[1].toInt() to it.groupValues[2].toInt()
        }
        Regex("(\\d{1,2})x(\\d{1,3})").find(t)?.let {
            return it.groupValues[1].toInt() to it.groupValues[2].toInt()
        }
        Regex("temporada[-_/ ]?(\\d{1,2}).{0,40}?(?:episodio|capitulo|cap[ií]tulo|ep)[-_ ]?(\\d{1,3})")
            .find(t)?.let { return it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        Regex("(?:episodio|capitulo|cap[ií]tulo|ep)[-_ ]?(\\d{1,3})").find(t)?.let {
            val season = Regex("temporada[-_/ ]?(\\d{1,2})").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            return season to it.groupValues[1].toInt()
        }
        return null
    }

    private suspend fun parseSeasons(doc: Document): List<Season> {
        when (script?.episodeType) {
            "javascript" -> {
                val json = jsVariableJson(doc, script.episodeVariable)
                val seasons = json?.let {
                    seasonsFromJson(it, doc.baseUri(), script.episodeUrlPattern)
                }.orEmpty()
                if (seasons.isNotEmpty()) return seasons
            }
            "api" -> {
                if (script.episodeEndpoint.isNotBlank()) {
                    val json = fetchText(
                        apiUrl(script.episodeEndpoint, doc.baseUri()), doc.baseUri()
                    )
                    val seasons = json?.let {
                        seasonsFromJson(it, doc.baseUri(), script.episodeUrlPattern)
                    }.orEmpty()
                    if (seasons.isNotEmpty()) return seasons
                }
            }
            // "" o "dom": selectores CSS, como siempre
        }
        val blocks = script?.seasonSelector?.takeIf { it.isNotBlank() }
            ?.let { sel -> runCatching { doc.select(sel) }.getOrNull() }
            ?.takeIf { it.isNotEmpty() }
            ?: doc.select("#seasons .se-c, .seasons .se-c, .temporada, .season, .season-item")
        val fromBlocks = blocks.mapIndexedNotNull { index, block ->
            val headText = block.selectFirst(".se-t, .title, h3, h4, .season-title")?.text().orEmpty()
            val seasonNumber = Regex("(\\d{1,2})").find(headText)?.value?.toIntOrNull() ?: (index + 1)
            val episodeLinks = script?.episodeSelector?.takeIf { it.isNotBlank() }
                ?.let { sel -> runCatching { block.select(sel) }.getOrNull() }
                ?.takeIf { it.isNotEmpty() }
                ?.map { el -> if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: el }
                ?: block.select("a[href]")
            val episodes = episodeLinks.mapNotNull { a ->
                val href = a.absUrl("href")
                if (href.isBlank() || junkHref.containsMatchIn(href)) return@mapNotNull null
                val numbers = seasonEpisodeNumbers("$href ${a.text()}")
                val epNumber = numbers?.second
                    ?: Regex("(\\d{1,3})").find(a.selectFirst(".numerando, .num, .episode-number")?.text().orEmpty())
                        ?.value?.toIntOrNull()
                    ?: return@mapNotNull null
                val epTitle = a.selectFirst(".episodiotitle, .title, .name")?.text()?.trim()
                    ?.ifBlank { null } ?: a.text().trim().ifBlank { "Episodio $epNumber" }
                Episode(id = href, number = epNumber, title = epTitle, detailUrl = href,
                    thumbnailUrl = posterOf(a) ?: a.parent()?.let { posterOf(it) })
            }.distinctBy { it.detailUrl }.sortedBy { it.number }
            if (episodes.isEmpty()) null
            else Season(number = seasonNumber, title = "Temporada $seasonNumber", episodes = episodes)
        }
        if (fromBlocks.isNotEmpty()) return fromBlocks.sortedBy { it.number }

        val episodeLinks = doc.select("a[href]").mapNotNull { a ->
            val href = a.absUrl("href")
            if (href.isBlank() || junkHref.containsMatchIn(href)) return@mapNotNull null
            if (!episodeHref.containsMatchIn(href) && !episodeHref.containsMatchIn(a.text())) {
                return@mapNotNull null
            }
            val numbers = seasonEpisodeNumbers("$href ${a.text()}") ?: return@mapNotNull null
            Triple(numbers.first, numbers.second, a)
        }.distinctBy { it.third.absUrl("href") }

        return episodeLinks.groupBy { it.first }.toSortedMap().map { (seasonNumber, list) ->
            Season(
                number = seasonNumber, title = "Temporada $seasonNumber",
                episodes = list.sortedBy { it.second }.map { (_, epNumber, a) ->
                    val href = a.absUrl("href")
                    Episode(
                        id = href, number = epNumber,
                        title = a.text().trim().ifBlank { "Episodio $epNumber" },
                        detailUrl = href,
                        thumbnailUrl = posterOf(a) ?: a.parent()?.let { posterOf(it) }
                    )
                }
            )
        }
    }

    override suspend fun detail(config: SourceConfig, item: MediaItem): MediaDetail {
        val doc = fetch(item.detailUrl)
        val synopsis = listOf(
            script?.synopsisSelector?.takeIf { it.isNotBlank() }
                ?.let { sel -> runCatching { doc.selectFirst(sel)?.text() }.getOrNull() },
            doc.selectFirst(".Description p, .description p, .sinopsis p, .synopsis p, .overview p, .resumen p")?.text(),
            doc.selectFirst("meta[property=og:description]")?.attr("content"),
            doc.selectFirst("meta[name=description]")?.attr("content"),
            doc.select(".wp-content p, .entry-content p, .content p")
                .map { it.text().trim() }.filter { it.length > 80 }.maxByOrNull { it.length }
        ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

        val poster = script?.backdropSelector?.takeIf { it.isNotBlank() }
            ?.let { sel -> runCatching { doc.selectFirst(sel) }.getOrNull() }
            ?.let { img -> listOf("data-src", "data-lazy-src", "src")
                .map { img.absUrl(it) }.firstOrNull { it.isNotBlank() } }
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
                ?.takeIf { it.isNotBlank() }
            ?: item.posterUrl
        val scriptGenres = script?.genreSelector?.takeIf { it.isNotBlank() }
            ?.let { sel -> runCatching { doc.select(sel) }.getOrNull() }
            ?.map { it.text().trim() }?.filter { it.isNotBlank() }
            ?.distinct()?.take(4).orEmpty()
        val genres = scriptGenres.ifEmpty {
            doc.select("a[href*=/genero/], a[href*=/genre/], .genres a, .generos a")
                .map { it.text().trim() }.filter { it.isNotBlank() }.distinct().take(4)
        }
        val year = item.year ?: Regex("\\b(19\\d{2}|20\\d{2})\\b")
            .find(doc.selectFirst(".date, .year, .extra, .info")?.text().orEmpty())
            ?.value?.toIntOrNull()
        val rating = item.rating ?: Regex("(\\d[.,]\\d)")
            .find(doc.selectFirst(".rating, .imdb, .nota, .vote")?.text().orEmpty())
            ?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()
            ?.let { if (it > 5) it / 2 else it }

        val seasons = parseSeasons(doc)
        val enriched = item.copy(
            synopsis = synopsis.ifBlank { item.synopsis },
            posterUrl = poster,
            genres = genres.ifEmpty { item.genres },
            year = year, rating = rating,
            type = if (seasons.isNotEmpty()) MediaType.SERIES else item.type
        )
        return MediaDetail(
            item = enriched,
            seasons = seasons,
            servers = if (seasons.isEmpty()) resolveServers(extractServersByType(doc, doc.baseUri())) else emptyList()
        )
    }

    private val adHosts = Regex(
        "(?i)(googlesyndication|doubleclick|google-analytics|googletagmanager|facebook|twitter" +
            "|instagram|youtube\\.com/embed|disqus|addthis|sharethis|histats|popads|propeller)"
    )

    private fun serverName(url: String, label: String, index: Int): String {
        val cleanLabel = label.trim().replace(Regex("\\s+"), " ")
        if (cleanLabel.length in 2..40 &&
            !cleanLabel.contains("http", ignoreCase = true) &&
            !cleanLabel.equals("ver", ignoreCase = true)
        ) return cleanLabel
        val host = runCatching { URI(url).host }.getOrNull()
            ?.removePrefix("www.")?.substringBefore(".")
            ?.replaceFirstChar { it.uppercase() }
        return host?.takeIf { it.isNotBlank() } ?: "Servidor ${index + 1}"
    }

    /**
     * Lee una variable JS del <script> de la página, p. ej. "var videos =".
     * Extrae el contenido entre "=" y ";" (respetando llaves/corchetes y
     * strings) y lo devuelve como texto JSON.
     */
    private fun jsVariableJson(doc: Document, variable: String): String? {
        if (variable.isBlank()) return null
        val scripts = doc.select("script").joinToString("\n") { it.data().ifBlank { it.html() } }
        val start = scripts.indexOf(variable)
        if (start < 0) return null
        val equals = if (variable.contains('=')) start + variable.indexOf('=')
            else scripts.indexOf('=', start + variable.length)
        if (equals < 0) return null
        var i = equals + 1
        while (i < scripts.length && scripts[i].isWhitespace()) i++
        if (i >= scripts.length) return null
        val open = scripts[i]
        if (open != '[' && open != '{') {
            val end = scripts.indexOf(';', i)
            return if (end > i) scripts.substring(i, end).trim() else null
        }
        var depth = 0
        var inString = false
        var quote = '"'
        var escaped = false
        var j = i
        while (j < scripts.length) {
            val c = scripts[j]
            when {
                escaped -> escaped = false
                c == '\\' && inString -> escaped = true
                inString && c == quote -> inString = false
                !inString && (c == '"' || c == '\'') -> { inString = true; quote = c }
                !inString && (c == '[' || c == '{') -> depth++
                !inString && (c == ']' || c == '}') -> {
                    depth--
                    if (depth == 0) return scripts.substring(i, j + 1)
                }
            }
            j++
        }
        return null
    }

    private fun jsonArray(json: String, vararg wrapperKeys: String): org.json.JSONArray? {
        val text = json.trim()
        val array: org.json.JSONArray? = when {
            text.startsWith("[") -> runCatching { org.json.JSONArray(text) }.getOrNull()
            text.startsWith("{") -> {
                val obj = runCatching { org.json.JSONObject(text) }.getOrNull()
                wrapperKeys.firstNotNullOfOrNull { key -> obj?.optJSONArray(key) }
                    ?: obj?.let { single ->
                        // Mapa nombre -> URL u objeto suelto
                        val keys = single.keys()
                        val items = org.json.JSONArray()
                        var isMap = true
                        while (keys.hasNext()) {
                            val key = keys.next()
                            when (val value = single.opt(key)) {
                                is String -> items.put(
                                    org.json.JSONObject().put("nombre", key).put("url", value)
                                )
                                is org.json.JSONObject -> items.put(value.put("nombre", key))
                                else -> isMap = false
                            }
                        }
                        if (isMap && items.length() > 0) items
                        else org.json.JSONArray().put(single)
                    }
            }
            else -> null
        }
        return array
    }

    private fun org.json.JSONObject.firstString(vararg keys: String): String =
        keys.map { optString(it, "").trim() }.firstOrNull { it.isNotBlank() }.orEmpty()

    private fun absoluteUrl(raw: String, base: String): String {
        var url = raw.trim().replace("\\/", "/")
        if (url.startsWith("//")) url = "https:$url"
        if (url.isNotBlank() && !url.startsWith("http://") && !url.startsWith("https://")) {
            url = runCatching { URI(base).resolve(url).toString() }.getOrDefault(url)
        }
        return url
    }

    /** Convierte el JSON de servidores (variable JS o API) en VideoServer. */
    private fun serversFromJson(json: String, referer: String): List<VideoServer> {
        val array = jsonArray(json, "videos", "servidores", "servers", "data", "results")
            ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val (label, rawUrl, quality) = when (val item = array.opt(index)) {
                is org.json.JSONArray -> Triple(
                    item.optString(0, ""),
                    item.optString(1, ""),
                    item.optString(2, "")
                )
                is org.json.JSONObject -> Triple(
                    item.firstString("nombre", "name", "servidor", "server", "titulo", "title"),
                    item.firstString("url", "link", "embed", "src", "href", "video", "file"),
                    item.firstString("calidad", "quality")
                )
                is String -> Triple("", item, "")
                else -> return@mapNotNull null
            }
            val url = absoluteUrl(rawUrl, referer)
            if (url.isBlank() || adHosts.containsMatchIn(url)) return@mapNotNull null
            VideoServer(
                name = serverName(url, label, index),
                url = url,
                quality = quality.ifBlank {
                    when {
                        url.contains(".m3u8", true) -> "HLS"
                        url.contains(".mp4", true) -> "MP4"
                        else -> "Embed"
                    }
                },
                headers = mapOf("Referer" to referer)
            )
        }.distinctBy { it.url }
    }

    /**
     * Convierte el JSON de capítulos (variable JS o API) en temporadas.
     * Formas: números (URL con urlPatron {slug}/{n}/{base}), strings (URL
     * directa) u objetos (url/link/href, title/name/episode, temporada).
     */
    private fun seasonsFromJson(
        json: String,
        pageUrl: String,
        urlPattern: String = ""
    ): List<Season> {
        val array = jsonArray(json, "capitulos", "episodios", "episodes", "data", "results")
            ?: return emptyList()
        val slug = pageUrl.trimEnd('/').substringBefore('?').substringAfterLast('/')
        val base = pageUrl.trimEnd('/').substringBeforeLast('/', pageUrl)
        val episodes = (0 until array.length()).mapNotNull { index ->
            when (val item = array.opt(index)) {
                is Number -> {
                    val n = item.toInt()
                    val link = if (urlPattern.isNotBlank()) {
                        absoluteUrl(
                            urlPattern.replace("{slug}", slug)
                                .replace("{n}", n.toString())
                                .replace("{base}", base),
                            pageUrl
                        )
                    } else "$pageUrl-$n"
                    1 to Episode(
                        id = link, number = n,
                        title = "Episodio $n", detailUrl = link
                    )
                }
                is String -> {
                    val link = absoluteUrl(item, pageUrl)
                    if (link.isBlank()) return@mapNotNull null
                    1 to Episode(
                        id = link, number = index + 1,
                        title = "Episodio ${index + 1}", detailUrl = link
                    )
                }
                is org.json.JSONObject -> {
                    val url = absoluteUrl(
                        item.firstString("url", "link", "href", "slug"),
                        pageUrl
                    )
                    if (url.isBlank()) return@mapNotNull null
                    val number = item.optInt("numero", 0).takeIf { it > 0 }
                        ?: item.optInt("number", 0).takeIf { it > 0 }
                        ?: item.optInt("episodio", 0).takeIf { it > 0 }
                        ?: Regex("(\\d{1,3})").find(url)?.value?.toIntOrNull()
                        ?: (index + 1)
                    val season = item.optInt("temporada", 0).takeIf { it > 0 }
                        ?: item.optInt("season", 0).takeIf { it > 0 } ?: 1
                    season to Episode(
                        id = url,
                        number = number,
                        title = item.firstString(
                            "titulo", "title", "nombre", "name", "episode"
                        ).ifBlank { "Episodio $number" },
                        synopsis = item.firstString("sinopsis", "synopsis", "descripcion"),
                        detailUrl = url,
                        thumbnailUrl = absoluteUrl(
                            item.firstString(
                                "imagen", "poster", "thumbnail", "caratula", "image"
                            ),
                            pageUrl
                        ).ifBlank { null }
                    )
                }
                else -> null
            }
        }
        return episodes.groupBy { it.first }.toSortedMap().map { (season, list) ->
            Season(
                number = season,
                title = "Temporada $season",
                episodes = list.map { it.second }.distinctBy { it.detailUrl }
                    .sortedBy { it.number }
            )
        }
    }

    /** Endpoint de API con placeholders {slug} y {url} reemplazados. */
    private fun apiUrl(endpoint: String, pageUrl: String): String {
        val slug = pageUrl.trimEnd('/').substringBefore('?').substringAfterLast('/')
        return absoluteUrl(
            endpoint.replace("{slug}", URLEncoder.encode(slug, "UTF-8"))
                .replace("{url}", URLEncoder.encode(pageUrl, "UTF-8")),
            script?.baseUrl?.ifBlank { pageUrl } ?: pageUrl
        )
    }

    private suspend fun fetchText(url: String, referer: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(url)
                    .header("User-Agent", ua)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Referer", referer)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) response.body?.string() else null
                }
            }.getOrNull()
        }

    /**
     * Servidores según el tipo del script:
     * - "javascript": variable JS de la página (servidores.variable)
     * - "api": GET a servidores.endpoint reemplazando {slug}
     * - otro/vacío: extracción del DOM de siempre
     * Si el modo elegido no da resultados, cae a la extracción del DOM.
     */
    private suspend fun extractServersByType(doc: Document, pageUrl: String): List<VideoServer> {
        val current = script
        if (current != null) {
            when (current.serverType) {
                "javascript" -> {
                    val json = jsVariableJson(doc, current.serverVariable)
                    val servers = json?.let { serversFromJson(it, pageUrl) }.orEmpty()
                    if (servers.isNotEmpty()) return servers
                }
                "api" -> {
                    if (current.serverEndpoint.isNotBlank()) {
                        val endpoint = apiUrl(current.serverEndpoint, pageUrl)
                        val json = fetchText(endpoint, pageUrl)
                        val servers = json?.let { serversFromJson(it, pageUrl) }.orEmpty()
                        if (servers.isNotEmpty()) return servers
                    }
                }
            }
        }
        return extractServers(doc)
    }

    private fun extractServers(doc: Document): List<VideoServer> {
        val found = linkedMapOf<String, String>()

        fun add(rawUrl: String, label: String) {
            var url = rawUrl.trim().trim('"', '\'')
            if (url.startsWith("//")) url = "https:$url"
            if (url.isBlank() || adHosts.containsMatchIn(url)) return
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                url = runCatching { URI(doc.baseUri()).resolve(url).toString() }.getOrDefault(url)
            }
            if (url.contains("about:blank") || url.endsWith(".jpg") || url.endsWith(".png") ||
                url.endsWith(".css") || url.endsWith(".js")
            ) return
            if (url !in found) found[url] = label
        }

        script?.serverSelector?.takeIf { it.isNotBlank() }?.let { sel ->
            runCatching { doc.select(sel) }.getOrNull()?.forEach { el ->
                val url = listOf("href", "src", "data-src", "data-link", "data-url", "data-embed")
                    .map { el.absUrl(it).ifBlank { el.attr(it) } }
                    .firstOrNull { it.isNotBlank() }.orEmpty()
                val iframeSrc = Regex("src\\s*=\\s*[\"'\"]([^\"'\"]+)[\"'\"]")
                    .find(url)?.groupValues?.get(1)
                add(iframeSrc ?: url, el.text().trim())
            }
        }
        doc.select("iframe[src], iframe[data-src], embed[src], video[src], video source[src]")
            .forEach { el ->
                val url = el.absUrl("src").ifBlank { el.absUrl("data-src") }
                val label = el.closest("li, .option, .server, div")
                    ?.selectFirst(".server-name, .name, span")?.text().orEmpty()
                add(url, label)
            }

        doc.select("[data-option], [data-link], [data-url], [data-embed], [data-video], [data-src]")
            .forEach { el ->
                val label = el.text().trim()
                for (attr in listOf("data-option", "data-link", "data-url", "data-embed", "data-video", "data-src")) {
                    val value = el.attr(attr)
                    if (value.isBlank()) continue
                    val iframeSrc = Regex("src\\s*=\\s*[\"']([^\"']+)[\"']").find(value)?.groupValues?.get(1)
                    add(iframeSrc ?: value, label)
                }
            }

        doc.select("a[href$=.m3u8], a[href$=.mp4], a[href*=.m3u8?], a[href*=.mp4?]")
            .forEach { add(it.absUrl("href"), it.text()) }

        val html = doc.html()
        Regex("https?://[^\"'\\s<>]+\\.(?:m3u8|mp4)(?:\\?[^\"'\\s<>]*)?")
            .findAll(html).forEach { add(it.value.replace("\\/", "/"), "") }

        return found.entries.mapIndexed { index, (url, label) ->
            VideoServer(
                name = serverName(url, label, index),
                url = url,
                quality = when {
                    url.contains(".m3u8", true) -> "HLS"
                    url.contains(".mp4", true) -> "MP4"
                    else -> "Embed"
                },
                headers = mapOf("Referer" to doc.baseUri())
            )
        }
    }

    /**
     * Aplica los resolvers del módulo: si la URL de un servidor coincide
     * con un resolver, abre esa página y extrae el video directo con su
     * selector CSS o su patrón. Si no se encuentra, deja el servidor tal
     * cual (se reproduce como embed en la WebView interna).
     */
    private suspend fun resolveServers(servers: List<VideoServer>): List<VideoServer> {
        val resolvers = script?.resolvers.orEmpty()
        if (resolvers.isEmpty()) return servers
        return servers.map { server ->
            val direct = server.url.contains(".m3u8", true) || server.url.contains(".mp4", true)
            val resolver = if (direct) null else resolvers.firstOrNull {
                server.url.contains(it.match, ignoreCase = true)
            }
            if (resolver == null) return@map server
            val doc = fetchOrNull(server.url) ?: return@map server
            val fromPattern = resolver.pattern.takeIf { it.isNotBlank() }?.let { pattern ->
                runCatching { Regex(pattern).find(doc.html())?.groupValues?.getOrNull(1) }
                    .getOrNull()
            }
            val fromSelector = resolver.selector.takeIf { it.isNotBlank() }?.let { sel ->
                runCatching { doc.selectFirst(sel) }.getOrNull()?.let { el ->
                    val attrs = listOf(resolver.attribute, "src", "href", "data-src", "data-url")
                        .filter { it.isNotBlank() }
                    attrs.map { el.absUrl(it).ifBlank { el.attr(it) } }
                        .firstOrNull { it.isNotBlank() }
                }
            }
            var url = (fromPattern ?: fromSelector)?.trim()?.replace("\\/", "/").orEmpty()
            if (url.startsWith("//")) url = "https:$url"
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@map server
            server.copy(
                name = resolver.name.ifBlank { server.name },
                url = url,
                quality = when {
                    url.contains(".m3u8", true) -> "HLS"
                    url.contains(".mp4", true) -> "MP4"
                    else -> server.quality
                },
                headers = mapOf("Referer" to server.url)
            )
        }.distinctBy { it.url }
    }

    override suspend fun servers(config: SourceConfig, pageUrl: String): List<VideoServer> {
        val doc = fetch(pageUrl)
        return resolveServers(extractServersByType(doc, pageUrl))
    }
}
