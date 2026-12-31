package com.nuvio.app.features.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** When playback stops by itself. */
internal sealed interface SleepTimer {
    data class After(val minutes: Int) : SleepTimer
    data object EndOfTrack : SleepTimer
}

/** What comes after the last track, or after each one. */
internal enum class Repeat { Off, All, One }

internal data class AudioState(
    val queue: AudioQueue,
    val index: Int,
    val playing: Boolean = true,
    val loading: Boolean = true,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val failed: Boolean = false,
    val sleep: SleepTimer? = null,
    val repeat: Repeat = Repeat.Off,
    /** The order before it was shuffled; null when it is not. */
    val ordered: List<AudioTrack>? = null,
) {
    val track: AudioTrack get() = queue.tracks[index]
    val hasNext: Boolean get() = index < queue.tracks.lastIndex || repeat == Repeat.All
    val shuffled: Boolean get() = ordered != null
    val isBook: Boolean get() = queue.kind == AudioKind.Book
    val isSpoken: Boolean get() = queue.kind.isSpoken
}

/** Plays songs and books, keeps the place in a book, and runs the sleep timer. To be used on the main thread. */
internal object AudioPlayer : AudioEngineListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutableState = MutableStateFlow<AudioState?>(null)
    private var saving: Job? = null
    private var sleeping: Job? = null

    /** Songs in a row that could not be played. */
    private var skipped = 0
    private var recovery: Job? = null
    private var retried = false
    private val request = MutableStateFlow<AudioTrack?>(null)
    val sourceRequest = request.asStateFlow()

    fun dismissSources() { request.value = null }
    fun showSources(song: AudioTrack) { request.value = song }

    private fun cancelRecovery() {
        recovery?.cancel()
        recovery = null
        retried = false
        dismissSources()
    }

    /** Switch just this recording. Keep the queue, shuffle order, timer and elapsed time. */
    fun chooseSource(original: AudioTrack, next: AudioTrack) {
        cancelRecovery()
        val state = mutableState.value
        if (state == null || state.isSpoken || state.track.url != original.url) {
            play(AudioQueue(listOf(next)))
            return
        }
        replaceSource(state, next, positionMs, playWhenReady = state.failed || state.playing)
    }

    private fun replaceSource(state: AudioState, next: AudioTrack, at: Long, playWhenReady: Boolean) {
        val replacement = next.withRecordingOf(state.track)
        fun List<AudioTrack>.replaced() = map { if (it.url == state.track.url) replacement else it }.distinctBy { it.id }
        val queue = state.queue.copy(tracks = state.queue.tracks.replaced())
        val index = queue.tracks.indexOfFirst { it.id == replacement.id }
        retry(state.copy(queue = queue, ordered = state.ordered?.replaced()), index, at, playWhenReady)
    }

    private fun recoverSource(state: AudioState) {
        if (recovery?.isActive == true) return
        val song = state.track
        val at = positionMs
        val profile = MediaRepository.profile
        val attempted = if (song.isCatalogSong) MusicSources.attempts.value[song.url] else null
        val failed = if (song.isCatalogSong) attempted?.virtualLink else song.url
        if (failed != null) {
            CloudAudio.invalidate(failed)
            MediaCatalog.addons.invalidate(failed)
        }
        if (retried) {
            mutableState.value = state.copy(failed = true, playing = false, loading = false)
            request.value = song
            return
        }
        retried = true
        mutableState.value = state.copy(loading = true, failed = false)
        recovery = scope.launch {
            val choices = try {
                MusicSources.choices(attempted?.anchor(song) ?: song)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            val live = mutableState.value ?: return@launch
            if (!isActive || live.track.url != song.url || MediaRepository.profile != profile) return@launch
            val next = choices.firstOrNull {
                it.track.id != attempted?.trackId && it.track.url != failed && it.track.url != song.url
            }
            recovery = null
            if (next != null) replaceSource(live, next.track, at, playWhenReady = live.playing)
            else {
                mutableState.value = live.copy(failed = true, playing = false, loading = false)
                request.value = song
            }
        }
    }

    /** Null while nothing is open. */
    val state: StateFlow<AudioState?> = mutableState.asStateFlow()

    val positionMs: Long get() = AudioEngine.positionMs

    /** Plays [queue] from [index]. Shuffling and repeating stay as they are for music, unless [shuffle] says otherwise. */
    fun play(queue: AudioQueue, index: Int = 0, positionMs: Long = 0, shuffle: Boolean? = null) {
        if (index !in queue.tracks.indices) return
        cancelRecovery()
        keepPlace()
        val spoken = queue.kind.isSpoken
        val open = mutableState.value
        val shuffled = !spoken && (shuffle ?: (open?.shuffled == true))
        val order = if (shuffled) shuffled(queue.tracks, index) else queue.tracks
        val state = AudioState(
            queue = queue.copy(tracks = order),
            index = if (shuffled) 0 else index,
            durationMs = queue.tracks[index].durationMs,
            speed = if (spoken) MediaRepository.library.value.bookSpeed else 1f,
            // A timer set for the night outlives a change of song.
            sleep = open?.sleep,
            repeat = open?.repeat?.takeUnless { spoken } ?: Repeat.Off,
            ordered = queue.tracks.takeIf { shuffled },
        )
        start(state, positionMs)
    }

    private fun start(state: AudioState, positionMs: Long, useOrigin: Boolean = false) {
        if (!useOrigin && !state.isSpoken && state.playing) DiscoveryPlayback.play(state.track)
        mutableState.value = state
        AudioEngine.play(state.queue, state.index, positionMs, state.speed, state.playing, this)
        AudioEngine.setRepeat(state.repeat)
        remember(state)
        saving?.cancel()
        saving = scope.launch {
            while (isActive) {
                delay(SaveEveryMs)
                if (mutableState.value?.playing == true) keepPlace()
            }
        }
    }

    /** Tries again, or [index] instead, with all else as it is. */
    private fun retry(state: AudioState, index: Int, positionMs: Long = 0, playWhenReady: Boolean = true) =
        start(state.copy(index = index, playing = playWhenReady, loading = true, failed = false, durationMs = state.queue.tracks[index].durationMs), positionMs)

    private fun remember(state: AudioState) {
        if (!state.isSpoken) MediaRepository.played(state.track)
    }

    fun setShuffled(on: Boolean) {
        val state = mutableState.value ?: return
        if (state.isSpoken || on == state.shuffled) return
        // What was put in the queue since is at the end of the old order.
        val tracks = if (on) shuffled(state.queue.tracks, state.index) else state.ordered.orEmpty().let { old -> old.filter { it in state.queue.tracks } + state.queue.tracks.filter { it !in old } }
        arrange(state.copy(ordered = state.queue.tracks.takeIf { on }), tracks)
    }

    fun setRepeat(repeat: Repeat) {
        val state = mutableState.value ?: return
        mutableState.value = state.copy(repeat = repeat)
        AudioEngine.setRepeat(repeat)
    }

    /** Puts [song] after the one that plays, or [last]. It moves there when it was in the queue already. */
    fun enqueue(song: AudioTrack, last: Boolean) {
        val state = mutableState.value ?: return play(AudioQueue(listOf(song)))
        if (state.isSpoken || song.id == state.track.id) return
        val others = state.queue.tracks.filter { it.id != song.id }
        val place = if (last) others.size else others.indexOfFirst { it.id == state.track.id } + 1
        arrange(state, others.take(place) + song + others.drop(place))
    }

    fun removeFromQueue(trackId: String) {
        val state = mutableState.value ?: return
        if (trackId != state.track.id) arrange(state, state.queue.tracks.filter { it.id != trackId })
    }

    /** Takes a song out that nobody has, from the old order too. */
    fun leaveOut(song: AudioTrack) {
        val state = mutableState.value ?: return
        if (song.id == state.track.id) return
        arrange(state.copy(ordered = state.ordered?.filter { it.id != song.id }), state.queue.tracks.filter { it.id != song.id })
    }

    private fun arrange(state: AudioState, tracks: List<AudioTrack>) {
        val index = tracks.indexOfFirst { it.id == state.track.id }
        if (index < 0) return
        val changed = state.copy(queue = state.queue.copy(tracks = tracks), index = index)
        mutableState.value = changed
        AudioEngine.arrange(changed.queue, index)
    }

    private fun shuffled(tracks: List<AudioTrack>, first: Int): List<AudioTrack> =
        listOf(tracks[first]) + tracks.filterIndexed { index, _ -> index != first }.shuffled()

    /** Goes on with [tracks] of [book] where it was left. */
    fun resume(book: AudioCollection, tracks: List<AudioTrack>) {
        val place = MediaRepository.library.value.progressOf(book.id)
        val chapter = place?.placeIn(tracks)
        play(AudioQueue(tracks, book), chapter ?: 0, if (chapter == null) 0 else place.positionMs)
    }

    fun toggle() {
        val state = mutableState.value ?: return
        if (state.failed) {
            cancelRecovery()
            return retry(state, state.index, positionMs)
        }
        if (recovery?.isActive == true) {
            mutableState.value = state.copy(playing = !state.playing)
            return
        }
        AudioEngine.setPlaying(!state.playing)
    }

    fun seekTo(positionMs: Long) {
        val state = mutableState.value ?: return
        AudioEngine.seekTo(state.index, positionMs.coerceIn(0, state.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE))
        keepPlace()
    }

    fun seekBy(ms: Long) = seekTo(positionMs + ms)

    fun open(index: Int) {
        val state = mutableState.value ?: return
        if (index !in state.queue.tracks.indices) return
        // The controller may already have stopped while another copy was being resolved.
        val needsRestart = state.failed || recovery?.isActive == true
        cancelRecovery()
        if (needsRestart) return retry(state, index)
        AudioEngine.seekTo(index, 0)
        AudioEngine.setPlaying(true)
    }

    fun next() {
        val state = mutableState.value ?: return
        if (state.hasNext) open((state.index + 1) % state.queue.tracks.size)
    }

    /** Back to the start of the track, or to the one before it when it has only just begun. */
    fun previous() {
        val state = mutableState.value ?: return
        if (state.index == 0 || positionMs > RestartAfterMs) seekTo(0) else open(state.index - 1)
    }

    /** The track before this one, however far this one is. */
    fun previousTrack() {
        val state = mutableState.value ?: return
        if (state.index > 0) open(state.index - 1)
    }

    fun setSpeed(speed: Float) {
        val state = mutableState.value ?: return
        AudioEngine.setSpeed(speed)
        mutableState.value = state.copy(speed = speed)
        if (state.isSpoken) MediaRepository.setBookSpeed(speed)
    }

    fun setSleep(sleep: SleepTimer?) {
        sleeping?.cancel()
        mutableState.update { it?.copy(sleep = sleep) }
        if (sleep is SleepTimer.After) sleeping = scope.launch {
            delay(sleep.minutes * 60_000L)
            keepPlace()
            fallAsleep()
        }
    }

    fun stop() {
        if (mutableState.value == null) return
        keepPlace()
        AudioEngine.stop()
        onClosed()
    }

    /** [stop] for when the profile is gone: its place in a book is not kept. Can be called on any thread. */
    fun close() {
        AudioEngine.stop()
        onClosed()
    }

    override fun onPlayback(playing: Boolean, loading: Boolean, durationMs: Long) {
        val before = mutableState.value ?: return
        // The failing engine reports paused as it tears down. Only a user pause or timer should
        // change the requested play state while another copy is being found.
        if (recovery?.isActive == true) return
        if (playing && !loading) skipped = 0
        mutableState.value = before.copy(
            playing = playing,
            loading = loading,
            durationMs = durationMs.takeIf { it > 0 } ?: before.durationMs,
            failed = before.failed && !loading && !playing,
        )
        if (before.playing && !playing) keepPlace()
    }

    override fun onTrack(index: Int, byItself: Boolean) {
        val state = mutableState.value ?: return
        if (index !in state.queue.tracks.indices) return
        // Also when the same song starts over.
        if (byItself && state.sleep == SleepTimer.EndOfTrack) fallAsleep()
        if (index == state.index) return
        cancelRecovery()
        mutableState.update { it?.copy(index = index, durationMs = state.queue.tracks[index].durationMs) }
        mutableState.value?.let { current ->
            if (!current.isSpoken && current.playing) DiscoveryPlayback.play(current.track)
            remember(current)
        }
        keepPlace()
    }

    override fun onEnd() {
        val state = mutableState.value ?: return
        // Heard to the end: it leaves the books to go on with.
        if (state.isSpoken) state.queue.source?.let { MediaRepository.finish(it.id) }
        AudioEngine.stop()
        onClosed()
    }

    override fun onError(trackOnly: Boolean) {
        keepPlace()
        // One song that is gone should not end the music. Many in a row mean that something else is wrong.
        val state = mutableState.value
        if (state != null && !state.isSpoken && DiscoveryPlayback.retryDirect(state.track.url)) {
            // Keep the queue and position if an ephemeral TorBox URL has just expired.
            return start(state.copy(loading = true, failed = false), positionMs, useOrigin = true)
        }
        if (state != null && !state.isSpoken && !state.track.isStation && state.sleep != SleepTimer.EndOfTrack &&
            (DiscoveryCatalog.canCache(state.track) || state.track.isAddonFile || state.track.id.startsWith(EclipseAddons.IdPrefix) || state.track.isCloudFile ||
                state.track.isCatalogSong || MusicSources.cached(state.track).isNotEmpty())) {
            return recoverSource(state)
        }
        if (trackOnly && state != null && !state.isSpoken && state.index < state.queue.tracks.lastIndex && state.sleep != SleepTimer.EndOfTrack && skipped < MostSkipped) {
            skipped++
            retry(state, state.index + 1, playWhenReady = state.playing)
            return
        }
        skipped = 0
        mutableState.update { it?.copy(playing = false, loading = false, failed = true) }
    }

    override fun onClosed() {
        cancelRecovery()
        saving?.cancel()
        sleeping?.cancel()
        mutableState.value = null
    }

    private fun fallAsleep() {
        // At once, because the next song can fail before the player says that it is paused.
        mutableState.update { it?.copy(playing = false, sleep = null) }
        AudioEngine.setPlaying(false)
    }

    private fun keepPlace() {
        val state = mutableState.value ?: return
        val book = state.queue.source?.takeIf { state.isSpoken } ?: return
        // While it loads or after a failure the player may not know its place, and 0 would lose the saved one.
        val position = positionMs
        val episode = state.track.takeIf { state.queue.kind == AudioKind.Podcast }
        if (position <= 0 && MediaRepository.library.value.progressOf(book.id)?.placeIn(state.queue.tracks) == state.index) return
        MediaRepository.saveProgress(book, state.index, position, state.queue.tracks.size, episode)
    }

    private const val SaveEveryMs = 10_000L
    private const val MostSkipped = 5
    private const val RestartAfterMs = 4_000L
}
