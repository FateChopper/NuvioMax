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
import kotlin.test.assertTrue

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
    fun `other profiles' playlists go into the shared list once`() {
        val local = listOf(xtream())
        val own = mapOf(2 to OwnLiveTv(account(Xtream, FromTv)), 3 to OwnLiveTv(account(FromTv)), 4 to OwnLiveTv(null))
        val first = shared(local, remote = account(Xtream), own = own)

        assertEquals(listOf("Home", "Box"), first.merge.playlists.map { it.name })
        assertEquals(listOf("Home", "Box"), first.upload!!.names)
        assertEquals(setOf(2, 3), first.notes.keys)
        val note = own.getValue(2).settings.noteMoved(first.notes.getValue(2))
        assertEquals(listOf("Home", "Box"), note.names, "beta.13 keeps its list")
        assertEquals(JsonPrimitive(1), note["other"])
        assertEquals(2, note.getValue("live_tv_moved").jsonArray.size)
        assertEquals(note, note.noteMoved(first.notes.getValue(3)))
        assertFalse("alex" in note.getValue("live_tv_moved").toString())

        // Removed since, on any device: beta.13's own list doesn't bring it back.
        val later = shared(local, liveTvMarks(local), account(Xtream), own = own.noted(first))
        assertEquals(local, later.merge.playlists)
        assertNull(later.upload)
        assertTrue(later.notes.isEmpty())
    }

    @Test
    fun `a playlist beta 13 adds later is moved too`() {
        val own = mapOf(2 to OwnLiveTv(account(FromTv)))
        val moved = own.noted(shared(emptyList(), remote = account(), own = own)).getValue(2).settings!!
        val more = JsonObject(moved + ("live_tv" to account(FromTv, Xtream).getValue("live_tv")))
        assertEquals(listOf("Home"), shared(emptyList(), remote = account(), own = mapOf(2 to OwnLiveTv(more))).upload!!.names)
    }

    @Test
    fun `a playlist beta 13 removes and adds again comes back`() {
        fun JsonObject?.with(vararg rows: String) = mapOf(2 to OwnLiveTv(JsonObject(orEmpty() + ("live_tv" to account(*rows).getValue("live_tv")))))
        val own = mapOf(2 to OwnLiveTv(account(Xtream, FromTv)))
        val moved = own.noted(shared(emptyList(), remote = account(), own = own)).getValue(2).settings
        val left = moved.with(FromTv)
        val noted = left.noted(shared(emptyList(), remote = account(), own = left)).getValue(2).settings
        assertEquals(1, noted!!.getValue("live_tv_moved").jsonArray.size)
        assertEquals(listOf("Home"), shared(emptyList(), remote = account(), own = noted.with(FromTv, Xtream)).upload!!.names)

        val lost = mapOf(2 to OwnLiveTv(JsonObject(moved!! - "live_tv")))
        assertTrue(shared(emptyList(), remote = account(), own = lost).notes.isEmpty(), "a lost list says nothing")
    }

    @Test
    fun `the new one of two passwords for a login stays when the old one is removed`() {
        val old = xtream()
        val new = old.copy(id = "y", login = old.login?.copy(password = "new"))
        val both = shared(listOf(old, new), liveTvMarks(listOf(old)), account(Xtream), own = emptyMap())
        assertNull(both.upload)
        val after = shared(listOf(new), both.merge.remoteMarks, account(Xtream), own = emptyMap())
        assertEquals("new", after.merge.playlists.single().login?.password)
        assertEquals("new", mergeLiveTv(emptyList(), emptyMap(), after.upload).playlists.single().login?.password)
    }

    @Test
    fun `a device that updates later doesn't bring back what was removed`() {
        val local = listOf(xtream())
        val own = mapOf(2 to OwnLiveTv(account(Xtream)))
        val noted = own.noted(shared(emptyList(), remote = account(), own = own))

        val gone = shared(local, remote = account(), joined = mapOf("x" to 2), own = noted)
        assertEquals(emptyList(), gone.merge.playlists)
        assertNull(gone.upload)
        assertEquals(local, shared(local, remote = account(), own = noted).merge.playlists, "typed in again")
        assertEquals(local, shared(local, remote = null, joined = mapOf("x" to 2), own = noted).merge.playlists, "the shared list was lost")

        // Removed in beta.13, on another device and on this one.
        val agreed = liveTvMarks(local)
        assertEquals(emptyList(), shared(local, remote = account(), joined = mapOf("x" to 2), own = mapOf(2 to OwnLiveTv(account(), agreed))).merge.playlists)
        val here = shared(emptyList(), remote = account(), own = mapOf(2 to OwnLiveTv(account(Xtream), agreed)))
        assertNull(here.upload)
        assertEquals(setOf(2), here.notes.keys)
    }

    @Test
    fun `what the account has is told apart from what goes there`() {
        val merged = shared(emptyList(), remote = account(Xtream), own = mapOf(2 to OwnLiveTv(account(FromTv))))
        assertEquals(1, merged.merge.remoteMarks.size)
        assertEquals(JsonPrimitive(1), merged.upload!!["other"])
        val none = shared(listOf(xtream()), remote = null, own = mapOf(2 to OwnLiveTv(account(FromTv))), agreed = liveTvMarks(listOf(xtream())))
        assertEquals(listOf("Box", "Home"), none.upload!!.names)
    }

    @Test
    fun `another password for the same login is kept as a spare`() {
        val new = Xtream.replace("old", "new")
        val first = shared(emptyList(), remote = account(Xtream), own = mapOf(2 to OwnLiveTv(account(new)), 3 to OwnLiveTv(account(new))))
        assertEquals("old", first.merge.playlists.single().login?.password)
        assertEquals(listOf("new"), first.spares.map { it.password })
        assertEquals(1, first.upload!!.getValue("live_tv_spares").jsonArray.size)
        assertEquals(setOf(2, 3), first.notes.keys, "nothing is lost, so it counts as moved")

        // Another device reads them, and nothing changes any more.
        val other = shared(emptyList(), remote = first.upload, own = emptyMap())
        assertEquals(listOf("new"), other.spares.map { it.password })
        assertNull(other.upload)

        // The first one was refused, and the spare works.
        val marks = liveTvMarks(first.merge.playlists)
        val signedIn = first.merge.playlists.map { it.copy(login = first.spares.single()) }
        val used = shared(signedIn, marks, first.upload, own = emptyMap(), spares = emptyList())
        assertEquals(emptyList(), used.spares)
        assertFalse("live_tv_spares" in used.upload!!)
        assertEquals("new", mergeLiveTv(emptyList(), emptyMap(), used.upload).playlists.single().login?.password)

        // A removed playlist takes its spares along.
        assertFalse("live_tv_spares" in shared(emptyList(), marks, first.upload, own = emptyMap()).upload!!)
    }

    @Test
    fun `this device's own password isn't lost to the account's at the first sync`() {
        val merged = shared(listOf(xtream()), remote = account(Xtream.replace("old", "new")), own = emptyMap())
        assertEquals("new", merged.merge.playlists.single().login?.password)
        assertEquals(listOf("old"), merged.spares.map { it.password })
    }

    @Test
    fun `the marks hold no login`() {
        val marks = liveTvMarks(listOf(xtream())).toString()
        listOf("alex", "old", "tv.example").forEach { assertFalse(it in marks) }
    }

    private fun shared(
        local: List<LiveTvPlaylist>,
        agreed: Map<String, String> = emptyMap(),
        remote: JsonObject?,
        joined: Map<String, Int> = emptyMap(),
        own: Map<Int, OwnLiveTv>,
        spares: List<LiveTvLogin> = emptyList(),
    ) = mergeSharedLiveTv(local, agreed, remote, joined, own, spares)

    private fun Map<Int, OwnLiveTv>.noted(merged: SharedLiveTvMerge) =
        mapValues { (profileId, own) -> OwnLiveTv(merged.notes[profileId]?.let(own.settings::noteMoved) ?: own.settings) }

    private val JsonObject.names get() = getValue("live_tv").jsonArray.map { it.jsonObject.name }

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
