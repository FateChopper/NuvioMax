package com.nuvio.app.features.media

import com.nuvio.app.features.addons.httpRequestRaw
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** What a search of the catalogue finds. Artists open as a list of their best-known songs. */
internal data class CatalogFinds(val songs: List<AudioTrack>, val artists: List<AudioCollection>, val albums: List<AudioCollection>)

/**
 * Apple's public catalogue of songs, podcasts and audiobooks. It says what there is, needs no account or key, and plays
 * nothing: [SongFinder] looks for a song, [BookFinder] for a book, and a podcast comes from its own maker.
 */
internal class AppleCatalog(private val fetch: suspend (url: String) -> String = ::getText) {
    suspend fun search(words: String): CatalogFinds = coroutineScope {
        // The songs matter most. Without the rest they still make a page.
        val artists = async { orNone { found(words, "entity=musicArtist", FewResults).mapNotNull(::artist) } }
        val albums = async { orNone { found(words, "entity=album", MoreResults).mapNotNull(::album) } }
        val songs = found(words, "entity=song", MoreResults).mapNotNull(::song).distinctBy { it.id }
        CatalogFinds(songs, artists.await(), albums.await())
    }

    suspend fun podcasts(words: String): List<AudioCollection> = found(words, "entity=podcast", MoreResults).mapNotNull(::podcast)

    suspend fun books(words: String): List<AudioCollection> = found(words, "media=audiobook", MoreResults).mapNotNull(::book)

    suspend fun topSongs(): List<AudioTrack> = chart("music/most-played", "songs").mapNotNull { entry ->
        catalogSong(entry.text("id"), entry.text("name"), entry.text("artistName"), entry.cover())
    }

    suspend fun topAlbums(): List<AudioCollection> = chart("music/most-played", "albums").mapNotNull { it.charted(AlbumPrefix, AudioKind.Music) }

    suspend fun topPodcasts(): List<AudioCollection> = chart("podcasts/top", "podcasts").mapNotNull { it.charted(PodcastPrefix, AudioKind.Podcast) }

    suspend fun topBooks(): List<AudioCollection> = chart("audio-books/top", "audio-books").mapNotNull { it.charted(BookPrefix, AudioKind.Book) }

    /** The best-selling songs of a genre, by the number Apple gives it. */
    suspend fun topSongs(genre: String): List<AudioTrack> {
        val feed = Json.parseToJsonElement(fetch("$Store/$Country/rss/topsongs/limit=$ChartLength/genre=$genre/json")).jsonObject["feed"] as? JsonObject
        return feed.objects("entry").mapNotNull { entry ->
            catalogSong(
                id = ((entry["id"] as? JsonObject)?.get("attributes") as? JsonObject)?.text("im:id"),
                title = entry.label("im:name"),
                artist = entry.label("im:artist"),
                cover = entry.objects("im:image").lastOrNull()?.text("label")?.large(),
            )
        }.distinctBy { it.id }
    }

    /** The songs of an album in their order, or the best known of an artist. */
    suspend fun songs(collection: AudioCollection): List<AudioTrack> {
        val rows = lookUp(collection.id.substringAfterLast(':'), "entity=song&limit=200").filter { it.text("wrapperType") == "track" }
        val ordered = if (!collection.id.startsWith(AlbumPrefix)) rows else rows.sortedBy { (it.number("discNumber") ?: 1) * 1000 + (it.number("trackNumber") ?: 0) }
        return ordered.mapNotNull(::song).distinctBy { it.id }
    }

    suspend fun albumsOf(artist: AudioCollection): List<AudioCollection> = lookUp(artist.id.substringAfterLast(':'), "entity=album&limit=60").mapNotNull(::album)

    /** Where the maker of a podcast publishes its episodes. */
    suspend fun feedOf(podcast: AudioCollection): String? = lookUp(podcast.id.substringAfterLast(':'), "entity=podcast").firstNotNullOfOrNull { it.text("feedUrl") }

    private suspend fun found(words: String, what: String, limit: Int) = results("$Store/search?term=${words.trim().encodeURLParameter()}&country=$Country&$what&limit=$limit")

    private suspend fun lookUp(id: String, what: String) = results("$Store/lookup?id=${id.encodeURLParameter()}&country=$Country&$what")

    private suspend fun results(url: String) = Json.parseToJsonElement(fetch(url)).jsonObject.objects("results")

    private suspend fun chart(name: String, what: String): List<JsonObject> {
        val answer = Json.parseToJsonElement(fetch("$Charts/api/v2/$Country/$name/$ChartLength/${what.encodeURLPathPart()}.json")).jsonObject
        return (answer["feed"] as? JsonObject).objects("results")
    }

    private fun song(row: JsonObject): AudioTrack? = catalogSong(row.text("trackId"), row.text("trackName"), row.text("artistName"), row.cover(), row.number("trackTimeMillis") ?: 0)
        .takeIf { row.text("kind") == "song" }

    private fun album(row: JsonObject): AudioCollection? {
        if (row.text("wrapperType") != "collection") return null
        return row.collection(AlbumPrefix, "collectionId", "collectionName", AudioKind.Music)
    }

    private fun artist(row: JsonObject): AudioCollection? =
        if (row.text("wrapperType") == "artist") row.collection(ArtistPrefix, "artistId", "artistName", AudioKind.Music)?.copy(creator = "") else null

    private fun podcast(row: JsonObject) = row.collection(PodcastPrefix, "collectionId", "collectionName", AudioKind.Podcast)

    private fun book(row: JsonObject): AudioCollection? =
        if (row.text("wrapperType") == "audiobook") row.collection(BookPrefix, "collectionId", "collectionName", AudioKind.Book) else null

    private fun JsonObject.collection(prefix: String, id: String, title: String, kind: AudioKind): AudioCollection? =
        AudioCollection(prefix + (text(id) ?: return null), kind, text(title)?.plainTitle(kind) ?: return null, text("artistName").orEmpty(), cover())

    private fun JsonObject.charted(prefix: String, kind: AudioKind) = collection(prefix, "id", "name", kind)

    private suspend fun <T> orNone(load: suspend () -> List<T>): List<T> = try {
        load()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }

    companion object {
        const val AlbumPrefix = "apple:album:"
        const val ArtistPrefix = "apple:artist:"
        const val PodcastPrefix = "apple:podcast:"
        const val BookPrefix = "apple:book:"
        private const val Store = "https://itunes.apple.com"
        private const val Charts = "https://rss.marketingtools.apple.com"

        /** The largest of Apple's catalogues, which differ only a little. */
        private const val Country = "us"
        private const val ChartLength = 50
        private const val MoreResults = 40
        private const val FewResults = 4
    }
}

private const val CatalogSongPrefix = "apple:song:"

/** The address of a song that is only known by name. It holds all that is needed to look for it. */
internal const val CatalogSongScheme = "nuvio-find"

internal fun catalogSong(id: String?, title: String?, artist: String?, cover: String? = null, durationMs: Long = 0): AudioTrack? {
    if (id == null || title == null) return null
    val address = listOf(title, artist.orEmpty(), durationMs.toString()).joinToString("/") { it.encodeURLPathPart() }
    return AudioTrack(CatalogSongPrefix + id, title, artist.orEmpty(), "$CatalogSongScheme://$address", cover, durationMs)
}

internal val AudioTrack.isCatalogSong: Boolean get() = id.startsWith(CatalogSongPrefix)

/** "(Unabridged)" is true of nearly every audiobook. */
private fun String.plainTitle(kind: AudioKind) = if (kind == AudioKind.Book) removeSuffix(" (Unabridged)") else this

private fun JsonObject.cover() = text("artworkUrl100")?.large()

/** Apple makes a picture in any size its address asks for. */
private fun String.large() = replace(PictureSize, "/600x600bb.")

private val PictureSize = Regex("/\\d+x\\d+bb\\.")

private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)

private fun JsonObject.number(name: String): Long? = text(name)?.toLongOrNull()

private fun JsonObject.label(name: String): String? = (this[name] as? JsonObject)?.text("label")

/** The charts write a list of one as the thing itself. */
private fun JsonObject?.objects(name: String): List<JsonObject> = when (val value = this?.get(name)) {
    is JsonArray -> value.filterIsInstance<JsonObject>()
    is JsonObject -> listOf(value)
    else -> emptyList()
}

private suspend fun getText(url: String): String {
    repeat(2) {
        val answer = httpRequestRaw("GET", url, mapOf("Accept" to "application/json"), "", maxResponseBodyBytes = 4 * 1024 * 1024)
        if (answer.status in 200..299) return answer.body
        // Too many questions in a minute are turned away for a moment.
        if (answer.status != 403 && answer.status != 429 || it == 1) error("The catalogue answered ${answer.status}")
        delay(2_500)
    }
    error("The catalogue does not answer")
}
