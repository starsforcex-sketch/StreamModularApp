package com.streammodular.app.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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

    companion object {
        fun defaultOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }
    }
}
