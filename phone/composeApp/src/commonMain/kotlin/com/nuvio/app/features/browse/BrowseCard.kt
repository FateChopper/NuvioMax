package com.nuvio.app.features.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.features.library.LocalLibraryMembershipLookup
import com.nuvio.app.core.ui.FoldMissingArtwork
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioPosterWatchedOverlay
import com.nuvio.app.core.ui.foldShelfImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.rememberPosterLiftSource
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.FoldTimeline
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinCard
import com.nuvio.app.features.themestore.SkinHomeKind

/** Width by height of a card's picture. */
internal val SkinCard.ratio: Float
    get() = when (this) {
        SkinCard.Poster, SkinCard.Tape, SkinCard.Free -> 2f / 3f
        SkinCard.Wide -> 16f / 9f
        SkinCard.Square, SkinCard.Round -> 1f
    }

/** Themes whose cards say more, or less, than a name below the picture. */
private val SkinHomeKind.namesInside: Boolean get() = this == SkinHomeKind.Mosaic
private val SkinHomeKind.namesNothing: Boolean get() = this == SkinHomeKind.Swipe

private val TapeCase = Color(0xFF04102F)
private val WavyCorner = 40.dp

/** A title in the theme's own shape, as the library, search and collections show it. [progress] is how much of it was watched. */
@Composable
internal fun BrowseCard(
    item: MetaPreview,
    card: SkinCard,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    isWatched: Boolean = false,
    isInLibrary: Boolean = LocalLibraryMembershipLookup.current.contains(item.id, item.type),
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val home = LocalSkin.current.skin.home
    val hidesNames = rememberPosterCardStyleUiState().hideLabelsEnabled || home.namesNothing
    Column(modifier, Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) {
        BrowsePicture(item, card, Modifier.fillMaxWidth(), progress, isWatched, isInLibrary, onClick, onLongClick) {
            if (home.namesInside && !hidesNames && item.isWithoutLettering(card)) NameInside(item.name, raised = progress != null)
        }
        if (!hidesNames && !home.namesInside) {
            Text(
                item.name,
                Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                color = MaterialTheme.nuvio.colors.textPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = if (card == SkinCard.Round) TextAlign.Center else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Only the picture of [BrowseCard], with what lies [over] it. */
@Composable
internal fun BrowsePicture(
    item: MetaPreview,
    card: SkinCard,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    isWatched: Boolean = false,
    isInLibrary: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    over: @Composable BoxScope.() -> Unit = {},
) {
    val corner = browseCorner(item, card)
    val shape: Shape = if (card == SkinCard.Round) CircleShape else RoundedCornerShape(corner)
    val url = item.pictureFor(card)
    val source = rememberPosterLiftSource(url, corner)
    Box(
        modifier
            .aspectRatio(card.ratio)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .nuvioCardDepth(shape = shape, surface = NuvioCardDepthSurface.Posters)
            .posterCardClickable(onClick = onClick, onLongClick = onLongClick, source = source)
            .then(if (card == SkinCard.Tape) Modifier.background(TapeCase).padding(start = 9.dp, top = 4.dp, end = 4.dp, bottom = 4.dp) else Modifier),
    ) {
        var failed by remember(url) { mutableStateOf(false) }
        if (url.isNullOrBlank() || failed) {
            FoldMissingArtwork(item.name)
        } else {
            AsyncImage(
                model = foldShelfImage(url, item.rawPosterUrl),
                contentDescription = item.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSuccess = { source.artLoaded = true },
                onError = { failed = true },
            )
        }
        over()
        if (progress != null) {
            // A round picture has no room at its lower edge.
            val inset = if (card == SkinCard.Round) Modifier.padding(horizontal = 28.dp, vertical = 14.dp) else Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
            FoldTimeline(progress, Modifier.align(Alignment.BottomCenter).then(inset).fillMaxWidth(), 4.dp, Color.Black.copy(alpha = 0.6f), MaterialTheme.colorScheme.primary)
        }
        NuvioPosterWatchedOverlay(isWatched = isWatched, isInLibrary = isInLibrary)
    }
}

@Composable
private fun BoxScope.NameInside(name: String, raised: Boolean) {
    Box(
        Modifier.align(Alignment.BottomStart).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
            .padding(start = 12.dp, end = 10.dp, top = 28.dp, bottom = if (raised) 17.dp else 9.dp),
    ) {
        Text(name, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The theme's corner. Material You changes it from card to card. */
@Composable
private fun browseCorner(item: MetaPreview, card: SkinCard): Dp {
    val corner = rememberPosterCardStyleUiState().cornerRadiusDp.dp
    val wavy = LocalSkin.current.skin.home == SkinHomeKind.Tonal && card == SkinCard.Poster && item.id.hashCode() and 1 == 1
    return if (wavy) WavyCorner else corner
}

/** A poster has the shape of its card; the other cards take a picture without lettering where there is one. */
internal fun MetaPreview.pictureFor(card: SkinCard): String? = when (card) {
    SkinCard.Poster, SkinCard.Tape, SkinCard.Free -> listOf(poster, banner)
    SkinCard.Wide, SkinCard.Square, SkinCard.Round -> listOf(banner, landscapePoster, poster)
}.firstOrNull { !it.isNullOrBlank() }

/** Whether the title is not printed on the picture already, as it is on posters. */
internal fun MetaPreview.isWithoutLettering(card: SkinCard): Boolean =
    !banner.isNullOrBlank() && banner != poster && pictureFor(card) == banner
