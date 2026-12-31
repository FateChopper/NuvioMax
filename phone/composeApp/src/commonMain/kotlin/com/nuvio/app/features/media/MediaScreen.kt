package com.nuvio.app.features.media

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import com.nuvio.app.core.ui.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import nuvio.composeapp.generated.resources.media_addon_add
import nuvio.composeapp.generated.resources.media_addon_cloud_off
import nuvio.composeapp.generated.resources.media_albums_concerts
import nuvio.composeapp.generated.resources.media_books_nowhere
import nuvio.composeapp.generated.resources.media_catalog_more
import nuvio.composeapp.generated.resources.media_charts
import nuvio.composeapp.generated.resources.media_free_lossless_albums
import nuvio.composeapp.generated.resources.media_discover
import nuvio.composeapp.generated.resources.media_discover_search
import nuvio.composeapp.generated.resources.media_lossless_only
import nuvio.composeapp.generated.resources.media_show_all
import nuvio.composeapp.generated.resources.media_songs_nowhere_about
import nuvio.composeapp.generated.resources.media_still_looking
import nuvio.composeapp.generated.resources.media_albums
import nuvio.composeapp.generated.resources.media_artists
import nuvio.composeapp.generated.resources.media_audiobooks
import nuvio.composeapp.generated.resources.media_bestsellers
import nuvio.composeapp.generated.resources.media_bestsellers_about
import nuvio.composeapp.generated.resources.media_books_source
import nuvio.composeapp.generated.resources.media_catalog_about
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
import nuvio.composeapp.generated.resources.media_free_albums
import nuvio.composeapp.generated.resources.media_free_albums_source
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
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What the list of a section shows. [term] is the genre or subject as its catalogue calls it, and [chart] the number of its chart. */
private data class MediaFilter(val key: String, val label: StringResource, val term: String? = null, val chart: String? = null) {
    /** Whether a search in it goes out to the web, and so to the addons too. */
    val isWeb: Boolean get() = key == Popular || term != null

    /** The genre as the Internet Archive has it. */
    val subject: String? get() = if (key == Popular) null else when (key) {
        "hiphop" -> "hip hop"
        "rnb" -> "soul"
        "lofi" -> "lo-fi"
        else -> key
    }

    val isChart: Boolean get() = key == Charts || key.startsWith(ChartPrefix)
}

private const val Popular = "popular"
private const val Saved = "saved"
private const val Phone = "phone"
private const val Cloud = "cloud"
private const val Playlists = "playlists"
private const val Concerts = "concerts"
private const val Addons = "addons"
private const val Charts = "charts"
private const val Discover = "discover"
private const val ChartPrefix = "chart-"
private const val Radio = "radio"
private const val FreeAlbums = "free-albums"
private const val Downloads = "downloads"
private const val Bestsellers = "bestsellers"

/** How many songs a search over everything shows at first. */
private const val FirstSongs = 10
private const val FirstOtherSongs = 8

/** Who has a cloud account starts with the books in it, unless there are none. A search goes over everything. */
private fun startFilter(connected: Boolean, shelf: CloudShelf, words: String): String = when {
    !connected || words.isNotEmpty() || shelf is CloudShelf.Failed -> Popular
    shelf is CloudShelf.Ready && shelf.collections.isEmpty() && shelf.songs.isEmpty() -> Popular
    else -> Cloud
}

/** A choice above the list, with what it holds in a row below it when that is more than one thing. */
private class FilterGroup(val label: StringResource, val filters: List<MediaFilter>)

private val MusicFilters = listOf(
    MediaFilter(Discover, Res.string.media_discover),
    MediaFilter(Popular, Res.string.media_popular),
    MediaFilter(Cloud, Res.string.media_cloud),
    MediaFilter(Saved, Res.string.media_saved),
    MediaFilter(Playlists, Res.string.media_playlists),
    MediaFilter(Downloads, Res.string.media_downloads),
    MediaFilter(Radio, Res.string.media_radio),
    MediaFilter(Addons, Res.string.media_addons),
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

private val ChartFilters = listOf(MediaFilter(Charts, Res.string.media_genres_all)) +
    Genres.filter { it.chart != null }.map { MediaFilter(ChartPrefix + it.key, it.label, chart = it.chart) }

private val MusicByKey = (MusicFilters + ChartFilters).associateBy { it.key }

private fun List<MediaFilter>.named(vararg keys: String) = keys.map { key -> first { it.key == key } }

private val MusicGroups = listOf(
    FilterGroup(Res.string.media_popular, listOf(MediaFilter(Popular, Res.string.media_genres_all)) + Genres),
    FilterGroup(Res.string.media_discover, MusicFilters.named(Discover)),
    FilterGroup(Res.string.media_my_music, MusicFilters.named(Cloud, Saved, Playlists, Downloads, Phone)),
    FilterGroup(Res.string.media_radio, MusicFilters.named(Radio)),
    FilterGroup(Res.string.media_free, MusicFilters.named(FreeAlbums, Concerts)),
    FilterGroup(Res.string.media_charts, ChartFilters),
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
    // RootTabHost scopes this holder to the active profile. Keep the query, filters and list position
    // of each section without keeping its network requests or playback observers alive.
    val sections = rememberSaveableStateHolder()
    sections.SaveableStateProvider(library.section.name) {
        MediaPage(library, onOpen, onVideoSite, onConnectCloud, modifier, scrollToTopRequests)
    }
}

@Composable
private fun MediaPage(
    library: MediaLibrary,
    onOpen: (AudioCollection) -> Unit,
    onVideoSite: (String) -> Unit,
    onConnectCloud: () -> Unit,
    modifier: Modifier,
    scrollToTopRequests: Flow<Unit>,
) {
    val listState = rememberLazyListState()
    ScreenActivityEffect(scrollToTopRequests) { active ->
        if (active) scrollToTopRequests.collect { listState.animateScrollToItem(0) }
    }
    BoxWithConstraints(modifier) {
        val layout = MediaLayout(maxWidth, rememberFoldGridState(maxWidth, foldGridColumns(maxWidth, minColumns = 2)), isShort = maxHeight < 480.dp)
        val content = when (library.section) {
            MediaSection.Music -> musicSection(library, layout, onOpen, onConnectCloud)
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
            if (!layout.sectionsFit) movingItem(key = "sections", fades = false) { ChipRow { items(MediaSection.entries) { section(it) } } }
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
    onConnectCloud: () -> Unit,
): LazyListScope.() -> Unit {
    var installing by remember { mutableStateOf(false) }
    if (installing) AddAddonSheet { installing = false }
    var adding by remember { mutableStateOf<AudioTrack?>(null) }
    adding?.let { SongSheet(it, onDismiss = { adding = null }, onOpen) }
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val words = query.trim()
    val shelf = rememberCloudShelf(AudioKind.Music, library)
    val connected = rememberCloudConnected()
    val filter = chosen?.let(MusicByKey::get) ?: MusicByKey.getValue(Popular)
    val filterKey = filter.key
    val playing = playingId()
    val losslessOnly = library.losslessOnly
    val isWide = words.isNotEmpty() && filter.isWeb
    val phone = if (isWide || filterKey == Phone) rememberPhoneAudio() else null
    val songs: Load<AudioTrack> = when {
        isWide -> Load.Ready(emptyList())
        filterKey == Discover -> rememberLoad(words to losslessOnly, settle = words.isNotEmpty()) {
            MediaCatalog.discovery.songs(words, losslessOnly)
        }
        filter.isChart -> rememberLoad("top-songs" to filter.chart) { MediaCatalog.topSongs(filter.chart) }.map { all -> all.filter { it.matches(words) } }
        filterKey == Saved -> Load.Ready(library.songs.filter { it.matches(words) })
        filterKey == Phone && phone != null -> rememberPhoneSongs(phone, words)
        filterKey == Radio -> rememberLoad("radio" to words, settle = words.isNotEmpty()) { MediaCatalog.stations(words) }
        // What is popular on the web comes in small files only.
        filter.isWeb && !losslessOnly -> rememberLoad("songs" to filter) { MediaCatalog.songs("", filter.term) }
        else -> Load.Ready(emptyList())
    }
    val albums: Load<AudioCollection> = when {
        filterKey == Discover -> rememberLoad(words to losslessOnly, settle = words.isNotEmpty()) {
            MediaCatalog.discovery.albums(words, losslessOnly)
        }
        filterKey == Concerts -> rememberLoad("concerts" to (words to losslessOnly), settle = words.isNotEmpty()) { MediaCatalog.concerts(words, losslessOnly) }
        filterKey == FreeAlbums -> rememberLoad("free-albums" to (words to losslessOnly), settle = words.isNotEmpty()) { MediaCatalog.freeAlbums(words, losslessOnly) }
        filterKey == Charts -> rememberLoad("top-albums") { MediaCatalog.topAlbums() }.map { all -> all.filter { it.matches(words) } }
        filterKey == Saved -> Load.Ready(library.collections.filter { it.kind == AudioKind.Music && it.matches(words) })
        filter.isWeb && !isWide -> rememberLoad("free-albums" to filter) { MediaCatalog.freeAlbums("", lossless = true, subject = filter.subject) }
        else -> Load.Ready(emptyList())
    }
    val addons = if (filterKey == Addons || isWide) {
        remember(library.addons) { library.addons.filter { !it.books } }
    } else emptyList()
    val found = if (filterKey == Addons || isWide) rememberAddonFinds(addons, words) else emptyList()
    val finds = if (isWide) rememberMusicSearch(words, library, shelf, if (phone != null && phone.allowed) rememberPhoneSongs(phone, words) else null, found, losslessOnly) else null
    var all by rememberSaveable(words) { mutableStateOf(false) }
    val home = if (filterKey == Popular && !isWide) musicHome(
        library, shelf, connected, onOpen,
        onCloud = { if (connected) chosen = Cloud else onConnectCloud() },
        onAdd = { installing = true },
        onManage = { chosen = Addons },
    ) else null
    val addonList = if (filterKey == Addons) {
        rememberAddonList(addons, AudioKind.Music, onOpen, onCloud = { chosen = Cloud }, onConnectCloud)
    } else null
    return {
        movingItem(key = "music-search") {
            SearchField(
                query,
                { query = it },
                stringResource(
                    when (filterKey) {
                        Discover -> Res.string.media_discover_search
                        Concerts -> Res.string.media_search_concerts
                        Radio -> Res.string.media_search_radio
                        else -> Res.string.media_search_songs
                    },
                ),
            )
        }
        movingItem(key = "music-filters", fades = false) {
            val lossless = @Composable { Chip(stringResource(Res.string.media_lossless_only), losslessOnly, onClick = { MediaRepository.losslessOnly(!losslessOnly) }) }
            GroupedFilters(MusicGroups, filterKey, searching = words.isNotEmpty(), connected, layout.isShort, extra = lossless.takeIf { filter.isWeb || filterKey in CanBeLossless }, onSelect = { chosen = it })
        }
        val rows = { key: String, list: List<AudioTrack> -> songs(list, layout, library, playing, key) { adding = it } }
        when {
            filterKey == Discover -> discoverResults(albums, songs, library, words.isNotBlank(), onOpen, onConnectCloud, rows)
            finds != null -> {
                val next = @Composable { NextStep(connected, onConnectCloud, onAddons = { chosen = Addons }) }
                wideFinds(finds, next, Res.string.media_songs_nowhere_about) {
                    if (finds.songs.isNotEmpty()) {
                        movingItem(key = "songs-title") { SectionTitle(stringResource(Res.string.media_songs)) }
                        rows("found", if (all) finds.songs else finds.songs.take(FirstSongs))
                        if (!all && finds.songs.size > FirstSongs) movingItem(key = "songs-all") {
                            MediaActionRow(Icons.Rounded.ExpandMore, stringResource(Res.string.media_show_all, finds.songs.size)) { all = true }
                        }
                    }
                    coverRow("found-albums", Res.string.media_albums_concerts, finds.collections, library, onOpen)
                }
                coverRow("artists", Res.string.media_artists, finds.others.artists, library, onOpen)
                if (finds.others.songs.isNotEmpty() || finds.others.albums.isNotEmpty()) movingItem(key = "others-title") {
                    SectionTitle(stringResource(Res.string.media_catalog_more))
                    SourceNote(stringResource(Res.string.media_catalog_about))
                }
                rows("others", finds.others.songs.take(FirstOtherSongs))
                coverRow("others-albums", Res.string.media_albums, finds.others.albums, library, onOpen)
            }
            addonList != null -> {
                addonFinds(found, words, songs = { key, list -> rows(key, list) }, covers = { key, list -> covers(list, layout, library, onOpen, key) })
                addonList.invoke(this)
            }
            filterKey == Downloads -> downloads(library, words, AudioKind.Music, layout, playing, onOpen) { adding = it }
            filterKey == Phone && phone != null && !phone.allowed -> movingItem(key = "music-allow") { PhoneQuestion(phone.ask) }
            filterKey == Cloud -> cloudShelf(shelf, words, Res.string.media_empty_cloud_music, onConnectCloud, losslessOnly) { own, loose ->
                covers(own, layout, library, onOpen)
                rows("", loose)
            }
            filterKey == Playlists -> {
                val lists = library.playlists.map { it.collection }.filter { it.matches(words) }
                if (lists.isEmpty()) {
                    movingItem(key = "playlists-empty") { MediaNote(stringResource(if (words.isEmpty()) Res.string.media_empty_playlists else Res.string.media_empty_search)) }
                }
                covers(lists, layout, library, onOpen)
            }
            filterKey == Concerts || filterKey == FreeAlbums -> {
                movingItem(key = "concerts-source") { SourceNote(stringResource(if (filterKey == Concerts) Res.string.media_concerts_source else Res.string.media_free_albums_source)) }
                loaded(albums, Res.string.media_empty_search) { covers(it, layout, library, onOpen) }
            }
            filterKey == Saved -> {
                val saved = (albums as? Load.Ready)?.items.orEmpty()
                val kept = (songs as? Load.Ready)?.items.orEmpty()
                if (saved.isEmpty() && kept.isEmpty()) {
                    movingItem(key = "music-empty") { MediaNote(stringResource(if (words.isEmpty()) Res.string.media_empty_saved else Res.string.media_empty_search)) }
                }
                rows("", kept)
                covers(saved, layout, library, onOpen)
            }
            filter.isChart -> {
                coverRow("albums", Res.string.media_top_albums, (albums as? Load.Ready)?.items.orEmpty(), library, onOpen)
                movingItem(key = "songs-title") {
                    SectionTitle(stringResource(Res.string.media_top_songs))
                    SourceNote(stringResource(Res.string.media_catalog_about))
                }
                loaded(songs, Res.string.media_empty_search) { rows("", it) }
            }
            filter.isWeb -> {
                home?.invoke(this)
                if (losslessOnly) {
                    movingItem(key = "lossless-title") {
                        SectionTitle(stringResource(Res.string.media_free_lossless_albums))
                        SourceNote(stringResource(Res.string.media_free_albums_source))
                    }
                    loaded(albums, Res.string.media_empty_search) { covers(it, layout, library, onOpen) }
                } else {
                    coverRow("free-albums", Res.string.media_free_lossless_albums, (albums as? Load.Ready)?.items.orEmpty(), library, onOpen)
                    movingItem(key = "songs-title") {
                        SectionTitle(stringResource(Res.string.media_songs))
                        SourceNote(stringResource(Res.string.media_music_source))
                    }
                    loaded(songs, Res.string.media_empty_search) { rows("", it) }
                }
            }
            else -> {
                if (filterKey == Radio) movingItem(key = "songs-source") { SourceNote(stringResource(Res.string.media_radio_source)) }
                loaded(songs, if (filterKey == Phone && words.isEmpty()) Res.string.media_empty_phone_music else Res.string.media_empty_search) { rows("", it) }
            }
        }
    }
}

/** Where a choice between all and lossless makes sense, besides the web. */
private val CanBeLossless = setOf(Cloud, FreeAlbums, Concerts, Discover)

/** What plays, or why there is nothing yet and what the user can do about it. */
private fun LazyListScope.wideFinds(finds: WideFinds, next: @Composable () -> Unit, nowhere: StringResource, found: LazyListScope.() -> Unit) {
    when {
        !finds.isEmpty -> {
            found()
            if (finds.loading) movingItem(key = "still-looking") { SourceNote(stringResource(Res.string.media_still_looking)) }
        }
        finds.loading -> movingItem(key = "loading") { MediaLoading() }
        finds.retry != null -> movingItem(key = "failed") { MediaFailed(finds.retry) }
        else -> movingItem(key = "nowhere") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MediaNote(stringResource(nowhere))
                next()
            }
        }
    }
}

/** For who finds nothing: one more place to look in. */
@Composable
private fun NextStep(connected: Boolean, onConnectCloud: () -> Unit, onAddons: () -> Unit) {
    if (connected) MediaActionRow(Icons.Rounded.Extension, stringResource(Res.string.media_addon_add), onAddons)
    else MediaActionRow(Icons.Rounded.CloudQueue, stringResource(Res.string.media_addon_cloud_off), onConnectCloud)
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
    val words = query.trim()
    val shelf = rememberCloudShelf(AudioKind.Book, library)
    val connected = rememberCloudConnected()
    val filterKey = chosen ?: startFilter(connected, shelf, words)
    val filter = BookFilters.first { it.key == filterKey }
    val isWide = words.isNotEmpty() && filter.isWeb
    val phone = if (isWide || filterKey == Phone) rememberPhoneAudio() else null
    val books: Load<AudioCollection> = if (isWide) Load.Ready(emptyList()) else when (filterKey) {
        Cloud, Addons, Downloads -> Load.Ready(emptyList())
        Bestsellers -> rememberLoad("bestsellers" to words, settle = words.isNotEmpty()) { MediaCatalog.catalogBooks(words) }
        Saved -> Load.Ready(library.collections.filter { it.kind == AudioKind.Book && it.matches(words) })
        Phone -> rememberPhoneBooks(checkNotNull(phone), words)
        else -> rememberLoad("books" to (words to filter.term), settle = words.isNotEmpty()) { MediaCatalog.books(words, filter.term) }
    }
    val addons = if (filterKey == Addons || isWide) {
        remember(library.addons) { library.addons.filter { it.books } }
    } else emptyList()
    val found = if (filterKey == Addons || isWide) rememberAddonFinds(addons, words) else emptyList()
    val finds = if (isWide) rememberBookSearch(words, shelf, if (phone != null && phone.allowed) rememberPhoneBooks(phone, words) else null, found) else null
    val addonList = if (filterKey == Addons) {
        rememberAddonList(addons, AudioKind.Book, onOpen, onCloud = { chosen = Cloud }, onConnectCloud)
    } else null
    val playing = playingId()
    return {
        movingItem(key = "books-search") { SearchField(query, { query = it }, stringResource(Res.string.media_search_books)) }
        movingItem(key = "books-filters", fades = false) { GroupedFilters(BookGroups, filterKey, searching = words.isNotEmpty(), connected, layout.isShort, onSelect = { chosen = it }) }
        if (words.isEmpty() && filterKey == Popular) goOn(library, AudioKind.Book, onOpen)
        if (finds != null) {
            wideFinds(finds, { NextStep(connected, onConnectCloud, onAddons = { chosen = Addons }) }, Res.string.media_books_nowhere) {
                covers(finds.collections, layout, library, onOpen, "found")
                songs(finds.songs, layout, library, playing, "found", onAdd = null)
            }
            if (finds.others.albums.isNotEmpty()) {
                movingItem(key = "others-title") {
                    SectionTitle(stringResource(Res.string.media_catalog_more))
                    SourceNote(stringResource(Res.string.media_bestsellers_about))
                }
                covers(finds.others.albums, layout, library, onOpen, "others")
            }
        } else if (addonList != null) {
            addonFinds(found, words, songs = { key, list -> songs(list, layout, library, playing, key, onAdd = null) }, covers = { key, list -> covers(list, layout, library, onOpen, key) })
            addonList.invoke(this)
        } else if (filterKey == Downloads) {
            downloads(library, words, AudioKind.Book, layout, playing, onOpen, onAdd = null)
        } else if (filterKey == Phone && phone != null && !phone.allowed) {
            movingItem(key = "books-allow") { PhoneQuestion(phone.ask) }
        } else if (filterKey == Cloud) {
            cloudShelf(shelf, words, Res.string.media_empty_cloud_books, onConnectCloud) { books, _ -> covers(books, layout, library, onOpen) }
        } else {
            if (filterKey != Phone && filterKey != Saved) {
                movingItem(key = "books-source") { SourceNote(stringResource(if (filterKey == Bestsellers) Res.string.media_bestsellers_about else Res.string.media_books_source)) }
            }
            val empty = when {
                words.isNotEmpty() -> Res.string.media_empty_search
                filterKey == Saved -> Res.string.media_empty_saved
                filterKey == Phone -> Res.string.media_empty_phone_books
                else -> Res.string.media_empty_search
            }
            loaded(books, empty) { covers(it, layout, library, onOpen) }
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
        movingItem(key = "podcasts-search") { SearchField(query, { query = it }, stringResource(Res.string.media_search_podcasts)) }
        movingItem(key = "podcasts-filters", fades = false) { Filters(PodcastFilters, filterKey, onSelect = { filterKey = it }) }
        if (filterKey == Downloads) {
            downloads(library, words, AudioKind.Podcast, layout, playing, onOpen, onAdd = null)
        } else {
            if (words.isEmpty() && filterKey == Popular) {
                goOn(library, AudioKind.Podcast, onOpen)
                movingItem(key = "podcasts-title") { SectionTitle(stringResource(Res.string.media_top_podcasts)) }
            }
            loaded(shows, if (filterKey == Saved && words.isEmpty()) Res.string.media_empty_saved else Res.string.media_empty_search) { covers(it, layout, library, onOpen) }
        }
    }
}

/** The books or podcasts that were begun. */
private fun LazyListScope.goOn(library: MediaLibrary, kind: AudioKind, onOpen: (AudioCollection) -> Unit) {
    val begun = library.books.filter { it.book.kind == kind }
    if (begun.isNotEmpty()) shelfRow("continue", Res.string.media_continue_listening) {
        movingItems(begun, key = { it.book.id }) { ContinueCard(it, onClick = { onOpen(it.book) }) }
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
    onAdd: ((AudioTrack) -> Unit)?,
) {
    val all = library.downloads.filter { (it.source?.kind ?: AudioKind.Music) == kind }
    val songs = all.filter { it.source == null }.map { it.track }.filter { it.matches(words) }
    val sources = all.mapNotNull { it.source }.distinctBy { it.id }.filter { it.matches(words) }
    if (songs.isEmpty() && sources.isEmpty()) {
        movingItem(key = "downloads-empty") { MediaNote(stringResource(if (words.isEmpty()) Res.string.media_empty_downloads else Res.string.media_empty_search)) }
    }
    if (all.any { !it.done }) movingItem(key = "downloads-retry") { RetryDownloads(all) }
    songs(songs, layout, library, playing, "downloads", onAdd)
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
        movingItems(covers, key = { it.id }) { CoverCard(it, library.hasCollection(it.id), onClick = { onOpen(it) }, Modifier.width(140.dp)) }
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
        Load.Loading -> movingItem(key = "loading") { MediaLoading() }
        is Load.Failed -> movingItem(key = "failed") { MediaFailed(load.retry) }
        is Load.Ready -> if (load.items.isEmpty()) movingItem(key = "empty") { MediaNote(stringResource(empty)) } else items(load.items)
    }
}

/** What is in the user's cloud account and matches [words], or how to connect one. */
private fun LazyListScope.cloudShelf(
    shelf: CloudShelf,
    words: String,
    empty: StringResource,
    onConnect: () -> Unit,
    losslessOnly: Boolean = false,
    items: LazyListScope.(List<AudioCollection>, List<AudioTrack>) -> Unit,
) {
    when (shelf) {
        CloudShelf.Loading -> movingItem(key = "loading") { MediaLoading() }
        CloudShelf.Failed -> movingItem(key = "failed") { MediaFailed(CloudLibraryRepository::refresh) }
        CloudShelf.NotConnected -> movingItem(key = "cloud-connect") {
            Column {
                MediaNote(stringResource(Res.string.media_cloud_question))
                NuvioPrimaryButton(text = stringResource(Res.string.media_cloud_connect), onClick = onConnect)
            }
        }
        is CloudShelf.Ready -> {
            val collections = shelf.collections.filter { (!losslessOnly || it.lossless) && it.matches(words) }
            val songs = shelf.songs.filter { (!losslessOnly || it.lossless) && it.matches(words) }
            if (collections.isEmpty() && songs.isEmpty()) {
                movingItem(key = "cloud-empty") { MediaNote(stringResource(if (words.isEmpty() && !losslessOnly) empty else Res.string.media_empty_search)) }
            }
            items(collections, songs)
            movingItem(key = "cloud-refresh") {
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
    onAdd: ((AudioTrack) -> Unit)?,
) {
    val perRow = if (layout.twoColumns) 2 else 1
    movingItems((songs.size + perRow - 1) / perRow, key = { "song|$group|${songs[it * perRow].id}" }, contentType = { "songs" }) { row ->
        val cells = @Composable {
            for (index in row * perRow until minOf((row + 1) * perRow, songs.size)) {
                val song = songs[index]
                TrackRow(
                    track = song,
                    playing = song.id == playing,
                    saved = library.hasSong(song.id),
                    onSave = { MediaRepository.toggle(song) },
                    onMore = onAdd?.let { { it(song) } },
                    onDownload = rememberDownloadToggle(song),
                    onClick = { playSongs(AudioQueue(songs), index) },
                )
            }
        }
        if (layout.twoColumns) TwoColumns(layout.grid, cells) else cells()
    }
}

private fun LazyListScope.covers(items: List<AudioCollection>, layout: MediaLayout, library: MediaLibrary, onOpen: (AudioCollection) -> Unit, group: String = "") {
    val columns = layout.grid.columns
    movingItems((items.size + columns - 1) / columns, key = { "cover|$group|${items[it * columns].id}" }, contentType = { "covers" }) { row ->
        FoldGridRow(columns, spacing = 14.dp, state = layout.grid, modifier = Modifier.fillMaxWidth()) { cell ->
            repeat(columns) { column ->
                val item = items.getOrNull(row * columns + column)
                if (item == null) Spacer(cell) else CoverCard(item, library.hasCollection(item.id), onClick = { onOpen(item) }, cell)
            }
        }
    }
}

@Composable
private fun Filters(filters: List<MediaFilter>, selected: String, extra: (@Composable () -> Unit)? = null, onSelect: (String) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = filters.indexOfFirst { it.key == selected }.coerceAtLeast(0))
    ChipRow(state = state) {
        extra?.let { movingItem(key = "extra") { it() } }
        movingItems(filters, key = { it.key }) { Chip(stringResource(it.label), it.key == selected, onClick = { onSelect(it.key) }) }
    }
}

/** The groups, and below them, or behind them where height is scarce, what the chosen one holds. It opens with what was last chosen in it. */
@Composable
private fun GroupedFilters(groups: List<FilterGroup>, selected: String, searching: Boolean, connected: Boolean, oneRow: Boolean, extra: (@Composable () -> Unit)? = null, onSelect: (String) -> Unit) {
    val last = remember { mutableMapOf<FilterGroup, String>() }
    val group = groups.first { all -> all.filters.any { it.key == selected } }
    last[group] = selected
    // A search of the web goes over every genre.
    val more = group.filters.size > 1 && !(searching && group.filters.first { it.key == selected }.isWeb)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChipRow(state = rememberLazyListState(initialFirstVisibleItemIndex = groups.indexOf(group))) {
            movingItems(groups) { Chip(stringResource(it.label), it === group, onClick = { if (it !== group) onSelect(last[it] ?: it.filters.first { filter -> connected || filter.key != Cloud }.key) }) }
            if ((more || extra != null) && oneRow) {
                movingItem(key = "line") { Box(Modifier.padding(horizontal = 4.dp, vertical = 12.dp).size(1.dp, 24.dp).background(MaterialTheme.nuvio.colors.textMuted)) }
                extra?.let { movingItem(key = "extra") { it() } }
                if (more) movingItems(group.filters, key = { it.key }) { Chip(stringResource(it.label), it.key == selected, onClick = { onSelect(it.key) }) }
            }
        }
        if ((more || extra != null) && !oneRow) key(group) { Filters(if (more) group.filters else emptyList(), selected, extra, onSelect) }
    }
}

/** A row that scrolls out over the [margin] of the page around it. */
@Composable
internal fun ChipRow(
    spacing: Dp = 8.dp,
    margin: Dp = MaterialTheme.nuvio.spacing.screenHorizontal,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) = LazyRow(
    Modifier.fillMaxWidth().nuvioHorizontalScrollBleed(margin),
    state = state,
    contentPadding = PaddingValues(horizontal = margin),
    horizontalArrangement = Arrangement.spacedBy(spacing),
    content = content,
)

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
        movingItem(key = "youtube-search") {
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
        movingItem(key = "streams-search") {
            SearchField(query, { query = it }, stringResource(Res.string.media_streams_search), onSearch = {
                if (query.isNotBlank()) onVideoSite(streamSearch(site, query))
            })
        }
        movingItem(key = "streams-sites", fades = false) {
            ChipRow { movingItems(listOf(VideoSite.Twitch, VideoSite.Kick, VideoSite.YouTube)) { Chip(it.label, it == site, onClick = { site = it }) } }
        }
        streamsStart(query.trim(), site, library, layout, onVideoSite)
    }
}
