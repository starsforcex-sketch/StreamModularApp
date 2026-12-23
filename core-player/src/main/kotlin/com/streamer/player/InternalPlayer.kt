package com.streamer.player

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.delay

/**
 * Reproductor interno con ExoPlayer (Media3) y controles propios:
 * play/pause central, retroceder/avanzar 10 segundos, barra de progreso
 * con tiempos y botón de pantalla completa. Los controles se ocultan
 * solos a los 3 segundos y vuelven al tocar el video.
 * - HLS (.m3u8) y MP4/WebM directos, con headers del servidor.
 * - Servidores embed en la WebView integrada y visible.
 * Avisa con [onError] si el servidor falla, para probar el siguiente.
 */
@Composable
fun InternalPlayer(
    server: VideoServer,
    modifier: Modifier = Modifier,
    isFullscreen: Boolean = false,
    onToggleFullscreen: () -> Unit = {},
    onError: () -> Unit = {},
    onBuffering: (Boolean) -> Unit = {}
) {
    val direct = server.url.contains(".m3u8", ignoreCase = true) ||
        server.url.contains(".mp4", ignoreCase = true) ||
        server.url.contains(".webm", ignoreCase = true)
    if (direct) {
        DirectPlayer(server, modifier, isFullscreen, onToggleFullscreen, onError, onBuffering)
    } else {
        EmbedPlayer(server, modifier, onError)
    }
}

@Composable
private fun DirectPlayer(
    server: VideoServer,
    modifier: Modifier = Modifier,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onError: () -> Unit,
    onBuffering: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val currentOnError by rememberUpdatedState(onError)
    val currentOnBuffering by rememberUpdatedState(onBuffering)
    var isPlaying by remember(server.url) { mutableStateOf(false) }
    var positionMs by remember(server.url) { mutableLongStateOf(0L) }
    var durationMs by remember(server.url) { mutableLongStateOf(0L) }
    var controlsVisible by remember(server.url) { mutableStateOf(true) }
    var scrubbing by remember(server.url) { mutableStateOf(false) }
    var scrubValue by remember(server.url) { mutableFloatStateOf(0f) }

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

                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }
            })
            setMediaSource(source)
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    LaunchedEffect(player, scrubbing) {
        while (true) {
            if (!scrubbing) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                durationMs = player.duration.takeIf { it > 0 } ?: 0L
            }
            delay(500)
        }
    }
    LaunchedEffect(controlsVisible, isPlaying) {
        if (controlsVisible && isPlaying) {
            delay(3_000)
            controlsVisible = false
        }
    }

    Box(modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    keepScreenOn = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            update = { it.player = player }
        )
        // Toque en el video: mostrar/ocultar controles.
        Box(
            Modifier.fillMaxSize().clickable { controlsVisible = !controlsVisible }
        )
        if (controlsVisible) {
            Column(
                Modifier.fillMaxSize().background(Color(0x66000000))
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    ControlButton(
                        label = if (isFullscreen) "🗗" else "⛶",
                        size = 44,
                        description = "Pantalla completa"
                    ) { onToggleFullscreen() }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    Row(
                        Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp)
                    ) {
                        ControlButton("⏪", 56, "Retroceder 10 segundos") {
                            player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                            positionMs = player.currentPosition.coerceAtLeast(0L)
                        }
                        ControlButton(
                            label = if (isPlaying) "⏸" else "▶",
                            size = 76,
                            description = "Play/Pause"
                        ) {
                            if (player.isPlaying) player.pause() else player.play()
                        }
                        ControlButton("⏩", 56, "Avanzar 10 segundos") {
                            val dur = player.duration
                            val target = player.currentPosition + 10_000L
                            player.seekTo(if (dur > 0) target.coerceAtMost(dur) else target)
                            positionMs = player.currentPosition.coerceAtLeast(0L)
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        formatTime(if (scrubbing) (scrubValue * durationMs).toLong() else positionMs),
                        color = Color.White, fontSize = 12.sp
                    )
                    Slider(
                        value = if (scrubbing) scrubValue
                        else if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
                        onValueChange = { scrubbing = true; scrubValue = it },
                        onValueChangeFinished = {
                            if (durationMs > 0) {
                                player.seekTo((scrubValue * durationMs).toLong())
                            }
                            scrubbing = false
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF00E5FF),
                            activeTrackColor = Color(0xFF00E5FF),
                            inactiveTrackColor = Color(0x66FFFFFF)
                        )
                    )
                    Text(formatTime(durationMs), color = Color.White, fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun ControlButton(
    label: String,
    size: Int,
    description: String,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Color(0x55000000))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = Color.White,
            fontSize = (size / 2.4f).sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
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
