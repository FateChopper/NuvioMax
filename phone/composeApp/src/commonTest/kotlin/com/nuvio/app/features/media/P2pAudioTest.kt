package com.nuvio.app.features.media

import com.nuvio.app.features.p2p.P2pTorrentFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class P2pAudioTest {
    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val magnet = "magnet:?xt=urn:btih:$hash&dn=Mira+Vale+-+Paper%20Lanterns+%5BFLAC%5D&tr=http%3A%2F%2Fone.test%3A6969%2Fannounce&tr=udp%3A%2F%2Ftwo.test&tr=udp%3A%2F%2Ftwo.test"

    @Test
    fun theMagnetNamesTheAlbumAndWhoToAsk() {
        assertEquals("Mira Vale - Paper Lanterns [FLAC]", magnetName(magnet))
        assertEquals(listOf("http://one.test:6969/announce", "udp://two.test"), magnetTrackers(magnet))
        assertNull(magnetName("magnet:?xt=urn:btih:$hash"))
        assertTrue(magnetTrackers("magnet:?xt=urn:btih:$hash").isEmpty())
    }

    @Test
    fun songsAreInOrderAndKeepTheirPlaceInTheTorrent() {
        val album = AudioCollection(P2pAudio.IdPrefix + magnet, AudioKind.Music, "Paper Lanterns", "Mira Vale", artworkUrl = "https://art.test/1.jpg")
        val tracks = torrentTracks(
            album, hash, magnetTrackers(magnet),
            listOf(
                P2pTorrentFile(0, "Paper Lanterns/cover.jpg", 10),
                P2pTorrentFile(1, "Paper Lanterns/02 Slow Tide.flac", 900),
                P2pTorrentFile(2, "Paper Lanterns/01 Harbour & Bells.flac", 800),
                P2pTorrentFile(3, "Paper Lanterns/01 Harbour & Bells.mp3", 100),
            ),
        )
        assertEquals(listOf("Harbour & Bells", "Slow Tide"), tracks.map { it.title })
        assertEquals(setOf("Mira Vale"), tracks.map { it.artist }.toSet())
        assertEquals("https://art.test/1.jpg", tracks.first().artworkUrl)
        assertTrue(tracks.first().url.startsWith("nuvio-p2p://$hash/2/"), tracks.first().url)
        assertEquals(4, tracks.first().url.removePrefix("nuvio-p2p://").split('/').size)
        assertTrue(tracks.all { it.isSound && !it.isCatalogSong })
    }
}
