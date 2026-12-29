package com.nuvio.app.features.aisearch

import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What the AI does in every search, and the large model that makes it better: its download, and how to get rid of it. */
@Composable
internal fun AiSearchDialog(
    setup: AiSearchSetup,
    onDownload: () -> Unit,
    onRemoveModel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val downloading = setup as? AiSearchSetup.Downloading
    DialogSurface(
        onDismissRequest = onDismiss,
        title = when {
            downloading == null -> stringResource(Res.string.ai_search_title)
            downloading.percent == null -> stringResource(Res.string.ai_search_downloading)
            else -> stringResource(Res.string.ai_search_downloading_percent, downloading.percent)
        },
        message = stringResource(setup.message()),
    ) {
        DialogButtons {
            when (setup) {
                AiSearchSetup.Ready -> DialogButton(
                    stringResource(Res.string.ai_search_remove),
                    onClick = onRemoveModel,
                    style = DialogButtonStyle.Destructive,
                )
                is AiSearchSetup.Downloading -> DialogButton(stringResource(Res.string.action_cancel), onClick = onRemoveModel)
                is AiSearchSetup.NeedsDownload -> DialogButton(
                    stringResource(Res.string.ai_search_download),
                    onClick = onDownload,
                    style = DialogButtonStyle.Primary,
                )
                AiSearchSetup.Checking, AiSearchSetup.Unavailable -> Unit
            }
            DialogButton(stringResource(Res.string.action_close), onClick = onDismiss)
        }
    }
}

private fun AiSearchSetup.message(): StringResource = when (this) {
    AiSearchSetup.Checking, AiSearchSetup.Unavailable -> Res.string.ai_search_small_message
    AiSearchSetup.Ready -> Res.string.ai_search_ready_message
    is AiSearchSetup.Downloading -> Res.string.ai_search_downloading_message
    is AiSearchSetup.NeedsDownload -> when (problem) {
        null -> Res.string.ai_search_download_message
        AiSearchProblem.NoSpace -> Res.string.ai_search_problem_no_space
        else -> Res.string.ai_search_problem_download
    }
}
