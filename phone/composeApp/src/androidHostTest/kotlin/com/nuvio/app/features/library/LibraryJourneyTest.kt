package com.nuvio.app.features.library

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.App
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsCodec
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadsStorage
import com.nuvio.app.features.downloads.downloadItem
import com.nuvio.app.features.updater.AndroidAppUpdaterPlatform
import com.nuvio.app.foldable.screens.FixtureAddon
import com.nuvio.app.foldable.screens.FoldDevice
import com.nuvio.app.foldable.screens.FoldWindow
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryJourneyTest {
    @get:Rule val publisher = WindowLayoutInfoPublisherRule()
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun cover() = journey(FoldDevice.FoldCover)
    @Test fun inner() = journey(FoldDevice.FoldInnerFlat)
    @Test fun tabletop() = journey(FoldDevice.FoldInnerTabletop)
    @Test fun small() = journey(FoldDevice.Phone)
    @Test fun book() = journey(FoldDevice.FoldInnerBook)
    @Test fun onePlusCover() = journey(FoldDevice.OpenCover)
    @Test fun onePlusInner() = journey(FoldDevice.OpenInner)

    @After
    fun clearFixture() {
        DownloadsStorage.savePayload(DownloadsCodec.encodeItems(emptyList()))
        DownloadsRepository.clearLocalState()
    }

    private fun journey(device: FoldDevice) {
        FixtureAddon().use { source ->
            val shows = source.libraryItems()
            FoldWindow(compose, publisher, device).use { window ->
                val context = RuntimeEnvironment.getApplication()
                AndroidAppUpdaterPlatform.initialize(context)
                DownloadsStorage.initialize(context)
                val data = shows.take(4).mapIndexed { i, meta ->
                    val file = context.filesDir.resolve("downloads/test-$i.mkv")
                    file.parentFile?.mkdirs()
                    file.writeText("offline fixture")
                    downloadItem(id = "item-$i").copy(
                        title = meta.name, parentMetaId = meta.id, videoId = meta.id,
                        poster = meta.poster, background = meta.banner, fileName = file.name,
                        downloadedBytes = 800000000L, totalBytes = 800000000L,
                        localFileUri = file.toURI().toString(), status = DownloadStatus.Completed,
                    )
                }
                // Start with no completed rows. Offline startup otherwise opens
                // the standalone transfer manager before the root tabs are visible.
                clearFixture()
                DownloadsRepository.onProfileChanged()
                window.warmUpGraphics()
                window.show { App(bypassAppGate = true) }
                window.advance(3000)
                window.tap("Library")
                window.advance(1000)
                compose.runOnIdle {
                    DownloadsStorage.savePayload(DownloadsCodec.encodeItems(data))
                    DownloadsRepository.onProfileChanged()
                }
                window.advance(1000)
                compose.onNodeWithText("Downloads").performClick()
                window.advance(1600)
                window.settleImages()
                window.capture("library-downloads")
                compose.onNodeWithText("Downloads").assertIsSelected()
                window.assertClearOfHinge("Downloads", data.first().title)
                compose.onNodeWithText(data.first().title).assertIsDisplayed()
                compose.onNodeWithText("Saved").performClick()
                window.advance(700)
                compose.onNodeWithText(data.first().title).assertDoesNotExist()
                compose.onNodeWithText("Downloads").performClick()
                window.advance(700)
                compose.onNodeWithText(data.first().title).assertIsDisplayed()
            }
        }
    }
}
