package com.nuvio.app.features.livetv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.SystemClock
import android.view.Gravity
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import com.nuvio.app.features.player.LiveContentTypeDataSource
import com.nuvio.app.features.player.LongLineDataSource
import com.nuvio.app.features.player.PlatformPlaybackDataSourceFactory
import com.nuvio.app.features.player.PlayerAudioFocus
import com.nuvio.app.features.player.Steady
import com.nuvio.app.features.player.isHlsResponse
import com.nuvio.app.features.player.keepSteady
import com.nuvio.app.features.player.playbackAudioAttributes
import com.nuvio.app.features.player.playbackMediaItemFromUrl
import com.nuvio.app.features.player.sanitizePlaybackHeaders
import com.nuvio.app.foldable.motion.NoStillOfVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@OptIn(UnstableApi::class)
@Composable
internal actual fun LiveTvWallPicture(
    channel: LiveTvChannel,
    attempt: Int,
    sound: Boolean,
    playing: Boolean,
    onState: (WallTileState) -> Unit,
    modifier: Modifier,
) {
    NoStillOfVideo()
    val context = LocalContext.current
    val latestOnState by rememberUpdatedState(onState)
    val latestPlaying by rememberUpdatedState(playing)
    val scope = rememberCoroutineScope()
    val tile = remember(channel, attempt) { WallPlayer(context, channel, scope) { latestOnState(it) } }
    LaunchedEffect(tile, sound) { tile.player.volume = if (sound) 1f else 0f }
    LaunchedEffect(tile, playing) { if (playing) tile.play() else tile.player.pause() }
    LaunchedEffect(tile) {
        while (true) {
            delay(250)
            tile.keepSteady()
        }
    }
    LifecycleStartEffect(tile) {
        if (latestPlaying) tile.play()
        onStopOrDispose { tile.stop() }
    }
    DisposableEffect(tile) { onDispose(tile::release) }
    AndroidView(
        modifier = modifier,
        factory = { WallTileView(it) },
        update = { it.show(tile) },
        onRelease = WallTileView::clear,
    )
}

/** One tile's player: small buffers, and no more than HD where the channel offers a choice, as several share the device. */
@OptIn(UnstableApi::class)
private class WallPlayer(
    context: Context,
    channel: LiveTvChannel,
    private val scope: CoroutineScope,
    private val onState: (WallTileState) -> Unit,
) : Player.Listener {
    private val url = channel.streamUrl
    private val launchId = launchIds.decrementAndGet()
    private val servedAsHls = AtomicBoolean(false)
    private var item = playbackMediaItemFromUrl(url, streamType = LiveTvPlayback.streamTypeOf(channel))
    private var restartedAtMs = 0L
    private var shown = false
    private var starting: Job? = null
    private val steady = Steady()
    var onVideoSize: (VideoSize) -> Unit = {}

    val player: ExoPlayer

    init {
        LiveTvPlayback.begin(launchId, url)
        val plain = PlatformPlaybackDataSourceFactory.create(
            context = context,
            defaultRequestHeaders = sanitizePlaybackHeaders(channel.headers),
            defaultResponseHeaders = emptyMap(),
            useYoutubeChunkedPlayback = false,
        )
        val source = LiveContentTypeDataSource.Factory(LongLineDataSource.Factory(plain, url)) { type, path -> if (isHlsResponse(type, path)) servedAsHls.set(true) }
        val extractors = DefaultExtractorsFactory().setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
        player = ExoPlayer.Builder(context)
            .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(source, extractors))
            .setAudioAttributes(playbackAudioAttributes, false)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 30_000, 1_000, 2_500)
                    .setTargetBufferBytes(BufferBytes)
                    .build(),
            )
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(1280, 720)
            .build()
        player.volume = 0f
        player.addListener(this)
        player.setMediaItem(item)
    }

    /** Goes on at the live edge, also after the app was in the background. */
    fun play() {
        if (player.playbackState == Player.STATE_IDLE || !player.playWhenReady) restart()
        player.play()
    }

    fun keepSteady() {
        if (shown && player.keepSteady(steady, SystemClock.elapsedRealtime())) restart()
    }

    fun stop() {
        starting?.cancel()
        player.stop()
    }

    private fun restart() {
        val isFirst = restartedAtMs == 0L
        restartedAtMs = SystemClock.elapsedRealtime()
        shown = false
        starting?.cancel()
        starting = scope.launch {
            // A portal's link may be good for one viewing only.
            if (!isFirst) LiveTvPlayback.renew(url)
            player.seekToDefaultPosition()
            player.prepare()
        }
    }

    /** It showed a picture since the last start and ran for a while, so it is worth another start. */
    private fun wasPlaying(): Boolean = shown && SystemClock.elapsedRealtime() - restartedAtMs > RestartAfterMs

    override fun onRenderedFirstFrame() {
        shown = true
        LiveTvPlayback.started()
        onState(WallTileState.Playing)
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) = onVideoSize(videoSize)

    override fun onPlaybackStateChanged(playbackState: Int) {
        // Servers close a live connection now and then. One that closes at once is really over.
        if (playbackState == Player.STATE_ENDED) {
            if (wasPlaying()) restart() else fail()
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        val isHls = item.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8
        when {
            servedAsHls.get() && !isHls -> {
                LiveTvPlayback.learnType(url, isHls = true)
                item = item.buildUpon().setMimeType(MimeTypes.APPLICATION_M3U8).build()
                player.setMediaItem(item)
                restart()
            }
            wasPlaying() -> restart()
            else -> fail()
        }
    }

    private fun fail() {
        LiveTvPlayback.started()
        onState(WallTileState.Failed)
    }

    fun release() {
        starting?.cancel()
        player.release()
        LiveTvPlayback.end(launchId)
    }

    private companion object {
        /** Below zero, where the player's own launches never are. */
        val launchIds = AtomicLong(0)
        const val BufferBytes = 24 * 1024 * 1024
        const val RestartAfterMs = 10_000L
    }
}

@OptIn(UnstableApi::class)
private class WallTileView(context: Context) : FrameLayout(context) {
    private val surface = SurfaceView(context)
    private val frame = AspectRatioFrameLayout(context).apply {
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        setAspectRatio(16f / 9f)
        addView(surface)
    }
    private var shown: WallPlayer? = null

    init {
        keepScreenOn = true
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
    }

    fun show(tile: WallPlayer) {
        if (tile === shown) return
        clear()
        shown = tile
        tile.onVideoSize = { size ->
            if (size.height > 0) frame.setAspectRatio(size.width * size.pixelWidthHeightRatio / size.height)
        }
        tile.player.setVideoSurfaceView(surface)
    }

    fun clear() {
        shown?.let {
            it.onVideoSize = {}
            it.player.clearVideoSurfaceView(surface)
        }
        shown = null
    }
}

@Composable
internal actual fun LiveTvWallAudio(playing: Boolean, onPlayingChange: (Boolean) -> Unit) {
    val context = LocalContext.current.applicationContext
    val latestPlaying by rememberUpdatedState(playing)
    val latestOnChange by rememberUpdatedState(onPlayingChange)
    val focus = remember(context) {
        PlayerAudioFocus(context, { latestPlaying }, pause = { latestOnChange(false) }, resume = { latestOnChange(true) })
    }
    LaunchedEffect(focus, playing) { if (playing) focus.request() }
    DisposableEffect(focus) { onDispose(focus::abandon) }
    DisposableEffect(context) {
        val unplugged = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = latestOnChange(false)
        }
        // Only the system may send this one, so it needs no export flag.
        context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        onDispose { context.unregisterReceiver(unplugged) }
    }
}
