package com.nuvio.app.foldable

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.nuvio.app.LocalLaunchIcon
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.settings.launchSymbol
import com.nuvio.app.foldable.motion.ContainerTransform.ramp
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.LaunchHandoff
import com.nuvio.app.foldable.motion.MarkFrame
import com.nuvio.app.foldable.motion.sinks
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.app_brand_name
import nuvio.composeapp.generated.resources.compose_auth_link_try_again
import nuvio.composeapp.generated.resources.network_cannot_reach_servers
import nuvio.composeapp.generated.resources.opening_downloads_play
import nuvio.composeapp.generated.resources.opening_offline
import nuvio.composeapp.generated.resources.opening_open_downloads
import nuvio.composeapp.generated.resources.opening_still
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Draws the logo in the space it is given. The value goes from 0 to 1 while light passes over it. */
internal typealias OpeningGlass = @Composable (light: () -> Float) -> Unit

/** What the system's own start picture leaves for the app's first frame. */
@Stable
internal class Opening(
    /** Null draws the still logo. */
    val glass: OpeningGlass? = null,
    /** What the system's start picture lay on. */
    val paper: Color? = null,
    /** A link opened the app, and its page is what they came for: Home is there without any movement. */
    val fromLink: Boolean = false,
    /** Called for every frame that moves, to keep the display at its highest rate. */
    val onFrame: () -> Unit = {},
) {
    /** The square of the system's logo, in the window, once the system tells. */
    var start by mutableStateOf<Rect?>(null)

    /** The first page takes over from the system; one that comes back later has nothing to take over from. */
    internal var takenOver = false
}

internal val LocalOpening = staticCompositionLocalOf { Opening() }

/** Why the app can't open what it needs, and what helps. */
internal class OpeningTrouble(
    /** The device is online, but Nuvio's servers don't answer. */
    val serversOnly: Boolean,
    /** Null without anything to play. */
    val onOpenDownloads: (() -> Unit)?,
    val onTryAgain: () -> Unit,
)

/** The page behind the logo and behind "Who's watching?": near black, or a light theme's own background. */
internal val DarkPaper = Color(0xFF05060A)

internal fun paperOf(background: Color): Color = if (background.luminance() > 0.5f) background else DarkPaper

/**
 * The logo on the theme's paper, from the system's start picture on. Nothing on it takes longer than the app does: a soft
 * light comes up behind it and passes over it, and after a while it says that it is still opening.
 */
@Composable
internal fun OpeningPage(handoff: LaunchHandoff, leaving: () -> Float, trouble: OpeningTrouble?) {
    val opening = LocalOpening.current
    val paper = paperOf(MaterialTheme.nuvio.colors.background)
    val first = remember { !opening.takenOver.also { opening.takenOver = true } }
    // From the system's paper to the theme's.
    val turn = remember { Animatable(if (first && opening.paper != null) 0f else 1f) }
    val glow = remember { Animatable(0f) }
    val pass = remember { Animatable(0f) }
    LaunchedEffect(Unit) { turn.animateTo(1f, tween(260)) }
    LaunchedEffect(Unit) {
        // An app that is ready at once never shows it.
        delay(LightAfterMillis)
        glow.animateTo(1f, tween(3_200, easing = EaseOutCubic)) { opening.onFrame() }
    }
    LaunchedEffect(Unit) {
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        delay(500)
        while (true) {
            pass.snapTo(0f)
            pass.animateTo(1f, tween(1_000, easing = LinearEasing)) { opening.onFrame() }
            delay(2_600)
        }
    }
    val slow by produceState(false) {
        delay(StillOpeningAfterMillis)
        value = true
    }
    Box(
        Modifier.fillMaxSize().drawBehind {
            // The picker lays its own paper over this, or shows someone's chosen background.
            val stays = 1f - ramp(handoff.arrival(), 0.7f, 1f)
            drawRect(if (turn.value == 1f) paper else lerp(opening.paper ?: paper, paper, turn.value), alpha = stays)
            openingLight(handoff.logoBounds()?.center ?: center, glow.value, paper, stays * (1f - ramp(leaving(), 0f, 0.5f)))
        }.foldPane(startPane = true),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
            val short = maxHeight < 440.dp
            // In a low window the words need the lower half.
            val lift = remember { Animatable(0f) }
            LaunchedEffect(short, trouble != null) { lift.animateTo(if (short && trouble != null) 1f else 0f, FoldMotion.travel()) }
            OpeningLogo(handoff, leaving, first, { pass.value }, { lift.value })
            val news = when {
                trouble != null -> News.Trouble
                slow -> News.Slow
                else -> News.None
            }
            Box(
                Modifier.fillMaxWidth().offset(y = maxHeight / 2 + if (short && trouble != null) (-12).dp else LogoSize * 0.42f).align(Alignment.TopCenter)
                    .graphicsLayer { alpha = 1f - ramp(handoff.arrival() + leaving(), 0f, 0.3f) },
                Alignment.TopCenter,
            ) {
                Crossfade(news, animationSpec = FoldMotion.fade(), label = "opening_news") {
                    when (it) {
                        News.None -> Unit
                        News.Slow -> OpeningWord(stringResource(Res.string.opening_still))
                        News.Trouble -> trouble?.let { now -> Trouble(now) }
                    }
                }
            }
        }
    }
}

private enum class News { None, Slow, Trouble }

/** The logo, from where the system had it; it makes way for the people, or grows as Home opens inside it. */
@Composable
private fun OpeningLogo(handoff: LaunchHandoff, leaving: () -> Float, first: Boolean, light: () -> Float, lift: () -> Float) {
    val opening = LocalOpening.current
    val settling = remember { Animatable(if (first) 0f else 1f) }
    LaunchedEffect(opening.start) {
        if (!first) return@LaunchedEffect
        withFrameNanos { }
        settling.animateTo(1f, FoldMotion.travel())
    }
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val name = stringResource(Res.string.app_brand_name)
    Box(
        Modifier.size(LogoSize)
            .onPlaced {
                placed[0] = it
                handoff.logo = it
            }
            .graphicsLayer {
                val gone = ramp(handoff.arrival(), 0f, 0.45f)
                val open = leaving()
                scaleX = (1f - 0.3f * gone) * (1f + LogoGrowth * open) * (1f - 0.4f * lift())
                alpha = (1f - gone) * (1f - ramp(open, 0f, 0.35f))
                translationY = -lift() * size.height * 0.36f
                val here = placed[0]?.takeIf { it.isAttached }
                if (settling.value != 1f && here != null) {
                    val own = Rect(here.positionInRoot(), here.size.toSize())
                    val root = here.findRootCoordinates().size.toSize()
                    val from = opening.start ?: Rect(Offset((root.width - own.width) / 2, (root.height - own.height) / 2), own.size)
                    val at = lerp(from, own, settling.value)
                    scaleX *= at.height / own.height
                    translationX = at.center.x - own.center.x
                    translationY += at.center.y - own.center.y
                }
                scaleY = scaleX
            }
            .semantics { contentDescription = name },
    ) {
        val glass = opening.glass
        if (glass != null) glass(light)
        else Image(painterResource(LocalLaunchIcon.current.launchSymbol), contentDescription = null, Modifier.fillMaxSize())
    }
}

/** Blue in the middle, violet and a trace of red around it, as in the logo itself; a pale wash on light paper. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.openingLight(center: Offset, strength: Float, paper: Color, alpha: Float) {
    if (strength <= 0f || alpha <= 0f) return
    val bright = paper.luminance() > 0.5f
    fun on(color: Color) = if (bright) lerp(color, Color.White, 0.80f) else color
    val far = on(Color(0xFFB0246A))
    val reach = maxOf(size.width, size.height * 0.62f) * (0.52f + 0.20f * strength)
    drawRect(
        Brush.radialGradient(
            0f to on(Color(0xFF2F4FC4)).copy(alpha = 0.78f),
            0.34f to on(Color(0xFF45209E)).copy(alpha = 0.56f),
            0.66f to far.copy(alpha = 0.10f),
            1f to far.copy(alpha = 0f),
            center = center,
            radius = reach,
        ),
        alpha = strength * alpha,
    )
}

@Composable
private fun OpeningWord(text: String) = Text(
    text,
    Modifier.padding(horizontal = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
    color = MaterialTheme.colorScheme.onBackground,
    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
    textAlign = TextAlign.Center,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Trouble(trouble: OpeningTrouble) = Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val colors = MaterialTheme.colorScheme
    OpeningWord(stringResource(if (trouble.serversOnly) Res.string.network_cannot_reach_servers else Res.string.opening_offline))
    if (trouble.onOpenDownloads != null) {
        Text(
            stringResource(Res.string.opening_downloads_play),
            Modifier.padding(horizontal = 24.dp),
            color = colors.onBackground.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
    val buttons = listOfNotNull<@Composable () -> Unit>(
        trouble.onOpenDownloads?.let { open ->
            { OpeningButton(stringResource(Res.string.opening_open_downloads), colors.onBackground, paperOf(colors.background), open) }
        },
        { OpeningButton(stringResource(Res.string.compose_auth_link_try_again), colors.onBackground.copy(alpha = 0.14f), colors.onBackground, trouble.onTryAgain) },
    )
    if (buttons.size == 2 && LocalWindowInfo.current.containerDpSize.width >= 600.dp) {
        // The gap between them is in the middle, where an unfolded screen has its crease.
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(24.dp)) {
            Box(Modifier.weight(1f), Alignment.CenterEnd) { buttons[0]() }
            Box(Modifier.weight(1f), Alignment.CenterStart) { buttons[1]() }
        }
    } else {
        FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp)) {
            buttons.forEach { it() }
        }
    }
}

@Composable
private fun OpeningButton(text: String, fill: Color, ink: Color, onClick: () -> Unit) = Box(
    Modifier.sinks().clip(CircleShape).background(fill).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 22.dp, vertical = 10.dp),
    Alignment.Center,
) {
    Text(text, color = ink, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
}

/** The square that holds the logo. The mark in it is as large as in the system's start picture. */
internal val LogoSize = 220.dp

/** The system's icon is a square of this size; the logo picture in it leaves more room around the mark than [LogoSize]'s. */
internal const val SystemIconShare = 220f / 288f
private const val LightAfterMillis = 150L
private const val StillOpeningAfterMillis = 3_000L
private const val LogoGrowth = 0.7f
