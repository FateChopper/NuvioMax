package com.nuvio.app.foldable.motion

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w300dp-h800dp-mdpi")
class LateRowsTest {
    @get:Rule
    val compose = createComposeRule()

    private val rows = mutableStateOf(listOf("a", "c"))
    private val tall = mutableStateOf(300)
    private val list = LazyListState()
    private lateinit var scope: CoroutineScope

    @Test
    fun `a late row pushes the ones below it down step by step`() {
        showList()
        assertEquals(100.dp, top("c"), "what a page opens with is there at once")
        compose.runOnIdle { rows.value = listOf("a", "b", "c") }
        val tops = List(60) {
            compose.mainClock.advanceTimeByFrame()
            top("c")
        }
        assertTrue(tops.count { it > 105.dp && it < 195.dp } >= 3, "$tops")
        assertEquals(200.dp, tops.last())
    }

    @Test
    fun `a row that scrolling brings in was there all along`() {
        rows.value = List(20) { "$it" }
        showList()
        compose.runOnIdle { scope.launch { list.scrollToItem(10) } }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(100.dp, compose.onNodeWithTag("11").getUnclippedBoundsInRoot().height)
        assertEquals(100.dp, top("11"))
    }

    @Test
    fun `rows that a taller page makes room for were there all along`() {
        rows.value = List(20) { "$it" }
        showList()
        compose.runOnIdle { tall.value = 700 }
        val tops = List(20) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodesWithTag("5").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
        }
        assertTrue(tops.filterNotNull().all { it == 500f } && tops.last() == 500f, "$tops")
    }

    @Test
    fun `rows that move up when one goes were there all along`() {
        rows.value = List(20) { "$it" }
        showList()
        compose.runOnIdle { rows.value -= "1" }
        val heights = List(20) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodesWithTag("3").fetchSemanticsNodes().firstOrNull()?.size?.height
        }
        assertTrue(heights.filterNotNull().all { it == 100 } && heights.last() == 100, "$heights")
    }

    @Test
    fun `a new first row is not scrolled away`() {
        showList()
        compose.runOnIdle { rows.value = listOf("x", "y", "z") }
        repeat(60) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle() }
        assertEquals(0, list.firstVisibleItemIndex)
        assertEquals(0.dp, top("x"))
        assertEquals(100.dp, top("y"))
    }

    @Test
    fun `who is leaving no longer answers`() {
        var taps = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Column { ComingAndGoing(rows.value, { it }) { Box(Modifier.size(100.dp).testTag(it).clickable { taps++ }) } }
        }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithTag("a").performTouchInput { click() }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(1, taps)
        compose.runOnIdle { rows.value = listOf("c") }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithTag("a").performTouchInput { click() }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(1, taps)
    }

    @Test
    fun `someone who leaves closes the gap and is then forgotten`() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Column { ComingAndGoing(rows.value, { it }) { Box(Modifier.size(100.dp).testTag(it)) } }
        }
        compose.mainClock.advanceTimeBy(100)
        assertEquals(100.dp, top("c"))
        compose.runOnIdle { rows.value = listOf("c") }
        val tops = List(60) {
            compose.mainClock.advanceTimeByFrame()
            top("c")
        }
        assertTrue(tops.count { it > 5.dp && it < 95.dp } >= 3, "$tops")
        assertEquals(0.dp, tops.last())
        compose.onAllNodesWithTag("a").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        compose.runOnIdle { rows.value = listOf("a", "c") }
        val back = List(60) {
            compose.mainClock.advanceTimeByFrame()
            top("c")
        }
        assertEquals(100.dp, back.last(), "the same one can come back: $back")
    }

    private fun showList() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            scope = rememberCoroutineScope()
            val late = rememberLateRows()
            LazyColumn(Modifier.width(300.dp).height(tall.value.dp), list) {
                late.begin()
                rows.value.forEach { row -> lateItem(late, row) { Box(it.testTag(row).fillMaxWidth().height(100.dp)) } }
            }
        }
        compose.mainClock.advanceTimeBy(100)
    }

    private fun top(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().top
}
