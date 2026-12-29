package com.nuvio.app.core.ui

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition.PRIMITIVE_CLICK
import android.os.VibrationEffect.Composition.PRIMITIVE_TICK
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

@Composable
internal actual fun rememberHapticPlayer(): (Feel) -> Unit {
    val view = LocalView.current
    return remember(view) { hapticPlayer(view) }
}

/** Clicks made for each [Feel] where the motor can do them, otherwise the ones the phone's maker has tuned. */
private fun hapticPlayer(view: View): (Feel) -> Unit {
    val motor = if (Build.VERSION.SDK_INT >= 30) view.context.motor() else null
    return if (Build.VERSION.SDK_INT >= 30 && motor?.areAllPrimitivesSupported(PRIMITIVE_CLICK, PRIMITIVE_TICK) == true) {
        val clicks = Feel.entries.associateWith { it.clicks() }
        val play = motor.forTouch();
        { feel -> play(clicks.getValue(feel)) }
    } else {
        { feel -> view.performHapticFeedback(feel.constant(Build.VERSION.SDK_INT)) }
    }
}

@RequiresApi(30)
private fun Context.motor(): Vibrator? =
    if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
    else getSystemService(Vibrator::class.java)

/** Marked as touch feedback, so that the system leaves it out when the user has switched that off. */
@RequiresApi(30)
private fun Vibrator.forTouch(): (VibrationEffect) -> Unit {
    if (Build.VERSION.SDK_INT >= 33) {
        val touch = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
        return { vibrate(it, touch) }
    }
    val touch = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()
    @Suppress("DEPRECATION")
    return { vibrate(it, touch) }
}

@RequiresApi(30)
private fun Feel.clicks(): VibrationEffect = VibrationEffect.startComposition().apply {
    when (this@clicks) {
        Feel.Tap -> addPrimitive(PRIMITIVE_CLICK, 0.45f)
        Feel.Main -> addPrimitive(PRIMITIVE_CLICK, 0.9f)
        // A switch has two sounds to its lever: up into the click, or down from it.
        Feel.On -> addPrimitive(PRIMITIVE_TICK, 0.4f).addPrimitive(PRIMITIVE_CLICK, 0.8f, 45)
        Feel.Off -> addPrimitive(PRIMITIVE_CLICK, 0.5f).addPrimitive(PRIMITIVE_TICK, 0.3f, 45)
        Feel.Step -> addPrimitive(PRIMITIVE_TICK, 0.5f)
        Feel.Edge -> addPrimitive(PRIMITIVE_CLICK, 0.65f)
        Feel.Hold -> addPrimitive(PRIMITIVE_CLICK, 1f)
        Feel.Done -> addPrimitive(PRIMITIVE_TICK, 0.5f).addPrimitive(PRIMITIVE_CLICK, 0.9f, 70)
        Feel.Refused -> addPrimitive(PRIMITIVE_CLICK, 0.6f).addPrimitive(PRIMITIVE_CLICK, 0.6f, 80)
    }
}.compose()

/** The nearest constant that Android [sdk] knows; it answers a newer one with nothing at all. */
internal fun Feel.constant(sdk: Int): Int = when (this) {
    Feel.Tap -> HapticFeedbackConstants.CONTEXT_CLICK
    Feel.Main -> HapticFeedbackConstants.VIRTUAL_KEY
    Feel.On -> if (sdk >= 34) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.VIRTUAL_KEY
    Feel.Off -> if (sdk >= 34) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CONTEXT_CLICK
    Feel.Step -> if (sdk >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK
    Feel.Edge -> HapticFeedbackConstants.VIRTUAL_KEY
    Feel.Hold -> HapticFeedbackConstants.LONG_PRESS
    Feel.Done -> if (sdk >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
    Feel.Refused -> if (sdk >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
}
