package com.nuvio.app.features.details.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w393dp-h852dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WhereWasITest {
    @get:Rule
    val compose = createComposeRule()

    private val day = 86_400_000L
    private val now = System.currentTimeMillis()
    private val meta = MetaDetails(
        id = "show", type = "series", name = "A Show",
        videos = (0..6).map {
            MetaVideo(
                id = "show:1:$it", title = "Part $it", season = if (it == 0) 0 else 1, episode = it.coerceAtLeast(1),
                overview = "Part $it: the crew finds the old station, and someone they had given up on answers the radio after nine quiet years.",
            )
        },
    )

    private fun seen(episode: Int, daysAgo: Long, done: Boolean = true, positionMs: Long = 0) = "show:1:$episode" to WatchProgressEntry(
        contentType = "series", parentMetaId = "show", parentMetaType = "series", videoId = "show:1:$episode", title = "A Show",
        seasonNumber = 1, episodeNumber = episode, lastPositionMs = positionMs, durationMs = 3_000_000,
        lastUpdatedEpochMs = now - daysAgo * day, isCompleted = done,
    )

    private fun recap(progress: Map<String, WatchProgressEntry>, next: Int) = recapOf(meta, progress, emptySet(), 1, next, now)

    @Test
    fun `after a long break the last three finished episodes are told, and nothing of the next`() {
        val progress = mapOf(seen(1, 60), seen(2, 50), seen(3, 45), seen(4, 41), seen(5, 40, done = false, positionMs = 23 * 60_000L))
        val recap = recap(progress, 5)!!
        assertEquals(listOf(2, 3, 4), recap.episodes.map { it.episode })
        assertEquals(40, recap.daysAway)
        assertEquals(23, recap.stoppedAfterMinutes)
        assertEquals(5, recap.stopped?.episode)
    }

    @Test
    fun `it stays away after a short break, before the first episode and without anything to go by`() {
        assertNull(recap(mapOf(seen(1, 13)), 2))
        assertNull(recap(mapOf(seen(1, 40, done = false, positionMs = 60_000)), 1))
        assertNull(recap(emptyMap(), 2))
        assertNull(recap(mapOf(seen(1, 40)), 9))
        assertNull(recapOf(meta, mapOf(seen(1, 40)), emptySet(), null, null, now))
    }

    @Test
    fun `a tap tells all of it`() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.testTag("page").background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                    WhereWasI(meta, mapOf(seen(2, 50), seen(3, 45), seen(4, 41), seen(5, 40, false, 23 * 60_000L)), emptySet(), 1, 5)
                }
            }
        }
        compose.onNodeWithText("You last watched a month ago. You stopped S1 E5 after 23 minutes.").assertIsDisplayed()
        compose.onNodeWithText("S1 E2 • Part 2").assertDoesNotExist()
        picture("closed")
        compose.onNodeWithText("Where was I?").performClick()
        compose.onNodeWithText("S1 E2 • Part 2").assertIsDisplayed()
        compose.onNodeWithText("S1 E5 • Part 5").assertDoesNotExist()
        picture("open")
    }

    private fun picture(name: String) = File("build/recap/$name.png").apply { parentFile.mkdirs() }.outputStream().use {
        compose.onNodeWithTag("page").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
    }
}
