package com.nuvio.app.features.themestore

import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which of the user's titles each theme's preview in the store shows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = android.app.Application::class)
class SkinPreviewTest {
    private fun home(titles: Int, banners: Boolean = true): SkinHomeState {
        val items = List(titles) { MetaPreview("t$it", "movie", "Title $it", poster = "p$it", banner = if (banners) "b$it" else null) }
        val section = HomeCatalogSection("popular", "Popular", "", "", CatalogTarget.Addon("", "movie", "popular"), items)
        return previewState(items.take(5), listOf(SkinTitles("popular", section, items, opensAll = true)))
    }

    private val SkinHomeState.row get() = (shelves.single() as SkinTitles).items

    @Test
    fun `every theme leads with another title`() = listOf(26, 40, 100).forEach { size ->
        val home = home(size)
        val leads = Skins.all.map { home.previewOf(it).heroes.first().stableKey() }
        assertEquals(leads.distinct(), leads, "with $size titles")
    }

    @Test
    fun `a row does not repeat the big titles while there are others`() {
        val home = home(40)
        Skins.all.forEach { skin ->
            val preview = home.previewOf(skin)
            assertEquals(5, preview.heroes.size)
            assertEquals(12, preview.row.size)
            assertTrue(preview.row.none { it in preview.heroes }, skin.id)
        }
    }

    @Test
    fun `few titles or none with wide art still fill a preview`() {
        Skins.all.forEach { skin ->
            assertEquals(2, home(2).previewOf(skin).heroes.size)
            assertEquals(1, home(1).previewOf(skin).row.size)
            assertEquals(5, home(12, banners = false).previewOf(skin).heroes.size)
            assertEquals(12, home(12).previewOf(skin).row.size)
        }
    }

    @Test
    fun `made-up titles stay in their order`() = Skins.all.forEach { assertTrue(SampleHome.previewOf(it) === SampleHome) }
}
