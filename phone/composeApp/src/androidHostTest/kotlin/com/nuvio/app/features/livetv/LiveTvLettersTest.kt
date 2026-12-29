package com.nuvio.app.features.livetv

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiveTvLettersTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a letter's first channel stands below the header that stays`() {
        val list = LazyListState()
        lateinit var scope: CoroutineScope
        compose.setContent {
            scope = rememberCoroutineScope()
            LazyColumn(Modifier.size(300.dp, 600.dp), list, PaddingValues(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                stickyHeader(key = HeaderKey) { Box(Modifier.fillMaxWidth().height(88.dp).testTag("header")) }
                items(1_000) { Box(Modifier.fillMaxWidth().height(60.dp).testTag("channel $it")) }
            }
        }

        listOf(500, 3).forEach { channel ->
            compose.runOnIdle { scope.launch { list.scrollBelowHeader(channel + 1) } }
            val header = compose.onNodeWithTag("header").getUnclippedBoundsInRoot()
            val first = compose.onNodeWithTag("channel $channel").getUnclippedBoundsInRoot()
            assertTrue(first.top >= header.bottom && first.top < header.bottom + 40.dp, "$first under $header")
        }
    }
}
