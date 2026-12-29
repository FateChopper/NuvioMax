package com.nuvio.app.features.livetv

import android.app.Application
import android.net.Uri
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.core.sync.LiveTvAgreement
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiveTvRepositoryTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private var guide: () -> Buffer = { gzip(guideNow()) }
    private var playlist: () -> MockResponse = { MockResponse().setBody(Playlist) }
    private val server = MockWebServer()

    /** The one that the Xtream provider takes. */
    private var password = "old"
    private var isDown = false
    private val files get() = File(context.filesDir, "live_tv").listFiles().orEmpty().toList()

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/get.php") -> playlist()
                    path.startsWith("/player_api.php") && isDown -> MockResponse().setResponseCode(500)
                    path.startsWith("/player_api.php") -> if ("password=$password" in path) MockResponse().setBody(xtream(path)) else MockResponse().setResponseCode(403)
                    path.startsWith("/xmltv.php") -> MockResponse().setBody(guide())
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        FoldProfileStorage.initialize(context)
        LiveTvFiles.wipe(context)
        LiveTvRepository.clearLocalState()
        listOf(1, 2).forEach(LiveTvRepository::forgetProfile)
        saveShared(null)
        LiveTvRepository.activate(1)
    }

    @After
    fun stop() {
        LiveTvRepository.clearLocalState()
        server.shutdown()
    }

    private val link get() = server.url("/get.php?username=someuser&password=somepass&type=m3u_plus").toString()
    private val state get() = LiveTvRepository.state.value

    @Test
    fun addsAPlaylistWithItsGuide() = runBlocking {
        assertNull(LiveTvRepository.add(link, name = "", guideUrl = ""))
        assertEquals(listOf("One", "Two"), state.channels.map { it.name })
        assertEquals(server.hostName, state.playlists.single().name)
        waitFor { !state.guide.isEmpty }
        assertEquals("On & now", state.guide.nowOn(state.channels[0], System.currentTimeMillis())?.title)
        assertEquals("After", state.guide.nextOn(state.channels[0], System.currentTimeMillis())?.title)
        assertEquals(LiveTvUserAgent, requests.first().getHeader("User-Agent"))
    }

    @Test
    fun aSyncedPlaylistIsReadOnceLiveTvIsOpen() = runBlocking {
        val synced = LiveTvPlaylist("synced", "From the TV", url = link, updatedAtMs = System.currentTimeMillis())
        assertTrue(LiveTvRepository.applySync(1, emptyList(), listOf(synced)))
        assertTrue(requests.isEmpty())
        LiveTvRepository.open()
        waitFor { state.channels.size == 2 && state.busy.isEmpty() }
        assertEquals(1, requests.count { it.path.orEmpty().startsWith("/get.php") })
        assertFalse(LiveTvRepository.applySync(2, state.playlists, emptyList()), "another profile")
        assertTrue(LiveTvRepository.applySync(1, state.playlists, emptyList()))
        assertTrue(state.channels.isEmpty() && files.isEmpty())
    }

    @Test
    fun aReminderFindsItsChannelBeforeTheGuideIsThere() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        val id = state.channels[1].id
        waitFor { !state.guide.isEmpty }
        LiveTvRepository.clearLocalState()
        File(context.cacheDir, "live_tv_guide").deleteRecursively()
        val answer = CountDownLatch(1)
        guide = {
            answer.await(20, TimeUnit.SECONDS)
            gzip(guideNow())
        }
        LiveTvRepository.activate(1)
        assertEquals("Two", withTimeout(5_000) { LiveTvRepository.awaitChannel(id) }?.name)
        assertTrue(state.guide.isEmpty)
        answer.countDown()
        assertNull(withTimeout(15_000) { LiveTvRepository.awaitChannel("not there") })
    }

    @Test
    fun everyProfileHasThePlaylistsAndItsOwnFavourites() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        LiveTvRepository.toggleFavourite(state.channels[1].id)
        val asked = requests.count { it.path!!.startsWith("/get.php") }
        LiveTvRepository.activate(2)
        assertEquals("Mine", state.playlists.single().name)
        assertEquals(2, state.channels.size, "the channels stay")
        assertTrue(state.favourites.isEmpty())
        LiveTvRepository.forgetProfile(2)
        LiveTvRepository.clearLocalState()
        LiveTvRepository.activate(1)
        assertTrue(state.channels.isEmpty(), "channels are read when Live TV opens")
        LiveTvRepository.open()
        waitFor { state.channels.isNotEmpty() }
        LiveTvRepository.show(LiveTvFilter.Favourites)
        assertEquals(listOf("Two"), state.shown().map { it.name })
        assertEquals(asked, requests.count { it.path!!.startsWith("/get.php") }, "a fresh playlist is not downloaded again")
    }

    @Test
    fun playlistsOfBeta13AreJoinedAndFavouritesFollow() = runBlocking {
        // Both profiles have the same link, and the second one has a file besides.
        val now = System.currentTimeMillis()
        val lines = Playlist.lines()
        listOf("first", "second", "file").forEach { LiveTvFiles.keep(it, lines) {} }
        val two = LiveTvFiles.read("second").channels[1].id
        val reminder = LiveTvReminder(two, "Two", "Later", now + 3_600_000)
        saveOwn(1, LiveTvLibrary(listOf(LiveTvPlaylist("first", "Mine", url = link, updatedAtMs = now))))
        val own = listOf(LiveTvPlaylist("second", "Again", url = link, updatedAtMs = now), LiveTvPlaylist("file", "A file"))
        saveOwn(2, LiveTvLibrary(own, favourites = listOf(two), reminders = listOf(reminder), wall = listOf(two), recent = listOf(two)))
        LiveTvRepository.clearLocalState()
        LiveTvRepository.activate(1)
        assertEquals(listOf("Mine", "A file"), state.playlists.map { it.name })
        assertEquals(mapOf("first" to 1, "file" to 2), LiveTvRepository.joined())
        waitFor { files.none { it.name == "second" } }

        LiveTvRepository.activate(2)
        LiveTvRepository.open()
        waitFor { state.channels.size == 4 }
        val moved = state.channels[1]
        assertEquals("Two", moved.name)
        assertEquals(LiveTvLibrary(state.playlists, listOf(moved.id), listOf(reminder.copy(channelId = moved.id)), listOf(moved.id), listOf(moved.id)), state.library)

        LiveTvRepository.activate(1)
        LiveTvRepository.remove("first")
        LiveTvRepository.activate(2)
        assertTrue(state.favourites.isEmpty() && state.library.wall.isEmpty(), "a removed playlist leaves nothing in other profiles")
    }

    @Test
    fun failuresSayWhyAndLeaveNothingBehind() = runBlocking {
        playlist = { MockResponse().setResponseCode(403) }
        assertEquals(LiveTvProblem.Refused, LiveTvRepository.add(link, "", ""))
        playlist = { MockResponse().setBody("<html>Hello</html>") }
        assertEquals(LiveTvProblem.NotAPlaylist, LiveTvRepository.add(link, "", ""))
        assertEquals(LiveTvProblem.NotAPlaylist, LiveTvRepository.add("hello", "", ""))
        assertTrue(state.playlists.isEmpty())
        assertTrue(files.isEmpty(), "$files")
    }

    @Test
    fun aFailedUpdateKeepsTheChannels() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        playlist = { MockResponse().setResponseCode(500) }
        val id = state.playlists.single().id
        LiveTvRepository.refresh(id)
        waitFor { id in state.problems }
        assertEquals(2, state.channels.size)
        playlist = { MockResponse().setBody(Playlist.replace("Two", "Second")) }
        LiveTvRepository.refresh(id)
        waitFor { state.channels.any { it.name == "Second" } }
        assertTrue(state.problems.isEmpty())
    }

    @Test
    fun removingOrForgettingDeletesEverything() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        LiveTvRepository.toggleFavourite(state.channels[0].id)
        assertEquals(1, files.size)
        LiveTvRepository.remove(state.playlists.single().id)
        assertEquals(LiveTvLibrary(), state.library)
        assertTrue(files.isEmpty())

        LiveTvRepository.add(link, "Mine", "")
        LiveTvRepository.toggleFavourite(state.channels[0].id)
        LiveTvRepository.forgetProfile(1)
        assertEquals(1, files.size, "the playlists belong to all profiles")
        assertNull(FoldProfileStorage.load(ProfileScopedKey.of("fold_live_tv", 1)))
    }

    @Test
    fun aGroupShowsItsChannels() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        LiveTvRepository.show(LiveTvFilter.Group("News"))
        assertEquals(listOf("One"), state.shown().map { it.name })
    }

    @Test
    fun aLiveLaunchCarriesNoLoginOutsideTheLinkAndIsLiveUntilItEnds() = runBlocking {
        LiveTvRepository.add(link, "", "")
        val channel = state.channels[0]
        val launch = LiveTvPlayback.launch(channel, profileId = 1)
        assertTrue(isLiveTvContent(launch.contentType))
        assertFalse("somepass" in launch.copy(sourceUrl = "").toString())
        LiveTvPlayback.begin(launchId = 1, launch.sourceUrl)
        assertTrue(LiveTvPlayback.isLive(channel.streamUrl))
        LiveTvPlayback.begin(launchId = 2, launch.sourceUrl)
        LiveTvPlayback.end(launchId = 1)
        assertTrue(LiveTvPlayback.isLive(channel.streamUrl), "the old player leaves after the new one started on the same link")
        LiveTvPlayback.end(launchId = 2)
        assertFalse(LiveTvPlayback.isPlaying)
        assertNotNull(LiveTvRepository.channel(channel.id))
        Unit
    }

    @Test
    fun aDamagedFileIsNotAPlaylist() = runBlocking {
        playlist = { MockResponse().setBody(cutOff(Playlist)) }
        assertEquals(LiveTvProblem.NotAPlaylist, LiveTvRepository.add(link, "", ""))

        val picked = Uri.parse("content://files/list.m3u.gz")
        shadowOf(context.contentResolver).registerInputStream(picked, cutOff(Playlist).inputStream())
        assertNull(LiveTvFiles.import(context, picked))
        assertTrue(files.isEmpty(), "$files")
    }

    @Test
    fun aDamagedCopyIsDownloadedAgain() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        files.single().writeBytes(cutOff(Playlist).readByteArray())
        LiveTvRepository.clearLocalState()
        LiveTvRepository.activate(1)
        LiveTvRepository.open()
        waitFor { state.channels.size == 2 }
    }

    @Test
    fun aDamagedGuideIsAnOrdinaryFailure() = runBlocking {
        guide = { Buffer().write(byteArrayOf(0x1f, 0x8b.toByte(), 0)) }
        val problem = assertFailsWith<LiveTvException> {
            LiveTvFiles.guide(server.url("/xmltv.php").toString(), emptyList(), nowMs = 0, maxAgeMs = 0)
        }
        assertEquals(LiveTvProblem.NotAPlaylist, problem.problem)
    }

    @Test
    fun aPlaylistCannotFillTheMemory() = runBlocking {
        playlist = {
            val lines = (1..80).joinToString("", prefix = "#EXTM3U\n") { "#EXTINF:-1,${"n".repeat(900_000)}\nhttp://tv.test/$it.ts\n" }
            MockResponse().setBody(gzip(lines))
        }
        assertEquals(LiveTvProblem.TooLarge, LiveTvRepository.add(link, "", ""))
        playlist = { MockResponse().setBody(gzip(Playlist.replace("Two", "2".repeat(2 * 1024 * 1024)))) }
        assertEquals(LiveTvProblem.NotAPlaylist, LiveTvRepository.add(link, "", ""))
    }

    @Test
    fun aPageInsteadOfThePlaylistDoesNotReplaceIt() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        playlist = { MockResponse().setBody("<html>Log in</html>") }
        val id = state.playlists.single().id
        LiveTvRepository.refresh(id)
        waitFor { state.problems[id] == LiveTvProblem.NotAPlaylist }

        LiveTvRepository.clearLocalState()
        LiveTvRepository.activate(1)
        LiveTvRepository.open()
        waitFor { state.channels.size == 2 }
    }

    @Test
    fun aGroupThatIsGoneShowsAllChannels() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        LiveTvRepository.show(LiveTvFilter.Group("Sport"))
        LiveTvRepository.refresh(state.playlists.single().id)
        waitFor { state.busy.isEmpty() }
        assertEquals(LiveTvFilter.Group("Sport"), state.filter)

        playlist = { MockResponse().setBody(Playlist.replace("Sport", "Games")) }
        LiveTvRepository.refresh(state.playlists.single().id)
        waitFor { "Games" in state.groups }
        assertEquals(listOf("One", "Two"), state.shown().map { it.name })
    }

    @Test
    fun anUpdateDoesNotBringBackAPlaylistThatIsGone() = runBlocking {
        val endings = mapOf<String, (String) -> Unit>(
            "removed" to LiveTvRepository::remove,
            "signed out" to {
                saveShared(null)
                LiveTvFiles.wipe(context)
                LiveTvRepository.clearLocalState()
            },
        )
        endings.forEach { (name, end) ->
            LiveTvRepository.activate(1)
            updateDuring(end)
            assertTrue(files.isEmpty(), "$name: $files")
        }
    }

    @Test
    fun anUpdateKeepsThePlaylistOfTheProfileLeftBehind() = runBlocking {
        updateDuring { LiveTvRepository.activate(2) }
        assertEquals(1, files.size)
    }

    /** Adds a playlist and calls [action] with its id while an update of it waits for the server. */
    private suspend fun updateDuring(action: (String) -> Unit) {
        playlist = { MockResponse().setBody(Playlist) }
        assertNull(LiveTvRepository.add(link, "Mine", ""))
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        playlist = {
            asked.countDown()
            answer.await()
            MockResponse().setBody(Playlist)
        }
        val id = state.playlists.single().id
        LiveTvRepository.refresh(id)
        assertTrue(asked.await(10, TimeUnit.SECONDS))
        action(id)
        answer.countDown()
        Thread.sleep(1_000) // the download ends unseen
    }

    @Test
    fun theFirstChannelsShowWhileTheRestArrives() = runBlocking {
        val long = longPlaylist(channels = 3_000)
        playlist = { MockResponse().setBody(long).throttleBody(long.length / 4L, 500, TimeUnit.MILLISECONDS) }
        assertNull(LiveTvRepository.add(link, "Mine", ""))
        assertTrue(state.channels.size in 200 until 3_000, "${state.channels.size}")
        assertTrue(state.playlists.single().id in state.busy)
        waitFor { state.busy.isEmpty() }
        assertEquals(3_000, state.channels.size)
        assertEquals(1, files.size)
    }

    @Test
    fun aPlaylistThatBreaksOffKeepsItsFirstChannelsAndIsReadAgain() = runBlocking {
        val long = longPlaylist(channels = 20_000)
        playlist = {
            MockResponse().setBody(long).throttleBody(long.length / 4L, 200, TimeUnit.MILLISECONDS)
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        }
        assertNull(LiveTvRepository.add(link, "Mine", ""))
        waitFor { state.problems.values.singleOrNull() == LiveTvProblem.NoConnection && state.busy.isEmpty() }
        assertTrue(state.channels.isNotEmpty())
        assertTrue(files.isEmpty(), "$files")
        playlist = { MockResponse().setBody(Playlist) }
        LiveTvRepository.activate(2)
        LiveTvRepository.activate(1)
        LiveTvRepository.open()
        waitFor { state.channels.map { it.name } == listOf("One", "Two") }
    }

    @Test
    fun aPlaylistRemovedWhileItArrivesLeavesNothing() = runBlocking {
        val long = longPlaylist(channels = 3_000)
        playlist = { MockResponse().setBody(long).throttleBody(long.length / 4L, 200, TimeUnit.MILLISECONDS) }
        LiveTvRepository.add(link, "Mine", "")
        LiveTvRepository.remove(state.playlists.single().id)
        Thread.sleep(1_500)
        assertEquals(LiveTvLibrary(), state.library)
        assertTrue(state.channels.isEmpty() && state.busy.isEmpty())
        assertTrue(files.isEmpty(), "$files")
    }

    @Test
    fun onlyTheChannelsAreStored() = runBlocking {
        playlist = { MockResponse().setBody(Playlist + "#EXTINF:-1,Film\nhttp://tv.test/movie/someuser/somepass/3.mkv\n") }
        LiveTvRepository.add(link, "Mine", "")
        assertFalse("/movie/" in files.single().readText())
        assertEquals(state.channels, LiveTvFiles.read(state.playlists.single().id).channels)
    }

    @Test
    fun nothingOfAnAccountIsLeftForTheNextOne() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        val before = state.playlists
        val session = LiveTvRepository.session
        LiveTvRepository.wipe {
            // What may still end or start while the storage goes: a download, a sync and the page itself.
            saveShared(null)
            LiveTvFiles.wipe(context)
            LiveTvRepository.edit(before.single().id, "Again", "")
            LiveTvRepository.activate(1)
            assertFalse(LiveTvRepository.applySync(1, emptyList(), before))
            LiveTvRepository.toggleFavourite("livetv:1")
        }
        assertNull(FoldProfileStorage.load(ProfileScopedKey.of("fold_live_tv_shared", 1)))

        // The next account is there, and only then the old one's sync gets its answer.
        LiveTvRepository.activate(1, session)
        assertNull(state.profileId)
        LiveTvRepository.activate(1)
        assertFalse(LiveTvRepository.applySync(1, emptyList(), before, session))
        assertTrue(state.playlists.isEmpty())
        assertNull(LiveTvRepository.add(link, "Next", ""), "the next account can add its own")
        assertEquals("Next", state.playlists.single().name)
    }

    @Test
    fun aPlaylistThatArrivesAfterSignOutIsNotTheNextAccounts() = runBlocking {
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        playlist = {
            asked.countDown()
            answer.await(20, TimeUnit.SECONDS)
            MockResponse().setBody(longPlaylist(channels = 500))
        }
        val adding = async(Dispatchers.Default) { LiveTvRepository.add(link, "Mine", "") }
        assertTrue(asked.await(10, TimeUnit.SECONDS))
        LiveTvRepository.wipe {
            saveShared(null)
            LiveTvFiles.wipe(context)
        }
        LiveTvRepository.activate(1)
        answer.countDown()
        withTimeout(10_000) { adding.await() }
        Thread.sleep(500)
        assertTrue(state.playlists.isEmpty() && files.isEmpty(), "$files")
    }

    @Test
    fun aRestartShowsTheSavedGuideWithoutReadingTheFileAgain() = runBlocking {
        LiveTvRepository.add(link, "Mine", "")
        waitFor { !state.guide.isEmpty }
        val folder = File(context.cacheDir, "live_tv_guide")
        waitFor { folder.listFiles().orEmpty().any { it.name.endsWith(".saved") } }
        folder.listFiles().orEmpty().filterNot { it.name.endsWith(".saved") }.forEach { it.delete() }
        val asked = requests.size
        LiveTvRepository.clearLocalState()
        LiveTvRepository.activate(1)
        LiveTvRepository.open()
        waitFor { !state.guide.isEmpty }
        assertEquals("On & now", state.guide.nowOn(state.channels[0], System.currentTimeMillis())?.title)
        assertEquals("After", state.guide.nextOn(state.channels[0], System.currentTimeMillis())?.title)
        Thread.sleep(300)
        assertEquals(asked, requests.size)
        assertNull(LiveTvFiles.savedGuide(server.url("/xmltv.php?username=someuser&password=somepass").toString(), state.channels.take(1)))
    }

    @Test
    fun loadingWaitsForAChannelThatIsStarting() = runBlocking {
        val channel = LiveTvChannel(id = "livetv:1", name = "One", streamUrl = "http://tv.test/1")
        LiveTvPlayback.begin(1, channel.streamUrl)
        val waiting = async(Dispatchers.Default) { LiveTvPlayback.awaitStarted() }
        delay(200)
        assertFalse(waiting.isCompleted)
        LiveTvPlayback.started()
        withTimeout(1_000) { waiting.await() }
        LiveTvPlayback.begin(2, channel.streamUrl)
        LiveTvPlayback.end(1)
        assertNull(withTimeoutOrNull(200) { LiveTvPlayback.awaitStarted() }, "the old player leaves while the new one starts")
        LiveTvPlayback.end(2)
        withTimeout(1_000) { LiveTvPlayback.awaitStarted() }
    }

    @Test
    fun aLearnedStreamTypeIsUsedForLinksLikeIt() {
        fun type(url: String) = LiveTvPlayback.launch(LiveTvChannel(id = "livetv:1", name = "One", streamUrl = url), 1).streamType
        assertNull(type("http://learn.test/u/p/1"))
        LiveTvPlayback.learnType("http://learn.test/u/p/1", isHls = true)
        assertEquals("hls", type("http://learn.test/u/p/2?x=a.b"))
        assertNull(type("http://learn.test/u/p/2.ts"))
        assertNull(type("http://other.test/u/p/2"))
        LiveTvPlayback.learnType("http://learn.test/u/p/2", isHls = false)
        assertNull(type("http://learn.test/u/p/3"))
    }

    @Test
    fun aRefusedPasswordGivesWayToTheOneOfAnotherProfile() = runBlocking {
        fun login(password: String) = LiveTvLogin(LiveTvLoginKind.Xtream, server.url("/").toString().trimEnd('/'), "user", password)
        val now = System.currentTimeMillis()
        val (first, second) = listOf("old", "new").map { it to login(it).xtreamPath }.map { (word, path) ->
            val id = "of-$word"
            LiveTvFiles.keep(id, listOf("#EXTM3U", "#EXTINF:-1,One", "${login(word).server}${path}1.ts", "#EXTINF:-1,Two", "${login(word).server}${path}2.ts")) {}
            LiveTvPlaylist(id, id, updatedAtMs = now, login = login(word)) to LiveTvFiles.read(id).channels[1].id
        }
        saveOwn(1, LiveTvLibrary(listOf(first.first), favourites = listOf(first.second)))
        saveOwn(2, LiveTvLibrary(listOf(second.first), favourites = listOf(second.second)))
        password = "new"
        LiveTvRepository.clearLocalState()
        LiveTvRepository.activate(2)
        assertEquals(listOf("new"), LiveTvRepository.spares().map { it.password })
        waitFor { files.none { it.name == "of-new" } }
        LiveTvRepository.open()
        waitFor { state.playlists.single().login?.password == "new" && state.channels.size == 2 && state.busy.isEmpty() }
        assertTrue(LiveTvRepository.spares().isEmpty() && state.problems.isEmpty())
        listOf(2, 1).forEach { profile ->
            LiveTvRepository.activate(profile)
            waitFor { state.library.favourites == listOf(state.channels[1].id) }
        }
    }

    @Test
    fun addingALoginAgainReplacesItsPassword() = runBlocking {
        val login = LiveTvLogin(LiveTvLoginKind.Xtream, server.url("/").toString().trimEnd('/'), "user", "old")
        assertNull(LiveTvRepository.addLogin(login, "Mine"))
        waitFor { state.busy.isEmpty() }
        val id = state.playlists.single().id
        LiveTvRepository.toggleFavourite(state.channels[1].id)
        password = "new"
        assertEquals(LiveTvProblem.Refused, LiveTvRepository.addLogin(login.copy(password = "typo"), "Other"))
        assertEquals("Mine" to "old", state.playlists.single().let { it.name to it.login?.password })
        assertTrue(state.channels.size == 2 && state.problems.isEmpty())

        assertNull(LiveTvRepository.addLogin(login.copy(password = "new"), ""))
        assertEquals(Triple(id, "Mine", "new"), state.playlists.single().let { Triple(it.id, it.name, it.login?.password) })
        assertTrue(state.channels.all { "/new/" in it.streamUrl })
        waitFor { state.library.favourites == listOf(state.channels[1].id) }

        assertNull(LiveTvRepository.add(link, "Link", ""))
        assertNull(LiveTvRepository.add(link, "Renamed", ""))
        assertEquals(listOf("Mine", "Renamed"), state.playlists.map { it.name })
    }

    @Test
    fun aServerThatIsDownDoesNotCostAPassword() = runBlocking {
        val login = LiveTvLogin(LiveTvLoginKind.Xtream, server.url("/").toString().trimEnd('/'), "user", "old")
        assertNull(LiveTvRepository.addLogin(login, "Mine"))
        val playlists = state.playlists
        assertTrue(LiveTvRepository.applySync(1, playlists, playlists, spares = listOf(login.copy(password = "new"))))
        assertEquals(0, state.playlists.single().updatedAtMs, "it is asked again soon")
        isDown = true
        password = "new"
        LiveTvRepository.refresh(playlists.single().id)
        waitFor { state.problems.isNotEmpty() && state.busy.isEmpty() }
        assertEquals("old", state.playlists.single().login?.password)
        assertEquals(1, LiveTvRepository.spares().size)
        LiveTvRepository.remove(playlists.single().id)
        assertTrue(LiveTvRepository.spares().isEmpty())
    }

    @Test
    fun aListThatCannotBeReadIsNotTakenForAnEmptyOne() = runBlocking {
        LiveTvAgreement.stored.update(1) { LiveTvAgreement("someone", mapOf("a" to "b"), sawAllAtMs = 5) }
        LiveTvRepository.clearLocalState()
        LiveTvRepository.activate(1)
        assertEquals("someone", LiveTvAgreement.stored.of(1).userId)
        saveShared("{broken")
        LiveTvRepository.clearLocalState()
        LiveTvRepository.activate(1)
        assertEquals(LiveTvAgreement(), LiveTvAgreement.stored.of(1))
    }

    private fun xtream(path: String) = when {
        "get_live_categories" in path -> "[]"
        "get_live_streams" in path -> """[{"name":"One","stream_id":1},{"name":"Two","stream_id":2}]"""
        else -> """{"user_info":{"auth":1}}"""
    }

    private fun saveShared(json: String?) = FoldProfileStorage.save(ProfileScopedKey.of("fold_live_tv_shared", 1), json)

    /** As beta.13 kept it. */
    private fun saveOwn(profileId: Int, library: LiveTvLibrary) =
        FoldProfileStorage.save(ProfileScopedKey.of("fold_live_tv", profileId), Json.encodeToString(LiveTvLibrary.serializer(), library))

    private fun longPlaylist(channels: Int) =
        (1..channels).joinToString("", prefix = "#EXTM3U\n") { "#EXTINF:-1 group-title=\"All\",Channel $it\nhttp://tv.test/live/$it.ts\n" }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out: $state" }
            Thread.sleep(10)
        }
    }

    private fun guideNow(): String {
        val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun at(minutes: Int) = format.format(Date(System.currentTimeMillis() + minutes * 60_000L))
        return """<?xml version="1.0" encoding="UTF-8"?><tv>
            <channel id="one.test"><display-name>One</display-name></channel>
            <programme start="${at(-30)}" stop="${at(30)}" channel="one.test"><title lang="en">On &amp; now</title><desc>x</desc></programme>
            <programme start="${at(30)}" stop="${at(60)}" channel="one.test"><title>After</title></programme>
            <programme start="${at(30)}" stop="${at(60)}" channel="else.test"><title>Else</title></programme></tv>"""
    }

    /** A gzip file whose download stopped halfway. */
    private fun cutOff(text: String) = gzip(text).let { Buffer().apply { write(it, it.size / 2) } }

    private fun gzip(text: String) = Buffer().also { buffer -> GZIPOutputStream(buffer.outputStream()).use { it.write(text.toByteArray()) } }

    private companion object {
        const val Playlist = """#EXTM3U
#EXTINF:-1 tvg-id="one.test" group-title="News",One
http://tv.test/live/someuser/somepass/1.ts
#EXTINF:-1 group-title="Sport",Two
http://tv.test/live/someuser/somepass/2.ts
"""
    }
}
