package com.nuvio.app.features.livetv

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvPortalTest {
    private val xtream = LiveTvLogin(LiveTvLoginKind.Xtream, "http://tv.test:8080", "me", "p w")
    private val stalker = LiveTvLogin(LiveTvLoginKind.Stalker, "http://box.test/c", mac = "00:1A:79:00:00:01")

    /** Answers by the `action` in the link; no action is the account itself. */
    private class Server(private val answers: Map<String, String>) {
        val asked = mutableListOf<String>()
        val request: PortalRequest = { url, _ ->
            val action = url.substringAfter("action=", "").substringBefore('&')
            asked += action
            answers[action] ?: throw LiveTvException(LiveTvProblem.Refused)
        }
    }

    private suspend fun channels(login: LiveTvLogin, server: Server) =
        parseLiveTvPlaylist(LiveTvPortal(login, server.request).playlist().asSequence(), "list")

    @Test
    fun anXtreamAccountBecomesChannelsWithAGuide() = runTest {
        val server = Server(
            mapOf(
                "" to """{"user_info":{"auth":1,"allowed_output_formats":["m3u8","ts"]}}""",
                "get_live_categories" to """[{"category_id":"3","category_name":"News"}]""",
                "get_live_streams" to """[{"name":"One \"HD\"","stream_id":12,"num":7,"epg_channel_id":"one.test","category_id":"3",
                    "stream_icon":"http://logo.test/1.png"},{"name":"No id"}]""",
            ),
        )
        val parsed = channels(xtream, server)
        val channel = parsed.channels.single()
        assertEquals("One \"HD\"", channel.name)
        assertEquals("http://tv.test:8080/live/me/p%20w/12.ts", channel.streamUrl)
        assertEquals(listOf("News", "one.test", "http://logo.test/1.png"), listOf(channel.group, channel.guideId, channel.logoUrl))
        assertEquals("7", channel.number)
        assertEquals(listOf("http://tv.test:8080/xmltv.php?username=me&password=p%20w"), parsed.guideUrls)
    }

    @Test
    fun anAccountThatMayOnlyUseHlsGetsHls() = runTest {
        val server = Server(
            mapOf(
                "" to """{"user_info":{"auth":1,"allowed_output_formats":["m3u8"]}}""",
                "get_live_categories" to "[]",
                "get_live_streams" to """[{"name":"One","stream_id":"1"}]""",
            ),
        )
        assertEquals("hls", channels(xtream, server).channels.single().streamType)
    }

    @Test
    fun aWrongLoginSaysSo() = runTest {
        val server = Server(mapOf("" to """{"user_info":{"auth":0}}"""))
        assertEquals(LiveTvProblem.WrongLogin, assertFailsWith<LiveTvException> { LiveTvPortal(xtream, server.request).playlist() }.problem)
    }

    @Test
    fun anAnswerThatIsNoJsonIsNoPlaylist() = runTest {
        val server = Server(mapOf("" to "<html>secret</html>"))
        val error = assertFailsWith<LiveTvException> { LiveTvPortal(xtream, server.request).playlist() }
        assertEquals(LiveTvProblem.NotAPlaylist, error.problem)
        assertTrue("secret" !in error.stackTraceToString())
    }

    @Test
    fun aStalkerPortalGivesChannelsAndALinkForEachViewing() = runTest {
        LiveTvPortal.forgetSession()
        val server = Server(
            mapOf(
                "handshake" to """{"js":{"token":"abc"}}""",
                "get_profile" to """{"js":{}}""",
                "get_genres" to """{"js":[{"id":"7","title":"Sport"}]}""",
                "get_all_channels" to """{"js":{"data":[
                    {"name":"Made for you","cmd":"ffmpeg http://localhost/ch/5_","tv_genre_id":"7","use_http_tmp_link":"0"},
                    {"name":"Open","number":"12","cmd":"ffrt http://cdn.test/6.m3u8"}]}}""",
                "create_link" to """{"js":{"cmd":"ffmpeg http://cdn.test/5?token=now"}}""",
            ),
        )
        val (made, open) = channels(stalker, server).channels
        assertTrue(made.needsLink)
        assertEquals("Sport", made.group)
        assertEquals(listOf(null, "12"), listOf(made.number, open.number))
        assertEquals("http://cdn.test/6.m3u8", open.streamUrl)
        assertEquals("http://cdn.test/5?token=now", LiveTvPortal(stalker, server.request).streamLink(made.streamUrl))
        assertEquals(1, server.asked.count { it == "handshake" })
    }

    @Test
    fun aChannelThatBrokeOffGetsANewLinkOnlyFromAPortal() = runTest {
        val channel = LiveTvChannel(id = "1", name = "One", streamUrl = StalkerScheme + "one")
        var asked = 0
        val portal: suspend (LiveTvChannel) -> LiveTvChannel = { it.copy(streamUrl = "http://cdn.test/1?token=${++asked}") }
        LiveTvPlayback.made("http://cdn.test/1?token=0", channel)
        assertEquals("http://cdn.test/1?token=0", LiveTvPlayback.address("http://cdn.test/1?token=0"))
        repeat(2) { LiveTvPlayback.renew("http://cdn.test/1?token=0", portal) }
        assertEquals("http://cdn.test/1?token=2", LiveTvPlayback.address("http://cdn.test/1?token=0"))
        // A portal that doesn't answer leaves the link as it is.
        assertNull(LiveTvPlayback.renew("http://cdn.test/1?token=0") { throw LiveTvException(LiveTvProblem.Refused) })
        assertEquals("http://cdn.test/1?token=2", LiveTvPlayback.address("http://cdn.test/1?token=0"))
        assertNull(LiveTvPlayback.renew("http://tv.test/2", portal))
        assertEquals("http://tv.test/2", LiveTvPlayback.address("http://tv.test/2"))
    }

    @Test
    fun aStalkerChannelKeepsItsIdWhenItsCommandChanges() = runTest {
        suspend fun portal(channels: String): List<LiveTvChannel> {
            LiveTvPortal.forgetSession()
            val answers = mapOf(
                "handshake" to """{"js":{"token":"abc"}}""",
                "get_profile" to """{"js":{}}""",
                "get_genres" to """{"js":[]}""",
                "get_all_channels" to """{"js":{"data":[$channels]}}""",
            )
            return channels(stalker, Server(answers)).channels
        }
        fun row(id: Int, name: String, token: String) = """{"id":"$id","name":"$name","cmd":"ffmpeg http://cdn.test/$name?token=$token"}"""

        val before = portal(row(1, "One", "old") + "," + row(2, "Two", "old"))
        val after = portal(row(2, "Two", "new") + "," + row(1, "One", "new"))
        assertEquals(before.associate { it.name to it.id }, after.associate { it.name to it.id })
        assertEquals("http://cdn.test/One?token=new", after.last().streamUrl)
        assertEquals(2, portal(row(0, "One", "x") + "," + row(0, "Two", "x")).distinctBy { it.id }.size)
    }

    @Test
    fun anOlderPortalIsReadPageByPage() = runTest {
        LiveTvPortal.forgetSession()
        var page = 0
        val request: PortalRequest = { url, _ ->
            when (url.substringAfter("action=").substringBefore('&')) {
                "handshake" -> """{"js":{"token":"abc"}}"""
                "get_ordered_list" -> """{"js":{"total_items":3,"data":[{"name":"C${++page}","cmd":"http://cdn.test/$page"},{"name":"D$page","cmd":"http://cdn.test/d$page"}]}}"""
                else -> """{"js":{}}"""
            }
        }
        assertEquals(5, LiveTvPortal(stalker, request).playlist().count { it.startsWith("#EXT") })
        assertEquals(2, page)
    }

    @Test
    fun whatTheUserTypesIsTidiedUp() {
        fun login(kind: LiveTvLoginKind, server: String, mac: String = "") = liveTvLogin(kind, server, " me ", "pw", mac)
        assertEquals("http://tv.test:80", login(LiveTvLoginKind.Xtream, "tv.test:80/player_api.php?username=me")?.server)
        assertEquals("me", login(LiveTvLoginKind.Xtream, "tv.test")?.username)
        assertEquals("00:1A:79:AB:CD:EF", login(LiveTvLoginKind.Stalker, "http://box.test/c/", "00-1a-79-ab-cd-ef")?.mac)
        assertNull(login(LiveTvLoginKind.Stalker, "http://box.test", "00:1A"))
        assertNull(liveTvLogin(LiveTvLoginKind.Xtream, "tv.test", "me", "", ""))
        assertEquals("http://box.test/portal.php", stalkerEndpoints("http://box.test/c").first())
        assertEquals(listOf("http://box.test/x/load.php"), stalkerEndpoints("http://box.test/x/load.php"))
    }
}

class LiveTvReminderTest {
    private fun at(startMs: Long, channel: String = "a") = LiveTvReminder(channel, "Channel", "Programme", startMs)

    @Test
    fun aSecondTapTakesTheReminderAway() {
        val one = emptyList<LiveTvReminder>().toggled(at(500), nowMs = 0)
        assertEquals(listOf(at(500)), one)
        assertEquals(emptyList(), one.toggled(at(500).copy(title = "Renamed"), nowMs = 0))
    }

    @Test
    fun remindersStayInOrderAndOldOnesGo() {
        val list = listOf(at(100), at(900)).toggled(at(500, "b"), nowMs = 200)
        assertEquals(listOf(500L, 900L), list.map { it.startMs })
    }
}
