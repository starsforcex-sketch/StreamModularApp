package com.streammodular.app.extractor

import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.network.HttpClient
import com.streammodular.app.scanner.StreamUrlUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

/**
 * Extractores propios para los hostings más usados, equivalentes a los de MoonGetter
 * pero sin dependencias externas (la app soporta API 24 y MoonGetter exige 26 + Java 21).
 *
 * Devuelven el enlace directo (m3u8/mp4) cuando el sitio lo entrega; si no, la lista queda
 * vacía y el servidor se sigue reproduciendo en la WebView interna.
 */
class HostExtractors(
    private val http: HttpClient = HttpClient()
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * HTML pedido al navegador invisible. Existe porque los hostings con Cloudflare le
     * devuelven a OkHttp la página del reto ("Just a moment…") en lugar del reproductor.
     * Lo conecta ProviderManager; si es null, este nivel simplemente se salta.
     */
    var htmlEnNavegador: (suspend (String) -> String?)? = null

    suspend fun resolve(server: VideoServer, pageUrl: String): List<VideoServer> {
        if (server.isDirectPlayable) return emptyList()
        val host = hostOf(server.url)
        if (host.isBlank()) return emptyList()
        val referer = pageUrl.ifBlank { server.url }

        val propios = when {
            host.contains("voe") -> voe(server.url, referer)
            host.contains("streamtape") -> {
                val html = descargar(server.url, referer)
                (fuenteStreamtape(html) ?: fuentesDePlayer(html).firstOrNull())
                    ?.let { listOf(crear("Streamtape", it, server.url)) } ?: emptyList()
            }
            host.contains("netu") || host.contains("hqq") || host.contains("waaw") ->
                netu(server.url, referer)
            host.contains("dood") || host.contains("ds2play") || host.contains("d000d") ||
                host.contains("d-s.io") ->
                doodstream(server.url, referer)
            host.contains("mixdrop") || host.contains("mxdrop") || host.contains("mdbekjwqa") ->
                mixdrop(server.url, referer)
            host.contains("ok.ru") || host.contains("okru") -> {
                val html = descargar(server.url, referer)
                val delJson = fuentesOkru(html).map { (calidad, url) ->
                    crear("Okru", url, server.url).copy(quality = calidad)
                }
                delJson.ifEmpty {
                    fuentesDePlayer(html).map { crear("Okru", it, server.url) }
                }
            }
            host.contains("uqload") -> {
                val html = descargar(server.url, referer)
                fuentesUqload(html).map { listOf(crear("Uqload", it, server.url)) }.flatten()
            }
            host.contains("lulustream") || host.contains("luluvdo") ->
                desdePlayer(server.url, referer, "Lulustream")
            host.contains("filemoon") || host.contains("byse") ->
                desdePlayer(server.url, referer, server.name.ifBlank { "Filemoon" })
            host.contains("streamwish") || host.contains("vidhide") || host.contains("filelions") ||
                host.contains("streamhide") || host.contains("hglink") || host.contains("smoothpre") ||
                host.contains("vadbam") || host.contains("dhcplay") || host.contains("movearnpre") ||
                host.contains("mmdplay") || host.contains("videowish") || host.contains("playerwish") ||
                host.contains("hgcloud") || host.contains("hglink") ->
                desdePlayer(server.url, referer, server.name.ifBlank { "Streamwish" })
            else -> desdePlayer(server.url, referer, server.name)
        }

        if (propios.isNotEmpty()) return propios

        // Nivel 2: el mismo intento, pero con el HTML que entrega el navegador. Es el que
        // pasa el reto de Cloudflare y ejecuta el JavaScript que arma el enlace.
        if (necesitaNavegador(host)) {
            val htmlNavegador = runCatching { htmlEnNavegador?.invoke(server.url) }.getOrNull()
            if (!htmlNavegador.isNullOrBlank() && htmlNavegador.length > 600) {
                val delNavegador = extraerDeHtml(server, htmlNavegador)
                if (delNavegador.isNotEmpty()) return delNavegador
            }
        }

        // Último recurso: los extractores de MoonGetter (mp4upload, sendvid, hexload, 1cloudfile…).
        // Sólo si reconoce el hosting, para no colgar la ficha esperando un timeout inútil.
        if (!MoonGetterBridge.reconoce(server.url)) return emptyList()
        return MoonGetterBridge.resolver(server.url)
    }

    /** Hostings que responden con un reto de Cloudflare (o generan el enlace en el navegador). */
    private fun necesitaNavegador(host: String): Boolean = listOf(
        "mixdrop", "filemoon", "byse", "streamwish", "vidhide", "movearnpre", "dhcplay",
        "filelions", "netu", "hqq", "waaw", "lulustream", "luluvdo", "vidguard", "listeamed",
        "streamhide", "vidoza", "turbo", "vidmoly", "abyss", "streamhub", "streamvid",
        "d-s.io", "mxdrop", "mdbekjwqa", "hgcloud", "dood", "byse"
    ).any { host.contains(it) }

    /** Busca el enlace de video en un HTML ya renderizado por el navegador. */
    private fun extraerDeHtml(server: VideoServer, html: String): List<VideoServer> {
        val nombre = server.name.ifBlank { "Video" }
        val texto = html + "\n" + JsUnpacker.unpackAndCombine(html)
        fuenteMixdrop(texto)?.let { return listOf(crear("Mixdrop", it, server.url)) }
        val delPlayer = fuentesDePlayer(texto)
        if (delPlayer.isNotEmpty()) {
            return delPlayer.take(4).map { crear(nombre, it, server.url) }.distinctBy { it.url }
        }
        generico(texto)?.let { return listOf(crear(nombre, it, server.url)) }
        return emptyList()
    }

    // ---------------- Voe ----------------

    private suspend fun voe(embed: String, referer: String): List<VideoServer> {
        var actual = embed
        repeat(4) {
            val html = descargar(actual, referer)
            if (html.isBlank()) return emptyList()
            fuenteVoe(html)?.let { return listOf(crear("Voe", it, actual)) }
            val redireccion = Regex("""window\.location\.href\s*=\s*['"]([^'"]+)['"]""")
                .find(html)?.groupValues?.getOrNull(1) ?: return emptyList()
            actual = StreamUrlUtils.resolveUrl(actual, redireccion) ?: return emptyList()
        }
        return emptyList()
    }

    /** Voe actual: array JSON con base64 → ROT13 → quita tokens → -3 por carácter → invertido → base64. */
    fun fuenteVoe(html: String): String? {
        if (html.isBlank()) return null
        val scripts = Regex("""<script\b([^>]*)>([\s\S]*?)</script\s*>""", RegexOption.IGNORE_CASE)
        val esJson = Regex("""\btype\s*=\s*['"]application/json['"]""", RegexOption.IGNORE_CASE)
        for (script in scripts.findAll(html)) {
            if (!esJson.containsMatchIn(script.groupValues[1])) continue
            val codificado = runCatching {
                val array = json.parseToJsonElement(script.groupValues[2]) as JsonArray
                (array.firstOrNull() as? JsonPrimitive)?.contentOrNull
            }.getOrNull() ?: continue
            if (codificado.isBlank()) continue
            val configuracion = runCatching { decodificarVoe(codificado) }.getOrNull() ?: continue
            val fuente = runCatching {
                val objeto = json.parseToJsonElement(configuracion) as JsonObject
                (objeto["source"] as? JsonPrimitive)?.contentOrNull
            }.getOrNull()
            if (esVideo(fuente)) return fuente
        }
        // Variante simple: "source": "https://…m3u8"
        val directa = Regex(""""source"\s*:\s*"(https?://[^"]+\.(?:m3u8|mp4)[^"]*)"""")
            .find(html)?.groupValues?.getOrNull(1)
        return directa?.takeIf { esVideo(it) }
    }

    fun decodificarVoe(codificado: String): String {
        var valor = codificado.map { caracter ->
            when (caracter) {
                in 'A'..'Z' -> ('A'.code + (caracter.code - 'A'.code + 13) % 26).toChar()
                in 'a'..'z' -> ('a'.code + (caracter.code - 'a'.code + 13) % 26).toChar()
                else -> caracter
            }
        }.joinToString("")
        for (token in listOf("@\$", "^^", "~@", "%?", "*~", "!!", "#&", "_")) {
            valor = valor.replace(token, "")
        }
        valor = Base64Lite.decode(valor).map { (it.code - 3).toChar() }.joinToString("").reversed()
        return Base64Lite.decode(valor)
    }

    // ---------------- Streamtape ----------------

    fun fuenteStreamtape(html: String): String? {
        if (html.isBlank()) return null
        // El hosting alterna entre dos ids para el enlace (robotlink / ideoooolink).
        val prefijo = Regex("""div id="(?:robotlink|ideoooolink)" style="display:none;">(.*?token=)[^&]*""")
            .find(html)?.groupValues?.getOrNull(1) ?: return null
        val cola = Regex("""getElementById\(['"](?:robotlink|ideoooolink)['"]\)\s*\.innerHTML\s*=\s*([\s\S]*?);""")
            .find(html)?.groupValues?.getOrNull(1) ?: return null
        val token = cola.substringAfter("token=", "")
            .substringBefore("&")
            .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        if (token.isBlank()) return null
        return "https:" + prefijo + token
    }

    // ---------------- Filemoon / Streamwish / Vidhide ----------------

    fun fuenteFilemoon(html: String): String? {
        if (html.isBlank()) return null
        val desempaquetado = JsUnpacker.unpackAndCombine(html)
        val trasDesempaquetar = Regex("""(https?://[^\s"'<>]+\.m3u8[^\s"'<>]*)""")
            .find(desempaquetado)?.groupValues?.getOrNull(1)
        if (trasDesempaquetar != null) return trasDesempaquetar
        return Regex("""file\s*:\s*['"]([^'"]+\.m3u8[^'"]*)['"]""")
            .find(html)?.groupValues?.getOrNull(1)
    }

    /**
     * Reúne todos los enlaces de video del HTML de un reproductor: Filemoon, Streamwish,
     * Vidhide, Dhcplay, Lulustream y compañía esconden el `master.m3u8` dentro de un
     * `eval(function(p,a,c,k,e,d){…})` (a veces empaquetado dos veces) o de un `atob(...)`.
     */
    fun fuentesDePlayer(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val textos = buildList {
            add(html)
            var capa = html
            repeat(2) {
                capa = JsUnpacker.unpack(capa)
                if (capa.isBlank()) return@repeat
                add(capa)
            }
            // Manifiestos guardados en base64 (atob("…") o data:…;base64,…).
            for (bloque in Regex("""atob\(\s*["']([A-Za-z0-9+/=]{40,})["']\s*\)""").findAll(html)) {
                val texto = runCatching { Base64Lite.decode(bloque.groupValues[1]) }.getOrNull()
                if (!texto.isNullOrBlank()) add(texto)
            }
            for (bloque in Regex(""";base64,([A-Za-z0-9+/=]{40,})""").findAll(html)) {
                val texto = runCatching { Base64Lite.decode(bloque.groupValues[1]) }.getOrNull()
                if (!texto.isNullOrBlank()) add(texto)
            }
        }
        val patrones = listOf(
            Regex("""(https?://[^\s"'<>\\]+\.m3u8[^\s"'<>\\]*)"""),
            Regex("""["'](?:file|src|source|hls[0-9]?|master)["']?\s*[:=]\s*["'](https?://[^"']+)["']"""),
            Regex("""(https?://[^\s"'<>\\]+\.mpd[^\s"'<>\\]*)"""),
            Regex("""(https?://[^\s"'<>\\]+\.(?:mp4|webm)[^\s"'<>\\]*)""")
        )
        val salida = LinkedHashSet<String>()
        for (texto in textos) {
            for (patron in patrones) {
                for (match in patron.findAll(texto).take(4)) {
                    val url = match.groupValues.getOrNull(1)
                        ?.replace("\\/", "/")?.replace("&amp;", "&")?.trim()
                        ?: continue
                    if (!url.startsWith("http")) continue
                    // Algunos manifiestos no llevan extensión limpia o traen token de sesión.
                    val pareceVideo = esVideo(url) || url.contains(".m3u8") ||
                        url.contains(".mpd") || url.contains(".mp4")
                    if (!pareceVideo) continue
                    if (esBasuraDePlayer(url)) continue
                    salida += url
                }
            }
        }
        return salida.toList()
    }

    /** Publicidad y miniaturas que aparecen en el mismo HTML del player. */
    private fun esBasuraDePlayer(url: String): Boolean {
        if (FiltroServidores.esAnuncio(url)) return true
        val ruta = url.lowercase()
        return ruta.contains("/preview/") || ruta.contains("thumb") || ruta.contains("/sprite/") ||
            ruta.contains("poster.") || ruta.contains("trailer")
    }

    /** Descarga el embed y devuelve todos los videos que publique su player. */
    private suspend fun desdePlayer(embed: String, referer: String, nombre: String): List<VideoServer> {
        // Primero como lo abriría el navegador (Referer del propio hosting) y, si no hay
        // nada, con el Referer de la página de anime.
        for (propio in listOf(true, false)) {
            val html = descargar(embed, referer, propio)
            if (html.isBlank()) continue
            val urls = fuentesDePlayer(html)
            if (urls.isEmpty()) continue
            return urls.take(4).map { url ->
                crear(nombre.ifBlank { "Video" }, url, embed)
            }.distinctBy { it.url }
        }
        return emptyList()
    }

    /** Mixdrop publica el mp4 en `MDCore.wurl`; algunos espejos usan `file` o un `<video>`. */
    private suspend fun mixdrop(embed: String, referer: String): List<VideoServer> {
        for (propio in listOf(true, false)) {
            val html = descargar(embed, referer, propio)
            if (html.isBlank()) continue
            fuenteMixdrop(html)?.let { return listOf(crear("Mixdrop", it, embed)) }
            fuentesDePlayer(html).firstOrNull()?.let { return listOf(crear("Mixdrop", it, embed)) }
        }
        return emptyList()
    }

    /** Último recurso: cualquier m3u8/mp4 que aparezca en el HTML o en su JS empaquetado. */
    fun generico(html: String): String? {
        if (html.isBlank()) return null
        val texto = html + "\n" + JsUnpacker.unpack(html)
        return Regex("""(https?://[^\s"'<>]+\.m3u8[^\s"'<>]*)""")
            .find(texto)?.groupValues?.getOrNull(1)
            ?: Regex("""(https?://[^\s"'<>]+\.mp4[^\s"'<>]*)""")
                .find(texto)?.groupValues?.getOrNull(1)
    }

    // ---------------- Netu (netu.tv / hqq.tv / waaw.to) ----------------

    /**
     * Netu esconde el enlace en tres pasos: script base64, un payload empaquetado con `at` y
     * una respuesta con el enlace en tríos hexadecimales. Si algún paso cambia, se devuelve
     * vacío y el servidor se sigue viendo en la WebView interna.
     */
    private suspend fun netu(embed: String, referer: String): List<VideoServer> {
        val vid = Regex("""[?&](?:v|vid)=([A-Za-z0-9]+)""")
            .find(embed)?.groupValues?.getOrNull(1) ?: return emptyList()
        val base = runCatching { URI(embed) }.getOrNull() ?: return emptyList()
        val origen = "${base.scheme}://${base.host}"

        val player = "$origen/player/embed_player.php?vid=$vid&autoplay=no"
        val html = descargar(player, referer)
        if (html.isBlank()) return emptyList()
        (generico(html) ?: fuentesDePlayer(html).firstOrNull())
            ?.let { return listOf(crear("Netu", it, embed)) }

        val base64 = Regex("""base64,([A-Za-z0-9+/=]+)""")
            .find(html)?.groupValues?.getOrNull(1) ?: return emptyList()
        val decodificado = runCatching { Base64Lite.decode(base64) }.getOrNull() ?: return emptyList()
        val plano = decodificado + System.lineSeparator() + JsUnpacker.unpack(decodificado)

        val at = Regex("""(?:name="at"[^>]*value="|at['"]?\s*[:=]\s*['"])([A-Fa-f0-9]{16,})""")
            .find(plano)?.groupValues?.getOrNull(1) ?: return emptyList()
        val nuevoVid = Regex("""name="vid"[^>]*value="([A-Za-z0-9]+)""")
            .find(plano)?.groupValues?.getOrNull(1) ?: vid

        val refererCodificado = runCatching {
            java.net.URLEncoder.encode(referer, "UTF-8")
        }.getOrDefault(referer)
        val segundoPaso = "$origen/sec/player/embed_player.php?vid=$nuevoVid&at=$at" +
            "&autoplayed=yes&referer=on&http_referer=$refererCodificado&pass="
        val respuesta = descargar(segundoPaso, player)
        if (respuesta.isBlank()) return emptyList()

        // El enlace final viene como "#" + tríos hexadecimales (un carácter por trío).
        fuentesDePlayer(respuesta + "\n" + JsUnpacker.unpack(respuesta))
            .firstOrNull()
            ?.let { return listOf(crear("Netu", it, embed)) }
        val hex = Regex("""["']#([0-9a-fA-F]{30,})["']""")
            .find(respuesta)?.groupValues?.getOrNull(1) ?: return emptyList()
        val enlace = hex.chunked(3)
            .mapNotNull { trio -> trio.toIntOrNull(16)?.toChar() }
            .joinToString("")
        if (!enlace.startsWith("http")) return emptyList()
        return listOf(crear("Netu", enlace, embed))
    }

    // ---------------- Doodstream ----------------

    private suspend fun doodstream(embed: String, referer: String): List<VideoServer> {
        val html = descargar(embed, referer)
        if (html.isBlank()) return emptyList()
        val endpoint = endpointDoodstream(html) ?: return emptyList()
        val token = tokenDoodstream(html) ?: return emptyList()
        val destino = StreamUrlUtils.resolveUrl(embed, endpoint) ?: return emptyList()
        val base = descargar(destino, embed).trim()
        if (!base.startsWith("http")) return emptyList()
        val aleatorio = (1..10).map { ALFANUMERO.random() }.joinToString("")
        val marca = System.currentTimeMillis() / 1000
        return listOf(crear("Doodstream", base + aleatorio + token + marca, embed))
    }

    fun endpointDoodstream(html: String): String? =
        Regex("""["'](/pass_md5/[^"']+)["']""").find(html)?.groupValues?.getOrNull(1)

    fun tokenDoodstream(html: String): String? =
        Regex("""makePlay[\s\S]*?return[\s\S]*?["'](\?token=[^"']+)["']""")
            .find(html)?.groupValues?.getOrNull(1)?.replace("&amp;", "&")

    // ---------------- Mixdrop ----------------

    fun fuenteMixdrop(html: String): String? {
        if (html.isBlank()) return null
        val textos = listOf(html, JsUnpacker.unpackAndCombine(html))
        val patrones = listOf(
            Regex("""(?i)\bwurl\b\s*[=:]\s*["'](//[^"']+|https?://[^"']+)["']"""),
            Regex("""(?i)\bwurl\b\s*[=:]\s*["']([^"']+)["']"""),
            Regex("""(?i)\b(?:vdel|file|src)\b\s*[=:]\s*["'](//[^"']+\.(?:mp4|m3u8)[^"']*|https?://[^"']+)["']"""),
            Regex("""(?i)\bwurl\b\s*[=:]\s*(//[^\s;"'<>]+|https?://[^\s;"'<>]+)""")
        )
        for (texto in textos) {
            for (patron in patrones) {
                val valor = patron.find(texto)?.groupValues?.getOrNull(1)
                    ?.replace("\\/", "/")?.trim().orEmpty()
                if (valor.isBlank()) continue
                return when {
                    valor.startsWith("//") -> "https:$valor"
                    valor.startsWith("http") -> valor
                    else -> null
                }
            }
        }
        return null
    }

    // ---------------- Okru ----------------

    /** Okru entrega todas las calidades en data-options → flashvars → metadata → videos[]. */
    fun fuentesOkru(html: String): List<Pair<String, String>> {
        if (html.isBlank()) return emptyList()
        val crudo = Regex("""data-options="([^"]+)"""").find(html)?.groupValues?.getOrNull(1)
            ?: return emptyList()
        val opciones = runCatching { org.jsoup.parser.Parser.unescapeEntities(crudo, false) }
            .getOrDefault(crudo)
        val raiz = runCatching { json.parseToJsonElement(opciones) as? JsonObject }.getOrNull()
            ?: return emptyList()
        val flashvars = raiz["flashvars"] as? JsonObject ?: return emptyList()
        val metadata = (flashvars["metadata"] as? JsonPrimitive)?.contentOrNull ?: return emptyList()
        val videos = runCatching {
            (json.parseToJsonElement(metadata) as? JsonObject)?.get("videos") as? JsonArray
        }.getOrNull() ?: return emptyList()
        return videos.mapNotNull { elemento ->
            val objeto = elemento as? JsonObject ?: return@mapNotNull null
            val url = (objeto["url"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val nombre = (objeto["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            calidadOkru(nombre) to url
        }
    }

    private fun calidadOkru(nombre: String): String = when (nombre.lowercase()) {
        "mobile" -> "144p"
        "lowest" -> "240p"
        "low" -> "360p"
        "sd" -> "480p"
        "hd" -> "720p"
        "full" -> "1080p"
        "quad" -> "2K"
        "ultra" -> "4K"
        else -> "Auto"
    }

    // ---------------- Uqload ----------------

    fun fuentesUqload(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val guion = JsUnpacker.unpackAndCombine(html)
        val bloques = Regex("""["']?sources["']?\s*:\s*\[([\s\S]*?)]""", RegexOption.IGNORE_CASE)
            .findAll(guion)
        return bloques.flatMap { bloque ->
            val cuerpo = bloque.groupValues[1]
            val archivos = Regex("""["']?file["']?\s*:\s*["']([^"']+)["']""")
                .findAll(cuerpo).map { it.groupValues[1] }.toList()
            if (archivos.isNotEmpty()) {
                archivos
            } else {
                Regex("""["']([^"']+)["']""").findAll(cuerpo).map { it.groupValues[1] }.toList()
            }
        }.filter { it.startsWith("http") }.distinct().toList()
    }

    // ---------------- utilidades ----------------

    /**
     * Descarga el embed.
     *
     * [propio] en `true` manda el `Referer`/`Origin` del **propio hosting** (lo que hace el
     * navegador cuando abrís el enlace directo). Mandar el `Referer` del sitio de anime hace
     * que Mixdrop, Filemoon y compañía devuelvan una página de publicidad en vez del player.
     */
    private suspend fun descargar(url: String, referer: String, propio: Boolean = true): String =
        runCatching {
            val referencia = if (propio) originOf(url) else referer
            http.fetchText(
                url,
                buildMap {
                    if (referencia.isNotBlank()) put("Referer", referencia + "/")
                    put("Origin", originOf(referencia).ifBlank { originOf(url) })
                    put("User-Agent", UA_ESCRITORIO)
                    put("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                }
            ).body
        }.getOrDefault("")

    private fun crear(nombre: String, url: String, embed: String): VideoServer {
        val tipo = StreamUrlUtils.detectStreamType(url).let {
            if (it == StreamType.UNKNOWN) StreamType.MP4 else it
        }
        return VideoServer(
            name = nombre.ifBlank { "Directo" },
            url = url,
            quality = StreamUrlUtils.detectQuality(url),
            streamType = tipo,
            headers = mapOf("Referer" to embed),
            embedUrl = embed
        )
    }

    private fun esVideo(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return runCatching {
            val parsed = URI(url)
            (parsed.scheme == "http" || parsed.scheme == "https") &&
                !parsed.host.isNullOrBlank() &&
                (parsed.path.orEmpty().lowercase().endsWith(".m3u8") ||
                    parsed.path.orEmpty().lowercase().endsWith(".mp4"))
        }.getOrDefault(false)
    }

    private fun hostOf(url: String): String =
        runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")

    private fun originOf(url: String): String = runCatching {
        val parsed = URI(url)
        if (parsed.scheme.isNullOrBlank() || parsed.host.isNullOrBlank()) {
            ""
        } else {
            "${parsed.scheme}://${parsed.host}"
        }
    }.getOrDefault("")

    companion object {
        private const val ALFANUMERO =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

        private const val UA_ESCRITORIO =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
