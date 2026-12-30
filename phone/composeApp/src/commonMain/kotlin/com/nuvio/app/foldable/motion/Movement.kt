package com.nuvio.app.foldable.motion

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How things in a theme move (themes/motion). The values are for [FoldMotion]; nothing else asks for the kind. */
internal enum class Movement(
    val travel: Curve,
    val back: Curve,
    val arrive: Curve,
    val lively: Curve,
    val settle: Curve,
    val letGo: Curve,
    /** Between one arriving neighbour and the next. */
    val staggerMillis: Int,
    /** The way of something that rises into its place. */
    val rise: Dp,
) {
    /** Calm and even. */
    Glide(
        travel = Swing(1f, 320f), back = Swing(1f, 406f), arrive = Swing(0.8f, 190f), lively = Swing(0.7f, 420f),
        settle = Swing(0.9f, 900f), letGo = Swing(0.5f, 700f), staggerMillis = 45, rise = 30.dp,
    ),

    /** Quick, and stops dead. */
    Snap(
        travel = Swing(1f, 700f), back = Swing(1f, 900f), arrive = Swing(1f, 520f), lively = Swing(1f, 1000f),
        settle = Swing(1f, 1600f), letGo = Swing(1f, 1200f), staggerMillis = 20, rise = 15.dp,
    ),

    /** Playful. Only small things swing: [settle] also moves sizes and paddings, which can't go below nothing. */
    Spring(
        travel = Swing(1f, 320f), back = Swing(1f, 406f), arrive = Swing(0.62f, 190f), lively = Swing(0.5f, 380f),
        settle = Swing(0.9f, 900f), letGo = Swing(0.4f, 560f), staggerMillis = 55, rise = 40.dp,
    ),

    /** Hardly anything travels; things fade. */
    Dissolve(
        travel = Even(240), back = Even(140), arrive = Even(240), lively = Even(140),
        settle = Even(140), letGo = Even(200), staggerMillis = 30, rise = 0.dp,
    ),
}

internal sealed interface Curve {
    fun <T> spec(threshold: T? = null): FiniteAnimationSpec<T>
}

private class Swing(private val damping: Float, private val stiffness: Float) : Curve {
    override fun <T> spec(threshold: T?): FiniteAnimationSpec<T> = spring(damping, stiffness, threshold)
}

private class Even(private val millis: Int) : Curve {
    override fun <T> spec(threshold: T?): FiniteAnimationSpec<T> = tween(millis)
}
