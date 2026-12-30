package com.nuvio.app.features.media

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.nuvio.app.core.build.AppFeaturePolicy
import com.google.common.util.concurrent.ListenableFuture

private const val Tag = "NuvioAudio"

/** Talks to [AudioPlaybackService], which owns the player and lives on while music plays in the background. */
@SuppressLint("StaticFieldLeak") // The application context.
internal actual object AudioEngine {
    /** Not in the Play Store version, which may not keep a service in the foreground for playback. */
    actual val supported: Boolean = AppFeaturePolicy.mediaPlaybackForegroundServiceEnabled

    private var context: Context? = null
    val appContext: Context? get() = context
    private val main = Handler(Looper.getMainLooper())
    private var connecting: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var listener: AudioEngineListener? = null
    private var onReady: ((MediaController) -> Unit)? = null

    fun initialize(context: Context) {
        this.context = context.applicationContext
    }

    actual val positionMs: Long get() = controller?.currentPosition?.coerceAtLeast(0) ?: 0

    actual fun play(queue: AudioQueue, index: Int, positionMs: Long, speed: Float, playWhenReady: Boolean, listener: AudioEngineListener) {
        this.listener = listener
        val items = queue.tracks.map { it.toMediaItem(queue.source) }
        whenConnected { player ->
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    // The system lowers music under a short message, but pauses speech.
                    .setContentType(if (queue.kind.isSpoken) C.AUDIO_CONTENT_TYPE_SPEECH else C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            player.setPlaybackSpeed(speed)
            player.setMediaItems(items, index, positionMs)
            player.playWhenReady = playWhenReady
            player.prepare()
        }
    }

    actual fun setPlaying(playing: Boolean) = whenConnected { if (playing) it.play() else it.pause() }

    actual fun seekTo(index: Int, positionMs: Long) = whenConnected { it.seekTo(index, positionMs) }

    actual fun setSpeed(speed: Float) = whenConnected { it.setPlaybackSpeed(speed) }

    actual fun setRepeat(repeat: Repeat) = whenConnected {
        it.repeatMode = when (repeat) {
            Repeat.Off -> Player.REPEAT_MODE_OFF
            Repeat.All -> Player.REPEAT_MODE_ALL
            Repeat.One -> Player.REPEAT_MODE_ONE
        }
    }

    actual fun arrange(queue: AudioQueue, index: Int) = whenConnected { player ->
        val now = player.currentMediaItemIndex
        val items = queue.tracks.map { it.toMediaItem(queue.source) }
        // The one that plays stays as it is, so nothing is heard of this.
        player.removeMediaItems(now + 1, player.mediaItemCount)
        player.removeMediaItems(0, now)
        player.addMediaItems(items.drop(index + 1))
        player.addMediaItems(0, items.take(index))
    }

    actual fun stop() = onMain {
        listener = null
        onReady = null
        controller?.run {
            removeListener(events)
            stop()
            clearMediaItems()
        }
        controller = null
        // Lets the service end with it.
        connecting?.let(MediaController::releaseFuture)
        connecting = null
    }

    /** Runs [action] now, or after what else waits for the service to answer. */
    private fun whenConnected(action: (MediaController) -> Unit) = onMain {
        controller?.let { return@onMain action(it) }
        val context = context ?: return@onMain
        val before = onReady
        onReady = { player ->
            before?.invoke(player)
            action(player)
        }
        if (connecting != null) return@onMain
        val token = SessionToken(context, ComponentName(context, AudioPlaybackService::class.java))
        val future = MediaController.Builder(context, token).setListener(closing).buildAsync()
        connecting = future
        future.addListener({ connected(future) }, ContextCompat.getMainExecutor(context))
    }

    private fun connected(future: ListenableFuture<MediaController>) {
        // Stopped while it was connecting.
        if (connecting !== future) return
        val player = runCatching { future.get() }.getOrElse { error ->
            Log.w(Tag, "Unable to reach the audio service", error)
            connecting = null
            onReady = null
            listener?.onError(trackOnly = false)
            return
        }
        controller = player
        player.addListener(events)
        onReady?.also { onReady = null }?.invoke(player)
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action)
    }

    private val closing = object : MediaController.Listener {
        override fun onDisconnected(controller: MediaController) {
            if (this@AudioEngine.controller !== controller) return
            val listener = listener
            stop()
            listener?.onClosed()
        }
    }

    private val events = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (player.playbackState == Player.STATE_ENDED) {
                listener?.onEnd()
                return
            }
            if (events.containsAny(
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAYER_ERROR,
                )
            ) {
                listener?.onPlayback(
                    playing = player.playWhenReady && player.playerError == null,
                    loading = player.playbackState == Player.STATE_BUFFERING,
                    durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0,
                )
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val index = controller?.currentMediaItemIndex ?: return
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                listener?.onTrack(index, byItself = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(Tag, "Playback failed: ${error.errorCodeName}")
            listener?.onError(trackOnly = error.errorCode in TrackErrors)
        }
    }

    /** What the next track may well not have: this one is gone, or is nothing this phone can play. */
    private val TrackErrors = setOf(
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    )
}

private fun AudioTrack.toMediaItem(source: AudioCollection?): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    // A controller does not hand over the address itself; the service reads it from here.
    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse(url)).build())
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist.ifEmpty { null })
            .setAlbumTitle(source?.title)
            .setArtworkUri(artworkUrl?.let(Uri::parse))
            .setMediaType(
                when (source?.kind) {
                    AudioKind.Book -> MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER
                    AudioKind.Podcast -> MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
                    else -> MediaMetadata.MEDIA_TYPE_MUSIC
                },
            )
            .build(),
    )
    .build()
