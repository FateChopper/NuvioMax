package com.nuvio.app.features.profiles

import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.icons.Icon
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinEntryDialog(
    profileName: String,
    onVerify: suspend (String) -> PinVerifyResult,
    onDismiss: () -> Unit,
    onVerified: ((String) -> Unit)? = null,
    onForgotPin: (() -> Unit)? = null,
    biometricUnlock: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    DialogSurface(
        onDismissRequest = onDismiss,
        modifier = modifier,
    ) {
        PinEntry(
            profileName = profileName,
            onVerify = onVerify,
            onVerified = onVerified,
            onForgotPin = onForgotPin,
            biometricUnlock = biometricUnlock,
            // Tabletop leaves the dialog only the pane above the hinge, too short for the keypad under the dots.
            sideBySide = LocalFold.current != null,
            modifier = if (LocalFold.current != null) Modifier else Modifier.verticalScroll(rememberScrollState()),
        )
    }
}

/** Asks for a PIN: the title, the dots and the keypad under each other, or [sideBySide]. [onWrong] follows a PIN that is not it. */
@Composable
internal fun PinEntry(
    profileName: String,
    onVerify: suspend (String) -> PinVerifyResult,
    onVerified: ((String) -> Unit)?,
    sideBySide: Boolean,
    modifier: Modifier = Modifier,
    onForgotPin: (() -> Unit)? = null,
    biometricUnlock: (() -> Unit)? = null,
    onWrong: () -> Unit = {},
    keySize: Dp = 64.dp,
    /** A little of this is in the glass of the keys. */
    keyTint: Color? = null,
    top: @Composable () -> Unit = {},
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var isVerifying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val header: @Composable () -> Unit = {
        top()
        Text(
            text = stringResource(Res.string.pin_enter),
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = profileName,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )

        Spacer(modifier = Modifier.height(28.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            repeat(4) { index ->
                PinDot(filled = index < pin.length, hasError = error != null)
            }
        }

        AnimatedVisibility(
            visible = error != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Text(
                text = error.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
    val keypad: @Composable () -> Unit = {
        PinKeypad(
            keySize = keySize,
            tint = keyTint,
            onDigit = { digit ->
                if (pin.length < 4 && !isVerifying) {
                    error = null
                    pin += digit
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (pin.length == 4) {
                        isVerifying = true
                        scope.launch {
                            val result = onVerify(pin)
                            if (result.unlocked) {
                                onVerified?.invoke(pin)
                            } else {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onWrong()
                                error = result.message ?: if (result.retryAfterSeconds > 0) {
                                    getString(
                                        Res.string.pin_locked_try_again,
                                        result.retryAfterSeconds,
                                    )
                                } else {
                                    getString(Res.string.pin_incorrect)
                                }
                                pin = ""
                            }
                            isVerifying = false
                        }
                    }
                }
            },
            onBackspace = {
                if (pin.isNotEmpty() && !isVerifying) {
                    pin = pin.dropLast(1)
                    error = null
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            },
        )
    }
    AutoPromptBiometricUnlock(biometricUnlock)
    val forgot: @Composable () -> Unit = {
        if (biometricUnlock != null) {
            Spacer(modifier = Modifier.height(12.dp))
            ProfileBiometricButton(
                onClick = biometricUnlock,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag(ProfileBiometricButtonTag),
            )
        }
        if (onForgotPin != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(Res.string.pin_forgot),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .sinks()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onForgotPin)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }

    if (sideBySide) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                header()
                forgot()
            }
            // The keypad's rows fill their width: keep it to the keys, so the header gets the rest.
            Box(Modifier.width(IntrinsicSize.Min)) { keypad() }
        }
    } else {
        Column(
            modifier = modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            header()
            Spacer(modifier = Modifier.height(28.dp))
            keypad()
            forgot()
        }
    }
}

@Composable
private fun PinDot(filled: Boolean, hasError: Boolean) {
    val color = when {
        hasError -> MaterialTheme.colorScheme.error
        filled -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val dotScale = remember { Animatable(1f) }
    LaunchedEffect(filled) {
        if (filled) {
            dotScale.snapTo(1.5f)
            dotScale.animateTo(
                1f,
                spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessHigh,
                ),
            )
        }
    }
    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = dotScale.value
                scaleY = dotScale.value
            }
            .size(16.dp)
            .clip(CircleShape)
            .then(
                if (filled) Modifier.background(color)
                else Modifier.border(2.dp, color, CircleShape)
            ),
    )
}

@Composable
private fun PinKeypad(
    keySize: Dp,
    tint: Color?,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
) {
    val keys = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("", "0", "⌫"),
    )

    val ink = MaterialTheme.colorScheme.onSurface
    val face = if (tint == null) Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
    else Modifier.background(lerp(ink, tint, 0.6f).copy(alpha = 0.18f)).border(1.dp, ink.copy(alpha = 0.24f), CircleShape)
    // A keypad has 1 on the left in every language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            keys.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                ) {
                    row.forEach { key ->
                        when (key) {
                            "" -> Spacer(modifier = Modifier.size(keySize))
                            "⌫" -> {
                                Box(
                                    modifier = Modifier
                                        .size(keySize)
                                        .sinks()
                                        .clip(CircleShape)
                                        .then(face)
                                        .clickable(onClick = onBackspace),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                            else -> {
                                Box(
                                    modifier = Modifier
                                        .size(keySize)
                                        .sinks()
                                        .clip(CircleShape)
                                        .then(face)
                                        .clickable { onDigit(key) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = key,
                                        style = MaterialTheme.typography.headlineLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
