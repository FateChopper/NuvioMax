package com.nuvio.app.features.media

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import androidx.media3.session.MediaSessionService
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.foldable.FoldProfileStorage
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The player with its real service and session, on silent files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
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
