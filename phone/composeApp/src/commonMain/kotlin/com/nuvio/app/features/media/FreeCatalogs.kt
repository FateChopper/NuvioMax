package com.nuvio.app.features.media

import com.nuvio.app.features.addons.httpGetText
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Openverse: what is openly licensed on Jamendo and Wikimedia Commons, found in one place. It needs no account or key, but answers
 * each address only a few times a minute, so it is only asked for what the user looks for themselves.
 */
internal class OpenverseCatalog(private val fetch: suspend (url: String) -> String = ::httpGetText) {
    suspend fun songs(words: String): List<AudioTrack> =
        Json.parseToJsonElement(fetch("https://api.openverse.org/v1/audio/?q=${words.trim().encodeURLParameter()}")).jsonObject.rows("results").mapNotNull { row ->
            // Commons does not say what is music, and most of it is single words read aloud.
            val source = row.text("source")
            val length = row.text("duration")?.toLongOrNull() ?: 0
            val isMusic = row.text("category")?.let { it == "music" } ?: (source == "wikimedia_audio" && length >= ShortestSongMs)
            val type = row.text("filetype")?.lowercase()
            if (!isMusic || source !in Sources || type in NotPlayable) return@mapNotNull null
            AudioTrack(
                id = "openverse:${row.text("id") ?: return@mapNotNull null}",
                title = row.text("title")?.plain() ?: return@mapNotNull null,
                artist = row.text("creator")?.plain().orEmpty(),
                url = row.text("url")?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null,
                artworkUrl = row.text("thumbnail"),
                durationMs = length,
                lossless = type in LosslessTypes,
                mayKeep = true,
            )
        }

    private companion object {
        /** Freesound, the third, has sounds and not songs. */
        val Sources = setOf("jamendo", "wikimedia_audio")
        val NotPlayable = setOf("mid", "midi")
        const val ShortestSongMs = 45_000L
    }
}

/** Open.audio: music that its makers share under an open licence, on a server of the Funkwhale network. */
internal class OpenAudioCatalog(private val site: String = "https://open.audio", private val fetch: suspend (url: String) -> String = ::httpGetText) {
    suspend fun songs(words: String): List<AudioTrack> =
        Json.parseToJsonElement(fetch("$site/api/v2/tracks/?q=${words.trim().encodeURLParameter()}&playable=true&page_size=50")).jsonObject.rows("results").mapNotNull { row ->
            // Without a licence nobody has said that it may be shared. Podcasts have a section of their own.
            if (row.text("license") == null || row.text("content_category") == "podcast") return@mapNotNull null
            val file = row.rows("uploads").firstOrNull() ?: return@mapNotNull null
            AudioTrack(
                id = "openaudio:${row.text("id") ?: return@mapNotNull null}",
                title = row.text("title") ?: return@mapNotNull null,
                artist = row.rows("artist_credit").joinToString("") { it.text("credit").orEmpty() + (it.raw("joinphrase") ?: "") },
                url = site + (row.text("listen_url")?.takeIf { it.startsWith("/") } ?: return@mapNotNull null),
                durationMs = (file.text("duration")?.toDoubleOrNull() ?: 0.0).toLong() * 1000,
                lossless = file.text("extension") in LosslessTypes,
                mayKeep = true,
            )
        }
}

/** Wolne Lektury: classics read by actors, in Polish, from a foundation that gives them all away. */
internal class WolneLekturyCatalog(private val site: String = "https://wolnelektury.pl", private val fetch: suspend (url: String) -> String = ::httpGetText) {
    /** All of them, as the site sends no less. */
    suspend fun books(): List<AudioCollection> = (Json.parseToJsonElement(fetch("$site/api/audiobooks/")) as JsonArray).mapNotNull { it as? JsonObject }.mapNotNull { row ->
        AudioCollection(
            id = IdPrefix + (row.text("slug") ?: return@mapNotNull null),
            kind = AudioKind.Book,
            title = row.text("title") ?: return@mapNotNull null,
            creator = row.text("author").orEmpty(),
            artworkUrl = row.text("simple_thumb"),
        )
    }

    suspend fun chapters(book: AudioCollection): List<AudioTrack> {
        val slug = book.id.removePrefix(IdPrefix)
        val parts = Json.parseToJsonElement(fetch("$site/api/books/${slug.encodeURLPathPart()}/")).jsonObject.rows("media").filter { it.text("type") == "mp3" }
        return parts.mapIndexedNotNull { index, part ->
            val name = part.text("name") ?: return@mapIndexedNotNull null
            AudioTrack(
                id = "${book.id}/${index + 1}",
                // "01. Jules Verne, The Island, The storm": the book itself is said above the list.
                title = name.substringAfter("${book.title}, ", name).trim(),
                artist = part.text("artist") ?: book.creator,
                url = part.text("url")?.takeIf { it.startsWith("https://") } ?: return@mapIndexedNotNull null,
                artworkUrl = book.artworkUrl,
                mayKeep = true,
            )
        }
    }

    companion object {
        const val IdPrefix = "wolne:"
    }
}

/** What a file is called that holds the sound as it was recorded. */
internal val LosslessTypes = setOf("flac", "wav")

private fun JsonObject.rows(name: String): List<JsonObject> = (this[name] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

private fun JsonObject.raw(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.text(name: String): String? = raw(name)?.trim()?.takeIf(String::isNotEmpty)

private fun String.plain() = replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#039;", "'")
