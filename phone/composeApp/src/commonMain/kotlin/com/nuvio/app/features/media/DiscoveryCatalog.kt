package com.nuvio.app.features.media

import com.nuvio.app.features.addons.httpRequestRaw
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Music releases explicitly marked CC0 or public domain. Browsing reads metadata only. */
internal class DiscoveryCatalog(private val fetch: suspend (String) -> String = ::discoveryMetadata) {
    private class Session {
        val pages = Answers<List<AudioCollection>>(16)
        val releases = Answers<Release>(8)
    }

    private val session = MutableStateFlow(Session())
    private val requests = Semaphore(3)

    fun forget() { session.value = Session() }

    suspend fun albums(query: String = "", lossless: Boolean = false): List<AudioCollection> =
        search(session.value, terms(query), lossless)

    /** Show the albums independently. Only expand the first few for immediate play from search. */
    suspend fun songs(query: String, lossless: Boolean = false): List<AudioTrack> = coroutineScope {
        val owner = session.value
        val words = terms(query)
        val albums = search(owner, words, lossless)
        val groups = albums.take(3).map { album ->
            async(Dispatchers.Default) {
                try {
                    val release = release(owner, album.id.removePrefix(IdPrefix))
                    // A release can be named after one song. Its other tracks must match on
                    // their own, even when the artist also appears in the query.
                    release.best.asSequence().filter { track ->
                        (!lossless || track.lossless) && words.all {
                            track.title.contains(it, ignoreCase = true) || track.artist.contains(it, ignoreCase = true)
                        }
                    }.take(12).toList()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }.awaitAll()
        // Keep a large compilation from pushing the other artists off the first screen.
        buildList {
            repeat(groups.maxOfOrNull { it.size } ?: 0) { i ->
                for (group in groups) group.getOrNull(i)?.let { add(it) }
            }
        }
    }

    suspend fun tracks(collection: AudioCollection, lossless: Boolean = true): List<AudioTrack> {
        if (collection.kind != AudioKind.Music || !collection.id.startsWith(IdPrefix)) return emptyList()
        val id = collection.id.removePrefix(IdPrefix).takeIf(Identifier::matches) ?: return emptyList()
        val release = release(session.value, id)
        return if (lossless) release.best else release.compact
    }

    /**
     * TorBox needs a direct mirror URL. A saved track or playlist can outlive a license or a mirror.
     * Only resolve a file present in recent, validated metadata, never a URL supplied by an add-on.
     */
    suspend fun cacheUrl(track: AudioTrack): String? {
        if (!canCache(track)) return null
        val path = track.url.removePrefix(Downloads)
        val id = path.substringBefore('/')
        val release = release(session.value, id)
        val mirror = release.mirror ?: return null
        if (release.best.none { it.url == track.url } && release.compact.none { it.url == track.url }) return null
        return "$mirror/${path.substringAfter('/')}"
    }

    private suspend fun search(owner: Session, words: List<String>, lossless: Boolean): List<AudioCollection> {
        val clauses = listOf("mediatype:audio", Music, "licenseurl:*publicdomain*", "NOT access-restricted-item:true",
            if (lossless) Lossless else "($Lossless OR format:MP3 OR format:\"VBR MP3\" OR format:\"Ogg Vorbis\")") +
            words.map { "(title:\"$it\" OR creator:\"$it\" OR subject:\"$it\" OR description:\"$it\")" }
        val query = clauses.joinToString(" AND ").encodeURLParameter()
        val order = if (words.isEmpty()) "week" else "downloads"
        return owner.pages.get(query) {
            val result = load("https://archive.org/advancedsearch.php?q=$query&fl%5B%5D=$Fields&sort%5B%5D=$order%20desc&rows=36&output=json")
            val docs = (result["response"] as? JsonObject)?.get("docs") as? JsonArray ?: error("No discovery results page")
            docs.asSequence().filterIsInstance<JsonObject>().mapNotNull { item ->
                val id = item.text("identifier")?.takeIf(Identifier::matches) ?: return@mapNotNull null
                if (!item.openMusic(id)) return@mapNotNull null
                val formats = item.valuesOf("format")
                val losslessAvailable = formats.any { it in LosslessFormats }
                if (lossless && !losslessAvailable) return@mapNotNull null
                AudioCollection(
                    id = IdPrefix + id, kind = AudioKind.Music,
                    title = item.text("title") ?: return@mapNotNull null,
                    creator = item.text("creator").orEmpty(), artworkUrl = cover(id),
                    durationMs = mediaDurationMs(item.text("runtime")), lossless = losslessAvailable,
                )
            }.distinctBy { it.id }.take(36).toList()
        }
    }

    private suspend fun release(owner: Session, id: String): Release = owner.releases.get(id) {
        val body = load("https://archive.org/metadata/$id")
        val item = body["metadata"] as? JsonObject ?: error("Missing release metadata")
        if (body.restricted() || !item.openMusic(id)) return@get Release()
        val host = listOf("server", "d1", "d2").firstNotNullOfOrNull { body.text(it)?.takeIf(Mirror::matches) }
        val dir = body.text("dir")?.takeIf { it.endsWith("/items/$id") && Shard.matches(it.substringBefore("/items/")) }
        val mirror = if (host != null && dir != null) "https://$host$dir" else null
        val files = body["files"] as? JsonArray ?: error("Missing release files")
        val originals = files.asSequence().filterIsInstance<JsonObject>().associateBy { it.text("name") }
        val versions = originals.values.asSequence().filter { it.playable() }
            .groupBy { it.text("original") ?: it.text("name")!! }
        val songs = versions.mapNotNull { (name, copies) ->
            val source = originals[name] ?: return@mapNotNull null
            if (source.restricted() || !source.allowedLicenseIfPresent()) return@mapNotNull null
            val length = mediaDurationMs(source.text("length") ?: copies.firstNotNullOfOrNull { it.text("length") })
            val artist = source.text("artist") ?: source.text("creator") ?: item.text("creator").orEmpty()
            val title = source.text("title") ?: copies.firstNotNullOfOrNull { it.text("title") }
                ?: name.substringAfterLast('/').substringBeforeLast('.')
            val number = source.text("track")?.substringBefore('/')?.toIntOrNull()
            val tracks = copies.map { file ->
                val path = "$id/" + file.text("name")!!.split('/').joinToString("/") { it.encodeURLPathPart() }
                val format = file.text("format")
                AudioTrack(
                    id = IdPrefix + path, title = title, artist = artist,
                    url = Downloads + path, artworkUrl = cover(id), durationMs = length,
                    mayKeep = true, lossless = format in LosslessFormats,
                    audioFormat = if (format == "Apple Lossless Audio") "ALAC" else path.substringAfterLast('.').uppercase(),
                    bitDepth = if (format == "24bit Flac") 24 else file.positiveInt("bits_per_sample", 64),
                    sampleRateHz = file.positiveInt("sample_rate", 1_536_000),
                    bitrateKbps = file.positiveInt("bitrate", 65_535),
                )
            }
            val best = tracks.maxBy { it.qualityRank() }
            val compact = if (best.lossless && tracks.size > 1) {
                tracks.asSequence().filterNot { it.lossless }.maxByOrNull { it.qualityRank() } ?: best
            } else best
            Song(name, number, best, compact)
        }
        val numbered = songs.mapNotNull { it.position }.toSet().size == songs.size
        val ordered = if (numbered) songs.sortedBy { it.position } else songs.sortedBy { it.name }
        Release(mirror, ordered.map { it.best }, ordered.map { it.compact })
    }

    private suspend fun load(url: String): JsonObject {
        val response = withTimeoutOrNull(7_000L) { requests.withPermit { fetch(url) } }
            ?: error("Music metadata request timed out")
        return Json.parseToJsonElement(response).jsonObject
    }

    private class Song(val name: String, val position: Int?, val best: AudioTrack, val compact: AudioTrack)
    private class Release(val mirror: String? = null, val best: List<AudioTrack> = emptyList(), val compact: List<AudioTrack> = emptyList())

    /** A lock per query shares work across shelves without serialising unrelated searches. */
    private class Answers<T>(private val limit: Int) {
        private class Entry<T> {
            val lock = Mutex()
            var answer: Pair<TimeMark, T>? = null
        }
        private val index = Mutex()
        private val entries = linkedMapOf<String, Entry<T>>()

        suspend fun get(key: String, read: suspend () -> T): T {
            val entry = index.withLock {
                val found = entries.remove(key) ?: Entry()
                entries[key] = found
                if (entries.size > limit) entries.remove(entries.keys.first())
                found
            }
            return entry.lock.withLock {
                entry.answer?.let { (at, value) -> if (at.elapsedNow() < 5.minutes) return@withLock value }
                withContext(Dispatchers.Default) { read() }.also { entry.answer = TimeSource.Monotonic.markNow() to it }
            }
        }
    }

    companion object {
        const val IdPrefix = "discover:"
        private const val Downloads = "https://archive.org/download/"
        private const val Music = "(collection:netlabels OR collection:musopen OR collection:freemusicarchive OR collection:jamendo-albums OR identifier:MusopenCollectionAsFlac OR identifier:OpenGoldbergVariations)"
        private const val Fields = "identifier,mediatype,collection,licenseurl,title,creator,runtime,format,access-restricted-item"
        private const val Lossless = "(format:Flac OR format:\"24bit Flac\" OR format:WAVE OR format:\"Apple Lossless Audio\")"
        private val Word = Regex("[\\p{L}\\p{N}]+")
        private val Identifier = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
        private val Mirror = Regex("""(?:ia|dn)[0-9]+(?:\.[a-z]{2})?\.archive\.org""")
        private val Shard = Regex("/[0-9]{1,3}")
        private fun terms(query: String) = Word.findAll(query.take(180).lowercase()).map { it.value }.distinct().take(10).toList()
        private fun cover(id: String) = "https://archive.org/services/img/$id"

        fun canCache(track: AudioTrack): Boolean {
            if (!track.mayKeep || !track.url.startsWith(Downloads)) return false
            val path = track.url.removePrefix(Downloads)
            return track.id == IdPrefix + path && Identifier.matches(path.substringBefore('/')) &&
                path.substringAfter('/', "").safeFile() && '?' !in path && '#' !in path
        }
    }
}

private val Collections = setOf("netlabels", "musopen", "freemusicarchive", "jamendo-albums")
private val LosslessFormats = setOf("Flac", "24bit Flac", "WAVE", "Apple Lossless Audio")
private val License = Regex("""https?://creativecommons\.org/publicdomain/(zero|mark)/1\.0/?""", RegexOption.IGNORE_CASE)
private val Denied = listOf("access-restricted-item", "is_dark", "restricted", "private", "nodownload", "noindex")
private val AudioTypes = setOf("flac", "mp3", "ogg", "oga", "wav", "m4a")
private val UnsafeEscape = Regex("%(?:2e|2f|5c|25|3f|23)", RegexOption.IGNORE_CASE)
private val FalseValues = setOf("false", "0", "no")
private val TrueValues = setOf("true", "1", "yes")

private fun String.safeFile() = length in 1..900 && substringAfterLast('.').lowercase() in AudioTypes &&
    none { it.isISOControl() || it == '\\' } && !UnsafeEscape.containsMatchIn(this) &&
    split('/').none { it.isBlank() || it == "." || it == ".." }

private fun JsonObject.valuesOf(key: String): List<String> = when (val value = this[key]) {
    is JsonPrimitive -> listOfNotNull(value.contentOrNull?.trim())
    is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
    else -> emptyList()
}

// Most files have a dozen single-valued fields. Avoid constructing a list for each field.
private fun JsonObject.text(key: String): String? {
    val field = this[key]
    val first = if (field is JsonArray) field.firstOrNull() else field
    return (first as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
}

private fun JsonObject.positiveInt(key: String, max: Int) = text(key)?.toIntOrNull()?.takeIf { it in 1..max } ?: 0
private fun JsonObject.restricted() = Denied.any { key -> key in this && valuesOf(key).singleOrNull()?.lowercase() !in FalseValues } ||
    ("is_downloadable" in this && valuesOf("is_downloadable").singleOrNull()?.lowercase() !in TrueValues)
private fun JsonObject.allowedLicenseIfPresent() = "licenseurl" !in this || valuesOf("licenseurl").singleOrNull()?.matches(License) == true
private fun JsonObject.openMusic(id: String) =
    text("identifier") == id && text("mediatype") == "audio" && !restricted() &&
        "licenseurl" in this && allowedLicenseIfPresent() &&
        (id == "MusopenCollectionAsFlac" || id == "OpenGoldbergVariations" || valuesOf("collection").any { it in Collections })

private fun JsonObject.playable(): Boolean {
    val name = text("name") ?: return false
    if (name.any { it in "?#%" } || text("size") == "0") return false
    if (!name.safeFile() || restricted() || !allowedLicenseIfPresent()) return false
    val extension = name.substringAfterLast('.').lowercase()
    return when (text("format")) {
        "24bit Flac", "Flac" -> extension == "flac"
        "Apple Lossless Audio" -> extension == "m4a"
        "WAVE" -> extension == "wav"
        "Ogg Vorbis" -> extension == "ogg" || extension == "oga"
        "VBR MP3", "128Kbps MP3", "MP3", "64Kbps MP3" -> extension == "mp3"
        else -> false
    }
}

private suspend fun discoveryMetadata(url: String): String {
    val response = httpRequestRaw("GET", url, mapOf("Accept" to "application/json"), "",
        followRedirects = false, maxResponseBodyBytes = 2 * 1024 * 1024)
    check(response.status in 200..299) { "Music metadata unavailable" }
    return response.body
}
