package com.streammodular.app.extractor

import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import java.net.URI

/**
 * Limpieza de la lista de servidores.
 *
 * Los sitios (sobre todo AnimeFLV y clones) mezclan entre los reproductores publicidad
 * servida como `.mp4`, píxeles de analítica y redirecciones raras. Al capturar los medios
 * con la WebView oculta eso se colaba como "Mp4upload" repetido, y al no ser reproducibles
 * el botón abría Chrome. Acá se descarta la basura y se agrupan los repetidos.
 */
object FiltroServidores {

    /** Hosts que nunca son un reproductor de video. */
    private val HOSTS_ANUNCIO = listOf(
        "doubleclick", "googlesyndication", "google-analytics", "googletagmanager",
        "googleadservices", "google-analytics.com", "adsystem", "adservice", "criteo",
        "taboola", "outbrain", "popads", "popcash", "propellerads", "exoclick",
        "exosrv", "juicyads", "adsterra", "hilltopads", "clickadu", "adcash",
        "trafficjunky", "onclickads", "mgid.com", "zedo", "revcontent", "adnxs",
        "rubiconproject", "pubmatic", "sharethrough", "scorecardresearch",
        "quantserve", "cloudflareinsights", "hotjar", "sentry.io", "crashlytics",
        "onesignal", "browser-update", "prudycrest.cfd", "ccopyright.org",
        "facebook.net", "fbcdn.net", "yandex.ru/ads", "amazon-adsystem"
    )

    /**
     * Hosts que sólo sirven para descargar (o cifran el video para su propia app): acá nunca
     * van a reproducir, así que no se muestran como botón muerto.
     */
    private val HOSTS_SIN_REPRODUCCION = listOf(
        "mediafire", "mega.nz", "mega.co.nz", "1fichier", "drive.google", "zippyshare", "racaty"
    )

    /** Rutas que sí son la página de un reproductor (embed). */
    private val RUTAS_REPRODUCTOR = listOf(
        "/e/", "/embed", "/player", "/v/", "/d/", "/f/", "/watch", "/video",
        "/iframe", "/play/", "/stream/"
    )

    fun hostDe(url: String): String = runCatching {
        URI(url).host.orEmpty().lowercase()
    }.getOrDefault("")

    fun esAnuncio(url: String): Boolean {
        val host = hostDe(url)
        if (host.isBlank()) return true
        return HOSTS_ANUNCIO.any { host.contains(it) }
    }

    /** Extensiones que nunca son un video. */
    /** Páginas de reproductor legítimas (netu/watch_video.php, embeds .html…). */
    private val PAGINAS_WEB = setOf("php", "html", "htm", "aspx", "jsp", "cgi")

    private val EXTENSIONES_NO_VIDEO = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "svg", "ico", "bmp", "css", "js",
        "woff", "woff2", "ttf", "eot", "json", "xml", "txt", "map"
    )

    /**
     * Descarta lo que no puede ser un servidor: anuncios, analítica, imágenes y enlaces
     * raros que no son ni un video ni la página de un reproductor.
     */
    fun esBasura(server: VideoServer): Boolean {
        val url = server.url.trim()
        if (url.isBlank() || !url.startsWith("http")) return true
        if (esAnuncio(url)) return true
        if (HOSTS_SIN_REPRODUCCION.any { hostDe(url).contains(it) }) return true

        val sinParametros = url.substringBefore('?').substringBefore('#')
        val extension = sinParametros.substringAfterLast('.', "").lowercase()
        // Una imagen, un CSS o un JS no son un servidor, ni aunque vengan como EMBED.
        val paginaDelSitio = extension in PAGINAS_WEB && server.streamType == StreamType.EMBED
        if (extension in EXTENSIONES_NO_VIDEO && !paginaDelSitio) return true

        // Un tipo conocido (HLS, DASH, MP4, EMBED…) ya está validado por quien lo creó.
        if (server.streamType != StreamType.UNKNOWN) return false

        // Desconocido: sólo se acepta si parece la página de un reproductor.
        val ruta = runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault("").ifBlank {
            url.substringAfter("://", "").substringAfter('/', "").lowercase()
        }
        return RUTAS_REPRODUCTOR.none { ruta.contains(it) }
    }

    /** Hostings que sí pueden servir un .mp4 suelto como video real. */
    private val HOSTS_VIDEO = listOf(
        "mp4upload", "mixdrop", "bysesukior", "filemoon", "dhcplay", "movearnpre",
        "vidhide", "streamwish", "lulustream", "luluvdo", "dood", "ds2play", "d000d",
        "streamtape", "voe", "ok.ru", "mycdn.me", "uqload", "vidguard", "listeamed",
        "netu", "hqq", "waaw", "sendvid", "hexload", "1cloudfile", "streamsb",
        "yourupload", "hexload", "mp4upload.com", "cdnvideo", "akamaized",
        "cloudfront", "video-downloads", "googlevideo"
    )

    /**
     * ¿La captura del video vale la pena? Los anuncios se sirven igual que un video
     * (`.mp4` desde un dominio publicitario), así que sólo se aceptan listas HLS/DASH
     * o un archivo que venga del mismo sitio del embed / de un hosting conocido.
     */
    fun capturaCreible(embedUrl: String, url: String): Boolean {
        if (esAnuncio(url) || !url.startsWith("http")) return false
        val limpio = url.substringBefore('?').substringBefore('#').lowercase()
        val esLista = limpio.endsWith(".m3u8") || limpio.endsWith(".mpd") ||
            limpio.contains("/hls/") || limpio.contains("manifest")
        if (esLista) return true
        val host = hostDe(url)
        if (host.isBlank()) return false
        val hostEmbed = hostDe(embedUrl)
        if (hostEmbed.isNotBlank() && (host == hostEmbed || host.endsWith(".$hostEmbed") ||
                hostEmbed.endsWith(".$host"))
        ) {
            return true
        }
        return HOSTS_VIDEO.any { host.contains(it) }
    }

    /**
     * Saca la basura, junta los repetidos del mismo hosting (mismo tipo y misma calidad)
     * y pone primero lo que se reproduce directo.
     */
    fun limpiar(servidores: List<VideoServer>, maximo: Int = 16): List<VideoServer> {
        val porHosting = LinkedHashMap<String, VideoServer>()
        for (server in servidores) {
            if (esBasura(server)) continue
            val clave = hostDe(server.url) + "|" + server.streamType.name + "|" + server.quality
            val previo = porHosting[clave]
            if (previo == null || (!previo.isDirectPlayable && server.isDirectPlayable)) {
                porHosting[clave] = server
            }
        }
        return porHosting.values
            .sortedByDescending { it.isDirectPlayable }
            .take(maximo)
    }
}
