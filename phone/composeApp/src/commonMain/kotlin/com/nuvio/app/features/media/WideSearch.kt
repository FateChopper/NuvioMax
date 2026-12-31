package com.nuvio.app.features.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.cloud.CloudLibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What one search of every source found, as far as they have answered. */
internal data class WideFinds(
    /** What plays here, each song once. */
    val songs: List<AudioTrack> = emptyList(),
    /** Albums, concerts and books that play here. */
    val collections: List<AudioCollection> = emptyList(),
    /** What the catalogue knows besides: it plays once the user has it somewhere. */
    val others: CatalogFinds = CatalogFinds(emptyList(), emptyList(), emptyList()),
    val loading: Boolean = true,
    /** Set when nothing was found, but not everyone could be asked. */
    val retry: (() -> Unit)? = null,
) {
    val isEmpty: Boolean get() = songs.isEmpty() && collections.isEmpty()
}

/** A filename can contain both the artist and the title. Index both forms so each local
 * song is normalized once for artwork, and keep the catalog's order when both match.
 */
internal class CatalogSongIndex(private val songs: List<AudioTrack>) {
    private val names = songs.map(::Wanted)
    private val titles = names.indices.groupBy { names[it].title }
    private val credits = names.indices.groupBy { names[it].combined }

    fun withArtwork(track: AudioTrack): AudioTrack {
        if (track.artworkUrl != null || songs.isEmpty()) return track
        val query = Wanted(track)
        fun first(indices: List<Int>?) = indices?.firstOrNull { names[it].matches(query) } ?: Int.MAX_VALUE
        val index = minOf(first(titles[query.title]), first(credits[query.combined]))
        val image = songs.getOrNull(index)?.artworkUrl ?: return track
        return track.copy(artworkUrl = image)
    }

    /** Artwork matches are loose. Only an exact playable recording can replace a catalog result. */
    fun unlisted(playable: List<AudioTrack>): List<AudioTrack> {
        if (songs.isEmpty() || playable.isEmpty()) return songs
        val byTitle = playable.groupBy { words(it.title) }
        return songs.filterIndexed { i, song -> byTitle[names[i].title].orEmpty().none(Recording(song)::matches) }
    }
}

/** Looks for music with [words] in the user's cloud and files, their addons, and every free source, all at the same time. */
@Composable
internal fun rememberMusicSearch(words: String, library: MediaLibrary, shelf: CloudShelf, phone: Load<AudioTrack>?, addons: List<AddonFind>, losslessOnly: Boolean): WideFinds {
    val cloud = CloudLibraryRepository.uiState.collectAsStateWithLifecycle().value
    // Each on its own, so that a slow one does not hold up the others.
    val audius = rememberLoad("songs" to words, settle = true) { MediaCatalog.songs(words, null) }
    val openAudio = rememberLoad("open-audio" to words, settle = true) { MediaCatalog.openAudioSongs(words) }
    val openverse = rememberLoad("openverse" to words, settle = true) { MediaCatalog.openverseSongs(words) }
    val discovery = if (words.length >= 3) rememberLoad("discovery" to (words to losslessOnly), settle = true) {
        MediaCatalog.discovery.songs(words, losslessOnly)
    } else Load.Ready(emptyList<AudioTrack>())
    val archive = rememberLoad("archive-albums" to (words to losslessOnly), settle = true) { MediaCatalog.archiveAlbums(words, losslessOnly) }
    val catalog = rememberLoad("catalog" to words, settle = true) { MediaCatalog.catalog(words) }
    val found = catalog.ready().firstOrNull() ?: CatalogFinds(emptyList(), emptyList(), emptyList())
    // Load the index on the merge worker, then reuse it as other providers finish.
    val index by remember(found.songs) { lazy { CatalogSongIndex(found.songs) } }
    val web = listOf(discovery, openAudio, openverse, audius, archive) + addons.map { it.answer }
    val lossless = library.lossless || losslessOnly
    val owner = MusicSources.session
    val own by rememberMatchingAlbums(shelf, words)
    return rememberMerged(words, listOf(cloud, lossless, losslessOnly, shelf, phone, web, catalog), owner) {
        val fromAddons = addons.mapNotNull { (it.answer as? Load.Ready)?.items?.firstOrNull() }
        val mine = CloudAudio.musicIn(cloud).search(words)
        val sources = listOf(mine, phone.ready()) + fromAddons.map { it.songs } +
            listOf(discovery.ready(), openAudio.ready(), openverse.ready(), audius.ready())
        val alternatives = mutableMapOf<String, List<MusicSource>>()
        val songs = mergedSongs(words, sources, lossless) { best, copies ->
            val choices = copies.filter { !losslessOnly || it.lossless }.map { MusicSource(it, MusicSources.label(it, library)) }
            alternatives[best.url] = rankedSources(best, choices, lossless)
        }.filter { !losslessOnly || it.lossless }.map(index::withArtwork)
        MusicSources.rememberGroups(alternatives, owner)
        val albums = mergedAlbums(listOf(own) + fromAddons.map { it.collections } + listOf(archive.ready()), lossless).filter { !losslessOnly || it.lossless }
        val others = if (losslessOnly) CatalogFinds(emptyList(), found.artists, emptyList()) else CatalogFinds(
            songs = index.unlisted(songs),
            artists = found.artists,
            albums = unlistedAlbums(albums, found.albums),
        )
        finds(songs, albums, others, web, catalog, isLoading = shelf == CloudShelf.Loading)
    }
}

/** As [rememberMusicSearch], for audiobooks. */
@Composable
internal fun rememberBookSearch(words: String, shelf: CloudShelf, phone: Load<AudioCollection>?, addons: List<AddonFind>): WideFinds {
    val free = rememberLoad("books" to words, settle = true) { MediaCatalog.books(words, null) }
    val polish = rememberLoad("polish-books" to words, settle = true) { MediaCatalog.polishBooks(words) }
    val catalog = rememberLoad("catalog-books" to words, settle = true) { MediaCatalog.catalogBooks(words) }
    val web = listOf(free, polish) + addons.map { it.answer }
    val own by rememberMatchingAlbums(shelf, words)
    return rememberMerged(words, listOf(shelf, phone, web, catalog)) {
        val fromAddons = addons.mapNotNull { (it.answer as? Load.Ready)?.items?.firstOrNull() }
        val books = mergedBooks(listOf(own, phone.ready()) + fromAddons.map { it.collections } + listOf(free.ready(), polish.ready()))
        val others = catalog.ready().filter { book -> books.none { sameBook(book, it) } }
        finds(mergedSongs(words, fromAddons.map { it.songs }), books, CatalogFinds(emptyList(), emptyList(), others), web, catalog, isLoading = shelf == CloudShelf.Loading)
    }
}

/** [web] are the sources that play what they find; the [catalog] only knows of it. */
private fun finds(songs: List<AudioTrack>, collections: List<AudioCollection>, others: CatalogFinds, web: List<Load<*>>, catalog: Load<*>, isLoading: Boolean): WideFinds {
    val failed = (web + catalog).filterIsInstance<Load.Failed>()
    val isUnsure = songs.isEmpty() && collections.isEmpty() && web.any { it is Load.Failed }
    return WideFinds(songs, collections, others, isLoading || (web + catalog).any { it is Load.Loading }, if (isUnsure) ({ failed.forEach { it.retry() } }) else null)
}

/** Comparing hundreds of names takes a moment, so it is not done while a frame waits. What was found stays until the next is ready. */
@Composable
private fun rememberMerged(words: String, given: List<Any?>, owner: Any? = null, merge: () -> WideFinds): WideFinds {
    var finds by remember(words, owner) { mutableStateOf(WideFinds()) }
    LaunchedEffect(words, owner, given) { finds = withContext(Dispatchers.Default) { merge() } }
    return finds
}

private fun <T> Load<T>?.ready(): List<T> = (this as? Load.Ready)?.items.orEmpty()

/** Search local collections once on the merge worker, even when many sources answer in succession. */
@Composable
private fun rememberMatchingAlbums(shelf: CloudShelf, words: String) = remember(shelf, words) {
    lazy {
        val collections = (shelf as? CloudShelf.Ready)?.collections.orEmpty()
        val terms = words.split(' ').filter(String::isNotEmpty)
        if (terms.isEmpty()) collections else collections.filter { album ->
            val label = "${album.title} ${album.creator}"
            terms.all { label.contains(it, ignoreCase = true) }
        }
    }
}

internal fun AudioTrack.matches(words: String, album: String = "") = words.isEmpty() || "$title $artist $album".hasAll(words)

internal fun AudioCollection.matches(words: String) = words.isEmpty() || "$title $creator".hasAll(words)

private fun String.hasAll(words: String) = if (' ' !in words) contains(words, ignoreCase = true)
    else words.split(' ').all { contains(it, ignoreCase = true) }
