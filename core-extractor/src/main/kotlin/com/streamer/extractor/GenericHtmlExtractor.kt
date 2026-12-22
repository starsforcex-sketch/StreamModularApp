package com.streamer.extractor

import com.streamer.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Selectores CSS ajustables a la estructura de tu propio sitio. */
data class ExtractorSelectors(
    val item: String = "a[href]",
    val itemTitle: String = "img[alt], h2, h3, .title",
    val itemPoster: String = "img",
    val synopsis: String = "meta[name=description], .synopsis, .sinopsis, p",
    val season: String = ".season, .temporada",
    val episode: String = ".episode a[href], .capitulo a[href]",
    val server: String = "a[href$=.m3u8], a[href$=.mp4], video source[src], video[src]"
)

/**
 * Extractor genérico para páginas públicas que tengas permiso de usar.
 * No inicia sesión, no salta DRM ni protecciones: solo lee el HTML público
 * de la URL configurada y los enlaces de video que esa página ya expone.
 */
class GenericHtmlExtractor(
    private val selectors: ExtractorSelectors = ExtractorSelectors(),
    private val client: OkHttpClient = OkHttpClient()
) : SourceExtractor {
    override val id = "generic-html"
    override val name = "Fuente HTML configurada"

    private suspend fun fetch(url: String): Document = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", "StreamerModular/1.0").build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code} al leer $url" }
            Jsoup.parse(response.body?.string().orEmpty(), url)
        }
    }

    private fun items(doc: Document, base: String, type: MediaType): List<MediaItem> =
        doc.select(selectors.item).mapNotNull { link ->
            val href = link.absUrl("href").ifBlank { UrlResolver.resolve(base, link.attr("href")) }
            val img = link.selectFirst(selectors.itemPoster)
            val title = link.selectFirst(selectors.itemTitle)?.let { it.attr("alt").ifBlank { it.text() } }
                ?.trim().orEmpty().ifBlank { link.attr("title").trim() }
            if (href.isBlank() || title.isBlank() || img == null) null else MediaItem(
                id = href, title = title, type = type, detailUrl = href,
                posterUrl = img.absUrl("src").ifBlank { img.absUrl("data-src") }.ifBlank { null }
            )
        }.distinctBy { it.id }.take(60)

    override suspend fun home(config: SourceConfig): List<CatalogSection> {
        val sections = mutableListOf<CatalogSection>()
        val home = fetch(UrlResolver.join(config.baseUrl, config.homePath))
        sections += CatalogSection("Inicio", items(home, config.baseUrl, MediaType.MOVIE))
        runCatching { fetch(UrlResolver.join(config.baseUrl, config.moviesPath)) }.getOrNull()
            ?.let { sections += CatalogSection("Películas", items(it, config.baseUrl, MediaType.MOVIE)) }
        runCatching { fetch(UrlResolver.join(config.baseUrl, config.seriesPath)) }.getOrNull()
            ?.let { sections += CatalogSection("Series", items(it, config.baseUrl, MediaType.SERIES)) }
        return sections.filter { it.items.isNotEmpty() }
    }

    override suspend fun detail(config: SourceConfig, item: MediaItem): MediaDetail {
        val doc = fetch(item.detailUrl)
        val synopsis = doc.selectFirst(selectors.synopsis)
            ?.let { it.attr("content").ifBlank { it.text() } }?.trim().orEmpty()
        val seasons = doc.select(selectors.season).mapIndexed { index, seasonEl ->
            val episodes = seasonEl.select(selectors.episode).mapIndexed { epIndex, ep ->
                Episode(
                    id = ep.absUrl("href"), number = epIndex + 1,
                    title = ep.text().trim().ifBlank { "Capítulo ${epIndex + 1}" },
                    detailUrl = ep.absUrl("href")
                )
            }
            Season(number = index + 1, episodes = episodes)
        }.filter { it.episodes.isNotEmpty() }
        return MediaDetail(
            item = item.copy(synopsis = synopsis.ifBlank { item.synopsis }),
            seasons = seasons,
            servers = if (seasons.isEmpty()) servers(config, item.detailUrl) else emptyList()
        )
    }

    override suspend fun servers(config: SourceConfig, pageUrl: String): List<VideoServer> {
        val doc = fetch(pageUrl)
        return doc.select(selectors.server).mapNotNull { el ->
            val url = el.absUrl("href").ifBlank { el.absUrl("src") }
            if (url.isBlank()) null else VideoServer(
                name = el.text().trim().ifBlank { if (url.contains(".m3u8")) "HLS" else "MP4" },
                url = url
            )
        }.distinctBy { it.url }
    }
}
