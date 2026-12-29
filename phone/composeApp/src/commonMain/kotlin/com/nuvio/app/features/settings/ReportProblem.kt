package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.auth.currentDeviceClientMetadata
import com.nuvio.app.core.build.AppVersionConfig
import com.nuvio.app.core.crash.crashRecord
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import io.ktor.http.encodeURLParameter
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.about_crash_report_description
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.report_problem_add_crash
import nuvio.composeapp.generated.resources.report_problem_notice
import nuvio.composeapp.generated.resources.report_problem_open
import nuvio.composeapp.generated.resources.report_problem_title
import org.jetbrains.compose.resources.stringResource

/** The form that all NUVIO MAX apps fill in, in `.github/ISSUE_TEMPLATE/problem.yml` of that repository. */
private const val ReportForm = "https://github.com/FateChopper/NuvioMax/issues/new?template=problem.yml"

/** GitHub refuses addresses that are much longer. */
private const val LongestCrash = 3_000

/** The form's address with what the app knows filled in. [crash] is only there when the user wants it to be. */
internal fun reportProblemUrl(version: String, system: String, crash: String?): String =
    listOf("version" to version, "system" to system, "crash" to crash?.take(LongestCrash))
        .filterNot { it.second.isNullOrBlank() }
        .joinToString("", prefix = ReportForm) { (name, value) -> "&$name=${value.orEmpty().encodeURLParameter()}" }

/** Says that a report is public before the browser opens the form, where the user can still change all of it. */
@Composable
internal fun ReportProblemDialog(isTablet: Boolean, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    var addsCrash by rememberSaveable { mutableStateOf(false) }
    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.report_problem_title),
        message = stringResource(Res.string.report_problem_notice),
    ) {
        val record = crashRecord?.takeUnless { it.isEmpty }
        if (record != null) {
            SettingsSwitchRow(
                title = stringResource(Res.string.report_problem_add_crash),
                description = stringResource(Res.string.about_crash_report_description),
                checked = addsCrash,
                isTablet = isTablet,
                horizontalPadding = 0.dp,
                onCheckedChange = { addsCrash = it },
            )
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(
                text = stringResource(Res.string.report_problem_open),
                style = DialogButtonStyle.Primary,
                onClick = {
                    val device = currentDeviceClientMetadata()
                    val url = reportProblemUrl(
                        version = "${AppVersionConfig.VERSION_NAME} (${AppVersionConfig.VERSION_CODE})",
                        system = "${device.deviceName}, ${device.platform}",
                        crash = if (addsCrash) record?.latest() else null,
                    )
                    // A device without a browser throws.
                    runCatching { uriHandler.openUri(url) }
                    onDismiss()
                },
            )
        }
    }
}
