@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.nuvio.app.features.themestore

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/** What a Home may be given: titles and rows named twice, next to nothing to show, and pages of any size. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeExtremesTest {
    private val failures = mutableListOf<String>()

    @After
    fun `no theme closed the app`() = assertEquals(emptyList(), failures)

    private fun film(id: String, type: String = "movie") = MetaPreview(id = id, type = type, name = "Film $id")
    private fun shelf(key: String, items: List<MetaPreview>) =
        SkinTitles(key, HomeCatalogSection(key, "Row $key", "", "Addon", CatalogTarget.Addon("url", "movie", key), items), items, opensAll = true)
    private fun started(meta: String, video: String) = ContinueWatchingItem(
        parentMetaId = meta, parentMetaType = "series", videoId = video, title = "Show $meta", subtitle = "S1 E1", imageUrl = null, resumePositionMs = 5, durationMs = 100, progressFraction = 0.5f,
    )

    /** So that one run names every theme that fails. */
    private fun attempt(name: String, body: () -> Unit) {
        runCatching(body).onFailure { failures += "$name: ${generateSequence(it) { e -> e.cause }.last()}" }
    }

    private val themes = Skins.all.filter { it.home != SkinHomeKind.Nuvio }

    private fun home(skin: Skin, states: List<SkinHomeState>, sizes: List<DpSize>, posture: SkinPosture = SkinPosture.Flat) = runAndroidComposeUiTest<ComponentActivity> {
        var state by mutableStateOf(states.first())
        var size by mutableStateOf(sizes.first())
        mainClock.autoAdvance = false
        setContent {
            NuvioTheme(SkinChoice(skin, skin.palettes.firstOrNull()), AppTheme.WHITE) {
                val list = rememberLazyListState()
                SkinHome(state, remember { SkinHomeScroll(list) }, Modifier.requiredSize(size), posture)
            }
        }
        mainClock.advanceTimeBy(200)
        for (s in states) for (z in sizes) { runOnUiThread { state = s; size = z }; mainClock.advanceTimeBy(100) }
    }

    private val films = List(12) { film("tt$it") }
    private val normal = SkinHomeState(heroes = films.take(6), resume = listOf(started("a", "a:1"), started("b", "b:1")), shelves = listOf(shelf("x", films), shelf("y", films.reversed())), onShelf = {})
    private val phone = DpSize(411.dp, 860.dp)

    @Test fun `titles and rows named twice`() = themes.forEach { skin ->
        attempt("dup heroes ${skin.id}") { home(skin, listOf(SkinHomeState(heroes = films.take(2) + films.take(2), shelves = normal.shelves)), listOf(phone)) }
        attempt("dup resume ${skin.id}") { home(skin, listOf(SkinHomeState(resume = listOf(started("a", "a:1"), started("a", "a:1"), started("a", "a:2")), shelves = normal.shelves)), listOf(phone)) }
        attempt("dup upcoming ${skin.id}") { home(skin, listOf(SkinHomeState(upcoming = listOf(started("a", "a:1"), started("a", "a:2")), shelves = normal.shelves)), listOf(phone)) }
        attempt("dup titles ${skin.id}") { home(skin, listOf(SkinHomeState(heroes = films.take(1), shelves = listOf(shelf("x", films + films)))), listOf(phone)) }
        attempt("dup shelves ${skin.id}") { home(skin, listOf(SkinHomeState(heroes = films.take(1), shelves = listOf(shelf("x", films), shelf("x", films)))), listOf(phone)) }
    }

    @Test fun `rows that come and go`() = themes.forEach { skin ->
        val small = SkinHomeState(heroes = films.take(1), shelves = listOf(shelf("x", films.take(1))))
        attempt("shrink ${skin.id}") { home(skin, listOf(normal, small, SkinHomeState(heroes = films.take(1)), SkinHomeState(shelves = listOf(shelf("x", films.take(1)))), SkinHomeState(resume = normal.resume), SkinHomeState(), normal), listOf(phone)) }
    }

    @Test fun `pages of any size`() = themes.forEach { skin ->
        SkinPosture.entries.forEach { p ->
            for (w in listOf(0, 14, 48, 62, 110, 280)) for (h in listOf(0, 90, 300, 860))
                attempt("size $w x $h $p ${skin.id}") { home(skin, listOf(normal), listOf(DpSize(w.dp, h.dp)), p) }
        }
    }
}
