package com.nuvio.app.features.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.IconButton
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
import nuvio.composeapp.generated.resources.media_audiobooks
import nuvio.composeapp.generated.resources.media_books_source
import nuvio.composeapp.generated.resources.media_cloud
import nuvio.composeapp.generated.resources.media_cloud_connect
import nuvio.composeapp.generated.resources.media_cloud_question
import nuvio.composeapp.generated.resources.media_cloud_refresh
import nuvio.composeapp.generated.resources.media_concerts
import nuvio.composeapp.generated.resources.media_concerts_source
import nuvio.composeapp.generated.resources.media_continue_listening
import nuvio.composeapp.generated.resources.media_empty_cloud_books
import nuvio.composeapp.generated.resources.media_empty_cloud_music
import nuvio.composeapp.generated.resources.media_empty_phone_books
import nuvio.composeapp.generated.resources.media_empty_phone_music
import nuvio.composeapp.generated.resources.media_empty_playlists
import nuvio.composeapp.generated.resources.media_empty_saved
import nuvio.composeapp.generated.resources.media_empty_search
import nuvio.composeapp.generated.resources.media_find_on_youtube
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
import nuvio.composeapp.generated.resources.media_popular
import nuvio.composeapp.generated.resources.media_saved
import nuvio.composeapp.generated.resources.media_search_books
import nuvio.composeapp.generated.resources.media_search_concerts
import nuvio.composeapp.generated.resources.media_search_songs
import nuvio.composeapp.generated.resources.media_search_youtube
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
import nuvio.composeapp.generated.resources.media_youtube
import nuvio.composeapp.generated.resources.media_youtube_songs_about
import nuvio.composeapp.generated.resources.media_youtube_songs_of
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What the list of a section shows. [term] is the genre or subject as its catalogue calls it. */
private data class MediaFilter(val key: String, val label: StringResource, val term: String? = null) {
    /** Whether a search in it goes out to the web, and so to the addons too. */
    val isWeb: Boolean get() = key == Popular || term != null
}

private const val Popular = "popular"
private const val Saved = "saved"
private const val Phone = "phone"
private const val Cloud = "cloud"
private const val Playlists = "playlists"
private const val Concerts = "concerts"
private const val Addons = "addons"
private const val OnYouTube = "youtube"

/** How many songs of YouTube a search over everything shows. */
private const val FirstSongs = 6

/** Who has a cloud account starts with what is in it, unless that is nothing. A search goes over everything. */
private fun startFilter(connected: Boolean, shelf: CloudShelf, words: String): String = when {
    !connected || words.isNotEmpty() || shelf is CloudShelf.Failed -> Popular
    shelf is CloudShelf.Ready && shelf.collections.isEmpty() && shelf.songs.isEmpty() -> Popular
    else -> Cloud
}

private fun List<MediaFilter>.cloudFirst(connected: Boolean): List<MediaFilter> = if (connected) sortedBy { it.key != Cloud } else this

/** Null when nothing matches. */
private fun CloudShelf.Ready.matching(words: String): CloudShelf.Ready? =
    CloudShelf.Ready(collections.filter { it.matches(words) }, songs.filter { it.matches(words) }).takeIf { it.collections.isNotEmpty() || it.songs.isNotEmpty() }

private val MusicFilters = listOf(
    MediaFilter(Popular, Res.string.media_popular),
    MediaFilter(OnYouTube, Res.string.media_youtube),
    MediaFilter(Addons, Res.string.media_addons),
    MediaFilter(Saved, Res.string.media_saved),
    MediaFilter(Playlists, Res.string.media_playlists),
    MediaFilter(Cloud, Res.string.media_cloud),
    MediaFilter(Phone, Res.string.media_on_phone),
    MediaFilter(Concerts, Res.string.media_concerts),
    MediaFilter("pop", Res.string.media_genre_pop, "Pop"),
    MediaFilter("rock", Res.string.media_genre_rock, "Rock"),
    MediaFilter("hiphop", Res.string.media_genre_hiphop, "Hip-Hop/Rap"),
    MediaFilter("electronic", Res.string.media_genre_electronic, "Electronic"),
    MediaFilter("rnb", Res.string.media_genre_rnb, "R&B/Soul"),
    MediaFilter("house", Res.string.media_genre_house, "House"),
    MediaFilter("lofi", Res.string.media_genre_lofi, "Lo-Fi"),
    MediaFilter("ambient", Res.string.media_genre_ambient, "Ambient"),
    MediaFilter("jazz", Res.string.media_genre_jazz, "Jazz"),
    MediaFilter("classical", Res.string.media_genre_classical, "Classical"),
)

private val Genres = MusicFilters.filter { it.term != null }

private val BookFilters = listOf(
    MediaFilter(Popular, Res.string.media_popular),
    MediaFilter(Addons, Res.string.media_addons),
    MediaFilter(Saved, Res.string.media_saved),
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

/** Music, YouTube, live streams and audiobooks behind one tab, with a switch between them. */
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
        val layout = MediaLayout(maxWidth, rememberFoldGridState(maxWidth, foldGridColumns(maxWidth, minColumns = 2)))
        val content = when (library.section) {
            MediaSection.Music -> musicSection(library, layout, onOpen, onVideoSite, onConnectCloud)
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
                    if (layout.twoColumns) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MediaSection.entries.forEach { section(it) } }
                }
            }
            if (!layout.twoColumns) item(key = "sections") { ChipRow { items(MediaSection.entries) { section(it) } } }
            content()
        }
    }
}

private val MediaSection.label: StringResource
    get() = when (this) {
        MediaSection.Music -> Res.string.media_music
        MediaSection.YouTube -> Res.string.media_youtube
        MediaSection.Streams -> Res.string.media_streams
        MediaSection.Audiobooks -> Res.string.media_audiobooks
    }

/** Where the rows of a list break: two songs side by side on a wide window, and covers clear of the hinge. */
internal class MediaLayout(val width: Dp, val grid: FoldGridState) {
    val twoColumns: Boolean get() = width >= 600.dp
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
    adding?.let { AddToPlaylistSheet(it, onDismiss = { adding = null }) }
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val phone = rememberPhoneAudio()
    val words = query.trim()
    val shelf = rememberCloudShelf(AudioKind.Music, library)
    val connected = rememberCloudConnected()
    val filterKey = chosen ?: startFilter(connected, shelf, words)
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
        Concerts, Cloud, Playlists, Addons -> Load.Ready(emptyList())
        OnYouTube -> {
            val genreWords = stringResource(Res.string.media_youtube_songs_of, stringResource(Genres.first { it.key == genre }.label))
            rememberLoad("youtube" to words.ifEmpty { genreWords }, settle = words.isNotEmpty()) {
                val pasted = YouTube.videoId(words)
                if (pasted == null) MediaCatalog.youTube(words.ifEmpty { genreWords }) else listOf(youTubeSong(pasted, words))
            }
        }
        else -> rememberLoad("songs" to (words to filter.term.takeIf { words.isEmpty() }), settle = words.isNotEmpty()) {
            MediaCatalog.songs(words, filter.term)
        }
    }
    val concerts: Load<AudioCollection> = when (filterKey) {
        Concerts -> rememberLoad("concerts" to words, settle = words.isNotEmpty()) { MediaCatalog.concerts(words) }
        else -> Load.Ready(if (filterKey == Saved) library.collections.filter { it.kind == AudioKind.Music && it.matches(words) } else emptyList())
    }
    val fromYouTube = if (words.isNotEmpty() && filter.isWeb) rememberLoad("youtube" to words, settle = true) { MediaCatalog.youTube(words) } else null
    val addons = library.addons.filter { !it.books }
    val found = if (filterKey == Addons || words.isNotEmpty() && filter.isWeb) rememberAddonFinds(addons, words) else emptyList()
    val addonList = rememberAddonList(addons)
    return {
        item(key = "music-search") {
            SearchField(
                query,
                { query = it },
                stringResource(if (filterKey == Concerts) Res.string.media_search_concerts else Res.string.media_search_songs),
            )
        }
        item(key = "music-filters") { Filters(MusicFilters.cloudFirst(connected), filterKey, onSelect = { chosen = it }) }
        val finds = { addonFinds(found, words, songs = { key, list -> songs(list, layout, library, playing, key) { adding = it } }, covers = { key, list -> covers(list, layout, library, onOpen, key) }) }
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
            filterKey == Concerts -> {
                item(key = "concerts-source") { SourceNote(stringResource(Res.string.media_concerts_source)) }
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
                if (filterKey != Phone) item(key = "songs-source") { SourceNote(stringResource(Res.string.media_music_source)) }
                val empty = if (filterKey == Phone && words.isEmpty()) Res.string.media_empty_phone_music else Res.string.media_empty_search
                loaded(songs, empty) { list -> songs(list, layout, library, playing) { adding = it } }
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
        Cloud, Addons -> Load.Ready(emptyList())
        Saved -> Load.Ready(library.collections.filter { it.kind == AudioKind.Book && it.matches(words) })
        Phone -> rememberPhoneBooks(phone, words)
        else -> rememberLoad("books" to (words to filter.term), settle = words.isNotEmpty()) { MediaCatalog.books(words, filter.term) }
    }
    val addons = library.addons.filter { it.books }
    val found = if (filterKey == Addons || words.isNotEmpty() && filter.isWeb) rememberAddonFinds(addons, words) else emptyList()
    val addonList = rememberAddonList(addons)
    val playing = playingId()
    return {
        item(key = "books-search") { SearchField(query, { query = it }, stringResource(Res.string.media_search_books)) }
        item(key = "books-filters") { Filters(BookFilters.cloudFirst(connected), filterKey, onSelect = { chosen = it }) }
        if (words.isEmpty() && filterKey == Popular && library.books.isNotEmpty()) {
            item(key = "books-continue") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle(stringResource(Res.string.media_continue_listening))
                    ChipRow(spacing = 12.dp) {
                        items(library.books, key = { it.book.id }) { ContinueCard(it, onClick = { onOpen(it.book) }) }
                    }
                }
            }
        }
        own?.let { mine ->
            item(key = "own-title") { SectionTitle(stringResource(Res.string.media_cloud)) }
            covers(mine.collections, layout, library, onOpen, "own")
        }
        addonFinds(found, words, songs = { key, list -> songs(list, layout, library, playing, key, onAdd = null) }, covers = { key, list -> covers(list, layout, library, onOpen, key) })
        if (filterKey == Addons) {
            addonList()
        } else if (filterKey == Phone && !phone.allowed) {
            item(key = "books-allow") { PhoneQuestion(phone.ask) }
        } else if (cloud != null) {
            cloudShelf(cloud, words, library, Res.string.media_empty_cloud_books, onConnectCloud) { books, _ -> covers(books, layout, library, onOpen) }
        } else {
            if (filterKey != Phone && filterKey != Saved) item(key = "books-source") { SourceNote(stringResource(Res.string.media_books_source)) }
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

/** The id of the song that is open in the player. */
@Composable
internal fun playingId(): String? = AudioPlayer.state.collectAsStateWithLifecycle().value?.track?.id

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
    items((songs.size + perRow - 1) / perRow, key = { "song|$group|${songs[it * perRow].id}" }) { row ->
        val cells = @Composable {
            for (index in row * perRow until minOf((row + 1) * perRow, songs.size)) {
                val song = songs[index]
                TrackRow(
                    track = song,
                    playing = song.id == playing,
                    saved = library.hasSong(song.id),
                    onSave = { MediaRepository.toggle(song) },
                    onAddToPlaylist = onAdd?.let { { it(song) } },
                    onClick = { playSongs(AudioQueue(songs), index, onVideo) },
                )
            }
        }
        if (layout.twoColumns) TwoColumns(layout.grid, cells) else cells()
    }
}

private fun LazyListScope.covers(items: List<AudioCollection>, layout: MediaLayout, library: MediaLibrary, onOpen: (AudioCollection) -> Unit, group: String = "") {
    val columns = layout.grid.columns
    items((items.size + columns - 1) / columns, key = { "cover|$group|${items[it * columns].id}" }) { row ->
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
