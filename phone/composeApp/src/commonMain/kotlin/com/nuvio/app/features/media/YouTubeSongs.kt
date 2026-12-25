package com.nuvio.app.features.media

import com.nuvio.app.features.addons.httpGetTextWithHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Finds songs on YouTube's own results page. They play in YouTube's own player, on a screen of ours. */
internal class YouTubeSongs(
    private val fetch: suspend (url: String) -> String = { httpGetTextWithHeaders(it, Headers) },
) {
    suspend fun search(words: String): List<AudioTrack> {
        // Videos only: no channels, lists or Shorts.
        val page = fetch("https://www.youtube.com/results?search_query=${YouTube.words(words)}&sp=EgIQAQ%253D%253D")
        return withContext(Dispatchers.Default) { results(page) }
    }

    private fun results(page: String): List<AudioTrack> {
        val start = page.indexOf(DataStart)
        check(start >= 0) { "No results on the page" }
        val data = Json.parseToJsonElement(page.substring(start + DataStart.length).substringBefore(";</script>"))
        val videos = mutableListOf<JsonObject>()
        data.collect("videoRenderer", videos)
        return videos.mapNotNull { video ->
            // Without a length it is live, or not out yet.
            val length = video["lengthText"].words() ?: return@mapNotNull null
            youTubeSong(
                videoId = (video["videoId"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null,
                title = video["title"].words() ?: return@mapNotNull null,
                // A channel that YouTube makes for an artist is called "Artist - Topic".
                artist = (video["ownerText"] ?: video["longBylineText"]).words().orEmpty().removeSuffix(" - Topic"),
                durationMs = mediaDurationMs(length),
            )
        }.distinctBy { it.id }
    }

    private fun JsonElement.collect(name: String, into: MutableList<JsonObject>) {
        when (this) {
            is JsonObject -> forEach { (key, value) -> if (key == name && value is JsonObject) into += value else value.collect(name, into) }
            is JsonArray -> forEach { it.collect(name, into) }
            else -> Unit
        }
    }

    /** YouTube writes a text as one string, or in pieces. */
    private fun JsonElement?.words(): String? {
        val text = this as? JsonObject ?: return null
        val whole = (text["simpleText"] as? JsonPrimitive)?.contentOrNull
            ?: (text["runs"] as? JsonArray)?.joinToString("") { ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty() }
        return whole?.trim()?.takeIf(String::isNotEmpty)
    }

    private companion object {
        const val DataStart = "var ytInitialData = "

        /** The page as a computer gets it, which carries its data as plain JSON, and without the question about cookies. */
        val Headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36",
            "Accept" to "text/html",
            "Accept-Language" to "en",
            "Cookie" to "SOCS=CAI",
        )
    }
}

private const val SongPrefix = "youtube:"

/** The address of a song that plays on [SongVideoScreen]. */
internal const val YouTubeSongScheme = "nuvio-youtube"

internal fun youTubeSong(videoId: String, title: String, artist: String = "", durationMs: Long = 0) = AudioTrack(
    id = SongPrefix + videoId,
    title = title,
    artist = artist,
    url = "$YouTubeSongScheme://$videoId",
    artworkUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
    durationMs = durationMs,
)

internal val AudioTrack.youTubeId: String? get() = id.takeIf { it.startsWith(SongPrefix) }?.removePrefix(SongPrefix)

/** The songs that the screen with YouTube's player goes through. */
internal object YouTubeQueue {
    var songs: List<AudioTrack> = emptyList()
}

/** Plays on from [index]. YouTube's songs have a screen of their own, so each kind of player gets the songs that are its own. */
internal fun playSongs(queue: AudioQueue, index: Int, onVideo: (url: String) -> Unit) {
    val song = queue.tracks.getOrNull(index) ?: return
    val same = queue.tracks.filter { (it.youTubeId == null) == (song.youTubeId == null) }
    if (song.youTubeId == null) return AudioPlayer.play(queue.copy(tracks = same), queue.tracks.take(index).count { it.youTubeId == null })
    AudioPlayer.stop()
    YouTubeQueue.songs = same
    onVideo(song.url)
}

/** Beta 6 opened YouTube Music's site and kept its pages. What was a song there is a song here now. */
internal fun MediaLibrary.withoutYouTubeMusic(): MediaLibrary {
    val (old, others) = pages.partition { YouTube.isMusic(it.url) }
    if (old.isEmpty()) return this
    val kept = old.mapNotNull { page -> YouTube.videoId(page.url)?.let { youTubeSong(it, page.title) } }.filterNot { hasSong(it.id) }
    val lists = old.filter { YouTube.videoId(it.url) == null }.map { it.copy(url = YouTube.plain(it.url)) }
    return copy(songs = kept + songs, pages = (lists + others).distinctBy { it.url })
}
