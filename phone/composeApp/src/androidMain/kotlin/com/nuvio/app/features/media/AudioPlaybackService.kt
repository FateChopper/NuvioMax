package com.nuvio.app.features.media

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.nuvio.app.R
import com.nuvio.app.features.p2p.P2pStreamingException
import com.nuvio.app.features.player.LoudnessLeveler
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.ProcessedAudioRenderers
import com.nuvio.app.features.player.VolumeNormalizationProcessor
import kotlinx.coroutines.runBlocking
import java.io.IOException

/** Plays music and audiobooks while the app is out of sight, with the system's media notification. Films have their own. */
@OptIn(UnstableApi::class)
class AudioPlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val web = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        PlayerSettingsRepository.ensureLoaded()
        val normalization = VolumeNormalizationProcessor(LoudnessLeveler.Pace.MUSIC) {
            PlayerSettingsRepository.uiState.value.volumeNormalization
        }
        val player = ExoPlayer.Builder(this, ProcessedAudioRenderers(this, normalization))
            .setMediaSourceFactory(DefaultMediaSourceFactory(ResolvingDataSource.Factory(DefaultDataSource.Factory(this, web), ::playable)))
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SeekMs)
            .setSeekForwardIncrementMs(SeekMs)
            .build()
        player.addListener(LeaveTorrents(player))
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = normalization.onNextItem()
        })
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                val id = player.currentMediaItem?.mediaId ?: return
                tracks.groups.firstNotNullOfOrNull { group -> (0 until group.length).firstNotNullOfOrNull { group.getTrackFormat(it).metadata?.lyrics() } }
                    ?.let { LyricsInFile.found(id, it) }
            }
        })
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification_small) },
        )
        session = MediaSession.Builder(this, player)
            // Another session of the app, the video player's, has none.
            .setId("audio")
            .setCallback(Addresses)
            .apply { openApp()?.let(::setSessionActivity) }
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        P2pAudio.stop()
        session = null
        super.onDestroy()
    }

    private fun openApp(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)
        ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        ?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }

    /** Runs on the player's loading thread, which may wait. */
    private fun playable(request: DataSpec): DataSpec {
        AudioDownloads.file(request.uri.toString())?.let { return request.withUri(Uri.parse(it)) }
        val find: suspend (String) -> String = when (request.uri.scheme) {
            CloudAudio.Scheme -> CloudAudio::link
            EclipseAddons.Scheme -> MediaCatalog.addons::link
            CatalogSongScheme -> SongFinder::link
            P2pAudio.Scheme -> P2pAudio::link
            "https" -> CloudCopies::best
            else -> return request
        }
        val link = try {
            runBlocking { find(request.uri.toString()) }
        } catch (error: CloudFileMissing) {
            // As for a song that is gone from the web: the queue goes on with the next one.
            throw DataSourceException(error, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        } catch (error: TrackUnavailable) {
            throw DataSourceException(error, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        } catch (error: P2pStreamingException) {
            throw IOException(error)
        } catch (error: IllegalStateException) {
            throw IOException(error)
        }
        return request.withUri(Uri.parse(link))
    }

    private object Addresses : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { it.buildUpon().setUri(it.requestMetadata.mediaUri).build() })
    }

    /** A torrent is only shared in while it plays. After a pause, the player opens it again by itself. */
    private class LeaveTorrents(private val player: Player) : Player.Listener {
        private val later = Handler(Looper.getMainLooper())

        override fun onEvents(player: Player, events: Player.Events) {
            if (!events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) return
            later.removeCallbacksAndMessages(null)
            if (!plays()) later.postDelayed({ if (!plays()) P2pAudio.stop() }, PauseMs)
        }

        private fun plays() = player.playWhenReady && player.playbackState in listOf(Player.STATE_BUFFERING, Player.STATE_READY) &&
            player.currentMediaItem?.localConfiguration?.uri?.scheme == P2pAudio.Scheme
    }

    private companion object {
        const val PauseMs = 30_000L
        const val SeekMs = 15_000L
    }
}
