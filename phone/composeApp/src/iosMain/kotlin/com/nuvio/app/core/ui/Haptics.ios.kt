package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

@Composable
internal actual fun rememberHapticPlayer(): (Feel) -> Unit {
    val system = LocalHapticFeedback.current
    return remember(system) {
        { feel ->
            system.performHapticFeedback(
                when (feel) {
                    Feel.Tap -> HapticFeedbackType.ContextClick
                    Feel.Main -> HapticFeedbackType.VirtualKey
                    Feel.On -> HapticFeedbackType.ToggleOn
                    Feel.Off -> HapticFeedbackType.ToggleOff
                    Feel.Step -> HapticFeedbackType.SegmentTick
                    Feel.Edge -> HapticFeedbackType.GestureThresholdActivate
                    Feel.Hold -> HapticFeedbackType.LongPress
                    Feel.Done -> HapticFeedbackType.Confirm
                    Feel.Refused -> HapticFeedbackType.Reject
                },
            )
        }
    }
}
