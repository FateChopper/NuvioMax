package com.nuvio.app.features.themestore

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.player.CinemaTrack
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.player.playedColor
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class, qualifiers = "en-w360dp-h780dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinHeroActionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val title = MetaPreview("one", "series", "The Crossing")
    private val episode = ContinueWatchingItem(
        parentMetaId = title.id, parentMetaType = title.type, videoId = "one:1:3",
        title = title.name, subtitle = "S1 E3", imageUrl = null, resumePositionMs = 60_000,
        durationMs = 120_000, progressFraction = 0.5f,
    )

    @Test
    fun onlyUnfinishedMatchingTitlesCanResume() {
        val others = listOf(
            episode.copy(parentMetaId = "two"),
            episode.copy(parentMetaType = "movie"),
            episode.copy(isNextUp = true),
            episode.copy(isReleaseAlert = true),
            episode.copy(isWatched = true),
            episode.copy(resumeProgressFraction = 0f),
            episode.copy(progressFraction = 1f),
        )
        others.forEach { assertNull(SkinHomeState(resume = listOf(it), onResume = {}).heroResume(title)) }
        assertNull(SkinHomeState(resume = listOf(episode)).heroResume(title))
    }

    @Test fun liquidGlass() = checkActions(Skins.LiquidGlass)
    @Test fun appleTv() = checkActions(Skins.Screening)
    @Test fun bingeNight() = checkActions(Skins.BingeNight)

    @Test
    fun cinemaStaysWithTheSavedThemeAndKeepsTheRedSeekTrackVisible() {
        assertEquals(listOf("binge-night"), Skins.all.filter { it.cinematic }.map { it.id })
        assertTrue(Skins.decode("binge-night").skin.cinematic)
        assertEquals(CinemaTrack, playedColor(CinemaTrack))
    }

    @Test
    fun billboardLeavesSpaceForTheFirstShelfAndFitsShortLandscape() {
        assertTrue(billboardHeight(360.dp, 780.dp) in 460.dp..585.dp)
        assertTrue(billboardHeight(760.dp, 920.dp) in 520.dp..620.dp)
        assertEquals(290.dp, billboardHeight(780.dp, 360.dp))
        assertEquals(660.dp, billboardHeight(580.dp, 1500.dp))
    }

    private fun checkActions(skin: Skin) {
        var resumed: String? = null
        var opened: String? = null
        var entries by mutableStateOf(listOf(episode))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme(Skins.decode(skin.id), AppTheme.WHITE) {
                val list = rememberLazyListState()
                val state = SkinHomeState(
                    heroes = listOf(title), resume = entries,
                    onResume = { resumed = it.videoId }, onTitle = { opened = it.id },
                )
                SkinHome(state, remember { SkinHomeScroll(list) }, posture = SkinPosture.Flat)
            }
        }
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Resume").performClick()
        assertEquals(episode.videoId, resumed)
        assertNull(opened)
        compose.runOnIdle { entries = emptyList() }
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("View details").performClick()
        assertEquals(title.id, opened)
    }
}
