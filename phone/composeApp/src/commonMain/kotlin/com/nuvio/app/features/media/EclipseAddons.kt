package com.nuvio.app.features.media

import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.cloud.cloudFileRefused
import com.nuvio.app.features.watchprogress.WatchProgressClock
import io.ktor.http.decodeURLPart
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Asks addons made for the Eclipse music app, as https://eclipsemusic.app/docs describes them. */
internal class EclipseAddons(
    private val addon: (id: String) -> MusicAddon? = { id -> MediaRepository.library.value.addons.firstOrNull { it.id == id } },
    private val now: () -> Long = WatchProgressClock::nowEpochMs,
    private val fetch: suspend (url: String) -> RawHttpResponse = ::get,
) {
    /**
     * Until when a song plays from which address. Such an address can be short-lived, so it is only kept in memory. It is the
     * addon's with its settings, so another quality is asked for anew.
     */
    private class Session {
        val links = MutableStateFlow(mapOf<Pair<MusicAddon, String>, Pair<Long, String>>())
    }

    private val session = MutableStateFlow(Session())

    // A previous profile can still have a request in flight for the very same add-on and song.
    fun forget() { session.value = Session() }

    fun invalidate(url: String) {
        session.value.links.update { values -> values.filterKeys { it.second != url } }
    }

    /** What the user typed or pasted, asked for its manifest. */
    suspend fun read(typed: String): MusicAddon {
        val address = manifestAddress(typed) ?: throw NotAnAddon()
        val manifest = runCatching { ask(address) }.getOrElse { if (it is AddonAnswer) throw NotAnAddon() else throw it }
        val resources = manifest.list("resources").mapNotNull { it.text ?: (it as? JsonObject)?.text("name") }
        val id = manifest.text("id")
        val name = manifest.text("name")
        // An addon for films has a manifest too, but nothing that could be asked for a song.
        val resolvesIsrc = "isrc" in resources && "stream" in resources
        if (id == null || name == null || manifest.isForVideo() ||
            ("search" !in resources && "catalog" !in resources && !resolvesIsrc)) throw NotAnAddon()
        return MusicAddon(
            id = id,
            name = name,
            base = address.substringBefore('?').removeSuffix("/manifest.json"),
            query = address.substringAfter('?', ""),
            about = manifest.text("description").orEmpty(),
            streams = "stream" in resources,
            searchable = "search" in resources,
            resolvesIsrc = resolvesIsrc,
            books = manifest.text("contentType") == "audiobook",
            shelves = manifest.objects("catalogs").mapNotNull { shelf -> shelf.text("id")?.let { AddonShelf(it, shelf.text("name") ?: name) } }.distinctBy { it.id },
            settings = manifest.objects("settings").mapNotNull(::setting).distinctBy { it.key },
        )
    }

    /** Ask for an exact recording without forwarding any other provider's identifier, settings or link. */
    suspend fun resolveRecording(addon: MusicAddon, song: AudioTrack): AudioTrack? {
        val code = recordingCode(song.isrc) ?: return null
        if (!addon.resolvesIsrc || !addon.streams) return null
        val answer = try {
            ask(addon.request("resolve-isrc", "isrc" to code))
        } catch (error: AddonAnswer) {
            if (error.status == 404) return null
            throw error
        }
        val id = answer.text("trackId") ?: answer.text("id") ?: return null
        if (answer.text("encrypted").equals("true", true)) return null
        answer.text("isrc")?.let { if (recordingCode(it) != code) return null }
        // Some providers also supply metadata. Never hide a conflicting version behind a matching ID.
        val candidate = AudioTrack(
            id = "$IdPrefix${addon.id}/$id",
            title = answer.text("title") ?: song.title,
            artist = answer.text("artist") ?: song.artist,
            url = "$Scheme://${addon.id.encodeURLPathPart()}/${id.encodeURLPathPart()}",
            artworkUrl = song.artworkUrl,
            durationMs = answer.durationMs() ?: song.durationMs,
            isrc = code,
            lossless = answer.isLossless(),
            audioFormat = answer.format(),
            bitDepth = answer.positiveInt("bitDepth", 64),
            sampleRateHz = answer.positiveInt("sampleRate", 1_536_000),
            bitrateKbps = answer.bitrate(),
        )
        return candidate.takeIf(Recording(song)::matches)
    }

    suspend fun search(addon: MusicAddon, words: String): AddonResults {
        val owner = session.value
        val answer = ask(addon.request("search", "q" to words), owner)
        val collections = answer.collections(addon, Album) + answer.collections(addon, Artist) + answer.collections(addon, List)
        return AddonResults(addon, addon.name, answer.objects("tracks").tracks(owner, addon), collections.distinctBy { it.id })
    }

    suspend fun shelf(addon: MusicAddon, shelf: AddonShelf): AddonResults {
        val owner = session.value
        val items = ask(addon.request("catalog/${shelf.id.encodeURLPathPart()}", "skip" to "0"), owner).objects("items")
        val (songs, others) = items.partition { (it.text("type") ?: "track") !in setOf(Album, Artist, List) }
        return AddonResults(
            addon,
            shelf.name,
            songs.tracks(owner, addon),
            others.mapNotNull { it.collection(addon, it.text("type")!!) }.distinctBy { it.id },
        )
    }

    /** The songs of an album, an artist or a playlist. */
    suspend fun tracks(collection: AudioCollection): List<AudioTrack> = tracks(collection, session.value)

    private suspend fun tracks(collection: AudioCollection, owner: Session): List<AudioTrack> {
        val (addonId, type, id) = collection.id.removePrefix(IdPrefix).split('/').map { it.decodeURLPart() }.takeIf { it.size == 3 } ?: return emptyList()
        val addon = addon(addonId) ?: throw IllegalStateException("The addon is gone")
        val answer = ask(addon.request("$type/${id.encodeURLPathPart()}"), owner)
        val songs = answer.objects(if (type == Artist) "topTracks" else "tracks").tracks(owner, addon, collection)
        if (songs.isNotEmpty() || type != Artist) return songs
        // An artist can come with albums alone.
        return coroutineScope {
            answer.objects("albums").mapNotNull { it.collection(addon, Album) }.take(AlbumsOfArtist).map { async { tracks(it, owner) } }.awaitAll()
        }.flatten().distinctBy { it.id }
    }

    /** Where the song behind [url] can be played now. */
    suspend fun link(url: String): String {
        val owner = session.value
        val (addonId, id) = url.removePrefix("$Scheme://").split('/').map { it.decodeURLPart() }.takeIf { it.size == 2 } ?: throw TrackUnavailable("Not a song")
        val addon = addon(addonId) ?: throw TrackUnavailable("The addon is gone")
        owner.links.value[addon to url]?.let { (until, link) -> if (now() < until) return link }
        val answer = try {
            ask(addon.request("stream/${id.encodeURLPathPart()}"), owner)
        } catch (error: AddonAnswer) {
            // One that is down, or wants a sign-in, will not have the next song either: the queue stops instead of running through.
            val songOnly = error.status == null || error.status == 403 || cloudFileRefused(error.status)
            throw if (songOnly) TrackUnavailable(error.message.orEmpty()) else error
        }
        val link = answer.webAddress("url") ?: throw TrackUnavailable("No address")
        // Songs in pieces, or locked ones, are nothing this player can open.
        if (answer.text("encrypted") == "true" || answer.text("manifest") in setOf("hls", "dash")) throw TrackUnavailable("Not a plain audio file")
        val until = answer.text("expiresAt")?.toDoubleOrNull()?.toLong()?.let { if (it < 100_000_000_000) it * 1000 else it }
        owner.keep(addon, url, link, minOf(until?.minus(LinkMarginMs) ?: Long.MAX_VALUE, now() + LinkLifeMs))
        return link
    }

    private fun Session.keep(addon: MusicAddon, url: String, link: String, until: Long) {
        val at = now()
        links.update { values ->
            val kept = values.entries.asSequence().filter { at < it.value.first }.take(255).associate { it.toPair() }
            mapOf((addon to url) to (until to link)) + (kept - (addon to url))
        }
    }

    private suspend fun ask(url: String, owner: Session = session.value): JsonObject {
        var attempt = 0
        while (true) {
            attempt++
            check(owner === session.value) { "Music add-ons changed" }
            val answer = fetch(url)
            check(owner === session.value) { "Music add-ons changed" }
            // It is still getting the song ready, and says so.
            if (answer.status != 503 || attempt == Tries) return answer.json()
            val seconds = answer.headers.entries.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }?.value?.trim()?.toLongOrNull()
            delay((seconds ?: 1).coerceIn(1, 5) * 1000)
        }
    }

    private fun RawHttpResponse.json(): JsonObject {
        if (status !in 200..299) throw AddonAnswer("The addon answered $status", status)
        return runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: throw AddonAnswer("The addon's answer is not readable")
    }

    private fun List<JsonObject>.tracks(owner: Session, addon: MusicAddon, album: AudioCollection? = null): List<AudioTrack> = mapNotNull { song ->
        if (song.text("encrypted").equals("true", true)) return@mapNotNull null
        val id = song.text("id") ?: return@mapNotNull null
        val address = song.webAddress("streamURL")
        if (address == null && !addon.streams) return@mapNotNull null
        val url = if (addon.streams) "$Scheme://${addon.id.encodeURLPathPart()}/${id.encodeURLPathPart()}" else address!!
        // The addon has already said where it plays; asked again, some do not know their own search results.
        if (addon.streams && address != null) owner.keep(addon, url, address, now() + LinkLifeMs)
        AudioTrack(
            id = "$IdPrefix${addon.id}/$id",
            title = song.text("title") ?: return@mapNotNull null,
            artist = song.text("artist") ?: album?.creator.orEmpty(),
            url = url,
            artworkUrl = song.artwork() ?: album?.artworkUrl,
            lossless = song.isLossless(),
            audioFormat = song.format(),
            bitDepth = song.positiveInt("bitDepth", 64),
            sampleRateHz = song.positiveInt("sampleRate", 1_536_000),
            bitrateKbps = song.bitrate(),
            isrc = recordingCode(song.text("isrc")).orEmpty(),
            durationMs = song.durationMs() ?: 0,
        )
    }.distinctBy { it.id }

    private fun JsonObject.collections(addon: MusicAddon, type: String) = objects("${type}s").mapNotNull { it.collection(addon, type) }

    private fun JsonObject.collection(addon: MusicAddon, type: String): AudioCollection? {
        val id = text("id") ?: return null
        return AudioCollection(
            id = IdPrefix + listOf(addon.id, type, id).joinToString("/") { it.encodeURLPathPart() },
            kind = addon.kind,
            title = text("title") ?: text("name") ?: return null,
            creator = text("artist") ?: text("creator") ?: "",
            artworkUrl = artwork(),
            lossless = isLossless(),
        )
    }

    private fun setting(from: JsonObject): AddonSetting? {
        val type = AddonSetting.Type.entries.firstOrNull { it.name.equals(from.text("type"), ignoreCase = true) } ?: return null
        val key = from.text("key") ?: return null
        val options = from.list("options").mapNotNull { option ->
            val value = option.text ?: (option as? JsonObject)?.text("value") ?: return@mapNotNull null
            AddonSetting.Option(value, (option as? JsonObject)?.text("label") ?: value)
        }
        return AddonSetting(key, type, from.text("label") ?: key, from.text("help").orEmpty(), from.text("default").orEmpty(), options)
    }

    companion object {
        const val IdPrefix = "addon:"

        /** The address of an addon's song until it plays. */
        const val Scheme = "nuvio-addon"
        private const val Album = "album"
        private const val Artist = "artist"
        private const val List = "playlist"
        private const val AlbumsOfArtist = 5
        private const val Tries = 3
        private const val LinkLifeMs = 20 * 60_000L
        private const val LinkMarginMs = 30_000L

        /** The full address of the manifest [typed] stands for; null when it is no address. Outside the home it is always https. */
        fun manifestAddress(typed: String): String? {
            val words = typed.trim()
            if (words.isEmpty() || words.any(Char::isWhitespace)) return null
            val address = when {
                words.startsWith("http://", ignoreCase = true) && words.isAtHome() -> words
                // Links that open another app, such as eclipse://host/manifest.json.
                "://" in words -> "https://" + words.substringAfter("://")
                else -> "https://$words"
            }.substringBefore('#')
            val path = address.substringBefore('?').trimEnd('/')
            if ('.' !in path.substringAfter("://").substringBefore('/') && !path.substringAfter("://").startsWith("localhost")) return null
            val query = address.substringAfter('?', "")
            return (if (path.endsWith("/manifest.json")) path else "$path/manifest.json") + if (query.isEmpty()) "" else "?$query"
        }
    }
}

/** A song its addon does not have, or not in a form that plays here. The next one may well play. */
internal class TrackUnavailable(message: String) : IllegalStateException(message)

/** There is no music addon at the address. */
internal class NotAnAddon : IllegalStateException("Not a music addon")

/** [status] is null when the answer came but makes no sense. */
private class AddonAnswer(message: String, val status: Int? = null) : IllegalStateException(message)

private suspend fun get(url: String): RawHttpResponse =
    httpRequestRaw("GET", url, mapOf("Accept" to "application/json"), "", maxResponseBodyBytes = 4 * 1024 * 1024)

private fun MusicAddon.request(path: String, vararg params: Pair<String, String>): String {
    val chosen = settings.filter { it.value.isNotEmpty() }.map { it.key to it.value }
    val asked = (params.toList() + chosen).map { (key, value) -> "${key.encodeURLParameter()}=${value.encodeURLParameter()}" } + listOf(query).filter { it.isNotEmpty() }
    return "$base/$path" + if (asked.isEmpty()) "" else asked.joinToString("&", prefix = "?")
}

private val HomeHost = Regex("""(localhost|[^.]+\.local|(10|127)(\.\d+){3}|192\.168(\.\d+){2}|172\.(1[6-9]|2\d|3[01])(\.\d+){2})""", RegexOption.IGNORE_CASE)

/** An addon that runs on the user's own computer has no certificate. */
private fun String.isAtHome() = HomeHost.matches(substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':'))

private fun JsonObject.isForVideo() = "idPrefixes" in this || list("types").any { it.text in setOf("movie", "series", "tv", "channel") }

private fun String.isWeb() = startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true)

private val JsonElement.text: String? get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }

private fun JsonObject.text(key: String): String? = get(key)?.text

private fun JsonObject.number(key: String): Double? = text(key)?.toDoubleOrNull()?.takeIf { it > 0 }

/** Only the web: an addon must not name a file of this phone. */
private fun JsonObject.webAddress(key: String): String? = text(key)?.takeIf { it.isWeb() }

private fun JsonObject.artwork() = webAddress("artworkURL") ?: webAddress("artworkUrl") ?: webAddress("image") ?: webAddress("cover")

private fun JsonObject.list(key: String): List<JsonElement> = (get(key) as? JsonArray).orEmpty()

private fun JsonObject.objects(key: String): List<JsonObject> = list(key).filterIsInstance<JsonObject>()

private val IsrcPattern = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
private val KbpsPattern = Regex("""(?i)([0-9]{1,5})\s*kbps""")

internal fun recordingCode(value: String?): String? =
    value?.trim()?.replace("-", "")?.uppercase()?.takeIf(IsrcPattern::matches)

private val LosslessFormats = setOf("FLAC", "ALAC", "WAV", "AIFF", "APE", "WAVPACK")
private val Formats = LosslessFormats + setOf("AAC", "MP3", "M4A", "OPUS", "VORBIS", "OGG")

private fun JsonObject.format(): String =
    sequenceOf("format", "codec", "fileType", "extension", "mimeType", "quality").mapNotNull { text(it) }
        .plus(listOfNotNull(webAddress("streamURL")?.substringBefore('?')?.substringAfterLast('.', "")))
        .map { it.trim().substringAfterLast('/').trimStart('.').uppercase().removePrefix("X-") }
        .firstOrNull { it in Formats }.orEmpty()

private fun JsonObject.durationMs(): Long? =
    number("durationMs")?.toLong() ?: number("duration")?.let { (it * 1000).toLong() }

private fun JsonObject.isLossless() = text("hiRes") == "true" || text("lossless") == "true" ||
    text("quality").equals("lossless", true) || format() in LosslessFormats

private fun JsonObject.positiveInt(key: String, limit: Int) = number(key)?.toInt()?.takeIf { it in 1..limit } ?: 0

private fun JsonObject.bitrate(): Int {
    val value = positiveInt("bitrate", 65_535_000)
    if (value == 0) return KbpsPattern.matchEntire(text("quality").orEmpty().trim())
        ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 0
    return if (value >= 65_536) value / 1000 else value
}
