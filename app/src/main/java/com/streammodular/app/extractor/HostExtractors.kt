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

    suspend fun resolve(server: VideoServer, pageUrl: String): List<VideoServer> {
        if (server.isDirectPlayable) return emptyList()
        val host = hostOf(server.url)
        if (host.isBlank()) return emptyList()
        val referer = pageUrl.ifBlank { server.url }

        return when {
            host.contains("voe") -> voe(server.url, referer)
            host.contains("streamtape") -> {
                val html = descargar(server.url, referer)
                fuenteStreamtape(html)?.let { listOf(crear("Streamtape", it, server.url)) } ?: emptyList()
            }
            host.contains("filemoon") || host.contains("byse") -> {
                val html = descargar(server.url, referer)
                (fuenteFilemoon(html) ?: generico(html))
                    ?.let { listOf(crear(server.name.ifBlank { "Filemoon" }, it, server.url)) } ?: emptyList()
            }
            host.contains("streamwish") || host.contains("vidhide") || host.contains("filelions") ||
                host.contains("streamhide") || host.contains("hglink") || host.contains("smoothpre") ||
                host.contains("vadbam") -> {
                val html = descargar(server.url, referer)
                (fuenteFilemoon(html) ?: generico(html))
                    ?.let { listOf(crear(server.name.ifBlank { "Streamwish" }, it, server.url)) } ?: emptyList()
            }
            else -> {
                val html = descargar(server.url, referer)
                generico(html)?.let { listOf(crear(server.name, it, server.url)) } ?: emptyList()
            }
        }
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
        val primera = Regex("""div id="robotlink" style="display:none;">(.*?token=)[^&]*""")
            .find(html)?.groupValues?.getOrNull(1) ?: return null
        val token = Regex("""document\.getElementById\('robotlink'\)\.innerHTML\s*=\s*.*?token=([\w-]+)""")
            .find(html)?.groupValues?.getOrNull(1) ?: return null
        return "https:" + primera + token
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

    /** Último recurso: cualquier m3u8/mp4 que aparezca en el HTML o en su JS empaquetado. */
    fun generico(html: String): String? {
        if (html.isBlank()) return null
        val texto = html + "\n" + JsUnpacker.unpack(html)
        return Regex("""(https?://[^\s"'<>]+\.m3u8[^\s"'<>]*)""")
            .find(texto)?.groupValues?.getOrNull(1)
            ?: Regex("""(https?://[^\s"'<>]+\.mp4[^\s"'<>]*)""")
                .find(texto)?.groupValues?.getOrNull(1)
    }

    // ---------------- utilidades ----------------

    private suspend fun descargar(url: String, referer: String): String = runCatching {
        http.fetchText(
            url,
            buildMap {
                if (referer.isNotBlank()) put("Referer", referer)
                put("Origin", originOf(referer).ifBlank { originOf(url) })
                put("User-Agent", UA_ESCRITORIO)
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
            headers = mapOf("Referer" to embed)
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
        private const val UA_ESCRITORIO =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
