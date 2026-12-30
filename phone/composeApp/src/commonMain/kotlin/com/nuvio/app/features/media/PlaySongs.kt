package com.nuvio.app.features.media

import com.nuvio.app.core.ui.NuvioToastController
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_songs_nowhere
import org.jetbrains.compose.resources.getString

/** Starts songs. One of the catalogue is looked for first, in every place it could be. */
internal object SongStart {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutableLooking = MutableStateFlow<String?>(null)
    private val mutableMissing = MutableStateFlow<Set<String>>(emptySet())
    private var asking: Job? = null
    private var sorting: Job? = null
    private var askedOpenverse: TimeSource.Monotonic.ValueTimeMark? = null

    fun reset() {
        asking?.cancel()
        sorting?.cancel()
        AudioPlayer.dismissSources()
        mutableLooking.value = null
        mutableMissing.value = emptySet()
        askedOpenverse = null
        MusicSources.clear()
    }

    /** The least time between two questions to Openverse. */
    var openverseRest = 6.seconds

    /** The id of the song that was tapped and is being looked for. */
    val looking: StateFlow<String?> = mutableLooking.asStateFlow()

    /** The ids of the songs that nobody had when they were last looked for. */
    val missing: StateFlow<Set<String>> = mutableMissing.asStateFlow()

    /** With [goOn], as for a whole list, the next song that plays takes the place of one that nobody has. */
    fun play(queue: AudioQueue, index: Int, shuffle: Boolean?, goOn: Boolean = false) {
        val song = queue.tracks.getOrNull(index) ?: return
        asking?.cancel()
        sorting?.cancel()
        mutableLooking.value = null
        AudioPlayer.dismissSources()
        if (song.isSound) {
            val library = MediaRepository.library.value
            val remote = song.isCloudFile || song.isAddonFile || song.id.startsWith(EclipseAddons.IdPrefix)
            if (!remote || (!library.lossless && !library.losslessOnly) || song.isStation) return start(queue, song, shuffle)
            val known = MusicSources.cached(song)
            val canLookUp = library.addons.any {
                !it.books && (it.searchable || it.resolvesIsrc && song.isrc.isNotBlank()) &&
                    !song.id.startsWith("${EclipseAddons.IdPrefix}${it.id}/")
            }
            if (known.isNotEmpty() || !canLookUp && song.isCloudFile) return startBest(queue, song, known, shuffle)
            val owner = MusicSources.session
            mutableLooking.value = song.id
            asking = scope.launch {
                // A slow alternative must never hold a known playable file for the full provider timeout.
                val options = try {
                    withTimeoutOrNull(1_500L) { MusicSources.choices(song) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                mutableLooking.value = null
                if (owner === MusicSources.session) startBest(queue, song, options.orEmpty(), shuffle)
            }
            return
        }
        mutableLooking.value = song.id
        asking = scope.launch {
            val others = queue.tracks.drop(index + 1) + queue.tracks.take(index)
            // What is known to play goes before a long search.
            val candidates = if (goOn) listOf(song) + others.filter { it.isSound }.take(1).ifEmpty { others.take(MostTried) } else listOf(song)
            val missed = mutableListOf<AudioTrack>()
            val found = candidates.firstOrNull { it.isFound().also { found -> if (!found) missed += it } }
            mutableLooking.value = null
            mutableMissing.update { it + missed.map(AudioTrack::id) }
            if (found == null) {
                if (goOn) NuvioToastController.show(getString(Res.string.media_songs_nowhere))
                else AudioPlayer.showSources(song)
                return@launch
            }
            start(queue.copy(tracks = queue.tracks - missed.toSet()), found, shuffle)
        }
    }

    private suspend fun AudioTrack.isFound(): Boolean = isSound || try {
        SongFinder.sound(this) != null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private fun startBest(queue: AudioQueue, song: AudioTrack, options: List<MusicSource>, shuffle: Boolean?) {
        val best = options.firstOrNull()?.track
        if (best == null || best.qualityRank() <= song.qualityRank() || queue.tracks.any { it.id == best.id }) {
            return start(queue, song, shuffle)
        }
        val replacement = best.copy(artworkUrl = best.artworkUrl ?: song.artworkUrl)
        start(queue.copy(tracks = queue.tracks.map { if (it.id == song.id) replacement else it }), replacement, shuffle)
    }

    private fun start(queue: AudioQueue, song: AudioTrack, shuffle: Boolean?) {
        mutableMissing.update { it - song.id }
        AudioPlayer.play(queue, queue.tracks.indexOfFirst { it.id == song.id }, shuffle = shuffle)
        if (queue.tracks.any { !it.isSound }) sorting = scope.launch { leaveMissingOut() }
    }

    /**
     * Takes the songs that nobody has out of the queue before their turn comes. Only the next few are looked for, as the
     * queue plays on. Without a connection they stay, and are looked for again with the next song.
     */
    private suspend fun leaveMissingOut() {
        val source = AudioPlayer.state.value?.queue?.source
        val known = mutableSetOf<String>()
        AudioPlayer.state.takeWhile { it != null && it.queue.source == source }.map { it!!.comingUp() }.distinctUntilChanged().collect { songs ->
            for ((ahead, song) in songs.withIndex()) {
                if (song.isSound || song.id in known) continue
                val found = try {
                    SongFinder.soundForSure(song) ?: run {
                        // Shown as missing, but only out of the queue when the last source is asked, which waits until it is next.
                        mutableMissing.update { it + song.id }
                        if (ahead == 0) onOpenverse(song) else continue
                    }
                } catch (_: NotAsked) {
                    return@collect
                }
                known += song.id
                val state = AudioPlayer.state.value ?: return@collect
                if (state.queue.source != source || state.queue.tracks.none { it.id == song.id }) return@collect
                if (found == null) AudioPlayer.leaveOut(song) else mutableMissing.update { it - song.id }
            }
        }
    }

    /** Many songs in a row that nobody has must not use up the few answers that Openverse gives. */
    private suspend fun onOpenverse(song: AudioTrack): AudioTrack? {
        askedOpenverse?.let { delay(openverseRest - it.elapsedNow()) }
        askedOpenverse = TimeSource.Monotonic.markNow()
        return SongFinder.onOpenverse(song)
    }

    private fun AudioState.comingUp(): List<AudioTrack> {
        val tracks = queue.tracks
        return List(minOf(LookedAhead, tracks.size - 1)) { tracks[(index + 1 + it) % tracks.size] }
    }

    private const val LookedAhead = 5
    private const val MostTried = 9
}

/** Whether it is known where it plays. Any other song has to be looked for. */
internal val AudioTrack.isSound: Boolean get() = !isCatalogSong || AudioDownloads.file(url) != null ||
    (MediaRepository.library.value.addons.none { !it.books && it.searchable } && SongFinder.inCloud(this) != null)

/** Whether what plays is the sound as it was recorded. */
internal val AudioTrack.isLossless: Boolean get() = lossless || isCatalogSong && SongFinder.inCloud(this)?.lossless == true

/** Plays on from [index]. With [shuffle] null, the player shuffles if it did so before. */
internal fun playSongs(queue: AudioQueue, index: Int, shuffle: Boolean? = null, goOn: Boolean = false) = SongStart.play(queue, index, shuffle, goOn)
