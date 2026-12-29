package com.nuvio.app.features.downloads

import androidx.compose.foundation.lazy.LazyItemScope
import com.nuvio.app.foldable.motion.FoldMotion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.foldable.HingeClearance
import com.nuvio.app.foldable.HingeSplit
import com.nuvio.app.foldable.foldPanePadding

/** The rows of one list on the downloads page, collected before they are laid out in one column or two. */
internal class DownloadRowList(build: DownloadRowList.() -> Unit) {
    internal class Row(val key: String, val heading: Boolean, val content: @Composable () -> Unit)

    internal val rows = mutableListOf<Row>()

    init {
        build()
    }

    fun row(key: String, content: @Composable () -> Unit) {
        rows += Row(key, heading = false, content)
    }

    /** A row that stays as wide as the page. */
    fun heading(key: String, content: @Composable () -> Unit) {
        rows += Row(key, heading = true, content)
    }

    /** The rows in pairs. A heading, and a row left over before one, is on its own. */
    internal fun pairs(): List<Pair<Row, Row?>> = buildList {
        var waiting: Row? = null
        fun settle() {
            waiting?.let { add(it to null) }
            waiting = null
        }
        for (row in rows) {
            val before = waiting
            when {
                row.heading -> {
                    settle()
                    add(row to null)
                }
                before == null -> waiting = row
                else -> {
                    add(before to row)
                    waiting = null
                }
            }
        }
        settle()
    }
}

/** One list, two rows beside each other if there is [room]. [name] tells its pairs from those of other lists on the page. */
internal fun LazyListScope.downloadList(name: String, room: Boolean, list: DownloadRowList) {
    if (!room) {
        items(list.rows, key = { it.key }) { row -> Box(moving()) { row.content() } }
        return
    }
    // By place, as every row after one that goes moves to the other half or up.
    itemsIndexed(list.pairs(), key = { index, (start) -> if (start.heading) start.key else "$name:$index" }) { _, (start, end) ->
        if (start.heading) {
            Box(moving()) { start.content() }
        } else {
            HingeSplit(
                modifier = moving().fillMaxWidth(),
                start = { Box(Modifier.padding(end = HingeClearance)) { key(start.key) { start.content() } } },
                end = { Box(Modifier.padding(start = HingeClearance)) { end?.let { key(it.key) { it.content() } } } },
                fallbackStartWidth = LocalWindowInfo.current.containerDpSize.width / 2,
                shaded = false,
            )
        }
    }
}

private fun LazyItemScope.moving(): Modifier = Modifier.animateItem(FoldMotion.fade(), FoldMotion.settle(), FoldMotion.press())

/** One of two lists beside each other. */
@Composable
internal fun DownloadPane(list: DownloadRowList) = LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = foldPanePadding(),
    verticalArrangement = Arrangement.spacedBy(MaterialTheme.nuvio.spacing.listGap),
) {
    downloadList(name = "", room = false, list)
}
