package com.nuvio.app.foldable.motion

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.unit.Dp
import com.nuvio.app.features.themestore.SkinRepository
import com.nuvio.app.features.themestore.compactSources

/**
 * The app's motion vocabulary. Things that move use a spring, so they can be caught and turned round; things that only
 * change opacity use a short fade. With the system's animations off (duration scale 0) Compose jumps to the end of all
 * of them.
 *
 * A theme picks its [Movement], and what begins from then on moves that way. What follows a finger and
 * video are the same in all of them.
 *
 * Whole screens animate as one layer over a still, opaque one: two fading full-screen layers cost twice the fill.
 */
internal object FoldMotion {
    private val movement: Movement get() = SkinRepository.choice.value.skin.pages.motion

    /**
     * Screens, containers and anything else that opens across the window: 90 % there after 217 ms in most themes. No bounce, as it
     * would pass the window's edge or the hinge.
     */
    fun <T> travel(threshold: T? = null): FiniteAnimationSpec<T> = movement.travel.spec(threshold)

    /** The way back, a little quicker: 90 % there after 193 ms. */
    fun <T> back(threshold: T? = null): FiniteAnimationSpec<T> = movement.back.spec(threshold)

    /** Home opening from the chosen avatar: 90 % there after 318 ms. */
    fun <T> reveal(): FiniteAnimationSpec<T> = spring(Spring.DampingRatioNoBouncy, 150f)

    /** Content rising into its place, with a slight overshoot. */
    fun <T> arrive(movement: Movement = this.movement): FiniteAnimationSpec<T> = movement.arrive.spec()

    /** Small round things that pop: avatars, and whatever the finger lets go of. */
    fun <T> lively(movement: Movement = this.movement): FiniteAnimationSpec<T> = movement.lively.spec()

    /** Things that stay in place: menus, toggles, a control that appears. Settles in about 250 ms. */
    fun <T> settle(threshold: T? = null): FiniteAnimationSpec<T> = movement.settle.spec(threshold)

    /** In under the finger; [letGo] back out. */
    fun <T> press(): FiniteAnimationSpec<T> = tween(90)

    /** A button that the finger has let go of: a little past its place and back, at rest after 300 ms. */
    fun <T> letGo(): FiniteAnimationSpec<T> = movement.letGo.spec()

    fun <T> fade(): FiniteAnimationSpec<T> = tween(FadeMillis)

    /** The picture that stood in for the video gives way to its first frame. */
    fun <T> intoVideo(): FiniteAnimationSpec<T> = tween(IntoVideoMillis)

    const val FadeMillis = 160
    const val IntoVideoMillis = 260

    /** Nobody sees this time pass; it only has to be the same for everything a swipe moves. */
    private const val SwipeMillis = 300

    /** How far a screen that fades in or out is from its full size. */
    const val RecedeScale = 0.92f

    /** The same for a screen that opens by itself. Where things dissolve it stands in its place. */
    val openScale: Float get() = if (movement == Movement.Dissolve) 1f else RecedeScale

    /** Between one arriving neighbour and the next. */
    val staggerMillis: Int get() = movement.staggerMillis

    /** The way of something that rises into its place. */
    val rise: Dp get() = movement.rise

    /** The same under a back swipe, which has to be seen to follow the finger. */
    const val SwipeScale = 0.84f

    /** The same vocabulary for Material's sheets, menus and switches. */
    object Scheme : MotionScheme {
        override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = travel()
        override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = settle()
        override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = travel()
        override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = fade()
        override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = fade()
        override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = fade()
    }

    // Only ordinary route changes use the shorter fade. Shared artwork, video, and
    // predictive back keep their own synchronized transitions.
    private val quickPages get() = SkinRepository.choice.value.skin.compactSources

    /** A screen opens over the current one. */
    fun AnimatedContentTransitionScope<*>.push(): ContentTransform =
        if (quickPages) fadeIn(tween(145)) togetherWith ExitTransition.KeepUntilTransitionsFinished
        else fadeIn(fade()) + scaleIn(travel(), openScale) togetherWith ExitTransition.KeepUntilTransitionsFinished

    /** The top screen leaves the one below it. */
    fun pop(): ContentTransform =
        if (quickPages) EnterTransition.None togetherWith fadeOut(tween(110))
        else EnterTransition.None togetherWith fadeOut(fade()) + scaleOut(back(), openScale)

    /**
     * [pop] under the finger: the page shrinks as one, and only gives way to the one below when most of the swipe is done,
     * so that two pages of text do not lie over each other. Without [scale] it dissolves all the way, to show that it follows.
     */
    fun swipe(scale: Boolean = true): ContentTransform {
        if (!scale) return EnterTransition.None togetherWith fadeOut(followFinger())
        val fade = fadeOut(tween(SwipeMillis, easing = { 1f - ContainerTransform.pageAlpha(1f - it) }))
        return EnterTransition.None togetherWith fade + scaleOut(followFinger(), SwipeScale)
    }

    /** For a transition that a back swipe seeks through: as far along as the finger. */
    fun <T> followFinger(): FiniteAnimationSpec<T> = tween(SwipeMillis, easing = LinearEasing)

    /** Neither screen moves: into and out of video, whose surface cannot scale. */
    fun dissolve(): ContentTransform = fadeIn(fade()) togetherWith fadeOut(fade())

    /** The screens move themselves; both stay until the last one has settled. */
    fun AnimatedContentTransitionScope<*>.held(): ContentTransform =
        EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished
}
