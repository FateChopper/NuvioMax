package com.nuvio.app.features.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.pageTop
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.Skin
import com.nuvio.app.foldable.motion.LocalLaunchCovers
import com.nuvio.app.foldable.motion.LocalProfileSwitch
import dev.chrisbanes.haze.HazeState

/** The corner of the page that a theme keeps for the person's orb. */
internal enum class OrbCorner { TopStart, TopEnd, BottomEnd }

/** What a theme makes of the orb. */
internal enum class OrbForm { Glass, Flat, Tile, Ticket }

/** Left where the consoles have the person, and where a rail starts with one; the glass theme's wide page has it at the bottom. */
internal fun Skin.orbCorner(wide: Boolean): OrbCorner = when (id) {
    "handheld", "mosaic", "plaza", "bubbles", "storybook", "tonal", "uploads", "swipe", "mixtape" -> OrbCorner.TopStart
    // On a narrow page the search button has that corner.
    "liquid-glass" -> if (wide) OrbCorner.BottomEnd else OrbCorner.TopEnd
    else -> OrbCorner.TopEnd
}

internal val Skin.orbForm: OrbForm
    get() = when (id) {
        "livetiles" -> OrbForm.Tile
        "rewind" -> OrbForm.Ticket
        "handheld", "mosaic", "tonal", "uploads", "mixtape", "swipe", "channels", "picks", "pinboard" -> OrbForm.Flat
        else -> OrbForm.Glass
    }

/**
 * How far from the side and the top of Home the orb stands where a theme begins with a card: whole inside the card, 12 from
 * both of its edges. Null where there is no card in that corner.
 */
internal fun Skin.orbInFirstCard(wide: Boolean): DpOffset? = when (id) {
    "mosaic" -> DpOffset(if (wide) 31.dp else 19.dp, 19.dp)
    "storybook" -> DpOffset(if (wide) 71.dp else 41.dp, 21.dp)
    "rewind" -> DpOffset(if (wide) 35.dp else 23.dp, 19.dp)
    // On the glass of the upper screen, or in the bar of the lower one when that is on this side.
    "dual" -> DpOffset(if (wide) 34.dp else 22.dp, 17.dp)
    else -> null
}

/** Which top corner of the page the orb takes, for what else is up there. Null where a page has no orb at its top. */
internal val LocalCornerOrb = staticCompositionLocalOf<OrbCorner?> { null }

/** Set for a theme's bar that has the orb at one of its ends: a top bar, or a rail that starts with it. */
internal val LocalOrbInBar = staticCompositionLocalOf<OrbCorner?> { null }

/** Keeps a page's first row clear of the orb in its corner. */
@Composable
internal fun Modifier.besideCornerOrb(room: Dp = CornerOrbRoom): Modifier = when (LocalCornerOrb.current) {
    OrbCorner.TopStart -> padding(start = room)
    OrbCorner.TopEnd -> padding(end = room)
    else -> this
}

/** The least height of a page's first row that has the orb beside it. */
@Composable
internal fun cornerOrbRow(): Dp = if (LocalCornerOrb.current == OrbCorner.TopStart || LocalCornerOrb.current == OrbCorner.TopEnd) CornerOrbTouch else 0.dp

/** The orb leaves with a page that is scrolled away and is back as soon as the page comes back a little. */
@Stable
internal class CornerOrbScroll : NestedScrollConnection {
    private var gone by mutableFloatStateOf(0f)

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // At the page's top, pulling down moves nothing and still brings it back.
        val moved = if (consumed.y != 0f) consumed.y else available.y.coerceAtLeast(0f)
        if (moved != 0f) gone = (gone - moved).coerceIn(0f, Leaves)
        return Offset.Zero
    }

    fun comeBack() {
        gone = 0f
    }

    /** From 0, in its corner, to 1, off the page. */
    fun away(): Float = gone / Leaves

    private companion object {
        const val Leaves = 260f
    }
}

/** The person who watches, as an orb in the page's corner. A tap opens the people right there. */
@Composable
internal fun BoxScope.CornerOrb(
    profile: NuvioProfile,
    corner: OrbCorner,
    scroll: CornerOrbScroll,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    inset: Dp = CornerOrbInset,
    side: Dp = 10.dp,
) {
    val switch = LocalProfileSwitch.current
    val covers = LocalLaunchCovers.current
    val form = LocalSkin.current.skin.orbForm
    val top = WindowInsets.pageTop.asPaddingValues().calculateTopPadding()
    ProfileSwitcherTab(
        selected = false,
        onClick = {},
        tapOpensPeople = true,
        onProfileSelected = onProfileSelected,
        onAddProfileRequested = onAddProfileRequested,
        hazeState = hazeState,
        popupBelowAnchor = corner != OrbCorner.BottomEnd,
        triggerContent = {
            OrbInForm(
                profile, form,
                Modifier.onPlaced { switch?.corner = it }.graphicsLayer {
                    // Until Home is open, the chosen person's orb is still on its way here.
                    alpha = if (covers()) 0f else 1f
                },
            )
        },
        modifier = modifier
            .align(
                when (corner) {
                    OrbCorner.TopStart -> Alignment.TopStart
                    OrbCorner.TopEnd -> Alignment.TopEnd
                    OrbCorner.BottomEnd -> Alignment.BottomEnd
                },
            )
            .then(
                if (corner == OrbCorner.BottomEnd) Modifier.padding(end = 16.dp, bottom = 20.dp)
                else Modifier.padding(start = side, end = side, top = top + inset),
            )
            .graphicsLayer {
                val away = scroll.away()
                translationY = (if (corner == OrbCorner.BottomEnd) 1f else -1f) * (size.height + top.toPx()) * away
                alpha = 1f - away
            }
            .size(CornerOrbTouch),
    )
}

@Composable
internal fun OrbInForm(profile: NuvioProfile, form: OrbForm, modifier: Modifier) {
    val color = if (form == OrbForm.Ticket) MaterialTheme.colorScheme.primary else profileColor(profile)
    val ink = if (form == OrbForm.Ticket) MaterialTheme.colorScheme.onPrimary else if (color.luminance() > 0.45f) Color.Black else Color.White
    val size = CornerOrbSize
    when (form) {
        OrbForm.Glass -> Box(
            modifier.size(size + 6.dp).border(1.5.dp, MaterialTheme.nuvio.colors.textPrimary.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { ProfileOrb(profile, size) }
        else -> {
            val shape = when (form) {
                OrbForm.Tile -> RoundedCornerShape(0.dp)
                OrbForm.Ticket -> TicketShape
                else -> CircleShape
            }
            Box(modifier.size(size + 2.dp), contentAlignment = Alignment.Center) {
                ProfilePicture(profile, size, Modifier.size(if (form == OrbForm.Ticket) size + 2.dp else size, if (form == OrbForm.Ticket) size * 0.76f else size).clip(shape).background(color), ink)
            }
        }
    }
}

/** A ticket with a bite out of each side. */
private val TicketShape: Shape = GenericShape { size, _ ->
    val bite = size.height * 0.14f
    val middle = size.height / 2
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, middle - bite)
    arcTo(Rect(Offset(size.width, middle), bite), 270f, -180f, false)
    lineTo(size.width, size.height)
    lineTo(0f, size.height)
    lineTo(0f, middle + bite)
    arcTo(Rect(Offset(0f, middle), bite), 90f, -180f, false)
    close()
}

internal val CornerOrbSize = 38.dp
internal val CornerOrbTouch = 48.dp

/** Between the status bar and the orb. */
internal val CornerOrbInset = 4.dp
internal val CornerOrbRoom = 52.dp
