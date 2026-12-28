package com.streammodular.app.extractor

import android.content.Context
import com.ead.lib.moongetter.MoonFactory
import com.ead.lib.moongetter.MoonGetter
import com.ead.lib.moongetter.client.cookie.managment.MoonCookie
import com.ead.lib.moongetter.client.ktor.KtorMoonClient
import com.ead.lib.moongetter.client.trust.manager.MoonTrust
import com.ead.lib.moongetter.models.builder.Engine
import com.ead.lib.moongetter.server.bundle.serverBundle
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.scanner.StreamUrlUtils
import io.ktor.client.engine.cio.CIO
import io.ktor.http.Cookie
import io.ktor.http.Url
import java.net.HttpCookie
import java.net.URI
import java.net.CookieManager as JavaCookieManager
import java.net.CookiePolicy
import com.streammodular.app.util.intentarSeguro

/**
 * Puente con MoonGetter (https://github.com/darkryh/MoonGetter), la biblioteca que ya trae
 * extractores para Streamtape, Mp4Upload, Sendvid, Filemoon, Vidhide, Hexload, 1CloudFile,
 * Doodstream, Uqload, Google Drive, Mediafire y compañía.
 *
 * Se usa como **tercera capa**: primero el enlace directo, después nuestros extractores
 * portados y, si ninguno saca el video, se le pregunta a MoonGetter. Todo va envuelto en
 * intentarSeguro: si la librería falla o no está, la app sigue funcionando igual que antes.
 */
object MoonGetterBridge {

    @Volatile private var iniciado = false

    @Volatile private var disponible = false

    /** Crea el motor una sola vez por proceso. */
    fun iniciar(context: Context) {
        if (iniciado) return
        iniciado = true
        disponible = intentarSeguro {
            MoonGetter.start(
                MoonFactory.Builder()
                    .setClient(
                        KtorMoonClient(
                            engineFactory = CIO,
                            cookieManagement = GalletasJava(),
                            trustManager = MoonTrust.Manager.newEmptyFactory()
                        )
                    )
                    .setTimeout(45_000L)
                    .setEngine(Engine.Builder().onCore(serverBundle).build())
            )
            true
        }.getOrDefault(false)
    }

    /** ¿MoonGetter reconoce este hosting? Evita gastar red en URLs que no sabe abrir. */
    fun reconoce(url: String): Boolean {
        if (!disponible || url.isBlank()) return false
        return intentarSeguro { !MoonGetter.identifier(url).isNullOrBlank() }.getOrDefault(false)
    }

    /** Extrae los enlaces directos del servidor, si la librería los encuentra. */
    suspend fun resolver(url: String): List<VideoServer> {
        if (!disponible || url.isBlank()) return emptyList()
        val servidor = intentarSeguro { MoonGetter.getOrNull(url) }.getOrNull() ?: return emptyList()
        val nombre = intentarSeguro { servidor.name }.getOrDefault("MoonGetter")
        return intentarSeguro {
            servidor.videos.mapNotNull { video ->
                val enlace = video.request.url
                if (enlace.isBlank()) return@mapNotNull null
                val tipo = StreamUrlUtils.detectStreamType(enlace).let {
                    if (it == StreamType.UNKNOWN) StreamType.MP4 else it
                }
                VideoServer(
                    name = nombre,
                    url = enlace,
                    quality = video.quality?.takeIf { it.isNotBlank() }
                        ?: StreamUrlUtils.detectQuality(enlace),
                    streamType = tipo,
                    headers = video.request.headers.orEmpty() + mapOf("Referer" to url),
                    embedUrl = url
                )
            }.distinctBy { it.url }
        }.getOrDefault(emptyList())
    }

    /** Cookies de sesión con el gestor de Java: algunos hostings las piden para servir el video. */
    private class GalletasJava : MoonCookie.Management {

        private val almacen = JavaCookieManager(null, CookiePolicy.ACCEPT_ALL)

        override suspend fun get(requestUrl: Url): List<Cookie> = intentarSeguro {
            val uri = URI(requestUrl.toString())
            almacen.cookieStore.cookies
                .filter { galleta ->
                    val dominio = galleta.domain?.removePrefix(".")
                    galleta.domain == null || dominio.isNullOrBlank() ||
                        requestUrl.host.endsWith(dominio, ignoreCase = true)
                }
                .map { galleta ->
                    Cookie(
                        name = galleta.name,
                        value = galleta.value,
                        domain = galleta.domain ?: requestUrl.host,
                        path = galleta.path ?: "/",
                        secure = galleta.secure
                    )
                }
        }.getOrDefault(emptyList())

        override suspend fun addCookie(requestUrl: Url, cookie: Cookie) {
            intentarSeguro {
                val httpCookie = HttpCookie(cookie.name, cookie.value).apply {
                    domain = cookie.domain?.takeIf { it.isNotBlank() } ?: requestUrl.host
                    path = cookie.path?.takeIf { it.isNotBlank() } ?: "/"
                    secure = cookie.secure
                }
                almacen.cookieStore.add(URI(requestUrl.toString()), httpCookie)
            }
            Unit
        }

        override fun close() = Unit
    }
}
