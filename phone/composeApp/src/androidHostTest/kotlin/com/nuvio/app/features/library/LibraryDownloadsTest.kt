package com.nuvio.app.features.library

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsCodec
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.DownloadsStorage
import com.nuvio.app.features.downloads.downloadItem
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.foldable.glass.FoldPageGlass
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-mdpi")
class LibraryDownloadsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun downloadsStayInLibraryAcrossThemeChangesAndUpdateWithoutASavedList() {
        DownloadsStorage.initialize(compose.activity)
        val theme = mutableStateOf(AppTheme.WHITE)
        val movies = mutableListOf<String>()
        val shows = mutableListOf<Pair<String, String>>()
        val movie = local("film", "Local Film")
        fun episode(number: Int) = local("episode-$number", "Local Series").copy(
            contentType = "series",
            parentMetaId = "show",
            parentMetaType = "series",
            seasonNumber = 1,
            episodeNumber = number,
        )
        val downloads = listOf(movie, episode(1), episode(2))
        replaceDownloads(emptyList())
        compose.setContent {
            NuvioTheme(appTheme = theme.value) {
                LibraryScreen(
                    onOpenDownload = { movies += it.id },
                    onOpenDownloadDetails = { error("Unexpected details navigation") },
                    onOpenDownloadShow = { id, title -> shows += id to title },
                )
            }
        }
        compose.onNodeWithText("Downloads").performClick().assertIsSelected()
        compose.onNodeWithText("No downloads yet").assertIsDisplayed()
        compose.runOnIdle {
            replaceDownloads(downloads)
            theme.value = AppTheme.JADE
        }
        compose.onNodeWithText("Local Film").performClick()
        compose.onNodeWithText("Local Series").performClick()
        assertEquals(listOf("film"), movies)
        assertEquals(listOf("show" to "Local Series"), shows)

        compose.onNodeWithText("Saved").performClick()
        compose.onNodeWithText("Local Film").assertDoesNotExist()
        compose.onNodeWithText("Downloads").performClick()
        compose.onNodeWithText("Local Film").assertIsDisplayed()
        compose.runOnIdle { replaceDownloads(emptyList()) }
        compose.onNodeWithText("No downloads yet").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-mdpi")
    fun switchingEverySkinOnAWideScreenKeepsTheDownloadsTabAndItsRows() {
        DownloadsStorage.initialize(compose.activity)
        replaceDownloads(listOf(local("film", "Offline movie")))
        val choice = mutableStateOf(Skins.decode(null))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme(choice.value, AppTheme.WHITE) {
                FoldPageGlass {
                    LibraryScreen(
                        onOpenDownload = {},
                        onOpenDownloadDetails = {},
                        onOpenDownloadShow = { _, _ -> },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Downloads").performClick()
        compose.mainClock.advanceTimeBy(400)
        for (skin in Skins.all) {
            compose.runOnIdle { choice.value = Skins.decode(skin.id) }
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithText("Downloads").assertIsSelected()
            compose.onNodeWithText("Offline movie").assertIsDisplayed()
        }
    }

    private fun local(id: String, title: String): DownloadItem {
        val file = compose.activity.filesDir.resolve("downloads/$id.mkv")
        file.parentFile?.mkdirs()
        file.writeText("test")
        return downloadItem(id = id).copy(
            title = title, parentMetaId = id, videoId = id,
            fileName = file.name, localFileUri = file.toURI().toString(),
            status = DownloadStatus.Completed,
        )
    }

    private fun replaceDownloads(items: List<DownloadItem>) {
        DownloadsStorage.savePayload(DownloadsCodec.encodeItems(items))
        DownloadsRepository.onProfileChanged()
    }
}
