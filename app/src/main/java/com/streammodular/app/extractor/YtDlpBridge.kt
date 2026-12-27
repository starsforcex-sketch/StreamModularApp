package com.streammodular.app.extractor

import android.content.Context
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.scanner.StreamUrlUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

/**
 * yt-dlp embebido: la misma base de extractores que usa Seal y la que mantiene la
 * comunidad todos los días. Tiene extractores **dedicados** para Filemoon, Mixdrop,
 * Streamwish, Vidhide, Voe, Doodstream, Lulustream, Uqload, Okru, Streamtape y más,
 * cosa que los extractores por heurística (y MoonGetter) no pueden hacer.
 *
 * Todo va por reflexión y envuelto en runCatching: si la librería no está, no arrancó
 * o cambió su API, la app sigue funcionando con las capas de siempre. Nunca rompe nada.
 */
object YtDlpBridge {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile private var iniciando = false
    @Volatile private var listo = false

    /** Última novedad del motor (se muestra en Diagnóstico). */
    @Volatile var estado: String = "sin iniciar"
        private set

    /** Hostings donde yt-dlp tiene extractor propio y vale la pena preguntarle. */
    private val HOSTS = listOf(
        "mixdrop", "bysesukior", "filemoon", "streamwish", "dhcplay", "sfile", "swhoi",
        "vidhide", "movearnpre", "vadhide", "lulustream", "luluvdo", "voe", "dood",
        "ds2play", "d0000d", "dsvplay", "streamtape", "ok.ru", "okru", "mp4upload",
        "uqload", "netu", "hqq", "waaw", "vidguard", "listeamed", "filelions",
        "streamhide", "sendvid", "hexload", "1cloudfile", "streamsb", "yourupload",
        "filemoon.sx", "hgcloud", "guccihide", "vhide", "mmdplay"
    )

    /** Enlaces ya resueltos en esta sesión (yt-dlp tarda unos segundos: no se repite). */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<VideoServer>>()

    fun reconoce(url: String): Boolean {
        val host = runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        if (host.isBlank()) return false
        return HOSTS.any { host.contains(it) }
    }

    private const val CLASE_MOTOR = "com.yausername.youtubedl_android.YoutubeDL"

    /** Instancia del motor (reflexión: si cambia la API, se degrada sin romper el build). */
    private fun motor(): Any? {
        val clase = runCatching { Class.forName(CLASE_MOTOR) }.getOrNull() ?: return null
        // 1) getInstance() estático (@JvmStatic).
        runCatching { clase.getMethod("getInstance").invoke(null) }.getOrNull()?.let { return it }
        // 2) getInstance() dentro del companion (Kotlin sin @JvmStatic).
        runCatching {
            val companion = clase.getField("Companion").get(null)
            companion.javaClass.getMethod("getInstance").invoke(companion)
        }.getOrNull()?.let { return it }
        // 3) Ya es un objeto único: se usa la instancia del companion / INSTANCE.
        runCatching { clase.getField("INSTANCE").get(null) }.getOrNull()?.let { return it }
        return runCatching { clase.getField("Companion").get(null) }.getOrNull()
    }

    /** Arranca Python + yt-dlp en segundo plano (la primera vez tarda unos segundos). */
    fun iniciar(context: Context) {
        if (iniciando || listo) return
        iniciando = true
        Thread {
            // Se espera a que la app termine de abrir: extraer Python tarda unos segundos
            // y no debe competir con el arranque ni con el catálogo.
            runCatching { Thread.sleep(6_000L) }
            val app = context.applicationContext
            val instancia = motor()
            if (instancia == null) {
                estado = "yt-dlp no disponible"
                iniciando = false
                return@Thread
            }
            runCatching {
                val init = instancia.javaClass.methods.first {
                    it.name == "init" && it.parameterCount == 1
                }
                init.invoke(instancia, app)
                estado = "python ok"
            }.onFailure {
                estado = "python no arrancó: ${it::class.simpleName}"
                iniciando = false
                return@Thread
            }
            // yt-dlp se actualiza solo: los extractores cambian todas las semanas y
            // congelarlos es quedarse sin Filemoon en un mes.
            runCatching {
                val update = instancia.javaClass.methods.firstOrNull {
                    it.name == "update" && it.parameterCount == 1
                }
                update?.invoke(instancia, app)
                val version = runCatching {
                    instancia.javaClass.methods
                        .firstOrNull { it.name == "getVersion" && it.parameterCount == 0 }
                        ?.invoke(instancia) as? String
                }.getOrNull()
                estado = "yt-dlp ${version ?: "listo"}"
            }.onFailure {
                estado = "yt-dlp sin actualizar (${it::class.simpleName})"
            }
            listo = true
            iniciando = false
        }.apply { isDaemon = true }.start()
    }

    /** Enlaces directos del hosting, o lista vacía si yt-dlp no lo reconoce. */
    suspend fun resolver(embedUrl: String): List<VideoServer> = kotlinx.coroutines.withContext(
        kotlinx.coroutines.Dispatchers.IO
    ) {
        if (embedUrl.isBlank()) return@withContext emptyList()
        // Mientras Python arranca o se actualiza, no se cuelga la extracción: se sigue
        // con las demás capas y en la próxima se intenta.
        if (!listo) return@withContext emptyList()
        cache[embedUrl]?.let { if (it.isNotEmpty()) return@withContext it }

        val salidaJson = ejecutar(embedUrl, listOf("-j", "--no-warnings", "--no-playlist"))
        val servidores = parsearJson(salidaJson, embedUrl)
            .ifEmpty { parsearPlano(ejecutar(embedUrl, listOf("-g", "--no-warnings", "--no-playlist")), embedUrl) }

        if (servidores.isNotEmpty()) cache[embedUrl] = servidores
        servidores
    }

    /**
     * Llama a `YoutubeDL.execute(...)` por reflexión y devuelve la salida estándar.
     * Se prueban las firmas conocidas: si la librería cambia, se degrada a vacío.
     */
    private fun ejecutar(url: String, opciones: List<String>): String? {
        if (estado.startsWith("python no arrancó") || estado == "yt-dlp no disponible") return null
        return runCatching {
            val instancia = motor() ?: return@runCatching null
            val clasePeticion = Class.forName("com.yausername.youtubedl_android.YoutubeDLRequest")
            val peticion = clasePeticion.getConstructor(String::class.java).newInstance(url)
            val addOption = clasePeticion.methods.firstOrNull {
                it.name == "addOption" && it.parameterCount == 1
            }
            opciones.forEach { opcion -> addOption?.invoke(peticion, opcion) }

            for (metodo in instancia.javaClass.methods.filter { it.name == "execute" }
                .sortedBy { it.parameterCount }) {
                val argumentos = when (metodo.parameterCount) {
                    1 -> arrayOf<Any?>(peticion)
                    2 -> arrayOf<Any?>(peticion, null)
                    else -> continue
                }
                val respuesta = runCatching { metodo.invoke(instancia, *argumentos) }.getOrNull()
                    ?: continue
                textoDe(respuesta)?.let { return@runCatching it }
            }
            null
        }.getOrNull()
    }

    /** `YoutubeDLResponse.out`, o el propio texto si devolvió un String. */
    private fun textoDe(respuesta: Any): String? {
        if (respuesta is String) return respuesta
        runCatching {
            respuesta.javaClass.getMethod("getOut").invoke(respuesta) as? String
        }.getOrNull()?.let { return it }
        runCatching {
            respuesta.javaClass.getField("out").get(respuesta) as? String
        }.getOrNull()?.let { return it }
        return null
    }

    /** `yt-dlp -j`: JSON con `url`, `http_headers`, `ext`. */
    private fun parsearJson(salida: String?, embedUrl: String): List<VideoServer> {
        if (salida.isNullOrBlank()) return emptyList()
        val salida2 = mutableListOf<VideoServer>()
        for (linea in salida.lineSequence()) {
            val texto = linea.trim()
            if (!texto.startsWith("{")) continue
            val objeto = runCatching { json.parseToJsonElement(texto) as JsonObject }.getOrNull()
                ?: continue
            val cabeceras = mutableMapOf<String, String>()
            (objeto["http_headers"] as? JsonObject)?.forEach { (clave, valor) ->
                (valor as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?.let { cabeceras[clave] = it }
            }
            if (cabeceras.keys.none { it.equals("Referer", true) }) {
                cabeceras["Referer"] = origenDe(embedUrl)
            }
            val formato = (objeto["format_id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val calidad = (objeto["format_note"] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: (objeto["height"] as? JsonPrimitive)?.contentOrNull?.let { "${it}p" }
                ?: StreamUrlUtils.detectQuality(embedUrl)

            fun agregar(url: String?) {
                val limpio = url?.replace("\\/", "/")?.trim().orEmpty()
                if (!limpio.startsWith("http")) return
                if (salida2.any { it.url == limpio }) return
                salida2 += construir(limpio, calidad, formato, cabeceras, embedUrl)
            }

            agregar((objeto["url"] as? JsonPrimitive)?.contentOrNull)
            (objeto["requested_formats"] as? kotlinx.serialization.json.JsonArray)?.forEach { item ->
                agregar(((item as? JsonObject)?.get("url") as? JsonPrimitive)?.contentOrNull)
            }
        }
        return salida2
    }

    /** `yt-dlp -g`: una URL por línea. */
    private fun parsearPlano(salida: String?, embedUrl: String): List<VideoServer> {
        if (salida.isNullOrBlank()) return emptyList()
        return salida.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("http") }
            .distinct()
            .take(4)
            .map { url ->
                construir(
                    url,
                    StreamUrlUtils.detectQuality(url),
                    "",
                    mapOf("Referer" to origenDe(embedUrl)),
                    embedUrl
                )
            }
            .toList()
    }

    private fun construir(
        url: String,
        calidad: String,
        formato: String,
        cabeceras: Map<String, String>,
        embedUrl: String
    ): VideoServer {
        val tipo = StreamUrlUtils.detectStreamType(url).let {
            if (it == StreamType.UNKNOWN) StreamType.MP4 else it
        }
        val nombre = when {
            formato.isNotBlank() -> "yt-dlp · $formato"
            else -> "Video"
        }
        return VideoServer(
            name = nombre,
            url = url,
            quality = calidad.ifBlank { StreamUrlUtils.detectQuality(url) },
            streamType = tipo,
            headers = cabeceras,
            embedUrl = embedUrl
        )
    }

    private fun origenDe(url: String): String = runCatching {
        val parsed = URI(url)
        if (parsed.scheme.isNullOrBlank() || parsed.host.isNullOrBlank()) {
            ""
        } else {
            "${parsed.scheme}://${parsed.host}/"
        }
    }.getOrDefault("")
}
