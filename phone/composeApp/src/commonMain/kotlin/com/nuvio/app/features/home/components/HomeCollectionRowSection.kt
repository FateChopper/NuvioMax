package com.nuvio.app.features.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.PosterLandscapeAspectRatio
import com.nuvio.app.core.ui.PosterZoomAnchorHolder
import com.nuvio.app.core.ui.landscapePosterWidth
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.collection.builtin.BuiltInCollectionSource
import com.nuvio.app.features.collection.builtin.BuiltInFolderCover
import com.nuvio.app.features.collection.builtin.CollectionPeekSheet
import com.nuvio.app.features.collection.builtin.builtInPicture
import com.nuvio.app.features.collection.builtin.LiveCollectionId
import com.nuvio.app.features.collection.builtin.leansToTouch
import com.nuvio.app.features.collection.builtin.liveTopicOfFolder
import com.nuvio.app.features.collection.builtin.rememberCardTilt
import com.nuvio.app.features.collection.builtin.sheen
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.livetv.LiveTvCollections
import com.nuvio.app.features.livetv.LiveTvOnNow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collection_hold_hint
import nuvio.composeapp.generated.resources.live_tv_channel_count
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun HomeCollectionRowSection(
    collection: Collection,
    modifier: Modifier = Modifier,
    sectionPadding: Dp? = null,
    animateGifs: Boolean = true,
    onFolderClick: ((collectionId: String, folderId: String) -> Unit)? = null,
    onPosterClick: ((MetaPreview) -> Unit)? = null,
) {
    if (collection.folders.isEmpty()) return

    if (sectionPadding != null) {
        HomeCollectionRowSectionContent(
            collection = collection,
            modifier = modifier.fillMaxWidth(),
            sectionPadding = sectionPadding,
            animateGifs = animateGifs,
            onFolderClick = onFolderClick,
            onPosterClick = onPosterClick,
        )
    } else {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            HomeCollectionRowSectionContent(
                collection = collection,
                modifier = Modifier.fillMaxWidth(),
                sectionPadding = homeSectionHorizontalPaddingForWidth(maxWidth.value),
                animateGifs = animateGifs,
                onFolderClick = onFolderClick,
                onPosterClick = onPosterClick,
            )
        }
    }
}

@Composable
private fun HomeCollectionRowSectionContent(
    collection: Collection,
    modifier: Modifier,
    sectionPadding: Dp,
    animateGifs: Boolean,
    onFolderClick: ((collectionId: String, folderId: String) -> Unit)?,
    onPosterClick: ((MetaPreview) -> Unit)?,
) {
    // Two shelves are one row of Home here: what is on now, and the topics.
    if (collection.id == LiveCollectionId) LiveTvOnNow(sectionPadding, showTitle = collection.title.isNotEmpty(), modifier.padding(bottom = 12.dp))
    var peekedFolderId by rememberSaveable(collection.id) { mutableStateOf<String?>(null) }
    // Keyed by the order, so that a row starts at its first tile again when what is trending moved to the front.
    key(collection.folders.map { it.id }) {
        NuvioShelfSection(
            title = collection.title,
            entries = collection.folders,
            modifier = modifier,
            headerHorizontalPadding = sectionPadding,
            rowContentPadding = PaddingValues(horizontal = sectionPadding),
            key = { folder -> "collection_${collection.id}_folder_${folder.id}" },
        ) { folder ->
            CollectionFolderCard(
                folder = folder,
                animateGifs = animateGifs,
                onClick = onFolderClick?.let { { it(collection.id, folder.id) } },
                onLongClick = onFolderClick?.let { { peekedFolderId = folder.id } },
            )
        }
    }
    val peeked = collection.folders.firstOrNull { it.id == peekedFolderId }
    if (peeked != null && onFolderClick != null) {
        CollectionPeekSheet(
            collection = collection,
            folder = peeked,
            onDismiss = { peekedFolderId = null },
            onOpenFolder = { onFolderClick(collection.id, peeked.id) },
            onOpenTitle = onPosterClick,
        )
    }
}

@Composable
private fun CollectionFolderCard(
    folder: CollectionFolder,
    modifier: Modifier = Modifier,
    animateGifs: Boolean = true,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val picture = folder.builtInPicture()
    LaunchedEffect(folder.id, folder.sources) { if (picture != null) BuiltInCollectionSource.want(folder) }
    val tilt = rememberCardTilt()
    val liveTiles by BuiltInCollectionSource.tiles.collectAsState()
    val posterCardStyle = rememberPosterCardStyleUiState()
    val isLandscapeMode = posterCardStyle.catalogLandscapeModeEnabled
    val shape = if (isLandscapeMode) PosterShape.Landscape else folder.posterShape
    val cardWidth: Dp
    val aspectRatio: Float

    when (shape) {
        PosterShape.Poster -> {
            cardWidth = posterCardStyle.widthDp.dp
            aspectRatio = 0.675f
        }
        PosterShape.Landscape -> {
            cardWidth = landscapePosterWidth(posterCardStyle.widthDp)
            aspectRatio = PosterLandscapeAspectRatio
        }
        PosterShape.Square -> {
            cardWidth = posterCardStyle.widthDp.dp
            aspectRatio = 1f
        }
    }

    Column(
        modifier = modifier.width(cardWidth),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val shapeCorner = RoundedCornerShape(posterCardStyle.cornerRadiusDp.dp)
        val imageUrl = collectionFolderCardImageUrl(folder)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .then(if (onClick != null) Modifier.leansToTouch(tilt) else Modifier)
                .nuvioCardDepth(
                    shape = shapeCorner,
                    surface = NuvioCardDepthSurface.Posters,
                ),
            shape = shapeCorner,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
            elevation = CardDefaults.cardElevation(
                defaultElevation = 2.dp,
            ),
        ) {
            Box(
                modifier = Modifier.fillMaxSize().sheen(tilt),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    picture != null -> BuiltInFolderCover(
                        picture = picture,
                        title = folder.title.takeUnless { folder.hideTitle },
                        modifier = Modifier.fillMaxSize(),
                        tilt = tilt::value,
                        liveCover = liveTiles.covers[folder.id],
                        posters = liveTiles.posters[folder.id].orEmpty(),
                        corner = posterCardStyle.cornerRadiusDp.dp,
                        isHot = folder.id in liveTiles.hot,
                        tag = channelCount(folder.id),
                    )
                    !imageUrl.isNullOrBlank() -> {
                        CollectionCardRemoteImage(
                            imageUrl = imageUrl,
                            contentDescription = folder.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            animateIfPossible = animateGifs &&
                                isAnimatedCollectionFolderImage(folder, imageUrl) &&
                                LocalScreenActive.current,
                        )
                    }
                    !folder.coverEmoji.isNullOrBlank() -> {
                        Text(
                            text = folder.coverEmoji,
                            fontSize = 36.sp,
                        )
                    }
                    else -> {
                        Text(
                            text = folder.title.take(2).uppercase(),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                if (onClick != null) {
                    val holdLabel = stringResource(Res.string.collection_hold_hint)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics {
                                contentDescription = folder.title
                                if (onLongClick != null) onLongClick(holdLabel) { onLongClick(); true }
                            }
                            .posterCardClickable(
                                onClick = onClick,
                                onLongClick = onLongClick?.let { longClick ->
                                    {
                                        PosterZoomAnchorHolder.consume() // for the poster menu, which this tile doesn't open
                                        longClick()
                                    }
                                },
                            ),
                    )
                }
            }
        }

        if (!folder.hideTitle && picture == null) {
            Text(
                text = folder.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** How many channels a topic of live TV has. */
@Composable
private fun channelCount(folderId: String): String? {
    val topic = liveTopicOfFolder(folderId) ?: return null
    val onHome by LiveTvCollections.onHome.collectAsState()
    return onHome.counts[topic]?.let { pluralStringResource(Res.plurals.live_tv_channel_count, it, it) }
}

private fun collectionFolderCardImageUrl(folder: CollectionFolder): String? {
    return if (folder.mobileFocusGifEnabled) {
        firstNonBlank(folder.focusGifUrl, folder.coverImageUrl)
    } else {
        firstNonBlank(folder.coverImageUrl)
    }
}

private fun firstNonBlank(vararg candidates: String?): String? {
    return candidates.firstOrNull { !it.isNullOrBlank() }?.trim()
}

private fun isAnimatedCollectionFolderImage(
    folder: CollectionFolder,
    imageUrl: String,
): Boolean {
    val gifUrl = firstNonBlank(folder.focusGifUrl) ?: return false
    return folder.mobileFocusGifEnabled && imageUrl == gifUrl
}
