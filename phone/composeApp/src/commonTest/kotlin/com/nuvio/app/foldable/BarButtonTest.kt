package com.nuvio.app.foldable

import com.nuvio.app.AppScreenTab
import com.nuvio.app.features.media.MediaSection
import com.nuvio.app.foldable.bar.BarButton
import com.nuvio.app.foldable.bar.BarButton.Audiobooks
import com.nuvio.app.foldable.bar.BarButton.Home
import com.nuvio.app.foldable.bar.BarButton.Library
import com.nuvio.app.foldable.bar.BarButton.LiveTv
import com.nuvio.app.foldable.bar.BarButton.Media
import com.nuvio.app.foldable.bar.BarButton.Music
import com.nuvio.app.foldable.bar.BarButton.Search
import com.nuvio.app.foldable.bar.BarButton.Settings
import com.nuvio.app.foldable.bar.BarButton.Streams
import com.nuvio.app.foldable.bar.BarButton.YouTube
import com.nuvio.app.foldable.bar.MaxBarButtons
import com.nuvio.app.foldable.bar.barLayout
import com.nuvio.app.foldable.bar.moved
import com.nuvio.app.foldable.bar.withNew
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BarButtonTest {
    private val everything = BarButton.entries.toSet()

    @Test
    fun theUsualBarNeedsNoMenu() {
        assertEquals(BarButton.Default, barLayout(BarButton.Default, everything).bar)
        assertEquals(emptyList(), barLayout(BarButton.Default, everything).menu)
        assertEquals(listOf(Home, Search, Library, Media, Settings), barLayout(BarButton.Default, everything - LiveTv).bar)
    }

    @Test
    fun whatIsLeftOffGoesInTheMenu() {
        val layout = barLayout(listOf(Home, Music, YouTube, Settings), everything)
        assertEquals(listOf(Search, Library, Media, Streams, Audiobooks, BarButton.Podcasts, LiveTv), layout.menu)
    }

    @Test
    fun homeAndTheProfileAlwaysStay() {
        assertEquals(listOf(Home, Settings), barLayout(emptyList(), setOf(Home, Settings)).bar)
        assertEquals(listOf(Settings, Music, Home), barLayout(listOf(Settings, Music, Home), everything).bar)
    }

    @Test
    fun aBarNeverHoldsMoreThanFits() {
        val layout = barLayout(BarButton.entries, everything)
        assertEquals(MaxBarButtons, layout.places)
        assertTrue(layout.menu.isNotEmpty() && Home in layout.bar && Settings in layout.bar)
        assertEquals(everything, (layout.bar + layout.off).toSet())
    }

    @Test
    fun theOpenPageLightsItsOwnButtonFirst() {
        val both = barLayout(listOf(Home, Media, Music, Settings), everything)
        assertEquals(Music, both.current(AppScreenTab.Media, MediaSection.Music))
        assertEquals(Media, both.current(AppScreenTab.Media, MediaSection.YouTube))
        assertNull(both.current(AppScreenTab.LiveTv, MediaSection.Music))
        assertNull(barLayout(listOf(Home, Music, Settings), everything).current(AppScreenTab.Media, MediaSection.YouTube))
    }

    @Test
    fun aNewButtonGoesBeforeTheProfile() {
        assertEquals(listOf(Home, Music, Settings), listOf(Home, Settings).withNew(Music))
        assertEquals(listOf(Settings, Home, Music), listOf(Settings, Home).withNew(Music))
        assertEquals(listOf(Search, Home, Settings), listOf(Home, Search, Settings).moved(Home, Search))
    }

    @Test
    fun aButtonThatIsNotShownKeepsItsPlace() {
        val shown = barLayout(BarButton.Default, everything - LiveTv).bar
        val chosen = BarButton.Default.moved(shown[1], shown[2])
        assertEquals(listOf(Home, Library, Search, Media, LiveTv, Settings), chosen)
        assertEquals(listOf(Home, Library, Search, Media, Settings), barLayout(chosen, everything - LiveTv).bar)
    }

    @Test
    fun theTappedOneOfTwoButtonsLights() {
        val both = barLayout(listOf(Home, Media, YouTube, Settings), everything)
        assertEquals(Media, both.current(AppScreenTab.Media, MediaSection.YouTube, tapped = Media))
        assertEquals(YouTube, both.current(AppScreenTab.Media, MediaSection.YouTube, tapped = YouTube))
        assertEquals(Media, both.current(AppScreenTab.Media, MediaSection.Music, tapped = YouTube))
        assertEquals(Home, both.current(AppScreenTab.Home, MediaSection.YouTube, tapped = Media))
    }
}
