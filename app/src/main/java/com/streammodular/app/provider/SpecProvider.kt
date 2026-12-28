package com.streammodular.app.provider

import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.spec.SpecEngine
import com.streammodular.app.spec.SpecModule
import com.streammodular.app.util.intentarSeguro

/**
 * Módulo basado en una planilla JSON ("streamer-modular/2"): la propia planilla
 * define selectores, variables JS, endpoints y resolvers del sitio.
 */
class SpecProvider(
    override val config: UrlModuleConfig,
    private val engine: SpecEngine = SpecEngine()
) : StreamProvider {

    private val spec: SpecModule? = SpecModule.parse(config.specJson)

    override suspend fun loadCatalog(): List<CatalogSection> {
        val current = spec ?: return emptyList()
        return engine.loadCatalog(current).map { section ->
            section.copy(
                providerId = config.id,
                items = section.items.map { it.copy(providerId = config.id) }
            )
        }
    }

    override suspend fun loadDetails(url: String): MediaItem {
        val current = spec ?: return fallback(
            url,
            "el JSON del módulo no es válido: " +
                (SpecModule.validate(config.specJson) ?: "revisá la planilla en Configuración")
        )
        return try {
            // Tope de 40 s: la ficha siempre termina, aunque el sitio no responda.
            val media = kotlinx.coroutines.withTimeoutOrNull(40_000L) {
                engine.loadDetails(current, url)
            } ?: fallback(url, "el sitio no respondió a tiempo (40 s)")
            val servidores = intentarSeguro { engine.resolveServers(current, media.servers) }
                .getOrDefault(media.servers)
            media.copy(providerId = config.id, servers = servidores)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            fallback(url, "error al leer la ficha: ${t::class.simpleName}: ${t.message}")
        }
    }

    /** Ficha mínima con el motivo del fallo, para que la app nunca muestre "sin lectura". */
    private fun fallback(url: String, motivo: String): MediaItem = MediaItem(
        id = url.hashCode().toString(),
        title = url.substringAfterLast('/').ifBlank { config.name },
        url = url,
        providerId = config.id,
        diagnostic = "$motivo · ${config.baseUrl}"
    )

    override suspend fun extractServers(url: String): List<VideoServer> {
        // Nunca se devuelve una lista vacía: una planilla inválida o un fallo del sitio
        // se mostraba como "no hay servidores", sin forma de reproducir nada.
        val current = spec ?: return listOf(respaldoDelSitio(url, "revisá la planilla en Configuración"))
        return intentarSeguro { engine.loadServers(current, url) }
            .getOrElse { error ->
                listOf(respaldoDelSitio(url, "${error::class.simpleName}: ${error.message}"))
            }
            .ifEmpty { listOf(respaldoDelSitio(url, "el sitio no publicó su lista")) }
    }

    /**
     * Resolver definido en el JSON del módulo que corresponde a este host, aplicado al
     * servidor tocado. Lista vacía si la planilla no trae uno para ese hosting.
     */
    suspend fun resolverConPlanilla(server: VideoServer): List<VideoServer> {
        val current = spec ?: return emptyList()
        if (current.resolvers.isEmpty()) return emptyList()
        val resolver = current.resolvers.firstOrNull { it.matches(server.url) } ?: return emptyList()
        val resuelto = intentarSeguro { engine.resolverUnServidor(current, resolver, server) }
            .getOrNull() ?: return emptyList()
        return listOf(resuelto)
    }

    /** Último recurso: la página del capítulo dentro de la app, con el motivo a la vista. */
    private fun respaldoDelSitio(url: String, motivo: String): VideoServer = VideoServer(
        name = "Reproductor del sitio · $motivo",
        url = url,
        streamType = StreamType.EMBED,
        headers = mapOf("Referer" to config.baseUrl.ifBlank { url })
    )

    /** Búsqueda remota usando la ruta del buscador de la planilla. */
    suspend fun search(query: String): List<MediaItem> {
        val current = spec ?: return emptyList()
        return engine.searchCatalog(current, query).map { it.copy(providerId = config.id) }
    }
}
