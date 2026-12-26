package com.nuvio.app.features.media

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class YouTubeSongsTest {
    @Test
    fun theResultsPageIsRead() = runTest {
        var asked = ""
        val page = """<html><script>var ytInitialData = {"contents":[{"list":{"contents":[
            {"videoRenderer":{"videoId":"abcdefghijk","title":{"runs":[{"text":"Slow "},{"text":"Tide"}]},"ownerText":{"runs":[{"text":"Mira Vale - Topic"}]},"lengthText":{"simpleText":"3:07"}}},
            {"videoRenderer":{"videoId":"abcdefghijk","title":{"simpleText":"Slow Tide"},"lengthText":{"simpleText":"3:07"}}},
            {"videoRenderer":{"videoId":"livelivelive","title":{"simpleText":"Radio"}}},
            {"channelRenderer":{"title":{"simpleText":"Mira Vale"}}}]}}]};</script><script>x</script></html>"""
        val song = YouTubeSongs { asked = it; page }.search(" slow & tide ").single()
        assertEquals("https://www.youtube.com/results?search_query=slow%20%26%20tide&sp=EgIQAQ%253D%253D", asked)
        assertEquals(listOf("Slow Tide", "Mira Vale", "abcdefghijk"), listOf(song.title, song.artist, song.youTubeId))
        assertEquals(187_000, song.durationMs)
        assertFailsWith<IllegalStateException> { YouTubeSongs { "<html>" }.search("x") }
    }

    @Test
    fun eachPlayerGetsItsOwnSongs() {
        val songs = listOf(youTubeSong("aaaaaaaaaaa", "A"), AudioTrack("b", "B", url = "https://b.test"), youTubeSong("ccccccccccc", "C"))
        val opened = mutableListOf<String>()
        playSongs(AudioQueue(songs), 2, opened::add)
        assertEquals(listOf("nuvio-youtube://ccccccccccc"), opened)
        assertEquals(listOf("A", "C"), YouTubeQueue.songs.map { it.title })
    }

    @Test
    fun pagesOfYouTubeMusicBecomeSongs() {
        val library = MediaLibrary(
            pages = listOf(
                SavedPage("https://music.youtube.com/watch?v=abcdefghijk", "Slow Tide"),
                SavedPage("https://music.youtube.com/playlist?list=PL1", "Evening"),
                SavedPage("https://m.twitch.tv/x", "X"),
            ),
        ).withoutYouTubeMusic()
        assertEquals(listOf("Slow Tide" to "abcdefghijk"), library.songs.map { it.title to it.youTubeId })
        assertEquals(listOf("https://m.youtube.com/playlist?list=PL1", "https://m.twitch.tv/x"), library.pages.map { it.url })
    }
}
