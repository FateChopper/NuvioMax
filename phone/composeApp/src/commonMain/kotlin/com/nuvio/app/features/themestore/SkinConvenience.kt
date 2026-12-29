package com.nuvio.app.features.themestore

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.shouldBlurContinueWatchingArtwork
import com.nuvio.app.features.library.LocalLibraryMembershipLookup
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.foldable.motion.FoldMotion
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_resume
import nuvio.composeapp.generated.resources.hero_add_to_library
import nuvio.composeapp.generated.resources.hero_remove_from_library
import nuvio.composeapp.generated.resources.home_continue_watching_hours_minutes_left
import nuvio.composeapp.generated.resources.home_continue_watching_minutes_left
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** Saves a title to the library, or takes it out again. Null where nothing can be saved. */
internal val LocalSaveTitle = staticCompositionLocalOf<((MetaPreview) -> Unit)?> { null }

/** Whole minutes still to watch, or null if they are not known. */
internal fun ContinueWatchingItem.minutesLeft(): Long? {
    if (isNextUp || durationMs <= 0L) return null
    val at = resumePositionMs.takeIf { it > 0L } ?: (durationMs * (skinProgress() ?: return null)).toLong()
    return ((durationMs - at) + 59_999L).div(60_000L).takeIf { it > 0L }
}

/** The same for a title that was begun. */
internal fun WatchProgressEntry.minutesLeft(): Long? {
    if (isCompleted || durationMs <= 0L || lastPositionMs <= 0L) return null
    return ((durationMs - lastPositionMs) + 59_999L).div(60_000L).takeIf { it > 0L }
}

/** "1h 38m left". */
@Composable
internal fun minutesLeftText(minutes: Long): String =
    if (minutes >= 60L) stringResource(Res.string.home_continue_watching_hours_minutes_left, minutes / 60L, minutes % 60L)
    else stringResource(Res.string.home_continue_watching_minutes_left, minutes)

/** "S1 E4 · 38m left", as far as it is known. */
@Composable
internal fun ContinueWatchingItem.skinDetail(): String {
    val left = minutesLeft()?.let { minutesLeftText(it) }
    val episode = if (seasonNumber != null && episodeNumber != null) "S$seasonNumber E$episodeNumber" else subtitle.takeIf { left == null }
    return listOfNotNull(episode?.takeIf { it.isNotBlank() }, left).joinToString("  ·  ")
}

/** What was watched last, one tap away at the thumb while a big picture keeps the row of started titles out of sight. */
@Composable
internal fun SkinContinueBar(state: SkinHomeState, visible: Boolean, modifier: Modifier = Modifier) {
    val item = state.resume.firstOrNull() ?: return
    val open = state.onResume ?: return
    AnimatedVisibility(
        visible,
        modifier,
        enter = slideInVertically(FoldMotion.travel()) { it / 2 } + fadeIn(FoldMotion.fade()),
        exit = slideOutVertically(FoldMotion.travel()) { it / 2 } + fadeOut(FoldMotion.fade()),
    ) {
        val colors = MaterialTheme.colorScheme
        val skin = LocalSkin.current.skin
        val shape = RoundedCornerShape(skin.cardCorner.coerceIn(10.dp, 22.dp))
        val art = item.skinArt(wide = true)
        Box(
            Modifier.fillMaxWidth().sinks().shadow(10.dp, shape).clip(shape).background(colors.surfaceVariant).border(1.dp, colors.outline, shape)
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = stringResource(Res.string.action_resume),
                    onLongClick = state.onResumeMenu?.let { { it(item) } },
                ) { open(item) },
        ) {
            Row(Modifier.height(64.dp).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val blurred = item.shouldBlurContinueWatchingArtwork(state.blurUnwatched, true, art)
                SkinArt(
                    art,
                    item.title,
                    Modifier.size(84.dp, 48.dp).clip(RoundedCornerShape(skin.posterCorner.coerceIn(4.dp, 12.dp))).then(if (blurred) Modifier.blur(18.dp) else Modifier),
                    describe = false,
                )
                Column(Modifier.weight(1f)) {
                    Text(item.title, color = colors.onSurface, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.skinDetail(), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(44.dp).background(colors.primary, RoundedCornerShape(skin.buttonCorner)), Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(28.dp), colors.onPrimary)
                }
            }
            item.skinProgress()?.let { SkinProgress(it, Modifier.align(Alignment.BottomStart).fillMaxWidth()) }
        }
    }
}

/** A plus that saves [item] at once, and a tick once it is saved. */
@Composable
internal fun SkinSaveButton(
    item: MetaPreview,
    modifier: Modifier = Modifier,
    fill: Color = Color(0xCC4A4A4A),
    ink: Color = Color.White,
    shape: Shape = RoundedCornerShape(LocalSkin.current.skin.buttonCorner),
) {
    val save = LocalSaveTitle.current
    if (save == null && !LocalSkinPreview.current) return
    val saved = LocalLibraryMembershipLookup.current.contains(item.id, item.type)
    Box(modifier.size(48.dp).sinks().clip(shape).background(fill).clickable(role = Role.Button) { save?.invoke(item) }, Alignment.Center) {
        Icon(
            if (saved) Icons.Rounded.Check else Icons.Rounded.Add,
            stringResource(if (saved) Res.string.hero_remove_from_library else Res.string.hero_add_to_library),
            tint = ink,
        )
    }
}
