package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.core.ui.NuvioToastController
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.subtitle_translation_downloading_toast
import nuvio.composeapp.generated.resources.subtitle_translation_failed
import nuvio.composeapp.generated.resources.subtitle_translation_no_download
import nuvio.composeapp.generated.resources.subtitle_translation_no_source
import org.jetbrains.compose.resources.getString

/** The subtitles of the title, and translations for the languages it has none in. */
@Composable
internal fun PlayerScreenRuntime.subtitlesToChooseFrom(): List<AddonSubtitle> {
    val visible = visibleAddonSubtitles
    val controller = playerController.asA<TranslatingPlayerController>()
    if (!showSubtitleModal || controller == null || serverSubtitleTracks.isNotEmpty()) return visible
    val preferred = preferredSubtitleTargetsForSettings(playerSettingsUiState)
    val translations = remember(controller, subtitleTracks, addonSubtitles, preferred) {
        SubtitleTranslation.missing(subtitleTracks, addonSubtitles, preferred).filter { controller.canTranslateTo(it.language) }
    }
    return visible + translations
}

/** Translates the preferred language when a title doesn't have it, and says why when a translation doesn't come. */
@Composable
internal fun PlayerScreenRuntime.BindSubtitleTranslationEffects() {
    val isAutomatic by SubtitleTranslation.isAutomatic.collectAsState()
    val preferred = preferredSubtitleTargetsForSettings(playerSettingsUiState).firstOrNull()
    LaunchedEffect(
        playerController, isAutomatic, preferred, stillSnapshot.isLoading, hasScannedTextTracksOnce, isLoadingAddonSubtitles,
        addonSubtitles, subtitleTracks,
    ) {
        val controller = playerController.asA<TranslatingPlayerController>() ?: return@LaunchedEffect
        if (!isAutomatic || preferred == null || stillSnapshot.isLoading || isLoadingAddonSubtitles) return@LaunchedEffect
        if (isUserExplicitSubtitleSelection || !hasScannedTextTracksOnce) return@LaunchedEffect
        val translation = SubtitleTranslation.missing(subtitleTracks, addonSubtitles, listOf(preferred))
            .firstOrNull { it.language == preferred } ?: return@LaunchedEffect
        if (!controller.canTranslateTo(translation.language, withoutAsking = true)) return@LaunchedEffect
        // Once it is in the list, it is chosen like any subtitle in the preferred language that comes in late.
        list(translation)
        refreshTracks()
    }

    val chosen = SubtitleTranslation.languageOf(selectedAddonSubtitle?.url)
    LaunchedEffect(playerController) {
        // A player that takes over, such as one with other video effects, starts without the translation.
        if (chosen != null) playerController?.setSubtitleUri(SubtitleTranslation.subtitle(chosen).url)
    }
    val status by SubtitleTranslation.status.collectAsState()
    LaunchedEffect(chosen, status?.let { it::class }) {
        if (chosen == null) return@LaunchedEffect
        val message = when (status) {
            is SubtitleTranslation.Status.Downloading ->
                getString(Res.string.subtitle_translation_downloading_toast, getLanguageLabelForCode(chosen))
            SubtitleTranslation.Status.NoSource -> getString(Res.string.subtitle_translation_no_source)
            SubtitleTranslation.Status.NoDownload -> getString(Res.string.subtitle_translation_no_download)
            SubtitleTranslation.Status.Failed -> getString(Res.string.subtitle_translation_failed)
            SubtitleTranslation.Status.Working, null -> return@LaunchedEffect
        }
        NuvioToastController.show(message, durationMillis = 4_000L)
    }
}

/** The user picked a translation. It lasts as long as the title, because another one may have the language itself. */
internal fun PlayerScreenRuntime.selectTranslation(subtitle: AddonSubtitle) {
    list(subtitle)
    selectSubtitleFile(subtitle)
}

private fun PlayerScreenRuntime.list(translation: AddonSubtitle) {
    if (translation in addonSubtitles) return
    translatedSubtitles += translation
    addonSubtitles = listOf(translation) + addonSubtitles
}
