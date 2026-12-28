package com.streammodular.app.spec

import com.streammodular.app.model.CatalogSection
import com.streammodular.app.model.Episode
import com.streammodular.app.model.MediaItem
import com.streammodular.app.model.MediaType
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.network.HttpClient
import com.streammodular.app.network.HttpResponseData
import com.streammodular.app.scanner.StreamUrlUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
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

    /**
     * Renderizador opcional con JavaScript (WebView oculta). La app lo conecta al arrancar;
     * en los tests queda en null y todo sigue funcionando con el HTML plano.
     */
    var renderizadorJs: (suspend (String, Boolean) -> String?)? = null

    /** HTML con el JavaScript de la página ya ejecutado, o "" si no se pudo. */
    suspend fun fetchRenderizado(url: String, interactuar: Boolean = false): String {
        val hook = renderizadorJs ?: return ""
        // Tope propio: aunque la WebView se quede colgada, la ficha sigue.
        return withTimeoutOrNull(if (interactuar) 28_000L else 20_000L) {
            runCatching { hook(url, interactuar) ?: "" }.getOrDefault("")
        } ?: ""
    }

    suspend fun fetch(url: String, headers: Map<String, String> = emptyMap()): String =
        fetchReport(url, headers).body

    /** Igual que [fetch] pero conserva el código HTTP y el tamaño de la respuesta. */
    suspend fun fetchReport(url: String, headers: Map<String, String> = emptyMap()): HttpResponseData {
        val first = runCatching { httpClient.fetchText(url, headers) }.getOrNull()
        if (first != null && first.statusCode in 200..399 && first.body.length > 800) return first
        // Segundo intento con navegador de escritorio: algunos sitios bloquean el UA móvil.
        val retryHeaders = headers + mapOf(
            "User-Agent" to DESKTOP_USER_AGENT,
            "Accept-Language" to "es-MX,es;q=0.9,en;q=0.8"
        )
        val second = runCatching { httpClient.fetchText(url, retryHeaders) }.getOrNull()
        return when {
            second != null && second.body.length > (first?.body?.length ?: 0) -> second
            first != null -> first
            else -> HttpResponseData(url, 0, "", "")
        }
    }

    suspend fun loadCatalog(spec: SpecModule): List<CatalogSection> {
        val cache = mutableMapOf<String, String>()

        suspend fun load(path: String): String {
            if (path.isBlank()) return ""
            cache[path]?.let { return it }
            val url = spec.absolute(path)
            var body = fetch(url, mapOf("Referer" to spec.baseUrl))
            // Los sitios que dibujan el catálogo con JavaScript sólo tienen sentido renderizados.
            if (parseCatalog(spec, url, body, MediaType.SERIES).isEmpty()) {
                val renderizado = fetchRenderizado(url)
                if (renderizado.isNotBlank() && parseCatalog(spec, url, renderizado, MediaType.SERIES).isNotEmpty()) {
                    body = renderizado
                }
            }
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
        var html = fetch(url, mapOf("Referer" to spec.baseUrl))
        if (html.isBlank()) return emptyList()
        // Algunos buscadores contestan JSON (el autocompletado del sitio) en vez de HTML.
        val recortado = html.trimStart()
        if (recortado.startsWith("[") || recortado.startsWith("{")) {
            val delJson = itemsDesdeJson(html, url, MediaType.SERIES)
            if (delJson.isNotEmpty()) return delJson
        }
        val cardSelector = spec.buscador.tarjeta.ifBlank { spec.inicio.tarjeta }
        if (parseCatalog(spec, url, html, MediaType.MOVIE, cardSelector).isEmpty()) {
            val renderizado = fetchRenderizado(url)
            if (renderizado.isNotBlank()) html = renderizado
        }
        return parseCatalog(spec, url, html, MediaType.MOVIE, cardSelector)
    }

    /**
     * Resultados de búsqueda que llegan en JSON: se buscan los objetos que tengan un título y
     * una dirección. Los nombres de las claves cambian en cada sitio, así que se prueban las
     * habituales y se recorre el árbol entero (las listas suelen venir anidadas).
     */
    fun itemsDesdeJson(cuerpo: String, pageUrl: String, tipo: MediaType): List<MediaItem> {
        val raiz = runCatching { json.parseToJsonElement(cuerpo) }.getOrNull() ?: return emptyList()
        val salida = mutableListOf<MediaItem>()

        fun recorrer(elemento: JsonElement, profundidad: Int) {
            if (profundidad > 6) return
            when (elemento) {
                is JsonArray -> elemento.forEach { recorrer(it, profundidad + 1) }
                is JsonObject -> {
                    val titulo = elemento.stringOf("title", "name", "titulo", "nombre", "text")
                        ?.trim().orEmpty()
                    val enlace = elemento.stringOf("url", "link", "href", "slug", "enlace", "uri")
                        ?.trim().orEmpty()
                    if (titulo.length > 1 && enlace.isNotBlank()) {
                        val absoluto = when {
                            enlace.startsWith("http") -> enlace
                            enlace.startsWith("/") -> StreamUrlUtils.resolveUrl(pageUrl, enlace)
                            else -> StreamUrlUtils.resolveUrl(pageUrl, "/$enlace")
                        }
                        if (!absoluto.isNullOrBlank() && absoluto.startsWith("http")) {
                            val poster = elemento.stringOf("image", "poster", "img", "thumbnail", "cover", "portada")
                            salida += MediaItem(
                                id = absoluto.hashCode().toString(),
                                title = limpiarTitulo(titulo),
                                url = absoluto,
                                posterUrl = poster?.let { StreamUrlUtils.resolveUrl(pageUrl, it) },
                                type = tipo,
                                providerId = ""
                            )
                        }
                    }
                    elemento.values.forEach { recorrer(it, profundidad + 1) }
                }
                else -> Unit
            }
        }

        recorrer(raiz, 0)
        return salida.distinctBy { it.url }.take(60)
    }

    suspend fun loadDetails(spec: SpecModule, pageUrl: String): MediaItem {
        val report = fetchReport(pageUrl, mapOf("Referer" to spec.baseUrl))
        var html = report.body
        val fallas = mutableListOf<String>()

        var fromHtml = runCatching { parseDetails(spec, pageUrl, html) }.getOrElse { t ->
            fallas += "ficha parcial (${t::class.simpleName})"
            MediaItem(
                id = pageUrl.hashCode().toString(),
                title = pageUrl.substringAfterLast('/').replace('-', ' ').replaceFirstChar { it.uppercase() },
                url = pageUrl,
                providerId = ""
            )
        }
        var episodes = runCatching {
            (when (spec.capitulos.tipoNormalizado) {
                "endpoint" -> loadEpisodesFromEndpoint(spec, pageUrl, html)
                else -> fromHtml.episodes
            }).ifEmpty {
                // Sin urlPatron no se pueden armar los enlaces (/ver/…): se prueban patrones típicos.
                probeEpisodeTemplate(spec, pageUrl, html)
            }
        }.getOrElse { t ->
            fallas += "capítulos (${t::class.simpleName})"
            fromHtml.episodes
        }
        var servers = runCatching {
            when (spec.servidores.tipoNormalizado) {
                "endpoint" -> loadServersFromEndpoint(spec, pageUrl)
                else -> fromHtml.servers
            }
        }.getOrElse { t ->
            fallas += "servidores (${t::class.simpleName})"
            fromHtml.servers
        }
        // Página dibujada con JavaScript (AnimeFLV y clones): se renderiza y se vuelve a leer.
        if (servers.isEmpty() && episodes.isEmpty()) {
            val renderizado = fetchRenderizado(pageUrl, interactuar = true)
            if (renderizado.isNotBlank() && renderizado.length > html.length / 2) {
                html = renderizado
                fromHtml = runCatching { parseDetails(spec, pageUrl, renderizado) }
                    .getOrElse { fromHtml }
                episodes = fromHtml.episodes.ifEmpty {
                    runCatching { probeEpisodeTemplate(spec, pageUrl, renderizado) }.getOrDefault(emptyList())
                }
                servers = fromHtml.servers
                if (episodes.isNotEmpty() || servers.isNotEmpty()) {
                    fallas += "página renderizada con JavaScript"
                }
            }
        }
        if (servers.isEmpty() && episodes.isEmpty()) {
            // Películas: la ficha solo tiene un botón "Ver"; los servidores están en esa página.
            val watchUrl = findWatchUrl(pageUrl, html)
            if (watchUrl != null) {
                val watchHtml = fetch(watchUrl, mapOf("Referer" to pageUrl))
                if (watchHtml.isNotBlank()) {
                    servers = parseServers(spec, watchUrl, watchHtml)
                }
            }
        }
        val merged = fromHtml.copy(
            episodes = episodes.ifEmpty { fromHtml.episodes },
            servers = servers.ifEmpty { fromHtml.servers },
            totalEpisodes = maxOf(episodes.size, fromHtml.totalEpisodes ?: 0).takeIf { it > 0 }
        )
        val detalle = diagnosticOf(report, merged)
        return merged.copy(
            diagnostic = if (fallas.isEmpty()) detalle else "${fallas.joinToString(", ")} · $detalle"
        )
    }

    /** Quita los adornos SEO de los títulos: "Ver Anime X Online Gratis" → "X". */
    fun limpiarTitulo(texto: String): String {
        var limpio = texto.trim()
        if (limpio.isBlank()) return limpio
        limpio = limpio.replace(Regex("""(?i)\s*[|✔]\s*animeflv.*$"""), "")
        val prefijos = listOf(
            "Ver Anime ", "Ver Película ", "Ver Pelicula ", "Ver Serie ", "Ver ", "Anime ",
            "Película ", "Pelicula ", "Serie "
        )
        var cambiado = true
        while (cambiado) {
            cambiado = false
            for (prefijo in prefijos) {
                if (limpio.startsWith(prefijo, ignoreCase = true) && limpio.length > prefijo.length + 2) {
                    limpio = limpio.substring(prefijo.length)
                    cambiado = true
                }
            }
        }
        val sufijos = listOf(
            " Online Gratis", " Online HD", " Online", " gratis", " Sub Español", " sub español",
            " Español Latino", " en HD", " HD"
        )
        cambiado = true
        while (cambiado) {
            cambiado = false
            for (sufijo in sufijos) {
                if (limpio.endsWith(sufijo, ignoreCase = true) && limpio.length > sufijo.length + 2) {
                    limpio = limpio.dropLast(sufijo.length)
                    cambiado = true
                }
            }
        }
        return limpio.trim().trimEnd(':', '-', '|', '·')
    }

    /** Quita el relleno SEO de la sinopsis ("ver online X en HD, ver lista de capitulos…"). */
    fun limpiarSinopsis(texto: String): String {
        var limpio = texto.trim()
        if (limpio.length < 40) return limpio
        val ruido = listOf("ver online", "ver episodios", "lista de capitulos", "lista de capítulos", "online en")
        val tieneRuido = ruido.count { limpio.lowercase().contains(it) } >= 2
        if (!tieneRuido) return limpio
        // Corta justo después de "online en <dominio>." y deja la sinopsis real.
        val corte = Regex("""(?i)online\s+en\s+[a-z0-9.\-]+\s*[.:]?\s*""").find(limpio)
        if (corte != null) {
            val resto = limpio.substring(corte.range.last + 1).trim()
            if (resto.length >= 40) limpio = resto
        }
        if (limpio.lowercase().startsWith("ver online")) {
            val punto = limpio.indexOf(". ")
            if (punto in 1 until limpio.length - 40) limpio = limpio.substring(punto + 2)
        }
        return limpio.trim()
    }

    /** Resumen técnico de la lectura, para saber por qué una ficha sale vacía. */
    private fun diagnosticOf(report: HttpResponseData, media: MediaItem): String {
        val kb = report.body.length / 1024
        val texto = report.body.lowercase()
        val partes = mutableListOf(
            "HTTP ${report.statusCode}",
            if (report.body.isBlank()) "sin respuesta" else "$kb KB"
        )
        if (texto.contains("just a moment") || texto.contains("cf-chl") || report.statusCode == 503) {
            partes += "bloqueo Cloudflare"
        } else if (texto.contains("enable javascript") || texto.contains("activa javascript") ||
            texto.contains("enablejs") || report.body.length in 1..800
        ) {
            partes += "pide JavaScript"
        }
        val enlaces = runCatching { Jsoup.parse(report.body).select("a[href]").size }.getOrDefault(0)
        partes += "$enlaces enlaces"
        partes += "${media.episodes.size} capítulos"
        partes += "${media.servers.size} servidores"
        if (media.description == null) partes += "sin sinopsis"
        if (media.description == null && media.episodes.isEmpty() && media.servers.isEmpty()) {
            // Nada se pudo leer: se muestra qué llegó realmente para diagnosticar bloqueos.
            val muestra = report.body
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(120)
            partes += if (muestra.isBlank()) "respuesta vacía" else "inicio: «$muestra»"
        }
        partes += report.url.removePrefix("https://").removePrefix("http://").take(60)
        return partes.joinToString(" · ")
    }

    suspend fun loadServers(spec: SpecModule, pageUrl: String): List<VideoServer> {
        val report = fetchReport(pageUrl, mapOf("Referer" to spec.baseUrl))
        val html = report.body
        val pasos = mutableListOf<String>()

        // Primero la vía propia de estos sitios: lista en data-dwn / [encrypt] y API interna ./flv.
        // Es una sola pasada: si dibuja la página, no se vuelve a dibujar más abajo.
        val deLaPlantilla = runCatching { serversDelSitio(spec, pageUrl, html) }.getOrDefault(emptyList())
        pasos += "plantilla del sitio: ${deLaPlantilla.size}"
        if (deLaPlantilla.isNotEmpty()) return cerrar(spec, pageUrl, report, pasos, deLaPlantilla)

        var raw = when (spec.servidores.tipoNormalizado) {
            "endpoint" -> loadServersFromEndpoint(spec, pageUrl)
            else -> parseServers(spec, pageUrl, html)
        }
        pasos += "planilla (${spec.servidores.tipoNormalizado}): ${raw.size}"
        fun sirveLaLista(lista: List<VideoServer>) =
            lista.isNotEmpty() && !(lista.size == 1 && lista.first().url == pageUrl)

        // La lista real puede llegar por JavaScript: se dibuja la página una vez y se relee.
        if (!sirveLaLista(raw)) {
            val renderizado = fetchRenderizado(pageUrl, interactuar = true)
            pasos += if (renderizado.isBlank()) {
                "página dibujada: no respondió"
            } else {
                "página dibujada: ${renderizado.length / 1024} KB"
            }
            if (renderizado.isNotBlank()) {
                val dibujada = parseServers(spec, pageUrl, renderizado)
                pasos += "planilla sobre lo dibujado: ${dibujada.size}"
                if (sirveLaLista(dibujada)) {
                    raw = dibujada
                } else {
                    val delSitioDibujado = runCatching {
                        serversDelSitio(spec, pageUrl, renderizado, dibujar = false)
                    }.getOrDefault(emptyList())
                    pasos += "plantilla sobre lo dibujado: ${delSitioDibujado.size}"
                    if (sirveLaLista(delSitioDibujado)) raw = delSitioDibujado
                }
            }
        }

        // El motivo del fallo se deja a la vista en el nombre del respaldo.
        val kb = report.body.length / 1024
        val nota = if (report.body.isBlank()) {
            "sin respuesta (HTTP ${report.statusCode})"
        } else {
            "HTTP ${report.statusCode} · $kb KB"
        }
        raw = when {
            raw.isEmpty() -> listOf(
                VideoServer(
                    name = "Reproductor del sitio · $nota",
                    url = pageUrl,
                    streamType = StreamType.EMBED,
                    headers = mapOf("Referer" to spec.baseUrl)
                )
            )
            raw.size == 1 && raw.first().url == pageUrl ->
                listOf(raw.first().copy(name = "Reproductor del sitio · $nota"))
            else -> raw
        }
        return cerrar(spec, pageUrl, report, pasos, raw)
    }

    /** Limpia la lista, la resuelve y deja el diagnóstico de lo que pasó. */
    private suspend fun cerrar(
        spec: SpecModule,
        pageUrl: String,
        report: HttpResponseData,
        pasos: List<String>,
        servidores: List<VideoServer>
    ): List<VideoServer> {
        val limpios = com.streammodular.app.extractor.FiltroServidores.limpiar(servidores)
        val resueltos = com.streammodular.app.extractor.FiltroServidores.limpiar(
            runCatching { resolveServers(spec, limpios) }.getOrDefault(limpios),
            maximo = 20
        )
        val informe = buildString {
            append("Sitio: ").append(spec.baseUrl).append('\n')
            append("Página: ").append(pageUrl).append('\n')
            append("HTTP ").append(report.statusCode)
                .append(" · ").append(report.body.length / 1024).append(" KB\n")
            append(pasos.joinToString("\n")).append('\n')
            append("descartados por basura: ").append(servidores.size - limpios.size).append('\n')
            append("servidores finales: ").append(resueltos.size).append('\n')
            resueltos.take(8).forEach { server ->
                append(" · ").append(server.name)
                    .append(" [").append(server.streamType.name).append("] ")
                    .append(server.url.take(110)).append('\n')
            }
        }
        Diagnostico.anotar(informe)
        return resueltos
    }

    /**
     * Servidores de sitios con plantilla compartida (AnimeFLV.one y clones):
     *  - `data-dwn="[...]"`: lista de enlaces de descarga publicada en el propio HTML.
     *  - `data-encrypt="<hex>"`: el id del capítulo se pide por POST a `./flv` con
     *    `acc=opt&i=<id>` y vuelve una lista `<li encrypt="<hex url>">NOMBRE</li>`.
     * Si el HTML llega vacío o sin esos datos, se rehace con la WebView y se reintenta.
     */
    suspend fun serversDelSitio(
        spec: SpecModule,
        pageUrl: String,
        html: String,
        dibujar: Boolean = true
    ): List<VideoServer> {
        val salida = linkedMapOf<String, VideoServer>()
        fun agregar(lista: List<VideoServer>) {
            lista.forEach { if (it.url.isNotBlank()) salida[it.url] = it }
        }
        suspend fun leer(fuente: String) {
            agregar(serversDesdeEncrypt(pageUrl, fuente))
            agregar(serversDesdeDataDwn(pageUrl, fuente))
            tokenDeCapitulo(fuente)?.let { agregar(pedirServidoresDeLaApi(spec, pageUrl, it)) }
        }

        var fuente = html
        leer(fuente)

        // Estos sitios sueltan la lista de servidores con JavaScript: si el HTML crudo no
        // traía nada, se dibuja la página una vez y se vuelve a leer (incluidos los
        // `<li encrypt="…">`, que es la lista real del reproductor).
        if (salida.isEmpty() && dibujar && parecePlantillaFlv(spec, html)) {
            val renderizado = fetchRenderizado(pageUrl)
            if (renderizado.isNotBlank()) {
                fuente = renderizado
                leer(fuente)
            }
        }
        return salida.values.filter { esServidorDeVideo(it.url, pageUrl) }
    }

    /**
     * ¿La página es de la familia AnimeFLV (y clones)? Ahí los servidores los escribe el
     * JavaScript del capítulo; sin dibujar la página no hay lista.
     * Las planillas que publican los servidores en su JS (TioAnime y similares) no pasan
     * por acá, así que no pagan el costo de la WebView.
     */
    fun parecePlantillaFlv(spec: SpecModule, html: String): Boolean {
        if (html.isBlank()) return true
        if (html.contains("data-dwn", true) || html.contains("data-encrypt", true)) return true
        if (Regex("""class\s*=\s*["'][^"']*\bopt\b""").containsMatchIn(html)) return true
        if (html.contains("epsd(", true) || html.contains("var eps", true)) return true
        if (Regex("""\.post\(\s*['"]\.?/?flv""", RegexOption.IGNORE_CASE).containsMatchIn(html)) return true
        val planilla = (spec.servidores.selector + " " + spec.servidores.endpoint).lowercase()
        return planilla.contains("opt") || planilla.contains("encrypt")
    }

    /**
     * Servidores escondidos en hexadecimal: `<li encrypt="68747470…">FILEMOON 1</li>`
     * (también `data-encrypt` / `data-server`). El mismo atributo en el contenedor
     * guarda el id del capítulo, así que sólo se acepta lo que decodifica a una URL.
     */
    fun serversDesdeEncrypt(pageUrl: String, html: String): List<VideoServer> {
        if (html.isBlank()) return emptyList()
        val salida = mutableListOf<VideoServer>()
        val conAtributo: List<Element> = runCatching {
            Jsoup.parse(html, pageUrl).select("[encrypt], [data-encrypt], [data-server]").toList()
        }.getOrDefault(emptyList())
        for (elemento in conAtributo) {
            val candidatos = mutableListOf<String>()
            for (atributo in listOf("encrypt", "data-encrypt", "data-server")) {
                val valor = elemento.attr(atributo).trim()
                if (valor.isNotEmpty()) candidatos += valor
            }
            elemento.selectFirst("a[href]")?.attr("href")?.trim()?.let { candidatos += it }
            for (candidato in candidatos) {
                val decodificado = hexATexto(candidato) ?: candidato
                val limpio = decodificado.replace("\\/", "/").trim()
                if (!limpio.startsWith("http")) continue
                val nombre = elemento.text().trim()
                    .substringBefore(" opción").substringBefore(" opcion").trim()
                    .ifBlank { nombreDeHost(limpio) }
                val reproducible = urlDeReproduccion(limpio)
                buildServer(nombre, reproducible, pageUrl)?.let { salida += it }
            }
        }
        return salida.distinctBy { it.url }
    }

    /** Id del capítulo escondido en `data-encrypt` (viene en hexadecimal). */
    fun tokenDeCapitulo(html: String): String? {
        if (html.isBlank()) return null
        val hex = Regex("""data-encrypt\s*=\s*["']([0-9a-fA-F]{2,64})["']""")
            .find(html)?.groupValues?.getOrNull(1) ?: return null
        return hexATexto(hex) ?: hex
    }

    /** Pide la lista real de servidores a la API interna del sitio. */
    private suspend fun pedirServidoresDeLaApi(
        spec: SpecModule,
        pageUrl: String,
        id: String
    ): List<VideoServer> {
        val base = spec.baseUrl.trimEnd('/')
        val endpoints = listOf("$base/flv", urlDeLaPagina(pageUrl))
        for (endpoint in endpoints) {
            val respuesta = runCatching {
                httpClient.postForm(
                    endpoint,
                    mapOf("acc" to "opt", "i" to id),
                    mapOf(
                        "Referer" to pageUrl,
                        "Origin" to base,
                        "Accept" to "text/html, */*; q=0.01"
                    )
                ).body
            }.getOrDefault("")
            if (respuesta.isBlank()) continue
            val lista = parseServidoresPlantilla(pageUrl, respuesta)
            if (lista.isNotEmpty()) return lista
        }
        return emptyList()
    }

    /** Lee `<li encrypt="hex">NOMBRE</li>` (o el mismo HTML dentro de un JSON). */
    fun parseServidoresPlantilla(pageUrl: String, respuesta: String): List<VideoServer> {
        if (respuesta.isBlank()) return emptyList()
        val cuerpo = runCatching {
            val elemento = json.parseToJsonElement(respuesta)
            val objeto = elemento as? JsonObject ?: return@runCatching respuesta
            (objeto["html"] as? JsonPrimitive)?.contentOrNull
                ?: (objeto["data"] as? JsonPrimitive)?.contentOrNull
                ?: respuesta
        }.getOrDefault(respuesta)
        val doc = Jsoup.parse(cuerpo, pageUrl)
        val salida = mutableListOf<VideoServer>()
        for (elemento in doc.select("[encrypt]")) {
            val codigo = elemento.attr("encrypt").trim()
            val url = hexATexto(codigo) ?: continue
            if (!url.startsWith("http")) continue
            val nombre = elemento.text().trim().substringBefore("opción").substringBefore("opcion")
                .trim().ifBlank { nombreDeHost(url) }
            buildServer(nombre, url, pageUrl)?.let { salida += it }
        }
        return salida.distinctBy { it.url }
    }

    /**
     * Enlaces publicados en atributos `data-*` con lista de URLs (p. ej. `data-dwn`).
     * Se lee por texto plano, sin parsear JSON: es el dato más frágil de estos sitios.
     */
    fun serversDesdeDataDwn(pageUrl: String, html: String): List<VideoServer> {
        if (html.isBlank()) return emptyList()
        val salida = mutableListOf<VideoServer>()

        // 1) Cualquier atributo data-* que traiga URLs (escapadas con \/ o no).
        for (atributo in Regex("""data-[a-zA-Z0-9_-]+\s*=\s*"([^"]*http[^"]*)"""")
            .findAll(html)) {
            val contenido = atributo.groupValues.getOrNull(1).orEmpty()
                .replace("&quot;", "\"")
                .replace("&#34;", "\"")
                .replace("\\/", "/")
            for (url in Regex("""https?://[^"'\s,<>]+""").findAll(contenido)) {
                if (!esServidorDeVideo(url.value, pageUrl)) continue
                val reproducible = urlDeReproduccion(url.value)
                buildServer(nombreDeHost(reproducible), reproducible, pageUrl)?.let { salida += it }
            }
        }
        if (salida.isNotEmpty()) return salida.distinctBy { it.url }

        // 2) Respaldo: el atributo data-dwn tal cual, aunque el sitio lo escape distinto.
        val bloque = Regex("""data-dwn\s*=\s*"([^"]*)"""")
            .find(html)?.groupValues?.getOrNull(1)
            ?: return emptyList()
        val limpio = bloque.replace("&quot;", "\"").replace("&#34;", "\"").replace("\\/", "/")
        return Regex("""https?://[^"'\s,<>]+""").findAll(limpio)
            .map { it.value }
            .filter { esServidorDeVideo(it, pageUrl) }
            .map { urlDeReproduccion(it) }
            .distinct()
            .mapNotNull { buildServer(nombreDeHost(it), it, pageUrl) }
            .toList()
    }

    /** Extensiones que nunca son un reproductor (imágenes, estilos, scripts…). */
    private val EXTENSIONES_NO_VIDEO = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "svg", "ico", "bmp", "css", "js",
        "woff", "woff2", "ttf", "eot", "json", "xml", "txt", "map"
    )

    /**
     * Descarta lo que no es un servidor de video: imágenes del propio sitio (VWW, cdn…),
     * CSS, scripts y enlaces internos que no son de reproducción.
     */
    fun esServidorDeVideo(url: String, pageUrl: String): Boolean {
        if (!url.startsWith("http")) return false
        val extension = url.substringBefore('?').substringBefore('#')
            .substringAfterLast('.', "").lowercase()
        if (extension in EXTENSIONES_NO_VIDEO) return false
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        val hostPagina = runCatching { java.net.URI(pageUrl).host.orEmpty().lowercase() }
            .getOrDefault("")
        if (host.isBlank()) return false
        val mismoSitio = hostPagina.isNotBlank() &&
            (host == hostPagina || host.endsWith(".$hostPagina") || hostPagina.endsWith(".$host"))
        if (!mismoSitio) return true
        val ruta = url.substringAfter(host, "").lowercase()
        if (ruta.contains("/cdn/") || ruta.contains("/img/") || ruta.contains("/css/")) return false
        return listOf("/ver/", "/e/", "/embed/", "/player/", "/v/", "/f/", "/d/")
            .any { ruta.contains(it) }
    }

    /**
     * Los enlaces de "Descargar" de estos sitios apuntan a la página de descarga
     * (`/d/`, `/f/`); para reproducir hay que usar la del reproductor (`/e/`).
     */
    fun urlDeReproduccion(url: String): String {
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        if (host.isBlank()) return url
        return when {
            host.contains("mp4upload") -> {
                if (url.contains("/embed-")) {
                    url
                } else {
                    val codigo = url.substringAfterLast('/').substringBefore('.').substringBefore('?')
                    if (codigo.isBlank()) url else "https://www.mp4upload.com/embed-$codigo.html"
                }
            }
            host.contains("dood") || host.contains("ds2play") || host.contains("d000d") ||
                host.contains("byse") || host.contains("filemoon") || host.contains("dhcplay") ||
                host.contains("streamwish") || host.contains("movearnpre") || host.contains("vidhide") ||
                host.contains("luluvdo") || host.contains("lulustream") || host.contains("mixdrop") ||
                host.contains("voe") ->
                url.replace("/d/", "/e/").replace("/f/", "/e/")
            else -> url
        }
    }

    /** Nombre legible del hosting a partir de su dominio. */
    fun nombreDeHost(url: String): String {
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        val alias = listOf(
            "bysesukior" to "Filemoon", "byse" to "Filemoon", "filemoon" to "Filemoon",
            "dhcplay" to "StreamWish", "streamwish" to "StreamWish", "movearnpre" to "Vidhide",
            "vidhide" to "Vidhide", "luluvdo" to "Lulustream", "lulustream" to "Lulustream",
            "listeamed" to "Vidguard", "vidguard" to "Vidguard", "rpmvip" to "RpmShare",
            "doodstream" to "Doodstream", "voe.sx" to "Voe", "mixdrop" to "Mixdrop",
            "mp4upload" to "Mp4upload", "uqload" to "Uqload", "streamtape" to "Streamtape",
            "savefiles" to "SaveFiles", "hexload" to "Hexload", "1cloudfile" to "1CloudFile"
        )
        alias.firstOrNull { host.contains(it.first) }?.let { return it.second }
        return host.substringBefore('.').replaceFirstChar { it.uppercase() }.ifBlank { "Servidor" }
    }

    /** "373339342d31" → "7394-1" (así esconden el id del capítulo). */
    fun hexATexto(hex: String): String? {
        val limpio = hex.trim()
        if (limpio.length < 2 || limpio.length % 2 != 0) return null
        if (!limpio.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) return null
        val salida = StringBuilder()
        var i = 0
        while (i < limpio.length) {
            val valor = limpio.substring(i, i + 2).toInt(16)
            salida.append(valor.toChar())
            i += 2
        }
        val texto = salida.toString()
        if (texto.any { it.code < 32 || it.code > 126 }) return null
        return texto
    }

    private fun urlDeLaPagina(pageUrl: String): String {
        val limpio = pageUrl.substringBefore('?').substringBefore('#')
        val base = limpio.substringBeforeLast('/', "")
        return if (base.isEmpty()) limpio else base + "/flv"
    }

    /** Aplica los resolvers de la planilla a cada servidor embed. */
    suspend fun resolveServers(spec: SpecModule, servers: List<VideoServer>): List<VideoServer> {
        if (servers.isEmpty() || spec.resolvers.isEmpty()) return servers

        // Antes se resolvía de a uno: con 9 o 12 servidores la lista tardaba en aparecer.
        // Ahora van todos a la vez y se conserva el orden original de las tarjetas.
        val resueltos = coroutineScope {
            servers.map { server ->
                async {
                    if (server.isDirectPlayable) return@async server
                    val resolver = spec.resolvers.firstOrNull { it.matches(server.url) }
                        ?: return@async server
                    val html = runCatching {
                        fetch(server.url, mapOf("Referer" to server.headers["Referer"].orEmpty()))
                    }.getOrDefault("")
                    val resolved = if (html.isBlank()) null else resolveEmbed(resolver, server.url, html)
                    resolved ?: server
                }
            }.awaitAll()
        }
        return resueltos.distinctBy { it.url }
    }

    /**
     * Aplica **el resolver de la planilla JSON** a un solo servidor. Es el que usa el
     * reproductor al tocar una tarjeta, para que lo que está escrito en el JSON del módulo
     * (`resolvers`) valga también al abrir un capítulo y no sólo en la ficha.
     */
    suspend fun resolverUnServidor(
        spec: SpecModule,
        resolver: SpecResolver,
        server: VideoServer
    ): VideoServer? {
        val referer = server.headers["Referer"].orEmpty().ifBlank { spec.baseUrl }
        val html = fetch(server.url, mapOf("Referer" to referer))
        if (html.isBlank()) return null
        // Muchos players esconden el enlace dentro de JavaScript empaquetado.
        val texto = html + "\n" + com.streammodular.app.extractor.JsUnpacker.unpackAndCombine(html)
        return resolveEmbed(resolver, server.url, texto)?.copy(name = server.name)
    }

    /**
     * Capítulos publicados por la API interna del sitio.
     *
     * Tres casos, todos opcionales para que las planillas viejas sigan igual:
     *  - `metodo: "post"`: el endpoint exige POST con `_token` (JKAnime y clones).
     *  - `token` / `identificador`: se leen del HTML de la ficha con un selector CSS.
     *  - `porPagina` + `{pagina}` + `total` + `lista`: el endpoint devuelve de a tandas y
     *    hay que pedir el resto. Las páginas se piden **en paralelo**, nunca una por una.
     */
    private suspend fun loadEpisodesFromEndpoint(
        spec: SpecModule,
        pageUrl: String,
        htmlEnCache: String = ""
    ): List<Episode> {
        val contrato = spec.capitulos
        val plantilla = contrato.endpoint.trim()
        if (plantilla.isBlank()) return emptyList()

        // El token y el id de la serie viven en la ficha: se reusa el HTML ya descargado.
        var html = htmlEnCache
        if (html.isBlank() && (contrato.token.isNotBlank() || contrato.identificador.isNotBlank())) {
            html = fetch(pageUrl, mapOf("Referer" to spec.baseUrl))
        }
        val token = if (contrato.token.isNotBlank()) valorPorSelector(html, contrato.token) else ""
        val idSerie = if (contrato.identificador.isNotBlank()) {
            valorPorSelector(html, contrato.identificador)
        } else {
            ""
        }
        val referer = pageUrl.ifBlank { spec.baseUrl }

        fun destinoDe(pagina: Int): String {
            var ruta = plantilla
                .replace("{url}", pageUrl)
                .replace("{slug}", slugOf(pageUrl))
                .replace("{id}", idSerie)
            if (ruta.contains("{pagina}")) ruta = ruta.replace("{pagina}", pagina.toString())
            return spec.absolute(ruta)
        }

        suspend fun pedir(pagina: Int): String {
            val destino = destinoDe(pagina)
            val cabeceras = mutableMapOf(
                "Referer" to referer,
                "X-Requested-With" to "XMLHttpRequest"
            )
            // Laravel acepta el token por cabecera además del formulario: con las dos va seguro.
            if (token.isNotBlank()) cabeceras["X-CSRF-TOKEN"] = token
            if (!contrato.usaPost) return fetch(destino, cabeceras)
            val formulario = linkedMapOf<String, String>()
            if (token.isNotBlank()) formulario["_token"] = token
            return runCatching { httpClient.postForm(destino, formulario, cabeceras).body }
                .getOrDefault("")
        }

        var primera = pedir(1)
        var items = episodiosDelJson(primera, contrato.lista)
        // Si el POST no devolvió la lista (token vencido, ruta que sólo acepta GET…), se
        // prueba la misma dirección por GET antes de darse por vencido.
        if (items.isEmpty() && contrato.usaPost) {
            val porGet = fetch(destinoDe(1), mapOf("Referer" to referer))
            if (porGet.isNotBlank()) {
                primera = porGet
                items = episodiosDelJson(porGet, contrato.lista)
            }
        }
        if (items.isEmpty()) return emptyList()

        if (contrato.paginado) {
            val total = totalDelJson(primera, contrato.total)
            val paginas = if (total > 0) {
                (total + contrato.porPagina - 1) / contrato.porPagina
            } else {
                0
            }
            if (paginas > 1) {
                // Tope de seguridad: nunca más de 40 páginas por ficha.
                val resto = coroutineScope {
                    (2..paginas.coerceAtMost(40)).map { numero ->
                        async {
                            runCatching { episodiosDelJson(pedir(numero), contrato.lista) }
                                .getOrDefault(emptyList())
                        }
                    }.awaitAll()
                }
                resto.forEach { items = items + it }
            }
        }

        return items.mapIndexedNotNull { index, item ->
            episodeFrom(item, index, slugOf(pageUrl), contrato.urlPatron, pageUrl, contrato.imagenBase)
        }
            .distinctBy { it.url }
            .sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
    }

    /** Lista de episodios dentro de la respuesta: la clave de la planilla o las de siempre. */
    private fun episodiosDelJson(cuerpo: String, clave: String): List<JsonElement> {
        val element = runCatching { json.parseToJsonElement(cuerpo) }.getOrNull() ?: return emptyList()
        if (element is JsonArray) return element.toList()
        val obj = element as? JsonObject ?: return emptyList()
        val nombres = listOf(clave, "data", "episodes", "capitulos", "items")
            .filter { it.isNotBlank() }
        for (nombre in nombres) {
            val array = obj[nombre] as? JsonArray ?: continue
            return array.toList()
        }
        return emptyList()
    }

    /** Total de episodios que anuncia la respuesta (0 si no lo dice). */
    private fun totalDelJson(cuerpo: String, clave: String): Int {
        val obj = runCatching { json.parseToJsonElement(cuerpo) }.getOrNull() as? JsonObject
            ?: return 0
        for (nombre in listOf(clave, "total", "count", "totales").filter { it.isNotBlank() }) {
            val valor = (obj[nombre] as? JsonPrimitive)?.contentOrNull?.trim() ?: continue
            valor.toIntOrNull()?.let { return it }
        }
        return 0
    }

    /**
     * Lee un dato del HTML con un selector CSS. Se prueban los atributos donde estos sitios
     * guardan el token o el id (`content` del meta, `data-anime`, `data-id`…) y, si no hay
     * ninguno, el texto del elemento.
     */
    fun valorPorSelector(html: String, selector: String): String {
        if (html.isBlank() || selector.isBlank()) return ""
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return ""
        val elemento = runCatching { doc.selectFirst(selector) }.getOrNull() ?: return ""
        for (atributo in listOf("content", "data-anime", "data-id", "data-value", "value", "href")) {
            val valor = elemento.attr(atributo).trim()
            if (valor.isNotBlank()) return valor
        }
        return elemento.text().trim()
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

        val cards = runCatching { doc.select(cardSelector) }.getOrNull() ?: return emptyList()
        val items = mutableListOf<MediaItem>()
        for (card in cards) {
            val anchor = card.selectFirst("a[href]") ?: continue
            val href = StreamUrlUtils.resolveUrl(pageUrl, anchor.attr("href")) ?: continue

            val title = runCatching { card.selectFirst(titleSelector)?.text()?.trim() }
                .getOrNull()?.takeIf { it.isNotBlank() }
                ?: anchor.attr("title").trim().takeIf { it.isNotBlank() }
                ?: anchor.text().trim().takeIf { it.isNotBlank() }
                ?: href.substringAfterLast('/').ifBlank { href }

            val poster = runCatching { card.selectFirst(posterSelector) }.getOrNull()
                ?.let { imageUrl(it) }
                ?.let { StreamUrlUtils.resolveUrl(pageUrl, it) }

            items += MediaItem(
                id = href.hashCode().toString(),
                title = limpiarTitulo(title),
                url = href,
                posterUrl = poster,
                type = refineType(forcedType, href),
                providerId = spec.nombre
            )
        }
        // Si los selectores de la planilla no encontraron ni una tarjeta, se buscan por su
        // forma: Inicio y la búsqueda no pueden quedar vacíos porque el sitio cambió el HTML.
        if (items.isEmpty()) return catalogoAutomatico(pageUrl, html, forcedType)
        return items.distinctBy { it.url }.take(150)
    }

    /**
     * Catálogo de respaldo: reconoce tarjetas por su forma (un enlace que lleva una imagen y
     * un título) sin depender de las clases del sitio. Se descartan las secciones del menú
     * (géneros, estudio, horario, usuario…) para no llenar Inicio de enlaces que no son fichas.
     */
    fun catalogoAutomatico(pageUrl: String, html: String, forcedType: MediaType): List<MediaItem> {
        if (html.isBlank()) return emptyList()
        val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull() ?: return emptyList()
        val descartes = listOf(
            "/genero/", "/generos/", "/studio/", "/temporada/", "/idioma/", "/usuario/",
            "/directorio", "/horario", "/comunidad", "/pedidos", "/aplicacion", "/estrenos",
            "/top/", "/top?", "/buscar", "/ajax/", "/dash/", "/guardado", "/historial",
            "/login", "/notificaciones", "/perfil", "/salir", "/rss", "/contacto", "/dmca"
        )
        val salida = mutableListOf<MediaItem>()
        for (anchor in doc.select("a[href]").take(1500)) {
            val href = anchor.attr("href").trim()
            if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript")) continue
            val url = StreamUrlUtils.resolveUrl(pageUrl, href) ?: continue
            if (!url.startsWith("http")) continue
            val ruta = url.lowercase()
            if (descartes.any { ruta.contains(it) }) continue

            val imagen = anchor.selectFirst("img")
            val fondo = anchor.selectFirst("[data-setbg]")
            val poster = imagen?.let { imageUrl(it) }
                ?: fondo?.attr("data-setbg")?.trim()?.takeIf { it.isNotBlank() }
                ?: imageUrl(anchor)
                ?: continue

            val titulo = imagen?.attr("alt")?.trim().orEmpty()
                .ifBlank { anchor.attr("title").trim() }
                .ifBlank {
                    anchor.selectFirst("h1, h2, h3, h4, h5, h6, .card-title, .title")
                        ?.text()?.trim().orEmpty()
                }
                .ifBlank { anchor.text().trim() }
            if (titulo.length < 2) continue

            salida += MediaItem(
                id = url.hashCode().toString(),
                title = limpiarTitulo(titulo),
                url = url,
                posterUrl = StreamUrlUtils.resolveUrl(pageUrl, poster),
                type = forcedType,
                providerId = ""
            )
        }
        return salida.distinctBy { it.url }.take(150)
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
            ?: doc.selectFirst("img[src*=poster], img[src*=cover], img[src*=portada], .poster img, .cover img, article img")
                ?.let { imageUrl(it) }?.let { StreamUrlUtils.resolveUrl(pageUrl, it) }

        val hints = jsonHints(doc)
        val synopsis = selectFirstNonBlank(doc, spec.ficha.sinopsis)?.text()?.trim()
            ?.takeIf { it.length > 10 }
            ?: hints.descriptions.maxByOrNull { it.length }
            ?: autoSynopsis(doc)

        val genres = selectGenres(doc, spec.ficha.generos)

        val episodes = parseEpisodes(spec, pageUrl, html)
        // En la ficha no se usa el respaldo "reproductor del sitio": eso es para el capítulo.
        val servers = parseServers(spec, pageUrl, html).filterNot { it.url == pageUrl }
        val declaredTotal = maxOf(
            episodes.size,
            countFromText(doc) ?: 0,
            hints.totals.maxOrNull() ?: 0,
            jsEpisodeNumbers(html).size
        ).takeIf { it > 0 }

        return MediaItem(
            id = pageUrl.hashCode().toString(),
            title = limpiarTitulo(title),
            url = pageUrl,
            posterUrl = poster,
            description = synopsis?.let { limpiarSinopsis(it) },
            type = if (episodes.isNotEmpty() || declaredTotal != null) MediaType.SERIES else MediaType.MOVIE,
            genre = genres,
            providerId = spec.nombre,
            totalEpisodes = declaredTotal,
            episodes = episodes,
            servers = servers
        )
    }

    // ---------------------------------------------------------------- capítulos

    fun parseEpisodes(spec: SpecModule, pageUrl: String, html: String): List<Episode> {
        if (html.isBlank()) return emptyList()
        val planned = parseEpisodesPlanned(spec, pageUrl, html)
        if (planned.isNotEmpty()) return normalizarEpisodios(planned, spec, pageUrl)
        // Listas publicadas como `var eps = [["12","1",""], …]` (plantilla de AnimeFLV y clones).
        val desdeScript = episodesDesdeEpsScript(pageUrl, html)
        if (desdeScript.isNotEmpty()) return normalizarEpisodios(desdeScript, spec, pageUrl)
        // Si la planilla no acertó (selectores vacíos o variables distintas), se deduce de la página.
        val auto = autoEpisodes(pageUrl, html)
        if (auto.isNotEmpty()) return normalizarEpisodios(auto, spec, pageUrl)
        // Último recurso: capítulos publicados en los datos embebidos de la página.
        return normalizarEpisodios(
            episodesFromHints(pageUrl, jsonHints(Jsoup.parse(html, pageUrl))),
            spec,
            pageUrl
        )
    }

    /**
     * Deja la lista de capítulos coherente: sin temporadas inventadas, sin repetidos,
     * sólo enlaces que realmente son capítulos y con títulos cortos ("Episodio 5").
     */
    /**
     * Capítulos publicados en el script de la ficha: `var eps = [["12","1",""], ["11","1",""], …]`
     * y la serie en `data-sl="slug"`. La dirección real es `/ver/<slug>-<n>` (más un código si viene).
     * Sin esto la app inventaba direcciones y luego no encontraba servidores en el capítulo.
     */
    fun episodesDesdeEpsScript(pageUrl: String, html: String): List<Episode> {
        if (html.isBlank()) return emptyList()
        val variable = Regex(
            """(?i)var\s+(?:eps|episodes|episodios|capitulos)\s*=\s*(\[[\s\S]{0,40000}?\])\s*;"""
        ).find(html) ?: return emptyList()
        val arreglo = runCatching { json.parseToJsonElement(variable.groupValues[1]) as JsonArray }
            .getOrNull() ?: return emptyList()
        val slug = Regex("""data-sl\s*=\s*["']([^"']+)["']""").find(html)
            ?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
            ?: slugOf(pageUrl)
        if (slug.isBlank()) return emptyList()
        val prefijo = listOf("/ver/", "/episodio/", "/episode/", "/capitulo/")
            .firstOrNull { html.contains(it) } ?: "/ver/"

        val salida = mutableListOf<Episode>()
        var entradasConNumeros = 0
        for (elemento in arreglo) {
            // Sólo [[n, img, cod], …]: los arrays planos ([4,3,2,1]) no dicen cómo se arma la URL.
            val partes = (elemento as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?: continue
            val numero = partes.firstOrNull()?.trim()?.toIntOrNull() ?: continue
            entradasConNumeros++
            val codigo = partes.getOrNull(2)?.trim().orEmpty()
            val ruta = "$prefijo$slug-$numero" + if (codigo.isNotBlank()) "-$codigo" else ""
            val url = absoluteFrom(pageUrl, ruta) ?: continue
            salida += Episode(
                id = url.hashCode().toString(),
                title = "Episodio $numero",
                seasonNumber = 1,
                episodeNumber = numero,
                url = url
            )
        }
        if (entradasConNumeros == 0) return emptyList()
        return salida.distinctBy { it.url }
            .distinctBy { it.episodeNumber }
            .sortedBy { it.episodeNumber }
    }

    private fun normalizarEpisodios(
        lista: List<Episode>,
        spec: SpecModule,
        pageUrl: String
    ): List<Episode> {
        if (lista.isEmpty()) return lista
        val conRutaDeCapitulo = lista.filter { EPISODE_PATH_REGEX.containsMatchIn(it.url) }
        val base = filtrarDeLaSerie(conRutaDeCapitulo.ifEmpty { lista }, pageUrl)
        val sinTemporadas = !spec.temporadas.activa
        return base
            .map { episodio ->
                val numero = episodio.episodeNumber
                episodio.copy(
                    seasonNumber = if (sinTemporadas) 1 else episodio.seasonNumber,
                    title = tituloDeEpisodio(episodio.title, numero)
                )
            }
            .distinctBy { it.url }
            .distinctBy { it.seasonNumber to it.episodeNumber }
            .sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
    }

    /**
     * Deja sólo los capítulos de la serie abierta. La ficha de estos sitios incluye barras
     * laterales ("Animes más vistos", "Últimos episodios") con capítulos de OTRAS series,
     * que antes se colaban en la lista.
     */
    private fun filtrarDeLaSerie(lista: List<Episode>, pageUrl: String): List<Episode> {
        val ruta = pageUrl.substringBefore('?').substringBefore('#').trimEnd('/')
        val slug = ruta.substringAfterLast('/')
        if (slug.length < 3 || slug.all { it.isDigit() }) return lista
        val variantes = listOf(
            slug,
            slug.substringBefore("-temporada"),
            slug.substringBefore("-season"),
            slug.substringBefore("-parte")
        ).map { it.trim().lowercase() }.filter { it.length >= 3 }.distinct()
        val propios = lista.filter { episodio ->
            val url = episodio.url.lowercase()
            variantes.any { url.contains(it) }
        }
        return propios.ifEmpty { lista }
    }

    /**
     * Número real del capítulo: primero la etiqueta ("Episodio 12"), después el final
     * de la dirección (/ver/serie-12) y sólo si no hay datos, la posición en la lista.
     */
    private fun numeroDeEpisodio(url: String, etiqueta: String, porDefecto: Int): Int {
        Regex("""(?i)(?:episodio|cap[ií]tulo|cap|episode|ep)\s*\.?\s*(\d{1,4})\b""")
            .find(etiqueta)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        Regex("""(?:[-_/])(\d{1,4})(?:[^\d]|$)""").findAll(url).lastOrNull()
            ?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return porDefecto
    }

    /** "Dragon Ball Super: BeerusEpisodio 11" → "Episodio 11". */
    private fun tituloDeEpisodio(titulo: String, numero: Int): String {
        val texto = titulo.trim()
        if (texto.isEmpty()) return "Episodio $numero"
        val etiqueta = Regex(
            """(?i)(?:episodio|cap[ií]tulo|episode|cap)\s*\.?\s*0*""" + numero + """\b"""
        ).find(texto)
        if (etiqueta != null) return "Episodio $numero"
        if (texto.length > 60) return "Episodio $numero"
        return texto
    }

    private fun parseEpisodesPlanned(spec: SpecModule, pageUrl: String, html: String): List<Episode> {
        return when (spec.capitulos.tipoNormalizado) {
            "javascript" -> {
                val array = extractJsArray(html, spec.capitulos.variable) ?: return emptyList()
                val slug = slugFromAnimeInfo(html) ?: slugOf(pageUrl)
                array.mapIndexedNotNull { index, item ->
                    episodeFrom(item, index, slug, spec.capitulos.urlPatron, pageUrl)
                }.distinctBy { it.url }
                    .sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
            }
            "dom" -> {
                if (spec.capitulos.enlace.isBlank()) return emptyList()
                val doc = Jsoup.parse(html, pageUrl)
                if (spec.temporadas.activa) {
                    val collected = mutableListOf<Episode>()
                    val blocks = runCatching { doc.select(spec.temporadas.bloque) }.getOrNull()
                        ?: return emptyList()
                    blocks.forEachIndexed { blockIndex, block ->
                        val season = seasonOf(block, blockIndex + 1)
                        block.select(spec.capitulos.enlace).forEachIndexed { index, element ->
                            val url = StreamUrlUtils.resolveUrl(pageUrl, element.attr("href"))
                                ?: return@forEachIndexed
                            val etiqueta = element.text().trim()
                            collected += Episode(
                                id = url.hashCode().toString(),
                                title = etiqueta.ifBlank { "Episodio ${index + 1}" },
                                seasonNumber = season,
                                episodeNumber = numeroDeEpisodio(url, etiqueta, index + 1),
                                url = url
                            )
                        }
                    }
                    return collected.distinctBy { it.url }.sortedWith(
                        compareBy({ it.seasonNumber }, { it.episodeNumber })
                    )
                }
                val links = runCatching { doc.select(spec.capitulos.enlace) }.getOrNull()
                    ?: return emptyList()
                links.mapIndexedNotNull { index, element ->
                    val href = element.attr("href")
                    val url = StreamUrlUtils.resolveUrl(pageUrl, href) ?: return@mapIndexedNotNull null
                    val etiqueta = element.text().trim()
                    Episode(
                        id = url.hashCode().toString(),
                        title = etiqueta.ifBlank { "Episodio ${index + 1}" },
                        seasonNumber = 1,
                        episodeNumber = numeroDeEpisodio(url, etiqueta, index + 1),
                        url = url
                    )
                }.distinctBy { it.url }
            }
            else -> emptyList()
        }
    }

    /** En TioAnime el slug real está en `var anime_info = ["id","slug","titulo","fecha"]`. */
    private fun slugFromAnimeInfo(html: String): String? {
        val array = extractJsArray(html, "var anime_info") ?: return null
        val slug = (array.getOrNull(1) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        return slug.takeIf { it.isNotBlank() && it.length < 200 }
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
        pageUrl: String,
        imagenBase: String = ""
    ): Episode? {
        if (element is JsonPrimitive) {
            val raw = element.contentOrNull?.trim().orEmpty()
            if (raw.isBlank()) return null
            // TioAnime y similares listan solo el número: [8,7,6,5...] y la URL se arma con urlPatron.
            val number = raw.toIntOrNull()
            // Un número suelto no es una URL: sin urlPatron no se puede armar el enlace.
            if (number != null && urlTemplate.isBlank()) return null
            val url = if (number != null) {
                val path = urlTemplate
                    .replace("{slug}", slug)
                    .replace("{n}", number.toString())
                    .replace("{episode}", number.toString())
                absoluteFrom(pageUrl, path)
            } else {
                StreamUrlUtils.resolveUrl(pageUrl, raw) ?: raw
            }
            return Episode(
                id = url.hashCode().toString(),
                title = "Episodio ${number ?: (index + 1)}",
                seasonNumber = 1,
                episodeNumber = number ?: (index + 1),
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
        val thumb = thumbnailDe(obj.stringOf("thumbnail", "image", "poster", "img"), pageUrl, imagenBase)

        return Episode(
            id = url.hashCode().toString(),
            title = title,
            seasonNumber = season,
            episodeNumber = number,
            url = url,
            thumbnailUrl = thumb
        )
    }

    /**
     * Miniatura del capítulo. Muchos sitios (JKAnime y clones) publican sólo el nombre del
     * archivo (`jkvideo_abc.jpg`): sin `imagenBase` no se puede armar la dirección y se
     * prefiere la tarjeta sin imagen antes que una ruta inventada que no carga.
     */
    private fun thumbnailDe(raw: String?, pageUrl: String, imagenBase: String): String? {
        val valor = raw?.trim().orEmpty()
        if (valor.isEmpty()) return null
        if (valor.contains("/")) return StreamUrlUtils.resolveUrl(pageUrl, valor)
        if (imagenBase.isBlank()) return null
        return imagenBase.trimEnd('/') + "/" + valor
    }

    /**
     * Algunos sitios publican la dirección del servidor en base64
     * (`remote: "aHR0cHM6Ly92b2Uuc3gvZS85eTNxbnR2dzJmeXY="`). Sólo se acepta si decodifica
     * a una dirección http(s); en cualquier otro caso se deja el texto como estaba.
     */
    fun decodificarBase64SiEsUrl(texto: String): String {
        val limpio = texto.trim()
        if (limpio.length < 12 || limpio.startsWith("http")) return texto
        val soloBase64 = limpio.all {
            it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' || it == '-' || it == '_'
        }
        if (!soloBase64) return texto
        return decodificarBase64(limpio) ?: texto
    }

    private fun decodificarBase64(texto: String): String? {
        val normal = texto.replace('-', '+').replace('_', '/').trim()
        val relleno = normal + "=".repeat((4 - normal.length % 4) % 4)
        val bytes = runCatching { java.util.Base64.getMimeDecoder().decode(relleno) }.getOrNull()
            ?: return null
        val url = runCatching { String(bytes, Charsets.UTF_8).trim() }.getOrNull() ?: return null
        return url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    // ---------------------------------------------------------------- servidores

    fun parseServers(spec: SpecModule, pageUrl: String, html: String): List<VideoServer> {
        if (html.isBlank()) return emptyList()
        val planned = parseServersPlanned(spec, pageUrl, html)
        if (planned.isNotEmpty()) return planned
        // Direcciones en base64 dentro de un array JS (JKAnime). Se leen aparte para no
        // depender de que el literal de JavaScript sea JSON válido.
        val enBase64 = serversDesdeRemoteBase64(pageUrl, html)
        if (enBase64.isNotEmpty()) return enBase64
        // Listas de servidores en JavaScript/JSON con cualquier nombre de variable
        // (TioAnime y clones: `videos = [{server: "…", url: "…"}]`).
        val objetos = serversDesdeObjetosJson(pageUrl, html)
        if (objetos.isNotEmpty()) return objetos
        // Ningún selector/variable funcionó: se buscan iframes, videos y enlaces de servidores.
        val auto = autoServers(pageUrl, html)
        if (auto.isNotEmpty()) return auto
        // Último recurso: servidores publicados en los datos embebidos de la página.
        val hints = serversFromHints(pageUrl, jsonHints(Jsoup.parse(html, pageUrl)))
        if (hints.isNotEmpty()) return hints
        // La página arma su player por JavaScript: se abre ella misma en la WebView interna.
        return listOf(servidorDeLaPagina(pageUrl))
    }

    /**
     * Servidores publicados como objetos JSON sueltos: `{server: "Okru", url: "https://…"}`,
     * `{host: "filemoon", code: "abc"}`… El nombre de la variable cambia en cada sitio, así
     * que se buscan los objetos por sus claves y no por la variable que los contiene.
     */
    fun serversDesdeObjetosJson(pageUrl: String, html: String): List<VideoServer> {
        if (html.isBlank()) return emptyList()
        val salida = mutableListOf<VideoServer>()
        val nombres = Regex(
            """["']?(?:server|servidor|sv|host|hosting|name|nombre|title|titulo)["']?\s*:\s*["']([^"']{1,120})["']""",
            RegexOption.IGNORE_CASE
        )
        val enlaces = Regex(
            """["']?(?:url|link|enlace|file|src|embed|code|codigo|hash|id)["']?\s*:\s*["']([^"']{3,400})["']""",
            RegexOption.IGNORE_CASE
        )
        for (objeto in Regex("""\{[^{}]{5,600}\}""").findAll(html).take(600)) {
            val texto = objeto.value.replace("\\/", "/").replace("\\u002F", "/", true)
            val servidor = nombres.find(texto)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val enlace = enlaces.find(texto)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val limpio = enlace.replace("&amp;", "&").trim()
            val url = if (limpio.startsWith("http")) {
                limpio
            } else {
                embedDesdeCodigo(servidor, limpio) ?: continue
            }
            buildServer(servidor, url, pageUrl)?.let { salida += it }
        }
        return salida.distinctBy { it.url }
    }

    /**
     * Servidores entregados como objetos JavaScript con la dirección en base64:
     * `{remote: "aHR0cHM6…", slug: "…", server: "VOE", lang: 3, size: "59 MB"}` (JKAnime).
     * Si la dirección no decodifica a http(s), el objeto se descarta.
     */
    fun serversDesdeRemoteBase64(pageUrl: String, html: String): List<VideoServer> {
        if (html.isBlank() || !html.contains("remote", ignoreCase = true)) return emptyList()
        val salida = mutableListOf<VideoServer>()
        val campoRemoto = Regex(
            """["']?remote["']?\s*:\s*["']([^"']{8,600})["']""",
            RegexOption.IGNORE_CASE
        )
        val campoNombre = Regex(
            """["']?server["']?\s*:\s*["']([^"']{1,60})["']""",
            RegexOption.IGNORE_CASE
        )
        for (objeto in Regex("""\{[^{}]{5,600}\}""").findAll(html).take(200)) {
            val bloque = objeto.value
            val remoto = campoRemoto.find(bloque)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val url = decodificarBase64SiEsUrl(remoto)
            if (!url.startsWith("http")) continue
            val nombre = campoNombre.find(bloque)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() } ?: nombreDeHost(url)
            buildServer(nombre, url, pageUrl)?.let { salida += it }
        }
        return salida.distinctBy { it.url }
    }

    /** Reproductor propio del sitio: se abre la página del capítulo dentro de la app. */
    fun servidorDeLaPagina(pageUrl: String, nombre: String = "Reproductor del sitio"): VideoServer =
        VideoServer(
            name = nombre,
            url = pageUrl,
            quality = "Auto",
            streamType = StreamType.EMBED,
            headers = mapOf("Referer" to pageUrl),
            embedUrl = pageUrl
        )

    private fun parseServersPlanned(spec: SpecModule, pageUrl: String, html: String): List<VideoServer> {
        return when (spec.servidores.tipoNormalizado) {
            "javascript" -> {
                val array = extractJsArray(html, spec.servidores.variable) ?: return emptyList()
                array.mapIndexedNotNull { index, item -> serverFrom(item, index, pageUrl) }
                    .distinctBy { it.url }
            }
            "dom" -> {
                // Sin selector propio es mejor dejar que el respaldo deduzca los servidores.
                if (spec.servidores.selector.isBlank()) return emptyList()
                val doc = Jsoup.parse(html, pageUrl)
                val elements = runCatching { doc.select(spec.servidores.selector) }.getOrNull()
                    ?: return emptyList()
                elements.mapNotNull { element ->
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
        if (element is JsonArray) {
            // var videos = [["Mega","https://..."],["Voe","https://..."], ...]
            val name = (element.getOrNull(0) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val url = (element.getOrNull(1) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (url.isBlank() || !looksLikeVideoUrl(url)) return null
            return buildServer(name.ifBlank { "Servidor ${index + 1}" }, url, pageUrl)
        }
        val obj = element as? JsonObject ?: return null
        val campoHost = obj.stringOf("server", "name", "label", "title", "servidor", "host")
        val name = campoHost?.takeIf { !it.startsWith("http") } ?: "Servidor ${index + 1}"
        val raw = obj.stringOf("url", "file", "link", "embed", "src", "video")
            // JKAnime y clones publican la dirección en base64 dentro de "remote".
            ?: obj.stringOf("remote", "remoto")?.let { valor ->
                val texto = valor.trim()
                if (texto.startsWith("http")) texto
                else decodificarBase64SiEsUrl(texto).takeIf { it.startsWith("http") }
            }
            // Muchos sitios (TioAnime y clones) ponen la URL directamente en "server".
            ?: campoHost?.takeIf { it.startsWith("http") || it.startsWith("//") }
            // Los sitios tipo AnimeFLV publican sólo el código: {server: "filemoon", code: "abc"}
            ?: obj.stringOf("code", "codigo", "file_id", "fileid", "hash", "slug", "id")
                ?.let { codigo -> embedDesdeCodigo(name, codigo) }
            ?: return null
        return buildServer(name, raw, pageUrl)
    }

    private fun buildServer(name: String, rawUrl: String, pageUrl: String): VideoServer? {
        // Si el sitio publicó la dirección en base64 (JKAnime y clones), acá se abre.
        val clean = decodificarBase64SiEsUrl(rawUrl.replace("\\/", "/")).trim()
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
            val regex = runCatching { Regex(resolver.patron, RegexOption.IGNORE_CASE) }.getOrNull()
            if (regex == null) {
                null
            } else {
                // Muchos hostings esconden el enlace dentro de JavaScript empaquetado (eval + base62).
                val fuente = regex.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: com.streammodular.app.extractor.JsUnpacker.unpackAndCombine(html).let { texto ->
                        regex.find(texto)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    }
                fuente
            }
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

    // ---------------------------------------------------------- respaldos
    // Cuando los selectores de la planilla no coinciden con el sitio, se deduce
    // la información directamente del HTML para que la ficha nunca quede vacía.

    /** Números de episodios publicados en un array JS (p. ej. `var episodes = [8,7,6...]`). */
    fun jsEpisodeNumbers(html: String): List<Int> {
        if (html.isBlank()) return emptyList()
        val declaraciones = Regex("""(?i)(?:var|let|const)\s+([A-Za-z_$][\w$]*)\s*=""")
        val nombreEpisodios = Regex("""(?i)(episod|capitul|cap[ií]tulo|chapter)""")
        for (match in declaraciones.findAll(html)) {
            val nombre = match.groupValues.getOrNull(1).orEmpty()
            if (!nombreEpisodios.containsMatchIn(nombre)) continue
            val marker = match.value.trim()
            val array = extractJsArray(html, marker) ?: continue
            val numbers = array.mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()
            }
            if (numbers.isNotEmpty()) return numbers
        }
        return emptyList()
    }

    /** Plantilla de URL deducida de un literal del sitio (p. ej. `"/ver/"` dentro del JS). */
    fun episodeUrlTemplate(html: String): String? {
        val prefijos = listOf(
            "/ver/", "/episodio/", "/episodios/", "/episode/", "/capitulo/", "/capitulos/",
            "/watch/", "/ep/", "/video/"
        )
        for (prefijo in prefijos) {
            if (html.contains("\"$prefijo\"") || html.contains("'$prefijo'")) {
                return prefijo + "{slug}-{n}"
            }
        }
        return null
    }

    /** Prueba patrones típicos de URL de episodio hasta encontrar uno que exista en el sitio. */
    private suspend fun probeEpisodeTemplate(
        spec: SpecModule,
        pageUrl: String,
        html: String
    ): List<Episode> {
        val numbers = jsEpisodeNumbers(html)
        if (numbers.isEmpty()) return emptyList()
        val slug = slugFromAnimeInfo(html) ?: slugOf(pageUrl)
        if (slug.isBlank()) return emptyList()
        val plantillas = buildList {
            if (spec.capitulos.urlPatron.isNotBlank()) add(spec.capitulos.urlPatron)
            episodeUrlTemplate(html)?.let { add(it) }
            add("/ver/{slug}-{n}")
            add("/ver/{slug}/{n}")
            add("/episodio/{slug}-{n}")
            add("/episodio/{slug}/{n}")
            add("/episode/{slug}-{n}")
        }.distinct().take(5)

        val primero = numbers.min()
        for (plantilla in plantillas) {
            val prueba = absoluteFrom(pageUrl, plantilla.replace("{slug}", slug).replace("{n}", primero.toString()))
            val body = fetch(prueba, mapOf("Referer" to pageUrl))
            if (body.isBlank()) continue
            val tieneVideo = body.contains("var videos", true) ||
                body.contains("<iframe", true) ||
                body.contains("<video", true) ||
                body.contains(".m3u8", true)
            if (!tieneVideo) continue
            return numbers.distinct().sorted().map { n ->
                val url = absoluteFrom(pageUrl, plantilla.replace("{slug}", slug).replace("{n}", n.toString()))
                Episode(
                    id = url.hashCode().toString(),
                    title = "Episodio $n",
                    seasonNumber = 1,
                    episodeNumber = n,
                    url = url
                )
            }
        }
        return emptyList()
    }

    /** Primer enlace de reproducción ("Ver", "Reproducir", /ver/, /watch). */
    fun findWatchUrl(pageUrl: String, html: String): String? {
        if (html.isBlank()) return null
        val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull() ?: return null
        for (anchor in doc.select("a[href]")) {
            val href = anchor.attr("href").trim()
            if (href.isBlank()) continue
            val path = href.lowercase()
            val isWatch = path.contains("/ver/") ||
                path.contains("/watch") ||
                path.contains("/episodio") ||
                path.contains("/reproducir") ||
                (WATCH_TEXT_REGEX.containsMatchIn(anchor.text()) && (path.contains("/pelicula") || path.contains("/movie")))
            if (!isWatch) continue
            val url = StreamUrlUtils.resolveUrl(pageUrl, href) ?: continue
            if (url != pageUrl) return url
        }
        return null
    }

    /** Sinopsis: selectores típicos, meta description y, en último caso, el párrafo más largo. */
    fun autoSynopsis(doc: Document): String? {
        for (selector in SYNOPSIS_FALLBACKS) {
            val text = runCatching { doc.selectFirst(selector)?.text()?.trim() }.getOrNull()
            if (!text.isNullOrBlank() && text.length >= 30) return text.take(1500)
        }
        val meta = doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()
            ?.takeIf { it.length >= 30 }
            ?: doc.selectFirst("meta[name=description]")?.attr("content")?.trim()
                ?.takeIf { it.length >= 30 }
        if (meta != null) return meta.take(1500)
        return doc.select("p").map { it.text().trim() }
            .filter { it.length in 80..1500 }
            .maxByOrNull { it.length }
    }

    /** Géneros: selector de la planilla y, si falla, enlaces de género del sitio. */
    private fun selectGenres(doc: Document, selector: String): String? {
        val collected = mutableListOf<String>()
        if (selector.isNotBlank()) {
            runCatching { doc.select(selector) }.getOrNull()
                ?.map { it.text().trim() }
                ?.filter { it.isNotBlank() }
                ?.let { collected += it }
        }
        if (collected.isEmpty()) {
            for (fallback in GENRE_FALLBACKS) {
                val found = runCatching { doc.select(fallback) }.getOrNull()
                    ?.map { it.text().trim() }
                    ?.filter { it.isNotBlank() && it.length <= 30 }
                    .orEmpty()
                if (found.isNotEmpty()) {
                    collected += found
                    break
                }
            }
        }
        val cleaned = collected
            .flatMap { it.split(",", "·", "/") }
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length in 2..30 && it.none { c -> c.isDigit() } }
            .distinct()
        return cleaned.joinToString(", ").takeIf { it.isNotBlank() }
    }

    /** "24 episodios" / "12 capítulos" que el sitio muestra como texto. */
    private fun countFromText(doc: Document): Int? {
        val text = runCatching { doc.body()?.text() }.getOrNull() ?: return null
        val match = EPISODE_COUNT_REGEX.find(text) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it in 1..5000 }
    }

    /** Capítulos deducidos de los enlaces de la página cuando la planilla no los define. */
    fun autoEpisodes(pageUrl: String, html: String): List<Episode> {
        if (html.isBlank()) return emptyList()
        val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull() ?: return emptyList()
        val seen = mutableSetOf<String>()
        val episodes = mutableListOf<Episode>()

        for (anchor in doc.select("a[href]")) {
            val rawHref = anchor.attr("href").trim()
            if (rawHref.isBlank()) continue
            val url = StreamUrlUtils.resolveUrl(pageUrl, rawHref) ?: continue
            if (url == pageUrl || !seen.add(url)) continue

            val label = anchor.text().trim()
            val number = EPISODE_NUMBER_REGEX.find(label)?.groupValues?.get(1)?.toIntOrNull()
                ?: EPISODE_HREF_NUMBER_REGEX.find(rawHref)?.groupValues?.get(1)?.toIntOrNull()
            val byHref = EPISODE_PATH_REGEX.containsMatchIn(rawHref)
            val byText = number != null && label.length <= 40
            if (!byHref && !byText) continue

            val position = episodes.size + 1
            val season = SEASON_IN_URL_REGEX.find(rawHref)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            episodes += Episode(
                id = url.hashCode().toString(),
                title = label.ifBlank { "Episodio ${number ?: position}" },
                seasonNumber = season,
                episodeNumber = number ?: position,
                url = url
            )
        }
        if (episodes.isNotEmpty()) {
            return episodes.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
        }

        // Sin enlaces en el HTML: el sitio arma la lista por JS (var episodes = [8,7,...]).
        val numbers = jsEpisodeNumbers(html)
        val plantilla = episodeUrlTemplate(html)
        if (numbers.isEmpty() || plantilla == null) return emptyList()
        val slug = slugFromAnimeInfo(html) ?: slugOf(pageUrl)
        return numbers.distinct().sorted().map { n ->
            val url = absoluteFrom(
                pageUrl,
                plantilla.replace("{slug}", slug).replace("{n}", n.toString())
            )
            Episode(
                id = url.hashCode().toString(),
                title = "Episodio $n",
                seasonNumber = 1,
                episodeNumber = n,
                url = url
            )
        }
    }

    /** Servidores deducidos del HTML: iframes, videos, atributos de datos y URLs en el JS. */
    fun autoServers(pageUrl: String, html: String): List<VideoServer> {
        if (html.isBlank()) return emptyList()
        val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull() ?: return emptyList()
        val found = mutableListOf<VideoServer>()

        fun add(raw: String, label: String = "") {
            val candidate = raw.trim()
            if (!looksLikeVideoUrl(candidate)) return
            val url = StreamUrlUtils.resolveUrl(pageUrl, candidate) ?: return
            if (url == pageUrl) return
            found += serverFromUrl(url, label, pageUrl)
        }

        runCatching {
            doc.select("iframe[src], iframe[data-src], video[src], video source[src], embed[src]")
                .forEach { element ->
                    add(element.attr("src").ifBlank { element.attr("data-src") })
                }
        }
        runCatching {
            doc.select("a[href], [data-video], [data-src], [data-url], [data-player], [data-embed]")
                .forEach { element ->
                    VIDEO_ATTRS.forEach { attr -> add(element.attr(attr), element.text()) }
                }
        }
        // Listas que publican el servidor y su código en atributos (data-server / data-code).
        runCatching {
            doc.select("[data-server], [data-code], [data-embed-id], [data-file], [data-id]")
                .forEach { element ->
                    val nombre = element.attr("data-server").ifBlank { element.attr("data-host") }
                        .ifBlank { element.attr("data-name") }
                        .ifBlank { element.text() }
                    val codigo = element.attr("data-code").ifBlank { element.attr("data-embed-id") }
                        .ifBlank { element.attr("data-file") }
                        .ifBlank { element.attr("data-id") }
                    embedDesdeCodigo(nombre, codigo)?.let { add(it, nombre) }
                }
        }
        // JavaScript con pares {server: "filemoon", code: "abc"} (el nombre de la variable cambia).
        runCatching {
            SERVICIO_CODIGO_REGEX.findAll(html).take(40).forEach { match ->
                val servidor = match.groupValues[1]
                val codigo = match.groupValues[2]
                embedDesdeCodigo(servidor, codigo)?.let { add(it, servidor) }
            }
        }
        runCatching {
            CODIGO_SERVICIO_REGEX.findAll(html).take(40).forEach { match ->
                val codigo = match.groupValues[1]
                val servidor = match.groupValues[2]
                embedDesdeCodigo(servidor, codigo)?.let { add(it, servidor) }
            }
        }
        runCatching {
            RAW_URL_REGEX.findAll(html).take(600).forEach { match -> add(match.value) }
        }
        return found.distinctBy { it.url }
    }

    /**
     * Convierte "servidor + código" en la URL del embed, como hacen los sitios que publican
     * sólo {server: "filemoon", code: "abc"}. Devuelve null si el hosting no está en la tabla.
     */
    fun embedDesdeCodigo(servidor: String, codigo: String): String? {
        val codigoLimpio = codigo.trim().trim('"', '\'', '/')
        if (codigoLimpio.isBlank() || codigoLimpio.length > 200) return null
        if (codigoLimpio.startsWith("http://") || codigoLimpio.startsWith("https://")) return codigoLimpio
        val clave = servidor.lowercase().filter { it.isLetterOrDigit() }
        if (clave.isBlank()) return null
        val plantilla = PLANTILLAS_EMBED.entries
            .firstOrNull { (nombre, _) -> clave.contains(nombre) }
            ?.value
            ?: return null
        return plantilla.replace("{code}", codigoLimpio)
    }

    private fun serverFromUrl(url: String, label: String, pageUrl: String): VideoServer {
        val type = StreamUrlUtils.detectStreamType(url)
        val cleanLabel = label.trim().takeIf { it.isNotBlank() && it.length <= 40 }
        return VideoServer(
            name = cleanLabel ?: StreamUrlUtils.hostLabel(url),
            url = url,
            quality = StreamUrlUtils.detectQuality(url),
            streamType = if (type == StreamType.UNKNOWN) StreamType.EMBED else type,
            headers = mapOf("Referer" to pageUrl)
        )
    }

    private fun looksLikeVideoUrl(raw: String): Boolean {
        val value = raw.trim()
        if (value.length < 10) return false
        val lower = value.lowercase()
        if (lower.startsWith("javascript") || lower.startsWith("#") || lower.startsWith("mailto:")) return false
        if (ASSET_EXTENSIONS.any { lower.endsWith(it) || lower.contains("$it?") }) return false
        if (lower.contains(".m3u8") || lower.contains(".mp4") || lower.contains(".webm") || lower.contains(".mpd")) {
            return true
        }
        return EMBED_HINTS.any { lower.contains(it) }
    }

    // ------------------------------------------ datos embebidos en la página
    // Muchos sitios (Next.js, Nuxt, schema.org) publican la sinopsis, el total de
    // capítulos y hasta los servidores dentro de <script type="application/ld+json">
    // o de __NEXT_DATA__. Se recorre ese JSON por si el HTML visible no los trae.

    class JsonHints {
        val descriptions = mutableListOf<String>()
        val totals = mutableListOf<Int>()
        val episodeUrls = mutableListOf<String>()
        val videoUrls = mutableListOf<String>()
        val found: Boolean
            get() = descriptions.isNotEmpty() || totals.isNotEmpty() ||
                episodeUrls.isNotEmpty() || videoUrls.isNotEmpty()
    }

    fun jsonHints(doc: Document): JsonHints {
        val hints = JsonHints()
        val blocks = mutableListOf<JsonElement>()
        runCatching {
            doc.select("script[type=application/ld+json], script#__NEXT_DATA__").forEach { element ->
                runCatching { json.parseToJsonElement(element.data()) }
                    .getOrNull()?.let { blocks += it }
            }
        }
        blocks.forEach { collectJsonHints(it, hints, 0) }
        return hints
    }

    private fun collectJsonHints(element: JsonElement?, hints: JsonHints, depth: Int) {
        if (element == null || depth > 14) return
        when (element) {
            is JsonObject -> {
                for ((key, value) in element) {
                    if (value is JsonPrimitive) {
                        val text = value.contentOrNull?.trim().orEmpty()
                        if (text.isEmpty()) continue
                        when {
                            key.equals("description", true) || key.equals("sinopsis", true) ||
                                key.equals("synopsis", true) || key.equals("abstract", true) -> {
                                val clean = text
                                    .replace(Regex("<[^>]+>"), " ")
                                    .replace(Regex("\\s+"), " ")
                                    .trim()
                                if (value.isString && clean.length in 30..3000) hints.descriptions += clean
                            }
                            key.equals("numberOfEpisodes", true) || key.equals("totalEpisodes", true) ||
                                key.equals("episodesCount", true) || key.equals("totalChapters", true) -> {
                                text.toIntOrNull()?.takeIf { it in 1..5000 }?.let { hints.totals += it }
                            }
                            key.equals("contentUrl", true) || key.equals("embedUrl", true) ||
                                key.equals("videoUrl", true) || key.equals("streamUrl", true) ||
                                key.equals("file", true) -> {
                                if (looksLikeVideoUrl(text)) hints.videoUrls += text
                            }
                            key.equals("url", true) || key.equals("link", true) -> {
                                if (looksLikeVideoUrl(text)) {
                                    hints.videoUrls += text
                                } else if (EPISODE_PATH_REGEX.containsMatchIn(text)) {
                                    hints.episodeUrls += text
                                }
                            }
                        }
                    } else {
                        collectJsonHints(value, hints, depth + 1)
                    }
                }
            }
            is JsonArray -> element.forEach { collectJsonHints(it, hints, depth + 1) }
            else -> Unit
        }
    }

    private fun episodesFromHints(pageUrl: String, hints: JsonHints): List<Episode> =
        hints.episodeUrls.distinct().mapIndexedNotNull { index, raw ->
            val url = StreamUrlUtils.resolveUrl(pageUrl, raw) ?: return@mapIndexedNotNull null
            if (url == pageUrl) return@mapIndexedNotNull null
            val number = EPISODE_HREF_NUMBER_REGEX.find(raw)?.groupValues?.get(1)?.toIntOrNull()
                ?: (index + 1)
            val season = SEASON_IN_URL_REGEX.find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            Episode(
                id = url.hashCode().toString(),
                title = "Episodio $number",
                seasonNumber = season,
                episodeNumber = number,
                url = url
            )
        }.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))

    private fun serversFromHints(pageUrl: String, hints: JsonHints): List<VideoServer> =
        hints.videoUrls.distinct().mapNotNull { raw ->
            val url = StreamUrlUtils.resolveUrl(pageUrl, raw) ?: return@mapNotNull null
            if (url == pageUrl) return@mapNotNull null
            serverFromUrl(url, "", pageUrl)
        }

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

        return sinComasFinales(out.toString())
    }

    /**
     * Quita las comas que quedan antes de `]` o `}` (JSON tolerante) sin usar regex:
     * en Android una llave `}` suelta en un patrón lanza PatternSyntaxException y esa
     * excepción tumbaba la ficha completa (sinopsis, capítulos y servidores).
     */
    private fun sinComasFinales(texto: String): String {
        val salida = StringBuilder(texto.length)
        var i = 0
        while (i < texto.length) {
            val ch = texto[i]
            if (ch == ',') {
                var j = i + 1
                while (j < texto.length && texto[j].isWhitespace()) j++
                if (j < texto.length && (texto[j] == ']' || texto[j] == '}')) {
                    i = j
                    continue
                }
            }
            salida.append(ch)
            i++
        }
        return salida.toString()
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
    private companion object {
        val SYNOPSIS_FALLBACKS = listOf(
            ".sinopsis", ".synopsis", "[class*=sinopsi]", ".Description p", ".description p",
            "[class*=description] p", ".anime__synopsis p", ".anime__synopsis", ".serie__sinopsis",
            "#sinopsis", ".story", ".resumen", ".argumento", ".summary", ".overview",
            ".text-description", ".js-description", ".detail__sinopsis", ".info__sinopsis"
        )
        val GENRE_FALLBACKS = listOf(
            ".genres a", ".generos a", "[class*=genre] a", "[class*=genero] a",
            "a[href*=/genero/]", "a[href*=/genre/]"
        )
        val VIDEO_ATTRS = listOf("href", "data-video", "data-src", "data-url", "data-player", "data-embed")

        /**
         * Plantilla de cada hosting para armar la URL del embed a partir del código.
         * Los nombres se comparan con el texto que publica el sitio ("filemoon", "voe", …).
         */
        val PLANTILLAS_EMBED: Map<String, String> = linkedMapOf(
            "filemoon" to "https://filemoon.sx/e/{code}",
            "byse" to "https://byse.sx/e/{code}",
            "lulustream" to "https://lulustream.com/e/{code}",
            "luluvdo" to "https://luluvdo.com/e/{code}",
            "streamwish" to "https://streamwish.to/e/{code}",
            "filelions" to "https://filelions.to/v/{code}",
            "streamhide" to "https://streamhide.to/e/{code}",
            "vidhide" to "https://vidhide.com/e/{code}",
            "doodstream" to "https://dood.li/e/{code}",
            "dood" to "https://dood.li/e/{code}",
            "streamtape" to "https://streamtape.com/e/{code}",
            "mp4upload" to "https://mp4upload.com/embed-{code}.html",
            "uqload" to "https://uqload.cx/embed-{code}.html",
            "mixdrop" to "https://mixdrop.ag/e/{code}",
            "voe" to "https://voe.sx/e/{code}",
            "yourupload" to "https://yourupload.com/embed/{code}",
            "sendvid" to "https://sendvid.com/embed/{code}",
            "hexload" to "https://hexload.com/e/{code}",
            "vidguard" to "https://vidguard.to/e/{code}",
            "savefiles" to "https://savefiles.com/e/{code}",
            "onecloudfile" to "https://1cloudfile.com/{code}",
            "netu" to "https://hqq.tv/player/embed_player.php?vid={code}",
            "hqq" to "https://hqq.tv/player/embed_player.php?vid={code}",
            "waaw" to "https://waaw.to/player/embed_player.php?vid={code}",
            "okru" to "https://ok.ru/videoembed/{code}",
            "filemooncdn" to "https://filemoon.sx/e/{code}"
        )
        val ASSET_EXTENSIONS = listOf(
            ".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".ico", ".css", ".js", ".woff", ".woff2", ".json"
        )
        val EMBED_HINTS = listOf(
            "yourupload", "ok.ru", "okru", "streamtape", "filemoon", "mp4upload", "voe.sx", "dood",
            "vidhide", "mega.nz", "mixdrop", "uqload", "streamsb", "sendvid", "streamable", "upstream",
            "dailymotion", "vimeo.com", "youtube.com", "youtu.be", "drive.google", "mediafire",
            "player4u", "embed4me", "/embed", "/player", "/e/", "player.php", "video.php"
        )
        val RAW_URL_REGEX = Regex("""https?://[^\s"'<>()\\]+""")

        /** {server: "filemoon", code: "abc"} en cualquier variable o JSON embebido. */
        val SERVICIO_CODIGO_REGEX = Regex(
            """(?i)[\"']?(?:server|servidor|host|name|nombre)[\"']?\s*[:=]\s*[\"']([a-z0-9._ -]{2,24})[\"']""" +
                """[^{}]{0,200}?[\"']?(?:code|codigo|código|file_id|fileid|hash|embed_id|embedid|key)[\"']?\s*[:=]\s*[\"']([a-zA-Z0-9_-]{2,120})[\"']"""
        )

        /** Mismo par, pero con el código primero: {code: "abc", server: "voe"}. */
        val CODIGO_SERVICIO_REGEX = Regex(
            """(?i)[\"']?(?:code|codigo|código|file_id|fileid|hash|embed_id|embedid|key)[\"']?\s*[:=]\s*[\"']([a-zA-Z0-9_-]{2,120})[\"']""" +
                """[^{}]{0,200}?[\"']?(?:server|servidor|host|name|nombre)[\"']?\s*[:=]\s*[\"']([a-z0-9._ -]{2,24})[\"']"""
        )
        val EPISODE_COUNT_REGEX = Regex("""(?i)(\d{1,4})\s*(?:episodios|cap[ií]tulos|episodes)\b""")
        val EPISODE_NUMBER_REGEX = Regex("""(?i)(?:episodio|cap[ií]tulo|episode|ep|cap)\s*\.?\s*(\d{1,4})\b""")
        val EPISODE_HREF_NUMBER_REGEX = Regex("""(?i)(?:episodio|capitulo|cap[ií]tulo|episode|ep|cap)[-_=/ ]?0*(\d{1,4})(?:\D|$)""")
        val EPISODE_PATH_REGEX = Regex(
            """(?i)(/ver/|/ver-|/episodio|/episodios|/episode|/capitulo|/cap[ií]tulo|/watch/|/emision|/season/\d+/episode|/ep/\d)"""
        )
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"
        val WATCH_TEXT_REGEX = Regex("""(?i)\b(ver|reproducir|play|watch)\b""")
        val SEASON_IN_URL_REGEX = Regex("""(?i)(?:temporada|season)[-_/]?(\d{1,2})""")
    }

}
