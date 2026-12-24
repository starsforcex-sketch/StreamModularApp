package com.streammodular.app.network

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellableContinuation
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
 * capítulos y los servidores por JavaScript. Con esto la app ve lo mismo que el navegador.
 *
 * Todo tiene temporizador propio: si la página no responde, se devuelve null en vez de
 * dejar la ficha cargando para siempre.
 */
class WebViewFetcher(context: Context) {

    private val appContext = context.applicationContext

    private val manejador = Handler(Looper.getMainLooper())

    suspend fun html(url: String, esperaMs: Long = 3000L): String? {
        if (url.isBlank()) return null
        return withContext(Dispatchers.Main.immediate) {
            runCatching { suspendCancellableCoroutine { cont -> cargar(url, esperaMs, cont) } }
                .getOrNull()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun cargar(url: String, esperaMs: Long, cont: CancellableContinuation<String?>) {
        val vista = runCatching { WebView(appContext) }.getOrNull()
        if (vista == null) {
            if (cont.isActive) cont.resume(null)
            return
        }
        var cerrado = false

        fun terminar(resultado: String?) {
            if (cerrado) return
            cerrado = true
            runCatching { manejador.removeCallbacksAndMessages(null) }
            runCatching {
                vista.stopLoading()
                (vista.parent as? ViewGroup)?.removeView(vista)
                vista.destroy()
            }
            runCatching {
                val caja = contenedor
                contenedor = null
                if (caja != null) (caja.parent as? ViewGroup)?.removeView(caja)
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
                    manejador.postDelayed({
                        if (cerrado) return@postDelayed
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
            adjuntar(vista)
            vista.loadUrl(url)
            // Tope duro: si la página nunca avisa que terminó, se corta acá.
            manejador.postDelayed({ terminar(null) }, esperaMs + 9_000L)
        }.onFailure { terminar(null) }

        cont.invokeOnCancellation { terminar(null) }
    }

    /**
     * Cuelga la WebView de la ventana actual en un rincón de 1x1 píxel: así el sitio se
     * dibuja igual que en el navegador (varias páginas no ejecutan su JavaScript sin ventana).
     */
    private var contenedor: android.widget.FrameLayout? = null

    private fun adjuntar(vista: WebView) {
        val pantalla = actividad ?: return
        if (pantalla.isFinishing || pantalla.isDestroyed) return
        runCatching {
            val raiz = pantalla.window?.decorView as? ViewGroup ?: return
            val caja = android.widget.FrameLayout(pantalla)
            caja.alpha = 0.01f
            raiz.addView(caja, ViewGroup.LayoutParams(1, 1))
            caja.addView(vista, ViewGroup.LayoutParams(1, 1))
            contenedor = caja
        }
    }

    /** evaluateJavascript devuelve un literal JSON: hay que desescaparlo. */
    private fun decodificar(valor: String?): String? {
        val texto = valor?.trim().orEmpty()
        if (texto.isEmpty() || texto == "null" || texto == "\"\"") return null
        val limpio = runCatching { Json.parseToJsonElement(texto).jsonPrimitive.content }.getOrNull()
            ?: return texto.takeIf { it.startsWith("<") }
        return limpio.takeIf { it.trim().length > 300 }
    }

    companion object {
        /** La pantalla actual, para colgar la WebView oculta de su ventana. */
        @Volatile
        var actividad: android.app.Activity? = null

        private const val USER_AGENT_ESCRITORIO =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"

        private const val JS_HTML =
            "(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})()"
    }
}
