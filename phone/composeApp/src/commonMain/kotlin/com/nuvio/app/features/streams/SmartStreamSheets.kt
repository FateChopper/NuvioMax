package com.nuvio.app.features.streams

import com.nuvio.app.core.ui.chosenFill
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

private fun <T> Set<T>.toggle(value: T): Set<T> = if (value in this) this - value else this + value

@Composable
internal fun SmartSortSheet(state: SmartStreamsState, onDismiss: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    SmartSheet(onDismiss = onDismiss) { close ->
        SheetTitle(stringResource(Res.string.smart_streams_sort_title))
        GroupCard {
            SmartSortMode.entries.forEachIndexed { index, mode ->
                if (index > 0) GroupDivider()
                val isSelected = mode == state.settings.sortMode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 62.dp)
                        .sinks()
                        .chosenFill(isSelected, colors.accent.copy(alpha = 0.12f))
                        .clickable {
                            SmartStreamSettingsRepository.update { it.copy(sortMode = mode) }
                            close()
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = smartSortTitle(mode),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                        )
                        Text(text = smartSortDescription(mode), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                    }
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .border(2.dp, if (isSelected) colors.accent else colors.borderStrong, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(colors.accent))
                        }
                    }
                }
            }
        }
        GroupCard {
            SwitchRow(
                title = stringResource(Res.string.smart_streams_remember),
                subtitle = stringResource(Res.string.smart_streams_remember_description),
                checked = state.settings.rememberChoices,
                onCheckedChange = { checked -> SmartStreamSettingsRepository.update { it.copy(rememberChoices = checked) } },
            )
        }
    }
}

@Composable
internal fun SmartFiltersSheet(state: SmartStreamsState, onDismiss: () -> Unit) {
    val labels = rememberSmartLabels()
    val filters = state.settings.filters
    SmartSheet(onDismiss = onDismiss) { close ->
        SheetTitle(stringResource(Res.string.smart_streams_filters))
        SmartFilterSections(filters = filters, labels = labels)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                text = stringResource(Res.string.smart_streams_reset),
                onClick = { updateSmartFilters { SmartStreamFilters() } },
                modifier = Modifier.weight(1f),
            )
            PrimaryButton(
                text = stringResource(Res.string.smart_streams_show_count, state.result?.shownCount ?: 0),
                onClick = close,
                modifier = Modifier.weight(2f),
            )
        }
    }
}

@Composable
private fun SmartFilterSections(filters: SmartStreamFilters, labels: SmartLabels) {
    ChipSection(
        title = stringResource(Res.string.smart_streams_section_resolution),
        options = SmartResolution.entries.reversed(),
        selected = filters.resolutions,
        label = { it.label },
        onToggle = { value -> updateSmartFilters { it.copy(resolutions = it.resolutions.toggle(value)) } },
    )
    ChipSection(
        title = stringResource(Res.string.smart_streams_section_hdr),
        options = SmartHdrFilter.entries,
        selected = filters.hdr,
        label = { it.label },
        onToggle = { value -> updateSmartFilters { it.copy(hdr = it.hdr.toggle(value)) } },
    )
    ChipSection(
        title = stringResource(Res.string.smart_streams_section_video),
        options = listOf(SmartCodec.HEVC, SmartCodec.H264, SmartCodec.AV1),
        selected = filters.codecs,
        label = { labels.codec(it) },
        onToggle = { value -> updateSmartFilters { it.copy(codecs = it.codecs.toggle(value)) } },
    )
    ChipSection(
        title = stringResource(Res.string.smart_streams_section_audio),
        options = SmartAudio.entries,
        selected = filters.audio,
        label = { labels.audio(it) },
        onToggle = { value -> updateSmartFilters { it.copy(audio = it.audio.toggle(value)) } },
    )
    ChipSection(
        title = stringResource(Res.string.smart_streams_section_source),
        options = listOf(SmartSource.REMUX, SmartSource.BLURAY, SmartSource.WEBDL, SmartSource.WEBRIP),
        selected = filters.sources,
        label = { it.label },
        onToggle = { value -> updateSmartFilters { it.copy(sources = it.sources.toggle(value)) } },
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(Res.string.smart_streams_section_file_size))
        Segmented(
            options = listOf<Int?>(null, 5, 10, 20, 30),
            selected = filters.maxSizeGb,
            label = { gb -> if (gb == null) labels.sizeAny else labels.sizeUnder(gb) },
            onSelect = { gb -> updateSmartFilters { it.copy(maxSizeGb = gb) } },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    GroupCard {
        SwitchRow(
            title = stringResource(Res.string.smart_streams_instant_only),
            subtitle = stringResource(Res.string.smart_streams_instant_only_description),
            checked = filters.instantOnly,
            onCheckedChange = { checked -> updateSmartFilters { it.copy(instantOnly = checked) } },
        )
        GroupDivider()
        SwitchRow(
            title = stringResource(Res.string.smart_streams_hide_low_quality),
            subtitle = stringResource(Res.string.smart_streams_hide_low_quality_description),
            checked = filters.hideLowQuality,
            onCheckedChange = { checked -> updateSmartFilters { it.copy(hideLowQuality = checked) } },
        )
    }
}

@Composable
internal fun SmartBestSheet(
    state: SmartStreamsState,
    best: SmartPick,
    onPlay: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    val device = state.device ?: return
    val labels = rememberSmartLabels()
    SmartSheet(onDismiss = onDismiss) { close ->
        val streamName = listOfNotNull(best.stream.addonName, best.stream.streamLabel.takeIf { it.isNotBlank() })
            .joinToString(" · ")
        SheetTitle(stringResource(Res.string.smart_streams_best_title), streamName)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel(stringResource(Res.string.smart_streams_this_device))
            GroupCard {
                InfoRow(stringResource(Res.string.smart_streams_screen), smartScreenLabel(device))
                GroupDivider()
                InfoRow(stringResource(Res.string.smart_streams_smooth_video), smartVideoLabel(device))
                GroupDivider()
                InfoRow(stringResource(Res.string.smart_streams_memory), device.memoryLabel)
                GroupDivider()
                InfoRow(stringResource(Res.string.smart_streams_connection), smartConnectionLabel(device.onWifi))
            }
        }

        if (best.reasons.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(Res.string.smart_streams_why))
                GroupCard {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        best.reasons.forEach { reason ->
                            Row(
                                modifier = Modifier.heightIn(min = 40.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(text = smartReasonText(reason), style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                            }
                        }
                    }
                }
            }
        }

        GroupCard {
            SettingSegmentRow(title = stringResource(Res.string.smart_streams_highest_resolution)) {
                Segmented(
                    options = SmartResolutionLimit.entries,
                    selected = state.settings.resolutionLimit,
                    label = { labels.limit(it) },
                    onSelect = { value -> SmartStreamSettingsRepository.update { it.copy(resolutionLimit = value) } },
                    modifier = Modifier.width(180.dp),
                )
            }
            GroupDivider()
            SettingSegmentRow(title = stringResource(Res.string.smart_streams_on_mobile_data)) {
                Segmented(
                    options = SmartMobileData.entries,
                    selected = state.settings.mobileData,
                    label = { labels.mobile(it) },
                    onSelect = { value -> SmartStreamSettingsRepository.update { it.copy(mobileData = value) } },
                    modifier = Modifier.width(180.dp),
                )
            }
        }

        PrimaryButton(
            text = stringResource(Res.string.smart_streams_play_this),
            icon = true,
            onClick = {
                close()
                onPlay()
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
