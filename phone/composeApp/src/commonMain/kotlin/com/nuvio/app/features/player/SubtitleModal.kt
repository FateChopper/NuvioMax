package com.nuvio.app.features.player

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.fadesInWith
import com.nuvio.app.foldable.motion.ComesAndGoes
import com.nuvio.app.foldable.motion.fadingColor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.nuvio.app.features.autosync.AutoSyncStatusIndicator
import com.nuvio.app.features.autosync.AutoSyncedChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.foldable.fadeLazyListEdges
import com.nuvio.app.foldable.fadingVerticalScroll
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.addon_title
import nuvio.composeapp.generated.resources.compose_player_built_in
import nuvio.composeapp.generated.resources.compose_player_no_subtitles_found
import nuvio.composeapp.generated.resources.compose_player_languages
import nuvio.composeapp.generated.resources.compose_player_none
import nuvio.composeapp.generated.resources.compose_player_style
import nuvio.composeapp.generated.resources.compose_player_subtitle_delay
import nuvio.composeapp.generated.resources.compose_player_subtitles
import nuvio.composeapp.generated.resources.settings_playback_option_forced
import nuvio.composeapp.generated.resources.subtitle_from_file
import nuvio.composeapp.generated.resources.subtitle_language_unknown
import nuvio.composeapp.generated.resources.subtitle_translation_description
import nuvio.composeapp.generated.resources.subtitle_translation_downloading
import nuvio.composeapp.generated.resources.subtitle_translation_failed
import nuvio.composeapp.generated.resources.subtitle_translation_no_download
import nuvio.composeapp.generated.resources.subtitle_translation_no_source
import nuvio.composeapp.generated.resources.subtitle_translation_source
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.flow.first

@Composable
fun SubtitleModal(
    visible: Boolean,
    subtitleTracks: List<SubtitleTrack>,
    selectedSubtitleIndex: Int,
    addonSubtitles: List<AddonSubtitle>,
    selectedAddonSubtitleId: String?,
    isLoadingAddonSubtitles: Boolean,
    preferredSubtitleLanguage: String,
    secondaryPreferredSubtitleLanguage: String?,
    subtitleStyle: SubtitleStyleState,
    subtitleDelayMs: Int,
    selectedAddonSubtitle: AddonSubtitle?,
    subtitleAutoSyncState: SubtitleAutoSyncUiState,
    onBuiltInTrackSelected: (Int) -> Unit,
    onAddonSubtitleSelected: (AddonSubtitle) -> Unit,
    onAddonSubtitleLongPress: (AddonSubtitle) -> Unit,
    onStyleChanged: (SubtitleStyleState) -> Unit,
    onSubtitleDelayChanged: (Int) -> Unit,
    onSubtitleDelayReset: () -> Unit,
    onAutoSyncCapture: () -> Unit,
    onAutoSyncCueSelected: (SubtitleSyncCue) -> Unit,
    onAutoSyncReload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    supportsAssStyleCustomization: Boolean = false,
    onOpenFile: (() -> Unit)? = null,
) {
    val effectiveSelectedAddonSubtitle = selectedAddonSubtitle
        ?: addonSubtitles.findSelectedAddon(selectedAddonSubtitleId)
    val playbackLanguageKey = selectedSubtitleLanguageKey(
        subtitleTracks = subtitleTracks,
        selectedSubtitleIndex = selectedSubtitleIndex,
        selectedAddonSubtitle = effectiveSelectedAddonSubtitle,
    )
    val playbackOptionId = selectedSubtitleOptionId(
        subtitleTracks = subtitleTracks,
        selectedSubtitleIndex = selectedSubtitleIndex,
        selectedAddonSubtitle = effectiveSelectedAddonSubtitle,
    )
    val preferredLanguages = remember(preferredSubtitleLanguage, secondaryPreferredSubtitleLanguage) {
        preferredSubtitleTargets(preferredSubtitleLanguage, secondaryPreferredSubtitleLanguage)
    }
    val filtersToPreferredLanguages = subtitleStyle.showOnlyPreferredLanguages && preferredLanguages.isNotEmpty()
    val subtitleStructureKey = subtitleTracksStructureKey(subtitleTracks)
    val addonStructureKey = addonSubtitlesStructureKey(addonSubtitles)
    val languageItems = remember(
        subtitleStructureKey,
        addonStructureKey,
        preferredLanguages,
        filtersToPreferredLanguages,
        playbackLanguageKey,
    ) {
        buildSubtitleLanguageItems(
            subtitleTracks = subtitleTracks,
            addonSubtitles = addonSubtitles,
            preferredLanguages = preferredLanguages,
            showOnlyPreferredLanguages = filtersToPreferredLanguages,
            selectedLanguageKey = playbackLanguageKey,
        )
    }
    var activeLanguageKey by remember(visible) {
        mutableStateOf(
            playbackLanguageKey.takeIf { key -> languageItems.any { it.key == key } }
                ?: languageItems.firstOrNull { it.key != SubtitleOffLanguageKey }?.key
                ?: SubtitleOffLanguageKey,
        )
    }
    var pendingOptionId by remember(visible) { mutableStateOf<String?>(playbackOptionId) }
    val options = remember(activeLanguageKey, subtitleStructureKey, addonStructureKey) {
        buildSubtitleSelectionOptions(activeLanguageKey, subtitleTracks, addonSubtitles)
    }
    val keyedOptions = remember(options) { options.withDuplicateSafeLazyKeys { it.id } }
    val selectedOptionId = pendingOptionId ?: playbackOptionId
    val languageListState = rememberLazyListState()
    val optionsListState = rememberLazyListState()
    val styleVisible = activeLanguageKey != SubtitleOffLanguageKey &&
        selectedOptionId != null && options.any { it.id == selectedOptionId }

    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        val languageIndex = languageItems.indexOfFirst { it.key == activeLanguageKey }
        if (languageIndex >= 0) {
            languageListState.scrollItemIntoViewIfNeeded(languageIndex)
        }
        val optionId = selectedOptionId ?: return@LaunchedEffect
        val optionIndex = options.indexOfFirst { it.id == optionId }
        if (optionIndex >= 0) {
            optionsListState.scrollItemIntoViewIfNeeded(optionIndex)
        }
    }

    LaunchedEffect(languageItems) {
        if (languageItems.none { it.key == activeLanguageKey }) {
            activeLanguageKey = playbackLanguageKey.takeIf { key -> languageItems.any { it.key == key } }
                ?: languageItems.firstOrNull { it.key != SubtitleOffLanguageKey }?.key
                ?: SubtitleOffLanguageKey
        }
    }

    LaunchedEffect(playbackLanguageKey, playbackOptionId) {
        if (playbackOptionId != null || playbackLanguageKey == SubtitleOffLanguageKey) {
            activeLanguageKey = playbackLanguageKey
            pendingOptionId = playbackOptionId
        }
    }

    // Bent, the panel has its pane to itself, so it runs down to the bottom inset instead of clearing the timeline.
    val bent = LocalFold.current != null || bookPostureOrNull() != null
    val bottomPadding = if (bent) {
        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    } else {
        76.dp
    }
    val listRowHeight = with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() } +
        SubtitleListRowVerticalPadding * 2 + SubtitleListRowGap

    PlayerOverlayScaffold(
        visible = visible,
        onDismiss = onDismiss,
        modifier = modifier,
        contentPadding = PaddingValues(
            start = SubtitlePanelSidePadding,
            end = SubtitlePanelSidePadding,
            top = 36.dp,
            bottom = bottomPadding,
        ),
        atTop = true,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val railMaxHeight = (maxHeight - 72.dp).coerceAtLeast(120.dp)
            val layout = subtitleColumnsLayout(maxWidth + SubtitlePanelSidePadding * 2)
            val stacked = layout == SubtitleColumnsLayout.STACKED
            val listMaxHeight = subtitleListMaxHeight(layout, railMaxHeight, listRowHeight)
            val styleRailWidth = subtitleStyleRailWidth(layout, maxWidth)

            Column(
                modifier = Modifier.align(Alignment.TopStart),
                verticalArrangement = Arrangement.Top,
            ) {
                // With Style below the lists, a short window shows only the Style rail's title. So the delay, the most
                // used Style control, moves up beside the panel's title, in view without scrolling, and ends
                // clear of the player's lock. There the title is smaller and the delay's label sits under it,
                // so the label gets all the width left of the stepper and reads on one line in every locale.
                val delayBesideTitle = layout == SubtitleColumnsLayout.STYLE_BELOW
                Row(
                    modifier = if (delayBesideTitle) Modifier.padding(end = LockClearance) else Modifier,
                    horizontalArrangement = Arrangement.spacedBy(if (delayBesideTitle) 16.dp else 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.padding(bottom = 12.dp).weight(1f, fill = false)) {
                        Text(
                            text = stringResource(Res.string.compose_player_subtitles),
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (delayBesideTitle) {
                            AnimatedVisibility(visible = styleVisible, enter = fadeIn(), exit = fadeOut()) {
                                Text(
                                    text = stringResource(Res.string.compose_player_subtitle_delay),
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (delayBesideTitle) {
                        AnimatedVisibility(visible = styleVisible, enter = fadeIn(), exit = fadeOut()) {
                            Row(
                                modifier = Modifier.padding(bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SubtitleDelayControls(subtitleDelayMs, onSubtitleDelayChanged, onSubtitleDelayReset)
                            }
                        }
                    }
                }

                SubtitleColumns(layout = layout, style = {
                    AnimatedVisibility(
                        visible = styleVisible,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        SubtitleRail(
                            title = stringResource(Res.string.compose_player_style),
                            width = styleRailWidth,
                            stacked = stacked,
                        ) {
                            // Out of the row, the panel's column scrolls the style controls with the rest.
                            Column(
                                modifier = if (layout == SubtitleColumnsLayout.ROW) {
                                    Modifier.heightIn(max = railMaxHeight).fadingVerticalScroll()
                                } else {
                                    Modifier
                                },
                            ) {
                                SubtitleStylePanel(
                                    style = subtitleStyle,
                                    subtitleDelayMs = subtitleDelayMs,
                                    // A translation has no lines of its own to sync by.
                                    selectedAddonSubtitle = effectiveSelectedAddonSubtitle?.takeUnless { it.isTranslation },
                                    subtitleAutoSyncState = subtitleAutoSyncState,
                                    isCompact = railMaxHeight < 420.dp,
                                    showHeader = false,
                                    supportsAssStyleCustomization = supportsAssStyleCustomization,
                                    showDelay = !delayBesideTitle,
                                    onStyleChanged = onStyleChanged,
                                    onSubtitleDelayChanged = onSubtitleDelayChanged,
                                    onSubtitleDelayReset = onSubtitleDelayReset,
                                    onAutoSyncCapture = onAutoSyncCapture,
                                    onAutoSyncCueSelected = onAutoSyncCueSelected,
                                    onAutoSyncReload = onAutoSyncReload,
                                )
                            }
                        }
                    }
                }) {
                    SubtitleRail(
                        title = stringResource(Res.string.compose_player_languages),
                        width = LanguageRailWidth,
                        stacked = stacked,
                        action = onOpenFile?.let { { SubtitleOpenFileAction(it) } },
                    ) {
                        LazyColumn(
                            state = languageListState,
                            modifier = Modifier.heightIn(max = listMaxHeight).fadeLazyListEdges(languageListState),
                            verticalArrangement = Arrangement.spacedBy(SubtitleListRowGap),
                            contentPadding = PaddingValues(vertical = SubtitleListPadding),
                        ) {
                            items(languageItems, key = { it.key }) { item ->
                                SubtitleLanguageRow(
                                    item = item,
                                    selected = item.key == activeLanguageKey,
                                    onClick = {
                                        activeLanguageKey = item.key
                                        val availableOptions = buildSubtitleSelectionOptions(
                                            item.key,
                                            subtitleTracks,
                                            addonSubtitles,
                                        )
                                        pendingOptionId = playbackOptionId?.takeIf { id ->
                                            availableOptions.any { it.id == id }
                                        }
                                        if (item.key == SubtitleOffLanguageKey) {
                                            onBuiltInTrackSelected(-1)
                                        }
                                    },
                                )
                            }
                        }
                    }

                    SubtitleRail(
                        title = stringResource(Res.string.compose_player_subtitles),
                        width = OptionRailWidth,
                        stacked = stacked,
                    ) {
                        Column(Modifier.fadesInWith(Triple(activeLanguageKey, options.isEmpty(), isLoadingAddonSubtitles && options.isEmpty()))) { when {
                            options.isEmpty() -> {
                                when (
                                    subtitleOptionsRailEmptyContent(
                                        selectedLanguageKey = activeLanguageKey,
                                        hasAvailableLanguages = languageItems.size > 1,
                                        isLoadingAddonSubtitles = isLoadingAddonSubtitles,
                                    )
                                ) {
                                    SubtitleOptionsRailEmptyContent.NONE -> {
                                        SubtitleRailEmptyState(
                                            text = stringResource(Res.string.compose_player_none),
                                        )
                                    }

                                    SubtitleOptionsRailEmptyContent.LOADING -> {
                                        PlayerModalLoading(modifier = Modifier.padding(vertical = 24.dp))
                                    }

                                    SubtitleOptionsRailEmptyContent.NO_SUBTITLES -> {
                                        SubtitleRailEmptyState(
                                            text = stringResource(Res.string.compose_player_no_subtitles_found),
                                        )
                                    }
                                }
                            }

                            else -> {
                                LazyColumn(
                                    state = optionsListState,
                                    modifier = Modifier.heightIn(max = listMaxHeight).fadeLazyListEdges(optionsListState),
                                    verticalArrangement = Arrangement.spacedBy(SubtitleListRowGap),
                                    contentPadding = PaddingValues(vertical = SubtitleListPadding),
                                ) {
                                    items(keyedOptions, key = { it.lazyKey }) { keyedOption ->
                                        val option = keyedOption.value
                                        SubtitleOptionRow(
                                            option = option,
                                            selected = option.id == selectedOptionId,
                                            onLongClick = (option as? SubtitleSelectionOption.Addon)
                                                ?.takeIf { option.id == selectedOptionId }
                                                ?.let { addon -> { onAddonSubtitleLongPress(addon.subtitle) } },
                                            onClick = {
                                                pendingOptionId = option.id
                                                when (option) {
                                                    is SubtitleSelectionOption.BuiltIn -> {
                                                        onBuiltInTrackSelected(option.track.index)
                                                    }

                                                    is SubtitleSelectionOption.Addon -> {
                                                        onAddonSubtitleSelected(option.subtitle)
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        } }
                    }

                }
            }

            AutoSyncStatusIndicator(
                subtitleUrl = effectiveSelectedAddonSubtitle?.url,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(y = if (bent) 0.dp else 40.dp),
            )
        }
    }
}

@Composable
private fun SubtitleRail(
    title: String,
    width: Dp,
    stacked: Boolean,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = MaterialTheme.nuvio

    Column(
        modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.width(width),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Top-aligned, so a rail with an action keeps its title level with the rails beside it. The title is measured
        // first and the action gets what is left, end-aligned, so a long localised action never cuts the title.
        // The box fills the rest: a weight with fill = false would leave the pill beside the title.
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = title,
                color = tokens.colors.textMuted,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (action != null) {
                Box(Modifier.weight(1f).padding(start = 8.dp), contentAlignment = Alignment.TopEnd) { action() }
            }
        }
        content()
    }
}

@Composable
private fun SubtitleLanguageRow(
    item: SubtitleLanguageItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val label = when (item.key) {
        SubtitleOffLanguageKey -> stringResource(Res.string.compose_player_none)
        SubtitleUnknownLanguageKey -> stringResource(Res.string.subtitle_language_unknown)
        else -> languageLabelForCode(item.key)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(fadingColor(tokens.colors.accent.copy(alpha = if (selected) 1f else 0f)))
            .clickableIncludingFlingStop(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = SubtitleListRowVerticalPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f, fill = false),
            color = fadingColor(if (selected) tokens.colors.onAccent else Color.White),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.count > 0) {
            Text(
                text = if (item.isTranslated) {
                    stringResource(Res.string.subtitle_translation_source)
                } else {
                    item.count.toString()
                },
                modifier = Modifier
                    .padding(start = 6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        fadingColor(if (selected) Color.White.copy(alpha = 0.18f) else tokens.colors.accent.copy(alpha = 0.85f)),
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                color = tokens.colors.onAccent,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun SubtitleOptionRow(
    option: SubtitleSelectionOption,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val sourceLabel: String
    val title: String
    val metadata: String?
    val formatBadge: SubtitleFormatBadge?

    when (option) {
        is SubtitleSelectionOption.BuiltIn -> {
            formatBadge = option.track.formatBadge
            sourceLabel = stringResource(Res.string.compose_player_built_in)
            title = localizedTrackDisplayName(
                option.track.label,
                option.track.language,
                option.track.index,
            )
            metadata = if (option.track.isForced) {
                stringResource(Res.string.settings_playback_option_forced)
            } else {
                null
            }
        }

        is SubtitleSelectionOption.Addon -> {
            formatBadge = option.subtitle.formatBadge
            val isTranslation = option.subtitle.isTranslation
            sourceLabel = when (option.subtitle.addonName) {
                null -> stringResource(Res.string.addon_title)
                SubtitleFileSource -> stringResource(Res.string.subtitle_from_file)
                else -> if (isTranslation) stringResource(Res.string.subtitle_translation_source) else option.subtitle.addonName
            }
            title = option.subtitle.title ?: languageLabelForCode(option.subtitle.language)
            metadata = if (isTranslation) {
                val status by SubtitleTranslation.status.collectAsState()
                when (val now = status.takeIf { selected }) {
                    is SubtitleTranslation.Status.Downloading ->
                        stringResource(Res.string.subtitle_translation_downloading, now.percent)
                    SubtitleTranslation.Status.NoSource -> stringResource(Res.string.subtitle_translation_no_source)
                    SubtitleTranslation.Status.NoDownload -> stringResource(Res.string.subtitle_translation_no_download)
                    SubtitleTranslation.Status.Failed -> stringResource(Res.string.subtitle_translation_failed)
                    SubtitleTranslation.Status.Working, null -> stringResource(Res.string.subtitle_translation_description)
                }
            } else {
                (option.subtitle.label ?: option.subtitle.display).takeIf { it.isNotBlank() && it != title }
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(fadingColor(tokens.colors.accent.copy(alpha = if (selected) 1f else 0f)))
            .clickableIncludingFlingStop(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SubtitleSourceChip(
                    label = sourceLabel,
                    selected = selected,
                    modifier = Modifier.weight(1f, fill = false),
                )
                (option as? SubtitleSelectionOption.Addon)?.let {
                    AutoSyncedChip(it.subtitle.url, selected) // AutoSync hook
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f, fill = false),
                    color = fadingColor(if (selected) tokens.colors.onAccent else Color.White),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                formatBadge?.let {
                    SubtitleFormatChip(label = it.label, selected = selected)
                }
            }
            metadata?.let {
                Text(
                    text = it,
                    color = fadingColor(if (selected) tokens.colors.onAccent.copy(alpha = 0.72f) else tokens.colors.textMuted),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ComesAndGoes(Unit.takeIf { selected }, Modifier.padding(start = 8.dp)) {
            Icon(Icons.Rounded.Check, contentDescription = null, Modifier.size(20.dp), tint = tokens.colors.onAccent)
        }
    }
}

@Composable
private fun SubtitleSourceChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val shape = RoundedCornerShape(999.dp)

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                fadingColor(if (selected) tokens.colors.onAccent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.08f)),
            )
            .then(
                if (selected) {
                    Modifier.border(1.dp, tokens.colors.onAccent.copy(alpha = 0.22f), shape)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = fadingColor(if (selected) tokens.colors.onAccent.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.78f)),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SubtitleFormatChip(
    label: String,
    selected: Boolean,
) {
    val tokens = MaterialTheme.nuvio

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                fadingColor(if (selected) tokens.colors.onAccent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.08f)),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = fadingColor(if (selected) tokens.colors.onAccent.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.78f)),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun SubtitleRailEmptyState(text: String) {
    Text(
        text = text,
        color = MaterialTheme.nuvio.colors.textMuted,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 10.dp),
    )
}

/** After the list's first layout, brings [targetIndex] to the top as a whole row unless it is already wholly in view. */
private suspend fun LazyListState.scrollItemIntoViewIfNeeded(targetIndex: Int) {
    snapshotFlow { layoutInfo.totalItemsCount }.first { it > 0 }
    val layout = layoutInfo
    val item = layout.visibleItemsInfo.firstOrNull { it.index == targetIndex }
    if (item != null && item.offset >= layout.viewportStartOffset && item.offset + item.size <= layout.viewportEndOffset) {
        return
    }
    scrollToItem(targetIndex)
}
