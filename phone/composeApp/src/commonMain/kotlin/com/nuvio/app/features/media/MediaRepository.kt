package com.nuvio.app.features.media

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** What the active profile keeps in the Media tab: on this device only, and gone at sign-out. */
internal object MediaRepository {
    private const val BaseKey = "fold_media"
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableLibrary = MutableStateFlow(MediaLibrary())
    private var profileId: Int? = null

    val library: StateFlow<MediaLibrary> = mutableLibrary.asStateFlow()

    fun activate(profileId: Int) {
        if (this.profileId == profileId) return
        // What the last profile listened to must not go on, nor be saved, under this one.
        if (this.profileId != null) AudioPlayer.stop()
        this.profileId = profileId
        mutableLibrary.value = FoldProfileStorage.load(ProfileScopedKey.of(BaseKey, profileId))
            ?.let { runCatching { json.decodeFromString(MediaLibrary.serializer(), it) }.getOrNull() }
            ?.withoutYouTubeSongs()
            ?: MediaLibrary()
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

    fun sentToCloud(collection: AudioCollection) = change { it.withCloudCopy(collection) }

    fun install(addon: MusicAddon) = change { it.installed(addon) }

    fun removeAddon(addonId: String) = change { library -> library.copy(addons = library.addons.filter { it.id != addonId }) }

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
    val profile: Int? get() = profileId

    fun forgetProfile(profileIndex: Int) {
        AudioDownloads.forgetProfile(profileIndex)
        if (profileIndex == profileId) clearLocalState()
        FoldProfileStorage.save(ProfileScopedKey.of(BaseKey, profileIndex), null)
    }

    /** Runs on any thread, as part of a wipe that has to go on. */
    fun clearLocalState() {
        profileId = null
        AudioDownloads.stop()
        AudioPlayer.close()
        mutableLibrary.value = MediaLibrary()
    }

    private fun change(change: (MediaLibrary) -> MediaLibrary) {
        val profileId = profileId ?: return
        val changed = change(mutableLibrary.value)
        if (changed == mutableLibrary.value) return
        mutableLibrary.value = changed
        FoldProfileStorage.save(ProfileScopedKey.of(BaseKey, profileId), json.encodeToString(MediaLibrary.serializer(), changed))
    }
}
