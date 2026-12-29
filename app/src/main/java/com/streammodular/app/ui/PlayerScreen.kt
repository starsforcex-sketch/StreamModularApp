package com.streammodular.app.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.network.WebViewFetcher
import kotlinx.coroutines.delay

private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

/** Los reproductores de Netu/Voe/Mega muestran su versión completa con UA de escritorio. */
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/** Modos de ajuste del video, equivalente al "resizeMode" de los reproductores de escritorio. */
private enum class AjusteVideo(val etiqueta: String, val resizeMode: Int) {
    AJUSTAR("Ajustar", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    AMPLIAR("Ampliar", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    RELLENAR("Rellenar", AspectRatioFrameLayout.RESIZE_MODE_FILL)
}

/** Devuelve las barras del sistema y el modo normal de la ventana. */
private fun salirDePantallaCompleta(
    ventana: android.view.Window,
    controlador: WindowInsetsControllerCompat
) {
    ventana.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
    WindowCompat.setDecorFitsSystemWindows(ventana, true)
    controlador.show(WindowInsetsCompat.Type.systemBars())
}

private fun Context.findActivity(): Activity? {
    var contexto = this
    while (contexto is ContextWrapper) {
        if (contexto is Activity) return contexto
        contexto = contexto.baseContext
    }
    return null
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    title: String,
    currentServer: VideoServer,
    availableServers: List<VideoServer>,
    isResolving: Boolean = false,
    isPreparing: Boolean = false,
    motorMensaje: String? = null,
    onResolve: () -> Unit = {},
    onSelectServer: (VideoServer) -> Unit,
    onReintentar: () -> Unit = {},
    onBack: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    var pantallaCompleta by remember { mutableStateOf(false) }
    var ajuste by remember { mutableStateOf(AjusteVideo.AJUSTAR) }
    var formato by remember { mutableStateOf<Float?>(null) }
    // Panel de tamaño dentro de pantalla completa.
    var panelTamano by remember { mutableStateOf(false) }
    // Botones de pantalla completa: se ocultan solos mientras se ve el video.
    var controlesVisibles by remember { mutableStateOf(true) }

    // Al entrar en pantalla completa el panel se muestra solo un momento, así se ve
    // que ahí se cambia el tamaño y el formato.
    LaunchedEffect(pantallaCompleta) {
        if (pantallaCompleta) {
            panelTamano = true
            controlesVisibles = true
        }
    }

    // Sin tocar nada, los botones desaparecen para no ensuciar el video.
    LaunchedEffect(controlesVisibles, panelTamano, pantallaCompleta) {
        if (pantallaCompleta && controlesVisibles && !panelTamano) {
            delay(3500)
            controlesVisibles = false
        }
    }

    // El panel se cierra solo para no tapar el video.
    LaunchedEffect(panelTamano, pantallaCompleta) {
        if (panelTamano && pantallaCompleta) {
            delay(6000)
            panelTamano = false
        }
    }

    // Barras del sistema fuera mientras dura la pantalla completa (video de borde a borde).
    DisposableEffect(pantallaCompleta) {
        val activity = context.findActivity()
        val ventana = activity?.window
        val controlador = ventana?.let { WindowInsetsControllerCompat(it, it.decorView) }

        if (ventana != null && controlador != null) {
            if (pantallaCompleta) {
                ventana.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                WindowCompat.setDecorFitsSystemWindows(ventana, false)
                controlador.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controlador.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                salirDePantallaCompleta(ventana, controlador)
            }
        }

        onDispose {
            if (ventana != null && controlador != null) {
                salirDePantallaCompleta(ventana, controlador)
            }
        }
    }

    BackHandler {
        if (pantallaCompleta) pantallaCompleta = false else onBack()
    }

    Scaffold(
        topBar = {
            if (!pantallaCompleta) {
                TopAppBar(
                    title = {
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Volver"
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { pantallaCompleta = true }) {
                            Icon(
                                imageVector = Icons.Default.Fullscreen,
                                contentDescription = "Pantalla completa"
                            )
                        }
                        IconButton(onClick = { runCatching { uriHandler.openUri(currentServer.url) } }) {
                            Icon(
                                imageVector = Icons.Default.OpenInNew,
                                contentDescription = "Abrir en el navegador"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Black,
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White
                    )
                )
            }
        },
        containerColor = Color.Black
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black)
        ) {
            Box(
                modifier = Modifier
                    .then(
                        if (pantallaCompleta) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(formato ?: (16f / 9f))
                        }
                    )
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                // En pantalla completa el formato elegido encuadra el video; "Libre" lo estira.
                val modificadorVideo = if (pantallaCompleta && formato != null) {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(formato ?: (16f / 9f))
                } else {
                    Modifier.fillMaxSize()
                }

                Box(modifier = modificadorVideo, contentAlignment = Alignment.Center) {
                    if (currentServer.isEmbedPlayable) {
                        // Reproductor propio: mientras el enlace no esté listo, el motor
                        // trabaja invisible. La WebView del sitio no se muestra nunca.
                        PreparandoVideo(
                            nombre = currentServer.name,
                            buscando = isPreparing,
                            mensaje = motorMensaje,
                            onReintentar = onReintentar
                        )
                    } else {
                        ExoPlayerSurface(
                            server = currentServer,
                            isResolving = isResolving,
                            onResolve = onResolve,
                            ajuste = ajuste
                        )
                    }
                }

                if (pantallaCompleta && !controlesVisibles) {
                    // Un toque sobre el video vuelve a mostrar los botones.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures { controlesVisibles = true }
                            }
                    )
                }

                if (pantallaCompleta && controlesVisibles) {
                    IconButton(
                        onClick = { pantallaCompleta = false },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FullscreenExit,
                            contentDescription = "Salir de pantalla completa",
                            tint = Color.White
                        )
                    }

                    // Tamaño y formato disponibles también con el video estirado.
                    IconButton(
                        onClick = { panelTamano = !panelTamano },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Tamaño y formato del video",
                            tint = Color.White
                        )
                    }

                    if (panelTamano) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp)
                                .background(
                                    color = Color.Black.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ChipsAjuste(ajuste = ajuste, onAjuste = { ajuste = it })
                            Spacer(modifier = Modifier.height(6.dp))
                            ChipsFormato(formato = formato, onFormato = { formato = it })
                        }
                    }
                }
            }

            if (!pantallaCompleta) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistChip(
                            onClick = {},
                            label = { Text(currentServer.streamType.name) }
                        )
                        AssistChip(
                            onClick = {},
                            label = { Text(currentServer.quality) }
                        )
                        IconButton(onClick = { pantallaCompleta = true }) {
                            Icon(
                                imageVector = Icons.Default.Fullscreen,
                                contentDescription = "Pantalla completa",
                                tint = Color.White
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Fuente: ${currentServer.url}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (currentServer.isEmbedPlayable) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Servidor embebido: se reproduce dentro de la app. Si queda en negro, " +
                                "usá Resolver o probá otro servidor.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                    }

                    if (!currentServer.isDirectPlayable) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(onClick = onResolve, enabled = !isResolving) {
                            if (isResolving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Build,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isResolving) "Resolviendo..." else "Resolver")
                        }
                    }

                    val playable = availableServers.filter { it.canPlayInApp }
                    if (playable.size > 1) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Calidad y servidores",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(playable) { srv ->
                                FilterChip(
                                    selected = srv.url == currentServer.url,
                                    onClick = { onSelectServer(srv) },
                                    label = { Text("${srv.name} (${srv.quality})") }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Modos de encuadre (Ajustar / Ampliar / Rellenar). */
@Composable
private fun ChipsAjuste(ajuste: AjusteVideo, onAjuste: (AjusteVideo) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AjusteVideo.entries.forEach { modo ->
            FilterChip(
                selected = ajuste == modo,
                onClick = { onAjuste(modo) },
                label = { Text(modo.etiqueta) }
            )
        }
    }
}

/** Formato del video (16:9 / 4:3 / Libre). */
@Composable
private fun ChipsFormato(formato: Float?, onFormato: (Float?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf<Pair<String, Float?>>(
            "16:9" to (16f / 9f),
            "4:3" to (4f / 3f),
            "Libre" to null
        ).forEach { (etiqueta, valor) ->
            FilterChip(
                selected = formato == valor,
                onClick = { onFormato(valor) },
                label = { Text(etiqueta) }
            )
        }
    }
}

/**
 * Detalle de lo que hizo el motor invisible. Se muestra completo, en monoespaciada, se
 * puede seleccionar y copiar: es la información necesaria para arreglar un sitio.
 */
@Composable
private fun DetalleDelMotor(titular: String, detalle: String, onCerrar: () -> Unit) {
    val contexto = LocalContext.current
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Qué hizo el motor") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                SelectionContainer {
                    Text(
                        text = detalle,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color.DarkGray
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                // Al portapapeles del sistema, para poder mandarlo tal cual.
                val gestor = contexto.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as? android.content.ClipboardManager
                gestor?.setPrimaryClip(
                    android.content.ClipData.newPlainText(
                        "Motor",
                        titular + "\n\n" + detalle
                    )
                )
                onCerrar()
            }) { Text("Copiar") }
        },
        dismissButton = {
            TextButton(onClick = onCerrar) { Text("Cerrar") }
        }
    )
}

/**
 * Pantalla del reproductor propio mientras se consigue el enlace del video.
 * Si el servidor no entrega nada, lo explica y ofrece reintentar (nunca abre la WebView
 * del sitio: el video siempre se ve en el player de la app).
 */
@Composable
private fun PreparandoVideo(
    nombre: String,
    buscando: Boolean,
    mensaje: String?,
    onReintentar: () -> Unit
) {
    var segundos by remember(nombre, buscando) { mutableIntStateOf(0) }
    LaunchedEffect(nombre, buscando) {
        segundos = 0
        while (buscando) {
            delay(1000)
            segundos++
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (buscando) {
            CircularProgressIndicator(color = AccentPurple, modifier = Modifier.size(46.dp))
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Buscando el video en ${nombre.ifBlank { "el servidor" }}…",
                color = Color.White,
                fontSize = 16.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (segundos <= 6) {
                    "Sacando el enlace para verlo acá adentro, sin navegador."
                } else {
                    "Tarda un poco más: el servidor está protegiendo el video (${segundos}s)."
                },
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        } else {
            Text(
                text = "No se pudo reproducir acá",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            val completo = mensaje ?: "Ese servidor no entrega el enlace del video."
            val titular = completo.substringBefore("\n\n")
            val detalle = completo.substringAfter("\n\n", "").trim()
            Text(
                text = titular,
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            if (detalle.isNotBlank()) {
                var verDetalle by remember { mutableStateOf(false) }
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { verDetalle = true }) { Text("Ver detalle del motor") }
                if (verDetalle) {
                    DetalleDelMotor(titular = titular, detalle = detalle) { verDetalle = false }
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onReintentar,
                colors = ButtonDefaults.buttonColors(containerColor = AccentPurpleDeep)
            ) {
                Text("Buscar de nuevo")
            }
        }
    }
}

/**
 * Reproductor ExoPlayer (HLS / DASH / MP4 / WebM) con manejo de errores y reintento.
 */
@OptIn(UnstableApi::class)
@Composable
private fun ExoPlayerSurface(
    server: VideoServer,
    isResolving: Boolean,
    onResolve: () -> Unit,
    ajuste: AjusteVideo
) {
    val context = LocalContext.current
    var reloadKey by remember(server.url) { mutableIntStateOf(0) }
    var errorMessage by remember(server.url, reloadKey) { mutableStateOf<String?>(null) }
    var isBuffering by remember(server.url, reloadKey) { mutableStateOf(true) }

    val exoPlayer = remember(server.url, reloadKey) {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                buildMap {
                    put("User-Agent", MOBILE_USER_AGENT)
                    putAll(server.headers)
                }
            )

        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        val mimeType = when (server.streamType) {
            StreamType.HLS -> MimeTypes.APPLICATION_M3U8
            StreamType.DASH -> MimeTypes.APPLICATION_MPD
            StreamType.MP4 -> MimeTypes.VIDEO_MP4
            StreamType.WEBM -> MimeTypes.VIDEO_WEBM
            else -> null
        }

        val mediaItemBuilder = Media3Item.Builder().setUri(Uri.parse(server.url))
        if (mimeType != null) {
            mediaItemBuilder.setMimeType(mimeType)
        }

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                setMediaItem(mediaItemBuilder.build())
                prepare()
                playWhenReady = true
            }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errorMessage = describePlaybackError(error)
                isBuffering = false
                // Queda anotado para el diagnóstico: dice si el enlace capturado sirve.
                com.streammodular.app.spec.Diagnostico.anotar(
                    "Reproductor\nfuente: ${server.url.take(180)}\n" +
                        "tipo: ${server.streamType}\ncalidad: ${server.quality}\n" +
                        "error: ${error.errorCodeName}\n" +
                        "detalle: ${(error.cause?.message ?: error.message).orEmpty().take(220)}"
                )
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    keepScreenOn = true
                    resizeMode = ajuste.resizeMode
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.resizeMode = ajuste.resizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(color = AccentPurple, modifier = Modifier.size(42.dp))
        }

        errorMessage?.let { message ->
            PlaybackErrorOverlay(
                message = message,
                isResolving = isResolving,
                onRetry = { reloadKey++ },
                onResolve = onResolve
            )
        }
    }
}

/**
 * Reproduce servidores tipo EMBED en una WebView interna, para no salir de la app.
 */
@Composable
private fun EmbedWebView(
    server: VideoServer,
    isResolving: Boolean,
    onResolve: () -> Unit,
    ajuste: AjusteVideo
) {
    var reloadKey by remember(server.url) { mutableIntStateOf(0) }
    var errorMessage by remember(server.url, reloadKey) { mutableStateOf<String?>(null) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // key(...) fuerza a recrear la WebView al reintentar o al cambiar el zoom
        key(server.url, reloadKey, ajuste) {
            AndroidView(
                factory = { ctx ->
                    createEmbedWebView(ctx, server, ajuste) { message -> errorMessage = message }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { view ->
                    view.stopLoading()
                    view.destroy()
                }
            )
        }

        errorMessage?.let { message ->
            PlaybackErrorOverlay(
                message = message,
                isResolving = isResolving,
                onRetry = { reloadKey++ },
                onResolve = onResolve
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createEmbedWebView(
    context: android.content.Context,
    server: VideoServer,
    ajuste: AjusteVideo,
    onError: (String) -> Unit
): WebView {
    var vistaCompleta: View? = null

    return WebView(context).apply {
        // La WebView se configura como un navegador de escritorio: los players de
        // Netu, Voe, Mega y Okru sólo entregan el video cuando corren como en Chrome.
        settings.javaScriptEnabled = true
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadsImagesAutomatically = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.setSupportMultipleWindows(false)
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.userAgentString = DESKTOP_USER_AGENT
        when (ajuste) {
            AjusteVideo.AJUSTAR -> setInitialScale(0)
            AjusteVideo.AMPLIAR -> setInitialScale(150)
            AjusteVideo.RELLENAR -> setInitialScale(200)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        keepScreenOn = true
        setBackgroundColor(android.graphics.Color.BLACK)

        setWebViewClient(object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val destino = request.url.toString()
                // Los anuncios usan intent://, market://, extenalapp://…: no deben romper el player.
                return !destino.startsWith("http://") && !destino.startsWith("https://")
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): android.webkit.WebResourceResponse? {
                val host = request.url.host.orEmpty().lowercase()
                if (host.isNotBlank() && HOSTS_DE_ANUNCIOS.any { host.contains(it) }) {
                    return android.webkit.WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        java.io.ByteArrayInputStream(ByteArray(0))
                    )
                }
                return null
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    onError("Error ${error.errorCode}: ${error.description}")
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                // Muchos embeds muestran su botón de play y esperan un toque; además los
                // carteles de publicidad aparecen a los pocos segundos, así que se limpian
                // y se reintenta el play varias veces.
                for (retraso in listOf(0L, 700L, 1500L, 2400L, 3600L, 5200L)) {
                    view.postDelayed({
                        runCatching {
                            view.evaluateJavascript(WebViewFetcher.JS_MATAR_ANUNCIOS, null)
                        }
                        runCatching { view.evaluateJavascript(LIMPIAR_PAGINA_JS, null) }
                        runCatching { view.evaluateJavascript(AUTOPLAY_JS, null) }
                    }, retraso)
                }
            }
        })

        setWebChromeClient(object : WebChromeClient() {
            /** Pantalla completa del propio player (requestFullscreen del HTML5 video). */
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                val padre = this@apply.parent as? ViewGroup ?: return
                vistaCompleta = view
                padre.addView(
                    view,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }

            override fun onHideCustomView() {
                (vistaCompleta?.parent as? ViewGroup)?.removeView(vistaCompleta)
                vistaCompleta = null
            }

            /** Algunos players piden permiso para reproducir con audio o pantalla completa. */
            override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
                runCatching { request.grant(request.resources) }
            }

            /** Alertas/confirmaciones de los players: se aceptan para no bloquear el arranque. */
            override fun onJsAlert(
                view: WebView,
                url: String,
                message: String,
                result: android.webkit.JsResult
            ): Boolean {
                result.confirm()
                return true
            }

            override fun onJsConfirm(
                view: WebView,
                url: String,
                message: String,
                result: android.webkit.JsResult
            ): Boolean {
                result.confirm()
                return true
            }

            /** window.open / target="_blank": se abre en la misma WebView. */
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message
            ): Boolean {
                return false
            }
        })

        // Solo cabeceras que WebView acepta de forma segura al cargar una URL.
        val allowed = setOf("referer", "origin", "cookie", "user-agent", "accept-language")
        val extraHeaders = server.headers
            .filterKeys { it.lowercase() in allowed }
            .mapKeys { (key, _) -> key.lowercase().replaceFirstChar { it.uppercase() } }
        if (extraHeaders.isEmpty()) {
            loadUrl(server.url)
        } else {
            loadUrl(server.url, extraHeaders)
        }
    }
}

/** Redes de publicidad habituales en los hostings: se responden vacías. */
private val HOSTS_DE_ANUNCIOS = listOf(
    "doubleclick.net", "googlesyndication.com", "googleadservices.com",
    "popads.net", "popcash.net", "propellerads.com", "propellerpops.com",
    "exoclick.com", "exosrv.com", "juicyads.com", "adsterra.com",
    "hilltopads.net", "clickadu.com", "adcash.com", "trafficjunky.net",
    "onclickads.net", "mgid.com", "zedo.com", "revcontent.com"
)

/**
 * Quita los overlays de publicidad que se dibujan encima del reproductor y, si la página
 * sólo envuelve el player, pasa al iframe que realmente tiene el video.
 */
private const val LIMPIAR_PAGINA_JS = """
(function () {
  try {
    var estilos = document.createElement('style');
    estilos.innerHTML = [
      '[class*="overlay"]:not([class*="player"]) { pointer-events: none !important; }',
      '[id*="ad"]:not([id*="load"]), [class*="ads"], [class*="advert"] { display: none !important; }',
      'iframe[id*="ad"], div[id*="ad"], .popup, .pop-under { display: none !important; }',
      'body { background: #000 !important; overflow: hidden !important; }'
    ].join('
');
    document.head.appendChild(estilos);

    if (document.getElementById('__soloVideo')) { return; }
    var videos = document.getElementsByTagName('video');
    if (videos.length > 0) {
      // Sólo el video: se saca de la página y se clava a pantalla completa, así no se ve
      // la web del sitio ni sus carteles alrededor.
      var v = videos[0];
      try {
        var marco = document.createElement('div');
        marco.id = '__soloVideo';
        marco.style.cssText = 'position:fixed;inset:0;z-index:2147483647;background:#000;' +
          'display:flex;align-items:center;justify-content:center';
        v.parentNode.insertBefore(marco, v);
        marco.appendChild(v);
        v.style.cssText = 'width:100%;height:100%;max-width:100vw;max-height:100vh;' +
          'background:#000;object-fit:contain';
        v.setAttribute('controls', 'controls');
        v.setAttribute('playsinline', 'playsinline');
        try { v.muted = false; v.play(); } catch (e) {}
      } catch (e) {}
      return;
    }

    // Sin <video>: si hay un único iframe grande, es el player real.
    var iframes = document.querySelectorAll('iframe[src]');
    var mejor = null;
    var area = 0;
    for (var i = 0; i < iframes.length; i++) {
      var f = iframes[i];
      var cuadro = (f.clientWidth || 0) * (f.clientHeight || 0);
      if (cuadro > area && f.src.indexOf('about:') !== 0) { area = cuadro; mejor = f.src; }
    }
    if (mejor && iframes.length <= 2 && mejor !== location.href) { location.href = mejor; }
  } catch (e) {}
})();
"""

/**
 * Intenta arrancar la reproducción sola: desilencia el video, pulsa los botones de play
 * habituales y quita overlays que tapan el reproductor en Netu/Voe.
 */
private const val AUTOPLAY_JS = """
(function () {
  try {
    var videos = document.querySelectorAll('video');
    for (var i = 0; i < videos.length; i++) {
      var v = videos[i];
      v.muted = true;
      if (v.play) { var p = v.play(); if (p && p.catch) { p.catch(function () {}); } }
    }
    var selectores = [
      '.vjs-big-play-button', '.jw-icon-display', '.play-button', '.player-play',
      'button[class*="play"]', '.btn-play', '#play', '.play'
    ];
    for (var j = 0; j < selectores.length; j++) {
      var botones = document.querySelectorAll(selectores[j]);
      for (var k = 0; k < botones.length; k++) {
        try { botones[k].click(); } catch (e) {}
      }
    }
  } catch (e) {}
})();
"""

@Composable
private fun PlaybackErrorOverlay(
    message: String,
    isResolving: Boolean,
    onRetry: () -> Unit,
    onResolve: () -> Unit,
    onEmbed: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.86f))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "No se pudo reproducir este servidor",
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = message,
            color = Color.LightGray,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onRetry) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Reintentar")
            }
            OutlinedButton(onClick = onResolve, enabled = !isResolving) {
                if (isResolving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Build,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isResolving) "Resolviendo" else "Resolver")
            }
        }

        if (onEmbed != null) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(onClick = onEmbed) {
                Icon(
                    imageVector = Icons.Default.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Ver en el reproductor interno")
            }
            Text(
                text = "Abre la página del servidor dentro de la app: sirve cuando el enlace directo falla.",
                color = Color.Gray,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

private fun describePlaybackError(error: PlaybackException): String {
    val detail = error.cause?.message?.takeIf { it.isNotBlank() }
        ?: error.message?.takeIf { it.isNotBlank() }
    return if (detail == null) error.errorCodeName else "${error.errorCodeName}: $detail"
}
