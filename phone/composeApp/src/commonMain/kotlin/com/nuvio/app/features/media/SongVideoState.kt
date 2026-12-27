package com.nuvio.app.features.media

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Goes through [songs] on YouTube's player, and looks for the video of a song that is only known by name. Nothing here waits
 * for the screen to be drawn, as the songs go on while it is off.
 */
internal class SongVideoState(songs: List<AudioTrack>, start: Int, private val scope: CoroutineScope, private val onSong: (AudioTrack) -> Unit) {
    /** The order before it was shuffled; null when it is not. */
    private var ordered by mutableStateOf<List<AudioTrack>?>(null)
    private var videos: List<String> = emptyList()
    private var finding: Job? = null

    var songs by mutableStateOf(songs)
        private set
    var index by mutableIntStateOf(start)
        private set
    var repeat by mutableStateOf(Repeat.Off)

    /** What the player shows; null while it is looked for. */
    var videoId by mutableStateOf<String?>(null)
        private set

    /** None of the song's videos plays here. [lastVideo] is what its owner shows on YouTube itself. */
    var refused by mutableStateOf(false)
        private set
    var lastVideo by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    /** Set by the player: plays a video, or the same one again. */
    var show: (videoId: String) -> Unit = {}

    val song: AudioTrack get() = songs[index]
    val shuffled: Boolean get() = ordered != null
    val hasNext: Boolean get() = index < songs.lastIndex || repeat == Repeat.All

    init {
        open(start)
    }

    fun open(to: Int) {
        if (to !in songs.indices) return
        index = to
        onSong(song)
        finding?.cancel()
        failed = false
        refused = false
        videos = emptyList()
        val own = song.youTubeId
        if (own != null) return play(own)
        videoId = null
        val wanted = song
        finding = scope.launch {
            try {
                videos = SongFinder.videos(wanted)
                playNextVideo()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
    }

    fun next() {
        if (hasNext) open((index + 1) % songs.size)
    }

    fun previous() = open(index - 1)

    fun onEnded() {
        // Word of the song before, while the next is looked for.
        val video = videoId ?: return
        if (repeat == Repeat.One) show(video) else next()
    }

    /** The owner of a video may allow it on YouTube alone. Another one of the same song may do. */
    fun onRefused() {
        if (videoId != null) playNextVideo()
    }

    /** Retry the same song after losing the player, without advancing or restarting in a loop. */
    fun onPlayerLost() {
        finding?.cancel()
        show = {}
        videoId = null
        refused = false
        failed = true
    }

    fun shuffle(on: Boolean) {
        if (on == shuffled) return
        val now = song
        val old = ordered
        if (on) ordered = songs
        songs = if (on) listOf(now) + (songs - now).shuffled() else old.orEmpty()
        if (!on) ordered = null
        index = songs.indexOf(now)
    }

    private fun playNextVideo() {
        val next = videos.firstOrNull()
        videos = videos.drop(1)
        if (next != null) return play(next)
        videoId = null
        refused = true
    }

    private fun play(id: String) {
        lastVideo = id
        videoId = id
        show(id)
    }
}
