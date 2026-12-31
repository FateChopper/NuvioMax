package com.nuvio.app.features.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The catalogues, with what they answered lately, so going back and forth asks nothing twice. */
internal object MediaCatalog {
    var archive = ArchiveCatalog()
    var discovery = DiscoveryCatalog()
    var audius = AudiusCatalog()
    var addons = EclipseAddons()
    var openverse = OpenverseCatalog()
    var openAudio = OpenAudioCatalog()
    var wolneLektury = WolneLekturyCatalog()
    var apple = AppleCatalog()
    var feeds = PodcastFeeds()
    var radio = RadioCatalog()
    var lyrics = LyricsCatalog()
    private val guard = SynchronizedObject()
    private var generation = 0L
    private val answers = LinkedHashMap<String, Pair<TimeMark, List<*>>>()

    suspend fun songs(query: String, genre: String?): List<AudioTrack> = remembered("songs|$genre|$query") {
        if (query.isBlank()) audius.trending(genre) else audius.search(query)
    }

    /** The songs of every free source at once. [onMissed] is called when one of them didn't answer within [patience]. */
    suspend fun freeSongs(words: String, patience: Duration, onMissed: () -> Unit): List<AudioTrack> =
        askAll({ openAudioSongs(words) }, { openverseSongs(words) }, { songs(words, null) }, patience = patience, onMissed = onMissed).flatten()

    suspend fun openAudioSongs(words: String): List<AudioTrack> = remembered("open-audio|$words") { openAudio.songs(words) }

    suspend fun openverseSongs(words: String): List<AudioTrack> = remembered("openverse|$words") { openverse.songs(words) }

    /** As [freeSongs], without the one that only answers now and then. */
    suspend fun openSongs(words: String, patience: Duration, onMissed: () -> Unit): List<AudioTrack> =
        askAll({ openAudioSongs(words) }, { songs(words, null) }, patience = patience, onMissed = onMissed).flatten()

    /** Every album and concert of the Internet Archive that may be shared. */
    suspend fun archiveAlbums(words: String, lossless: Boolean): List<AudioCollection> = remembered("archive-albums|$lossless|$words") { archive.albums(words, lossless) }

    /** Its whole list comes as one, so it is searched here. */
    suspend fun polishBooks(query: String): List<AudioCollection> {
        val all = remembered("wolne") { withContext(Dispatchers.Default) { wolneLektury.books() } }
        val asked = words(query)
        return withContext(Dispatchers.Default) { all.filter { book -> (words(book.title) + words(book.creator)).let { name -> asked.all { word -> name.any { it.startsWith(word) } } } } }
    }

    /** A single one, as it is one answer. */
    suspend fun catalog(words: String): List<CatalogFinds> = remembered("catalog|$words") { listOf(apple.search(words)) }

    suspend fun topSongs(genre: String?): List<AudioTrack> = remembered("top-songs|$genre") { if (genre == null) apple.topSongs() else apple.topSongs(genre) }

    suspend fun topAlbums(): List<AudioCollection> = remembered("top-albums") { apple.topAlbums() }

    suspend fun podcasts(words: String): List<AudioCollection> = remembered("podcasts|$words") { if (words.isEmpty()) apple.topPodcasts() else apple.podcasts(words) }

    suspend fun catalogBooks(words: String): List<AudioCollection> = remembered("catalog-books|$words") { if (words.isEmpty()) apple.topBooks() else apple.books(words) }

    /** The albums of an artist; nothing for anything else. */
    suspend fun albums(collection: AudioCollection): List<AudioCollection> =
        if (!collection.id.startsWith(AppleCatalog.ArtistPrefix)) emptyList() else remembered("albums|${collection.id}") { apple.albumsOf(collection) }

    suspend fun concerts(query: String, lossless: Boolean = false): List<AudioCollection> = remembered("concerts|$lossless|$query") { archive.concerts(query, lossless) }

    suspend fun freeAlbums(query: String, lossless: Boolean = false, subject: String? = null): List<AudioCollection> =
        remembered("free-albums|$lossless|$subject|$query") { archive.freeAlbums(query, lossless, subject) }

    suspend fun stations(words: String): List<AudioTrack> = remembered("radio|$words") { radio.stations(words) }

    /** The words of [song], or nothing. */
    suspend fun lyrics(song: AudioTrack): List<Lyrics> =
        if (!LyricsCatalog.canAsk(song)) emptyList() else remembered("lyrics|${song.id}") { listOfNotNull(lyrics.of(song)) }

    suspend fun books(query: String, subject: String?): List<AudioCollection> =
        remembered("books|$subject|$query") { archive.books(query, subject) }

    /** The settings are part of what is asked, so a change of them asks anew. */
    suspend fun search(addon: MusicAddon, words: String): List<AddonResults> = remembered("addon|$addon|$words") { listOf(addons.search(addon, words)) }

    suspend fun shelf(addon: MusicAddon, shelf: AddonShelf): List<AddonResults> = remembered("shelf|$addon|${shelf.id}") { listOf(addons.shelf(addon, shelf)) }

    /** The page of the artist called [name]; null when there is none, or no connection. */
    suspend fun artist(name: String): AudioCollection? = try {
        val wanted = words(name)
        catalog(name).first().artists.firstOrNull { words(it.title) == wanted }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    suspend fun tracks(collection: AudioCollection): List<AudioTrack> {
        val lossless = MediaRepository.library.value.let { it.lossless || it.losslessOnly }
        return when {
            collection.id.startsWith(CloudAudio.IdPrefix) -> CloudAudio.tracks(collection.id)
            // Not kept, as the user may have put it in their cloud a moment ago.
            collection.id.startsWith(AppleCatalog.BookPrefix) -> BookFinder.chapters(collection)
            collection.id.startsWith(P2pAudio.IdPrefix) -> P2pAudio.tracks(collection)
            else -> remembered("tracks|${collection.id}|$lossless") { webTracks(collection, lossless) }
        }
    }

    private suspend fun webTracks(collection: AudioCollection, lossless: Boolean): List<AudioTrack> = when {
        collection.id.startsWith(DiscoveryCatalog.IdPrefix) -> discovery.tracks(collection, lossless)
        collection.id.startsWith(WolneLekturyCatalog.IdPrefix) -> wolneLektury.chapters(collection)
        collection.id.startsWith(EclipseAddons.IdPrefix) -> addons.tracks(collection)
        collection.id.startsWith(AppleCatalog.PodcastPrefix) -> feeds.episodes(collection, checkNotNull(apple.feedOf(collection)) { "The podcast has no feed" })
        collection.id.startsWith(AppleCatalog.AlbumPrefix) || collection.id.startsWith(AppleCatalog.ArtistPrefix) -> apple.songs(collection)
        else -> archive.tracks(collection, lossless)
    }

    fun forget() {
        synchronized(guard) {
            generation++
            answers.clear()
        }
        discovery.forget()
        addons.forget()
        MusicSources.clear()
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> remembered(key: String, load: suspend () -> List<T>): List<T> {
        val atStart = synchronized(guard) {
            answers[key]?.let { (time, answer) -> if (time.elapsedNow() < 30.minutes) return answer as List<T> }
            generation
        }
        val answer = load()
        synchronized(guard) {
            if (atStart == generation) {
                answers.remove(key)
                answers[key] = TimeSource.Monotonic.markNow() to answer
                if (answers.size > MaxAnswers) answers.remove(answers.keys.first())
            }
        }
        return answer
    }

    private const val MaxAnswers = 80
}

internal sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val items: List<T>) : Load<T>
    data class Failed(val retry: () -> Unit) : Load<Nothing>
}

/** What [load] gives for [key]. With [settle], it waits until [key] has stood still, as when it is being typed. */
@Composable
internal fun <T> rememberLoad(key: Any?, settle: Boolean = false, load: suspend () -> List<T>): Load<T> {
    var attempt by remember(key) { mutableIntStateOf(0) }
    var result by remember(key) { mutableStateOf<Load<T>>(Load.Loading) }
    LaunchedEffect(key, attempt) {
        if (settle) delay(TypingMs)
        result = try {
            Load.Ready(load())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Load.Failed {
                result = Load.Loading
                attempt++
            }
        }
    }
    return result
}

private const val TypingMs = 450L
