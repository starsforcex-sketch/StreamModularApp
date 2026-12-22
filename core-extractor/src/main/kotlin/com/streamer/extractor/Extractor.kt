package com.streamer.extractor

import com.streamer.model.*
import java.net.URI

/** Contrato de cada fuente. Crea un módulo/clase por sitio autorizado. */
interface SourceExtractor {
    val id: String
    val name: String
    suspend fun home(config: SourceConfig): List<CatalogSection>
    suspend fun detail(config: SourceConfig, item: MediaItem): MediaDetail
    suspend fun servers(config: SourceConfig, pageUrl: String): List<VideoServer>
    suspend fun search(config: SourceConfig, query: String): List<MediaItem>
}

object UrlResolver {
    fun normalizeBase(raw: String): String {
        val value = raw.trim().trimEnd('/')
        return when {
            value.isBlank() -> ""
            value.startsWith("http://") || value.startsWith("https://") -> value
            else -> "https://$value"
        }
    }
    fun resolve(baseUrl: String, href: String): String {
        if (href.isBlank()) return ""
        return runCatching { URI(normalizeBase(baseUrl) + "/").resolve(href).toString() }.getOrDefault(href)
    }
    fun join(baseUrl: String, path: String): String =
        normalizeBase(baseUrl) + if (path.startsWith("/")) path else "/$path"
    /** https://www.ejemplo.com + ["api","cdn"] -> [https://api.ejemplo.com, https://cdn.ejemplo.com] */
    fun subdomainUrls(baseUrl: String, subdomains: List<String>): List<String> {
        val uri = runCatching { URI(normalizeBase(baseUrl)) }.getOrNull() ?: return emptyList()
        val host = uri.host ?: return emptyList()
        val root = host.removePrefix("www.")
        return subdomains.map { it.trim().trim('.') }.filter { it.isNotEmpty() }
            .map { "${uri.scheme ?: "https"}://$it.$root" }
    }
    fun candidates(config: SourceConfig, path: String): List<String> =
        (listOf(config.baseUrl) + subdomainUrls(config.baseUrl, config.subdomains))
            .filter { it.isNotBlank() }.map { join(it, path) }.distinct()
}
