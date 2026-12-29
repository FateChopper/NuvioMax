package com.nuvio.app.features.browse

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.IconButton
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.chosenFill
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.collection.builtin.FolderCover
import com.nuvio.app.features.collection.builtin.FoundFolder
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.search.titleKey
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinCard
import com.nuvio.app.features.themestore.skinDetail
import com.nuvio.app.features.themestore.skinProgress
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.foldable.HingeSplit
import com.nuvio.app.foldable.hasVerticalHinge
import com.nuvio.app.foldable.glass.foldPanel
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.sinks
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_continue
import nuvio.composeapp.generated.resources.browse_more
import nuvio.composeapp.generated.resources.hero_mark_unwatched
import nuvio.composeapp.generated.resources.hero_mark_watched
import nuvio.composeapp.generated.resources.home_view_details
import nuvio.composeapp.generated.resources.meta_section_more_like_this_title
import org.jetbrains.compose.resources.stringResource

/** What stands below a name: how much is left of a title that was [begun], else its year and kind. */
@Composable
internal fun browseDetail(item: MetaPreview, begun: ContinueWatchingItem?): String =
    begun?.skinDetail()?.takeIf { it.isNotBlank() }
        ?: listOfNotNull(item.releaseInfo?.trim()?.takeIf { it.isNotEmpty() }, item.genres.firstOrNull()).joinToString(", ")

/** One title of a list. With a preview beside it, [isShown] marks the title that the preview is about. */
@Composable
internal fun BrowseRow(
    item: MetaPreview,
    card: SkinCard,
    begun: ContinueWatchingItem?,
    isWatched: Boolean,
    onClick: () -> Unit,
    onMenu: (() -> Unit)?,
    modifier: Modifier = Modifier,
    isShown: Boolean = false,
    hasMenuButton: Boolean = true,
) {
    BrowseRowFrame(
        name = item.name,
        detail = browseDetail(item, begun),
        onClick = onClick,
        modifier = modifier,
        onMenu = onMenu,
        isShown = isShown,
        hasMenuButton = hasMenuButton,
    ) { BrowsePicture(item, card, it.width(card.rowWidth), begun?.skinProgress(), isWatched) }
}

/** A folder of a collection among the titles of a list. */
@Composable
internal fun BrowseFolderRow(found: FoundFolder, card: SkinCard, onClick: () -> Unit, modifier: Modifier = Modifier) {
    BrowseRowFrame(found.folder.title, found.collection.title, onClick, modifier) {
        val corner = RoundedCornerShape(rememberPosterCardStyleUiState().cornerRadiusDp.dp)
        FolderCover(found.folder, it.width(card.rowWidth).aspectRatio(card.ratio).clip(if (card == SkinCard.Round) CircleShape else corner), showTitle = false)
    }
}

@Composable
private fun BrowseRowFrame(
    name: String,
    detail: String,
    onClick: () -> Unit,
    modifier: Modifier,
    onMenu: (() -> Unit)? = null,
    isShown: Boolean = false,
    hasMenuButton: Boolean = false,
    picture: @Composable (Modifier) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier
            .fillMaxWidth()
            .sinks()
            .clip(RoundedCornerShape(LocalSkin.current.skin.posterCorner + 4.dp))
            .chosenFill(isShown, colors.textPrimary.copy(alpha = 0.12f))
            .combinedClickable(role = Role.Button, onLongClick = onMenu, onClick = onClick)
            .semantics { if (isShown) selected = true }
            .heightIn(min = 80.dp)
            .padding(start = 8.dp),
        Arrangement.spacedBy(13.dp),
        Alignment.CenterVertically,
    ) {
        picture(Modifier.padding(vertical = 8.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp), Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hasMenuButton && onMenu != null) {
            IconButton(onClick = onMenu) { Icon(Icons.Rounded.MoreHoriz, stringResource(Res.string.browse_more), tint = colors.textSecondary) }
        }
    }
}

/** Rows are 80 high, so their pictures are 64 high. */
private val SkinCard.rowWidth get() = (64 * ratio.coerceAtMost(1.6f)).dp

/** What the preview's buttons do. A null one isn't there. */
internal class BrowsePreviewActions(
    val onOpen: (MetaPreview) -> Unit,
    val onContinue: ((ContinueWatchingItem) -> Unit)?,
    val onWatched: (MetaPreview) -> Unit,
    val onMenu: ((MetaPreview) -> Unit)?,
)

/** Beside a list it scrolls by itself, above the hinge the words stand beside the picture, on the other side of an upright crease, and among other rows it is as tall as it needs. */
internal enum class PreviewPlace { Beside, AboveHinge, AmongRows }

/**
 * The title that was tapped last, beside the list on an open page. [related] are other titles of the list that are like it.
 */
@Composable
internal fun BrowsePreview(
    item: MetaPreview,
    begun: ContinueWatchingItem?,
    isWatched: Boolean,
    related: List<MetaPreview>,
    card: SkinCard,
    actions: BrowsePreviewActions,
    modifier: Modifier = Modifier,
    place: PreviewPlace = PreviewPlace.Beside,
) {
    AnimatedContent(item, modifier, transitionSpec = { FoldMotion.dissolve() }, contentKey = { it.titleKey() }, label = "preview") { shown ->
        val picture: @Composable (Modifier) -> Unit = {
            BrowsePicture(shown, SkinCard.Wide, it, onClick = { actions.onOpen(shown) }, onLongClick = actions.onMenu?.let { menu -> { menu(shown) } })
        }
        if (place == PreviewPlace.AboveHinge) {
            val words: @Composable (Modifier) -> Unit = { Column(it, Arrangement.spacedBy(6.dp)) { PreviewWords(shown, begun, isWatched, actions) } }
            if (hasVerticalHinge()) {
                HingeSplit(
                    start = { picture(Modifier.fillMaxWidth().padding(end = 10.dp)) },
                    end = { words(Modifier.fillMaxWidth().padding(start = 10.dp)) },
                    fallbackStartWidth = 320.dp,
                    shaded = false,
                )
            } else {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                    picture(Modifier.weight(0.42f))
                    words(Modifier.weight(0.58f))
                }
            }
        } else {
            // Inside, so that each title begins at its top.
            val scroll = if (place == PreviewPlace.Beside) Modifier.verticalScroll(rememberScrollState()).padding(bottom = nuvioSafeBottomPadding(18.dp)) else Modifier
            Column(Modifier.fillMaxWidth().then(scroll), Arrangement.spacedBy(8.dp)) {
                picture(Modifier.fillMaxWidth().padding(bottom = 8.dp))
                PreviewWords(shown, begun, isWatched, actions)
                if (related.isNotEmpty()) RelatedTitles(related, card, actions)
            }
        }
    }
}

@Composable
private fun PreviewWords(shown: MetaPreview, begun: ContinueWatchingItem?, isWatched: Boolean, actions: BrowsePreviewActions) {
    val colors = MaterialTheme.nuvio.colors
    Text(shown.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(browseDetail(shown, begun), style = MaterialTheme.typography.titleSmall, color = colors.textSecondary)
    shown.description?.takeIf { it.isNotBlank() }?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        val resume = actions.onContinue.takeIf { begun != null }
        NuvioPrimaryButton(
            stringResource(if (resume != null) Res.string.action_continue else Res.string.home_view_details),
            Modifier.weight(1f),
            onClick = { if (resume != null && begun != null) resume(begun) else actions.onOpen(shown) },
        )
        IconButton(modifier = Modifier.foldPanel(), onClick = { actions.onWatched(shown) }) {
            Icon(
                Icons.Rounded.Check,
                stringResource(if (isWatched) Res.string.hero_mark_unwatched else Res.string.hero_mark_watched),
                tint = if (isWatched) colors.accent else colors.textPrimary,
            )
        }
        actions.onMenu?.let { menu ->
            IconButton(modifier = Modifier.foldPanel(), onClick = { menu(shown) }) {
                Icon(Icons.Rounded.MoreHoriz, stringResource(Res.string.browse_more), tint = colors.textPrimary)
            }
        }
    }
}

@Composable
private fun RelatedTitles(titles: List<MetaPreview>, card: SkinCard, actions: BrowsePreviewActions) {
    Text(
        stringResource(Res.string.meta_section_more_like_this_title), Modifier.padding(top = 16.dp),
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.nuvio.colors.textPrimary,
    )
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        val shape = if (card == SkinCard.Wide) SkinCard.Poster else card
        titles.forEach { title ->
            BrowsePicture(title, shape, Modifier.weight(1f), onClick = { actions.onOpen(title) }, onLongClick = actions.onMenu?.let { menu -> { menu(title) } })
        }
        repeat(RelatedCount - titles.size) { Spacer(Modifier.weight(1f)) }
    }
}

private const val RelatedCount = 3

/** The titles of [all] that share the most genres with [item], from this list alone, so nothing has to be asked for. */
internal fun relatedTitles(item: MetaPreview, all: List<MetaPreview>): List<MetaPreview> {
    val genres = item.genres.mapTo(HashSet()) { it.trim().lowercase() }
    if (genres.isEmpty()) return emptyList()
    return all.asSequence()
        .distinctBy { it.titleKey() }
        .filter { it.titleKey() != item.titleKey() }
        .map { it to it.genres.count { genre -> genre.trim().lowercase() in genres } }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .take(RelatedCount).map { it.first }.toList()
}
