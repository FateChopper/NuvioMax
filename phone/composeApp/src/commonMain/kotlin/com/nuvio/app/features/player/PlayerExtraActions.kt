package com.nuvio.app.features.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.nuvio.app.core.ui.NuvioToastController
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Buttons that only show while they matter. Every player layout puts them first. */
internal val LocalPlayerExtraActions = staticCompositionLocalOf { emptyList<PlayerControlAction>() }

@Composable
internal fun PlayerScreenRuntime.extraPlayerActions(): List<PlayerControlAction> =
    listOfNotNull(if (isLiveTv) null else privateViewingAction(), videoQualityAction())

/** Says that nothing is saved while private viewing is on. A tap turns it off, and this title counts from then on. */
@Composable
private fun privateViewingAction(): PlayerControlAction? {
    if (!PlayerExtrasRepository.value.collect().privateViewing) return null
    val turnedOff = stringResource(Res.string.player_private_turned_off)
    return PlayerControlAction(
        stringResource(Res.string.player_private_turn_off),
        onClick = {
            PlayerExtrasRepository.setPrivateViewing(false)
            NuvioToastController.show(turnedOff)
        },
        icon = Icons.Rounded.VisibilityOff,
        label = stringResource(Res.string.player_private_badge),
    )
}
