package com.nuvio.app.foldable.screens

import com.nuvio.app.features.livetv.LiveTvFiles
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.robolectric.RuntimeEnvironment
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Invented channels with a guide, on a server of their own: eight of them, or enough for every part of the page. */
internal class FixtureLiveTv(private val many: Boolean = false) {
    private val channels = if (many) ManyChannels else Channels
    private val shows = if (many) ManyShows else Shows
    val server = MockWebServer()

    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.path) {
                "/list.m3u" -> MockResponse().setBody(playlist())
                "/guide.xml" -> MockResponse().setBody(guide())
                else -> MockResponse().setResponseCode(404)
            }
        }
        val context = RuntimeEnvironment.getApplication()
        FoldProfileStorage.initialize(context)
        LiveTvFiles.wipe(context)
        LiveTvRepository.forgetProfile(ProfileRepository.activeProfileId)
        LiveTvRepository.clearLocalState()
        LiveTvRepository.activate(ProfileRepository.activeProfileId)
    }

    fun stop() {
        // They belong to all profiles, so they outlive a forgotten one.
        LiveTvRepository.activate(ProfileRepository.activeProfileId)
        LiveTvRepository.state.value.playlists.forEach { LiveTvRepository.remove(it.id) }
        LiveTvRepository.forgetProfile(ProfileRepository.activeProfileId)
        LiveTvRepository.clearLocalState()
        server.shutdown()
    }

    fun addPlaylist() = runBlocking {
        check(LiveTvRepository.add(server.url("/list.m3u").toString(), "Home channels", "") == null)
        val deadline = System.currentTimeMillis() + 10_000
        while (LiveTvRepository.state.value.guide.isEmpty) {
            check(System.currentTimeMillis() < deadline) { "no guide" }
            Thread.sleep(10)
        }
        val favourites = if (many) listOf(0, 1, 2, 3) else listOf(2)
        favourites.forEach { LiveTvRepository.toggleFavourite(LiveTvRepository.state.value.channels[it].id) }
    }

    private fun playlist() = buildString {
        appendLine("#EXTM3U url-tvg=\"${server.url("/guide.xml")}\"")
        channels.forEachIndexed { index, (name, group) ->
            appendLine("#EXTINF:-1 tvg-id=\"$index\" tvg-chno=\"${101 + index}\" group-title=\"$group\",$name")
            appendLine(server.url("/live/$index.ts"))
        }
    }

    private fun guide(): String {
        val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun at(minutes: Int) = format.format(Date(System.currentTimeMillis() + minutes * 60_000L))
        return shows.withIndex().joinToString("", "<tv>", "</tv>") { (index, shows) ->
            "<programme start=\"${at(-10 * index - 5)}\" stop=\"${at(30)}\" channel=\"$index\"><title>${shows.first}</title></programme>" +
                "<programme start=\"${at(30)}\" stop=\"${at(90)}\" channel=\"$index\"><title>${shows.second}</title></programme>"
        }
    }
}

private val Channels = listOf(
    "Harbour News" to "News", "Northlight One" to "General", "Northlight Two" to "General", "Kite Kids" to "Children",
    "Summit Sport" to "Sport", "Field and Garden" to "Documentary", "Old Reel" to "Films", "Night Radio" to "Music",
)
private val Shows = listOf(
    "Morning harbour report" to "The long view", "Quiz at the pier" to "Island bakery", "The lighthouse keepers" to "Late show",
    "Paper boats" to "Story hour", "Mountain relay, live" to "Highlights", "Bees in winter" to "The allotment",
)

private val ManyChannels = listOf(
    "Harbour News" to "UK | News", "Northlight One" to "UK | General", "Summit Sport" to "UK | Sport", "Kite Kids" to "UK | Kids",
    "Meridian Films" to "UK | Films", "Orbit Nature" to "UK | Documentary", "Lantern Music" to "UK | Music", "Tidal Local" to "UK | General",
    "Copper Comedy" to "UK | General", "Juniper World" to "UK | Sport", "Lakeside TV" to "UK | General", "Old Harbour TV" to "UK | General",
    "Alpenblick" to "DE | General", "Bergfilm" to "DE | Filme", "Étoile Sport" to "FR | Sport", "Ελλάδα Ένα" to "GR | General",
) + (1..40).map { "Relay $it" to "UK | Regions" }
private val ManyShows = listOf(
    "Morning Table" to "The Long Coast", "Quiz at the Pier" to "Island Bakery", "City v Rovers" to "Rally of the North", "Paper Boats" to "Story Hour",
    "The Quiet Crease" to "Night Train", "The Long Coast" to "Ice Roads", "Night Ferry live" to "Studio Nine", "Island Bakery" to "Garden Hour",
    "Kitchen Shift" to "Second Half", "City v Rovers" to "Harbour v Orbit United", "Garden Hour" to "Late Show", "Old Boats" to "Lighthouse",
    "Hüttenabend" to "Wetter", "Der Gipfel" to "Die Hütte", "Lakers Town v Pine FC" to "Tennis en direct",
)
