package com.nuvio.app.features.browse

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.themestore.SkinCard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowseLayoutTest {
    private fun columns(card: SkinCard, posters: Int = 3, isOpen: Boolean = false, hasLargeLetters: Boolean = false) =
        browseColumns(card, posters, isOpen, hasLargeLetters)

    @Test
    fun `wider cards have fewer columns`() {
        assertEquals(3, columns(SkinCard.Poster))
        assertEquals(2, columns(SkinCard.Square))
        assertEquals(1, columns(SkinCard.Wide))
    }

    @Test
    fun `an open page has as many columns on each side of the fold`() {
        for (card in SkinCard.entries) for (posters in 2..9) for (large in listOf(false, true)) {
            val columns = columns(card, posters, isOpen = true, hasLargeLetters = large)
            assertTrue(columns >= 2 && columns % 2 == 0, "$card has $columns columns for $posters posters")
        }
    }

    @Test
    fun `large letters never leave a page without a column`() {
        for (card in SkinCard.entries) assertTrue(columns(card, posters = 2, hasLargeLetters = true) >= 1)
    }

    @Test
    fun `no cell lies on the fold and none leaves the page`() {
        for (width in 600..1_000 step 40) for (columns in 2..8) {
            val fold = width / 2 - 20..width / 2 + 20
            val cells = browseCells(width, columns, gap = 12, fold)
            assertEquals(columns, cells.starts.size)
            cells.starts.forEach { start ->
                assertTrue(start >= 0 && start + cells.width <= width)
                assertTrue(start + cells.width <= fold.first || start >= fold.last, "$start lies on $fold")
            }
        }
    }

    @Test
    fun `the last cell ends where the page does`() {
        val beside = browseCells(width = 760, columns = 7, gap = 12, fold = 310..350)
        assertEquals(760, beside.starts.last() + beside.width)
        assertEquals(0, beside.starts.first())
    }

    @Test
    fun `a wider side behind the fold gets a column more when the pictures then fill more of the page`() {
        assertEquals(7, fillingColumns(columns = 6, width = 760, gap = 12, fold = 310..350))
        assertEquals(6, fillingColumns(columns = 6, width = 760, gap = 12, fold = 360..400))
        assertEquals(2, fillingColumns(columns = 2, width = 760, gap = 12, fold = 310..350))
        assertEquals(3, fillingColumns(columns = 3, width = 360, gap = 12, fold = null))
    }

    @Test
    fun `without a fold the cells share the width`() {
        val cells = browseCells(width = 324, columns = 3, gap = 12, fold = null)
        assertEquals(100, cells.width)
        assertEquals(listOf(0, 112, 224), cells.starts)
    }

    @Test
    fun `related titles share a genre, the closest first`() {
        fun title(id: String, vararg genres: String) = MetaPreview(id = id, type = "movie", name = id, genres = genres.toList())
        val shown = title("shown", "Drama", "Crime")
        val all = listOf(shown, title("comedy", "Comedy"), title("drama", "drama"), title("both", "Crime", "Drama"), title("both", "Crime", "Drama"))

        assertEquals(listOf("both", "drama"), relatedTitles(shown, all).map { it.id })
        assertEquals(emptyList(), relatedTitles(title("none"), all))
        // A film and a series can have the same number.
        val series = title("shown", "Drama").copy(type = "series")
        assertEquals(listOf(series), relatedTitles(shown, listOf(shown, series)))
    }

    @Test
    fun `cards that are no posters take the picture without lettering`() {
        val item = MetaPreview(id = "1", type = "movie", name = "Dune", poster = "poster", banner = "banner", landscapePoster = "wide")
        assertEquals("poster", item.pictureFor(SkinCard.Poster))
        for (card in listOf(SkinCard.Wide, SkinCard.Square, SkinCard.Round)) {
            assertEquals("banner", item.pictureFor(card))
            assertTrue(item.isWithoutLettering(card))
            // With only a poster the title is printed on it already.
            assertEquals("poster", item.copy(banner = " ", landscapePoster = null).pictureFor(card))
            assertFalse(item.copy(banner = " ", landscapePoster = null).isWithoutLettering(card))
        }
    }
}
