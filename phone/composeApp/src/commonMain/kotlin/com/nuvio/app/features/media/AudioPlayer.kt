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

internal data class AudioState(
    val queue: AudioQueue,
    val index: Int,
    val playing: Boolean = true,
    val loading: Boolean = true,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val failed: Boolean = false,
    val sleep: SleepTimer? = null,
) {
    val track: AudioTrack get() = queue.tracks[index]
    val hasNext: Boolean get() = index < queue.tracks.lastIndex
    val isBook: Boolean get() = queue.kind == AudioKind.Book
}

/** Plays songs and books, keeps the place in a book, and runs the sleep timer. To be used on the main thread. */
internal object AudioPlayer : AudioEngineListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutableState = MutableStateFlow<AudioState?>(null)
    private var saving: Job? = null
    private var sleeping: Job? = null

    /** Songs in a row that could not be played. */
    private var skipped = 0

    /** Null while nothing is open. */
    val state: StateFlow<AudioState?> = mutableState.asStateFlow()

    val positionMs: Long get() = AudioEngine.positionMs

    fun play(queue: AudioQueue, index: Int = 0, positionMs: Long = 0) {
        if (index !in queue.tracks.indices) return
        keepPlace()
        val speed = if (queue.kind == AudioKind.Book) MediaRepository.library.value.bookSpeed else 1f
        val open = mutableState.value
        // A timer set for the night outlives a change of song.
        mutableState.value = AudioState(queue, index, durationMs = queue.tracks[index].durationMs, speed = speed, sleep = open?.sleep)
        AudioEngine.play(queue, index, positionMs, speed, this)
        saving?.cancel()
        saving = scope.launch {
            while (isActive) {
                delay(SaveEveryMs)
                if (mutableState.value?.playing == true) keepPlace()
            }
        }
    }

    /** Goes on with [tracks] of [book] where it was left. */
    fun resume(book: AudioCollection, tracks: List<AudioTrack>) {
        val place = MediaRepository.library.value.progressOf(book.id)
        val chapter = place?.chapter?.takeIf { it in tracks.indices }
        play(AudioQueue(tracks, book), chapter ?: 0, if (chapter == null) 0 else place.positionMs)
    }

    fun toggle() {
        val state = mutableState.value ?: return
        if (state.failed) return play(state.queue, state.index, positionMs)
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
        if (state.failed) return play(state.queue, index)
        if (index in state.queue.tracks.indices) AudioEngine.seekTo(index, 0)
        AudioEngine.setPlaying(true)
    }

    fun next() {
        val state = mutableState.value ?: return
        if (state.hasNext) open(state.index + 1)
    }

    /** Back to the start of the track, or to the one before it when it has only just begun. */
    fun previous() {
        val state = mutableState.value ?: return
        if (state.index == 0 || positionMs > RestartAfterMs) seekTo(0) else open(state.index - 1)
    }

    fun setSpeed(speed: Float) {
        val state = mutableState.value ?: return
        AudioEngine.setSpeed(speed)
        mutableState.value = state.copy(speed = speed)
        if (state.isBook) MediaRepository.setBookSpeed(speed)
    }

    fun setSleep(sleep: SleepTimer?) {
        sleeping?.cancel()
        mutableState.update { it?.copy(sleep = sleep) }
        if (sleep is SleepTimer.After) sleeping = scope.launch {
            delay(sleep.minutes * 60_000L)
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
        if (index !in state.queue.tracks.indices || index == state.index) return
        mutableState.value = state.copy(index = index, durationMs = state.queue.tracks[index].durationMs)
        if (byItself && state.sleep == SleepTimer.EndOfTrack) fallAsleep()
        keepPlace()
    }

    override fun onEnd() {
        val state = mutableState.value ?: return
        // Heard to the end: it leaves the books to go on with.
        if (state.isBook) state.queue.source?.let { MediaRepository.finish(it.id) }
        AudioEngine.stop()
        onClosed()
    }

    override fun onError(trackOnly: Boolean) {
        keepPlace()
        // One song that is gone should not end the music. Many in a row mean that something else is wrong.
        val state = mutableState.value
        if (trackOnly && state != null && !state.isBook && state.hasNext && state.sleep != SleepTimer.EndOfTrack && skipped < MostSkipped) {
            skipped++
            play(state.queue, state.index + 1)
            return
        }
        skipped = 0
        mutableState.update { it?.copy(playing = false, loading = false, failed = true) }
    }

    override fun onClosed() {
        saving?.cancel()
        sleeping?.cancel()
        mutableState.value = null
    }

    private fun fallAsleep() {
        AudioEngine.setPlaying(false)
        mutableState.update { it?.copy(sleep = null) }
    }

    private fun keepPlace() {
        val state = mutableState.value ?: return
        val book = state.queue.source?.takeIf { state.isBook } ?: return
        // While it loads or after a failure the player may not know its place, and 0 would lose the saved one.
        val position = positionMs
        if (position <= 0 && MediaRepository.library.value.progressOf(book.id)?.chapter == state.index) return
        MediaRepository.saveProgress(book, state.index, position, state.queue.tracks.size)
    }

    private const val SaveEveryMs = 10_000L
    private const val MostSkipped = 5
    private const val RestartAfterMs = 4_000L
}
