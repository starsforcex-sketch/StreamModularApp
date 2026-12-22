package com.streamer.player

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

/** Reproductor interno (Media3/ExoPlayer) para HLS (.m3u8) y MP4 autorizados. */
@Composable
fun InternalPlayer(server: VideoServer, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(server.url) {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("StreamerModular/1.0")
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
