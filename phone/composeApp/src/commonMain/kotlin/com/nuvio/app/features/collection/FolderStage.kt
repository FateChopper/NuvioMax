package com.nuvio.app.features.collection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.featherArtwork
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.pageTop
import com.nuvio.app.features.collection.builtin.BuiltInFolderCover
import com.nuvio.app.features.collection.builtin.FolderName
import com.nuvio.app.features.collection.builtin.builtInPicture
import com.nuvio.app.foldable.endBeforeVerticalHinge
import com.nuvio.app.foldable.glass.foldHeaderBackground
import com.nuvio.app.foldable.glass.foldPageTitleStyle
import kotlin.math.roundToInt

private val BarHeight = 56.dp
private const val LineLetters = 74

/** How far the stage of a folder is open: its art gives way to the titles below while the page scrolls. */
@Stable
internal class FolderStageState(private val fullPx: Float, private val barPx: Float) : NestedScrollConnection {
    var heightPx by mutableFloatStateOf(fullPx)
        private set

    /** 1 with all of the art, 0 with only the bar. */
    val open: Float get() = if (fullPx > barPx) (heightPx - barPx) / (fullPx - barPx) else 0f

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (available.y < 0f) Offset(0f, stretch(available.y)) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (available.y > 0f) Offset(0f, stretch(available.y)) else Offset.Zero

    private fun stretch(by: Float): Float {
        val before = heightPx
        heightPx = (before + by).coerceIn(barPx, fullPx)
        return heightPx - before
    }
}

/** [hasBar] is false where the system draws the bar with the back button itself. */
@Composable
internal fun rememberFolderStageState(folderId: String?, hasBar: Boolean): FolderStageState {
    val window = LocalWindowInfo.current.containerDpSize
    val top = WindowInsets.pageTop.asPaddingValues().calculateTopPadding()
    val bar = if (hasBar) top + BarHeight else 0.dp
    val full = maxOf(folderStageHeight(window.width, window.height), bar + 96.dp)
    val density = LocalDensity.current
    return remember(folderId, full, bar, density) { with(density) { FolderStageState(full.toPx(), bar.toPx()) } }
}

/** Nearly half of an upright phone, less where the window is wide, so that a row of titles always shows below it. */
internal fun folderStageHeight(width: Dp, height: Dp): Dp = when {
    height < 480.dp -> height * 0.46f
    width >= 600.dp -> (height * 0.42f).coerceIn(260.dp, 420.dp)
    else -> (height * 0.44f).coerceIn(240.dp, 400.dp)
}

/** The first of these [names], as many as fit on a line. One that is too long gives way to the next. */
internal fun titleLine(names: List<String>): String {
    val line = mutableListOf<String>()
    var letters = 0
    for (name in names.asSequence().map(String::trim).filter(String::isNotEmpty).distinct().take(12)) {
        if (letters + name.length > LineLetters) continue
        line += name
        letters += name.length + 2
    }
    return line.joinToString()
}

/**
 * The top of a folder's page: its picture from edge to edge with the name on it and a [line] with what is inside.
 * [liveCover] takes the place of the picture. Scrolled away, only the bar with the name is left. Everything that moves is read while laying out or drawing, never while composing.
 */
@Composable
internal fun FolderStage(
    folder: CollectionFolder,
    line: String,
    state: FolderStageState,
    onBack: (() -> Unit)?,
    liveCover: String? = null,
    actions: @Composable () -> Unit = {},
) {
    val picture = folder.builtInPicture()
    val edge = MaterialTheme.nuvio.spacing.screenHorizontal
    // On light paper the picture stays whole and dark behind white words. On a dark page it fades into the page.
    val onPaper = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val ink = if (onPaper) Color.White else MaterialTheme.nuvio.colors.textPrimary
    Box(Modifier.fillMaxWidth().heightInPx { state.heightPx }.clipToBounds()) {
        val art = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = (state.open * 1.6f - 0.1f).coerceIn(0f, 1f) }
            .then(if (onPaper) Modifier.darkFoot() else Modifier.featherArtwork())
        if (picture != null) {
            BuiltInFolderCover(
                picture = picture,
                liveCover = liveCover,
                title = null, // it stands in the theme's own letters below
                modifier = art,
            )
        } else {
            AsyncImage(folder.coverImageUrl, null, art, contentScale = ContentScale.Crop)
        }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = (state.open * 2f - 1f).coerceIn(0f, 1f)
                    translationY = (1f - state.open) * -24.dp.toPx()
                }
                .endBeforeVerticalHinge()
                .padding(start = edge, end = edge, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val style = foldPageTitleStyle()
            FolderName(picture, Modifier.widthIn(max = 220.dp).height(56.dp)) {
                Text(
                    folder.title,
                    Modifier.semantics { heading() },
                    color = ink,
                    style = style,
                    maxLines = if (' ' in folder.title) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = style.fontSize, stepSize = 2.sp),
                )
            }
            if (line.isNotEmpty()) {
                Text(
                    line,
                    color = ink.copy(alpha = 0.82f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (onBack != null) FolderBar(folder.title, state, onBack, actions)
    }
}

@Composable
private fun FolderBar(title: String, state: FolderStageState, onBack: () -> Unit, actions: @Composable () -> Unit) {
    val top = WindowInsets.pageTop.asPaddingValues().calculateTopPadding()
    val name = Modifier.graphicsLayer { alpha = (1f - state.open * 4f).coerceIn(0f, 1f) }
    Box(Modifier.fillMaxWidth().height(top + BarHeight)) {
        Box(name.fillMaxSize().foldHeaderBackground(MaterialTheme.colorScheme.background))
        Row(
            Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = top),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NuvioBackButton(onClick = onBack)
            Text(
                title,
                name.weight(1f),
                color = MaterialTheme.nuvio.colors.textPrimary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
    }
}

/** Dark enough below for white words on any picture. */
private fun Modifier.darkFoot(): Modifier = drawWithCache {
    val shade = Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f))
    onDrawWithContent {
        drawContent()
        drawRect(shade)
    }
}

/** As tall as [height] says, read while laying out: a page that scrolls the height away isn't composed again for it. */
private fun Modifier.heightInPx(height: () -> Float): Modifier = layout { measurable, constraints ->
    val tall = height().roundToInt()
    val placeable = measurable.measure(constraints.copy(minHeight = tall, maxHeight = tall))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}
