package com.nuvio.app.features.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Decides which player a tapped song goes to. */
internal object SongStart {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutableLooking = MutableStateFlow<String?>(null)
    private var asking: Job? = null

    /** The id of the song that was tapped and is being looked for. */
    val looking: StateFlow<String?> = mutableLooking.asStateFlow()

    fun play(queue: AudioQueue, index: Int, shuffle: Boolean?, onVideo: (url: String) -> Unit) {
        val song = queue.tracks.getOrNull(index) ?: return
        asking?.cancel()
        mutableLooking.value = null
        if (!song.isCatalogSong || !SongFinder.mustAsk(song)) return start(queue, song, song.isSound, song::isSoundLike, shuffle, onVideo)
        mutableLooking.value = song.id
        asking = scope.launch {
            val found = try {
                SongFinder.sound(song)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            mutableLooking.value = null
            // Whether an addon has the others is only asked when it is their turn. One it does not have is passed over.
            val fromAddon = found != null && SongFinder.inCloud(song) == null
            start(queue, song, found != null, { if (fromAddon) it.isCatalogSong || it.isSound else it.isSound == (found != null) }, shuffle, onVideo)
        }
    }

    /** YouTube's songs have a screen of their own, so each kind of player gets the songs of [queue] that are its own. */
    private fun start(queue: AudioQueue, song: AudioTrack, sound: Boolean, same: (AudioTrack) -> Boolean, shuffle: Boolean?, onVideo: (url: String) -> Unit) {
        val songs = queue.tracks.filter { it.id == song.id || same(it) }
        if (sound) return AudioPlayer.play(queue.copy(tracks = songs), songs.indexOfFirst { it.id == song.id }, shuffle = shuffle)
        AudioPlayer.stop()
        YouTubeQueue.songs = if (shuffle == true) listOf(song) + (songs - song).shuffled() else songs
        onVideo(song.videoAddress)
    }
}

/** Whether it can be played as sound alone. Any other song is a video. */
internal val AudioTrack.isSound: Boolean get() = youTubeId == null && (!isCatalogSong || SongFinder.inCloud(this) != null)

private fun AudioTrack.isSoundLike(other: AudioTrack) = isSound == other.isSound

/** Plays on from [index]. With [shuffle] null, the player shuffles if it did so before. */
internal fun playSongs(queue: AudioQueue, index: Int, onVideo: (url: String) -> Unit, shuffle: Boolean? = null) = SongStart.play(queue, index, shuffle, onVideo)
