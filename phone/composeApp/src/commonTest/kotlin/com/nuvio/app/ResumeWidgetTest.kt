package com.nuvio.app

import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.ResumeWidgetTitle
import com.nuvio.app.foldable.resumeWidgetGrid
import kotlin.test.Test
import kotlin.test.assertEquals

class ResumeWidgetTest {
    private fun item(id: String, title: String = id, nextUp: Boolean = false, image: String? = null, poster: String? = null) =
        ContinueWatchingItem(
            parentMetaId = id, parentMetaType = "series", videoId = "$id:1:1", title = title, subtitle = "S1 E1",
            imageUrl = image, poster = poster, isNextUp = nextUp, resumePositionMs = 0, durationMs = 100, progressFraction = 0.4f,
        )

    @Test
    fun everyTitleShowsOnceWithAPicture() {
        val titles = ResumeWidgetTitle.of(listOf(item("a", image = "", poster = "p"), item("a"), item("b", title = ""), item("c", nextUp = true)))
        assertEquals(listOf("a", "c"), titles.map { it.title })
        assertEquals("p", titles.first().imageUrl)
        assertEquals(listOf(0.4f, 0f), titles.map { it.progress })
    }

    @Test
    fun aLargerWidgetShowsMore() {
        assertEquals(1 to 1, resumeWidgetGrid(140f, 90f))
        assertEquals(2 to 1, resumeWidgetGrid(320f, 120f))
        assertEquals(4 to 3, resumeWidgetGrid(700f, 500f))
    }
}
