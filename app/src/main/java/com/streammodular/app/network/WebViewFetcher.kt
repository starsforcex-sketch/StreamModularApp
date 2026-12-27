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

    /**
     * @param interactuar si es true, además **toca el primer servidor** de la página de un
     * capítulo antes de leerla (varios sitios sólo insertan el reproductor al hacer clic).
     */
    suspend fun html(url: String, esperaMs: Long = 3000L, interactuar: Boolean = false): String? {
        if (url.isBlank()) return null
        return withContext(Dispatchers.Main.immediate) {
            runCatching {
                suspendCancellableCoroutine { cont -> cargar(url, esperaMs, interactuar, cont) }
            }.getOrNull()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun cargar(
        url: String,
        esperaMs: Long,
        interactuar: Boolean,
        cont: CancellableContinuation<String?>
    ) {
        val vista = runCatching { WebView(appContext) }.getOrNull()
        if (vista == null) {
            if (cont.isActive) cont.resume(null)
            return
        }
        var cerrado = false
        // Enlaces que el sitio abre en ventanas emergentes (los reproductores suelen salir así).
        val emergentes = mutableListOf<String>()
        val hostOriginal = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")

        fun terminar(resultadoHtml: String?) {
            if (cerrado) return
            cerrado = true
            val resultado = if (emergentes.isEmpty()) {
                resultadoHtml
            } else {
                val extra = emergentes.distinct().joinToString("") { "<iframe src=\"$it\"></iframe>" }
                (resultadoHtml ?: "") + extra
            }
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
            vista.webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message
                ): Boolean {
                    if (!interactuar) return false
                    runCatching {
                        val hija = WebView(appContext)
                        hija.settings.javaScriptEnabled = true
                        hija.webViewClient = object : WebViewClient() {
                            override fun onPageStarted(v: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                url?.takeIf { it.startsWith("http") }?.let { emergentes += it }
                            }

                            override fun shouldOverrideUrlLoading(
                                v: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                request?.url?.toString()?.takeIf { it.startsWith("http") }
                                    ?.let { emergentes += it }
                                return true
                            }
                        }
                        (resultMsg.obj as WebView.WebViewTransport).webView = hija
                        resultMsg.sendToTarget()
                    }
                    return true
                }
            }
            vista.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: android.graphics.Bitmap?) {
                    val destino = pageUrl.orEmpty()
                    if (destino.startsWith("http") && !destino.contains(hostOriginal)) {
                        emergentes += destino
                    }
                }

                override fun onPageFinished(view: WebView, pageUrl: String) {
                    if (interactuar) {
                        // Primero se toca el servidor y se espera a que inserte el reproductor.
                        runCatching { view.evaluateJavascript(JS_TOCAR_SERVIDOR) {} }
                        manejador.postDelayed({
                            if (cerrado) return@postDelayed
                            runCatching {
                                view.evaluateJavascript(JS_HTML) { valor -> terminar(decodificar(valor)) }
                            }.onFailure { terminar(null) }
                        }, esperaMs + 3_000L)
                    } else {
                        manejador.postDelayed({
                            if (cerrado) return@postDelayed
                            runCatching {
                                view.evaluateJavascript(JS_HTML) { valor -> terminar(decodificar(valor)) }
                            }.onFailure { terminar(null) }
                        }, esperaMs)
                    }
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
            manejador.postDelayed({ terminar(null) }, esperaMs + if (interactuar) 14_000L else 9_000L)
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

        /** Toca el primer botón de servidor para que el sitio dibuje su reproductor. */
        private val JS_TOCAR_SERVIDOR = """
            (function(){
              try{
                var candidatos = ['li[data-server]','[data-code]','[data-src]','.opt li','.servers li',
                  '.ListServers li','#servers li','ul.Servers li','.server','.btn-server',
                  '.opciones li','.options li','.player-options li','a.server'];
                var el = null;
                for (var i=0;i<candidatos.length && !el;i++){
                  var n = document.querySelectorAll(candidatos[i]);
                  if (n.length) el = n[0];
                }
                if (!el){
                  var todos = document.querySelectorAll('a,li,button');
                  for (var j=0;j<todos.length;j++){
                    var t = (todos[j].textContent||'').toLowerCase();
                    if (t.indexOf('opción')>=0 || t.indexOf('opcion')>=0 ||
                        t.indexOf('filemoon')>=0 || t.indexOf('streamwish')>=0 ||
                        t.indexOf('voe')>=0 || t.indexOf('dood')>=0 ||
                        t.indexOf('uqload')>=0 || t.indexOf('mp4upload')>=0){
                      el = todos[j];
                      break;
                    }
                  }
                }
                if (el){ el.click(); return 'click'; }
              }catch(e){}
              return 'no';
            })()
        """.trimIndent()

        private const val JS_HTML =
            "(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})()"
    }
}
