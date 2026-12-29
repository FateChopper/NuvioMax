package com.nuvio.app.features.media

import com.nuvio.app.features.addons.httpGetText
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * The Internet Archive: LibriVox's public domain audiobooks, and the Live Music Archive's concerts, which their bands
 * allow to be shared. Neither needs an account or a key.
 */
internal class ArchiveCatalog(
    private val site: String = "https://archive.org",
    private val fetch: suspend (url: String) -> String = ::httpGetText,
) {
    /** Books of [subject] (all when null) that match [query], the most listened to first. */
    suspend fun books(query: String = "", subject: String? = null): List<AudioCollection> = search(
        kind = AudioKind.Book,
        clauses = listOf("collection:librivoxaudio", "mediatype:audio") + listOfNotNull(subject?.let { "subject:\"$it\"" }) + words(query),
        sort = if (query.isBlank()) "month desc" else "downloads desc",
    )

    suspend fun concerts(query: String = "", lossless: Boolean = false): List<AudioCollection> = search(
        kind = AudioKind.Music,
        clauses = listOf("collection:etree", "mediatype:etree") + playable(lossless) + words(query),
        sort = if (query.isBlank()) "week desc" else "downloads desc",
    )

    /** Albums that may be shared: from small labels and the Free Music Archive under a licence that says so, from Jamendo, and the classics Musopen set free. */
    suspend fun freeAlbums(query: String = "", lossless: Boolean = false, subject: String? = null): List<AudioCollection> = search(
        kind = AudioKind.Music,
        clauses = listOf(FreeAlbums, playable(lossless)) + listOfNotNull(subject?.let { "subject:\"$it\"" }) + words(query),
        sort = if (query.isBlank()) "week desc" else "downloads desc",
    )

    /** All of the music here that matches [query], concerts too, in one question. */
    suspend fun albums(query: String, lossless: Boolean = false): List<AudioCollection> = search(
        kind = AudioKind.Music,
        clauses = listOf("($FreeAlbums OR collection:etree)", playable(lossless)) + words(query),
        sort = "downloads desc",
    )

    suspend fun tracks(collection: AudioCollection, lossless: Boolean = true): List<AudioTrack> = archiveTracks(files(collection.id), collection, site, lossless)

    /** The torrent the archive itself makes and shares of the item [id]; null when it has none. */
    suspend fun magnet(id: String): String? {
        val hash = files(id).firstOrNull { it.text("format") == "Archive BitTorrent" }?.text("btih") ?: return null
        val trackers = listOf("bt1", "bt2").joinToString("") { "&tr=" + "http://$it.archive.org:6969/announce".encodeURLParameter() }
        return "magnet:?xt=urn:btih:$hash&dn=${id.encodeURLParameter()}$trackers&ws=${"$site/download/".encodeURLParameter()}"
    }

    private suspend fun files(id: String): List<JsonObject> =
        (Json.parseToJsonElement(fetch("$site/metadata/${id.encodeURLPathPart()}/files")).jsonObject["result"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private suspend fun search(kind: AudioKind, clauses: List<String>, sort: String): List<AudioCollection> {
        val query = clauses.joinToString(" AND ").encodeURLParameter()
        val fields = listOf("identifier", "title", "creator", "runtime", "format").joinToString("") { "&fl%5B%5D=$it" }
        val answer = fetch("$site/advancedsearch.php?q=$query$fields&sort%5B%5D=${sort.encodeURLParameter()}&rows=$Rows&output=json")
        return Json.parseToJsonElement(answer).jsonObject["response"]?.jsonObject?.get("docs")?.jsonArray.orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { doc ->
                val id = doc.text("identifier") ?: return@mapNotNull null
                val name = doc.text("title") ?: return@mapNotNull null
                val maker = doc.text("creator")
                // Jamendo's albums carry their maker in the title only.
                val parts = if (maker == null && kind == AudioKind.Music) name.split(" - ", limit = 2) else listOf(name)
                AudioCollection(
                    id = id,
                    kind = kind,
                    title = parts.last().trim(),
                    creator = maker ?: parts.dropLast(1).firstOrNull()?.trim().orEmpty(),
                    artworkUrl = "$site/services/img/${id.encodeURLPathPart()}",
                    durationMs = mediaDurationMs(doc.text("runtime")),
                    lossless = (doc["format"] as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.contentOrNull in LosslessFormats },
                )
            }
            .distinctBy { it.id }
    }

    /** Every word must be in the title or the name of its maker. Signs that mean something in a query are left out. */
    private fun words(query: String): List<String> = query.split(Regex("[^\\p{L}\\p{N}]+")).filter(String::isNotEmpty)
        // Quoted, so that "and" and "not" are words too.
        .map { "(title:\"$it\" OR creator:\"$it\")" }

    private companion object {
        const val Rows = 60
        const val FreeAlbums = "(((collection:netlabels OR collection:freemusicarchive) AND licenseurl:*creativecommons*) OR collection:jamendo-albums OR collection:musopen OR identifier:MusopenCollectionAsFlac)"

        /** Leaves out what is only a folder of others, and the few in formats that no phone plays. */
        fun playable(lossless: Boolean) = if (lossless) "(format:Flac OR format:\"24bit Flac\")" else "(format:\"VBR MP3\" OR format:Flac OR format:\"24bit Flac\" OR format:\"Ogg Vorbis\")"
    }
}

/** One playable file for each recording in [files], in the order of the recording: the [lossless] one where there is one, if that is wanted. */
internal fun archiveTracks(files: List<JsonObject>, collection: AudioCollection, site: String, lossless: Boolean = true): List<AudioTrack> {
    val formats = if (lossless) LosslessFormats + SmallFormats else SmallFormats + LosslessFormats
    val originals = files.associateBy { it.text("name") }
    val recordings = files
        .filter { it.text("private") != "true" && it.text("format") in formats }
        .groupBy { it.text("original") ?: it.text("name").orEmpty() }
        .mapNotNull { (original, versions) ->
            val file = versions.minBy { formats.indexOf(it.text("format")) }
            val name = file.text("name") ?: return@mapNotNull null
            val number = (file.text("track") ?: originals[original]?.text("track"))?.substringBefore('/')?.trim()?.toIntOrNull()
            number to AudioTrack(
                // The same whichever version plays, so that a saved song stays saved.
                id = "${collection.id}/${versions.minBy { (SmallFormats + LosslessFormats).indexOf(it.text("format")) }.text("name")}",
                title = (file.text("title") ?: originals[original]?.text("title"))?.withoutNumber() ?: name.substringAfterLast('/').substringBeforeLast('.'),
                artist = collection.creator,
                url = "$site/download/${collection.id.encodeURLPathPart()}/${name.split('/').joinToString("/") { it.encodeURLPathPart() }}",
                artworkUrl = collection.artworkUrl,
                durationMs = mediaDurationMs(file.text("length") ?: versions.firstNotNullOfOrNull { it.text("length") }),
                lossless = file.text("format") in LosslessFormats,
            )
        }
    // Numbers that start over with each disc say nothing about the whole; file names then do.
    val numbers = recordings.mapNotNull { it.first }
    val numbered = numbers.size == recordings.size && numbers.toSet().size == numbers.size
    return (if (numbered) recordings.sortedBy { it.first } else recordings.sortedBy { it.second.id }).map { it.second }
}

/** The list numbers its rows, so "01 - The Tower" is only "The Tower". */
private fun String.withoutNumber() = replace(LeadingNumber, "").ifEmpty { this }

private val LeadingNumber = Regex("^\\d{1,3}\\s*[-–:]\\s+")

/** Best first. What is in 24 bits takes three times the room and sounds the same. */
private val LosslessFormats = listOf("Flac", "24bit Flac", "WAVE")

/** Best first. */
private val SmallFormats = listOf("VBR MP3", "128Kbps MP3", "MP3", "64Kbps MP3", "Ogg Vorbis")

/** The archive writes a field with several values as a list. */
private fun JsonObject.text(name: String): String? = when (val value: JsonElement? = this[name]) {
    is JsonPrimitive -> value.contentOrNull
    is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(", ")
    else -> null
}?.trim()?.takeIf(String::isNotEmpty)
