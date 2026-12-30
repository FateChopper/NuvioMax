package com.nuvio.app.features.details.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.Feel
import com.nuvio.app.core.ui.LocalAppTheme
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.LocalHaptics
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.icons.AppIcons
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.pageTopPadding
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.themestore.CinemaMark
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.Skin
import com.nuvio.app.features.themestore.SkinTitle
import com.nuvio.app.features.themestore.cinemaShade
import com.nuvio.app.features.themestore.cinematic
import com.nuvio.app.features.themestore.playButton
import com.nuvio.app.features.themestore.tileCorner
import com.nuvio.app.foldable.details.FoldDetailArtSlot
import com.nuvio.app.foldable.details.FoldHeroTrailer
import com.nuvio.app.foldable.details.FoldTrailerSound
import com.nuvio.app.foldable.hinge.settles
import com.nuvio.app.foldable.home.FoldHeroTitle
import com.nuvio.app.foldable.motion.posterLanding
import com.nuvio.app.foldable.motion.pressScale
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.bar_more
import nuvio.composeapp.generated.resources.details_director
import nuvio.composeapp.generated.resources.details_original_language
import nuvio.composeapp.generated.resources.details_writer
import nuvio.composeapp.generated.resources.settings_meta_cast
import kotlin.math.sqrt
import org.jetbrains.compose.resources.stringResource

/**
 * What stands at the top of a title page, in the layout the theme picks ([SkinTitle]): its picture, its name, what it offers
 * to do and what it is about. [picture] is for a pane of its own, with [words] in the other; [whole] is both on a narrow page.
 */
@Immutable
internal class ThemedDetailHead(
    private val kind: SkinTitle,
    private val meta: MetaDetails,
    /** Null where the user has turned the buttons off. */
    private val deeds: DetailDeeds?,
    private val showOverview: Boolean,
    private val showOverallRatings: Boolean,
    private val isMdbListActive: Boolean,
    private val ratingOrder: List<String>,
    private val art: FoldDetailArtSlot,
    private val trailer: FoldHeroTrailer,
) {
    @Composable
    fun Picture(modifier: Modifier, horizontalPadding: Dp, toWindowEnd: Boolean) = when (kind) {
        SkinTitle.Over, SkinTitle.Console -> OnPicture { behind -> TabletDetailHero(
            meta = meta,
            showOverview = showOverview,
            showOverallRatings = showOverallRatings,
            isMdbListActive = isMdbListActive,
            ratingOrder = ratingOrder,
            horizontalPadding = horizontalPadding,
            art = art,
            trailer = trailer,
            modifier = modifier.then(behind),
            toWindowEnd = toWindowEnd,
            actions = deeds?.takeIf { kind == SkinTitle.Over }?.let { { DetailActions(it, isTablet = true) } },
        ) }
        SkinTitle.Framed -> Box(modifier.fillMaxWidth()) {
            if (LocalSkin.current.skin.cinematic) {
                // A zoomed background must stop at the edge of its pane.
                Box(Modifier.matchParentSize().clipToBounds()) { Art() }
                Box(Modifier.matchParentSize().cinemaShade(wide = false))
                FoldTrailerSound(trailer, Modifier.align(Alignment.TopEnd))
            } else Box(Modifier.matchParentSize().padding(LocalVerticalBarPadding.current).navigationBarsPadding().pageTopPadding().padding(PaneMargin).clip(frame())) {
                Art()
                FoldTrailerSound(trailer, Modifier.align(Alignment.TopEnd))
            }
        }
        SkinTitle.Cover -> Box(modifier.fillMaxWidth()) {
            Box(
                Modifier.matchParentSize().padding(LocalVerticalBarPadding.current).navigationBarsPadding().pageTopPadding()
                    .padding(start = 32.dp, end = 32.dp, top = if (LocalFold.current != null) 12.dp else BackRoom, bottom = 24.dp),
                Alignment.Center,
            ) {
                Cover(Modifier.aspectRatio(CoverShape))
            }
        }
    }

    /** The first item of the list beside or under [Picture]. */
    @Composable
    fun Words(modifier: Modifier) {
        if (kind == SkinTitle.Over) return
        Column(modifier.fillMaxWidth()) {
            if (LocalSkin.current.skin.cinematic) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CinemaMark(36.dp)
                    Title(48)
                }
                Facts(Modifier.padding(top = 12.dp))
            } else if (kind != SkinTitle.Console) {
                Title(44)
                Facts(Modifier.padding(top = 10.dp))
            }
            Rest(Modifier.padding(top = if (kind == SkinTitle.Console) 0.dp else 20.dp))
        }
    }

    /** The whole head, as the first item of a narrow page. [onPictureHeight] is told where its upper part ends. */
    @Composable
    fun Whole(
        horizontalPadding: Dp,
        contentMaxWidth: Dp,
        scrollOffset: () -> Int,
        stretchPx: () -> Float,
        onPictureHeight: (Int) -> Unit,
        modifier: Modifier = Modifier,
    ) = Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val words = Modifier.widthIn(max = contentMaxWidth).fillMaxWidth().padding(horizontal = horizontalPadding)
        when (kind) {
            SkinTitle.Over, SkinTitle.Console -> {
                val centred = kind == SkinTitle.Over
                OnPicture { behind -> DetailHero(
                    meta = meta,
                    scrollOffset = scrollOffset,
                    stretchPx = stretchPx,
                    onHeightChanged = onPictureHeight,
                    art = art,
                    trailer = trailer,
                    centred = centred,
                    modifier = Modifier.posterLanding().then(behind),
                    // On the picture, like the title they belong to.
                    below = if (centred) null else { { Facts(Modifier.padding(top = 8.dp)) } },
                ) }
                Column(words, horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
                    if (centred) Facts(Modifier.padding(top = 4.dp), Alignment.CenterHorizontally)
                    Rest(Modifier.padding(top = 16.dp))
                }
            }
            SkinTitle.Framed -> if (LocalSkin.current.skin.cinematic) {
                // Reuse the trailer, focus-aware artwork and title logo as the page stretches and folds.
                DetailHero(
                    meta = meta,
                    scrollOffset = scrollOffset,
                    stretchPx = stretchPx,
                    onHeightChanged = onPictureHeight,
                    art = art,
                    trailer = trailer,
                    centred = false,
                    modifier = Modifier.posterLanding(),
                )
                Column(words) {
                    Facts(Modifier.padding(top = 6.dp))
                    Rest(Modifier.padding(top = 14.dp))
                }
            } else {
                Box(
                    Modifier.fillMaxWidth().onSizeChanged { onPictureHeight(it.height) }.pageTopPadding()
                        .padding(start = PaneMargin, end = PaneMargin, top = FrameTop),
                    Alignment.TopCenter,
                ) {
                    Box(Modifier.posterLanding().widthIn(max = contentMaxWidth).fillMaxWidth().aspectRatio(FrameShape).clip(frame())) {
                        Art()
                        FoldTrailerSound(trailer, Modifier.align(Alignment.TopEnd))
                    }
                }
                Column(words) {
                    Title(36, Modifier.padding(top = 20.dp))
                    Facts(Modifier.padding(top = 8.dp))
                    Rest(Modifier.padding(top = 16.dp))
                }
            }
            SkinTitle.Cover -> Column(words) {
                Row(
                    Modifier.onSizeChanged { onPictureHeight(it.height) }.pageTopPadding().padding(top = BackRoom),
                    Arrangement.spacedBy(18.dp),
                ) {
                    Cover(Modifier.posterLanding().weight(0.44f).widthIn(max = 200.dp).aspectRatio(CoverShape))
                    Column(Modifier.weight(0.56f).padding(top = 8.dp)) {
                        Title(30)
                        Facts(Modifier.padding(top = 12.dp))
                    }
                }
                Rest(Modifier.padding(top = 20.dp))
            }
        }
    }

    /** Words over the picture are light on dark in a light theme too: there the picture fades to dark, not to the page. */
    @Composable
    private fun OnPicture(hero: @Composable (behind: Modifier) -> Unit) {
        val choice = LocalSkin.current
        if (choice.palette?.light != true) return hero(Modifier)
        val dark = choice.dark()
        NuvioTheme(dark, LocalAppTheme.current) { hero(Modifier.background(dark.palette?.background ?: Color.Black)) }
    }

    @Composable
    private fun BoxScope.Art() = art(null, Modifier.matchParentSize(), Modifier.fillMaxSize())

    @Composable
    private fun Cover(modifier: Modifier) {
        val poster = meta.poster
        val shape = RoundedCornerShape(LocalSkin.current.skin.posterCorner)
        Box(modifier.clip(shape).background(faceColor())) {
            if (poster.isNullOrBlank()) Art()
            else AsyncImage(poster, contentDescription = meta.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }

    @Composable
    private fun Title(largest: Int, modifier: Modifier = Modifier) = FoldHeroTitle(
        title = meta.name,
        largest = largest,
        maxHeight = (largest * 2.2f).dp,
        modifier = modifier.settles("title"),
        smallest = largest * 7 / 10,
        color = MaterialTheme.colorScheme.onBackground,
    )

    @Composable
    private fun Facts(modifier: Modifier, align: Alignment.Horizontal = Alignment.Start) {
        if (!showOverview) return
        Box(modifier) {
            DetailFacts(
                meta = meta,
                showImdbRating = showOverallRatings && !isMdbListActive,
                genres = meta.genres.take(2).joinToString(", ").takeIf { it.isNotEmpty() },
                align = align,
            )
        }
    }

    /** What to do with it and what it is about, in the order of the layout. */
    @Composable
    private fun Rest(modifier: Modifier) = Column(modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
        when (kind) {
            SkinTitle.Over -> {
                deeds?.let { Box(Modifier.fillMaxWidth(), Alignment.Center) { DetailActions(it, isTablet = false) } }
                About(TextAlign.Center)
            }
            SkinTitle.Framed -> {
                val cinema = LocalSkin.current.skin.cinematic
                deeds?.let {
                    PlayBar(it, withTime = cinema)
                    if (cinema) WordButtons(it.others)
                    else if (it.left != null) Text(it.left, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                About()
                if (!cinema) deeds?.let { WordButtons(it.others) }
            }
            SkinTitle.Cover -> {
                deeds?.let {
                    PlayBar(it, withTime = true)
                    FaceButtons(it.others)
                }
                About()
            }
            SkinTitle.Console -> {
                deeds?.let { Tiles(it) }
                About()
            }
        }
    }

    @Composable
    private fun About(align: TextAlign = TextAlign.Start) {
        if (!showOverview) return
        AnimatedVisibility(isMdbListActive && meta.externalRatings.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            DetailRatingsRow(meta.externalRatings, ratingOrder = ratingOrder)
        }
        meta.description?.takeIf { it.isNotBlank() }?.let {
            ExpandableDescription(
                text = it,
                collapsedMaxLines = 3,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp, textAlign = align),
            )
        }
        val credits = listOfNotNull(
            meta.director.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.details_director) to it.joinToString(", ") },
            meta.writer.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.details_writer) to it.joinToString(", ") },
        )
        if (kind != SkinTitle.Cover) {
            Column(
                Modifier.fillMaxWidth(),
                Arrangement.spacedBy(8.dp),
                if (align == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
            ) { credits.forEach { (label, value) -> MetaLabelValueRow(label, value) } }
            return
        }
        val table = credits + listOfNotNull(
            meta.cast.takeIf { it.isNotEmpty() }?.let { cast -> stringResource(Res.string.settings_meta_cast) to cast.take(3).joinToString(", ") { it.name } },
            meta.language?.let { stringResource(Res.string.details_original_language) to it.uppercase() },
        )
        Column {
            table.forEach { (label, value) ->
                HorizontalDivider(color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.13f))
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(16.dp)) {
                    Text(label, Modifier.weight(0.34f), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    Text(value, Modifier.weight(0.66f), MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** The shape of the theme's buttons on its title pages. */
@Composable
private fun buttonShape(): Shape = LocalSkin.current.playButton()?.shape ?: CircleShape

@Composable
private fun tileShape(): Shape = RoundedCornerShape(LocalSkin.current.skin.tileCorner)

/** A picture in a frame is much larger than a card, and so are its corners. */
@Composable
private fun frame(): Shape = RoundedCornerShape(LocalSkin.current.skin.frameCorner)

private val Skin.frameCorner: Dp get() = if (cardCorner > 26.dp) cardCorner * 1.7f else cardCorner

/**
 * Where a [size]d round back button stands under the window's start and top edges in the layout [kind]: in a frame it is well
 * inside the picture, and further in where the corner is very round. [ownPane] is for a picture with a pane of its own.
 */
internal fun Skin.backButtonPlace(kind: SkinTitle, ownPane: Boolean, size: Dp): DpOffset {
    if (kind != SkinTitle.Framed || cinematic) return DpOffset(16.dp, BackTop)
    val corner = frameCorner
    val button = size / 2
    // Along the diagonal, the button's edge stays as far from the corner's curve as from the straight edges.
    val inset = maxOf(BackGap, corner - button - (corner - button - BackGap) / sqrt(2f))
    return DpOffset(PaneMargin + inset, (if (ownPane) PaneMargin else FrameTop) + inset)
}

/** The face of buttons that are not the main one. */
@Composable
private fun faceColor(): Color = LocalSkin.current.palette?.surface ?: MaterialTheme.colorScheme.surface

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.pressed(deed: DetailSecondaryAction): Modifier {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHaptics.current
    return pressScale(source)
        .combinedClickable(
            interactionSource = source,
            indication = LocalIndication.current,
            role = Role.Button,
            onLongClick = deed.onLongClick?.let { hold ->
                {
                    haptics.play(Feel.Hold)
                    hold()
                }
            },
        ) {
            haptics.play(if (deed.isActive) Feel.Off else Feel.On)
            deed.onClick()
        }
        .semantics { contentDescription = deed.label }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.plays(deeds: DetailDeeds, shape: Shape, face: Color): Modifier {
    val source = remember { MutableInteractionSource() }
    return pressScale(source, Feel.Main).clip(shape).background(if (deeds.playEnabled) face else faceColor()).combinedClickable(
        interactionSource = source,
        indication = LocalIndication.current,
        enabled = deeds.playEnabled,
        role = Role.Button,
        onLongClick = deeds.onPlayHold,
        onClick = deeds.onPlay,
    )
}

@Composable
private fun PlayBar(deeds: DetailDeeds, withTime: Boolean = false) = Row(
    Modifier.widthIn(max = ButtonsWidth).fillMaxWidth().plays(deeds, buttonShape(), LocalSkin.current.playButton()?.fill ?: Color.White).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 8.dp),
    Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    Alignment.CenterVertically,
) {
    val ink = if (deeds.playEnabled) LocalSkin.current.playButton()?.ink ?: Color.Black else MaterialTheme.colorScheme.onSurfaceVariant
    Icon(AppIcons.Play, null, Modifier.size(20.dp), ink)
    Text(
        text = listOfNotNull(deeds.playLabel, deeds.left.takeIf { withTime }).joinToString(", "),
        color = ink,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Pictures with their word below, all in one line. */
@Composable
private fun WordButtons(deeds: List<DetailSecondaryAction>) = Row(Modifier.widthIn(max = ButtonsWidth).fillMaxWidth()) {
    deeds.forEach { deed ->
        Column(
            Modifier.weight(1f).pressed(deed).heightIn(min = 60.dp).padding(vertical = 6.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterHorizontally,
        ) {
            Icon(deed.icon, null, Modifier.size(24.dp), deedInk(deed))
            Text(
                deed.word,
                color = deedInk(deed),
                fontSize = 13.sp,
                lineHeight = 16.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun deedInk(deed: DetailSecondaryAction): Color =
    if (deed.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground

/** Three buttons with their words; the last one brings the rest out below them. */
@Composable
private fun FaceButtons(deeds: List<DetailSecondaryAction>) = Column(Modifier.widthIn(max = ButtonsWidth).fillMaxWidth()) {
    var open by rememberSaveable { mutableStateOf(false) }
    val more = DetailSecondaryAction(stringResource(Res.string.bar_more), Icons.Default.MoreHoriz, isActive = open, onClick = { open = !open })
    val first = if (deeds.size > 3) deeds.take(2) + more else deeds
    FaceRow(first)
    AnimatedVisibility(open && deeds.size > 3) { FaceRow(deeds.drop(2), Modifier.padding(top = 8.dp)) }
}

@Composable
private fun FaceRow(deeds: List<DetailSecondaryAction>, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    deeds.forEach { deed ->
        Row(
            Modifier.weight(1f).clip(buttonShape()).background(faceColor()).pressed(deed).height(52.dp).padding(horizontal = 6.dp),
            Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            Icon(deed.icon, null, Modifier.size(20.dp), deedInk(deed))
            BasicText(
                deed.word,
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge.copy(deedInk(deed), 14.sp, FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // The three share the width, and a longer word gets smaller before it is cut.
                autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
            )
        }
    }
}

/** A console's tiles: a large one to play it, and the others two by two, or three in one row. */
@Composable
private fun Tiles(deeds: DetailDeeds) = Column(Modifier.widthIn(max = ButtonsWidth).fillMaxWidth(), Arrangement.spacedBy(TileGap)) {
    Row(
        Modifier.fillMaxWidth().plays(deeds, tileShape(), MaterialTheme.colorScheme.primary).heightIn(min = 68.dp).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (deeds.playEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
        Column(Modifier.weight(1f)) {
            Text(deeds.playLabel, color = ink, style = MaterialTheme.typography.titleLarge, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            deeds.left?.let { Text(it, color = ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
        }
        Icon(AppIcons.Play, null, Modifier.size(28.dp), ink)
    }
    val columns = if (deeds.others.size == 3) 3 else 2
    deeds.others.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(TileGap)) {
            row.forEach { deed ->
                Column(
                    Modifier.weight(1f).clip(tileShape()).background(faceColor()).pressed(deed).height(76.dp).padding(horizontal = if (columns == 3) 10.dp else 14.dp, vertical = 11.dp),
                    Arrangement.SpaceBetween,
                ) {
                    Icon(deed.icon, null, Modifier.size(22.dp), deedInk(deed))
                    BasicText(
                        deed.word,
                        style = MaterialTheme.typography.labelLarge.copy(deedInk(deed), 15.sp, FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // Three in a row leave less room, and a longer word gets smaller before it is cut.
                        autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
                    )
                }
            }
        }
    }
}

private val PaneMargin = 14.dp

/** Above a framed picture on a narrow page. */
private val FrameTop = 4.dp
private val BackTop = 6.dp
private val BackGap = 12.dp
private val TileGap = 8.dp

/** Under the back button. */
private val BackRoom = 70.dp
private val ButtonsWidth = 560.dp
private const val FrameShape = 1.33f
private const val CoverShape = 2f / 3f
