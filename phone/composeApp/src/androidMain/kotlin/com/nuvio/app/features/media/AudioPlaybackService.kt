package com.nuvio.app.features.media

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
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
import kotlinx.coroutines.runBlocking
import java.io.IOException

/** Plays music and audiobooks while the app is out of sight, with the system's media notification. Films have their own. */
@OptIn(UnstableApi::class)
class AudioPlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val web = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ResolvingDataSource.Factory(DefaultDataSource.Factory(this, web), ::playable)))
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SeekMs)
            .setSeekForwardIncrementMs(SeekMs)
            .build()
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
        session = null
        super.onDestroy()
    }

    private fun openApp(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)
        ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        ?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }

    /** Runs on the player's loading thread, which may wait. */
    private fun playable(request: DataSpec): DataSpec {
        val find: suspend (String) -> String = when (request.uri.scheme) {
            CloudAudio.Scheme -> CloudAudio::link
            EclipseAddons.Scheme -> MediaCatalog.addons::link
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

    private companion object {
        const val SeekMs = 15_000L
    }
}
