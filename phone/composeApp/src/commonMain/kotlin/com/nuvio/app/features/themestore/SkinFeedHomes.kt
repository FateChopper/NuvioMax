package com.nuvio.app.features.themestore

import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.heightIn
import com.nuvio.app.features.profiles.besideCornerOrb
import com.nuvio.app.features.profiles.cornerOrbRow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import com.nuvio.app.core.ui.MovingPages
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.profiles.ProfileRepository
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.LocalPosterCardStyle
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.personal.isPersonalChart
import com.nuvio.app.features.home.personal.isPersonalKey
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.glass.FoldGlassSurface
import com.nuvio.app.foldable.glass.FoldGlassTokens
import com.nuvio.app.foldable.glass.LocalFoldAmbience
import com.nuvio.app.foldable.glass.foldGlassPanel
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.absoluteValue
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_resume
import nuvio.composeapp.generated.resources.home_view_all
import nuvio.composeapp.generated.resources.skin_for_profile
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

// Liquid Glass

private val PaneGlass = FoldGlassTokens.E1.copy(cornerRadius = 32.dp, rimTopAlpha = 0.46f, rimBottomAlpha = 0.10f, specular = 0.42f)
private val SlabGlass = FoldGlassTokens.E2.copy(cornerRadius = 32.dp, blurRadius = 2.dp)

/** Match the specific title. An upcoming episode or a finished film has no place to resume. */
internal fun SkinHomeState.heroResume(item: MetaPreview): ContinueWatchingItem? {
    if (onResume == null || item.id.isBlank()) return null
    return resume.firstOrNull {
        it.parentMetaId == item.id && it.parentMetaType == item.type && !it.isWatched &&
            !it.isReleaseAlert && (it.skinProgress() ?: 1f) < 1f
    }
}

/** Both home screens still open details when the picture itself is tapped. */
@Composable
internal fun HeroTitleAction(item: MetaPreview, state: SkinHomeState, resume: ContinueWatchingItem?, modifier: Modifier) {
    val open = state.onResume
    val ink = MaterialTheme.colorScheme.background
    if (resume != null && open != null) {
        SkinButton(stringResource(Res.string.action_resume), { open(resume) }, modifier, Icons.Rounded.PlayArrow, Color.White, ink)
    } else {
        SkinDetailsButton(item, state, modifier, Icons.Rounded.Info, Color.White, ink)
    }
}

/** Every row is a pane of glass over the aurora; the hero floats too, inset on all sides. */
@Composable
internal fun PanesHome(state: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val titles = resumeTitles()
    val viewAll = stringResource(Res.string.home_view_all)
    val solid = !LocalFoldAmbience.current
    val pager = rememberHeroPager(state)
    // On a wide flat page the first row goes beside the hero.
    val beside = posture == SkinPosture.Flat && state.heroes.isNotEmpty() && state.resume.isNotEmpty()
    SkinFeed(
        state,
        posture,
        list,
        gap = 14.dp,
        heroHeight = { width, height ->
            if (width >= 600.dp) (height * 0.54f).coerceIn(260.dp, 460.dp) else (height * 0.62f).coerceIn(270.dp, 520.dp)
        },
        hero = if (state.heroes.isEmpty()) null else { room ->
            Row(
                room.modifier.padding(start = 12.dp, end = 12.dp, top = skinTopInset() + 8.dp, bottom = if (room.pane) 12.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                GlassHero(state, pager, Modifier.weight(1.5f).fillMaxHeight())
                if (beside && room.wide) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight().foldGlassPanel(PaneGlass, solid, FoldGlassTokens.AmbientPanelAlpha).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SkinHeading(titles.first)
                        state.resume.take(3).forEach { item ->
                            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                SkinResumeArt(item, state, Modifier.weight(1f).fillMaxHeight(), 16.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(item.skinDetail(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        repeat(3 - state.resume.take(3).size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        },
        resumeInHero = true,
    ) { width ->
        val pane: @Composable (String, (() -> Unit)?, @Composable () -> Unit) -> Unit = { title, open, content ->
            Column(
                Modifier.padding(horizontal = 12.dp).fillMaxWidth().foldGlassPanel(PaneGlass, solid, FoldGlassTokens.AmbientPanelAlpha).padding(top = 8.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SkinHeading(title, Modifier.padding(horizontal = 18.dp), action = viewAll, onClick = open)
                content()
            }
        }
        val shown = if (beside && width >= 600.dp) state.resume.drop(3) else state.resume
        for ((title, items) in listOf(titles.first to shown, titles.second to state.upcoming)) {
            if (items.isNotEmpty()) item("resume_$title", "resume") {
                pane(title, null) { SkinResumeRow(items, state, 18.dp, if (width < 600.dp) 220.dp else 250.dp) }
            }
        }
        state.shelves.forEach { shelf ->
            item(shelf.key, "shelf") {
                pane(shelf.title, state.openAll(shelf)) {
                    SkinShelfRow(shelf, state, rememberSkinPosters(if (width < 600.dp) 112.dp else 132.dp), 18.dp)
                }
            }
        }
    }
}

@Composable
private fun GlassHero(state: SkinHomeState, pager: MovingPages, modifier: Modifier) {
    val haze = rememberHazeState()
    val current = state.heroes[pager.currentPage.coerceAtMost(state.heroes.lastIndex)]
    BoxWithConstraints(modifier.clip(RoundedCornerShape(36.dp)).background(MaterialTheme.colorScheme.surface)) {
        val short = maxHeight < 260.dp
        val showMenu = maxWidth >= 320.dp
        val resume = state.heroResume(current)
        HorizontalPager(pager.here(), Modifier.fillMaxSize().hazeSource(haze), key = { state.heroes[it].stableKey() }) { page ->
            val item = state.heroes[page]
            val (art, backup) = item.heroArt()
            SkinArt(art, item.name, Modifier.fillMaxSize().then(state.heroClick(item)), backup, BiasAlignment(0f, -0.5f), preview = item)
        }
        // Keep the title on the artwork. Only the controls need a glass surface.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            (if (short) 0f else 0.28f) to Color.Transparent,
            0.72f to Color(0xC206102D),
            1f to Color(0xF0081030),
        )))
        Column(
            Modifier.align(Alignment.BottomStart).padding(12.dp).widthIn(max = 440.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 12.dp),
        ) {
            Column(Modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val size = if (short) 23 else 32
                SkinTitleArt(current, MaterialTheme.typography.headlineLarge.copy(fontSize = size.sp, lineHeight = (size + 3).sp, fontWeight = FontWeight.Bold), height = if (short) 40.dp else 76.dp)
                val detail = resume?.skinDetail()?.takeIf { it.isNotBlank() } ?: current.factLine()
                if (detail != null) Text(detail, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FoldGlassSurface(SlabGlass, haze, Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    HeroTitleAction(current, state, resume, Modifier.weight(1f))
                    SkinSaveButton(current, fill = Color.White.copy(alpha = 0.18f), shape = CircleShape)
                    if (showMenu) MoreButton(current, state, Color.White.copy(alpha = 0.18f))
                }
            }
        }
        SkinDots(pager, Modifier.align(Alignment.TopCenter).padding(top = 12.dp).clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 7.dp),
            on = Color.White, off = Color.White.copy(alpha = 0.5f))
    }
}

// Binge Night

/** A billboard, the first row with giant numbers, then posters set tight. */
@Composable
internal fun BillboardHome(everything: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val (state, filters) = rememberKindFilter(everything)
    val titles = resumeTitles()
    val viewAll = stringResource(Res.string.home_view_all)
    val pager = rememberHeroPager(state)
    SkinFeed(
        state,
        posture,
        list,
        gap = 14.dp,
        heroHeight = { width, height -> if (width >= 600.dp) height * 0.64f else minOf(height * 0.84f, width * 1.78f) },
        hero = if (state.heroes.isEmpty()) null else { room ->
            if (room.wide) WideBillboard(state, pager, room, filters) else CardBillboard(state, pager, room, filters)
        },
    ) { width ->
        val margin = skinMargin(width)
        val posters = if (width < 600.dp) 108.dp else 128.dp
        if (state.heroes.isEmpty()) item("filters", "filters") { filters(Modifier.besideCornerOrb().padding(horizontal = margin)) }
        skinResume(state, margin, if (width < 600.dp) 200.dp else 240.dp, titles) { SkinHeading(it, Modifier.padding(horizontal = margin)) }
        // Numbers are for charts: what suits the person or was saved has no order to count.
        val countable = state.shelves.filterIsInstance<SkinTitles>().filter { it.items.size >= 3 }
        val numbered = countable.firstOrNull { !isPersonalKey(it.section.key) || isPersonalChart(it.section.key) } ?: countable.firstOrNull()
        state.shelves.forEach { shelf ->
            item(shelf.key, if (shelf === numbered) "numbered" else "shelf") {
                Column {
                    SkinHeading(shelf.title, Modifier.padding(horizontal = margin), action = viewAll, onClick = state.openAll(shelf))
                    if (shelf === numbered && shelf is SkinTitles) NumberedRow(shelf, state, margin, posters + 6.dp)
                    else SkinShelfRow(shelf, state, rememberSkinPosters(posters), margin)
                }
            }
        }
    }
}

@Composable
private fun CardBillboard(state: SkinHomeState, pager: MovingPages, room: HeroRoom, filters: @Composable (Modifier) -> Unit) {
    val glow = MaterialTheme.colorScheme.secondary
    Column(
        room.modifier.background(Brush.verticalGradient(listOf(glow.copy(alpha = 0.75f), Color.Black))).padding(top = skinTopInset() + 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val profiles by ProfileRepository.state.collectAsStateWithLifecycle()
        profiles.activeProfile?.name?.takeIf { it.isNotBlank() }?.let {
            Text(
                stringResource(Res.string.skin_for_profile, it),
                Modifier.heightIn(min = cornerOrbRow()).wrapContentHeight().besideCornerOrb().padding(horizontal = 16.dp).semantics { heading() },
                color = Color.White,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        filters(Modifier.padding(horizontal = 16.dp))
        HorizontalPager(
            pager.here(),
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp),
            pageSpacing = 12.dp,
            key = { state.heroes[it].stableKey() },
        ) { page ->
            val item = state.heroes[page]
            // The poster is shown whole, with its own title, so the words below do not repeat it.
            Column(
                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(12.dp)).then(state.heroClick(item)),
            ) {
                SkinArt(item.poster ?: item.banner, item.name, Modifier.weight(1f).fillMaxWidth(), item.rawPosterUrl)
                Column(
                    Modifier.fillMaxWidth().padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (item.poster.isNullOrBlank()) SkinTitleArt(item, MaterialTheme.typography.displayLarge.copy(fontSize = 38.sp, lineHeight = 40.sp), center = true)
                    Text(item.genres.take(3).joinToString("  •  "), color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SkinDetailsButton(item, state, Modifier.weight(1f), Icons.Rounded.PlayArrow, Color.White, Color.Black)
                        SkinSaveButton(item)
                        MoreButton(item, state)
                    }
                }
            }
        }
    }
}

@Composable
private fun WideBillboard(state: SkinHomeState, pager: MovingPages, room: HeroRoom, filters: @Composable (Modifier) -> Unit) {
    val base = MaterialTheme.colorScheme.background
    Box(room.modifier) {
        HorizontalPager(pager.here(), Modifier.fillMaxSize(), key = { state.heroes[it].stableKey() }) { page ->
            val item = state.heroes[page]
            val (art, backup) = item.heroArt()
            Box(Modifier.fillMaxSize().then(state.heroClick(item))) {
                SkinArt(art, item.name, Modifier.fillMaxSize().alive(LocalSkinLive.current), backup, BiasAlignment(0f, -0.4f), preview = item)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base.copy(alpha = 0.88f), 0.62f to base.copy(alpha = 0f))).skinScrim(base, 0.45f))
                Column(
                    Modifier.align(Alignment.BottomStart).padding(start = 28.dp, end = 28.dp, bottom = 26.dp).widthIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SkinTitleArt(item, MaterialTheme.typography.displayLarge.copy(fontSize = 54.sp, lineHeight = 54.sp), height = 110.dp)
                    item.factLine()?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    item.description?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SkinDetailsButton(item, state, icon = Icons.Rounded.PlayArrow, fill = Color.White, ink = Color.Black)
                        SkinSaveButton(item)
                        MoreButton(item, state)
                    }
                }
            }
        }
        filters(Modifier.align(Alignment.TopStart).besideCornerOrb().padding(start = 28.dp, top = skinTopInset() + 4.dp))
        SkinDots(pager, Modifier.align(Alignment.BottomEnd).padding(28.dp))
    }
}

/** Posters that stand in front of their place in the row. */
@Composable
private fun NumberedRow(shelf: SkinTitles, state: SkinHomeState, margin: Dp, width: Dp) {
    val posters = rememberSkinPosters(width)
    val card = posters.widthDp.dp
    val colors = MaterialTheme.colorScheme
    val digits = with(LocalDensity.current) { (card * 1.36f).toSp() }
    val stroke = with(LocalDensity.current) { 3.dp.toPx() }
    LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(shelf.items.distinctBy { it.stableKey() }.take(10), key = { _, item -> item.stableKey() }) { index, item ->
            Row(verticalAlignment = Alignment.Bottom) {
                val number = (index + 1).toString()
                val style = MaterialTheme.typography.displayLarge.copy(fontSize = digits, lineHeight = digits, fontWeight = FontWeight.Black, letterSpacing = (-0.08f * digits.value).sp)
                Box(Modifier.offset(x = 10.dp).clearAndSetSemantics {}) {
                    Text(number, color = colors.background, style = style, maxLines = 1, softWrap = false)
                    Text(number, color = Color(0xFF8C8C8C), style = style.copy(drawStyle = Stroke(stroke)), maxLines = 1, softWrap = false)
                }
                CompositionLocalProvider(LocalPosterCardStyle provides posters) {
                    HomePosterCard(
                        item,
                        isWatched = WatchingState.isPosterWatched(state.watchedKeys, item, state.fullyWatchedKeys),
                        showRating = state.showRatings,
                        onClick = state.onTitle?.let { { it(item) } },
                        onLongClick = state.onTitleMenu?.let { { it(item) } },
                    )
                }
            }
        }
    }
}

// Blue Hour

/** A wide carousel that melts into the page, then rows of wide cards. */
@Composable
internal fun WideHome(everything: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val (state, filters) = rememberKindFilter(everything)
    val titles = resumeTitles()
    val viewAll = stringResource(Res.string.home_view_all)
    val pager = rememberHeroPager(state)
    val base = MaterialTheme.colorScheme.background
    SkinFeed(
        state,
        posture,
        list,
        gap = 16.dp,
        heroHeight = { width, height -> if (width >= 600.dp) minOf(height * 0.52f, width * 0.56f) else width * 1.02f + 24.dp },
        hero = if (state.heroes.isEmpty()) null else { room ->
            Column(room.modifier) {
                val start = if (room.wide) 28.dp else 16.dp
                Box(Modifier.weight(1f)) {
                HorizontalPager(pager.here(), Modifier.fillMaxSize(), key = { state.heroes[it].stableKey() }) { page ->
                    val item = state.heroes[page]
                    val (art, backup) = item.heroArt()
                    Box(Modifier.fillMaxSize().padding(top = LocalSkinTopBar.current).then(state.heroClick(item))) {
                        SkinArt(art, item.name, Modifier.fillMaxSize().alive(LocalSkinLive.current), backup, BiasAlignment(0.3f, -0.3f), preview = item)
                        Box(Modifier.fillMaxSize().skinScrim(base, 0.4f))
                        Column(
                            Modifier.align(Alignment.BottomStart).padding(horizontal = start, vertical = 6.dp).widthIn(max = 460.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SkinTitleArt(item, MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp, lineHeight = 36.sp), height = 80.dp)
                            item.factLine()?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            if (room.wide) item.description?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                SkinDetailsButton(item, state, icon = Icons.Rounded.Info)
                                SkinSaveButton(item)
                                MoreButton(item, state)
                            }
                        }
                    }
                }
                filters(Modifier.align(Alignment.TopStart).besideCornerOrb().padding(start = start, top = skinTopInset() + 4.dp))
                }
                SkinDots(pager, Modifier.align(Alignment.CenterHorizontally).padding(top = 14.dp, bottom = 4.dp), on = Color.White)
            }
        },
    ) { width ->
        val margin = skinMargin(width)
        skinResume(state, margin, if (width < 600.dp) 230.dp else 270.dp, titles) { SkinHeading(it, Modifier.padding(horizontal = margin), 21) }
        state.shelves.forEach { shelf ->
            item(shelf.key, "shelf") {
                Column {
                    SkinHeading(shelf.title, Modifier.padding(horizontal = margin), 21, viewAll, state.openAll(shelf))
                    SkinShelfRow(shelf, state, rememberSkinPosters(if (width < 600.dp) 116.dp else 132.dp, landscape = true), margin)
                }
            }
        }
    }
}

// Storybook

private val WorldGlows = listOf(
    Color(0xFF3568E0) to Color(0xFF1B2A7A),
    Color(0xFF8A46C8) to Color(0xFF3A1A6E),
    Color(0xFF0E8A8C) to Color(0xFF0C3A63),
    Color(0xFFB0467E) to Color(0xFF4A1A5C),
    Color(0xFFA85A2A) to Color(0xFF4F1F4A),
    Color(0xFF4A6A8E) to Color(0xFF1E2A55),
)

/** A carousel whose neighbours peek in, tiles that open whole catalogs, then soft posters. */
@Composable
internal fun WorldsHome(state: SkinHomeState, posture: SkinPosture, list: LazyListState) {
    val palette = LocalSkin.current.palette ?: return
    val titles = resumeTitles()
    val viewAll = stringResource(Res.string.home_view_all)
    val pager = rememberHeroPager(state)
    val worlds = remember(state) { if (state.onShelf == null) emptyList() else state.shelves.filterIsInstance<SkinTitles>().take(6) }
    Box(Modifier.fillMaxSize().skinPage(Brush.verticalGradient(listOf(palette.background, palette.background, palette.backgroundEnd)))) {
        SkinFeed(
            state,
            posture,
            list,
            gap = 18.dp,
            heroHeight = { width, height -> if (width >= 600.dp) minOf(height * 0.52f, 460.dp) else minOf(height * 0.62f, width * 1.36f) },
            hero = if (state.heroes.isEmpty()) null else { room ->
                val peek = if (room.wide) 64.dp else 34.dp
                Column(room.modifier.padding(top = skinTopInset() + 14.dp, bottom = if (room.pane) 20.dp else 0.dp)) {
                    HorizontalPager(
                        pager.here(),
                        Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = peek),
                        pageSpacing = 4.dp,
                        beyondViewportPageCount = 1,
                        key = { state.heroes[it].stableKey() },
                    ) { page ->
                        StoryCard(state.heroes[page], state, room.wide, Modifier.graphicsLayer {
                            val away = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                            scaleX = 1f - 0.08f * away
                            scaleY = 1f - 0.08f * away
                            alpha = 1f - 0.45f * away
                        })
                    }
                    SkinDots(pager, Modifier.align(Alignment.CenterHorizontally).padding(top = 14.dp), on = palette.accentAlt)
                }
            },
        ) { width ->
            val margin = skinMargin(width) + 4.dp
            skinResume(state, margin, if (width < 600.dp) 220.dp else 260.dp, titles) { SkinHeading(it, Modifier.padding(horizontal = margin), 21) }
            if (worlds.size > 1) item("worlds", "worlds") {
                val columns = if (width >= 600.dp) 3 else 2
                Column(Modifier.padding(horizontal = margin), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    worlds.chunked(columns).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { shelf -> WorldTile(shelf, WorldGlows[worlds.indexOf(shelf)], { state.onShelf?.invoke(shelf.section) }, Modifier.weight(1f)) }
                        }
                    }
                }
            }
            state.shelves.forEach { shelf ->
                item(shelf.key, "shelf") {
                    Column {
                        SkinHeading(shelf.title, Modifier.padding(horizontal = margin), 21, viewAll, state.openAll(shelf))
                        SkinShelfRow(shelf, state, rememberSkinPosters(if (width < 600.dp) 138.dp else 158.dp), margin)
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryCard(item: MetaPreview, state: SkinHomeState, wide: Boolean, modifier: Modifier) {
    val palette = LocalSkin.current.palette ?: return
    val shape = RoundedCornerShape(28.dp)
    val (art, backup) = item.heroArt()
    Box(
        modifier.fillMaxSize().clip(shape).border(2.dp, Brush.verticalGradient(listOf(palette.accent, palette.accentAlt.copy(alpha = 0.35f))), shape)
            .then(state.heroClick(item)),
    ) {
        SkinArt(art, item.name, Modifier.fillMaxSize().alive(LocalSkinLive.current), backup, BiasAlignment(0f, -0.5f), preview = item)
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().skinScrim(palette.background, 0f).padding(start = 20.dp, end = 20.dp, top = 80.dp, bottom = 18.dp),
            horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SkinTitleArt(item, MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp, lineHeight = 34.sp), center = !wide)
            item.factLine()?.let { Text(it, color = palette.ink, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SkinDetailsButton(item, state, fill = palette.ink, ink = palette.background)
                SkinSaveButton(item, fill = Color.White.copy(alpha = 0.22f))
            }
        }
    }
}

/** The way into one catalog: a glow of its own, with the first poster leaning in. */
@Composable
private fun WorldTile(shelf: SkinTitles, glow: Pair<Color, Color>, open: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.height(92.dp).sinks().clip(shape).background(Brush.linearGradient(listOf(glow.first, glow.second)))
            .border(1.dp, Color.White.copy(alpha = 0.28f), shape).clickable(role = Role.Button, onClick = open),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            shelfTitle(shelf.title, Color.White),
            Modifier.weight(1f).padding(start = 14.dp, end = 4.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, lineHeight = 19.sp),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
        )
        shelf.items.firstOrNull()?.let { first ->
            SkinArt(
                first.poster,
                first.name,
                Modifier.padding(end = 8.dp).width(58.dp).height(84.dp).offset(y = 12.dp).graphicsLayer { rotationZ = 8f }.clip(RoundedCornerShape(8.dp)),
                describe = false,
            )
        }
    }
}
