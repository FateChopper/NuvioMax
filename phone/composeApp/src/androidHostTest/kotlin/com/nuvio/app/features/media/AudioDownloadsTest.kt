package com.nuvio.app.features.media

import android.app.Application
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
class AudioDownloadsTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val server = MockWebServer()
    private val firstRequest = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private val attempts = AtomicInteger()

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/first" && attempts.incrementAndGet() == 1) {
                    firstRequest.countDown()
                    release.await(30, TimeUnit.SECONDS)
                    return MockResponse().setBody("cancelled")
                }
                return MockResponse().setBody("current " + request.path)
            }
        }
        FoldProfileStorage.initialize(app)
        AudioEngine.initialize(app)
        MediaRepository.clearLocalState()
        listOf(1, 2).forEach(MediaRepository::forgetProfile)
    }

    @After
    fun stop() {
        release.countDown()
        MediaRepository.clearLocalState()
        listOf(1, 2).forEach(MediaRepository::forgetProfile)
        server.shutdown()
    }

    @Test
    fun anotherProfileCanFinishTheSameTrackIdWhileTheFirstRequestIsBlocked() {
        val first = track("/first")
        val second = track("/second")
        MediaRepository.activate(2)
        MediaRepository.addDownloads(listOf(second), null)
        beginBlockedDownload(first)

        MediaRepository.activate(2)
        expectDownload(2, second, "current /second")
        assertNull(AudioDownloads.file(first.url))
        assertNull(AudioFiles.address(fileName(1, second.url)))

        // Return before the cancelled read has drained. Its callback cannot finish the new run.
        MediaRepository.activate(1)
        assertNull(AudioDownloads.file(first.url))
        assertNull(AudioDownloads.file(second.url))
        release.countDown()
        expectDownload(1, first, "current /first")
        assertEquals(2, attempts.get())
    }

    @Test
    fun forgettingAProfileDuringAReadDoesNotRestoreItsQueueOrOverwriteAReplacement() {
        val first = track("/first")
        beginBlockedDownload(first)
        MediaRepository.forgetProfile(1)
        assertTrue(AudioDownloads.progress.value.isEmpty())
        assertNull(FoldProfileStorage.load(ProfileScopedKey.of("fold_media", 1)))

        MediaRepository.activate(1)
        assertTrue(MediaRepository.library.value.downloads.isEmpty())
        AudioDownloads.add(listOf(first))
        release.countDown()
        expectDownload(1, first, "current /first")
        assertEquals(2, attempts.get())
    }

    private fun track(path: String) = AudioTrack("shared-id", path, url = server.url(path).toString(), mayKeep = true)

    private fun beginBlockedDownload(track: AudioTrack) {
        MediaRepository.activate(1)
        AudioDownloads.add(listOf(track))
        assertTrue(firstRequest.await(10, TimeUnit.SECONDS))
        assertNotNull(AudioDownloads.progress.value[track.id])
    }

    private fun expectDownload(profile: Int, track: AudioTrack, text: String) {
        runBlocking {
            withTimeout(10_000) {
                MediaRepository.library.first { it.download(track.id)?.done == true }
            }
        }
        assertNotNull(AudioDownloads.file(track.url))
        assertEquals(text, File(app.filesDir, "audio/" + fileName(profile, track.url)).readText())
        assertTrue(AudioDownloads.progress.value.isEmpty())
    }
}
