package com.nuvio.app.core.sync

import com.nuvio.app.features.livetv.LiveTvLogin
import com.nuvio.app.features.livetv.LiveTvLoginKind
import com.nuvio.app.features.livetv.LiveTvPlaylist
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class LiveTvMergeTest {
    @Test
    fun `the first sync keeps both sides and leaves files here`() {
        val file = LiveTvPlaylist("f", "File")
        val merged = mergeLiveTv(listOf(xtream(), file), emptyMap(), account(FromTv, Later))

        assertEquals(listOf("Home", "File", "Box"), merged.playlists.map { it.name })
        assertEquals(LiveTvLogin(LiveTvLoginKind.Stalker, "http://portal.example/c", mac = "00:1A:79:12:34:56"), merged.playlists[2].login)
        val rows = merged.upload!!.getValue("live_tv").jsonArray
        assertEquals(listOf("Box", "Later", "Home"), rows.map { it.jsonObject.name })
        assertEquals(JsonPrimitive(1), merged.upload["other"])
        assertNull(mergeLiveTv(merged.playlists, liveTvMarks(merged.playlists), merged.upload).upload)
    }

    @Test
    fun `a change or removal on another device follows`() {
        val local = listOf(xtream(), LiveTvPlaylist("l", "Link", url = "http://list.example/a.m3u"))
        val merged = mergeLiveTv(local, liveTvMarks(local), account(Xtream.replace("old", "new")))

        assertNull(merged.upload)
        assertEquals("x" to "new", merged.playlists.single().let { it.id to it.login?.password })
        assertEquals(0, merged.playlists.single().updatedAtMs)
    }

    @Test
    fun `a change or removal here is sent`() {
        val local = listOf(xtream())
        val marks = liveTvMarks(local)

        val renamed = mergeLiveTv(listOf(xtream(name = "Den")), marks, account(Xtream)).upload!!
        assertEquals("Den", renamed.getValue("live_tv").jsonArray.single().jsonObject.name)
        assertEquals(0, mergeLiveTv(emptyList(), marks, account(Xtream)).upload!!.getValue("live_tv").jsonArray.size)
    }

    @Test
    fun `an account that lost its list removes nothing`() {
        val local = listOf(xtream())
        val merged = mergeLiveTv(local, liveTvMarks(local), null)

        assertEquals(local, merged.playlists)
        assertEquals(1, merged.upload!!.getValue("live_tv").jsonArray.size)
    }

    @Test
    fun `the marks hold no login`() {
        val marks = liveTvMarks(listOf(xtream())).toString()
        listOf("alex", "old", "tv.example").forEach { assertFalse(it in marks) }
    }

    private val JsonObject.name get() = (getValue("name") as JsonPrimitive).content

    private fun xtream(name: String = "Home") = LiveTvPlaylist(
        id = "x",
        name = name,
        updatedAtMs = 5,
        login = LiveTvLogin(LiveTvLoginKind.Xtream, "http://tv.example:8080", "alex", "old"),
    )

    private fun account(vararg rows: String) =
        Json.parseToJsonElement("""{"other": 1, "live_tv": [${rows.joinToString()}]}""").jsonObject

    private companion object {
        // As the TV and desktop app writes them, without a guide.
        const val Xtream = """{"kind": "xtream", "name": "Home", "server": "http://TV.example:8080/", "username": "alex", "password": "old", "mac": ""}"""
        const val FromTv = """{"kind": "stalker", "name": "Box", "server": "http://portal.example/c", "username": "", "password": "", "mac": "00:1A:79:12:34:56"}"""
        const val Later = """{"kind": "satellite", "name": "Later"}"""
    }
}
