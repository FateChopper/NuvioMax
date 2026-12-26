package com.nuvio.app.features.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** Decides which player a tapped song goes to. */
internal object SongStart {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutableLooking = MutableStateFlow<String?>(null)
    private var asking: Job? = null
    private var sorting: Job? = null

    /** The id of the song that was tapped and is being looked for. */
    val looking: StateFlow<String?> = mutableLooking.asStateFlow()

    fun play(queue: AudioQueue, index: Int, shuffle: Boolean?, onVideo: (url: String) -> Unit) {
        val song = queue.tracks.getOrNull(index) ?: return
        asking?.cancel()
        sorting?.cancel()
        mutableLooking.value = null
        if (!song.isCatalogSong || song.isSound) return start(queue, song, song.isSound, song::isSoundLike, shuffle, onVideo)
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
            // It may be the only one that is there, so the others are looked for while it plays.
            val fromWeb = found != null && !song.isSound
            start(queue, song, found != null, { if (fromWeb) it.isCatalogSong || it.isSound else it.isSound == (found != null) }, shuffle, onVideo)
            if (fromWeb) sorting = scope.launch { leaveVideosOut() }
        }
    }

    /**
     * Takes the songs that only YouTube has out of the queue before their turn comes. Only the next few are looked for, as the
     * queue plays on. Without a connection they stay, and are looked for again with the next song.
     */
    private suspend fun leaveVideosOut() {
        val source = AudioPlayer.state.value?.queue?.source
        val known = mutableSetOf<String>()
        AudioPlayer.state.takeWhile { it != null && it.queue.source == source }.map { it!!.comingUp() }.distinctUntilChanged().collect { songs ->
            for (song in songs) {
                if (!song.isCatalogSong || song.isSound || song.id in known) continue
                val found = try {
                    SongFinder.soundForSure(song)
                } catch (_: NotAsked) {
                    return@collect
                }
                known += song.id
                val state = AudioPlayer.state.value ?: return@collect
                if (state.queue.source != source || state.queue.tracks.none { it.id == song.id }) return@collect
                if (found == null) AudioPlayer.leaveToVideo(song)
            }
        }
    }

    private fun AudioState.comingUp() = (queue.tracks.drop(index + 1) + queue.tracks.take(index)).take(LookedAhead)

    private const val LookedAhead = 5

    /** YouTube's songs have a screen of their own, so each kind of player gets the songs of [queue] that are its own. */
    fun playVideos(songs: List<AudioTrack>, onVideo: (url: String) -> Unit) = start(AudioQueue(songs), songs.first(), sound = false, { true }, shuffle = null, onVideo)

    private fun start(queue: AudioQueue, song: AudioTrack, sound: Boolean, same: (AudioTrack) -> Boolean, shuffle: Boolean?, onVideo: (url: String) -> Unit) {
        val songs = queue.tracks.filter { it.id == song.id || same(it) }
        if (sound) return AudioPlayer.play(queue.copy(tracks = songs), songs.indexOfFirst { it.id == song.id }, shuffle = shuffle)
        AudioPlayer.stop()
        YouTubeQueue.songs = if (shuffle == true) listOf(song) + (songs - song).shuffled() else songs
        onVideo(song.videoAddress)
    }
}

/** Whether it can be played as sound alone. Any other song is a video. */
internal val AudioTrack.isSound: Boolean get() = youTubeId == null && (!isCatalogSong || SongFinder.inCloud(this) != null || AudioDownloads.file(url) != null)

private fun AudioTrack.isSoundLike(other: AudioTrack) = isSound == other.isSound

/** Plays on from [index]. With [shuffle] null, the player shuffles if it did so before. */
internal fun playSongs(queue: AudioQueue, index: Int, onVideo: (url: String) -> Unit, shuffle: Boolean? = null) = SongStart.play(queue, index, shuffle, onVideo)
