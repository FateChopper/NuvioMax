package com.nuvio.app.features.debrid

import com.nuvio.app.features.debrid.TorBoxMusicResult.NotConnected
import com.nuvio.app.features.debrid.TorBoxMusicResult.Pending
import com.nuvio.app.features.debrid.TorBoxMusicResult.Ready
import com.nuvio.app.features.debrid.TorBoxMusicResult.Unavailable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

private const val Path = "recording-a/disc%201/01.flac"
private const val Stable = "https://archive.org/download/$Path"
private const val Mirror = "https://ia801234.us.archive.org/33/items/$Path"
private const val Signed = "https://cdn.torbox.app/signed"
private const val Key = "private-user-secret"

private fun <T> success(data: T) = DebridApiResponse(200, TorboxEnvelopeDto(success = true, data = data), "")

private fun ready(id: Long = 7L, url: String? = Mirror, files: List<WebAudioFile> = listOf(WebAudioFile(0L, "01.flac"))) =
    WebAudioJob(id = id, original = url, state = "cached", finished = true, present = true, files = files)

private class Fixture {
    val clock = TestTimeSource()
    var active = true
    var pages = 0
    var submissions = 0
    var checks = 0
    var refreshes = 0
    val links = mutableListOf<Pair<String, String?>>()
    var listing: List<WebAudioJob> = emptyList()
    var created: TorboxResponse<WebAudioAdd> = success(WebAudioAdd(7L, ready()))
    var details = ready()
    var link = Signed
    var afterSubmission = {}
    var afterCheck = {}
    val store = TorBoxWebAudioStore(
        page = { key, _, _ ->
            check(key == Key)
            pages++
            yield()
            success(listing)
        },
        add = { key, direct, label ->
            check(key == Key && direct == Mirror && label.endsWith(".flac"))
            submissions++
            yield()
            afterSubmission()
            created
        },
        item = { key, id ->
            check(key == Key && id == 7L)
            checks++
            afterCheck()
            success(details)
        },
        download = { key, web, file ->
            check(key == Key)
            links += web to file
            success(link)
        },
        refresh = { refreshes++ },
        clock = clock,
    )
    suspend fun get(direct: String? = Mirror) = store.lookup(Stable, direct, Key) { active }
}

class TorBoxMusicCacheTest {
    @Test
    fun onlyTheSameArchiveRecordingOnAnApprovedMirrorMayBeSubmitted() = runTest {
        val setup = Fixture()
        for (invalid in listOf(
            Mirror.replace("https:", "http:"),
            Mirror.replace("archive.org/", "archive.org.evil.invalid/"),
            Mirror.replace("archive.org/", "archive.org@evil.invalid/"),
            Mirror.replace("recording-a", "recording-b"),
            Mirror.replace("%20", "%2F"),
            Mirror.replace("01.flac", "02.flac"),
            Mirror.replace("01.flac", "%2E%2E/01.flac"),
            Mirror + "?token=bad",
            Stable,
        )) assertEquals(Unavailable, setup.get(invalid))
        assertEquals(0, setup.pages)
        assertEquals(0, setup.submissions)
    }

    @Test
    fun concurrentTapsUseOnePostAndResolveFileZeroFromCreateDetails() = runTest {
        val f = Fixture()
        f.created = DebridApiJson.json.decodeFromString<TorboxEnvelopeDto<WebAudioAdd>>(
            """{"success":true,"data":{"webdownload_id":7,"details":{"id":7,"download_state":"cached",
                "download_present":true,"download_finished":true,"original_url":"$Mirror",
                "files":[{"id":0,"short_name":"01.flac","infected":false,"zipped":false}]}}}"""
        ).let { DebridApiResponse(200, it, "") }
        val results = List(12) { async { f.get() } }.awaitAll()
        results.forEach { assertEquals(Signed, assertIs<Ready>(it).link) }
        assertEquals(1, f.pages)
        assertEquals(1, f.submissions)
        assertEquals(0, f.checks)
        assertEquals(listOf<Pair<String, String?>>("7" to "0"), f.links)
        assertEquals(1, f.refreshes)
        f.store.invalidate(Stable)
        assertIs<Ready>(f.get())
        assertEquals(2, f.links.size)
        assertEquals(1, f.submissions)
        assertEquals(1, f.refreshes)
    }

    @Test
    fun aPlaylistNeedsOnlyOneAccountListingAndOneRefreshInTheSameWindow() = runTest {
        var pages = 0
        var posts = 0
        var refreshes = 0
        val store = TorBoxWebAudioStore(
            page = { _, _, _ -> pages++; success(emptyList()) },
            add = { _, url, _ ->
                val id = (++posts).toLong()
                success(WebAudioAdd(id, ready(id, url)))
            },
            download = { _, _, _ -> success(Signed) },
            refresh = { refreshes++ },
        )
        repeat(5) { number ->
            val stable = Stable.replace("recording-a", "recording-$number")
            val direct = Mirror.replace("recording-a", "recording-$number")
            assertIs<Ready>(store.lookup(stable, direct, Key) { true })
        }
        assertEquals(5, posts)
        assertEquals(1, pages)
        assertEquals(1, refreshes)
    }

    @Test
    fun aFailedListingCannotBeMistakenForAnEmptyAccount() = runTest {
        var posted = false
        val store = TorBoxWebAudioStore(
            page = { _, _, _ -> DebridApiResponse(503, null, "") },
            add = { _, _, _ -> posted = true; success(WebAudioAdd(7L)) },
        )
        assertEquals(Unavailable, store.lookup(Stable, Mirror, Key) { true })
        assertFalse(posted)
    }

    @Test
    fun pendingJobsArePolledOnDemandOnlyAndKeepTheirOwnFileId() = runTest {
        val f = Fixture()
        f.created = success(WebAudioAdd(7L))
        f.details = WebAudioJob(7L, state = "downloading", finished = false)
        assertEquals(Unavailable, f.get(null))
        assertEquals(0, f.submissions)
        assertEquals(Pending, f.get())
        assertEquals(Pending, f.get(null))
        assertEquals(0, f.checks)
        f.clock += 5.seconds
        assertEquals(Pending, f.get())
        assertEquals(1, f.checks)
        assertTrue(f.links.isEmpty())
        f.details = ready(files = listOf(WebAudioFile(34L, "dir/01.flac")))
        f.clock += 5.seconds
        assertIs<Ready>(f.get(null))
        assertEquals(1, f.submissions)
        assertEquals(2, f.checks)
        assertEquals("34", f.links.single().second)
    }

    @Test
    fun aDifferentMirrorAndAnUnrelatedFileWithSameBasenameAreHandledAcrossRestarts() = runTest {
        val f = Fixture()
        f.listing = listOf(ready(7L, Mirror.replace("ia801234.us", "dn909987")), ready(9L, Mirror.replace("recording-a", "other")))
        assertIs<Ready>(f.get(null))
        assertEquals(0, f.submissions)
        assertEquals("7", f.links.single().first)
    }

    @Test
    fun aQueuedJobWithoutOriginalUrlIsRecognizedByTheExactStableName() = runTest {
        val f = Fixture()
        val name = checkNotNull(ArchiveAudioPath.of(Stable, Mirror)).label
        f.listing = listOf(WebAudioJob(7L, name = name, state = "downloading"))
        f.details = WebAudioJob(7L, name = name, state = "downloading")
        assertEquals(Pending, f.get())
        assertEquals(0, f.submissions)
        assertTrue(f.links.isEmpty())
    }

    @Test
    fun wrongMissingAmbiguousAndInfectedFilesNeverGetALink() = runTest {
        for (job in listOf(
            ready(id = 8L), ready(url = Mirror.replace("01", "02")),
            ready(files = listOf(WebAudioFile(7L, "02.flac"))),
            ready(files = listOf(WebAudioFile(null, "01.flac"))),
            ready(files = listOf(WebAudioFile(1L, "01.flac", infected = true))),
            ready(files = listOf(WebAudioFile(1L, "01.flac"), WebAudioFile(2L, "01.flac"))),
            WebAudioJob(7L, state = "failed (downloading)"),
        )) {
            val f = Fixture()
            f.created = success(WebAudioAdd(7L, job))
            assertEquals(Unavailable, f.get())
            assertTrue(f.links.isEmpty())
        }
    }

    @Test
    fun profileChangesInvalidateBothTheSubmissionAndTheReadOnlyPath() = runTest {
        val first = Fixture()
        first.afterSubmission = { first.active = false }
        assertEquals(NotConnected, first.get())
        assertTrue(first.links.isEmpty())
        val second = Fixture()
        second.listing = listOf(ready())
        second.afterCheck = { second.active = false }
        assertEquals(NotConnected, second.get(null))
        assertTrue(second.links.isEmpty())
        assertEquals(0, second.refreshes)
    }

    @Test
    fun invalidLinksAndFailedCreationDoNotLeakTokensOrRepeatPosts() = runTest {
        for (link in listOf("http://server.invalid/file", "https://server.invalid/$Key")) {
            val f = Fixture()
            f.link = link
            assertEquals(Unavailable, f.get())
            assertFalse(f.get().toString().contains(Key))
        }
        val f = Fixture()
        f.created = DebridApiResponse(429, null, "")
        assertEquals(Unavailable, f.get())
        f.clock += 31.seconds
        assertEquals(Unavailable, f.get())
        assertEquals(1, f.submissions)
        f.created = success(WebAudioAdd(7L, ready()))
        f.clock += 1.minutes
        assertIs<Ready>(f.get())
        assertEquals(2, f.submissions)
    }
}
