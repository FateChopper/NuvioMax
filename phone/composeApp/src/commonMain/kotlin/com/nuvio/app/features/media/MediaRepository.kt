package com.nuvio.app.features.media

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** Profile changes, queue updates and completion callbacks must agree on which library they are saving. */
internal val mediaLock = SynchronizedObject()

/** What the active profile keeps in the Media tab: on this device only, and gone at sign-out. */
internal object MediaRepository {
    private const val BaseKey = "fold_media"
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableLibrary = MutableStateFlow(MediaLibrary())
    private var profileId: Int? = null

    val library: StateFlow<MediaLibrary> = mutableLibrary.asStateFlow()

    fun activate(profileId: Int) = synchronized(mediaLock) {
        if (this.profileId == profileId) return@synchronized
        // What the last profile listened to must not go on, nor be saved, under this one.
        resetSession()
        if (this.profileId != null) AudioPlayer.stop()
        this.profileId = profileId
        mutableLibrary.value = FoldProfileStorage.load(ProfileScopedKey.of(BaseKey, profileId))
            ?.let { runCatching { json.decodeFromString(MediaLibrary.serializer(), it) }.getOrNull() }
            ?.withoutYouTubeSongs()
            ?: MediaLibrary()
        SharedMusicAddresses.add(mutableLibrary.value.addons)
        AudioDownloads.start()
    }

    fun show(section: MediaSection) = change { it.copy(section = section) }

    fun toggle(song: AudioTrack) = change { it.toggled(song) }

    fun toggle(collection: AudioCollection) = change { it.toggled(collection) }

    fun toggle(page: SavedPage) = change { it.toggled(page) }

    fun blockAds(block: Boolean) = change { it.copy(blockAds = block) }

    fun createPlaylist(name: String, song: AudioTrack) =
        change { it.copy(playlists = listOf(Playlist(WatchProgressClock.nowEpochMs().toString(), name.trim(), listOf(song))) + it.playlists) }

    fun addToPlaylist(playlistId: String, song: AudioTrack) = change { it.added(song, playlistId) }

    fun removeFromPlaylist(playlistId: String, songId: String) = change { it.removed(songId, playlistId) }

    fun deletePlaylist(playlistId: String) = change { library -> library.copy(playlists = library.playlists.filter { it.id != playlistId }) }

    fun freeToCloud(on: Boolean) = change { it.copy(freeToCloud = on) }

    fun cacheDiscover(on: Boolean) = synchronized(mediaLock) {
        change { it.copy(cacheDiscover = on) }
        if (!on) DiscoveryPlayback.clear()
    }

    fun sentToCloud(collection: AudioCollection) = change { it.withCloudCopy(collection) }

    fun install(addon: MusicAddon) = change {
        SharedMusicAddresses.add(listOf(addon))
        it.installed(addon)
    }

    fun removeAddon(addonId: String) = change { library ->
        library.addons.firstOrNull { it.id == addonId }?.let(SharedMusicAddresses::remove)
        library.copy(addons = library.addons.filter { it.id != addonId })
    }

    fun setAddon(addonId: String, key: String, value: String) = change { it.withSetting(addonId, key, value) }

    fun setBookSpeed(speed: Float) = change { it.copy(bookSpeed = speed) }

    fun saveProgress(book: AudioCollection, chapter: Int, positionMs: Long, chapters: Int, track: AudioTrack? = null) =
        change { it.withProgress(BookProgress(book, chapter, positionMs, chapters, WatchProgressClock.nowEpochMs(), track)) }

    fun finish(bookId: String) = change { it.withoutProgress(bookId) }

    fun played(song: AudioTrack) = change { it.played(song) }

    fun lossless(on: Boolean) = change { it.copy(lossless = on) }

    fun losslessOnly(on: Boolean) = change { it.copy(losslessOnly = on) }

    fun addDownloads(tracks: List<AudioTrack>, source: AudioCollection?) = change { it.withDownloads(tracks, source) }

    fun downloaded(trackId: String) = change { it.downloaded(trackId) }

    fun removeDownloads(trackIds: Set<String>) = change { library -> library.copy(downloads = library.downloads.filter { it.track.id !in trackIds }) }

    /** The profile that is open; its files are kept apart from those of the others. */
    val profile: Int? get() = synchronized(mediaLock) { profileId }

    fun forgetProfile(profileIndex: Int) = synchronized(mediaLock) {
        if (profileIndex == profileId) clearLocalState()
        AudioDownloads.forgetProfile(profileIndex)
        FoldProfileStorage.save(ProfileScopedKey.of(BaseKey, profileIndex), null)
    }

    /** Runs on any thread, as part of a wipe that has to go on. */
    fun clearLocalState() = synchronized(mediaLock) {
        profileId = null
        resetSession()
        AudioPlayer.close()
        mutableLibrary.value = MediaLibrary()
    }

    private fun resetSession() {
        DiscoveryPlayback.clear()
        AudioDownloads.stop()
        SongStart.reset()
        MediaCatalog.forget()
        CloudAudio.reset()
    }

    private fun change(change: (MediaLibrary) -> MediaLibrary) = synchronized(mediaLock) {
        val profileId = profileId ?: return@synchronized
        val previous = mutableLibrary.value
        val changed = change(previous)
        if (changed == previous) return@synchronized
        if (changed.addons != previous.addons) MediaCatalog.forget()
        else if (changed.lossless != previous.lossless || changed.losslessOnly != previous.losslessOnly) MusicSources.clear()
        FoldProfileStorage.save(ProfileScopedKey.of(BaseKey, profileId), json.encodeToString(MediaLibrary.serializer(), changed))
        mutableLibrary.value = changed
    }
}
