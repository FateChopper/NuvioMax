package com.nuvio.app.features.player

import android.app.Application
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsCodec
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadsStorage
import com.nuvio.app.features.downloads.OnlyDownloads
import com.nuvio.app.features.downloads.downloadItem
import com.nuvio.app.features.player.FoldRewindSubtitlesTest.Companion.runtimeArgs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OnlyDownloadsPlayerTest {
    @AfterTest
    fun reset() {
        OnlyDownloads.active = false
        DownloadsStorage.savePayload("")
        DownloadsRepository.onProfileChanged()
    }

    /** The episode list, the panel beside the hinge and the next episode are all made from these. */
    @Test
    fun `the player knows just the downloaded episodes while only the downloads are open`() {
        val context = RuntimeEnvironment.getApplication()
        DownloadsStorage.initialize(context)
        val file = context.filesDir.resolve("downloads/two.mkv")
        file.parentFile?.mkdirs()
        file.writeText("episode two")
        val args = runtimeArgs()
        val download = downloadItem().copy(
            parentMetaId = args.parentMetaId, videoId = "show:1:2", seasonNumber = 1, episodeNumber = 2,
            fileName = file.name, localFileUri = file.toURI().toString(), status = DownloadStatus.Completed,
        )
        DownloadsStorage.savePayload(DownloadsCodec.encodeItems(listOf(download)))
        DownloadsRepository.onProfileChanged()
        val episodes = (1..3).map { MetaVideo(id = "show:1:$it", title = "Episode $it", season = 1, episode = it) }
        val runtime = PlayerScreenRuntime(args)

        runtime.playerMetaVideos = episodes
        assertEquals(episodes, runtime.playerMetaVideos)

        OnlyDownloads.active = true
        runtime.playerMetaVideos = episodes
        assertEquals(listOf(2), runtime.playerMetaVideos.map { it.episode })
    }
}
