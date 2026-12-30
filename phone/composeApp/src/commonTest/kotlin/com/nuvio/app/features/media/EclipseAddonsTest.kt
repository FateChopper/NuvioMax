package com.nuvio.app.features.media

import com.nuvio.app.features.addons.RawHttpResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EclipseAddonsTest {
    private var installed = listOf<MusicAddon>()
    private val asked = mutableListOf<String>()
    private var time = 1_000_000L

    private fun addons(vararg answers: Pair<String, Any>): EclipseAddons {
        val left = answers.toMutableList()
        return EclipseAddons({ id -> installed.firstOrNull { it.id == id } }, { time }) { url ->
            asked += url
            val index = left.indexOfFirst { it.first == url }
            // The last answer for an address is repeated.
            val answer = left.getOrNull(index)?.second ?: 404
            if (index >= 0 && left.count { it.first == url } > 1) left.removeAt(index)
            when (answer) {
                is Int -> RawHttpResponse(answer, "", url, "{}", if (answer == 503) mapOf("retry-after" to "2") else emptyMap())
                else -> RawHttpResponse(200, "OK", url, answer as String, emptyMap())
            }
        }
    }

    private val harbour = MusicAddon("com.test/harbour", "Harbour", "https://harbour.test/key 1")

    @Test
    fun addresses() {
        fun address(typed: String) = EclipseAddons.manifestAddress(typed)
        assertEquals("https://a.test/manifest.json", address(" a.test "))
        assertEquals("https://a.test/key/manifest.json?lang=en", address("https://a.test/key/?lang=en"))
        assertEquals("https://a.test/manifest.json", address("eclipse://a.test/manifest.json"))
        assertEquals("https://a.test/manifest.json", address("http://a.test/manifest.json"))
        assertEquals("http://192.168.1.4:7000/manifest.json", address("http://192.168.1.4:7000"))
        assertEquals("https://10.example.test/manifest.json", address("http://10.example.test"))
        assertEquals("http://localhost:7000/manifest.json", address("http://localhost:7000"))
        assertNull(address("my music"))
        assertNull(address("music"))
        assertNull(address(""))
    }

    @Test
    fun manifest() = runTest {
        val addon = addons(
            "https://a.test/key/manifest.json?lang=en" to """{"id":"a","name":"A","version":"1","resources":["search","stream","catalog"],
                "catalogs":[{"id":"top","type":"track","name":"Top"}],
                "settings":[{"key":"quality","type":"select","label":"Quality","default":"high","options":[{"value":"high","label":"High"},{"value":"low","label":"Low"}]},
                {"key":"clean","type":"toggle","label":"Clean","default":false},{"key":"x","type":"later","label":"X"}]}""",
        ).read("https://a.test/key/manifest.json?lang=en")
        assertEquals("https://a.test/key", addon.base)
        assertEquals("lang=en", addon.query)
        assertEquals(listOf(AddonShelf("top", "Top")), addon.shelves)
        assertEquals(listOf("quality" to "high", "clean" to "false"), addon.settings.map { it.key to it.value })
        assertEquals(AudioKind.Music, addon.kind)
    }

    @Test
    fun otherManifests() = runTest {
        val video = """{"id":"v","name":"V","version":"1","resources":["catalog","stream"],"types":["movie"]}"""
        val addons = addons("https://v.test/manifest.json" to video, "https://web.test/manifest.json" to "<html>", "https://list.test/manifest.json" to "[]")
        for (typed in listOf("v.test", "web.test", "list.test", "gone.test", "no address")) assertFailsWith<NotAnAddon>(typed) { addons.read(typed) }
    }

    @Test
    fun search() = runTest {
        val setting = AddonSetting("quality", AddonSetting.Type.Select, "Quality", value = "very high")
        val addon = harbour.copy(base = "https://h.test", query = "lang=en", settings = listOf(setting, setting.copy(key = "empty", value = "")))
        val results = addons(
            "https://h.test/search?q=salt%20%26%20sea&quality=very%20high&lang=en" to """{"tracks":[
                {"id":7,"title":"Salt","artist":"Kestrel","duration":187.5,"image":"https://i.test/7.jpg"},
                {"id":7,"title":"Salt again","artist":"Kestrel"},{"title":"No id"},null,
                {"id":"a/b?c","title":"Sea","artist":null,"artworkURL":"file:///data/secret"}],
                "albums":[{"id":"al","title":"Tides","artist":"Kestrel","year":1999}],"artists":[{"id":"ar","name":"Kestrel"}],"playlists":null}""",
        ).search(addon, "salt & sea")
        assertEquals(listOf("Salt", "Sea"), results.songs.map { it.title })
        assertEquals(187_500, results.songs[0].durationMs)
        assertEquals("https://i.test/7.jpg", results.songs[0].artworkUrl)
        assertNull(results.songs[1].artworkUrl)
        assertEquals("nuvio-addon://com.test%2Fharbour/a%2Fb%3Fc", results.songs[1].url)
        assertEquals(listOf("Tides", "Kestrel"), results.collections.map { it.title })
    }

    @Test
    fun collections() = runTest {
        installed = listOf(harbour.copy(base = "https://h.test"))
        val client = addons(
            "https://h.test/search?q=k" to """{"albums":[{"id":"a/1","title":"Tides","artist":"Kestrel","artworkURL":"https://i.test/a.jpg"}],"artists":[{"id":"ar","name":"Kestrel"}]}""",
            "https://h.test/album/a%2F1" to """{"tracks":[{"id":"1","title":"Salt"}]}""",
            "https://h.test/artist/ar" to """{"name":"Kestrel","albums":[{"id":"a/1","title":"Tides"}]}""",
        )
        val (album, artist) = client.search(installed.single(), "k").collections
        val salt = client.tracks(album).single()
        assertEquals("Kestrel", salt.artist)
        assertEquals("https://i.test/a.jpg", salt.artworkUrl)
        assertEquals(listOf("Salt"), client.tracks(artist).map { it.title })
        installed = emptyList()
        assertFailsWith<IllegalStateException> { client.tracks(album) }
    }

    @Test
    fun shelf() = runTest {
        val results = addons(
            "https://h.test/catalog/top?skip=0" to """{"items":[{"id":"1","type":"track","title":"Salt","artist":"K","durationMs":1000},{"id":"2","type":"album","title":"Tides","artist":"K"}]}""",
        ).shelf(harbour.copy(base = "https://h.test"), AddonShelf("top", "Top"))
        assertEquals("Top", results.title)
        assertEquals(1_000, results.songs.single().durationMs)
        assertEquals("Tides", results.collections.single().title)
    }

    @Test
    fun links() = runTest {
        installed = listOf(harbour.copy(base = "https://h.test"))
        val song = "nuvio-addon://com.test%2Fharbour/1"
        val client = addons(
            "https://h.test/stream/1" to 503,
            "https://h.test/stream/1" to """{"url":"https://cdn.test/1","expiresAt":1120}""",
            "https://h.test/stream/1" to """{"url":"https://cdn.test/2"}""",
        )
        assertEquals("https://cdn.test/1", client.link(song))
        assertEquals("https://cdn.test/1", client.link(song))
        assertEquals(2, asked.size)
        // Half a minute before it ends it is asked again.
        time = 1_091_000
        assertEquals("https://cdn.test/2", client.link(song))
        assertEquals(3, asked.size)
        // Other settings can mean another file.
        installed = installed.map { it.copy(settings = listOf(AddonSetting("quality", AddonSetting.Type.Text, "Quality", value = "low"))) }
        assertFailsWith<TrackUnavailable> { client.link(song) }
        assertEquals("https://h.test/stream/1?quality=low", asked.last())
    }

    @Test
    fun lateLinksAndSearchResultsCannotOverwriteTheNewProfilesCache() = runTest {
        val addon = harbour.copy(base = "https://h.test")
        val song = "nuvio-addon://com.test%2Fharbour/1"
        val resolving = CompletableDeferred<Unit>()
        val searching = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var streams = 0
        val client = EclipseAddons({ addon }, { time }) { url ->
            val body = when (url) {
                "https://h.test/search?q=salt" -> {
                    searching.complete(Unit)
                    release.await()
                    """{"tracks":[{"id":"1","title":"Salt","streamURL":"https://cdn.test/old-search"}]}"""
                }
                "https://h.test/stream/1" -> {
                    streams++
                    if (streams == 1) {
                        resolving.complete(Unit)
                        release.await()
                        """{"url":"https://cdn.test/old-stream"}"""
                    } else """{"url":"https://cdn.test/new"}"""
                }
                else -> error("Unexpected request")
            }
            RawHttpResponse(200, "OK", url, body, emptyMap())
        }
        val oldStream = async { assertFailsWith<IllegalStateException> { client.link(song) } }
        val oldSearch = async { assertFailsWith<IllegalStateException> { client.search(addon, "salt") } }
        resolving.await()
        searching.await()
        client.forget()
        assertEquals("https://cdn.test/new", client.link(song))
        release.complete(Unit)
        oldStream.await()
        oldSearch.await()
        assertEquals("https://cdn.test/new", client.link(song))
        assertEquals(2, streams)
    }

    @Test
    fun noLink() = runTest {
        installed = listOf(harbour.copy(base = "https://h.test"))
        val client = addons(
            "https://h.test/stream/refused" to 403,
            "https://h.test/stream/pieces" to """{"url":"https://cdn.test/1.m3u8","manifest":"hls"}""",
            "https://h.test/stream/file" to """{"url":"file:///data/data/x"}""",
        )
        for (id in listOf("refused", "pieces", "file", "gone")) assertFailsWith<TrackUnavailable>(id) { client.link("nuvio-addon://com.test%2Fharbour/$id") }
        assertFailsWith<TrackUnavailable> { client.link("nuvio-addon://removed/1") }
    }

    @Test
    fun addonDown() = runTest {
        installed = listOf(harbour.copy(base = "https://h.test"))
        for (status in listOf(401, 429, 500)) {
            val error = assertFailsWith<IllegalStateException> { addons("https://h.test/stream/1" to status).link("nuvio-addon://com.test%2Fharbour/1") }
            assertTrue(error !is TrackUnavailable, "$status")
        }
    }

    @Test
    fun directAddresses() = runTest {
        val addon = harbour.copy(base = "https://h.test", streams = false)
        val songs = addons("https://h.test/search?q=k" to """{"tracks":[{"id":"1","title":"A","streamURL":"https://cdn.test/a.mp3"},{"id":"2","title":"B"}]}""").search(addon, "k").songs
        assertEquals(listOf("https://cdn.test/a.mp3"), songs.map { it.url })
    }

    @Test
    fun library() {
        val setting = AddonSetting("quality", AddonSetting.Type.Text, "Quality", value = "high")
        val addon = harbour.copy(settings = listOf(setting))
        val library = MediaLibrary().installed(addon).withSetting(addon.id, "quality", "low")
        val again = library.installed(addon.copy(name = "Harbour 2")).addons.single()
        assertEquals("Harbour 2", again.name)
        assertEquals("low", again.settings.single().value)
        assertEquals("high", library.installed(addon.copy(base = "https://other.test")).addons.single().settings.single().value)
        assertTrue(library.installed(harbour.copy(id = "b")).addons.size == 2)
    }
}
