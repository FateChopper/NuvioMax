package com.nuvio.app.features.media

import io.ktor.http.Url
import io.ktor.http.encodeURLParameter

/** The sites that open inside the app. Nothing on them is changed but their ads, which [SiteAds] takes out unless the user wants them. */
internal enum class VideoSite(val label: String, val home: String, private vararg val domains: String) {
    YouTube("YouTube", com.nuvio.app.features.media.YouTube.Home, "youtube.com", "youtu.be"),
    Twitch("Twitch", "https://m.twitch.tv/", "twitch.tv"),
    Kick("Kick", "https://kick.com/", "kick.com"),
    ;

    /** Where scripts may run, as the WebView writes it. */
    val origins: Set<String> get() = domains.flatMap { listOf("https://$it", "https://*.$it") }.toSet()

    /** Pages that belong to the site, such as its cookie question. Every other link opens in the browser. */
    fun staysInApp(url: String): Boolean = of(url) == this || this == YouTube && host(url)?.startsWith("consent.google.") == true

    /** The page behind what was typed when it is a link to one of these sites, else a search for it. */
    fun open(typed: String): String = typed.trim().takeIf { it.startsWith("https://") && of(it) != null } ?: search(typed.trim())

    fun search(words: String): String = when (this) {
        YouTube -> com.nuvio.app.features.media.YouTube.search(words)
        Twitch -> "${home}search?term=${words.encodeURLParameter()}"
        Kick -> "${home}search?query=${words.encodeURLParameter()}"
    }

    /** [url] as it is kept: a video or a channel alone. Null when it is neither. */
    fun saveable(url: String): String? = when (this) {
        YouTube -> com.nuvio.app.features.media.YouTube.saveable(url)
        Twitch, Kick -> parsed(url)?.takeIf { of(url) == this }?.rawSegments?.firstOrNull(String::isNotEmpty)
            ?.takeIf { it !in NotChannels && ChannelName.matches(it) }
            ?.let { home + it.lowercase() }
    }

    /** "Some video - YouTube" is "Some video"; a leading count of notifications goes too. */
    fun title(pageTitle: String): String =
        Endings.fold(pageTitle.replace(Notifications, "")) { title, sign -> title.removeSuffix("$sign$label Music").removeSuffix("$sign$label") }.trim()

    companion object {
        fun of(url: String): VideoSite? = host(url)?.let { host -> entries.firstOrNull { site -> site.domains.any(host::isWithin) } }

        private val Endings = listOf(" - ", " | ")
        private val Notifications = Regex("^\\(\\d+\\+?\\) ")
        private val ChannelName = Regex("[A-Za-z0-9_-]{2,40}")

        /** First parts of an address that are pages of the site itself. */
        private val NotChannels = setOf(
            "about", "browse", "categories", "category", "community-guidelines", "dashboard", "directory", "downloads", "drops", "following", "home",
            "inventory", "jobs", "legal", "login", "p", "privacy-policy", "search", "settings", "signup", "store", "subscriptions", "terms-of-service",
            "turbo", "videos", "wallet",
        )
    }
}

internal fun parsed(url: String): Url? = runCatching { Url(url) }.getOrNull()

private fun host(url: String): String? = parsed(url)?.takeIf { it.protocol.name == "https" || it.protocol.name == "http" }?.host?.lowercase()

private fun String.isWithin(domain: String) = this == domain || endsWith(".$domain")

/** What is particular to YouTube's addresses. */
internal object YouTube {
    const val Home = "https://m.youtube.com/"

    /** YouTube Music: the same songs, with a player made for them. */
    const val MusicHome = "https://music.youtube.com/"

    fun search(query: String): String = "${Home}results?search_query=${query.trim().encodeURLParameter()}"

    /** The page behind what was typed when it is a YouTube link, else a search for it. */
    fun open(typed: String): String = typed.trim().takeIf { it.startsWith("https://") && isYouTube(it) } ?: search(typed)

    fun searchMusic(query: String): String = "${MusicHome}search?q=${query.trim().encodeURLParameter()}"

    /** Gives the name of the song in YouTube Music's player. */
    const val SongName = "(document.querySelector('ytmusic-player-bar .title') || {}).textContent || ''"

    fun isMusic(url: String): Boolean = parsed(url)?.host?.lowercase() == "music.youtube.com"

    /** What is live now, about [words]. */
    fun live(words: String = "live"): String = "${search(words)}&sp=EgJAAQ%253D%253D"

    private fun isYouTube(url: String) = VideoSite.of(url) == VideoSite.YouTube

    fun videoId(url: String): String? {
        val link = parsed(url)?.takeIf { isYouTube(url) } ?: return null
        val path = link.rawSegments.filter(String::isNotEmpty)
        val id = when {
            link.host.isWithin("youtu.be") -> path.firstOrNull()
            path.firstOrNull() == "watch" -> link.parameters["v"]
            path.firstOrNull() in setOf("shorts", "live", "embed") -> path.getOrNull(1)
            else -> null
        }
        return id?.takeIf(VideoId::matches)
    }

    fun isChannel(url: String): Boolean {
        if (!isYouTube(url)) return false
        val path = parsed(url)?.rawSegments?.firstOrNull(String::isNotEmpty) ?: return false
        return path.startsWith("@") || path.startsWith("%40") || path in setOf("channel", "c", "user")
    }

    /** [url] as it is kept: the video, playlist or channel alone, without a place or tab. A song of YouTube Music stays there. Null when it is none. */
    fun saveable(url: String): String? {
        val home = if (isMusic(url)) MusicHome else Home
        videoId(url)?.let { return "${home}watch?v=$it" }
        playlistId(url)?.let { return "${home}playlist?list=$it" }
        if (!isChannel(url)) return null
        val path = parsed(url)?.rawSegments.orEmpty().filter(String::isNotEmpty)
        val named = path.first().let { it.startsWith("@") || it.startsWith("%40") }
        return home + path.take(if (named) 1 else 2).joinToString("/")
    }

    private fun playlistId(url: String): String? =
        parsed(url)?.takeIf { isYouTube(url) && it.rawSegments.lastOrNull() == "playlist" }?.parameters?.get("list")?.takeIf(PlaylistId::matches)

    fun thumbnail(url: String): String? = videoId(url)?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

    private val PlaylistId = Regex("[A-Za-z0-9_-]{2,80}")
    private val VideoId = Regex("[A-Za-z0-9_-]{11}")
}
