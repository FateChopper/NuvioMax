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

/** Looks for music with [words] in the user's cloud and files, their addons, and every free source, all at the same time. */
@Composable
internal fun rememberMusicSearch(words: String, library: MediaLibrary, shelf: CloudShelf, phone: Load<AudioTrack>?, addons: List<AddonFind>, losslessOnly: Boolean): WideFinds {
    val cloud by CloudLibraryRepository.uiState.collectAsStateWithLifecycle()
    // Each on its own, so that a slow one does not hold up the others.
    val audius = rememberLoad("songs" to words, settle = true) { MediaCatalog.songs(words, null) }
    val openAudio = rememberLoad("open-audio" to words, settle = true) { MediaCatalog.openAudioSongs(words) }
    val openverse = rememberLoad("openverse" to words, settle = true) { MediaCatalog.openverseSongs(words) }
    val archive = rememberLoad("archive-albums" to (words to losslessOnly), settle = true) { MediaCatalog.archiveAlbums(words, losslessOnly) }
    val catalog = rememberLoad("catalog" to words, settle = true) { MediaCatalog.catalog(words) }
    val web = listOf(openAudio, openverse, audius, archive) + addons.map { it.answer }
    val lossless = library.lossless || losslessOnly
    val owner = MusicSources.session
    return rememberMerged(words, listOf(owner, cloud, lossless, losslessOnly, shelf, phone, web, catalog)) {
        val fromAddons = addons.mapNotNull { (it.answer as? Load.Ready)?.items?.firstOrNull() }
        val own = (shelf as? CloudShelf.Ready)?.collections.orEmpty().filter { it.matches(words) }
        val mine = cloud.songs().filter { it.matches(words) }
        val found = (catalog as? Load.Ready)?.items?.firstOrNull() ?: CatalogFinds(emptyList(), emptyList(), emptyList())
        val named = found.songs.map { it to Wanted(it) }
        val sources = listOf(mine, phone.ready()) + fromAddons.map { it.songs } +
            listOf(openAudio.ready(), openverse.ready(), audius.ready())
        val alternatives = mutableMapOf<String, List<MusicSource>>()
        val songs = mergedSongs(words, sources, lossless) { best, copies ->
            val choices = copies.filter { !losslessOnly || it.lossless }.map { MusicSource(it, MusicSources.label(it, library)) }
            alternatives[best.url] = rankedSources(best, choices, lossless)
        }.filter { !losslessOnly || it.lossless }
            // Files have no picture of their own, but the catalogue often knows them.
            .map { song -> if (song.artworkUrl != null) song else song.copy(artworkUrl = named.firstOrNull { (_, wanted) -> wanted.matches(song) }?.first?.artworkUrl) }
        MusicSources.rememberGroups(alternatives, owner)
        val albums = mergedAlbums(listOf(own) + fromAddons.map { it.collections } + listOf(archive.ready()), lossless).filter { !losslessOnly || it.lossless }
        val byTitle = songs.groupBy { words(it.title) }
        val others = if (losslessOnly) CatalogFinds(emptyList(), found.artists, emptyList()) else CatalogFinds(
            songs = named.filter { (song, wanted) -> byTitle[wanted.title].orEmpty().none(Recording(song)::matches) }.map { it.first },
            artists = found.artists,
            albums = found.albums.filter { album -> mergedAlbums(listOf(albums, listOf(album)), wantLossless = false).size > albums.size },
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
    return rememberMerged(words, listOf(shelf, phone, web, catalog)) {
        val fromAddons = addons.mapNotNull { (it.answer as? Load.Ready)?.items?.firstOrNull() }
        val own = (shelf as? CloudShelf.Ready)?.collections.orEmpty().filter { it.matches(words) }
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
private fun rememberMerged(words: String, given: List<Any?>, merge: () -> WideFinds): WideFinds {
    var finds by remember(words) { mutableStateOf(WideFinds()) }
    LaunchedEffect(words, given) { finds = withContext(Dispatchers.Default) { merge() } }
    return finds
}

private fun <T> Load<T>?.ready(): List<T> = (this as? Load.Ready)?.items.orEmpty()

internal fun AudioTrack.matches(words: String, album: String = "") = "$title $artist $album".hasAll(words)

internal fun AudioCollection.matches(words: String) = "$title $creator".hasAll(words)

private fun String.hasAll(words: String) = words.split(' ').all { contains(it, ignoreCase = true) }
