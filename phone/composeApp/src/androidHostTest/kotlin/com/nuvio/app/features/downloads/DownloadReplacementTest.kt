package com.nuvio.app.features.downloads

import android.app.Application
import com.nuvio.app.features.streams.StreamItem
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadReplacementTest {
    @Test
    fun choosingAnotherSourceKeepsTheOfflineCopyAndItsRecord() {
        val context = RuntimeEnvironment.getApplication()
        DownloadsStorage.initialize(context)
        val file = context.filesDir.resolve("downloads/original.mkv")
        file.parentFile?.mkdirs()
        file.writeText("offline copy")
        val original = downloadItem().copy(
            fileName = file.name,
            localFileUri = file.toURI().toString(),
            status = DownloadStatus.Completed,
        )
        val payload = DownloadsCodec.encodeItems(listOf(original))
        DownloadsStorage.savePayload(payload)
        DownloadsRepository.onProfileChanged()

        val result = DownloadsRepository.enqueueFromStream(
            contentType = original.contentType,
            videoId = original.videoId,
            parentMetaId = original.parentMetaId,
            parentMetaType = original.parentMetaType,
            title = original.title,
            logo = null, poster = null, background = null,
            seasonNumber = null, episodeNumber = null, episodeTitle = null, episodeThumbnail = null,
            stream = StreamItem(url = "https://example.test/alternate.mkv", addonName = "Test", addonId = "test"),
        )

        assertEquals(DownloadEnqueueResult.AlreadyDownloaded, result)
        assertEquals("offline copy", file.readText())
        assertEquals(payload, DownloadsStorage.loadPayload())
        assertEquals(original, DownloadsRepository.findPlayableDownloadByVideoId(original.videoId))
        // Missing files do not qualify for protection. No replacement transfer is started here.
        file.delete()
        assertNull(DownloadsRepository.findPlayableDownloadByVideoId(original.videoId))
    }
}
