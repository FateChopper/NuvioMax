package com.nuvio.app.features.debrid

import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryPlaybackResult
import com.nuvio.app.features.cloud.RealDebridCloudLibraryProviderApi
import com.nuvio.app.features.streams.StreamClientResolve
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RealDebridTest {
    private val magnet = "magnet:?xt=urn:btih:$HASH"
    private val wanted = StreamClientResolve(infoHash = HASH, fileIdx = null, filename = "Movie.mkv")

    @Test
    fun `a torrent that is ready gives a link and stays`() = runTest {
        val api = FakeRealDebrid(statusAfterSelect = "downloaded")

        val result = resolveRealDebrid("key", magnet, wanted, season = null, episode = null, api = api)

        assertEquals("https://cdn/direct/A", assertIs<DirectDebridResolveResult.Success>(result).url)
        assertTrue(api.deleted.isEmpty())
    }

    @Test
    fun `a torrent that is not ready is removed again`() = runTest {
        val api = FakeRealDebrid(statusAfterSelect = "downloading")

        val result = resolveRealDebrid("key", magnet, wanted, season = null, episode = null, api = api)

        assertEquals(DirectDebridResolveResult.NotCached, result)
        assertEquals(listOf("new"), api.deleted)
    }

    @Test
    fun `a torrent the account holds is used without adding it again`() = runTest {
        val api = FakeRealDebrid(statusAfterSelect = "downloaded", held = listOf(torrent("old", "downloaded", selected = 1)))

        val result = resolveRealDebrid("key", magnet, wanted, season = null, episode = null, api = api)

        assertIs<DirectDebridResolveResult.Success>(result)
        assertEquals(0, api.added)
    }

    @Test
    fun `what the account is still downloading is left alone`() = runTest {
        val api = FakeRealDebrid(statusAfterSelect = "downloading", held = listOf(torrent("own", "downloading", selected = 1)))

        assertEquals(DirectDebridResolveResult.NotCached, resolveRealDebrid("key", magnet, wanted, null, null, api))
        assertEquals(CloudSaveResult.Saved(DebridProviders.RealDebrid), saveToRealDebrid("key", magnet, api))
        assertEquals(0, api.added)
        assertTrue(api.deleted.isEmpty())
    }

    @Test
    fun `a torrent that was there before is never removed`() = runTest {
        // Real-Debrid answers with the one it has, waiting for its files to be chosen.
        val api = FakeRealDebrid("downloading", held = listOf(torrent("new", "waiting_files_selection", selected = 0)))

        assertEquals(DirectDebridResolveResult.NotCached, resolveRealDebrid("key", magnet, wanted, null, null, api))
        assertTrue(api.deleted.isEmpty())
    }

    @Test
    fun `nothing is added when the list does not load`() = runTest {
        val api = FakeRealDebrid("downloaded", listStatus = 429)

        assertEquals(DirectDebridResolveResult.Error, resolveRealDebrid("key", magnet, wanted, null, null, api))
        assertIs<CloudSaveResult.Failed>(saveToRealDebrid("key", magnet, api))
        assertEquals(0, api.added)
    }

    @Test
    fun `a slow magnet gets time to give its files`() = runTest {
        val api = FakeRealDebrid("downloading", emptyAnswers = 6)

        assertEquals(CloudSaveResult.Saved(DebridProviders.RealDebrid), saveToRealDebrid("key", magnet, api))
        assertTrue(api.deleted.isEmpty())
    }

    @Test
    fun `a refused reply does not hide torrents for good`() = runTest {
        val packs = (1..8).map { RealDebridTorrentInfoDto(id = "p$it", filename = "Show $it", status = "downloaded", links = listOf("a$it", "b$it")) }
        val files = listOf(
            RealDebridTorrentFileDto(id = 1, path = "/E01.mkv", bytes = 2, selected = 1),
            RealDebridTorrentFileDto(id = 2, path = "/E02.mkv", bytes = 2, selected = 1),
        )
        val api = FakeRealDebrid("downloaded", held = packs, details = packs.associate { it.id.orEmpty() to it.copy(files = files) })
        val library = RealDebridCloudLibraryProviderApi(api)

        api.infoStatus = 429
        assertEquals(packs.map { it.id }, library.listItems("key").getOrThrow().map { it.id })
        assertTrue(api.infoCalls <= 4)
        api.infoStatus = 0
        assertEquals(packs.size, library.listItems("key").getOrThrow().size)

        api.infoStatus = 200
        assertTrue(library.listItems("key").getOrThrow().all { item -> item.files.map { it.name } == listOf("E01.mkv", "E02.mkv") })
    }

    @Test
    fun `saving picks the videos and leaves the torrent downloading`() = runTest {
        val api = FakeRealDebrid(statusAfterSelect = "downloading")

        assertEquals(CloudSaveResult.Saved(DebridProviders.RealDebrid), saveToRealDebrid("key", magnet, api))
        assertEquals("1", api.selected)
        assertTrue(api.deleted.isEmpty())
    }

    @Test
    fun `the cloud library lists each video of a pack and opens it by its link`() = runTest {
        val pack = RealDebridTorrentInfoDto(
            id = "pack",
            filename = "Show S01",
            status = "downloaded",
            links = listOf("https://real-debrid.com/d/A", "https://real-debrid.com/d/B"),
        )
        val files = listOf(
            RealDebridTorrentFileDto(id = 1, path = "/Show S01/E02.mkv", bytes = 2, selected = 1),
            RealDebridTorrentFileDto(id = 2, path = "/Show S01/sample.nfo", bytes = 1, selected = 0),
            RealDebridTorrentFileDto(id = 3, path = "/Show S01/E01.mkv", bytes = 3, selected = 1),
        )
        val running = torrent("run", "downloading", selected = 1).copy(progress = 42.5, links = emptyList())
        val api = FakeRealDebrid("downloaded", held = listOf(pack, running), details = mapOf("pack" to pack.copy(files = files)))
        val library = RealDebridCloudLibraryProviderApi(api)

        val (packItem, runningItem) = library.listItems("key").getOrThrow()

        assertEquals(listOf("E01.mkv" to "B", "E02.mkv" to "A"), packItem.files.map { it.name to it.id })
        assertEquals(0.425f, runningItem.progressFraction)
        assertTrue(runningItem.playableFiles.isEmpty())
        val opened = library.resolvePlayback("key", packItem, packItem.files.first())
        assertEquals("https://cdn/direct/B", assertIs<CloudLibraryPlaybackResult.Success>(opened).url)
        assertEquals(CloudLibraryPlaybackResult.NotPlayable, library.resolvePlayback("key", packItem, CloudLibraryFile("x", "x.nfo", playable = false)))
    }
}

private const val HASH = "0123456789abcdef0123456789abcdef01234567"

private fun torrent(id: String, status: String, selected: Int) = RealDebridTorrentInfoDto(
    id = id,
    filename = "Movie",
    hash = HASH,
    status = status,
    files = listOf(
        RealDebridTorrentFileDto(id = 1, path = "/Movie.mkv", bytes = 1_000, selected = selected),
        RealDebridTorrentFileDto(id = 2, path = "/readme.txt", bytes = 1, selected = 0),
    ),
    links = if (status == "downloaded") listOf("https://real-debrid.com/d/A") else emptyList(),
)

private class FakeRealDebrid(
    private val statusAfterSelect: String,
    private val held: List<RealDebridTorrentInfoDto> = emptyList(),
    private val details: Map<String, RealDebridTorrentInfoDto> = emptyMap(),
    private val listStatus: Int = 200,
    private var emptyAnswers: Int = 0,
) : RealDebridTorrents {
    /** What asking for one torrent is answered with, 0 for no answer at all. */
    var infoStatus = 200
    var infoCalls = 0
    var added = 0
    var selected: String? = null
    val deleted = mutableListOf<String>()

    override suspend fun listTorrents(apiKey: String) =
        if (listStatus == 200) ok(held) else DebridApiResponse<List<RealDebridTorrentInfoDto>>(listStatus, body = null, rawBody = "{}")

    override suspend fun addMagnet(apiKey: String, magnet: String): DebridApiResponse<RealDebridAddTorrentDto> {
        added++
        return ok(RealDebridAddTorrentDto(id = "new"))
    }

    override suspend fun getTorrentInfo(apiKey: String, id: String): DebridApiResponse<RealDebridTorrentInfoDto> {
        infoCalls++
        check(infoStatus != 0) { "timeout" }
        if (infoStatus != 200) return DebridApiResponse(infoStatus, body = RealDebridTorrentInfoDto(), rawBody = "{}")
        if (emptyAnswers-- > 0) return ok(RealDebridTorrentInfoDto(id = id, status = "magnet_conversion"))
        return ok(
            details[id] ?: held.firstOrNull { it.id == id }
                ?: if (selected == null) torrent(id, "waiting_files_selection", selected = 0) else torrent(id, statusAfterSelect, selected = 1),
        )
    }

    override suspend fun selectFiles(apiKey: String, id: String, files: String): DebridApiResponse<Unit> {
        selected = files
        return ok(Unit)
    }

    override suspend fun unrestrictLink(apiKey: String, link: String) =
        ok(RealDebridUnrestrictLinkDto(download = "https://cdn/direct/${link.substringAfterLast('/')}"))

    override suspend fun deleteTorrent(apiKey: String, id: String): DebridApiResponse<Unit> {
        deleted += id
        return ok(Unit)
    }

    private fun <T> ok(body: T) = DebridApiResponse(status = 200, body = body, rawBody = "")
}
