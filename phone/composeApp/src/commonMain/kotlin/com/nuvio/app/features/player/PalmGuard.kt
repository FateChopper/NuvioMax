package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs

/**
 * Lets the other hand use the player while a thumb or palm rests on the edge of the unfolded screen.
 *
 * Without it, a resting hand is the first finger of every touch, so taps and swipes elsewhere arrive as a second
 * finger and do nothing. A finger counts as resting when it went down on the edge, stayed where it was, and was
 * there for a moment before the next one came. Until then it works as usual, so buttons on the edge do too.
 */
internal class PalmGuard {
    enum class Kind { Down, Up, Move, Cancel }

    class Finger(val id: Int, val x: Float, val y: Float)

    /** What to pass on. [Rewritten] says which fingers are left, and [Rewritten.cancelFirst] ends what came before. */
    sealed interface Verdict {
        data object Unchanged : Verdict
        data object Swallowed : Verdict
        data class Rewritten(val keep: Set<Int>, val cancelFirst: Boolean) : Verdict
    }

    private class Start(val x: Float, val y: Float, val atMs: Long, val onEdge: Boolean, var moved: Boolean = false)

    private val starts = HashMap<Int, Start>()
    private val resting = HashSet<Int>()

    /** [changedId] is the finger that went down or up. [edge] of zero lets every finger through. */
    fun onTouch(kind: Kind, changedId: Int, fingers: List<Finger>, timeMs: Long, width: Float, edge: Float, slop: Float): Verdict {
        if (kind == Kind.Cancel) return Verdict.Unchanged.also { reset() }
        var cancelFirst = false
        if (kind == Kind.Down) {
            // The first finger of a new touch: anything still remembered is from one whose end never came.
            if (fingers.size == 1) reset()
            val finger = fingers.firstOrNull { it.id == changedId } ?: return Verdict.Unchanged
            val others = fingers.filter { it.id != changedId && it.id !in resting }
            if (others.isNotEmpty() && others.all { starts[it.id]?.isResting(timeMs) == true }) {
                others.forEach { resting += it.id }
                cancelFirst = true
            }
            starts[changedId] = Start(finger.x, finger.y, timeMs, edge > 0f && (finger.x <= edge || finger.x >= width - edge))
        }
        if (kind == Kind.Move) {
            fingers.forEach { finger ->
                val start = starts[finger.id] ?: return@forEach
                if (abs(finger.x - start.x) > slop || abs(finger.y - start.y) > slop) start.moved = true
            }
        }
        val verdict = when {
            resting.isEmpty() -> Verdict.Unchanged
            changedId in resting && kind == Kind.Up -> Verdict.Swallowed
            else -> {
                val keep = fingers.mapNotNullTo(LinkedHashSet()) { finger -> finger.id.takeIf { it !in resting } }
                if (keep.isEmpty()) Verdict.Swallowed else Verdict.Rewritten(keep, cancelFirst)
            }
        }
        if (kind == Kind.Up) {
            starts -= changedId
            resting -= changedId
        }
        return verdict
    }

    private fun Start.isResting(nowMs: Long) = onEdge && !moved && nowMs - atMs >= RestMs

    private fun reset() {
        starts.clear()
        resting.clear()
    }

    companion object {
        const val RestMs = 250L

        /** Room for a thumb that holds the frame. */
        val Edge = 56.dp
        val Slop = 16.dp

        /** Below this the screen is a normal phone's, where the edge is needed for everything. */
        val MinWidth = 600.dp

        /** Whether an unfolded player is in front with the guard on. Read by the activity for each touch. */
        var active = false
            private set

        /** Keeps the guard on while the player is this wide and in front. */
        @Composable
        fun WhilePlaying(size: IntSize, inPip: Boolean) {
            val extras = PlayerExtrasRepository.value.collect()
            val on = extras.gripGuard && !inPip && size.width >= with(LocalDensity.current) { MinWidth.toPx() }
            DisposableEffect(on) {
                active = on
                onDispose { active = false }
            }
        }
    }
}
