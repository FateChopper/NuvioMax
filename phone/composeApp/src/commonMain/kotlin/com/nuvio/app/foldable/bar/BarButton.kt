package com.nuvio.app.foldable.bar

import com.nuvio.app.AppScreenTab
import com.nuvio.app.features.media.MediaSection

/** What can stand on the navigation bar: a tab, or a [section] of the Media tab. Names are saved. */
internal enum class BarButton(val tab: AppScreenTab, val section: MediaSection? = null) {
    Home(AppScreenTab.Home),
    Search(AppScreenTab.Search),
    Library(AppScreenTab.Library),
    Media(AppScreenTab.Media),
    Music(AppScreenTab.Media, MediaSection.Music),
    YouTube(AppScreenTab.Media, MediaSection.YouTube),
    Streams(AppScreenTab.Media, MediaSection.Streams),
    Audiobooks(AppScreenTab.Media, MediaSection.Audiobooks),
    Podcasts(AppScreenTab.Media, MediaSection.Podcasts),
    LiveTv(AppScreenTab.LiveTv),
    Settings(AppScreenTab.Settings),
    ;

    /** Moves, but never leaves the bar: Home is where back goes, and the profile holds the settings that bring the rest back. */
    val stays: Boolean get() = this == Home || this == Settings

    companion object {
        val Default = listOf(Home, Search, Library, Media, LiveTv, Settings)
    }
}

/** The bar's buttons in order, and those left [off] it. */
internal data class BarLayout(val bar: List<BarButton>, val off: List<BarButton>) {
    /** What the More button opens; empty without one. The Media button already leads to its sections, so they alone need no menu. */
    val menu: List<BarButton> = off.takeIf { rest -> rest.any { it.section == null || BarButton.Media !in bar } }.orEmpty()

    /** With the More button's. */
    val places: Int get() = bar.size + (if (menu.isEmpty()) 0 else 1)

    /**
     * The button that stands for the open page; null when only the menu leads there. Media and one of its sections can both do:
     * then it is the one that was [tapped].
     */
    fun current(tab: AppScreenTab, section: MediaSection, tapped: BarButton? = null): BarButton? =
        tapped?.takeIf { it in bar && it.tab == tab && (it.section == null || it.section == section) }
            ?: bar.firstOrNull { it.tab == tab && it.section == section }
            ?: bar.firstOrNull { it.tab == tab && it.section == null }
}

/** As many as a cover screen shows without squeezing them. */
internal const val MaxBarButtons = 6

/**
 * [chosen] as it fits: without what is not [available], never without the buttons that stay, and the last ones off when there is
 * no room.
 */
internal fun barLayout(chosen: List<BarButton>, available: Set<BarButton>): BarLayout {
    val bar = chosen.filter { it in available }.distinct().toMutableList()
    if (BarButton.Home !in bar) bar.add(0, BarButton.Home)
    if (BarButton.Settings !in bar) bar.add(BarButton.Settings)
    while (true) {
        val layout = BarLayout(bar.toList(), BarButton.entries.filter { it in available && it !in bar })
        if (layout.places <= MaxBarButtons) return layout
        bar.removeAt(bar.indexOfLast { !it.stays })
    }
}

/** [button] in the place of [target], which moves over. Buttons that are not shown now keep theirs. */
internal fun List<BarButton>.moved(button: BarButton, target: BarButton): List<BarButton> {
    val (from, to) = indexOf(button) to indexOf(target)
    return if (from < 0 || to < 0) this else toMutableList().apply { add(to, removeAt(from)) }
}

/** A new button goes before the profile while that closes the bar, else last. */
internal fun List<BarButton>.withNew(button: BarButton): List<BarButton> =
    (this - button).let { if (it.lastOrNull() == BarButton.Settings) it.dropLast(1) + button + BarButton.Settings else it + button }
