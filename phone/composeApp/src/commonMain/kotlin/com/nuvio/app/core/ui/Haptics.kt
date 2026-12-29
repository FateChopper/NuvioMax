package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** What a touch did, for the fingertip. Each one is a click or a tick of its own, and none of them buzzes. */
enum class Feel {
    /** An ordinary button, row or poster. */
    Tap,

    /** The one thing a page is for, such as Play. */
    Main,
    On,
    Off,

    /** One notch further: a step of a slider, a place in a list that is being sorted. */
    Step,

    /** A slider or a gesture has come to its end. */
    Edge,

    /** Something was held, and is now in the hand. */
    Hold,
    Done,
    Refused,
}

/**
 * Every touch the app answers goes through here, also what Compose and older code send as [HapticFeedback]. It counts,
 * so that a press which has already been felt is not felt again when the finger lifts.
 */
@Stable
class Haptics(private val clock: TimeSource = TimeSource.Monotonic, private val player: (Feel) -> Unit) : HapticFeedback {
    var played = 0
        private set
    private var lastStep: TimeMark? = null

    fun play(feel: Feel) {
        // Closer together the steps of a fast drag would run into one long buzz.
        if (feel == Feel.Step) {
            if (lastStep?.let { it.elapsedNow() < StepsApart } == true) return
            lastStep = clock.markNow()
        }
        played++
        player(feel)
    }

    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = play(
        when (hapticFeedbackType) {
            HapticFeedbackType.LongPress -> Feel.Hold
            HapticFeedbackType.Confirm -> Feel.Done
            HapticFeedbackType.Reject -> Feel.Refused
            HapticFeedbackType.ToggleOn -> Feel.On
            HapticFeedbackType.ToggleOff -> Feel.Off
            HapticFeedbackType.TextHandleMove, HapticFeedbackType.SegmentTick, HapticFeedbackType.SegmentFrequentTick -> Feel.Step
            else -> Feel.Tap
        },
    )
}

private val StepsApart = 28.milliseconds

/** What the device has for each [Feel]. It keeps to the system's own switch for touch feedback. */
@Composable
internal expect fun rememberHapticPlayer(): (Feel) -> Unit

internal val NoHaptics = Haptics {}

val LocalHaptics = staticCompositionLocalOf { NoHaptics }

/** Gives [content] the app's [Haptics]. A dialog or a sheet is a window of its own and needs it once more. */
@Composable
internal fun WithHaptics(content: @Composable () -> Unit) {
    val outer = LocalHaptics.current
    val haptics = if (outer !== NoHaptics) outer else rememberHapticPlayer().let { remember(it) { Haptics(player = it) } }
    CompositionLocalProvider(LocalHaptics provides haptics, LocalHapticFeedback provides haptics, content = content)
}
