package com.nuvio.app.features.themestore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import com.nuvio.app.core.ui.MovingPages
import com.nuvio.app.core.ui.rememberMovingPages
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.foldable.HingeSplit
import com.nuvio.app.foldable.HingeStack
import com.nuvio.app.foldable.glass.FoldPageArtAtFirst
import com.nuvio.app.foldable.home.HomePreviewFront
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_page_continue_watching
import nuvio.composeapp.generated.resources.upcoming_section_title
import org.jetbrains.compose.resources.stringResource

/** The Home of the skin in use. [posture] is given by a preview, which is always flat. */
@Composable
internal fun SkinHome(state: SkinHomeState, scroll: SkinHomeScroll, modifier: Modifier = Modifier, posture: SkinPosture = SkinPosture.current()) {
    Box(modifier.fillMaxSize().requiredSizeIn(minWidth = SmallestPage, minHeight = SmallestPage)) {
        FoldPageArtAtFirst { state.heroes.firstOrNull()?.pageArt() }
        val skin = LocalSkin.current.skin
        when (skin.home) {
            SkinHomeKind.Nuvio -> Unit
            SkinHomeKind.Panes -> PanesHome(state, posture, scroll.list)
            SkinHomeKind.Billboard -> BillboardHome(state, posture, scroll.list)
            SkinHomeKind.Wide -> WideHome(state, posture, scroll.list)
            SkinHomeKind.Worlds -> WorldsHome(state, posture, scroll.list)
            SkinHomeKind.TileGrid -> TileGridHome(state, posture, scroll)
            SkinHomeKind.TileRow -> TileRowHome(state, posture, scroll)
            SkinHomeKind.Channels -> ChannelsHome(state, posture, scroll)
            SkinHomeKind.Spotlight -> SpotlightHome(state, posture, scroll)
            SkinHomeKind.Mosaic -> MosaicHome(state, posture, scroll)
            SkinHomeKind.Swipe -> SwipeHome(state, posture, scroll)
            SkinHomeKind.Shortcuts -> ShortcutsHome(state, posture, scroll)
            SkinHomeKind.Tapes -> RewindHome(state, posture, scroll)
            SkinHomeKind.Bubbles -> BubbleHome(state, posture, scroll)
            SkinHomeKind.Screening -> ScreeningHome(state, posture, scroll.list)
            SkinHomeKind.Tonal -> TonalHome(state, posture, scroll.list)
            SkinHomeKind.Strips -> StripsHome(state, posture, scroll.list)
            SkinHomeKind.Deck -> DeckHome(state, posture, scroll.list)
            SkinHomeKind.Feed -> FeedHome(state, posture, scroll.list)
            SkinHomeKind.Cover -> CoverHome(state, posture, scroll)
            SkinHomeKind.Cross -> CrossHome(state, posture, scroll)
            SkinHomeKind.Metro -> MetroHome(state, posture, scroll)
            SkinHomeKind.Dual -> DualHome(state, posture, scroll)
            SkinHomeKind.Picks -> PicksHome(state, posture, scroll)
            SkinHomeKind.Pins -> PinHome(state, posture, scroll)
            SkinHomeKind.Spatial -> SpatialHome(state, posture, scroll.list)
        }
    }
}

/** No skin has to lay itself out smaller than this: for a moment, a page that is opening or folding has no size at all. */
private val SmallestPage = 240.dp

/** [lead] and [rest] on the two halves of a bent screen; [lead] is above or at the start. */
@Composable
internal fun SkinPanes(posture: SkinPosture, startWidth: Dp, lead: @Composable () -> Unit, rest: @Composable () -> Unit) = when (posture) {
    SkinPosture.Tabletop -> HingeStack(Modifier.fillMaxSize(), top = lead, bottom = rest)
    else -> HingeSplit(Modifier.fillMaxSize(), start = lead, end = rest, fallbackStartWidth = startWidth)
}

/** Two halves of a page, on either side of the hinge if there is a bent one. */
@Composable
internal fun SkinPanesOrHalves(posture: SkinPosture, width: Dp, lead: @Composable () -> Unit, rest: @Composable () -> Unit) {
    if (posture == SkinPosture.Book) SkinPanes(posture, width / 2, lead, rest)
    else Row(Modifier.fillMaxSize()) { Box(Modifier.weight(1f)) { lead() }; Box(Modifier.weight(1f)) { rest() } }
}

/** The size of a hero: [height] on a flat page, the whole pane ([pane]) on a bent one. */
internal class HeroRoom(val pane: Boolean, val width: Dp, val height: Dp) {
    val wide get() = width >= 600.dp
    val modifier: Modifier get() = if (pane) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(height)
}

/** A list of rows below a hero, or beside it on a bent screen. What was watched last floats over it until its row is in sight, unless [resumeInHero]. */
@Composable
internal fun SkinFeed(
    state: SkinHomeState,
    posture: SkinPosture,
    list: LazyListState,
    gap: Dp,
    heroHeight: (width: Dp, height: Dp) -> Dp,
    hero: (@Composable (HeroRoom) -> Unit)?,
    resumeInHero: Boolean = false,
    rows: LazyListScope.(width: Dp) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val top = skinTopInset()
    val bottom = skinBottomInset()
    val width = maxWidth
    val height = maxHeight
    val split = hero != null && posture != SkinPosture.Flat
    val feed: @Composable (Dp) -> Unit = { rowsWidth ->
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(
                top = when {
                    posture == SkinPosture.Tabletop && split -> 16.dp
                    split || hero == null -> top + 12.dp
                    else -> 0.dp
                },
                bottom = bottom,
            ),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (hero != null && !split) item("hero", "hero") { hero(HeroRoom(false, width, heroHeight(width, height))) }
            rows(rowsWidth)
        }
    }
    if (split) {
        val room = HeroRoom(true, if (posture == SkinPosture.Book) width / 2 else width, height)
        SkinPanes(posture, width / 2, lead = { hero?.invoke(room) }, rest = { feed(room.width) })
    } else {
        feed(width)
        // Only while the row of started titles is still out of sight.
        val rowHidden by remember(list) {
            derivedStateOf {
                val page = list.layoutInfo
                val row = page.visibleItemsInfo.firstOrNull { it.contentType == "resume" }
                list.firstVisibleItemIndex == 0 && (row == null || row.offset + row.size * 0.7f > page.viewportEndOffset - page.afterContentPadding)
            }
        }
        if (hero != null && !(resumeInHero && width >= 600.dp)) {
            SkinContinueBar(
                state,
                visible = rowHidden,
                // At the start on a wide page, clear of the crease in its middle.
                Modifier.align(Alignment.BottomStart).padding(start = skinMargin(width) - 4.dp, end = skinMargin(width) - 4.dp, bottom = (bottom - 14.dp).coerceAtLeast(8.dp))
                    .widthIn(max = if (width >= 600.dp) minOf(width / 2 - 48.dp, 420.dp) else width),
            )
        }
    }
}

@Composable
internal fun resumeTitles() =
    stringResource(Res.string.compose_settings_page_continue_watching) to stringResource(Res.string.upcoming_section_title)

/** The backdrop, also where the hero is tall: a poster has the title in it already. */
internal fun MetaPreview.heroArt(): Pair<String?, String?> = (banner ?: landscapePoster) to poster

@Composable
internal fun rememberHeroPager(state: SkinHomeState): MovingPages {
    val pager = rememberMovingPages { state.heroes.size }
    FoldPageArtAtFirst { state.heroes.getOrNull(pager.settledPage)?.pageArt() }
    HomePreviewFront { state.heroes.getOrNull(pager.settledPage) }
    return pager
}

private fun MetaPreview.pageArt(): String? = heroArt().let { (art, backup) -> art ?: backup }

internal fun SkinHomeState.heroClick(item: MetaPreview): Modifier =
    onTitle?.let { open -> Modifier.clickable(role = Role.Button) { open(item) } } ?: Modifier
