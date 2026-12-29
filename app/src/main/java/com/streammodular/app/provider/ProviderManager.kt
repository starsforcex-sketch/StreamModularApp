package com.streammodular.app.provider

import android.content.Context
import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.ModuleType
import com.streammodular.app.model.ResolverConfig
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.VideoServer
import com.streammodular.app.extractor.FiltroServidores
import com.streammodular.app.extractor.HostExtractors
import com.streammodular.app.extractor.MoonGetterBridge
import com.streammodular.app.network.WebViewFetcher
import com.streammodular.app.resolvers.ResolversIncluidos
import com.streammodular.app.scanner.StreamUrlUtils
import com.streammodular.app.scanner.UrlScanner
import com.streammodular.app.script.ScriptMapping
import com.streammodular.app.script.ScriptSandbox
import com.streammodular.app.spec.SpecEngine
import com.streammodular.app.spec.SpecModule
import com.streammodular.app.spec.SpecResolver
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import com.streammodular.app.util.intentarSeguro

class ProviderManager(
    context: Context,
    val scanner: UrlScanner = UrlScanner()
) {
    private val prefs = context.getSharedPreferences("stream_modular_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val appContext = context.applicationContext

    /** Motor que ejecuta los scripts del usuario (script de página y resolvers). */
    val scriptSandbox: ScriptSandbox by lazy { ScriptSandbox(appContext) }

    /** Motor de planillas JSON (con renderizado por WebView para sitios que usan JavaScript). */
    val specEngine: SpecEngine by lazy {
        SpecEngine().also { motor ->
            motor.renderizadorJs = { url, interactuar -> WebViewFetcher(appContext).html(url, interactuar = interactuar) }
        }
    }

    /** Extractores propios por hosting (Voe, Streamtape, Filemoon, Streamwish…). */
    private val hostExtractors = HostExtractors().also { extractores ->
        // Cuando el hosting está detrás de Cloudflare, OkHttp recibe la página del reto y no
        // el reproductor: se le pide el HTML al navegador invisible, que sí pasa el reto.
        extractores.htmlEnNavegador = { url ->
            WebViewFetcher(appContext).html(url, esperaMs = 6_000L)
        }
    }

    private val modules = mutableListOf<UrlModuleConfig>()
    private val resolvers = mutableListOf<ResolverConfig>()

    init {
        loadModules()
        limpiarModulosDeFabrica()
        loadResolvers()
        // MoonGetter, si está disponible, cubre los hostings que no tenemos portados.
        intentarSeguro { MoonGetterBridge.iniciar(appContext) }
    }

    private fun loadModules() {
        modules.clear()
        val raw = prefs.getString("url_modules_json", null)
        if (!raw.isNullOrBlank()) {
            intentarSeguro {
                val saved = json.decodeFromString<List<UrlModuleConfig>>(raw)
                modules.addAll(saved)
            }
        }
        // Las versiones anteriores traían un "Catálogo Demo": se elimina de lo guardado.
        val sinDemo = modules.filterNot { it.id == ID_DEMO_VIEJO || it.isBuiltIn }
        if (sinDemo.size != modules.size) {
            modules.clear()
            modules.addAll(sinDemo)
            saveModules()
        }
        // Un solo módulo activo a la vez: si quedaron varios de versiones anteriores,
        // se respeta el más reciente y se apagan los demás.
        val activos = modules.filter { it.enabled }
        if (activos.size > 1) {
            val elegido = activos.first().id
            for (i in modules.indices) {
                modules[i] = modules[i].copy(enabled = modules[i].id == elegido)
            }
            saveModules()
        }
    }

    /**
     * Limpieza de una sola vez (2.2): las versiones anteriores traían la planilla de un
     * sitio instalada de fábrica. Ahora la app arranca limpia y cada uno pega la suya.
     * Se ejecuta una sola vez y no vuelve a tocar nada.
     */
    private fun limpiarModulosDeFabrica() {
        if (prefs.getInt("limpieza_modulos", 0) >= 22) return
        if (modules.isNotEmpty()) {
            modules.clear()
            saveModules()
        }
        prefs.edit().putInt("limpieza_modulos", 22).apply()
    }

    private fun saveModules() {
        prefs.edit()
            .putString("url_modules_json", json.encodeToString(modules))
            .apply()
    }

    fun getAllModules(): List<UrlModuleConfig> = modules.toList()

    fun addModule(
        name: String,
        baseUrl: String,
        catalogPath: String = "",
        moduleType: ModuleType = ModuleType.HTML_AUTO,
        itemSelector: String = "",
        titleSelector: String = "",
        linkSelector: String = "",
        imageSelector: String = "",
        scriptCode: String = "",
        specJson: String = ""
    ): UrlModuleConfig {
        invalidarCatalogo()
        val normalizedBase = if (baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) {
            baseUrl.trim()
        } else {
            "https://${baseUrl.trim()}"
        }
        val config = UrlModuleConfig(
            id = "mod_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { normalizedBase },
            baseUrl = normalizedBase,
            catalogPath = catalogPath.trim(),
            moduleType = moduleType,
            itemSelector = itemSelector.trim(),
            titleSelector = titleSelector.trim(),
            linkSelector = linkSelector.trim(),
            imageSelector = imageSelector.trim(),
            scriptCode = scriptCode.trim(),
            specJson = specJson.trim(),
            enabled = true,
            isBuiltIn = false
        )
        modules.add(0, config)
        saveModules()
        return config
    }

    fun updateModuleDiscovery(id: String, subdomains: List<String>, routes: List<String>) {
        val index = modules.indexOfFirst { it.id == id }
        if (index != -1) {
            modules[index] = modules[index].copy(
                discoveredSubdomains = subdomains.distinct(),
                discoveredRoutes = routes.distinct()
            )
            saveModules()
        }
    }

    fun activateOnlyModule(id: String) {
        for (i in modules.indices) {
            modules[i] = modules[i].copy(enabled = modules[i].id == id)
        }
        saveModules()
    }

    /**
     * Encender un módulo apaga el resto: la app trabaja con un único sitio a la vez.
     * Antes se podían quedar dos encendidos y los catálogos se mezclaban con fichas
     * que no se podían abrir. Apagar el que estaba encendido deja la app sin módulo.
     */
    fun toggleModule(id: String) {
        val actual = modules.firstOrNull { it.id == id } ?: return
        invalidarCatalogo()
        if (actual.enabled) {
            for (i in modules.indices) {
                if (modules[i].id == id) modules[i] = modules[i].copy(enabled = false)
            }
            saveModules()
        } else {
            activateOnlyModule(id)
        }
    }

    fun removeModule(id: String) {
        invalidarCatalogo()
        modules.removeAll { it.id == id }
        saveModules()
    }

    /**
     * Provider del módulo pedido. Si ese id ya no existe (se volvió a pegar la planilla,
     * se apagó el módulo, se abrió algo guardado en Favoritos…), se usa el módulo activo:
     * antes caía en un "Universal URL" vacío y la lista de servidores salía siempre vacía.
     */
    fun getProvider(providerId: String): StreamProvider {
        val config = modules.firstOrNull { it.id == providerId }
            ?: modules.firstOrNull { it.enabled }
            ?: modules.firstOrNull()
        return if (config != null) {
            providerFor(config)
        } else {
            DynamicUrlProvider(
                UrlModuleConfig(
                    id = "universal",
                    name = "Universal URL",
                    baseUrl = ""
                ),
                scanner
            )
        }
    }

    /**
     * Al abrir la app con una versión nueva, las planillas que viajan con el APK se aplican
     * sobre los módulos que ya existen (mismo sitio) si traen una versión más alta.
     * No se crean módulos nuevos: la app sigue arrancando como la dejó el usuario.
     */
    /** ¿Las dos URLs son el mismo sitio (vww.animeflv.one / animeflv.one)? */
    private fun mismoSitio(uno: String, otro: String): Boolean {
        fun limpio(url: String) = url.trim().lowercase()
            .removePrefix("https://").removePrefix("http://")
            .removePrefix("www.").trimEnd('/')
        val a = limpio(uno)
        val b = limpio(otro)
        if (a.isBlank() || b.isBlank()) return false
        return a == b || a.endsWith(".$b") || b.endsWith(".$a")
    }

    /** Vuelve a pegar la planilla del mismo sitio: se actualiza sin cambiar el id. */
    fun updatingSpecModule(
        id: String,
        name: String,
        baseUrl: String,
        specJson: String
    ): UrlModuleConfig? {
        val index = modules.indexOfFirst { it.id == id }
        if (index == -1) return null
        invalidarCatalogo()
        modules[index] = modules[index].copy(
            name = name.trim().ifBlank { modules[index].name },
            baseUrl = baseUrl.trim().ifBlank { modules[index].baseUrl },
            moduleType = ModuleType.SPEC,
            specJson = specJson.trim(),
            enabled = true
        )
        saveModules()
        return modules[index]
    }

    private fun providerFor(config: UrlModuleConfig): StreamProvider = when (config.moduleType) {
        ModuleType.SPEC -> SpecProvider(config, specEngine)
        ModuleType.SCRIPT ->
            ScriptedUrlProvider(
                config = config,
                sandbox = scriptSandbox,
                fallback = DynamicUrlProvider(config, scanner)
            )
        else -> DynamicUrlProvider(config, scanner)
    }

    // ---------------- Resolvers de video ----------------

    private fun loadResolvers() {
        resolvers.clear()
        val guardados = mutableListOf<ResolverConfig>()
        val raw = prefs.getString(KEY_RESOLVERS, null)
        if (!raw.isNullOrBlank()) {
            intentarSeguro {
                guardados.addAll(json.decodeFromString<List<ResolverConfig>>(raw))
            }
        }
        // Los que agregó el usuario van primero: siempre tienen prioridad sobre los incluidos.
        resolvers.addAll(guardados.filterNot { it.isBuiltIn })
        // Resolvers incluidos: se refresca definición y script en cada arranque, y se respeta
        // lo único que decide el usuario: si quedó activado o desactivado.
        val estados = guardados.filter { it.isBuiltIn }.associate { it.id to it.enabled }
        resolvers.addAll(
            ResolversIncluidos.todos.map { incluido ->
                incluido.copy(enabled = estados[incluido.id] ?: incluido.enabled)
            }
        )
        saveResolvers()
    }

    private fun saveResolvers() {
        prefs.edit()
            .putString(KEY_RESOLVERS, json.encodeToString(resolvers))
            .apply()
    }

    fun getAllResolvers(): List<ResolverConfig> = resolvers.toList()

    /** Agrega los resolvers ya parseados desde el JSON pegado en Configuración. */
    fun addResolvers(nuevos: List<ResolverConfig>): List<ResolverConfig> {
        val creados = nuevos.map { nuevo ->
            // Reemplaza uno previo con el mismo nombre y hosts en lugar de duplicarlo.
            resolvers.removeAll {
                !it.isBuiltIn && it.name.equals(nuevo.name, ignoreCase = true) &&
                    it.hostLabel.equals(nuevo.hostLabel, ignoreCase = true)
            }
            val creado = nuevo.copy(
                id = "res_${UUID.randomUUID().toString().take(8)}",
                enabled = true,
                isBuiltIn = false
            )
            // Al principio: los resolvers del usuario se prueban antes que los incluidos.
            resolvers.add(0, creado)
            creado
        }
        saveResolvers()
        return creados
    }

    fun updateResolverScript(id: String, script: String) {
        val index = resolvers.indexOfFirst { it.id == id }
        if (index != -1 && !resolvers[index].isBuiltIn) {
            resolvers[index] = resolvers[index].copy(script = script.trim())
            saveResolvers()
        }
    }

    fun toggleResolver(id: String) {
        val index = resolvers.indexOfFirst { it.id == id }
        if (index != -1) {
            resolvers[index] = resolvers[index].copy(enabled = !resolvers[index].enabled)
            saveResolvers()
        }
    }

    /** Borra un resolver del usuario. Los incluidos no se borran: sólo se desactivan. */
    fun removeResolver(id: String) {
        val objetivo = resolvers.firstOrNull { it.id == id }
        if (objetivo?.isBuiltIn == true) return
        resolvers.removeAll { it.id == id }
        saveResolvers()
    }

    fun resolverFor(url: String): ResolverConfig? =
        resolvers.firstOrNull { it.enabled && it.matches(url) }

    /** Ejecuta un resolver concreto contra un servidor y devuelve los streams encontrados. */
    suspend fun runResolver(
        resolver: ResolverConfig,
        server: VideoServer,
        pageUrl: String
    ): List<VideoServer> {
        val referer = server.headers["Referer"] ?: pageUrl
        val requestHeaders = buildMap {
            if (referer.isNotBlank()) put("Referer", referer)
            putAll(server.headers)
        }
        val html = scriptSandbox.prefetchHtml(server.url, requestHeaders)

        // Resolver de planilla: sin script, se busca la regex en el HTML del embed.
        if (resolver.isPatternResolver) {
            val spec = SpecResolver(
                nombre = resolver.name,
                coincide = resolver.hostLabel,
                selector = resolver.selector,
                patron = resolver.patron,
                atributo = resolver.atributo
            )
            val resuelto = intentarSeguro { specEngine.resolveEmbed(spec, server.url, html) }
                .getOrNull() ?: return emptyList()
            return listOf(resuelto)
        }

        val input = buildJsonObject {
            put("mode", "resolve")
            put("url", server.url)
            put("serverUrl", server.url)
            put("pageUrl", pageUrl)
            put("referer", referer)
            put("html", html)
            put("serverName", server.name)
            put("serverType", server.streamType.name)
            put("resolverId", resolver.id)
        }
        val result = scriptSandbox.run(resolver.script, input)
        if (!result.ok) return emptyList()
        return ScriptMapping.servers(result.payload, referer)
            .filter { it.isDirectPlayable }
    }

    /**
     * Aplica los resolvers a una lista de servidores: los que ya son reproducibles se dejan
     * igual y los EMBED/desconocidos se intentan resolver según el host.
     */
    suspend fun applyResolvers(
        pageUrl: String,
        servers: List<VideoServer>,
        maxAttempts: Int = 3,
        limiteMs: Long = 0L
    ): List<VideoServer> {
        if (servers.isEmpty()) return servers

        val trabajo: suspend () -> List<VideoServer> = trabajo@{
            // Se resuelven de a 3 en paralelo para que la lista no tarde una eternidad.
            val capturasHechas = java.util.concurrent.atomic.AtomicInteger(0)
            val salida = mutableListOf<VideoServer>()
            for (grupo in servers.chunked(3)) {
                val resultados = coroutineScope {
                    grupo.map { server ->
                        async { resolverUnServidor(server, pageUrl, capturasHechas) }
                    }.awaitAll()
                }
                resultados.forEach { salida += it }
            }
            salida
        }

        // Con presupuesto: si el hosting tarda demasiado, se corta y se sigue con el embed.
        val salida = if (limiteMs > 0L) {
            kotlinx.coroutines.withTimeoutOrNull(limiteMs) { trabajo() }.orEmpty()
        } else {
            trabajo()
        }
        // Sin basura (anuncios, analítica) ni el mismo hosting repetido seis veces.
        return if (salida.isEmpty()) emptyList() else FiltroServidores.limpiar(salida)
    }

    /**
     * Devuelve el enlace directo de UN servidor, con presupuesto de tiempo.
     * null = ese hosting no entrega enlace reproducible y hay que usar su reproductor.
     */
    suspend fun resolverServidorDirecto(
        server: VideoServer,
        pageUrl: String,
        limiteMs: Long = LIMITE_RESOLVER_UNO_MS
    ): VideoServer? {
        if (server.isDirectPlayable) return server
        val salida = intentarSeguro {
            applyResolvers(pageUrl, listOf(server), limiteMs = limiteMs)
        }.getOrDefault(emptyList())
        return salida.firstOrNull { it.isDirectPlayable && it.url != server.url }
    }

    /**
     * Todas las calidades del servidor (no sólo la primera): el reproductor las muestra
     * como opciones para cambiar de calidad igual que el player del sitio.
     */
    suspend fun resolverServidoresDirectos(
        server: VideoServer,
        pageUrl: String,
        limiteMs: Long = LIMITE_RESOLVER_UNO_MS
    ): List<VideoServer> {
        if (server.isDirectPlayable) return listOf(server)
        val salida = intentarSeguro {
            applyResolvers(pageUrl, listOf(server), limiteMs = limiteMs)
        }.getOrDefault(emptyList())
        return salida
            .filter { it.isDirectPlayable && it.url != server.url }
            .distinctBy { it.url }
            .sortedByDescending { rangoCalidad(it.url) }
    }

    /** 360p < 480p < 720p < 1080p < 4K. Sirve para ordenar y para saber si ya está lo mejor. */
    private fun rangoCalidad(url: String): Int = when (StreamUrlUtils.detectQuality(url)) {
        "4K" -> 5
        "1080p" -> 4
        "720p" -> 3
        "480p" -> 2
        "360p" -> 1
        "240p" -> 0
        else -> -1
    }

    private fun mejorRango(capturas: List<WebViewFetcher.CapturaVideo>): Int =
        capturas.maxOfOrNull { rangoCalidad(it.url) } ?: -1

    /** Un servidor: planilla → extractor propio → captura con WebView → embed. */
    private suspend fun resolverUnServidor(
        server: VideoServer,
        pageUrl: String,
        capturasHechas: java.util.concurrent.atomic.AtomicInteger
    ): List<VideoServer> {
        if (server.isDirectPlayable) return listOf(server)

        // 0) Resolver escrito en el JSON del módulo activo (campo "resolvers").
        intentarSeguro {
            modules.filter { it.enabled && it.moduleType == ModuleType.SPEC }.take(1)
                .mapNotNull { config -> providerFor(config) as? SpecProvider }
                .firstOrNull()
                ?.resolverConPlanilla(server)
                .orEmpty()
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

        // 1) Resolvers de la planilla o del usuario.
        intentarSeguro {
            resolverFor(server.url)?.let { resolver ->
                kotlinx.coroutines.withTimeoutOrNull(20_000L) {
                    runResolver(resolver, server, pageUrl)
                }.orEmpty()
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

        // 2) Extractores propios (incluye los de MoonGetter para hostings conocidos).
        intentarSeguro {
            kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                hostExtractors.resolve(server, pageUrl)
            }.orEmpty()
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

        // 3) Captura del video real reproduciendo el embed en una WebView oculta.
        if (capturasHechas.get() < MAX_CAPTURAS && capturasHechas.incrementAndGet() <= MAX_CAPTURAS) {
            // Una pasada por vez: dos navegadores ocultos a la vez dejaban la app trabada.
            // Primero el agente de celular (es el que Blogger atiende más rápido) y después
            // el de escritorio, pero sólo si todavía no se consiguió la mejor calidad.
            val capturados = mutableListOf<WebViewFetcher.CapturaVideo>()
            val pasadas = listOf(
                WebViewFetcher.AGENTE_MOVIL to 9_000L,
                WebViewFetcher.AGENTE_ESCRITORIO to 8_000L
            )
            for ((agente, espera) in pasadas) {
                if (capturados.isNotEmpty() && mejorRango(capturados) >= RANGO_720) break
                capturados += intentarSeguro {
                    kotlinx.coroutines.withTimeoutOrNull(espera + 8_000L) {
                        WebViewFetcher(appContext)
                            .capturarStreams(server.url, espera, agente, pageUrl)
                    }.orEmpty()
                }.getOrDefault(emptyList())
            }
            // Los anuncios también se sirven como `.mp4`: sólo se aceptan capturas creíbles.
            // Una entrada por calidad (360p, 720p…), de mejor a peor: así el reproductor
            // ofrece elegir la calidad, que es lo que tiene el player del sitio.
            val utiles = capturados
                .filter { captura -> FiltroServidores.capturaCreible(server.url, captura.url) }
                .distinctBy { StreamUrlUtils.detectQuality(it.url) }
                .sortedByDescending { rangoCalidad(it.url) }
            if (utiles.isNotEmpty()) {
                return utiles.take(4).map { captura ->
                    VideoServer(
                        name = server.name.ifBlank { "Video" },
                        url = captura.url,
                        quality = StreamUrlUtils.detectQuality(captura.url),
                        streamType = StreamUrlUtils.detectStreamType(captura.url),
                        // Se reenvían las cabeceras del navegador tal cual: sin la cookie
                        // de sesión el CDN responde 403 aunque el enlace sea correcto.
                        headers = captura.headers.ifEmpty {
                            mapOf(
                                "Referer" to captura.referer,
                                "User-Agent" to captura.userAgent
                            )
                        }
                    )
                }
            }
        }

        // 4) Sin enlace directo: se conserva el embed (WebView interna).
        return listOf(server)
    }

    /** Busca en todos los módulos de planilla activos. */
    suspend fun searchSpecModules(query: String): List<MediaItem> {
        if (query.isBlank()) return emptyList()
        val active = modules.filter { it.enabled && it.moduleType == ModuleType.SPEC }.take(1)
        if (active.isEmpty()) return emptyList()
        val results = mutableListOf<MediaItem>()
        for (config in active) {
            val provider = providerFor(config) as? SpecProvider ?: continue
            intentarSeguro { provider.search(query) }.getOrDefault(emptyList()).forEach { results += it }
        }
        return results.distinctBy { it.url }
    }

    /** Catálogo en memoria: cambiar de pestaña no vuelve a pedir todo al sitio. */
    private var cacheCatalogo: List<CatalogSection> = emptyList()
    private var cacheCatalogoMomento: Long = 0L

    suspend fun loadAllCatalogs(force: Boolean = false): List<CatalogSection> {
        val ahora = System.currentTimeMillis()
        if (!force && cacheCatalogo.isNotEmpty() && ahora - cacheCatalogoMomento < TTL_CATALOGO_MS) {
            return cacheCatalogo
        }
        val secciones = cargarTodosLosCatalogos()
        cacheCatalogo = secciones
        cacheCatalogoMomento = System.currentTimeMillis()
        return secciones
    }

    /** Descarta el catálogo cacheado (al agregar o quitar módulos). */
    fun invalidarCatalogo() {
        cacheCatalogo = emptyList()
        cacheCatalogoMomento = 0L
    }

    private suspend fun cargarTodosLosCatalogos(): List<CatalogSection> = coroutineScope {
        // Si hay planillas JSON activas, Inicio se llena sólo con ellas.
        // Aunque haya quedado algo guardado de antes, se usa un solo módulo: el activo.
        val enabled = modules.filter { it.enabled }.take(1)
        val active = if (enabled.any { it.moduleType == ModuleType.SPEC }) {
            enabled.filter { it.moduleType == ModuleType.SPEC }
        } else {
            enabled
        }
        active.map { config ->
            async {
                intentarSeguro {
                    getProvider(config.id).loadCatalog()
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
    }

    companion object {
        /** Tiempo máximo que se hace esperar al usuario al tocar un servidor. */
        const val LIMITE_RESOLVER_UNO_MS = 30_000L
        private const val KEY_RESOLVERS = "video_resolvers_json"

        /** Tope de extracciones por hosting en una misma página, para no demorar la ficha. */
        private const val MAX_EXTRACTORES = 4

        /** Intentos de captura con WebView por extracción (cada uno tarda unos segundos). */
        private const val MAX_CAPTURAS = 3

        /** Rango de 720p: si la captura lo alcanza, no hace falta seguir probando agentes. */
        private const val RANGO_720 = 3

        /** Id del catálogo demo que traían las versiones viejas (se limpia al cargar). */
        private const val ID_DEMO_VIEJO = "demo_public"

        /** Cuánto vale el catálogo en memoria (5 minutos). */
        private const val TTL_CATALOGO_MS = 5 * 60 * 1000L
    }
}
