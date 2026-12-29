package com.nuvio.app

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.lerp
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.nuvio.app.features.profiles.orbForm
import com.nuvio.app.features.profiles.OrbInForm
import com.nuvio.app.foldable.OpeningPage
import com.nuvio.app.foldable.OpeningTrouble
import androidx.compose.ui.geometry.Rect
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinOwnPage
import com.nuvio.app.features.themestore.SkinDarkPage
import com.nuvio.app.foldable.glass.FoldPageGlass
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileBackgroundBackdrop
import com.nuvio.app.features.settings.AppIconOption
import com.nuvio.app.foldable.motion.ContainerTransform.ramp
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.LaunchAvatarStage
import com.nuvio.app.foldable.motion.LaunchHandoff
import com.nuvio.app.foldable.motion.LocalLaunchHandoff
import com.nuvio.app.foldable.motion.homeOpening

internal val launchWordmarkIcon = if (isIos) AppIconOption.ORIGINAL else null

/** The icon the app was opened with; its logo is the one that opens. */
internal val LocalLaunchIcon = staticCompositionLocalOf { AppIconOption.ORIGINAL }

@Composable
internal fun LaunchScreen(
    profile: NuvioProfile?,
    backdropVisible: Boolean,
    showProfiles: Boolean,
    onLoadingShown: () -> Unit,
    modifier: Modifier = Modifier,
    profileChosen: Boolean = false,
    /** The profile was chosen in the dock's switcher, not in the picker. */
    switching: Boolean = false,
    leaving: () -> Float = { 0f },
    /** Where the chosen profile's orb belongs on Home, once that is known. */
    corner: () -> Rect? = { null },
    trouble: OpeningTrouble? = null,
    profiles: @Composable () -> Unit,
) {
    val page = LocalSkin.current
    val contentTransition = updateTransition(showProfiles, label = "launch_screen")
    val arrival = contentTransition.animateFloat({ FoldMotion.travel() }, label = "launch_arrival") { if (it) 1f else 0f }
    // Someone chosen elsewhere is chosen before this is there.
    var departs by remember { mutableStateOf(profileChosen && !switching) }
    LaunchedEffect(profileChosen) { departs = profileChosen }
    val departure = animateFloatAsState(if (departs) 1f else 0f, FoldMotion.travel(), label = "launch_departure")
    val currentCorner by rememberUpdatedState(corner)
    var hurried by remember { mutableStateOf(false) }
    val handoff = remember { LaunchHandoff(arrival = { if (hurried) 1f else arrival.value }, departure = departure::value, corner = { currentCorner() }) }
    val departed by remember { derivedStateOf { departure.value == 1f } }
    val currentOnLoadingShown by rememberUpdatedState(onLoadingShown)
    LaunchedEffect(contentTransition.currentState, contentTransition.isRunning, departed) {
        if (departed || !contentTransition.currentState && !contentTransition.isRunning) {
            withFrameNanos { }
            currentOnLoadingShown()
        }
    }
    LaunchPage(handoff) {
        Box(
            // The people are there from the first touch on, and it is theirs.
            modifier.onTouch {
                if (showProfiles) {
                    hurried = true
                    handoff.hurried = true
                }
            },
        ) {
            Box(Modifier.fillMaxSize().homeOpening(handoff, leaving)) {
                AnimatedVisibility(
                    visible = backdropVisible,
                    enter = fadeIn(tween(NuvioTokens.Motion.cinematicMillis)),
                    exit = fadeOut(tween(NuvioTokens.Motion.slowMillis)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    ProfileBackgroundBackdrop(
                        profile = profile,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                contentTransition.AnimatedContent(
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        if (targetState) EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished
                        else FoldMotion.dissolve()
                    },
                ) { profilesVisible ->
                    if (profilesVisible) {
                        SkinOwnPage(page) { FoldPageGlass(backdrop = false, content = profiles) }
                    } else {
                        SkinOwnPage(page) { OpeningPage(handoff, leaving, trouble) }
                    }
                }
            }
            LaunchAvatarStage(handoff, profileChosen, leaving)
            if (profile != null && !showProfiles) SkinOwnPage(page) { OpeningOrb(profile, handoff, leaving) }
        }
    }
}

/**
 * Runs [touched] as a finger goes down, which stays with what it is on. Always in place: taking a modifier like this
 * away during a touch would take the touch from everything under it too.
 */
@Composable
internal fun Modifier.onTouch(touched: () -> Unit): Modifier {
    val currentTouched by rememberUpdatedState(touched)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            currentTouched()
        }
    }
}

@Composable
private fun LaunchPage(handoff: LaunchHandoff, content: @Composable () -> Unit) = SkinDarkPage {
    CompositionLocalProvider(LocalLaunchHandoff provides handoff, content = content)
}

/** With nobody to choose, the person's orb comes out of the logo as Home opens and lands in the corner of its page. */
@Composable
private fun OpeningOrb(profile: NuvioProfile, handoff: LaunchHandoff, leaving: () -> Float) {
    OrbInForm(
        profile,
        LocalSkin.current.skin.orbForm,
        Modifier.graphicsLayer {
            val progress = leaving()
            val corner = handoff.corner()
            val logo = handoff.logoBounds()
            alpha = if (corner == null || logo == null || progress == 0f) 0f else ramp(progress, 0.02f, 0.25f)
            if (corner == null || logo == null) return@graphicsLayer
            val at = lerp(logo.center, corner.center, progress)
            translationX = at.x - size.width / 2
            translationY = at.y - size.height / 2
            scaleX = 1f + OrbGrowth * (1f - progress)
            scaleY = scaleX
        },
    )
}

/** Larger than in its corner by this as it sets out. */
private const val OrbGrowth = 1.2f
