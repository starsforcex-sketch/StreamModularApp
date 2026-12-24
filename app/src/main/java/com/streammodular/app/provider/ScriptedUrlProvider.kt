package com.streammodular.app.provider

import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.VideoServer
import com.streammodular.app.script.ScriptMapping
import com.streammodular.app.script.ScriptResult
import com.streammodular.app.script.ScriptSandbox
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Módulo "script de página": el usuario aporta el JS que extrae catálogo, detalles,
 * episodios y servidores. Se ejecuta en [ScriptSandbox] con el HTML ya descargado en
 * `input.html`, así el script no necesita volver a pedir la página.
 */
class ScriptedUrlProvider(
    override val config: UrlModuleConfig,
    private val sandbox: ScriptSandbox,
    /** Se usa solo si el script falla o no devuelve nada, para no dejar el módulo vacío. */
    private val fallback: StreamProvider? = null
) : StreamProvider {

    private suspend fun runScript(mode: String, url: String): ScriptResult {
        if (config.scriptCode.isBlank()) {
            return ScriptResult(false, null, "El módulo no tiene script")
        }
        val html = sandbox.prefetchHtml(url)
        val input = buildJsonObject {
            put("mode", mode)
            put("url", url)
            put("pageUrl", url)
            put("html", html)
            put("moduleId", config.id)
            put("moduleName", config.name)
        }
        return sandbox.run(config.scriptCode, input)
    }

    override suspend fun loadCatalog(): List<CatalogSection> {
        val url = config.fullCatalogUrl()
        val result = runScript("catalog", url)
        if (!result.ok) return emptyList()
        val items = ScriptMapping.catalog(result.payload, config.id, url)
        return if (items.isEmpty()) {
            fallback?.loadCatalog() ?: emptyList()
        } else {
            listOf(CatalogSection(title = config.name, providerId = config.id, items = items))
        }
    }

    override suspend fun loadDetails(url: String): MediaItem {
        val result = runScript("details", url)
        val fromScript = if (result.ok) {
            ScriptMapping.mediaItem(result.payload, config.id, url)
        } else {
            null
        }
        if (fromScript != null) return fromScript

        val servers = if (result.ok) ScriptMapping.servers(result.payload, url) else emptyList()
        if (servers.isEmpty()) {
            fallback?.loadDetails(url)?.let { return it }
        }
        return MediaItem(
            id = url.hashCode().toString(),
            title = url.substringAfterLast('/').ifBlank { config.name },
            url = url,
            providerId = config.id,
            servers = servers
        )
    }

    override suspend fun extractServers(url: String): List<VideoServer> {
        val result = runScript("servers", url)
        val servers = if (result.ok) ScriptMapping.servers(result.payload, url) else emptyList()
        return servers.ifEmpty { fallback?.extractServers(url).orEmpty() }
    }
}
