package com.nuvio.app.features.media

import kotlinx.serialization.Serializable

/** The parts of the Media tab, in the order of its switch. */
@Serializable
internal enum class MediaSection { Music, Podcasts, Audiobooks, YouTube, Streams }

@Serializable
internal enum class AudioKind {
    Music,
    Book,
    Podcast,
    ;

    /** What is spoken is gone on with where it was left, at the speed the user likes. */
    val isSpoken: Boolean get() = this != Music
}

/** One song or chapter. [url] is a web address, or a content address for a file on the phone. */
@Serializable
internal data class AudioTrack(
    val id: String,
    val title: String,
    val artist: String = "",
    val url: String,
    val artworkUrl: String? = null,
    /** 0 when unknown. */
    val durationMs: Long = 0,
    /** Whether it is the sound as it was recorded, with nothing left out to save room. */
    val lossless: Boolean = false,
    /** Whether its maker lets anyone keep a copy. */
    val mayKeep: Boolean = false,
    val audioFormat: String = "",
    val bitDepth: Int = 0,
    val sampleRateHz: Int = 0,
    val bitrateKbps: Int = 0,
    val isrc: String = "",
)

/** A concert, album or book. Its tracks are fetched when it is opened. */
@Serializable
internal data class AudioCollection(
    val id: String,
    val kind: AudioKind,
    val title: String,
    val creator: String = "",
    val artworkUrl: String? = null,
    /** 0 when unknown. */
    val durationMs: Long = 0,
    val lossless: Boolean = false,
)

/** Songs in the order the user put them in, from any of the catalogues. */
@Serializable
internal data class Playlist(val id: String, val name: String, val tracks: List<AudioTrack>) {
    val collection: AudioCollection
        get() = AudioCollection(IdPrefix + id, AudioKind.Music, name, artworkUrl = tracks.firstNotNullOfOrNull { it.artworkUrl }, durationMs = tracks.sumOf { it.durationMs })

    companion object {
        const val IdPrefix = "playlist:"
    }
}

/** What plays: [tracks] of [source], or loose songs when it is null. */
internal data class AudioQueue(val tracks: List<AudioTrack>, val source: AudioCollection? = null) {
    val kind: AudioKind get() = source?.kind ?: AudioKind.Music
}

/** How far a book or podcast was listened to. */
@Serializable
internal data class BookProgress(
    val book: AudioCollection,
    val chapter: Int,
    val positionMs: Long,
    val chapters: Int,
    val updatedAtMs: Long,
    /** The episode of a podcast, whose place in the list changes with every new one. */
    val track: AudioTrack? = null,
) {
    /** Where to go on in [tracks]; null when it is gone from there. */
    fun placeIn(tracks: List<AudioTrack>): Int? =
        if (track == null) chapter.takeIf { it in tracks.indices } else tracks.indexOfFirst { it.id == track.id }.takeIf { it >= 0 }
}

/** What is kept on the phone, or [done] is false and it is still to come. [source] is the book or podcast it is from. */
@Serializable
internal data class AudioDownload(val track: AudioTrack, val source: AudioCollection? = null, val done: Boolean = false)

/** A page of a [VideoSite] the user keeps: a video or a channel. */
@Serializable
internal data class SavedPage(val url: String, val title: String)

/** All that a profile keeps in the Media tab, newest first. */
@Serializable
internal data class MediaLibrary(
    val section: MediaSection = MediaSection.Music,
    val songs: List<AudioTrack> = emptyList(),
    val collections: List<AudioCollection> = emptyList(),
    val books: List<BookProgress> = emptyList(),
    val bookSpeed: Float = 1f,
    val pages: List<SavedPage> = emptyList(),
    val blockAds: Boolean = true,
    val playlists: List<Playlist> = emptyList(),
    val addons: List<MusicAddon> = emptyList(),
    /** Free books and concerts the user plays are fetched by their cloud account too. */
    val freeToCloud: Boolean = true,
    /** Only an eligible recording the listener actually plays can start a TorBox transfer. */
    val cacheDiscover: Boolean = true,
    /** Those that were sent there, as the cloud itself only knows their file names. */
    val cloudCopies: List<AudioCollection> = emptyList(),
    /** Songs lately played, the last one first. */
    val recent: List<AudioTrack> = emptyList(),
    val downloads: List<AudioDownload> = emptyList(),
    /** Whether the lossless copy is chosen where there is one. */
    val lossless: Boolean = true,
    /** Whether the lists of music show nothing else. */
    val losslessOnly: Boolean = false,
) {
    fun played(song: AudioTrack): MediaLibrary = copy(recent = (listOf(song) + recent.filter { it.id != song.id }).take(MaxRecent))

    // Bulk album actions and visible rows share one index per library snapshot. Preserve the first
    // entry for an id if a legacy library happens to contain duplicates.
    private val downloadsById by lazy { downloads.asReversed().associateBy { it.track.id } }

    fun download(trackId: String): AudioDownload? = downloadsById[trackId]

    private val savedUrls by lazy { downloads.asSequence().filter { it.done }.mapTo(hashSetOf()) { it.track.url } }
    fun hasLocalCopy(url: String): Boolean = url in savedUrls

    fun withDownloads(tracks: List<AudioTrack>, source: AudioCollection?): MediaLibrary =
        copy(downloads = downloads + tracks.filter { download(it.id) == null }.distinctBy { it.id }.map { AudioDownload(it, source) })

    fun downloaded(trackId: String): MediaLibrary = copy(downloads = downloads.map { if (it.track.id == trackId) it.copy(done = true) else it })

    val archiveItems: List<AudioCollection> get() = (cloudCopies + collections + books.map { it.book }).filter { it.isFromArchive }.distinctBy { it.id }

    fun withCloudCopy(collection: AudioCollection): MediaLibrary =
        copy(cloudCopies = (listOf(collection) + cloudCopies.filter { it.id != collection.id }).take(MaxCloudCopies))

    /** The same addon again takes the place of the old one, and keeps its settings while it is at the same address. */
    fun installed(addon: MusicAddon): MediaLibrary {
        val old = addons.firstOrNull { it.id == addon.id } ?: return copy(addons = addons + addon)
        val kept = if (old.base != addon.base) addon else addon.copy(
            settings = addon.settings.map { new -> old.settings.firstOrNull { it.key == new.key && it.type == new.type }?.let { new.copy(value = it.value) } ?: new },
        )
        return copy(addons = addons.map { if (it.id == addon.id) kept else it })
    }

    fun withSetting(addonId: String, key: String, value: String): MediaLibrary = copy(
        addons = addons.map { addon ->
            if (addon.id != addonId) addon else addon.copy(settings = addon.settings.map { if (it.key == key) it.copy(value = value) else it })
        },
    )

    // Asked for every row of a list.
    private val songIds by lazy { songs.mapTo(HashSet()) { it.id } }
    private val collectionIds by lazy { collections.mapTo(HashSet()) { it.id } }

    fun hasSong(id: String): Boolean = id in songIds

    fun hasCollection(id: String): Boolean = id in collectionIds

    fun progressOf(bookId: String): BookProgress? = books.firstOrNull { it.book.id == bookId }

    fun withProgress(progress: BookProgress): MediaLibrary =
        copy(books = (listOf(progress) + books.filter { it.book.id != progress.book.id }).take(MaxBooks))

    fun withoutProgress(bookId: String): MediaLibrary = copy(books = books.filter { it.book.id != bookId })

    fun playlist(collectionId: String): Playlist? = playlists.firstOrNull { Playlist.IdPrefix + it.id == collectionId }

    /** A song is in a playlist once. */
    fun added(song: AudioTrack, playlistId: String): MediaLibrary =
        withPlaylist(playlistId) { list -> if (list.tracks.any { it.id == song.id }) list else list.copy(tracks = list.tracks + song) }

    fun removed(songId: String, playlistId: String): MediaLibrary =
        withPlaylist(playlistId) { list -> list.copy(tracks = list.tracks.filter { it.id != songId }) }

    private fun withPlaylist(id: String, change: (Playlist) -> Playlist) = copy(playlists = playlists.map { if (it.id == id) change(it) else it })

    fun toggled(song: AudioTrack): MediaLibrary =
        copy(songs = if (hasSong(song.id)) songs.filter { it.id != song.id } else listOf(song) + songs)

    fun toggled(collection: AudioCollection): MediaLibrary = copy(
        collections = if (hasCollection(collection.id)) collections.filter { it.id != collection.id } else listOf(collection) + collections,
    )

    fun toggled(page: SavedPage): MediaLibrary =
        copy(pages = if (pages.any { it.url == page.url }) pages.filter { it.url != page.url } else listOf(page) + pages)
}

/**
 * Songs that only YouTube has were once kept among the music. They are videos, so they are among the videos now, and nothing of
 * them is left in what the audio player plays.
 */
internal fun MediaLibrary.withoutYouTubeSongs(): MediaLibrary {
    fun AudioTrack.isVideo() = id.startsWith(OldYouTubePrefix)
    val videos = (songs + playlists.flatMap { it.tracks }).filter { it.isVideo() }.map { SavedPage(YouTube.watch(it.id.removePrefix(OldYouTubePrefix)), it.title) }
    val plain = pages.map { it.copy(url = YouTube.plain(it.url)) }
    return copy(
        songs = songs.filterNot { it.isVideo() },
        playlists = playlists.map { list -> list.copy(tracks = list.tracks.filterNot { it.isVideo() }) },
        recent = recent.filterNot { it.isVideo() },
        pages = (plain + videos).distinctBy { it.url },
    )
}

private const val OldYouTubePrefix = "youtube:"
private const val MaxBooks = 50
private const val MaxCloudCopies = 300
private const val MaxRecent = 50

/** 3:05, or 1:02:03 from an hour on. */
internal fun mediaTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val hours = seconds / 3600
    fun two(value: Long) = value.toString().padStart(2, '0')
    return if (hours > 0) "$hours:${two(seconds / 60 % 60)}:${two(seconds % 60)}" else "${seconds / 60}:${two(seconds % 60)}"
}

/** Reads "3906.74", "65:06" and "1:12:14" as ms; 0 for anything else. */
internal fun mediaDurationMs(text: String?): Long {
    val parts = text?.trim()?.split(':')?.map { it.toDoubleOrNull() ?: return 0 } ?: return 0
    if (parts.size > 3) return 0
    return (parts.fold(0.0) { total, part -> total * 60 + part } * 1000).toLong().coerceAtLeast(0)
}
