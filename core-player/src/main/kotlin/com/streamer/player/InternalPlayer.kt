package com.streamer.player

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.streamer.model.VideoServer

/**
 * Reproductor interno con ExoPlayer (Media3):
 * - Enlaces directos HLS (.m3u8) y MP4/WebM se reproducen con ExoPlayer,
 *   pasando los headers del servidor (Referer, User-Agent, etc.).
 * - Servidores embed se muestran en la WebView integrada y visible.
 * Avisa con [onError] si el servidor falla, para probar el siguiente,
 * y con [onBuffering] mientras carga.
 */
@Composable
fun InternalPlayer(
    server: VideoServer,
    modifier: Modifier = Modifier,
    onError: () -> Unit = {},
    onBuffering: (Boolean) -> Unit = {}
) {
    val direct = server.url.contains(".m3u8", ignoreCase = true) ||
        server.url.contains(".mp4", ignoreCase = true) ||
        server.url.contains(".webm", ignoreCase = true)
    if (direct) DirectPlayer(server, modifier, onError, onBuffering)
    else EmbedPlayer(server, modifier, onError)
}

@Composable
private fun DirectPlayer(
    server: VideoServer,
    modifier: Modifier = Modifier,
    onError: () -> Unit,
    onBuffering: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val currentOnError by rememberUpdatedState(onError)
    val currentOnBuffering by rememberUpdatedState(onBuffering)
    val player = remember(server.url) {
        val headers = server.headers.filterKeys {
            !it.equals("User-Agent", ignoreCase = true)
        }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
            .setUserAgent(
                server.headers.entries
                    .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                    ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                    "Chrome/126.0 Mobile Safari/537.36"
            )
            .setDefaultRequestProperties(headers)
        val source = if (server.isHls) {
            HlsMediaSource.Factory(httpFactory)
                .createMediaSource(ExoMediaItem.fromUri(server.url))
        } else {
            ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(ExoMediaItem.fromUri(server.url))
        }
        ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    currentOnBuffering(false)
                    currentOnError()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    currentOnBuffering(playbackState == Player.STATE_BUFFERING)
                }
            })
            setMediaSource(source)
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            }
        },
        update = { it.player = player }
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbedPlayer(
    server: VideoServer,
    modifier: Modifier = Modifier,
    onError: () -> Unit
) {
    val currentOnError by rememberUpdatedState(onError)
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                webViewClient = object : WebViewClient() {
                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError
                    ) {
                        if (request.isForMainFrame) currentOnError()
                    }
                }
                webChromeClient = WebChromeClient()
                loadUrl(server.url, server.headers)
            }
        },
        update = { webView ->
            if (webView.url != server.url) webView.loadUrl(server.url, server.headers)
        }
    )
}
