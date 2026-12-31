package com.nuvio.app.features.media

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.session.MediaSessionService
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The player with its real service and session, on silent files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@OptIn(UnstableApi::class)
class AudioPlayerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var service: ServiceController<AudioPlaybackService>
    private val book = AudioCollection("book", AudioKind.Book, "A Book")
    private val state get() = AudioPlayer.state.value

    @Before
    fun start() {
        val app = RuntimeEnvironment.getApplication()
        FoldProfileStorage.initialize(app)
        AudioEngine.initialize(app)
        MediaRepository.clearLocalState()
        MediaRepository.forgetProfile(1)
        MediaRepository.activate(1)
        service = Robolectric.buildService(AudioPlaybackService::class.java).create()
        shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, AudioPlaybackService::class.java),
            service.get().onBind(Intent(MediaSessionService.SERVICE_INTERFACE)),
        )
    }

    @After
    fun stop() {
        MediaRepository.clearLocalState()
        service.destroy()
    }

    @Test
    fun aBookIsPlayedAndItsPlaceKept() {
        AudioPlayer.play(AudioQueue(tracks(3), book), index = 1, positionMs = 20_000)
        waitForSound()
        assertEquals(1, state?.index)
        assertTrue(AudioPlayer.positionMs >= 20_000)
        AudioPlayer.toggle()
        waitFor("a pause") { state?.playing == false }
        val place = assertNotNull(MediaRepository.library.value.progressOf("book"))
        assertEquals(1 to 3, place.chapter to place.chapters)
        assertTrue(place.positionMs >= 20_000)

        AudioPlayer.stop()
        assertNull(state)
        AudioPlayer.resume(book, tracks(3))
        waitForSound()
        assertEquals(1, state?.index)
        assertTrue(AudioPlayer.positionMs >= 20_000, "at ${AudioPlayer.positionMs}")
    }

    @Test
    fun aBookHeardToTheEndIsNoLongerGoneOnWith() {
        AudioPlayer.play(AudioQueue(tracks(1), book), positionMs = LengthMs - 1_000)
        waitFor("the end") { state == null }
        assertNull(MediaRepository.library.value.progressOf("book"))
    }

    @Test
    fun theTimerStopsAfterTheTrack() {
        AudioPlayer.play(AudioQueue(tracks(2)), positionMs = LengthMs - 1_000)
        AudioPlayer.setSleep(SleepTimer.EndOfTrack)
        waitFor("the next song, paused") { state?.index == 1 && state?.playing == false }
        assertNull(state?.sleep)
    }

    @Test
    fun theQueueIsShuffledAndChangedWhileItPlays() {
        val songs = tracks(5)
        AudioPlayer.play(AudioQueue(songs.take(4)), index = 1)
        waitForSound()
        AudioPlayer.setShuffled(true)
        assertEquals(songs[1], state?.track)
        assertEquals(songs.take(4).toSet(), state?.queue?.tracks?.toSet())
        AudioPlayer.setShuffled(false)
        assertEquals(songs.take(4) to 1, state?.queue?.tracks to state?.index)
        AudioPlayer.enqueue(songs[4], last = false)
        AudioPlayer.enqueue(songs[0], last = true)
        assertEquals(listOf(1, 4, 2, 3, 0).map(songs::get) to 0, state?.queue?.tracks to state?.index)
        AudioPlayer.removeFromQueue(songs[2].id)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(songs[1], state?.track)
        assertEquals(true, state?.playing)
        // The player itself goes on in the same order.
        AudioPlayer.next()
        waitFor("the song put next") { state?.track == songs[4] }
        AudioPlayer.setRepeat(Repeat.All)
        AudioPlayer.open(3)
        waitFor("the last song") { state?.track == songs[0] }
        AudioPlayer.next()
        waitFor("the first song again") { state?.track == songs[1] }
        assertEquals(listOf(1, 0, 4).map(songs::get), MediaRepository.library.value.recent.take(3))
    }

    @Test
    fun aPodcastKeepsItsEpisode() {
        val show = AudioCollection("apple:podcast:1", AudioKind.Podcast, "Harbour Talk")
        val episodes = tracks(3)
        AudioPlayer.play(AudioQueue(episodes.drop(1), show), positionMs = 30_000)
        waitForSound()
        AudioPlayer.stop()
        AudioPlayer.resume(show, episodes)
        waitForSound()
        assertEquals(1, state?.index)
        assertTrue(AudioPlayer.positionMs >= 30_000)
        assertEquals(emptyList(), MediaRepository.library.value.recent)
    }

    @Test
    fun aFailureShowsAndPlayTriesAgain() {
        val file = File(folder.root, "late.wav")
        AudioPlayer.play(AudioQueue(listOf(AudioTrack("late", "Late", url = file.toURI().toString()))))
        waitFor("the failure") { state?.failed == true }
        assertEquals(false, state?.playing)
        silence(file)
        AudioPlayer.toggle()
        waitForSound()
        assertEquals(false to true, state?.failed to state?.playing)
    }

    @Test
    fun aBrokenMusicSourceRecoversInPlaceAndNeverSubstitutesALiveVersion() {
        val songs = tracks(2)
        val working = songs[0].copy(artist = "Fixture", title = "Fixture")
        val missing = working.copy(id = "gone", url = File(folder.root, "gone.wav").toURI().toString(), lossless = true)
        val live = songs[1].copy(artist = "Fixture", title = "Fixture (Live)", lossless = true)
        MusicSources.remember(missing, listOf(MusicSource(missing, "A"), MusicSource(live, "B"), MusicSource(working, "C")))
        AudioPlayer.play(AudioQueue(listOf(missing, songs[1])))
        waitFor("the matching file") { state?.track == working && state?.durationMs == LengthMs }
        assertEquals(listOf(working, songs[1]), state?.queue?.tracks)
        assertNull(AudioPlayer.sourceRequest.value)
        AudioPlayer.onError(trackOnly = true)
        assertEquals(working, AudioPlayer.sourceRequest.value)
        assertEquals(true, state?.failed)
        AudioPlayer.open(1)
        assertNull(AudioPlayer.sourceRequest.value)
    }

    @Test
    fun aSongThatIsGoneIsSkipped() {
        val songs = tracks(2)
        val gone = AudioTrack("gone", "Gone", url = File(folder.root, "gone.wav").toURI().toString())
        AudioPlayer.play(AudioQueue(listOf(gone, songs[0])))
        waitFor("the next song") { state?.index == 1 && (state?.durationMs ?: 0) > 0 }
        assertEquals(false to true, state?.failed to state?.playing)
        AudioPlayer.play(AudioQueue(listOf(songs[1], gone)), index = 1)
        waitFor("the failure of the last song") { state?.failed == true }
        AudioPlayer.play(AudioQueue(listOf(gone, songs[0]), book))
        waitFor("the failure of a chapter, which is not skipped") { state?.failed == true }
        assertEquals(0, state?.index)
    }

    /** The song after the timer is gone, and the one after that must not break the silence. */
    @Test
    fun theTimerHoldsWhenTheNextSongIsGone() {
        val songs = tracks(2)
        val gone = AudioTrack("gone", "Gone", url = File(folder.root, "gone.wav").toURI().toString())
        AudioPlayer.play(AudioQueue(listOf(songs[0], gone, songs[1])), positionMs = LengthMs - 1_000)
        AudioPlayer.setSleep(SleepTimer.EndOfTrack)
        waitFor("the end of the song") { state?.track != songs[0] || state?.failed == true }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        waitFor("silence") { state?.playing == false }
        val before = AudioPlayer.positionMs
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertEquals(false to before, state?.playing to AudioPlayer.positionMs)
    }

    @Test
    fun nextDuringRecoveryRestartsAtTheChosenSong() {
        val songs = tracks(2)
        val current = songs.first().copy(artist = "Fixture")
        AudioPlayer.play(AudioQueue(listOf(current, songs.last())))
        waitForSound()
        MusicSources.remember(current, listOf(MusicSource(current, "Fixture")))
        // The looper has not delivered the asynchronous lookup result yet.
        AudioPlayer.onError(trackOnly = true)
        AudioPlayer.open(1)
        assertEquals(1, state?.index)
        waitForSound()
        assertEquals(songs.last(), state?.track)
        assertNull(AudioPlayer.sourceRequest.value)
    }

    @Test
    fun recoveryAfterTheSleepTimerKeepsTheNewFilePaused() {
        val files = tracks(2)
        val copy = files[1].copy(artist = "Fixture")
        val failed = copy.copy(id = "failed", url = File(folder.root, "absent.wav").toURI().toString())
        MusicSources.remember(failed, listOf(MusicSource(copy, "Fixture")))
        AudioPlayer.play(AudioQueue(listOf(files[0], failed)))
        waitForSound()
        AudioPlayer.setSleep(SleepTimer.EndOfTrack)
        AudioPlayer.onTrack(1, byItself = true)
        AudioPlayer.onError(trackOnly = true)
        waitFor("a paused replacement") { state?.track == copy && state?.playing == false }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(false, state?.playing)
    }

    /** The account's data is wiped in the background, where the player must not be touched. */
    @Test
    fun aWipeInTheBackgroundGoesOn() {
        AudioPlayer.play(AudioQueue(tracks(1), book), positionMs = 5_000)
        waitForSound()
        var failure: Throwable? = null
        thread { failure = runCatching { MediaRepository.forgetProfile(1) }.exceptionOrNull() }.join()
        assertNull(failure)
        assertNull(state)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, AudioPlayer.positionMs)
        assertNull(FoldProfileStorage.load(ProfileScopedKey.of("fold_media", 1)))
    }

    /** An MP3 may bring its words along in its ID3 tag, and a FLAC file in its notes. */
    @Test
    fun wordsInAFileAreRead() {
        fun words(encoding: Int, about: ByteArray, text: ByteArray) = unsyncedLyrics(byteArrayOf(encoding.toByte()) + "eng".toByteArray() + about + text)
        assertEquals("Αργή παλίρροια\nx", words(3, byteArrayOf(0), "Αργή παλίρροια\nx".toByteArray()))
        assertEquals("Slow", words(1, "note".toByteArray(Charsets.UTF_16) + byteArrayOf(0, 0), "Slow".toByteArray(Charsets.UTF_16)))
        assertNull(words(0, "no end".toByteArray(), byteArrayOf()))
        val flac = Metadata(VorbisComment("TITLE", "Slow Tide"), VorbisComment("lyrics", "Plain"), VorbisComment("SYNCEDLYRICS", "[00:01.00]Timed"))
        assertEquals("[00:01.00]Timed", flac.lyrics())
        assertNull(Metadata(VorbisComment("TITLE", "Slow Tide")).lyrics())
    }

    /** The whole way: from the tag at the start of a file, through the service, to the screen. */
    @Test
    fun theServiceFindsTheWordsOfTheFileItPlays() {
        val frame = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "[00:01.00]Slow tide".toByteArray()
        fun size(bytes: Int) = byteArrayOf(0, 0, (bytes shr 7).toByte(), (bytes and 127).toByte())
        val tag = "USLT".toByteArray() + size(frame.size) + byteArrayOf(0, 0) + frame
        val sound = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0) + ByteArray(413)
        val file = File(folder.root, "words.mp3")
        file.writeBytes("ID3".toByteArray() + byteArrayOf(4, 0, 0) + size(tag.size) + tag + (0 until 400).flatMap { sound.toList() }.toByteArray())
        AudioPlayer.play(AudioQueue(listOf(AudioTrack("words", "Slow Tide", url = file.toURI().toString()))))
        waitFor("the words") { LyricsInFile.found.value?.first == "words" }
        assertEquals(LyricLine("Slow tide", 1_000), LyricsInFile.found.value?.second?.lines?.single())
    }

    /** Without a connection a song must not count as one that nobody has. */
    @Test
    fun aSongIsOnlyMissingWhenItWasLookedFor() = runBlocking {
        val song = AudioTrack("c1", "Slow Tide", "Mira Vale", "$CatalogSongScheme://Slow%20Tide/Mira%20Vale/187000")
        val before = Triple(MediaCatalog.audius, MediaCatalog.openAudio, MediaCatalog.openverse)
        DebridSettingsRepository.clearLocalState()
        try {
            var contacted = false
            MediaCatalog.openAudio = OpenAudioCatalog {
                contacted = true
                throw IOException("offline")
            }
            MediaCatalog.openverse = OpenverseCatalog { throw IOException("offline") }
            MediaCatalog.audius = AudiusCatalog("https://audius.test") { throw IOException("offline") }
            assertFailsWith<NotAsked> { SongFinder.soundForSure(song) }
            assertTrue(contacted)
            assertNull(SongFinder.sound(song))
            MediaCatalog.audius = AudiusCatalog("https://audius.test") { """{"data":[]}""" }
            // The other one may still have it.
            assertFailsWith<NotAsked> { SongFinder.soundForSure(song) }
            // An answer to a request made before an account change cannot establish absence either.
            MediaCatalog.openAudio = OpenAudioCatalog {
                CloudAudio.reset()
                """{"results":[]}"""
            }
            assertFailsWith<NotAsked> { SongFinder.soundForSure(song) }
            MediaCatalog.forget()
            MediaCatalog.openAudio = OpenAudioCatalog { """{"results":[]}""" }
            assertNull(SongFinder.soundForSure(song))
            assertFailsWith<NotAsked> { SongFinder.onOpenverse(song) }
            MediaCatalog.openverse = OpenverseCatalog { """{"results":[{"id":"o1","title":"Slow Tide","creator":"Mira Vale","url":"https://a.test/1.flac","category":"music","source":"jamendo","filetype":"flac","duration":187000}]}""" }
            assertEquals("openverse:o1", SongFinder.onOpenverse(song)?.id)
        } finally {
            MediaCatalog.audius = before.first
            MediaCatalog.openAudio = before.second
            MediaCatalog.openverse = before.third
        }
    }

    @Test
    fun automaticDiscoveryCachingBelongsToTheActiveProfile() {
        assertTrue(MediaRepository.library.value.cacheDiscover)
        MediaRepository.cacheDiscover(false)
        MediaRepository.forgetProfile(2)
        MediaRepository.activate(2)
        assertTrue(MediaRepository.library.value.cacheDiscover)
        MediaRepository.activate(1)
        assertEquals(false, MediaRepository.library.value.cacheDiscover)
        MediaRepository.forgetProfile(2)
    }

    @Test
    fun signingOutStopsItAndLeavesNothingBehind() {
        AudioPlayer.play(AudioQueue(tracks(1), book), positionMs = 5_000)
        waitForSound()
        FoldProfileStorage.save(ProfileScopedKey.of("fold_media", 1), null)
        MediaRepository.clearLocalState()
        assertNull(state)
        assertNull(FoldProfileStorage.load(ProfileScopedKey.of("fold_media", 1)))
    }

    private fun tracks(count: Int) = List(count) { index ->
        AudioTrack("t$index", "Track $index", url = silence(File(folder.root, "$index.wav")).toURI().toString())
    }

    /**
     * The length is known once the file is open. Whether it still loads says nothing here: without a real clock the
     * player may run through its whole buffer between two looks.
     */
    private fun waitForSound() = waitFor("sound") { state?.durationMs == LengthMs }

    private fun waitFor(what: String, met: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!met()) {
            check(System.currentTimeMillis() < deadline) { "no $what: $state" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(2)
        }
    }

    /** Ten minutes of nothing, uncompressed: long enough that a slow machine does not reach the next track. */
    private fun silence(file: File): File {
        val bytes = (LengthMs / 1000 * 8_000 * 2).toInt()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(8_000).putInt(16_000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(bytes)
        file.writeBytes(header.array() + ByteArray(bytes))
        return file
    }

    private companion object {
        const val LengthMs = 600_000L
    }
}
