package com.streammodular.app.scanner

import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.network.HttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI

interface ServerExtractor {
    val name: String
    suspend fun extract(pageUrl: String, doc: Document): List<VideoServer>
}

object StreamUrlUtils {
    private val mediaUrlRegex = Regex(
        """https?://[^\s"'<>\\)]+?\.(?:m3u8|mpd|mp4|webm)(?:\?[^\s"'<>\\)]*)?""",
        RegexOption.IGNORE_CASE
    )

    private val relativeMediaRegex = Regex(
        """["'](/[^"'\s<>\\)]+?\.(?:m3u8|mpd|mp4|webm)(?:\?[^"'\s<>\\)]*)?)["']""",
        RegexOption.IGNORE_CASE
    )

    fun detectStreamType(url: String): StreamType {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        // Google Video (Blogger, Drive): pide `videoplayback?…` sin extensión y el
        // formato viene en el parámetro `mime`.
        if (url.lowercase().contains("videoplayback")) {
            return if (url.lowercase().contains("mime=video%2fwebm") ||
                url.lowercase().contains("mime=video/webm")
            ) StreamType.WEBM else StreamType.MP4
        }
        return when {
            clean.endsWith(".m3u8") -> StreamType.HLS
            clean.endsWith(".mpd") -> StreamType.DASH
            clean.endsWith(".mp4") -> StreamType.MP4
            clean.endsWith(".webm") -> StreamType.WEBM
            else -> StreamType.UNKNOWN
        }
    }

    fun detectQuality(text: String): String {
        calidadPorItag(text)?.let { return it }
        val lower = text.lowercase()
        return when {
            "2160" in lower || "4k" in lower -> "4K"
            "1080" in lower -> "1080p"
            "720" in lower -> "720p"
            "480" in lower -> "480p"
            "360" in lower -> "360p"
            else -> "Auto"
        }
    }

    /**
     * Calidad de un enlace de Google Video: el `itag` es la resolución real del archivo.
     * Sin esto todos los enlaces de Blogger quedaban como "Auto".
     */
    private fun calidadPorItag(url: String): String? {
        val itag = Regex("""[?&]itag=(\d{1,3})""").find(url)
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
        return when (itag) {
            38, 266 -> "4K"
            37, 46, 96, 137, 299, 301 -> "1080p"
            22, 45, 84, 136, 247, 298, 300, 302 -> "720p"
            44, 59, 135, 212, 244 -> "480p"
            18, 43, 134, 243 -> "360p"
            133, 242 -> "240p"
            160 -> "144p"
            else -> null
        }
    }

    fun resolveUrl(baseUrl: String, candidate: String): String? {
        val trimmed = candidate.trim()
        if (trimmed.isBlank() || trimmed.startsWith("javascript:") || trimmed.startsWith("data:") || trimmed == "#") {
            return null
        }
        return try {
            if (trimmed.startsWith("//")) {
                val baseScheme = URI(baseUrl).scheme ?: "https"
                "$baseScheme:$trimmed"
            } else {
                URI(baseUrl).resolve(trimmed).toString()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun findMediaUrlsInText(baseUrl: String, text: String): List<String> {
        val results = linkedSetOf<String>()
        mediaUrlRegex.findAll(text).forEach { match ->
            results.add(match.value.replace("\\/", "/"))
        }
        relativeMediaRegex.findAll(text).forEach { match ->
            val rel = match.groupValues[1].replace("\\/", "/")
            resolveUrl(baseUrl, rel)?.let { results.add(it) }
        }
        return results.toList()
    }

    fun hostLabel(url: String): String {
        return try {
            URI(url).host?.removePrefix("www.") ?: "Servidor"
        } catch (_: Exception) {
            "Servidor"
        }
    }
}

class HtmlVideoTagExtractor : ServerExtractor {
    override val name: String = "HTML5 Video Tag"

    override suspend fun extract(pageUrl: String, doc: Document): List<VideoServer> {
        val found = mutableListOf<VideoServer>()
        val attrsToCheck = listOf("src", "data-src", "data-stream", "data-video", "data-file", "data-url")

        doc.select("video, video source, source").forEach { element ->
            for (attr in attrsToCheck) {
                val raw = element.attr(attr)
                val resolved = StreamUrlUtils.resolveUrl(pageUrl, raw) ?: continue
                val type = StreamUrlUtils.detectStreamType(resolved)
                val finalType = if (type == StreamType.UNKNOWN && element.tagName() == "source") {
                    when {
                        element.attr("type").contains("mpegurl", true) -> StreamType.HLS
                        element.attr("type").contains("dash", true) -> StreamType.DASH
                        element.attr("type").contains("mp4", true) -> StreamType.MP4
                        else -> StreamType.MP4
                    }
                } else {
                    type
                }
                val quality = element.attr("label").ifBlank {
                    element.attr("size").ifBlank { StreamUrlUtils.detectQuality(resolved) }
                }
                found.add(
                    VideoServer(
                        name = "Directo (${StreamUrlUtils.hostLabel(resolved)})",
                        url = resolved,
                        quality = quality,
                        streamType = finalType,
                        headers = mapOf("Referer" to pageUrl)
                    )
                )
            }
        }
        return found
    }
}

class InlineScriptStreamExtractor : ServerExtractor {
    override val name: String = "Script & JSON Stream Scanner"

    override suspend fun extract(pageUrl: String, doc: Document): List<VideoServer> {
        val found = mutableListOf<VideoServer>()
        val scriptsContent = doc.select("script").joinToString("\n") { it.data() }
        val bodyHtml = doc.body()?.html().orEmpty()

        val urls = (StreamUrlUtils.findMediaUrlsInText(pageUrl, scriptsContent) +
            StreamUrlUtils.findMediaUrlsInText(pageUrl, bodyHtml)).distinct()

        urls.forEachIndexed { index, url ->
            val streamType = StreamUrlUtils.detectStreamType(url)
            if (streamType != StreamType.UNKNOWN) {
                found.add(
                    VideoServer(
                        name = "Stream #${index + 1} (${StreamUrlUtils.hostLabel(url)})",
                        url = url,
                        quality = StreamUrlUtils.detectQuality(url),
                        streamType = streamType,
                        headers = mapOf("Referer" to pageUrl)
                    )
                )
            }
        }
        return found
    }
}

class IframeServerExtractor(
    private val httpClient: HttpClient? = null,
    private val resolveEmbedOneHop: Boolean = true
) : ServerExtractor {
    override val name: String = "Iframe & Embed Server Scanner"

    override suspend fun extract(pageUrl: String, doc: Document): List<VideoServer> {
        val found = mutableListOf<VideoServer>()
        val candidateUrls = linkedSetOf<Pair<String, String>>() // url to label

        val iframeAttrs = listOf("src", "data-src", "data-lazy-src", "data-url")
        doc.select("iframe").forEach { iframe ->
            for (attr in iframeAttrs) {
                val resolved = StreamUrlUtils.resolveUrl(pageUrl, iframe.attr(attr)) ?: continue
                if (isRelevantEmbedUrl(resolved)) {
                    val label = iframe.attr("title").ifBlank {
                        iframe.attr("name").ifBlank { StreamUrlUtils.hostLabel(resolved) }
                    }
                    candidateUrls.add(resolved to label)
                }
            }
        }

        // Botones o selectores de servidores (data-embed, data-player, data-server, data-video)
        val serverSelectors = listOf(
            "[data-embed]", "[data-player]", "[data-server]", "[data-video]", "[data-href]"
        )
        doc.select(serverSelectors.joinToString(",")).forEach { el ->
            val raw = listOf("data-embed", "data-player", "data-server", "data-video", "data-href")
                .firstNotNullOfOrNull { attr -> el.attr(attr).takeIf { it.isNotBlank() } }
            if (raw != null) {
                val resolved = StreamUrlUtils.resolveUrl(pageUrl, raw)
                if (resolved != null && isRelevantEmbedUrl(resolved)) {
                    val label = el.text().trim().take(30).ifBlank { StreamUrlUtils.hostLabel(resolved) }
                    candidateUrls.add(resolved to label)
                }
            }
        }

        for ((embedUrl, label) in candidateUrls) {
            val directType = StreamUrlUtils.detectStreamType(embedUrl)
            if (directType != StreamType.UNKNOWN) {
                found.add(
                    VideoServer(
                        name = label,
                        url = embedUrl,
                        quality = StreamUrlUtils.detectQuality(embedUrl),
                        streamType = directType,
                        headers = mapOf("Referer" to pageUrl)
                    )
                )
                continue
            }

            var resolvedDirect = false
            if (resolveEmbedOneHop && httpClient != null) {
                try {
                    val resp = httpClient.fetchText(embedUrl, mapOf("Referer" to pageUrl))
                    if (resp.statusCode in 200..299 && resp.body.isNotBlank()) {
                        val embedDoc = Jsoup.parse(resp.body, resp.url)
                        val innerStreams = HtmlVideoTagExtractor().extract(resp.url, embedDoc) +
                            InlineScriptStreamExtractor().extract(resp.url, embedDoc)
                        if (innerStreams.isNotEmpty()) {
                            innerStreams.forEach { inner ->
                                found.add(
                                    inner.copy(
                                        name = "$label · ${inner.streamType.name}",
                                        headers = mapOf("Referer" to embedUrl)
                                    )
                                )
                            }
                            resolvedDirect = true
                        }
                    }
                } catch (_: Exception) {
                    // Si falla el salto al embed, conservamos la URL del servidor embed
                }
            }

            if (!resolvedDirect) {
                found.add(
                    VideoServer(
                        name = "Embed: $label",
                        url = embedUrl,
                        quality = "Web",
                        streamType = StreamType.EMBED,
                        headers = mapOf("Referer" to pageUrl)
                    )
                )
            }
        }
        return found
    }

    private fun isRelevantEmbedUrl(url: String): Boolean {
        val lower = url.lowercase()
        val ignored = listOf("facebook.com", "twitter.com", "googletagmanager", "doubleclick", "googlesyndication", "recaptcha")
        return ignored.none { it in lower }
    }
}

class ServerExtractorRegistry(
    private val extractors: List<ServerExtractor>
) {
    suspend fun extractAll(pageUrl: String, doc: Document): List<VideoServer> {
        val all = mutableListOf<VideoServer>()
        for (extractor in extractors) {
            try {
                all.addAll(extractor.extract(pageUrl, doc))
            } catch (_: Exception) {
                // Un extractor fallido no detiene a los demás
            }
        }
        return all
            .distinctBy { it.url }
            .sortedByDescending { it.isDirectPlayable }
    }

    companion object {
        fun createDefault(httpClient: HttpClient?): ServerExtractorRegistry {
            return ServerExtractorRegistry(
                listOf(
                    HtmlVideoTagExtractor(),
                    InlineScriptStreamExtractor(),
                    IframeServerExtractor(httpClient = httpClient, resolveEmbedOneHop = httpClient != null)
                )
            )
        }
    }
}
