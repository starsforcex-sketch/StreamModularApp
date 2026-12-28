package com.streammodular.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/**
 * Motor de navegador de la app (GeckoView).
 *
 * Dos reglas de oro, aprendidas a golpes:
 *  1. Una sesión **tiene que estar abierta** antes de pasársela a la vista; si no, el
 *     proceso se cae. Por eso la vista se crea recién cuando la sesión avisó que abrió.
 *  2. Si el motor falla una vez (o tumba la app), no se vuelve a intentar solo: se usa el
 *     reproductor interno del sistema. La app nunca se cierra por culpa del motor.
 */
object MotorGecko {

    private const val PREFS = "stream_modular_prefs"
    private const val CLAVE_ABRIENDO = "gecko_abriendo"
    private const val CLAVE_DESHABILITADO = "gecko_deshabilitado"
    private const val CLAVE_PREFERIDO = "gecko_preferido"

    @Volatile
    private var runtime: GeckoRuntime? = null

    @Volatile
    private var extensionLista = false

    /** Un único runtime para toda la app: crear dos rompe el motor. */
    fun runtime(contexto: Context): GeckoRuntime? {
        runtime?.let { existente ->
            instalarLimpieza(existente)
            return existente
        }
        val creado = runCatching {
            GeckoRuntime.create(contexto.applicationContext)
        }.getOrNull() ?: return null
        runtime = creado
        instalarLimpieza(creado)
        return creado
    }

    /** Extensión propia (assets/messaging) con el JS que despeja anuncios y da play. */
    private fun instalarLimpieza(motor: GeckoRuntime) {
        if (extensionLista) return
        extensionLista = true
        runCatching {
            motor.webExtensionController.install("resource://android/assets/messaging/")
        }
    }

    /**
     * ¿Se puede intentar el motor? Si el intento anterior no llegó a cargar ninguna página,
     * significa que tumbó la app: se apaga solo y queda el reproductor interno.
     */
    fun habilitado(contexto: Context): Boolean {
        val prefs = contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(CLAVE_DESHABILITADO, false)) return false
        if (prefs.getBoolean(CLAVE_ABRIENDO, false)) {
            prefs.edit()
                .putBoolean(CLAVE_DESHABILITADO, true)
                .putBoolean(CLAVE_ABRIENDO, false)
                .apply()
            return false
        }
        return true
    }

    /** ¿El usuario eligió el motor avanzado? Por defecto se usa el reproductor interno. */
    fun prefiereMotor(contexto: Context): Boolean =
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(CLAVE_PREFERIDO, false)

    fun preferirMotor(contexto: Context, si: Boolean) {
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(CLAVE_PREFERIDO, si)
            .apply()
    }

    fun marcarAbriendo(contexto: Context) {
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(CLAVE_ABRIENDO, true)
            .apply()
    }

    /** La página cargó: el motor está sano y se deja de vigilar. */
    fun marcarSano(contexto: Context) {
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(CLAVE_ABRIENDO, false)
            .apply()
    }

    /** El usuario pide probar el motor otra vez. */
    fun reintentarMotor(contexto: Context) {
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(CLAVE_DESHABILITADO, false)
            .putBoolean(CLAVE_ABRIENDO, false)
            .apply()
    }
}

/**
 * Pantalla del reproductor. Primero intenta el motor de navegador; si ese camino falla,
 * usa el reproductor interno del sistema con la misma limpieza de anuncios. En los dos
 * casos el video se ve dentro de la app: nunca se abre un navegador externo.
 */
@Composable
fun GeckoPlayerScreen(
    url: String,
    titulo: String,
    onBack: () -> Unit
) {
    val contexto = LocalContext.current
    var recarga by remember { mutableIntStateOf(0) }
    var cargando by remember(url, recarga) { mutableStateOf(true) }
    // Se arranca con el reproductor interno, que dibuja siempre. El motor avanzado se
    // activa con el botón "Motor" y, si falla, la app vuelve sola al interno.
    var usarRespaldo by remember(url, recarga) {
        mutableStateOf(!MotorGecko.prefiereMotor(contexto) || !MotorGecko.habilitado(contexto))
    }

    EquipoDeReproduccion(
        url = url,
        titulo = titulo,
        recarga = recarga,
        cargando = cargando,
        usarRespaldo = usarRespaldo,
        onCargando = { cargando = it },
        onPedirRespaldo = {
            MotorGecko.preferirMotor(contexto, false)
            usarRespaldo = true
        },
        onRecargar = { recarga++ },
        onProbarMotor = {
            MotorGecko.reintentarMotor(contexto)
            MotorGecko.preferirMotor(contexto, true)
            usarRespaldo = false
            recarga++
        },
        onBack = onBack
    )
}

@Composable
private fun EquipoDeReproduccion(
    url: String,
    titulo: String,
    recarga: Int,
    cargando: Boolean,
    usarRespaldo: Boolean,
    onCargando: (Boolean) -> Unit,
    onPedirRespaldo: () -> Unit,
    onRecargar: () -> Unit,
    onProbarMotor: () -> Unit,
    onBack: () -> Unit
) {
    val contexto = LocalContext.current
    var sesionGecko by remember(url, recarga, usarRespaldo) { mutableStateOf<GeckoSession?>(null) }

    LaunchedEffect(url, recarga, usarRespaldo) {
        if (usarRespaldo) return@LaunchedEffect
        onCargando(true)
        MotorGecko.marcarAbriendo(contexto)
        val motor = MotorGecko.runtime(contexto)
        val sesion = runCatching { GeckoSession() }.getOrNull()
        if (motor == null || sesion == null) {
            onPedirRespaldo()
            return@LaunchedEffect
        }
        // La vista sólo se crea si esto devuelve true: sin sesión abierta, GeckoView revienta.
        val abierta = runCatching {
            sesion.open(motor)
            sesion.loadUri(url)
            true
        }.getOrDefault(false)
        if (!abierta) {
            runCatching { sesion.close() }
            onPedirRespaldo()
            return@LaunchedEffect
        }
        sesionGecko = sesion
        // Si a los 5 s la app sigue viva, el motor quedó sano: no se vuelve a vigilar.
        kotlinx.coroutines.delay(5_000)
        MotorGecko.marcarSano(contexto)
        onCargando(false)
    }

    DisposableEffect(sesionGecko) {
        onDispose { runCatching { sesionGecko?.close() } }
    }

    // Si en 15 s el motor no cargó nada usable, se pasa al reproductor interno.
    LaunchedEffect(url, recarga, usarRespaldo, cargando) {
        if (!usarRespaldo && cargando) {
            kotlinx.coroutines.delay(15_000)
            if (cargando && sesionGecko == null) onPedirRespaldo()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        val sesion = sesionGecko
        if (!usarRespaldo && sesion != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                // Si la vista del motor falla al crearse, no se cae la app: queda un
                // contenedor vacío y el aviso de arriba sigue funcionando.
                factory = { ctx ->
                    runCatching {
                        GeckoView(ctx).apply { setSession(sesion) }
                    }.getOrElse { FrameLayout(ctx) }
                }
            )
        } else if (usarRespaldo) {
            RespaldoInterno(url = url, recarga = recarga)
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .background(Color(0xCC0E0B14))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titulo.ifBlank { "Reproductor" },
                    color = Color.White,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (usarRespaldo) {
                        "Reproductor de la app · anuncios bloqueados"
                    } else {
                        "Motor del sitio dentro de la app"
                    },
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
            if (usarRespaldo) {
                TextButton(onClick = onProbarMotor) {
                    Text("Motor", color = AccentPurple, fontSize = 12.sp)
                }
            }
            IconButton(onClick = onRecargar) {
                Icon(Icons.Default.Refresh, contentDescription = "Recargar", tint = Color.White)
            }
        }

        if (cargando && !usarRespaldo) {
            CircularProgressIndicator(
                color = AccentPurple,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(38.dp)
            )
        }
    }
}

/**
 * Reproductor de la app (motor del sistema). Es el que dibuja siempre: carga el player del
 * sitio, corta las peticiones de publicidad antes de que se descarguen, ignora las ventanas
 * emergentes y arranca el video solo. Nunca sale a un navegador externo.
 */
@Composable
private fun RespaldoInterno(url: String, recarga: Int) {
    androidx.compose.runtime.key(recarga) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> crearReproductor(ctx, url) }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun crearReproductor(ctx: Context, url: String): FrameLayout {
    val contenedor = FrameLayout(ctx)
    val vista = WebView(ctx)
    runCatching {
        vista.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        }
        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(vista, true)
        vista.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: android.webkit.WebResourceRequest
            ): android.webkit.WebResourceResponse? {
                // Los anuncios ni siquiera se descargan: sin ellos no hay carteles que tapen.
                val destino = request.url?.toString().orEmpty()
                return if (com.streammodular.app.extractor.FiltroServidores.esAnuncio(destino)) {
                    respuestaVacia()
                } else {
                    null
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: android.webkit.WebResourceRequest
            ): Boolean {
                val destino = request.url?.toString().orEmpty()
                if (!destino.startsWith("http")) return true
                return com.streammodular.app.extractor.FiltroServidores.esAnuncio(destino)
            }

            override fun onPageFinished(view: WebView, direccion: String) {
                for (retraso in listOf(300L, 900L, 1_800L, 3_000L, 5_000L, 8_000L)) {
                    view.postDelayed({
                        runCatching { view.evaluateJavascript(JS_ORDEN, null) }
                    }, retraso)
                }
            }
        }
        vista.webChromeClient = object : WebChromeClient() {
            // Ventanas emergentes del sitio: se descartan (nunca salen de la app).
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message
            ): Boolean = true
        }
    }
    contenedor.addView(
        vista,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    )
    runCatching { vista.loadUrl(url) }
    return contenedor
}

private fun respuestaVacia(): android.webkit.WebResourceResponse =
    android.webkit.WebResourceResponse(
        "text/plain",
        "utf-8",
        java.io.ByteArrayInputStream(ByteArray(0))
    )

/** Misma limpieza que la extensión del motor: cierra carteles y arranca el video. */
internal const val JS_ORDEN = """
(function () {
  var textos = ['de acuerdo','aceptar','acepto','ok','entendido','continuar','cerrar','close',
    'permitir','allow','got it','i agree','agree','no gracias','continuar al video','ver video',
    'reproducir','saltar','skip'];
  function visible(n) {
    try {
      var c = n.getBoundingClientRect();
      var e = window.getComputedStyle(n);
      return c.width > 2 && c.height > 2 && e.visibility !== 'hidden' && e.display !== 'none';
    } catch (x) { return false; }
  }
  function tocar(n) {
    try {
      n.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
      n.click();
    } catch (x) {}
  }
  function pasada() {
    var nodos = document.querySelectorAll('a,button,div[role="button"],span[role="button"]');
    for (var i = 0; i < nodos.length && i < 400; i++) {
      var t = (nodos[i].innerText || '').trim().toLowerCase();
      if (t && t.length < 28 && textos.indexOf(t) !== -1 && visible(nodos[i])) tocar(nodos[i]);
    }
    var videos = document.querySelectorAll('video');
    if (videos.length && videos[0]) {
      try { videos[0].scrollIntoView({ block: 'center' }); } catch (x) {}
    }
    for (var v = 0; v < videos.length; v++) {
      try {
        if (videos[v].paused) {
          videos[v].muted = true;
          var p = videos[v].play();
          if (p && p.catch) p.catch(function () {});
        }
      } catch (x) {}
    }
    var botones = document.querySelectorAll(
      'button.vjs-big-play-button,.jw-icon-display,[class*="big-play"],[class*="play-btn"],' +
      '[class*="play-button"],[aria-label*="play" i],[title*="play" i]'
    );
    for (var b = 0; b < botones.length && b < 12; b++) {
      if (visible(botones[b])) tocar(botones[b]);
    }
  }
  try { window.open = function () { return null; }; } catch (x) {}
  [200, 700, 1400, 2400, 3600, 5200, 7000, 9000].forEach(function (r) { setTimeout(pasada, r); });
})();
"""
