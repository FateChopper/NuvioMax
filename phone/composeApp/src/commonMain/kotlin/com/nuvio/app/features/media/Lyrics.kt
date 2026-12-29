package com.nuvio.app.features.media

import com.nuvio.app.features.addons.httpRequestRaw
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs

/** [atMs] is when it is sung; null when nobody has timed it. */
internal data class LyricLine(val text: String, val atMs: Long? = null)

/** The words of a song. Either all [lines] have their time, or none has. */
internal data class Lyrics(val lines: List<LyricLine>) {
    val timed: Boolean get() = lines.first().atMs != null

    /** The line that is sung at [positionMs]; -1 before the first. */
    fun lineAt(positionMs: Long): Int = lines.indexOfLast { it.atMs != null && it.atMs <= positionMs }

    fun untimed() = Lyrics(lines.map { it.copy(atMs = null) })
}

/** Reads plain words, and those with "[01:02.50]" before each line. Null when there are none. */
internal fun lyricsOf(text: String): Lyrics? {
    var offsetMs = 0L
    val timed = mutableListOf<LyricLine>()
    val plain = mutableListOf<String>()
    for (row in text.lines()) {
        val stamps = Stamps.find(row)
        if (stamps == null) {
            // "[ar:Mira Vale]" is about the file.
            val note = Note.matchEntire(row.trim())
            if (note == null) plain += row.trim() else if (note.groupValues[1].lowercase() == "offset") offsetMs = note.groupValues[2].trim().toLongOrNull() ?: 0
            continue
        }
        val words = row.substring(stamps.range.last + 1).replace(WordStamp, "").trim()
        Stamp.findAll(stamps.value).forEach { stamp ->
            val (minutes, seconds, part) = stamp.destructured
            timed += LyricLine(words, minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + part.padEnd(3, '0').take(3).toLong())
        }
    }
    if (timed.any { it.text.isNotEmpty() }) {
        // A positive offset means that the words come sooner.
        return Lyrics(timed.map { it.copy(atMs = (it.atMs!! - offsetMs).coerceAtLeast(0)) }.sortedBy { it.atMs })
    }
    val lines = plain.dropWhile(String::isEmpty).dropLastWhile(String::isEmpty)
    return if (lines.isEmpty()) null else Lyrics(lines.map { LyricLine(it) })
}

private val Stamps = Regex("^\\s*(?:\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?]\\s*)+")
private val Stamp = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
private val WordStamp = Regex("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>")
private val Note = Regex("\\[([A-Za-z#]+):(.*)]")

/** Words that are in the file of the song itself. The platform's player finds them when it opens the file. */
internal object LyricsInFile {
    private val mutableFound = MutableStateFlow<Pair<String, Lyrics>?>(null)

    /** The id of the track, and its words. */
    val found: StateFlow<Pair<String, Lyrics>?> = mutableFound.asStateFlow()

    fun found(trackId: String, text: String) {
        lyricsOf(text)?.let { mutableFound.value = trackId to it }
    }
}

/** LRCLIB: words that listeners have written down and timed, free for any player and without an account. */
internal class LyricsCatalog(private val fetch: suspend (url: String) -> String = ::getLyrics) {
    suspend fun of(song: AudioTrack): Lyrics? {
        val answer = fetch("https://lrclib.net/api/search?track_name=${withoutNotes(song.title).encodeURLParameter()}&artist_name=${withoutNotes(song.artist).encodeURLParameter()}")
        val wanted = Wanted(song)
        val found = (Json.parseToJsonElement(answer) as JsonArray).mapNotNull { row ->
            val entry = row as? JsonObject ?: return@mapNotNull null
            val lengthMs = ((entry["duration"] as? JsonPrimitive)?.doubleOrNull ?: 0.0).times(1000).toLong()
            if (!wanted.matches(AudioTrack("", entry.text("trackName").orEmpty(), entry.text("artistName").orEmpty(), "", durationMs = lengthMs))) return@mapNotNull null
            Entry(if (song.durationMs > 0) abs(song.durationMs - lengthMs) else 0, entry.text("syncedLyrics")?.let(::lyricsOf), entry.text("plainLyrics")?.let(::lyricsOf))
        }.sortedBy { it.apartMs }
        // The times of another recording would run ahead or behind, but its words are the same.
        return found.firstOrNull { it.timed?.timed == true && it.apartMs <= SameRecordingMs }?.timed
            ?: found.firstNotNullOfOrNull { it.plain ?: it.timed?.untimed() }
    }

    private class Entry(val apartMs: Long, val timed: Lyrics?, val plain: Lyrics?)

    private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

    companion object {
        private const val SameRecordingMs = 3_000L

        /** Its maker has to be known: many songs share a name. A radio station does not say what it plays. */
        fun canAsk(song: AudioTrack): Boolean = song.artist.isNotBlank() && !song.isStation
    }
}

private suspend fun getLyrics(url: String): String {
    val answer = httpRequestRaw("GET", url, mapOf("Accept" to "application/json", "User-Agent" to "NuvioMax"), "", maxResponseBodyBytes = 4 * 1024 * 1024)
    check(answer.status in 200..299) { "The server answered ${answer.status}" }
    return answer.body
}
