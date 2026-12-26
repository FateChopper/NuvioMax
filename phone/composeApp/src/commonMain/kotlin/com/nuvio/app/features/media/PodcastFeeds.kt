package com.nuvio.app.features.media

import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads the episodes of a podcast from its maker's own feed, which is made for players like this one. */
internal class PodcastFeeds(private val fetch: suspend (url: String) -> String = ::getFeed) {
    suspend fun episodes(show: AudioCollection, feedUrl: String): List<AudioTrack> {
        val feed = fetch(feedUrl.secure())
        return withContext(Dispatchers.Default) { podcastEpisodes(feed, show) }
    }
}

/** The newest [MostEpisodes], in the order of the feed. */
internal fun podcastEpisodes(feed: String, show: AudioCollection): List<AudioTrack> {
    val episodes = LinkedHashMap<String, AudioTrack>()
    var from = 0
    while (episodes.size < MostEpisodes) {
        val start = feed.indexOf("<item", from).takeIf { it >= 0 } ?: break
        val end = feed.indexOf("</item>", start).takeIf { it >= 0 } ?: break
        from = end
        val item = feed.substring(start, end)
        val enclosure = Enclosure.find(item)?.value ?: continue
        val type = enclosure.attribute("type").orEmpty()
        val url = enclosure.attribute("url")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) && !type.startsWith("video") } ?: continue
        val id = item.element("guid") ?: url
        episodes[id] = AudioTrack(
            id = "$EpisodePrefix${show.id.substringAfterLast(':')}/$id",
            title = item.element("title") ?: continue,
            artist = item.element("pubDate")?.let(::feedDate).orEmpty(),
            url = url.secure(),
            artworkUrl = ItemImage.find(item)?.value?.attribute("href")?.secure() ?: show.artworkUrl,
            durationMs = mediaDurationMs(item.element("itunes:duration")),
        )
    }
    return episodes.values.toList()
}

private const val EpisodePrefix = "podcast:"
private const val MostEpisodes = 500

internal val AudioTrack.isEpisode: Boolean get() = id.startsWith(EpisodePrefix)

/** The app opens no unlocked addresses, and the hosts of podcasts all answer on locked ones. */
private fun String.secure() = if (startsWith("http://", ignoreCase = true)) "https://" + substring(7) else this

/** "Tue, 22 Dec 2026 10:00:00 GMT" is "22 Dec 2026". */
private fun feedDate(text: String): String? = FeedDate.find(text)?.value

private fun String.element(name: String): String? {
    val open = indexOf("<$name").takeIf { it >= 0 && getOrNull(it + name.length + 1).let { next -> next == '>' || next == ' ' || next == '\n' } } ?: return null
    val start = indexOf('>', open).takeIf { it >= 0 } ?: return null
    if (this[start - 1] == '/') return null
    val end = indexOf("</$name>", start).takeIf { it >= 0 } ?: return null
    val inside = substring(start + 1, end).trim()
    val text = if (inside.startsWith("<![CDATA[")) inside.removePrefix("<![CDATA[").substringBeforeLast("]]>") else inside.unescaped()
    return text.trim().takeIf(String::isNotEmpty)
}

private fun String.attribute(name: String): String? = Regex("\\s$name\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')").find(this)
    ?.let { match -> match.groupValues[1].ifEmpty { match.groupValues[2] } }?.unescaped()?.takeIf(String::isNotEmpty)

private fun String.unescaped(): String = if ('&' !in this) this else replace(Entity) { match ->
    val name = match.groupValues[1]
    val code = when {
        name.startsWith("#x", ignoreCase = true) -> name.drop(2).toIntOrNull(16)
        name.startsWith("#") -> name.drop(1).toIntOrNull()
        else -> Entities[name]?.code
    }
    if (code == null || code !in 1..0xFFFF) match.value else code.toChar().toString()
}

private val Entities = mapOf("amp" to '&', "lt" to '<', "gt" to '>', "quot" to '"', "apos" to '\'', "nbsp" to ' ')
private val Entity = Regex("&(#?\\w+);")
private val Enclosure = Regex("<enclosure\\s[^>]*>")
private val ItemImage = Regex("<itunes:image\\s[^>]*>")
private val FeedDate = Regex("\\d{1,2} \\w{3} \\d{4}")

private suspend fun getFeed(url: String): String {
    val answer = httpRequestRaw("GET", url, mapOf("Accept" to "application/rss+xml, application/xml, text/xml, */*"), "", maxResponseBodyBytes = 8 * 1024 * 1024)
    check(answer.status in 200..299) { "The feed answered ${answer.status}" }
    return answer.body
}
