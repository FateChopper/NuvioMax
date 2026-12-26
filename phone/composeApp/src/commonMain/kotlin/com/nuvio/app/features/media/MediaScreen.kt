package com.nuvio.app.features.media

import com.nuvio.app.core.ui.nuvio
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import com.nuvio.app.foldable.UnfoldedMinWidth
import nuvio.composeapp.generated.resources.media_free
import nuvio.composeapp.generated.resources.media_my_books
import nuvio.composeapp.generated.resources.media_my_music
import nuvio.composeapp.generated.resources.media_genres_all
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.Icon
import com.nuvio.app.core.ui.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.livetv.TwoColumns
import com.nuvio.app.foldable.FoldGridRow
import com.nuvio.app.foldable.FoldGridState
import com.nuvio.app.foldable.foldGridColumns
import com.nuvio.app.foldable.rememberFoldGridState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_search_clear
import nuvio.composeapp.generated.resources.media_addons
import nuvio.composeapp.generated.resources.media_albums
import nuvio.composeapp.generated.resources.media_artists
import nuvio.composeapp.generated.resources.media_audiobooks
import nuvio.composeapp.generated.resources.media_bestsellers
import nuvio.composeapp.generated.resources.media_bestsellers_about
import nuvio.composeapp.generated.resources.media_books_source
import nuvio.composeapp.generated.resources.media_catalog_about
import nuvio.composeapp.generated.resources.media_catalog_books
import nuvio.composeapp.generated.resources.media_cloud
import nuvio.composeapp.generated.resources.media_cloud_connect
import nuvio.composeapp.generated.resources.media_cloud_question
import nuvio.composeapp.generated.resources.media_cloud_refresh
import nuvio.composeapp.generated.resources.media_concerts
import nuvio.composeapp.generated.resources.media_concerts_source
import nuvio.composeapp.generated.resources.media_continue_listening
import nuvio.composeapp.generated.resources.media_download_retry
import nuvio.composeapp.generated.resources.media_downloads
import nuvio.composeapp.generated.resources.media_empty_cloud_books
import nuvio.composeapp.generated.resources.media_empty_cloud_music
import nuvio.composeapp.generated.resources.media_empty_downloads
import nuvio.composeapp.generated.resources.media_empty_phone_books
import nuvio.composeapp.generated.resources.media_empty_phone_music
import nuvio.composeapp.generated.resources.media_empty_playlists
import nuvio.composeapp.generated.resources.media_empty_saved
import nuvio.composeapp.generated.resources.media_empty_search
import nuvio.composeapp.generated.resources.media_find_on_youtube
import nuvio.composeapp.generated.resources.media_free_albums
import nuvio.composeapp.generated.resources.media_free_albums_source
import nuvio.composeapp.generated.resources.media_free_songs
import nuvio.composeapp.generated.resources.media_radio
import nuvio.composeapp.generated.resources.media_radio_source
import nuvio.composeapp.generated.resources.media_search_radio
import nuvio.composeapp.generated.resources.media_genre_ambient
import nuvio.composeapp.generated.resources.media_genre_classical
import nuvio.composeapp.generated.resources.media_genre_electronic
import nuvio.composeapp.generated.resources.media_genre_hiphop
import nuvio.composeapp.generated.resources.media_genre_house
import nuvio.composeapp.generated.resources.media_genre_jazz
import nuvio.composeapp.generated.resources.media_genre_lofi
import nuvio.composeapp.generated.resources.media_genre_pop
import nuvio.composeapp.generated.resources.media_genre_rnb
import nuvio.composeapp.generated.resources.media_genre_rock
import nuvio.composeapp.generated.resources.media_music
import nuvio.composeapp.generated.resources.media_music_source
import nuvio.composeapp.generated.resources.media_on_phone
import nuvio.composeapp.generated.resources.media_playlists
import nuvio.composeapp.generated.resources.media_podcasts
import nuvio.composeapp.generated.resources.media_popular
import nuvio.composeapp.generated.resources.media_recent
import nuvio.composeapp.generated.resources.media_saved
import nuvio.composeapp.generated.resources.media_search_books
import nuvio.composeapp.generated.resources.media_search_concerts
import nuvio.composeapp.generated.resources.media_search_podcasts
import nuvio.composeapp.generated.resources.media_search_songs
import nuvio.composeapp.generated.resources.media_search_youtube
import nuvio.composeapp.generated.resources.media_songs
import nuvio.composeapp.generated.resources.media_streams
import nuvio.composeapp.generated.resources.media_streams_search
import nuvio.composeapp.generated.resources.media_subject_adventure
import nuvio.composeapp.generated.resources.media_subject_children
import nuvio.composeapp.generated.resources.media_subject_history
import nuvio.composeapp.generated.resources.media_subject_horror
import nuvio.composeapp.generated.resources.media_subject_mystery
import nuvio.composeapp.generated.resources.media_subject_philosophy
import nuvio.composeapp.generated.resources.media_subject_poetry
import nuvio.composeapp.generated.resources.media_subject_romance
import nuvio.composeapp.generated.resources.media_subject_scifi
import nuvio.composeapp.generated.resources.media_title
import nuvio.composeapp.generated.resources.media_top_albums
import nuvio.composeapp.generated.resources.media_top_podcasts
import nuvio.composeapp.generated.resources.media_top_songs
import nuvio.composeapp.generated.resources.media_youtube
import nuvio.composeapp.generated.resources.media_youtube_songs_about
import nuvio.composeapp.generated.resources.media_youtube_songs_of
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What the list of a section shows. [term] is the genre or subject as its catalogue calls it, and [chart] the number of its chart. */
private data class MediaFilter(val key: String, val label: StringResource, val term: String? = null, val chart: String? = null) {
    /** Whether a search in it goes out to the web, and so to the addons too. */
    val isWeb: Boolean get() = key == Popular || term != null

    val isCharted: Boolean get() = key == Popular || chart != null
}

private const val Popular = "popular"
private const val Saved = "saved"
private const val Phone = "phone"
private const val Cloud = "cloud"
private const val Playlists = "playlists"
private const val Concerts = "concerts"
private const val Addons = "addons"
private const val OnYouTube = "youtube"
private const val Free = "free"
private const val Radio = "radio"
private const val FreeAlbums = "free-albums"
private const val Downloads = "downloads"
private const val Bestsellers = "bestsellers"

/** How many songs of one source a search over everything shows. */
private const val FirstSongs = 6
private const val FirstCatalogSongs = 10

/** Who has a cloud account starts with the books in it, unless there are none. A search goes over everything. */
private fun startFilter(connected: Boolean, shelf: CloudShelf, words: String): String = when {
    !connected || words.isNotEmpty() || shelf is CloudShelf.Failed -> Popular
    shelf is CloudShelf.Ready && shelf.collections.isEmpty() && shelf.songs.isEmpty() -> Popular
    else -> Cloud
}

/** Null when nothing matches. */
private fun CloudShelf.Ready.matching(words: String): CloudShelf.Ready? =
    CloudShelf.Ready(collections.filter { it.matches(words) }, songs.filter { it.matches(words) }).takeIf { it.collections.isNotEmpty() || it.songs.isNotEmpty() }

/** A choice above the list, with what it holds in a row below it when that is more than one thing. */
private class FilterGroup(val label: StringResource, val filters: List<MediaFilter>)

private val MusicFilters = listOf(
    MediaFilter(Popular, Res.string.media_popular),
    MediaFilter(Cloud, Res.string.media_cloud),
    MediaFilter(Saved, Res.string.media_saved),
    MediaFilter(Playlists, Res.string.media_playlists),
    MediaFilter(Downloads, Res.string.media_downloads),
    MediaFilter(Radio, Res.string.media_radio),
    MediaFilter(OnYouTube, Res.string.media_youtube),
    MediaFilter(Addons, Res.string.media_addons),
    MediaFilter(Free, Res.string.media_free_songs),
    MediaFilter(FreeAlbums, Res.string.media_free_albums),
    MediaFilter(Phone, Res.string.media_on_phone),
    MediaFilter(Concerts, Res.string.media_concerts),
    MediaFilter("pop", Res.string.media_genre_pop, "Pop", "14"),
    MediaFilter("rock", Res.string.media_genre_rock, "Rock", "21"),
    MediaFilter("hiphop", Res.string.media_genre_hiphop, "Hip-Hop/Rap", "18"),
    MediaFilter("electronic", Res.string.media_genre_electronic, "Electronic", "7"),
    MediaFilter("rnb", Res.string.media_genre_rnb, "R&B/Soul", "15"),
    MediaFilter("house", Res.string.media_genre_house, "House", "1048"),
    MediaFilter("lofi", Res.string.media_genre_lofi, "Lo-Fi"),
    MediaFilter("ambient", Res.string.media_genre_ambient, "Ambient"),
    MediaFilter("jazz", Res.string.media_genre_jazz, "Jazz", "11"),
    MediaFilter("classical", Res.string.media_genre_classical, "Classical", "5"),
)

private val Genres = MusicFilters.filter { it.term != null }

private fun List<MediaFilter>.named(vararg keys: String) = keys.map { key -> first { it.key == key } }

private val MusicGroups = listOf(
    FilterGroup(Res.string.media_popular, listOf(MediaFilter(Popular, Res.string.media_genres_all)) + Genres),
    FilterGroup(Res.string.media_my_music, MusicFilters.named(Cloud, Saved, Playlists, Downloads, Phone)),
    FilterGroup(Res.string.media_radio, MusicFilters.named(Radio)),
    FilterGroup(Res.string.media_youtube, MusicFilters.named(OnYouTube)),
    FilterGroup(Res.string.media_free, MusicFilters.named(Free, FreeAlbums, Concerts)),
    FilterGroup(Res.string.media_addons, MusicFilters.named(Addons)),
)

private val BookFilters = listOf(
    MediaFilter(Popular, Res.string.media_popular),
    MediaFilter(Bestsellers, Res.string.media_bestsellers),
    MediaFilter(Addons, Res.string.media_addons),
    MediaFilter(Saved, Res.string.media_saved),
    MediaFilter(Downloads, Res.string.media_downloads),
    MediaFilter(Cloud, Res.string.media_cloud),
    MediaFilter(Phone, Res.string.media_on_phone),
    MediaFilter("mystery", Res.string.media_subject_mystery, "mystery"),
    MediaFilter("scifi", Res.string.media_subject_scifi, "science fiction"),
    MediaFilter("adventure", Res.string.media_subject_adventure, "adventure"),
    MediaFilter("horror", Res.string.media_subject_horror, "horror"),
    MediaFilter("romance", Res.string.media_subject_romance, "romance"),
    MediaFilter("children", Res.string.media_subject_children, "children"),
    MediaFilter("history", Res.string.media_subject_history, "history"),
    MediaFilter("philosophy", Res.string.media_subject_philosophy, "philosophy"),
    MediaFilter("poetry", Res.string.media_subject_poetry, "poetry"),
)

private val BookGroups = listOf(
    FilterGroup(Res.string.media_popular, listOf(MediaFilter(Popular, Res.string.media_genres_all)) + BookFilters.filter { it.term != null }),
    FilterGroup(Res.string.media_bestsellers, BookFilters.named(Bestsellers)),
    FilterGroup(Res.string.media_my_books, BookFilters.named(Cloud, Saved, Downloads, Phone)),
    FilterGroup(Res.string.media_addons, BookFilters.named(Addons)),
)

private val PodcastFilters = listOf(
    MediaFilter(Popular, Res.string.media_popular),
    MediaFilter(Saved, Res.string.media_saved),
    MediaFilter(Downloads, Res.string.media_downloads),
)

/** Music, podcasts, audiobooks, YouTube and live streams behind one tab, with a switch between them. */
@Composable
internal fun MediaScreen(
    onOpen: (AudioCollection) -> Unit,
    onVideoSite: (url: String) -> Unit,
    onConnectCloud: () -> Unit,
    modifier: Modifier = Modifier,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
) {
    val library by MediaRepository.library.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    ScreenActivityEffect(scrollToTopRequests) { active ->
        if (active) scrollToTopRequests.collect { listState.animateScrollToItem(0) }
    }
    BoxWithConstraints(modifier) {
        val layout = MediaLayout(maxWidth, rememberFoldGridState(maxWidth, foldGridColumns(maxWidth, minColumns = 2)), isShort = maxHeight < 480.dp)
        val content = when (library.section) {
            MediaSection.Music -> musicSection(library, layout, onOpen, onVideoSite, onConnectCloud)
            MediaSection.Podcasts -> podcastSection(library, layout, onOpen)
            MediaSection.YouTube -> youTubeSection(library, layout, onVideoSite)
            MediaSection.Streams -> streamsSection(library, layout, onVideoSite)
            MediaSection.Audiobooks -> bookSection(library, layout, onOpen, onConnectCloud)
        }
        val section = @Composable { it: MediaSection ->
            Chip(stringResource(it.label), it == library.section, onClick = { MediaRepository.show(it) })
        }
        NuvioScreen(modifier = Modifier.fillMaxSize(), listState = listState) {
            stickyHeader(key = "header") {
                NuvioScreenHeader(title = stringResource(Res.string.media_title)) {
                    // A phone on its side is short, so the switch goes next to the title where there is room.
                    if (layout.sectionsFit) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MediaSection.entries.forEach { section(it) } }
                }
            }
            if (!layout.sectionsFit) item(key = "sections") { ChipRow { items(MediaSection.entries) { section(it) } } }
            content()
        }
    }
}

private val MediaSection.label: StringResource
    get() = when (this) {
        MediaSection.Music -> Res.string.media_music
        MediaSection.Podcasts -> Res.string.media_podcasts
        MediaSection.YouTube -> Res.string.media_youtube
        MediaSection.Streams -> Res.string.media_streams
        MediaSection.Audiobooks -> Res.string.media_audiobooks
    }

/** Where the rows of a list break: two songs side by side on a wide window, and covers clear of the hinge. */
internal class MediaLayout(val width: Dp, val grid: FoldGridState, val isShort: Boolean = false) {
    val twoColumns: Boolean get() = width >= 600.dp

    /** Whether the switch has room next to the title. */
    val sectionsFit: Boolean get() = width >= UnfoldedMinWidth
}

@Composable
private fun musicSection(
    library: MediaLibrary,
    layout: MediaLayout,
    onOpen: (AudioCollection) -> Unit,
    onVideoSite: (String) -> Unit,
    onConnectCloud: () -> Unit,
): LazyListScope.() -> Unit {
    var adding by remember { mutableStateOf<AudioTrack?>(null) }
    adding?.let { SongSheet(it, onDismiss = { adding = null }, onOpen) }
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val phone = rememberPhoneAudio()
    val words = query.trim()
    val shelf = rememberCloudShelf(AudioKind.Music, library)
    val connected = rememberCloudConnected()
    val filterKey = chosen ?: Popular
    val filter = MusicFilters.first { it.key == filterKey }
    val cloud = shelf.takeIf { filterKey == Cloud }
    // A search of the web looks in the user's own cloud first.
    val own = (shelf as? CloudShelf.Ready)?.takeIf { connected && words.isNotEmpty() && filter.isWeb }?.matching(words)
    val playing = playingId()
    var genre by rememberSaveable { mutableStateOf(Genres.first().key) }
    // On the web a search goes over all songs, whatever the genre.
    val songs: Load<AudioTrack> = when (filterKey) {
        Saved -> Load.Ready(library.songs.filter { it.matches(words) })
        Phone -> rememberPhoneSongs(phone, words)
        Radio -> rememberLoad("radio" to words, settle = words.isNotEmpty()) { MediaCatalog.stations(words) }
        Concerts, FreeAlbums, Cloud, Playlists, Addons, Downloads -> Load.Ready(emptyList())
        OnYouTube -> {
            val genreWords = stringResource(Res.string.media_youtube_songs_of, stringResource(Genres.first { it.key == genre }.label))
            rememberLoad("youtube" to words.ifEmpty { genreWords }, settle = words.isNotEmpty()) {
                val pasted = YouTube.videoId(words)
                if (pasted == null) MediaCatalog.youTube(words.ifEmpty { genreWords }) else listOf(youTubeSong(pasted, words))
            }
        }
        else -> rememberLoad("songs" to (words to filter.takeIf { words.isEmpty() }), settle = words.isNotEmpty()) {
            if (words.isEmpty() && filter.isCharted) MediaCatalog.topSongs(filter.chart) else MediaCatalog.songs(words, filter.term)
        }
    }
    val concerts: Load<AudioCollection> = when (filterKey) {
        Concerts -> rememberLoad("concerts" to words, settle = words.isNotEmpty()) { MediaCatalog.concerts(words) }
        FreeAlbums -> rememberLoad("free-albums" to words, settle = words.isNotEmpty()) { MediaCatalog.freeAlbums(words) }
        else -> Load.Ready(if (filterKey == Saved) library.collections.filter { it.kind == AudioKind.Music && it.matches(words) } else emptyList())
    }
    val catalog = if (words.isNotEmpty() && filter.isWeb) rememberLoad("catalog" to words, settle = true) { MediaCatalog.catalog(words) } else null
    val topAlbums = if (words.isEmpty() && filterKey == Popular) rememberLoad("top-albums") { MediaCatalog.topAlbums() } else null
    val freeAlbums = if (words.isNotEmpty() && filter.isWeb) rememberLoad("free-albums" to words, settle = true) { MediaCatalog.freeAlbums(words) } else null
    val fromYouTube = if (words.isNotEmpty() && filter.isWeb) rememberLoad("youtube" to words, settle = true) { MediaCatalog.youTube(words) } else null
    val addons = library.addons.filter { !it.books }
    val found = if (filterKey == Addons || words.isNotEmpty() && filter.isWeb) rememberAddonFinds(addons, words) else emptyList()
    val addonList = rememberAddonList(addons, AudioKind.Music, onOpen, onCloud = { chosen = Cloud }, onConnectCloud)
    return {
        item(key = "music-search") {
            SearchField(
                query,
                { query = it },
                stringResource(
                    when (filterKey) {
                        Concerts -> Res.string.media_search_concerts
                        Radio -> Res.string.media_search_radio
                        else -> Res.string.media_search_songs
                    },
                ),
            )
        }
        item(key = "music-filters") { GroupedFilters(MusicGroups, filterKey, searching = words.isNotEmpty(), connected, layout.isShort, onSelect = { chosen = it }) }
        val finds = { addonFinds(found, words, songs = { key, list -> songs(list, layout, library, playing, key, onVideoSite) { adding = it } }, covers = { key, list -> covers(list, layout, library, onOpen, key) }) }
        when {
            filterKey == Addons -> {
                finds()
                addonList()
            }
            filterKey == OnYouTube -> {
                if (words.isEmpty()) item(key = "youtube-genres") {
                    ChipRow { items(Genres, key = { it.key }) { Chip(stringResource(it.label), it.key == genre, onClick = { genre = it.key }) } }
                }
                loaded(songs, Res.string.media_empty_search) { list -> songs(list, layout, library, playing, onVideo = onVideoSite) { adding = it } }
                item(key = "youtube-about") { SourceNote(stringResource(Res.string.media_youtube_songs_about)) }
            }
            filterKey == Downloads -> downloads(library, words, AudioKind.Music, layout, playing, onOpen, onVideoSite) { adding = it }
            filterKey == Phone && !phone.allowed -> item(key = "music-allow") { PhoneQuestion(phone.ask) }
            cloud != null -> cloudShelf(cloud, words, library, Res.string.media_empty_cloud_music, onConnectCloud) { albums, loose ->
                covers(albums, layout, library, onOpen)
                songs(loose, layout, library, playing) { adding = it }
            }
            filterKey == Playlists -> {
                val lists = library.playlists.map { it.collection }.filter { it.matches(words) }
                if (lists.isEmpty()) {
                    item(key = "playlists-empty") { MediaNote(stringResource(if (words.isEmpty()) Res.string.media_empty_playlists else Res.string.media_empty_search)) }
                }
                covers(lists, layout, library, onOpen)
            }
            filterKey == Concerts || filterKey == FreeAlbums -> {
                item(key = "concerts-source") { SourceNote(stringResource(if (filterKey == Concerts) Res.string.media_concerts_source else Res.string.media_free_albums_source)) }
                loaded(concerts, Res.string.media_empty_search) { covers(it, layout, library, onOpen) }
            }
            filterKey == Saved -> {
                val saved = (concerts as? Load.Ready)?.items.orEmpty()
                val kept = (songs as? Load.Ready)?.items.orEmpty()
                if (saved.isEmpty() && kept.isEmpty()) {
                    item(key = "music-empty") { MediaNote(stringResource(if (words.isEmpty()) Res.string.media_empty_saved else Res.string.media_empty_search)) }
                }
                songs(kept, layout, library, playing, onVideo = onVideoSite) { adding = it }
                covers(saved, layout, library, onOpen)
            }
            else -> {
                own?.let { found ->
                    item(key = "own-title") { SectionTitle(stringResource(Res.string.media_cloud)) }
                    covers(found.collections, layout, library, onOpen, "own")
                    songs(found.songs, layout, library, playing, "own") { adding = it }
                }
                if (words.isEmpty() && filterKey == Popular) {
                    val recent = library.recent
                    if (recent.isNotEmpty()) shelfRow("recent", Res.string.media_recent) {
                        items(recent.size, key = { recent[it].id }) { SongCard(recent[it], onClick = { playSongs(AudioQueue(recent), it, onVideoSite) }) }
                    }
                    coverRow("albums", Res.string.media_top_albums, (topAlbums as? Load.Ready)?.items.orEmpty(), library, onOpen)
                }
                when (catalog) {
                    null -> Unit
                    Load.Loading -> item(key = "catalog-loading") { MediaLoading() }
                    is Load.Failed -> item(key = "catalog-failed") { MediaFailed(catalog.retry) }
                    is Load.Ready -> {
                        val inCatalog = catalog.items.first()
                        if (inCatalog.songs.isNotEmpty()) {
                            item(key = "catalog-title") { SectionTitle(stringResource(Res.string.media_songs)) }
                            songs(inCatalog.songs.take(FirstCatalogSongs), layout, library, playing, "catalog", onVideoSite) { adding = it }
                        }
                        coverRow("artists", Res.string.media_artists, inCatalog.artists, library, onOpen)
                        coverRow("albums", Res.string.media_albums, inCatalog.albums, library, onOpen)
                    }
                }
                finds()
                fromYouTube?.let { found ->
                    item(key = "youtube-title") { SectionTitle(stringResource(Res.string.media_youtube)) }
                    when (found) {
                        Load.Loading -> item(key = "youtube-loading") { MediaLoading() }
                        is Load.Failed -> item(key = "youtube-failed") { MediaFailed(found.retry) }
                        is Load.Ready -> songs(found.items.take(FirstSongs), layout, library, playing, "youtube", onVideoSite) { adding = it }
                    }
                    item(key = "youtube-more") {
                        MediaActionRow(Icons.Rounded.SmartDisplay, stringResource(Res.string.media_find_on_youtube, words)) { chosen = OnYouTube }
                    }
                }
                if (words.isEmpty() && filter.isCharted) {
                    item(key = "songs-title") {
                        SectionTitle(stringResource(Res.string.media_top_songs))
                        SourceNote(stringResource(Res.string.media_catalog_about))
                    }
                } else if (filterKey != Phone) item(key = "songs-source") { SourceNote(stringResource(if (filterKey == Radio) Res.string.media_radio_source else Res.string.media_music_source)) }
                coverRow("free-albums", Res.string.media_free_albums, (freeAlbums as? Load.Ready)?.items.orEmpty().take(20), library, onOpen)
                val empty = if (filterKey == Phone && words.isEmpty()) Res.string.media_empty_phone_music else Res.string.media_empty_search
                loaded(songs, empty) { list -> songs(list, layout, library, playing, onVideo = onVideoSite) { adding = it } }
            }
        }
    }
}

@Composable
private fun bookSection(
    library: MediaLibrary,
    layout: MediaLayout,
    onOpen: (AudioCollection) -> Unit,
    onConnectCloud: () -> Unit,
): LazyListScope.() -> Unit {
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val phone = rememberPhoneAudio()
    val words = query.trim()
    val shelf = rememberCloudShelf(AudioKind.Book, library)
    val connected = rememberCloudConnected()
    val filterKey = chosen ?: startFilter(connected, shelf, words)
    val filter = BookFilters.first { it.key == filterKey }
    val cloud = shelf.takeIf { filterKey == Cloud }
    // A search of the web looks in the user's own cloud first.
    val own = (shelf as? CloudShelf.Ready)?.takeIf { connected && words.isNotEmpty() && filter.isWeb }?.matching(words)
    val books: Load<AudioCollection> = when (filterKey) {
        Cloud, Addons, Downloads -> Load.Ready(emptyList())
        Bestsellers -> rememberLoad("bestsellers" to words, settle = words.isNotEmpty()) { MediaCatalog.catalogBooks(words) }
        Saved -> Load.Ready(library.collections.filter { it.kind == AudioKind.Book && it.matches(words) })
        Phone -> rememberPhoneBooks(phone, words)
        else -> rememberLoad("books" to (words to filter.term), settle = words.isNotEmpty()) { MediaCatalog.books(words, filter.term) }
    }
    val catalog = if (words.isNotEmpty() && filter.isWeb) rememberLoad("catalog-books" to words, settle = true) { MediaCatalog.catalogBooks(words) } else null
    val addons = library.addons.filter { it.books }
    val found = if (filterKey == Addons || words.isNotEmpty() && filter.isWeb) rememberAddonFinds(addons, words) else emptyList()
    val addonList = rememberAddonList(addons, AudioKind.Book, onOpen, onCloud = { chosen = Cloud }, onConnectCloud)
    val playing = playingId()
    return {
        item(key = "books-search") { SearchField(query, { query = it }, stringResource(Res.string.media_search_books)) }
        item(key = "books-filters") { GroupedFilters(BookGroups, filterKey, searching = words.isNotEmpty(), connected, layout.isShort, onSelect = { chosen = it }) }
        if (words.isEmpty() && filterKey == Popular) goOn(library, AudioKind.Book, onOpen)
        own?.let { mine ->
            item(key = "own-title") { SectionTitle(stringResource(Res.string.media_cloud)) }
            covers(mine.collections, layout, library, onOpen, "own")
        }
        addonFinds(found, words, songs = { key, list -> songs(list, layout, library, playing, key, onAdd = null) }, covers = { key, list -> covers(list, layout, library, onOpen, key) })
        if (filterKey == Addons) {
            addonList()
        } else if (filterKey == Downloads) {
            downloads(library, words, AudioKind.Book, layout, playing, onOpen, onVideo = {}, onAdd = null)
        } else if (filterKey == Phone && !phone.allowed) {
            item(key = "books-allow") { PhoneQuestion(phone.ask) }
        } else if (cloud != null) {
            cloudShelf(cloud, words, library, Res.string.media_empty_cloud_books, onConnectCloud) { books, _ -> covers(books, layout, library, onOpen) }
        } else {
            if (filterKey != Phone && filterKey != Saved) {
                item(key = "books-source") { SourceNote(stringResource(if (filterKey == Bestsellers) Res.string.media_bestsellers_about else Res.string.media_books_source)) }
            }
            val empty = when {
                words.isNotEmpty() -> Res.string.media_empty_search
                filterKey == Saved -> Res.string.media_empty_saved
                filterKey == Phone -> Res.string.media_empty_phone_books
                else -> Res.string.media_empty_search
            }
            loaded(books, empty) { covers(it, layout, library, onOpen) }
            (catalog as? Load.Ready)?.items?.takeIf { it.isNotEmpty() }?.let { found ->
                item(key = "catalog-title") {
                    SectionTitle(stringResource(Res.string.media_catalog_books))
                    SourceNote(stringResource(Res.string.media_bestsellers_about))
                }
                covers(found, layout, library, onOpen, "catalog")
            }
        }
    }
}

@Composable
private fun podcastSection(library: MediaLibrary, layout: MediaLayout, onOpen: (AudioCollection) -> Unit): LazyListScope.() -> Unit {
    var query by rememberSaveable { mutableStateOf("") }
    var filterKey by rememberSaveable { mutableStateOf(Popular) }
    val words = query.trim()
    val playing = playingId()
    val shows: Load<AudioCollection> = when (filterKey) {
        Downloads -> Load.Ready(emptyList())
        Saved -> Load.Ready(library.collections.filter { it.kind == AudioKind.Podcast && it.matches(words) })
        else -> rememberLoad("podcasts" to words, settle = words.isNotEmpty()) { MediaCatalog.podcasts(words) }
    }
    return {
        item(key = "podcasts-search") { SearchField(query, { query = it }, stringResource(Res.string.media_search_podcasts)) }
        item(key = "podcasts-filters") { Filters(PodcastFilters, filterKey, onSelect = { filterKey = it }) }
        if (filterKey == Downloads) {
            downloads(library, words, AudioKind.Podcast, layout, playing, onOpen, onVideo = {}, onAdd = null)
        } else {
            if (words.isEmpty() && filterKey == Popular) {
                goOn(library, AudioKind.Podcast, onOpen)
                item(key = "podcasts-title") { SectionTitle(stringResource(Res.string.media_top_podcasts)) }
            }
            loaded(shows, if (filterKey == Saved && words.isEmpty()) Res.string.media_empty_saved else Res.string.media_empty_search) { covers(it, layout, library, onOpen) }
        }
    }
}

/** The books or podcasts that were begun. */
private fun LazyListScope.goOn(library: MediaLibrary, kind: AudioKind, onOpen: (AudioCollection) -> Unit) {
    val begun = library.books.filter { it.book.kind == kind }
    if (begun.isNotEmpty()) shelfRow("continue", Res.string.media_continue_listening) {
        items(begun, key = { it.book.id }) { ContinueCard(it, onClick = { onOpen(it.book) }) }
    }
}

/** What is on this phone, or on its way. A book or podcast opens as a whole; songs play from here. */
private fun LazyListScope.downloads(
    library: MediaLibrary,
    words: String,
    kind: AudioKind,
    layout: MediaLayout,
    playing: String?,
    onOpen: (AudioCollection) -> Unit,
    onVideo: (String) -> Unit,
    onAdd: ((AudioTrack) -> Unit)?,
) {
    val all = library.downloads.filter { (it.source?.kind ?: AudioKind.Music) == kind }
    val songs = all.filter { it.source == null }.map { it.track }.filter { it.matches(words) }
    val sources = all.mapNotNull { it.source }.distinctBy { it.id }.filter { it.matches(words) }
    if (songs.isEmpty() && sources.isEmpty()) {
        item(key = "downloads-empty") { MediaNote(stringResource(if (words.isEmpty()) Res.string.media_empty_downloads else Res.string.media_empty_search)) }
    }
    if (all.any { !it.done }) item(key = "downloads-retry") { RetryDownloads(all) }
    songs(songs, layout, library, playing, "downloads", onVideo, onAdd)
    covers(sources, layout, library, onOpen, "downloads")
}

@Composable
private fun RetryDownloads(all: List<AudioDownload>) {
    val progress by AudioDownloads.progress.collectAsStateWithLifecycle()
    val failed = all.map { it.track.id }.filter { progress[it]?.failed == true }.toSet()
    if (failed.isNotEmpty()) MediaActionRow(Icons.Rounded.Refresh, stringResource(Res.string.media_download_retry)) { AudioDownloads.retry(failed) }
}

/** A row of cards that goes on sideways. */
private fun LazyListScope.shelfRow(key: String, title: StringResource, cards: LazyListScope.() -> Unit) = item(key = "shelf|$key") {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(stringResource(title))
        ChipRow(spacing = 12.dp, content = cards)
    }
}

/** Nothing at all when there are no [covers]. */
internal fun LazyListScope.coverRow(key: String, title: StringResource, covers: List<AudioCollection>, library: MediaLibrary, onOpen: (AudioCollection) -> Unit) {
    if (covers.isNotEmpty()) shelfRow(key, title) {
        items(covers, key = { it.id }) { CoverCard(it, library.hasCollection(it.id), onClick = { onOpen(it) }, Modifier.width(140.dp)) }
    }
}

@Composable
private fun rememberPhoneSongs(phone: PhoneAudio, words: String): Load<AudioTrack> {
    if (!phone.allowed) return Load.Loading
    val all = rememberLoad(phone) { phone.load() }
    return remember(all, words) { all.map { files -> files.filter { !it.isBook && it.track.matches(words, it.album) }.map(PhoneTrack::track) } }
}

@Composable
private fun rememberPhoneBooks(phone: PhoneAudio, words: String): Load<AudioCollection> {
    if (!phone.allowed) return Load.Loading
    val all = rememberLoad(phone) { phone.load() }
    return remember(all, words) { all.map { phoneBooks(it).filter { book -> book.matches(words) } } }
}

private fun <T, R> Load<T>.map(change: (List<T>) -> List<R>): Load<R> = when (this) {
    is Load.Ready -> Load.Ready(change(items))
    is Load.Failed -> this
    Load.Loading -> Load.Loading
}

/** The audiobooks among [files], one for each album. */
internal fun phoneBooks(files: List<PhoneTrack>): List<AudioCollection> = files.filter { it.isBook }.groupBy { it.albumId }.map { (id, parts) ->
    val first = parts.first()
    AudioCollection(
        id = PhoneBookPrefix + id,
        kind = AudioKind.Book,
        title = first.album.ifEmpty { first.track.title },
        creator = first.track.artist,
        artworkUrl = first.track.artworkUrl,
        durationMs = parts.sumOf { it.track.durationMs },
    )
}

internal const val PhoneBookPrefix = "phone:"

private fun AudioTrack.matches(words: String, album: String = "") = "$title $artist $album".hasAll(words)

private fun AudioCollection.matches(words: String) = "$title $creator".hasAll(words)

private fun String.hasAll(words: String) = words.split(' ').all { contains(it, ignoreCase = true) }

/** The id of the song that is open in the player, or that was tapped and is about to be. */
@Composable
internal fun playingId(): String? {
    val looking by SongStart.looking.collectAsStateWithLifecycle()
    val open = AudioPlayer.state.collectAsStateWithLifecycle()
    // Pausing or loading is nothing to a list.
    val playing by remember { derivedStateOf { open.value?.track?.id } }
    return looking ?: playing
}

/** [items], or what stands in for them while there are none. */
private fun <T> LazyListScope.loaded(load: Load<T>, empty: StringResource, items: LazyListScope.(List<T>) -> Unit) {
    when (load) {
        Load.Loading -> item(key = "loading") { MediaLoading() }
        is Load.Failed -> item(key = "failed") { MediaFailed(load.retry) }
        is Load.Ready -> if (load.items.isEmpty()) item(key = "empty") { MediaNote(stringResource(empty)) } else items(load.items)
    }
}

/** What is in the user's cloud account and matches [words], or how to connect one. */
private fun LazyListScope.cloudShelf(
    shelf: CloudShelf,
    words: String,
    library: MediaLibrary,
    empty: StringResource,
    onConnect: () -> Unit,
    items: LazyListScope.(List<AudioCollection>, List<AudioTrack>) -> Unit,
) {
    when (shelf) {
        CloudShelf.Loading -> item(key = "loading") { MediaLoading() }
        CloudShelf.Failed -> item(key = "failed") { MediaFailed(CloudLibraryRepository::refresh) }
        CloudShelf.NotConnected -> item(key = "cloud-connect") {
            Column {
                MediaNote(stringResource(Res.string.media_cloud_question))
                NuvioPrimaryButton(text = stringResource(Res.string.media_cloud_connect), onClick = onConnect)
            }
        }
        is CloudShelf.Ready -> {
            val collections = shelf.collections.filter { it.matches(words) }
            val songs = shelf.songs.filter { it.matches(words) }
            if (collections.isEmpty() && songs.isEmpty()) {
                item(key = "cloud-empty") { MediaNote(stringResource(if (words.isEmpty()) empty else Res.string.media_empty_search)) }
            }
            items(collections, songs)
            item(key = "cloud-more") { CloudMore(library) }
            item(key = "cloud-refresh") {
                MediaActionRow(Icons.Rounded.Refresh, stringResource(Res.string.media_cloud_refresh), CloudLibraryRepository::refresh)
            }
        }
    }
}

/** Songs that play on from the one tapped. */
private fun LazyListScope.songs(
    songs: List<AudioTrack>,
    layout: MediaLayout,
    library: MediaLibrary,
    playing: String?,
    group: String = "",
    onVideo: (String) -> Unit = {},
    onAdd: ((AudioTrack) -> Unit)?,
) {
    val perRow = if (layout.twoColumns) 2 else 1
    items((songs.size + perRow - 1) / perRow, key = { "song|$group|${songs[it * perRow].id}" }, contentType = { "songs" }) { row ->
        val cells = @Composable {
            for (index in row * perRow until minOf((row + 1) * perRow, songs.size)) {
                val song = songs[index]
                TrackRow(
                    track = song,
                    playing = song.id == playing,
                    saved = library.hasSong(song.id),
                    onSave = { MediaRepository.toggle(song) },
                    onMore = onAdd?.let { { it(song) } },
                    onClick = { playSongs(AudioQueue(songs), index, onVideo) },
                )
            }
        }
        if (layout.twoColumns) TwoColumns(layout.grid, cells) else cells()
    }
}

private fun LazyListScope.covers(items: List<AudioCollection>, layout: MediaLayout, library: MediaLibrary, onOpen: (AudioCollection) -> Unit, group: String = "") {
    val columns = layout.grid.columns
    items((items.size + columns - 1) / columns, key = { "cover|$group|${items[it * columns].id}" }, contentType = { "covers" }) { row ->
        FoldGridRow(columns, spacing = 14.dp, state = layout.grid, modifier = Modifier.fillMaxWidth()) { cell ->
            repeat(columns) { column ->
                val item = items.getOrNull(row * columns + column)
                if (item == null) Spacer(cell) else CoverCard(item, library.hasCollection(item.id), onClick = { onOpen(item) }, cell)
            }
        }
    }
}

@Composable
private fun Filters(filters: List<MediaFilter>, selected: String, onSelect: (String) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = filters.indexOfFirst { it.key == selected }.coerceAtLeast(0))
    ChipRow(state = state) {
        items(filters, key = { it.key }) { Chip(stringResource(it.label), it.key == selected, onClick = { onSelect(it.key) }) }
    }
}

/** The groups, and below them, or behind them where height is scarce, what the chosen one holds. It opens with what was last chosen in it. */
@Composable
private fun GroupedFilters(groups: List<FilterGroup>, selected: String, searching: Boolean, connected: Boolean, oneRow: Boolean, onSelect: (String) -> Unit) {
    val last = remember { mutableMapOf<FilterGroup, String>() }
    val group = groups.first { all -> all.filters.any { it.key == selected } }
    last[group] = selected
    // A search of the web goes over every genre.
    val more = group.filters.size > 1 && !(searching && group.filters.first { it.key == selected }.isWeb)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChipRow(state = rememberLazyListState(initialFirstVisibleItemIndex = groups.indexOf(group))) {
            items(groups) { Chip(stringResource(it.label), it === group, onClick = { if (it !== group) onSelect(last[it] ?: it.filters.first { filter -> connected || filter.key != Cloud }.key) }) }
            if (more && oneRow) {
                item(key = "line") { Box(Modifier.padding(horizontal = 4.dp, vertical = 12.dp).size(1.dp, 24.dp).background(MaterialTheme.nuvio.colors.textMuted)) }
                items(group.filters, key = { it.key }) { Chip(stringResource(it.label), it.key == selected, onClick = { onSelect(it.key) }) }
            }
        }
        if (more && !oneRow) key(group) { Filters(group.filters, selected, onSelect) }
    }
}

@Composable
internal fun ChipRow(
    spacing: Dp = 8.dp,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) = LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(spacing), content = content)

@Composable
internal fun SearchField(query: String, onChange: (String) -> Unit, placeholder: String, onSearch: (() -> Unit)? = null) {
    val focus = LocalFocusManager.current
    NuvioInputField(
        value = query,
        onValueChange = onChange,
        placeholder = placeholder,
        onSearch = {
            focus.clearFocus()
            onSearch?.invoke()
        },
        trailingContent = if (query.isEmpty()) null else {
            { IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Clear, stringResource(Res.string.compose_search_clear)) } }
        },
    )
}

@Composable
private fun youTubeSection(library: MediaLibrary, layout: MediaLayout, onVideoSite: (String) -> Unit): LazyListScope.() -> Unit {
    var query by rememberSaveable { mutableStateOf("") }
    return {
        item(key = "youtube-search") {
            SearchField(query, { query = it }, stringResource(Res.string.media_search_youtube), onSearch = {
                if (query.isNotBlank()) onVideoSite(VideoSite.YouTube.open(query))
            })
        }
        youTubeStart(query.trim(), library, layout, onVideoSite)
    }
}

@Composable
private fun streamsSection(library: MediaLibrary, layout: MediaLayout, onVideoSite: (String) -> Unit): LazyListScope.() -> Unit {
    var query by rememberSaveable { mutableStateOf("") }
    var site by rememberSaveable { mutableStateOf(VideoSite.Twitch) }
    return {
        item(key = "streams-search") {
            SearchField(query, { query = it }, stringResource(Res.string.media_streams_search), onSearch = {
                if (query.isNotBlank()) onVideoSite(streamSearch(site, query))
            })
        }
        item(key = "streams-sites") {
            ChipRow { items(listOf(VideoSite.Twitch, VideoSite.Kick, VideoSite.YouTube)) { Chip(it.label, it == site, onClick = { site = it }) } }
        }
        streamsStart(query.trim(), site, library, layout, onVideoSite)
    }
}
