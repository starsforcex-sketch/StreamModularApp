package com.streamer.player

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.streamer.model.VideoServer

/**
 * Reproductor interno: ExoPlayer para enlaces directos HLS/MP4 y WebView
 * integrada para servidores embed (iframe) de la página configurada.
 */
@Composable
fun InternalPlayer(server: VideoServer, modifier: Modifier = Modifier) {
    val direct = server.url.contains(".m3u8", ignoreCase = true) ||
        server.url.contains(".mp4", ignoreCase = true)
    if (direct) DirectPlayer(server, modifier) else EmbedPlayer(server, modifier)
}

@Composable
private fun DirectPlayer(server: VideoServer, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(server.url) {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            .setDefaultRequestProperties(server.headers)
        val source = if (server.isHls) {
            HlsMediaSource.Factory(httpFactory).createMediaSource(ExoMediaItem.fromUri(server.url))
        } else {
            ProgressiveMediaSource.Factory(httpFactory).createMediaSource(ExoMediaItem.fromUri(server.url))
        }
        ExoPlayer.Builder(context).build().apply {
            setMediaSource(source)
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        modifier = modifier,
        factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = true } },
        update = { it.player = player }
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbedPlayer(server: VideoServer, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
                loadUrl(server.url, server.headers)
            }
        },
        update = { webView ->
            if (webView.url != server.url) webView.loadUrl(server.url, server.headers)
        }
    )
}
