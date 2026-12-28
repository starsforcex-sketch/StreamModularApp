package com.streammodular.app.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class HttpResponseData(
    val url: String,
    val statusCode: Int,
    val contentType: String,
    val body: String
)

class HttpClient(
    private val client: OkHttpClient = defaultOkHttpClient()
) {
    suspend fun fetchText(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): HttpResponseData = withContext(Dispatchers.IO) {
        val requestBuilder = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")

        headers.forEach { (k, v) -> requestBuilder.header(k, v) }

        client.newCall(requestBuilder.build()).execute().use { response ->
            val finalUrl = response.request.url.toString()
            val contentType = response.header("Content-Type").orEmpty()
            val body = response.body?.string().orEmpty()
            HttpResponseData(
                url = finalUrl,
                statusCode = response.code,
                contentType = contentType,
                body = body
            )
        }
    }

    /** POST de formulario (muchos sitios piden sus servidores por AJAX). */
    suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap()
    ): HttpResponseData = withContext(Dispatchers.IO) {
        val cuerpo = form.entries.joinToString("&") { (k, v) ->
            java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v, "UTF-8")
        }
        val requestBuilder = Request.Builder()
            .url(url)
            .post(cuerpo.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
            .header("X-Requested-With", "XMLHttpRequest")

        headers.forEach { (k, v) -> requestBuilder.header(k, v) }

        client.newCall(requestBuilder.build()).execute().use { response ->
            HttpResponseData(
                url = response.request.url.toString(),
                statusCode = response.code,
                contentType = response.header("Content-Type").orEmpty(),
                body = response.body?.string().orEmpty()
            )
        }
    }

    companion object {
        /**
         * Galletas compartidas por **todas** las peticiones del motor.
         *
         * Sin esto, un sitio que trabaja con sesión (se lee el token de la ficha y después se
         * pide la lista por AJAX) contesta 419/403: el token pertenece a una sesión que se
         * tiraba a la basura en la petición siguiente. Los reproductores también las usan
         * para las capturas, así que se guardan por host.
         */
        val galletas: okhttp3.CookieJar = GalletasEnMemoria()

        fun defaultOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .cookieJar(galletas)
                .build()
        }
    }
}

/**
 * Tarro de galletas mínimo en memoria (el de OkHttp por defecto no guarda nada).
 * Guarda por host, respeta vencimiento y el camino de la galleta.
 */
internal class GalletasEnMemoria : okhttp3.CookieJar {

    private val porHost = java.util.concurrent.ConcurrentHashMap<String, List<okhttp3.Cookie>>()

    override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
        if (cookies.isEmpty()) return
        val previas = porHost[url.host].orEmpty().toMutableList()
        for (nueva in cookies) {
            previas.removeAll { it.name == nueva.name && it.path == nueva.path }
            previas += nueva
        }
        // Un techo prudente: ningún sitio necesita miles de galletas.
        porHost[url.host] = previas.takeLast(60)
    }

    override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
        val ahora = System.currentTimeMillis()
        val vivas = porHost[url.host].orEmpty()
            .filter { it.expiresAt > ahora && url.encodedPath.startsWith(it.path) }
        if (vivas.isNotEmpty()) porHost[url.host] = vivas
        return vivas
    }
}
