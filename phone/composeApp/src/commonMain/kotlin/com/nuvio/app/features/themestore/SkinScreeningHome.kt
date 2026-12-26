package com.nuvio.app.features.themestore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.LocalPosterCardStyle
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.watchprogress.continueWatchingItemKey
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_view_all
import org.jetbrains.compose.resources.stringResource

/** One film from edge to edge, then large cards, a numbered chart, and wide and tall rows in turn. */
@Composable
internal fun ScreeningHome(state: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val (next, coming) = resumeTitles()
    val viewAll = stringResource(Res.string.home_view_all)
    val pager = rememberHeroPager(state)
    SkinFeed(
        state,
        posture,
        list,
        gap = 22.dp,
        heroHeight = { width, height -> if (width >= 600.dp) height * 0.80f else height * 0.84f },
        hero = if (state.heroes.isEmpty()) null else { room -> Premiere(state, pager, room) },
    ) { width ->
        val margin = skinMargin(width) + 2.dp
        val narrow = width < 600.dp
        for ((title, items) in listOf(next to state.resume, coming to state.upcoming)) {
            if (items.isNotEmpty()) item("resume_$title", "resume") {
                Column {
                    SkinHeading(title, Modifier.padding(horizontal = margin), 21)
                    LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(items, key = { continueWatchingItemKey(it) + it.videoId }) { NextCard(it, state, if (narrow) 276.dp else 320.dp) }
                    }
                }
            }
        }
        val chart = state.shelves.firstOrNull { it is SkinTitles && it.items.size >= 3 }
        state.shelves.forEachIndexed { index, shelf ->
            item(shelf.key, if (shelf === chart) "chart" else "shelf") {
                Column {
                    SkinHeading(shelf.title, Modifier.padding(horizontal = margin), 21, viewAll, state.openAll(shelf))
                    if (shelf === chart && shelf is SkinTitles) Chart(shelf, state, margin, if (narrow) 150.dp else 168.dp)
                    else SkinShelfRow(shelf, state, rememberSkinPosters(if (narrow) 140.dp else 156.dp, landscape = index % 2 == 1), margin)
                }
            }
        }
    }
}

/** The film itself: its picture comes slowly closer, its words stand centred at the foot. */
@Composable
private fun Premiere(state: SkinHomeState, pager: PagerState, room: HeroRoom) {
    val base = MaterialTheme.colorScheme.background
    val live = rememberSkinLive(LocalSkin.current.skin.live)
    Box(room.modifier) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { state.heroes[it].stableKey() }) { page ->
            val item = state.heroes[page]
            val (art, backup) = item.heroArt()
            Box(Modifier.fillMaxSize().clipToBounds().then(state.heroClick(item))) {
                // The picture moves at half the speed of the page, as a stage behind its curtain does.
                SkinArt(
                    art,
                    item.name,
                    Modifier.fillMaxSize().graphicsLayer {
                        translationX = size.width * 0.5f * ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                    }.drifts(live),
                    backup,
                    BiasAlignment(0f, -0.5f),
                    preview = item,
                )
                Box(Modifier.fillMaxSize().skinScrim(base, 0.42f))
                // Beside the upright capsule the picture fades in from the dark.
                if (room.wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base, 0.18f to base.copy(alpha = 0f))))
                Column(
                    Modifier.align(if (room.wide) Alignment.BottomStart else Alignment.BottomCenter)
                        .padding(start = if (room.wide) 30.dp else 24.dp, end = 24.dp, bottom = if (room.pane) 40.dp else 34.dp).widthIn(max = if (room.wide) 460.dp else 360.dp),
                    Arrangement.spacedBy(12.dp),
                    if (room.wide) Alignment.Start else Alignment.CenterHorizontally,
                ) {
                    SkinTitleArt(item, MaterialTheme.typography.displayLarge.copy(fontSize = 44.sp, lineHeight = 46.sp, letterSpacing = (-0.8).sp), height = 104.dp, center = !room.wide)
                    item.factLine()?.let { Text(it, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    item.description?.let {
                        Text(it, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = if (room.wide) TextAlign.Start else TextAlign.Center)
                    }
                    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
                        SkinDetailsButton(item, state, Modifier.widthIn(min = 170.dp), Icons.Rounded.PlayArrow)
                        SkinSaveButton(item, fill = Color.White.copy(alpha = 0.22f), shape = CircleShape)
                        MoreButton(item, state, Color.White.copy(alpha = 0.22f))
                    }
                }
            }
        }
        SkinDots(pager, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), on = Color.White, off = Color.White.copy(alpha = 0.38f))
    }
}

/** A started title: everything about it is on the picture. */
@Composable
private fun NextCard(item: ContinueWatchingItem, state: SkinHomeState, width: Dp) {
    val shape = RoundedCornerShape(LocalSkin.current.skin.cardCorner)
    Box(Modifier.width(width).aspectRatio(16f / 10f)) {
        SkinResumeArt(item, state, Modifier.fillMaxSize(), LocalSkin.current.skin.cardCorner, progress = false)
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().clip(shape).skinScrim(Color(0xE6000000), 0f).padding(start = 16.dp, end = 16.dp, top = 44.dp, bottom = 14.dp),
            Arrangement.spacedBy(5.dp),
        ) {
            Text(item.title, color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp), Color.White)
                item.skinProgress()?.let { done ->
                    Box(Modifier.width(54.dp).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.35f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(done).background(Color.White, CircleShape))
                    }
                }
                Text(item.subtitle, Modifier.weight(1f), Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The first ten of a row, each with its place beside its name. */
@Composable
private fun Chart(shelf: SkinTitles, state: SkinHomeState, margin: Dp, width: Dp) {
    val posters = rememberSkinPosters(width)
    val colors = MaterialTheme.colorScheme
    LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(shelf.items.distinctBy { it.stableKey() }.take(10), key = { _, item -> item.stableKey() }) { index, item ->
            Column(Modifier.width(posters.widthDp.dp), Arrangement.spacedBy(8.dp)) {
                CompositionLocalProvider(LocalPosterCardStyle provides posters.copy(hideLabelsEnabled = true)) {
                    HomePosterCard(
                        item,
                        isWatched = WatchingState.isPosterWatched(state.watchedKeys, item, state.fullyWatchedKeys),
                        showRating = state.showRatings,
                        onClick = state.onTitle?.let { { it(item) } },
                        onLongClick = state.onTitleMenu?.let { { it(item) } },
                    )
                }
                Row(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Text("${index + 1}", color = colors.onBackground, style = MaterialTheme.typography.displayLarge.copy(fontSize = 34.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold))
                    Column {
                        Text(item.name, color = colors.onBackground, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        item.genres.firstOrNull()?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}
