package com.streammodular.app.network

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.resume

/**
 * Descarga el HTML de una página **ejecutando su JavaScript** en una WebView oculta.
 *
 * Muchos sitios (AnimeFLV y varios clones) entregan la página "vacía" y arman la lista de
 * capítulos y los servidores por JavaScript. Con esto la app ve exactamente lo que ve el
 * navegador, y el motor de planillas puede leerlo.
 */
class WebViewFetcher(context: Context) {

    private val appContext = context.applicationContext

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun html(url: String, esperaMs: Long = 3000L): String? {
        if (url.isBlank()) return null
        return withContext(Dispatchers.Main.immediate) {
            runCatching { suspendCancellableCoroutine { cont -> cargar(url, esperaMs, cont) } }
                .getOrNull()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun cargar(
        url: String,
        esperaMs: Long,
        cont: kotlinx.coroutines.CancellableContinuation<String?>
    ) {
        val vista = runCatching { WebView(appContext) }.getOrNull()
        if (vista == null) {
            if (cont.isActive) cont.resume(null)
            return
        }
        var cerrado = false

        fun terminar(resultado: String?) {
            if (cerrado) return
            cerrado = true
            runCatching {
                vista.stopLoading()
                (vista.parent as? ViewGroup)?.removeView(vista)
                vista.destroy()
            }
            if (cont.isActive) cont.resume(resultado)
        }

        runCatching {
            vista.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                loadsImagesAutomatically = false
                blockNetworkImage = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                userAgentString = USER_AGENT_ESCRITORIO
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(vista, true)
            vista.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, pageUrl: String) {
                    view.postDelayed({
                        runCatching {
                            view.evaluateJavascript(JS_HTML) { valor -> terminar(decodificar(valor)) }
                        }.onFailure { terminar(null) }
                    }, esperaMs)
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    if (request.isForMainFrame) terminar(null)
                }
            }
            vista.loadUrl(url)
            // Si la página nunca termina de cargar, no se deja la ficha colgada.
            vista.postDelayed({ terminar(null) }, esperaMs + 12_000L)
        }.onFailure { terminar(null) }

        cont.invokeOnCancellation { terminar(null) }
    }

    /** evaluateJavascript devuelve un literal JSON: hay que desescaparlo. */
    private fun decodificar(valor: String?): String? {
        val texto = valor?.trim().orEmpty()
        if (texto.isEmpty() || texto == "null" || texto == "\"\"") return null
        val limpio = runCatching { Json.parseToJsonElement(texto).jsonPrimitive.content }.getOrNull()
            ?: return texto.takeIf { it.startsWith("<") }
        return limpio.takeIf { it.trim().length > 300 }
    }

    private companion object {
        const val USER_AGENT_ESCRITORIO =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"

        const val JS_HTML =
            "(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})()"
    }
}
