package com.streammodular.app.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer

private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    title: String,
    currentServer: VideoServer,
    availableServers: List<VideoServer>,
    isResolving: Boolean = false,
    onResolve: () -> Unit = {},
    onSelectServer: (VideoServer) -> Unit,
    onBack: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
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
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (currentServer.isEmbedPlayable) {
                    EmbedWebView(
                        server = currentServer,
                        isResolving = isResolving,
                        onResolve = onResolve
                    )
                } else {
                    ExoPlayerSurface(
                        server = currentServer,
                        isResolving = isResolving,
                        onResolve = onResolve
                    )
                }
            }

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
                }

                Spacer(modifier = Modifier.height(8.dp))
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
                        text = "Servidor embebido: se reproduce dentro de la app. Si no carga, resuélvelo con un script o ábrelo en el navegador.",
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
                        Text(if (isResolving) "Resolviendo..." else "Resolver con script")
                    }
                }

                val playable = availableServers.filter { it.canPlayInApp }
                if (playable.size > 1) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Cambiar de servidor",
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

/**
 * Reproductor ExoPlayer (HLS / DASH / MP4 / WebM) con manejo de errores y reintento.
 */
@OptIn(UnstableApi::class)
@Composable
private fun ExoPlayerSurface(
    server: VideoServer,
    isResolving: Boolean,
    onResolve: () -> Unit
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
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view -> view.player = exoPlayer },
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
    onResolve: () -> Unit
) {
    var reloadKey by remember(server.url) { mutableIntStateOf(0) }
    var errorMessage by remember(server.url, reloadKey) { mutableStateOf<String?>(null) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // key(...) fuerza a recrear la WebView cuando el usuario pulsa "Reintentar"
        key(server.url, reloadKey) {
            AndroidView(
                factory = { ctx ->
                    createEmbedWebView(ctx, server) { message -> errorMessage = message }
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
    onError: (String) -> Unit
): WebView {
    return WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadsImagesAutomatically = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.setSupportMultipleWindows(false)
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.userAgentString = MOBILE_USER_AGENT
        keepScreenOn = true
        setBackgroundColor(android.graphics.Color.BLACK)

        setWebViewClient(object : WebViewClient() {
            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    onError("Error ${error.errorCode}: ${error.description}")
                }
            }
        })
        setWebChromeClient(WebChromeClient())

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

@Composable
private fun PlaybackErrorOverlay(
    message: String,
    isResolving: Boolean,
    onRetry: () -> Unit,
    onResolve: () -> Unit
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
    }
}

private fun describePlaybackError(error: PlaybackException): String {
    val detail = error.cause?.message?.takeIf { it.isNotBlank() }
        ?: error.message?.takeIf { it.isNotBlank() }
    return if (detail == null) error.errorCodeName else "${error.errorCodeName}: $detail"
}
