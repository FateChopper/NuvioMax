package com.nuvio.app.features.themestore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import com.nuvio.app.core.ui.MovingPages
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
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
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.home.components.HomePosterCard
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
        heroHeight = { width, height -> if (width >= 600.dp) height * 0.74f else height * 0.76f },
        hero = if (state.heroes.isEmpty()) null else { room -> Premiere(state, pager, room) },
    ) { width ->
        val margin = skinMargin(width) + 2.dp
        val narrow = width < 600.dp
        for ((title, items) in listOf(next to state.resume, coming to state.upcoming)) {
            if (items.isNotEmpty()) item("resume_$title", "resume") {
                Column {
                    SkinHeading(title, Modifier.padding(horizontal = margin), 21)
                    LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(items, key = { it.skinKey() }) { NextCard(it, state, if (narrow) 276.dp else 320.dp) }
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

/** In a fold, measure the actual pane before deciding how much of the synopsis fits. */
@Composable
private fun Premiere(state: SkinHomeState, pager: MovingPages, room: HeroRoom) {
    val base = MaterialTheme.colorScheme.background
    val live = rememberSkinLive(LocalSkin.current.skin.live)
    BoxWithConstraints(room.modifier) {
        val short = maxHeight < 360.dp
        val wide = maxWidth >= 600.dp
        val margin = if (wide) 36.dp else 16.dp
        val typeSize = if (short) 26 else if (wide) 48 else 38
        val showDescription = maxHeight >= 430.dp
        val showFacts = maxHeight >= 216.dp
        val moves = live.deviceAllows
        HorizontalPager(pager.here(), Modifier.fillMaxSize(), key = { state.heroes[it].stableKey() }) { page ->
            val item = state.heroes[page]
            val (art, backup) = item.heroArt()
            val resume = state.heroResume(item)
            Box(Modifier.fillMaxSize().clipToBounds().then(state.heroClick(item))) {
                // Reduced motion keeps the image and the page together.
                val picture = Modifier.fillMaxSize()
                SkinArt(
                    art,
                    item.name,
                    if (moves) picture.graphicsLayer {
                        translationX = size.width * 0.32f * ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                    }.drifts(live) else picture,
                    backup,
                    BiasAlignment(0f, -0.5f),
                    preview = item,
                )
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to base.copy(alpha = 0.38f),
                    0.23f to base.copy(alpha = 0f),
                    0.63f to base.copy(alpha = if (wide) 0.4f else 0.72f),
                    1f to base,
                )))
                if (wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                    0f to base.copy(alpha = 0.88f),
                    0.58f to base.copy(alpha = 0f),
                )))
                Column(
                    Modifier.align(if (wide) Alignment.BottomStart else Alignment.BottomCenter)
                        .padding(start = margin, end = margin, bottom = if (short) 28.dp else 38.dp)
                        .widthIn(max = if (wide) 460.dp else 360.dp).fillMaxWidth(),
                    Arrangement.spacedBy(if (short) 6.dp else 10.dp),
                    if (wide) Alignment.Start else Alignment.CenterHorizontally,
                ) {
                    SkinTitleArt(
                        item,
                        MaterialTheme.typography.displayLarge.copy(fontSize = typeSize.sp, lineHeight = (typeSize + 2).sp, letterSpacing = (-0.8).sp, fontWeight = FontWeight.Bold),
                        height = if (short) 48.dp else 96.dp,
                        center = !wide,
                    )
                    val facts = resume?.skinDetail()?.takeIf { it.isNotBlank() } ?: item.factLine()
                    if (showFacts && facts != null) Text(facts, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (showDescription) item.description?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = if (wide) TextAlign.Start else TextAlign.Center)
                    }
                    resume?.skinProgress()?.let { SkinProgress(it, Modifier.width(176.dp).clip(CircleShape), Color.White) }
                    Row(Modifier.widthIn(max = 332.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        HeroTitleAction(item, state, resume, Modifier.weight(1f))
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
                Text(item.skinDetail(), Modifier.weight(1f), Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            item.skinProgress()?.let { SkinProgress(it, Modifier.fillMaxWidth().clip(CircleShape), Color.White) }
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
