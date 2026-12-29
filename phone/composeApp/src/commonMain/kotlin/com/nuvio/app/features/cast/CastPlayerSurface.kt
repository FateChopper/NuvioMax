package com.nuvio.app.features.cast

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.player.AudioTrack
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.PlayerSubtitleCueParser
import com.nuvio.app.features.player.SubtitleTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cast_connecting
import nuvio.composeapp.generated.resources.cast_playing_on
import org.jetbrains.compose.resources.stringResource

/** Stands where the video would be while a TV plays it, and lets the player's own controls steer the TV. */
@Composable
internal fun CastPlayerSurface(
    target: CastTarget,
    media: CastMedia,
    playWhenReady: Boolean,
    readSubtitle: suspend (url: String) -> String,
    onStarted: () -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onProblem: (CastProblem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val session = target.session
    val snapshot by rememberUpdatedState(onSnapshot)
    val problem by rememberUpdatedState(onProblem)
    val started by rememberUpdatedState(onStarted)
    val wanted by rememberUpdatedState(playWhenReady)
    var subtitleUrl by remember(target, media) { mutableStateOf<String?>(null) }
    // The TV goes on telling about the episode before until this one has been handed over.
    var first by remember(target, media) { mutableStateOf<Int?>(null) }
    val loaded = first != null
    val controller = remember(target, media) { CastController(session) { subtitleUrl = it } }

    LaunchedEffect(controller) { onControllerReady(controller) }
    LaunchedEffect(target, media, subtitleUrl) {
        val url = subtitleUrl
        // Subtitles are usually chosen right after the source opens; one load for both is quicker.
        if (url == null && !loaded) delay(SubtitleWaitMs)
        val captions = url?.let {
            try {
                webVtt(PlayerSubtitleCueParser.parse(readSubtitle(it), it))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        }
        if (loaded) {
            val now = session.playback.value
            session.load(media.copy(startPositionMs = session.positionMs(), play = if (now.loading) wanted else now.playing, captions = captions))
        } else {
            first = session.load(media.copy(play = wanted, captions = captions))
        }
    }
    LaunchedEffect(playWhenReady) {
        if (!loaded) return@LaunchedEffect
        if (playWhenReady) session.play() else session.pause()
    }
    LaunchedEffect(target, media) {
        session.playback.first { it.isAbout(first) && it.connected && !it.loading && it.problem == null }
        started()
    }
    LaunchedEffect(target, media) {
        while (true) {
            val playback = session.playback.value
            playback.problem?.let {
                problem(it)
                return@LaunchedEffect
            }
            if (!playback.isAbout(first)) {
                snapshot(PlayerPlaybackSnapshot(isLoading = true, positionMs = media.startPositionMs))
                delay(SnapshotMs)
                continue
            }
            val position = session.positionMs()
            snapshot(
                PlayerPlaybackSnapshot(
                    isLoading = playback.loading,
                    isPlaying = playback.playing,
                    isEnded = playback.ended,
                    durationMs = playback.durationMs,
                    positionMs = position,
                    bufferedPositionMs = position,
                    playbackSpeed = playback.speed,
                ),
            )
            delay(SnapshotMs)
        }
    }

    CastScreen(target.device.name, connected = loaded, artworkUrl = media.artworkUrl, modifier = modifier)
}

private fun CastPlayback.isAbout(first: Int?) = first != null && load >= first

@Composable
internal fun CastScreen(name: String, connected: Boolean, artworkUrl: String?, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        AsyncImage(artworkUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.32f)
        Column(Modifier.padding(horizontal = 24.dp, vertical = 88.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.CastConnected, null, Modifier.size(40.dp), tint = Color.White)
            Text(
                stringResource(if (connected) Res.string.cast_playing_on else Res.string.cast_connecting, name),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private class CastController(private val session: CastSession, private val onSubtitle: (String?) -> Unit) : PlayerEngineController {
    override fun play() = session.play()
    override fun pause() = session.pause()
    override fun seekTo(positionMs: Long) = session.seekTo(positionMs)
    override fun seekBy(offsetMs: Long) = session.seekTo((session.positionMs() + offsetMs).coerceAtLeast(0L))
    override fun retry() = session.play()
    override fun setPlaybackSpeed(speed: Float) = session.setSpeed(speed)
    override fun setMuted(muted: Boolean) = session.setMuted(muted)
    // The TV picks the sound track itself, and can't show the file's own subtitles.
    override fun getAudioTracks(): List<AudioTrack> = emptyList()
    override fun getSubtitleTracks(): List<SubtitleTrack> = emptyList()
    override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
    override fun selectAudioTrack(index: Int) = Unit
    override fun selectSubtitleTrack(index: Int) = Unit
    override fun setSubtitleUri(url: String) = onSubtitle(url)
    override fun clearExternalSubtitle() = onSubtitle(null)
    override fun clearExternalSubtitleAndSelect(trackIndex: Int) = onSubtitle(null)
}

private const val SnapshotMs = 500L
private const val SubtitleWaitMs = 700L
