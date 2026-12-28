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
import com.streammodular.app.util.intentarSeguro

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

    /** Vueltas al embed cuando una emergente saca la página del reproductor. */
    private val maxVueltas = 6

    /** Ventanas emergentes que se vigilan a la vez (las demás se descartan). */
    private val maxHijas = 3

    /**
     * @param interactuar si es true, además **toca el primer servidor** de la página de un
     * capítulo antes de leerla (varios sitios sólo insertan el reproductor al hacer clic).
     */
    suspend fun html(url: String, esperaMs: Long = 3000L, interactuar: Boolean = false): String? {
        if (url.isBlank()) return null
        return withContext(Dispatchers.Main.immediate) {
            intentarSeguro {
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
        val vista = intentarSeguro { WebView(appContext) }.getOrNull()
        if (vista == null) {
            if (cont.isActive) cont.resume(null)
            return
        }
        var cerrado = false
        // Enlaces que el sitio abre en ventanas emergentes (los reproductores suelen salir así).
        val emergentes = mutableListOf<String>()
        // Ventanas hijas creadas por el sitio: hay que destruirlas o quedan vivas para siempre.
        val hijas = mutableListOf<WebView>()
        val hostOriginal = intentarSeguro { java.net.URI(url).host.orEmpty() }.getOrDefault("")

        fun terminar(resultadoHtml: String?) {
            if (cerrado) return
            cerrado = true
            val resultado = if (emergentes.isEmpty()) {
                resultadoHtml
            } else {
                val extra = emergentes.distinct().joinToString("") { "<iframe src=\"$it\"></iframe>" }
                (resultadoHtml ?: "") + extra
            }
            intentarSeguro { manejador.removeCallbacksAndMessages(null) }
            intentarSeguro {
                vista.stopLoading()
                (vista.parent as? ViewGroup)?.removeView(vista)
                vista.destroy()
            }
            destruirHijas(hijas)
            sacarCajas()
            if (cont.isActive) cont.resume(resultado)
        }

        intentarSeguro {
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
                    intentarSeguro {
                        val hija = WebView(appContext)
                        hijas += hija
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
                        intentarSeguro { view.evaluateJavascript(JS_TOCAR_SERVIDOR) {} }
                        manejador.postDelayed({
                            if (cerrado) return@postDelayed
                            intentarSeguro {
                                view.evaluateJavascript(JS_HTML) { valor -> terminar(decodificar(valor)) }
                            }.onFailure { terminar(null) }
                        }, esperaMs + 3_000L)
                    } else {
                        manejador.postDelayed({
                            if (cerrado) return@postDelayed
                            intentarSeguro {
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
            colgarDetras(vista, 1, 1)
            vista.loadUrl(url)
            // Tope duro: si la página nunca avisa que terminó, se corta acá.
            manejador.postDelayed({ terminar(null) }, esperaMs + if (interactuar) 14_000L else 9_000L)
        }.onFailure { terminar(null) }

        cont.invokeOnCancellation { terminar(null) }
    }

    /**
     * Cajas que se cuelgan de la ventana para que el sitio se dibuje como en un navegador
     * (varias páginas no ejecutan su JavaScript sin ventana). Se anotan todas: antes eran
     * dos campos sueltos y, si dos capturas se pisaban, la caja vieja quedaba colgada.
     */
    private val cajasColgadas = java.util.Collections.synchronizedList(
        mutableListOf<android.widget.FrameLayout>()
    )

    /**
     * Cuelga la WebView **detrás** de la interfaz de la app (índice 0 del contenedor de la
     * ventana) y casi invisible. Detrás es la clave: cuando se colgaba adelante, la caja
     * tapaba la esquina superior izquierda y se comía los toques, entre ellos la flecha de
     * volver de la ficha. Encima de la app se la veía apenas al fondo.
     */
    private fun colgarDetras(vista: WebView, ancho: Int, alto: Int) {
        val pantalla = actividad ?: return
        if (pantalla.isFinishing || pantalla.isDestroyed) return
        intentarSeguro {
            val raiz = pantalla.window?.decorView as? ViewGroup ?: return
            val caja = android.widget.FrameLayout(pantalla)
            caja.alpha = 0.01f
            caja.isClickable = false
            caja.isFocusable = false
            // Sin foco y sin toques: el motor invisible nunca debe recibir nada del usuario.
            caja.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            caja.isEnabled = false
            raiz.addView(caja, 0, ViewGroup.LayoutParams(ancho, alto))
            caja.addView(vista, ViewGroup.LayoutParams(ancho, alto))
            cajasColgadas += caja
        }
    }

    /** Descolga todas las cajas de esta captura (si no, quedan viviendo sobre la app). */
    private fun sacarCajas() {
        cajasColgadas.toList().forEach { caja ->
            intentarSeguro { (caja.parent as? ViewGroup)?.removeView(caja) }
            intentarSeguro { caja.removeAllViews() }
        }
        cajasColgadas.clear()
    }

    /** ¿Las dos direcciones son del mismo sitio (mismo dominio o subdominio)? */
    private fun mismoSitio(uno: String, otro: String): Boolean {
        fun host(direccion: String) = com.streammodular.app.extractor.FiltroServidores
            .hostDe(direccion).removePrefix("www.")
        val a = host(uno)
        val b = host(otro)
        if (a.isBlank() || b.isBlank()) return false
        return a == b || a.endsWith(".$b") || b.endsWith(".$a")
    }

    /** Respuesta vacía: corta anuncios sin romper la página. */
    private fun respuestaVacia(): android.webkit.WebResourceResponse =
        android.webkit.WebResourceResponse(
            "text/plain",
            "utf-8",
            java.io.ByteArrayInputStream(ByteArray(0))
        )

    /** Destruye las ventanas emergentes que abrió el sitio (si no, quedan vivas). */
    private fun destruirHijas(hijas: MutableList<WebView>) {
        hijas.toList().forEach { hija ->
            intentarSeguro {
                hija.stopLoading()
                (hija.parent as? ViewGroup)?.removeView(hija)
                hija.destroy()
            }
        }
        hijas.clear()
    }

    private fun esAnuncio(url: String): Boolean =
        com.streammodular.app.extractor.FiltroServidores.esAnuncio(url)

    /**
     * Video real capturado mientras el reproductor del sitio se ejecuta.
     * [headers] lleva lo que el CDN exige para servir el archivo: `Referer`, `Origin`,
     * `User-Agent` y la **cookie de sesión** que dejó el embed. Sin eso, el mismo enlace
     * que funciona en el navegador devuelve 403 desde ExoPlayer.
     */
    data class CapturaVideo(
        val url: String,
        val referer: String,
        val userAgent: String,
        val headers: Map<String, String> = emptyMap()
    )

    /**
     * Abre un reproductor embed en una WebView oculta, **deja que el sitio cargue su propio
     * player** y captura la dirección real del video (m3u8 / mp4 / mpd / m4s).
     *
     * Es el extractor universal: funciona aunque el enlace esté cifrado, ofuscado o armado
     * por JavaScript, porque no buscamos el enlace: esperamos a que el player lo pida.
     */
    suspend fun capturarStreams(url: String, esperaMs: Long = 9000L): List<CapturaVideo> {
        if (url.isBlank()) return emptyList()
        return withContext(Dispatchers.Main.immediate) {
            intentarSeguro {
                suspendCancellableCoroutine { cont -> capturar(url, esperaMs, cont) }
            }.getOrDefault(emptyList())
        }
    }

    private fun capturar(
        url: String,
        esperaMs: Long,
        cont: CancellableContinuation<List<CapturaVideo>>
    ) {
        val vista = intentarSeguro { WebView(appContext) }.getOrNull()
        if (vista == null) {
            if (cont.isActive) cont.resume(emptyList())
            return
        }
        var cerrado = false
        val hallados = linkedMapOf<String, CapturaVideo>()
        // Ventanas hijas creadas por el sitio: hay que destruirlas o quedan vivas para siempre.
        val hijas = mutableListOf<WebView>()
        // Vueltas al embed: es lo que se hace a mano cuando una emergente saca del player.
        var vueltas = 0
        var marco = url

        fun terminar() {
            if (cerrado) return
            cerrado = true
            intentarSeguro { manejador.removeCallbacksAndMessages(null) }
            intentarSeguro {
                vista.stopLoading()
                (vista.parent as? ViewGroup)?.removeView(vista)
                vista.destroy()
            }
            destruirHijas(hijas)
            sacarCajas()
            if (cont.isActive) cont.resume(ordenarCapturas(hallados.values.toList()))
        }

        fun anotar(destino: String, cabeceras: Map<String, String>?) {
            if (!esMedio(destino) || hallados.containsKey(destino)) return
            // Cabeceras reales del pedido: el CDN exige el mismo Referer/Origin y, casi
            // siempre, la cookie de sesión que dejó el embed.
            val reales = buildMap {
                cabeceras?.forEach { (clave, valor) -> if (valor.isNotBlank()) put(clave, valor) }
                if (none { it.key.equals("Referer", true) }) put("Referer", url)
                if (none { it.key.equals("User-Agent", true) }) put("User-Agent", USER_AGENT_ESCRITORIO)
                if (none { it.key.equals("Cookie", true) }) {
                    val galletas = intentarSeguro { CookieManager.getInstance().getCookie(destino) }
                        .getOrNull()
                    if (!galletas.isNullOrBlank()) put("Cookie", galletas)
                }
            }
            val referer = reales.entries.firstOrNull { it.key.equals("Referer", true) }?.value
                ?: reales.entries.firstOrNull { it.key.equals("Origin", true) }?.value
                ?: url
            val agente = reales.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                ?: USER_AGENT_ESCRITORIO
            hallados[destino] = CapturaVideo(destino, referer, agente, reales)
        }

        /** Corta en cuanto aparece un m3u8 (o sigue esperando). */
        fun buscar() {
            if (cerrado) return
            if (hallados.keys.any { esListaDeReproduccion(it) }) {
                terminar()
            } else {
                manejador.postDelayed({ buscar() }, 1_200L)
            }
        }

        /** Vuelve a la página del embed: equivale a "retroceder" a mano. */
        fun volverAlEmbed() {
            if (cerrado) return
            if (vueltas >= maxVueltas) {
                terminar()
                return
            }
            vueltas++
            intentarSeguro { vista.stopLoading() }
            intentarSeguro { vista.loadUrl(url, mapOf("Referer" to url)) }
        }

        /**
         * Ronda de toques sobre el reproductor: cierra cortinillas, esconde las capas de
         * anuncio y toca el play en varios puntos. Hay players que sólo arrancan al segundo
         * o tercer toque, porque el primero cae en la capa publicitaria.
         */
        fun rondasDeToque(destino: WebView) {
            val puntos = listOf(
                400L to 0.5f, 1_100L to 0.42f, 1_900L to 0.58f,
                2_700L to 0.5f, 3_500L to 0.46f
            )
            for ((retraso, punto) in puntos) {
                manejador.postDelayed({
                    if (cerrado) return@postDelayed
                    intentarSeguro { destino.evaluateJavascript(JS_MATAR_ANUNCIOS) {} }
                    intentarSeguro { destino.evaluateJavascript(JS_ARRANCAR_PLAYER) {} }
                    tocarMotor(destino, punto)
                }, retraso)
            }
            // Si a los 4 s no hay nada y la página ya no es el embed, se vuelve sola.
            manejador.postDelayed({
                if (cerrado) return@postDelayed
                if (hallados.isEmpty() && !mismoSitio(url, marco)) volverAlEmbed()
            }, 4_000L)
        }

        intentarSeguro {
            vista.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadsImagesAutomatically = false
                blockNetworkImage = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                // Las emergentes van a una WebView aparte en vez de secuestrar la página.
                setSupportMultipleWindows(true)
                userAgentString = USER_AGENT_ESCRITORIO
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(vista, true)
            vista.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url2: String, favicon: android.graphics.Bitmap?) {
                    marco = url2
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    if (!request.isForMainFrame) return false
                    val destino = request.url.toString()
                    if (esAnuncio(destino)) {
                        // Emergente disfrazada de navegación hacia publicidad: se cancela la
                        // salida y se sigue tocando el play en la página del reproductor.
                        // A otro dominio sí se deja pasar: algunos players cambian de
                        // dominio legítimamente; si es una escapada, se vuelve sola.
                        manejador.postDelayed({
                            if (cerrado) return@postDelayed
                            intentarSeguro { view.evaluateJavascript(JS_MATAR_ANUNCIOS) {} }
                            tocarMotor(view, 0.5f)
                        }, 450L)
                        return true
                    }
                    return false
                }

                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): android.webkit.WebResourceResponse? {
                    // Anuncios y analítica: se cortan antes de descargarse, así el player
                    // no se queda esperando cortinillas ni ventanas emergentes.
                    if (esAnuncio(request.url.toString())) return respuestaVacia()
                    intentarSeguro { anotar(request.url.toString(), request.requestHeaders) }
                    return null
                }

                override fun onPageFinished(view: WebView, pageUrl: String) {
                    marco = pageUrl
                    rondasDeToque(view)
                    // Se revisa enseguida y cada segundo: normalmente el video aparece en 2-3 s.
                    manejador.postDelayed({ if (!cerrado) buscar() }, 1_500L)
                }
            }
            vista.webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message
                ): Boolean {
                    // La emergente se abre aparte, colgada detrás y vigilada: el sitio cumple
                    // su "abrir en ventana nueva" sin sacarnos de la página del reproductor.
                    if (hijas.size >= maxHijas) return false
                    intentarSeguro {
                        val hija = WebView(appContext)
                        hijas += hija
                        hija.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            loadsImagesAutomatically = false
                            userAgentString = USER_AGENT_ESCRITORIO
                        }
                        hija.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                v: WebView,
                                request: WebResourceRequest
                            ): Boolean = esAnuncio(request.url.toString())

                            override fun shouldInterceptRequest(
                                v: WebView?,
                                request: WebResourceRequest?
                            ): android.webkit.WebResourceResponse? {
                                val destino = request?.url?.toString().orEmpty()
                                if (esAnuncio(destino)) return respuestaVacia()
                                request?.let { anotar(destino, it.requestHeaders) }
                                return null
                            }

                            override fun onPageFinished(v: WebView, pageUrl: String) {
                                for (retraso in listOf(700L, 1_800L)) {
                                    manejador.postDelayed({
                                        if (cerrado) return@postDelayed
                                        intentarSeguro { v.evaluateJavascript(JS_MATAR_ANUNCIOS) {} }
                                        intentarSeguro { v.evaluateJavascript(JS_ARRANCAR_PLAYER) {} }
                                    }, retraso)
                                }
                            }
                        }
                        (resultMsg.obj as WebView.WebViewTransport).webView = hija
                        resultMsg.sendToTarget()
                        colgarDetras(hija, 360, 640)
                    }
                    return true
                }
            }
            colgarDetras(vista, 360, 640)
            vista.loadUrl(url, mapOf("Referer" to url))
            // Tope duro.
            // Tope duro: alcanza para varias vueltas al embed si el sitio no afloja.
            manejador.postDelayed({ terminar() }, esperaMs + 10_000L)
        }.onFailure { terminar() }

        cont.invokeOnCancellation { terminar() }
    }

    /**
     * Toque real sobre la WebView del motor (invisible). Algunos reproductores exigen un
     * gesto del usuario para arrancar; un `click()` desde JavaScript no los habilita.
     */
    private fun tocarMotor(vista: WebView, fraccionVertical: Float) {
        val ancho = vista.width.coerceAtLeast(320)
        val alto = vista.height.coerceAtLeast(240)
        val x = ancho / 2f
        val y = alto * fraccionVertical
        val ahora = android.os.SystemClock.uptimeMillis()
        val abajo = android.view.MotionEvent.obtain(
            ahora, ahora, android.view.MotionEvent.ACTION_DOWN, x, y, 0
        )
        val arriba = android.view.MotionEvent.obtain(
            ahora, ahora + 80L, android.view.MotionEvent.ACTION_UP, x, y, 0
        )
        intentarSeguro {
            vista.dispatchTouchEvent(abajo)
            vista.dispatchTouchEvent(arriba)
        }
        intentarSeguro {
            abajo.recycle()
            arriba.recycle()
        }
    }

    /** m3u8 primero, después mpd, luego mp4. */
    private fun ordenarCapturas(lista: List<CapturaVideo>): List<CapturaVideo> {
        fun peso(u: String): Int = when {
            u.contains(".m3u8") -> 0
            u.contains(".mpd") -> 1
            u.contains(".mp4") -> 2
            else -> 3
        }
        return lista.distinctBy { it.url }.sortedBy { peso(it.url) }
    }

    private fun esListaDeReproduccion(url: String): Boolean {
        val u = url.lowercase()
        return u.contains(".m3u8") || (u.contains(".mpd") && !u.contains(".mp4"))
    }

    private fun esMedio(url: String): Boolean {
        // Los anuncios se sirven como `.mp4` igual que un video: fuera.
        if (com.streammodular.app.extractor.FiltroServidores.esAnuncio(url)) return false
        val u = url.lowercase()
        if (u.endsWith(".jpg") || u.contains(".jpg?") || u.endsWith(".png") ||
            u.contains(".webp") || u.contains(".gif") || u.contains(".css") ||
            u.endsWith(".js") || u.contains(".js?") || u.contains(".svg") ||
            u.contains(".woff") || u.contains(".ico")
        ) {
            return false
        }
        return u.contains(".m3u8") || u.contains(".mpd") || u.contains(".mp4") ||
            u.contains(".m4s") || u.contains("/hls/") || u.contains("playlist") ||
            u.contains("/manifest") || u.contains(".ism")
    }

    /** evaluateJavascript devuelve un literal JSON: hay que desescaparlo. */
    private fun decodificar(valor: String?): String? {
        val texto = valor?.trim().orEmpty()
        if (texto.isEmpty() || texto == "null" || texto == "\"\"") return null
        val limpio = intentarSeguro { Json.parseToJsonElement(texto).jsonPrimitive.content }.getOrNull()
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

        /** Arranca el player sin sonido para que el sitio pida el video. */
        /**
         * Cierra cortinillas de consentimiento y esconde las capas de publicidad que tapan
         * el video. Los sitios de estos hostings muestran carteles a pantalla completa
         * ("¿Lista para una aventura sexy?") que impiden que el player arranque solo.
         */
        internal val JS_MATAR_ANUNCIOS = """
            (function(){
              try{
                var textos = ['de acuerdo','aceptar','acepto','ok','entendido','continuar',
                  'cerrar','close','permitir','allow','got it','i agree','agree','no gracias',
                  'continuar al video','ver video','reproducir'];
                var nodos = document.querySelectorAll('a,button,div[role="button"],span[role="button"]');
                for (var i=0;i<nodos.length && i<200;i++){
                  try{
                    var t=(nodos[i].innerText||'').trim().toLowerCase();
                    if (t.length>0 && t.length<25 && textos.indexOf(t)>=0){
                      nodos[i].dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true}));
                      nodos[i].click();
                    }
                  }catch(e){}
                }
                var area = window.innerWidth*window.innerHeight;
                var hostBase = (location.hostname||'').split('.').slice(-2).join('.');
                var todos = document.querySelectorAll('div,section,ins,aside,iframe');
                for (var j=0;j<todos.length && j<400;j++){
                  try{
                    var el=todos[j];
                    var st=getComputedStyle(el);
                    if (st.position!=='fixed' && st.position!=='absolute') continue;
                    var z=parseInt(st.zIndex||'0',10);
                    if (isNaN(z) || z<100) continue;
                    var r=el.getBoundingClientRect();
                    if (r.width*r.height < area*0.35) continue;
                    if (el.tagName==='VIDEO') continue;
                    if (el.querySelector('video')) continue;
                    // Un iframe del mismo sitio suele ser el reproductor: no se toca.
                    var esPlayer = false;
                    var marcos = el.querySelectorAll ? el.querySelectorAll('iframe') : [];
                    for (var m=0;m<marcos.length;m++){
                      var src = marcos[m].src || '';
                      if (hostBase.length>3 && src.indexOf(hostBase)>=0) { esPlayer = true; break; }
                    }
                    if (esPlayer) continue;
                    // La capa de anuncio queda transparente al toque: así el play recibe el clic.
                    el.style.pointerEvents='none';
                    el.style.display='none';
                  }catch(e){}
                }
              }catch(e){}
            })()
        """.trimIndent()

        private val JS_ARRANCAR_PLAYER = """
            (function(){
              try{
                var videos = document.querySelectorAll('video');
                for (var i=0;i<videos.length;i++){
                  try{ videos[i].muted = true; videos[i].play(); }catch(e){}
                }
                var botones = document.querySelectorAll(
                  'button.vjs-big-play-button,.jw-icon-display,.play,.player-play,' +
                  '[class*="big-play"],[class*="play-btn"],[class*="play-button"],' +
                  '[class*="btn-play"],[class*="playicon"],[class*="overlay"],' +
                  '[aria-label*="play" i],[title*="play" i],[id*="play" i]'
                );
                for (var j=0;j<botones.length;j++){
                  try{
                    var b = botones[j];
                    b.dispatchEvent(new MouseEvent('click', {bubbles:true, cancelable:true}));
                    b.click();
                  }catch(e){}
                }
                // Cortinillas que tapan el video ("Continuar", "Cerrar", "Ver video").
                var tapones = document.querySelectorAll('a,button,div[role="button"]');
                for (var k=0;k<tapones.length && k<60;k++){
                  try{
                    var t = (tapones[k].innerText || '').trim().toLowerCase();
                    if (t === 'continuar' || t === 'cerrar' || t === 'close' ||
                        t === 'continuar al video' || t === 'ver video') {
                      tapones[k].click();
                    }
                  }catch(e){}
                }
              }catch(e){}
            })()
        """.trimIndent()

        private const val JS_HTML =
            "(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})()"
    }
}
