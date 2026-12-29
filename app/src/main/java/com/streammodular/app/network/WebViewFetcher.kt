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
            // No hace falta transparencia: al estar DETRAS del contenido de la app no se
            // ve igual, y asi el navegador se pinta entero (hay players que no arrancan
            // si su caja queda translucida).
            caja.alpha = 1f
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
    suspend fun capturarStreams(
        url: String,
        esperaMs: Long = 9000L,
        agente: String = AGENTE_ESCRITORIO,
        referer: String = ""
    ): List<CapturaVideo> {
        if (url.isBlank()) return emptyList()
        return withContext(Dispatchers.Main.immediate) {
            intentarSeguro {
                suspendCancellableCoroutine { cont -> capturar(url, esperaMs, agente, referer, cont) }
            }.getOrDefault(emptyList())
        }
    }

    private fun capturar(
        url: String,
        esperaMs: Long,
        agente: String,
        referer: String,
        cont: CancellableContinuation<List<CapturaVideo>>
    ) {
        // El Referer importa: hay tokens (Blogger, Google) que sólo valen para el sitio
        // que incrusta el reproductor. Se usa el de la página del capítulo, no el embed.
        val referencia = referer.ifBlank { url }
        val vista = intentarSeguro { WebView(appContext) }.getOrNull()
        if (vista == null) {
            if (cont.isActive) cont.resume(emptyList())
            return
        }
        var cerrado = false
        val hallados = linkedMapOf<String, CapturaVideo>()
        // Datos para el informe: si no se captura nada, hay que poder ver por qué.
        var pedidos = 0
        var mediosVistos = 0
        var paginaCargada = false
        var motivo = "se agoto el tiempo"
        // Ventanas hijas creadas por el sitio: hay que destruirlas o quedan vivas para siempre.
        val hijas = mutableListOf<WebView>()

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
            com.streammodular.app.spec.Diagnostico.anotar(
                buildString {
                    append("Motor invisible\n")
                    append("embed: ").append(url).append('\n')
                    append("pagina del capitulo: ").append(referencia).append('\n')
                    append("agente: ")
                    append(if (agente == AGENTE_MOVIL) "movil" else "escritorio").append('\n')
                    append("pagina cargada: ").append(if (paginaCargada) "si" else "NO").append('\n')
                    append("pedidos vistos: ").append(pedidos).append('\n')
                    append("pedidos de video: ").append(mediosVistos).append('\n')
                    append("enlaces unicos: ").append(hallados.size).append('\n')
                    append("fin: ").append(motivo).append('\n')
                    hallados.keys.take(4).forEach { append("· ").append(it.take(160)).append('\n') }
                }
            )
            if (cont.isActive) cont.resume(ordenarCapturas(hallados.values.toList()))
        }

        fun anotar(destino: String, cabeceras: Map<String, String>?) {
            if (!esMedio(destino) || hallados.containsKey(destino)) return
            mediosVistos++
            // Con el primero alcanza: se deja un margen por si aparecen mas calidades.
            if (hallados.isEmpty()) {
                manejador.postDelayed({
                    if (cerrado) return@postDelayed
                    if (hallados.isNotEmpty()) {
                        motivo = "capturado"
                        terminar()
                    }
                }, 3_500L)
            }
            // Cabeceras reales del pedido: el CDN exige el mismo Referer/Origin y, casi
            // siempre, la cookie de sesión que dejó el embed.
            val reales = buildMap {
                cabeceras?.forEach { (clave, valor) -> if (valor.isNotBlank()) put(clave, valor) }
                if (none { it.key.equals("Referer", true) }) put("Referer", referencia)
                if (none { it.key.equals("User-Agent", true) }) put("User-Agent", USER_AGENT_ESCRITORIO)
                if (none { it.key.equals("Cookie", true) }) {
                    val galletas = intentarSeguro { CookieManager.getInstance().getCookie(destino) }
                        .getOrNull()
                    if (!galletas.isNullOrBlank()) put("Cookie", galletas)
                }
            }
            val referer = reales.entries.firstOrNull { it.key.equals("Referer", true) }?.value
                ?: reales.entries.firstOrNull { it.key.equals("Origin", true) }?.value
                ?: referencia
            val agenteReal = reales.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                ?: agente
            hallados[destino] = CapturaVideo(destino, referer, agenteReal, reales)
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

        intentarSeguro {
            vista.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadsImagesAutomatically = false
                blockNetworkImage = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                userAgentString = agente
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(vista, true)
            vista.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): android.webkit.WebResourceResponse? {
                    // Anuncios y analítica: se cortan antes de descargarse, así el player
                    // no se queda esperando cortinillas ni ventanas emergentes.
                    if (esAnuncio(request.url.toString())) return respuestaVacia()
                    pedidos++
                    intentarSeguro { anotar(request.url.toString(), request.requestHeaders) }
                    return null
                }

                override fun onPageFinished(view: WebView, pageUrl: String) {
                    paginaCargada = true
                    // Varios empujones: primero se cierran los carteles de publicidad y
                    // recién después el player puede arrancar (si no, todo queda tapado).
                    for (retraso in listOf(300L, 900L, 1600L, 2400L, 3400L, 4600L)) {
                        manejador.postDelayed({
                            if (cerrado) return@postDelayed
                            intentarSeguro { view.evaluateJavascript(JS_MATAR_ANUNCIOS) {} }
                            intentarSeguro { view.evaluateJavascript(JS_ARRANCAR_PLAYER) {} }
                            intentarSeguro { view.evaluateJavascript(JS_MEJOR_CALIDAD) {} }
                        }, retraso)
                    }
                    // Toques reales sobre el motor: hay players que sólo arrancan con
                    // gesto de usuario y no con `video.play()` por JavaScript.
                    val toques = listOf(
                        600L to 0.5f, 1_300L to 0.42f, 2_100L to 0.58f,
                        2_900L to 0.5f, 3_700L to 0.66f
                    )
                    for ((retraso, punto) in toques) {
                        manejador.postDelayed({
                            if (cerrado) return@postDelayed
                            tocarMotor(view, punto)
                        }, retraso)
                    }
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
                    intentarSeguro {
                        val hija = WebView(appContext)
                        hijas += hija
                        hija.settings.javaScriptEnabled = true
                        hija.webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                v: WebView?,
                                request: WebResourceRequest?
                            ): android.webkit.WebResourceResponse? {
                                val destino = request?.url?.toString().orEmpty()
                                if (esAnuncio(destino)) return respuestaVacia()
                                request?.let { anotar(destino, it.requestHeaders) }
                                return null
                            }
                        }
                        (resultMsg.obj as WebView.WebViewTransport).webView = hija
                        resultMsg.sendToTarget()
                    }
                    return true
                }
            }
            colgarDetras(vista, 360, 640)
            // Pegada detras de la app se pinta igual de grande: los reproductores que
            // dibujan dentro de un canvas o miden su caja arrancan sin problema.
            intentarSeguro {
                vista.onResume()
                vista.resumeTimers()
            }
            vista.loadUrl(url, mapOf("Referer" to referencia))
            // Tope duro.
            manejador.postDelayed({
                if (!cerrado) motivo = "se agoto el tiempo"
                terminar()
            }, esperaMs + 4_000L)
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
        fun rangoCalidad(u: String): Int = when (
            com.streammodular.app.scanner.StreamUrlUtils.detectQuality(u)
        ) {
            "4K" -> 5
            "1080p" -> 4
            "720p" -> 3
            "480p" -> 2
            "360p" -> 1
            "240p" -> 0
            "144p" -> -1
            else -> -2
        }
        /**
         * Los `videoplayback` de Google traen varias versiones del mismo video. Los `itag`
         * 22 y 18 son progresivos (audio y video juntos); los demás son fragmentos DASH
         * sin audio, que ExoPlayer reproduciría mudos o rotos. Por eso primero lo que se
         * reproduce entero y, dentro de eso, la mejor calidad.
         */
        fun progresivo(u: String): Int {
            val itag = Regex("""[?&]itag=(\d{1,3})""").find(u)
                ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return 0
            return when (itag) {
                37, 38 -> 3        // 1080p / 4K con audio
                22 -> 2            // 720p con audio
                18, 43, 59 -> 1    // 360p con audio
                else -> -1         // fragmento DASH: sin audio
            }
        }
        return lista.distinctBy { it.url }
            .sortedWith(
                compareBy(
                    { peso(it.url) },
                    { -progresivo(it.url) },
                    { -rangoCalidad(it.url) }
                )
            )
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
        // Google Video (Blogger, Drive) entrega el archivo por `videoplayback`, sin
        // extensión: es video igual y es el que usan los sitios tipo VerAnime.
        if (u.contains("videoplayback")) return true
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

        /** Navegador de escritorio: los sitios muestran su reproductor "completo". */
        const val AGENTE_ESCRITORIO =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"

        /** Celular real: algunos players (Blogger, por ejemplo) sirven otro reproductor. */
        const val AGENTE_MOVIL =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Mobile Safari/537.36"

        private const val USER_AGENT_ESCRITORIO = AGENTE_ESCRITORIO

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
                var todos = document.querySelectorAll('div,section,ins,aside');
                for (var j=0;j<todos.length && j<400;j++){
                  try{
                    var el=todos[j];
                    var st=getComputedStyle(el);
                    if (st.position!=='fixed' && st.position!=='absolute') continue;
                    var z=parseInt(st.zIndex||'0',10);
                    if (isNaN(z) || z<100) continue;
                    var r=el.getBoundingClientRect();
                    if (r.width*r.height < area*0.35) continue;
                    if (el.querySelector('video,iframe[src*="player"],iframe[src*="embed"]')) continue;
                    el.style.display='none';
                  }catch(e){}
                }
              }catch(e){}
            })()
        """.trimIndent()

        /**
         * Elige la mejor calidad en el menú del reproductor (el de Blogger/Google es el
         * mismo de YouTube: rueda dentada y "Calidad"). Sin esto el player pide 360p por
         * defecto y el 720p nunca se descarga, así que la app no puede ofrecerlo.
         */
        private val JS_MEJOR_CALIDAD = """
            (function(){
              try{
                if (window.__smCalidad) return;
                window.__smCalidad = true;
                function elegir(texto){
                  var items = document.querySelectorAll('.ytp-menuitem,[role="menuitem"],li');
                  for (var i=0;i<items.length && i<120;i++){
                    var t = (items[i].innerText||'').trim();
                    if (texto.test(t)) { items[i].click(); return true; }
                  }
                  return false;
                }
                var abrir = document.querySelector(
                  '.ytp-settings-button,[aria-label*="Configuraci" i],[aria-label*="Settings" i],' +
                  '[aria-label*="Calidad" i],[title*="Calidad" i],[title*="Settings" i]'
                );
                if (!abrir) return;
                abrir.click();
                setTimeout(function(){
                  if (!elegir(/calidad|quality|resoluci/i)) return;
                  setTimeout(function(){
                    // De mayor a menor: la primera que exista es la mejor disponible.
                    if (!elegir(/1080/)) {
                      if (!elegir(/720/)) {
                        if (!elegir(/480/)) elegir(/360/);
                      }
                    }
                  }, 700);
                }, 700);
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
