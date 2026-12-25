package com.nuvio.app.features.streams

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.backdropControlColor
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.withContext

/** The stream list as it is shown, and the choices behind it. */
@Stable
internal class SmartStreamsState(
    val settings: SmartStreamSettings,
    /** Null until it has been read. */
    val device: SmartDeviceProfile?,
    private val searchText: MutableState<String>,
    result: State<SmartStreamsResult?>,
) {
    /** Null until the first streams have been read. */
    val result: SmartStreamsResult? by result
    var query: String by searchText
}

/** The title whose streams [StreamList] shows. */
internal val LocalStreamTitleFacts = compositionLocalOf { StreamTitleFacts() }

private const val LoadingDebounceMs = 150L

@Composable
internal fun rememberSmartStreams(uiState: StreamsUiState, debridEnabled: Boolean): SmartStreamsState {
    val settings = SmartStreamSettingsRepository.value.collect()
    val pinned = PinnedStreamSources.value.collect()
    val title = LocalStreamTitleFacts.current
    val searchText = rememberSaveable { mutableStateOf("") }
    // Read again when the device folds, since the cover and the inner screen differ.
    val windowSize = LocalWindowInfo.current.containerSize
    val device by produceState<SmartDeviceProfile?>(null, windowSize) {
        value = withContext(SmartStreamRanking.dispatcher) { currentSmartDeviceProfile() }
    }
    DisposableEffect(Unit) {
        onDispose { SmartStreamSettingsRepository.onStreamsScreenClosed() }
    }
    val result = remember { mutableStateOf<SmartStreamsResult?>(null) }
    LaunchedEffect(uiState, settings, pinned, title, device, debridEnabled, searchText.value) {
        val profile = device ?: return@LaunchedEffect
        if (uiState.isAnyLoading && result.value != null) delay(LoadingDebounceMs)
        result.value = withContext(SmartStreamRanking.dispatcher) {
            SmartStreamRanking.compute(uiState, settings, searchText.value, pinned, title, profile, debridEnabled)
        }
    }
    return remember(settings, device) { SmartStreamsState(settings, device, searchText, result) }
}

private fun updateFilters(transform: (SmartStreamFilters) -> SmartStreamFilters) {
    SmartStreamSettingsRepository.update { it.copy(filters = transform(it.filters)) }
}

private fun <T> Set<T>.toggle(value: T): Set<T> = if (value in this) this - value else this + value

/** "Play best for this device", and the row that sorts, filters and searches the streams. */
@Composable
internal fun SmartStreamControls(state: SmartStreamsState, onPlay: (StreamItem) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.nuvio.colors
    var sheet by remember { mutableStateOf<SmartSheetKind?>(null) }
    var searching by rememberSaveable { mutableStateOf(state.query.isNotEmpty()) }
    val result = state.result
    val filters = state.settings.filters

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        result?.best?.let { best ->
            PlayBestButton(best, onPlay = { onPlay(best.stream) }, onExplain = { sheet = SmartSheetKind.Best })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmartBarButton(
                icon = Icons.Rounded.SwapVert,
                label = smartSortTitle(state.settings.sortMode),
                onClick = { sheet = SmartSheetKind.Sort },
                modifier = Modifier.weight(1f),
            )
            SmartBarButton(
                icon = Icons.Rounded.Tune,
                label = stringResource(Res.string.smart_streams_filters),
                count = filters.activeCount,
                onClick = { sheet = SmartSheetKind.Filters },
                modifier = Modifier.weight(1f),
            )
            SmartBarButton(
                icon = if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                contentDescription = stringResource(
                    if (searching) Res.string.smart_streams_search_close else Res.string.smart_streams_search,
                ),
                onClick = {
                    searching = !searching
                    if (!searching) state.query = ""
                },
                modifier = Modifier.width(48.dp),
            )
        }
        if (searching) {
            NuvioInputField(
                value = state.query,
                onValueChange = { state.query = it },
                placeholder = stringResource(Res.string.smart_streams_search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ActiveFilterChips(filters)
        if (result != null && result.shownCount < result.totalCount) {
            Text(
                text = stringResource(Res.string.smart_streams_count, result.shownCount, result.totalCount),
                style = MaterialTheme.typography.labelMedium,
                color = colors.textMuted,
            )
        }
    }

    when (sheet) {
        SmartSheetKind.Sort -> SmartSortSheet(state = state, onDismiss = { sheet = null })
        SmartSheetKind.Filters -> SmartFiltersSheet(state = state, onDismiss = { sheet = null })
        SmartSheetKind.Best -> result?.best?.let { best ->
            SmartBestSheet(state = state, best = best, onPlay = { onPlay(best.stream) }, onDismiss = { sheet = null })
        }
        null -> Unit
    }
}

private enum class SmartSheetKind { Sort, Filters, Best }

@Composable
private fun PlayBestButton(best: SmartPick, onPlay: () -> Unit, onExplain: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.accent)
            .clickable(role = Role.Button, onClick = onPlay)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = colors.onAccent)
        Column(modifier = Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(
                text = stringResource(Res.string.smart_streams_play_best),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.onAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = best.info.summary(stringResource(Res.string.smart_streams_instant)).ifBlank { best.stream.addonName },
                style = MaterialTheme.typography.labelMedium,
                color = colors.onAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onExplain) {
            Icon(
                Icons.Rounded.Info,
                contentDescription = stringResource(Res.string.smart_streams_why_best),
                tint = colors.onAccent,
            )
        }
    }
}

@Composable
private fun ActiveFilterChips(filters: SmartStreamFilters) {
    val colors = MaterialTheme.nuvio.colors
    val chips = activeFilterChips(filters, rememberSmartLabels())
    if (chips.isEmpty()) return
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        chips.forEach { chip ->
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(backdropControlColor(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)))
                    .border(1.dp, colors.accent.copy(alpha = 0.55f), CircleShape)
                    .clickable(onClick = chip.remove)
                    .padding(start = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = chip.label,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(Res.string.smart_streams_remove_filter, chip.label),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Text(
            text = stringResource(Res.string.smart_streams_clear_all),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textSecondary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { updateFilters { SmartStreamFilters() } }
                .padding(horizontal = 8.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun SmartBarButton(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    contentDescription: String? = null,
    count: Int = 0,
) {
    val colors = MaterialTheme.nuvio.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .background(backdropControlColor(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)))
            .then(if (count > 0) Modifier.border(1.dp, colors.accent.copy(alpha = 0.55f), shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, contentDescription = contentDescription, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (count > 0) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.onAccent,
                modifier = Modifier.clip(CircleShape).background(colors.accent).padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

private data class SmartFilterChip(val label: String, val remove: () -> Unit)

private fun activeFilterChips(filters: SmartStreamFilters, labels: SmartLabels): List<SmartFilterChip> = buildList {
    SmartResolution.entries.reversed().filter { it in filters.resolutions }.forEach { value ->
        add(SmartFilterChip(value.label) { updateFilters { it.copy(resolutions = it.resolutions - value) } })
    }
    SmartHdrFilter.entries.filter { it in filters.hdr }.forEach { value ->
        add(SmartFilterChip(value.label) { updateFilters { it.copy(hdr = it.hdr - value) } })
    }
    SmartCodec.entries.filter { it in filters.codecs }.forEach { value ->
        add(SmartFilterChip(labels.codec(value)) { updateFilters { it.copy(codecs = it.codecs - value) } })
    }
    SmartAudio.entries.filter { it in filters.audio }.forEach { value ->
        add(SmartFilterChip(labels.audio(value)) { updateFilters { it.copy(audio = it.audio - value) } })
    }
    SmartSource.entries.reversed().filter { it in filters.sources }.forEach { value ->
        add(SmartFilterChip(value.label) { updateFilters { it.copy(sources = it.sources - value) } })
    }
    filters.maxSizeGb?.let { gb ->
        add(SmartFilterChip(labels.underSize(gb)) { updateFilters { it.copy(maxSizeGb = null) } })
    }
    if (filters.instantOnly) add(SmartFilterChip(labels.instantOnly) { updateFilters { it.copy(instantOnly = false) } })
    if (filters.hideLowQuality) {
        add(SmartFilterChip(labels.hideLowQuality) { updateFilters { it.copy(hideLowQuality = false) } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmartSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = {
        scope.launch { dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss) }
    }
    val scrollState = rememberScrollState()
    val closing = sheetState.targetValue == SheetValue.Hidden
    LaunchedEffect(closing) {
        if (closing) scrollState.stopScroll()
    }
    NuvioModalBottomSheet(onDismissRequest = close, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState, enabled = !closing)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            content(close)
        }
    }
}

@Composable
private fun SheetTitle(text: String, subtitle: String? = null) {
    Column(modifier = Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.nuvio.colors.textPrimary,
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.nuvio.colors.textMuted,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
        color = MaterialTheme.nuvio.colors.textMuted,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun GroupCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.nuvio.colors.surfaceCard),
        content = content,
    )
}

@Composable
private fun GroupDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .height(1.dp)
            .background(MaterialTheme.nuvio.colors.borderSubtle),
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
            )
            if (subtitle != null) {
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onAccent,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.textMuted,
                uncheckedTrackColor = colors.borderDefault,
            ),
        )
    }
}

@Composable
private fun <T> Segmented(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(colors.surfaceCard)
            .border(1.dp, colors.borderDefault, RoundedCornerShape(11.dp))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (isSelected) colors.accent else Color.Transparent)
                    .clickable { onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(option),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (isSelected) colors.onAccent else colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipSection(
    title: String,
    options: List<T>,
    selected: Set<T>,
    label: (T) -> String,
    onToggle: (T) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(title)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { option ->
                val isSelected = option in selected
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) colors.accent.copy(alpha = 0.14f) else colors.surfaceCard)
                        .border(
                            1.dp,
                            if (isSelected) colors.accent.copy(alpha = 0.6f) else colors.borderDefault,
                            CircleShape,
                        )
                        .clickable { onToggle(option) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label(option),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Boolean = false) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.accent)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = colors.onAccent)
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = colors.onAccent,
        )
    }
}

@Composable
private fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.nuvio.colors
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, colors.borderDefault, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
        )
    }
}

@Composable
private fun SmartSortSheet(state: SmartStreamsState, onDismiss: () -> Unit) {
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
                        .background(if (isSelected) colors.accent.copy(alpha = 0.12f) else Color.Transparent)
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
private fun SmartFiltersSheet(state: SmartStreamsState, onDismiss: () -> Unit) {
    val labels = rememberSmartLabels()
    val filters = state.settings.filters
    SmartSheet(onDismiss = onDismiss) { close ->
        SheetTitle(stringResource(Res.string.smart_streams_filters))
        SmartFilterSections(filters = filters, labels = labels)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                text = stringResource(Res.string.smart_streams_reset),
                onClick = { updateFilters { SmartStreamFilters() } },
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
        onToggle = { value -> updateFilters { it.copy(resolutions = it.resolutions.toggle(value)) } },
    )
    ChipSection(
        title = stringResource(Res.string.smart_streams_section_hdr),
        options = SmartHdrFilter.entries,
        selected = filters.hdr,
        label = { it.label },
        onToggle = { value -> updateFilters { it.copy(hdr = it.hdr.toggle(value)) } },
    )
    ChipSection(
        title = stringResource(Res.string.smart_streams_section_video),
        options = listOf(SmartCodec.HEVC, SmartCodec.H264, SmartCodec.AV1),
        selected = filters.codecs,
        label = { labels.codec(it) },
        onToggle = { value -> updateFilters { it.copy(codecs = it.codecs.toggle(value)) } },
    )
    ChipSection(
        title = stringResource(Res.string.smart_streams_section_audio),
        options = SmartAudio.entries,
        selected = filters.audio,
        label = { labels.audio(it) },
        onToggle = { value -> updateFilters { it.copy(audio = it.audio.toggle(value)) } },
    )
    ChipSection(
        title = stringResource(Res.string.smart_streams_section_source),
        options = listOf(SmartSource.REMUX, SmartSource.BLURAY, SmartSource.WEBDL, SmartSource.WEBRIP),
        selected = filters.sources,
        label = { it.label },
        onToggle = { value -> updateFilters { it.copy(sources = it.sources.toggle(value)) } },
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(Res.string.smart_streams_section_file_size))
        Segmented(
            options = listOf<Int?>(null, 5, 10, 20, 30),
            selected = filters.maxSizeGb,
            label = { gb -> if (gb == null) labels.sizeAny else labels.sizeUnder(gb) },
            onSelect = { gb -> updateFilters { it.copy(maxSizeGb = gb) } },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    GroupCard {
        SwitchRow(
            title = stringResource(Res.string.smart_streams_instant_only),
            subtitle = stringResource(Res.string.smart_streams_instant_only_description),
            checked = filters.instantOnly,
            onCheckedChange = { checked -> updateFilters { it.copy(instantOnly = checked) } },
        )
        GroupDivider()
        SwitchRow(
            title = stringResource(Res.string.smart_streams_hide_low_quality),
            subtitle = stringResource(Res.string.smart_streams_hide_low_quality_description),
            checked = filters.hideLowQuality,
            onCheckedChange = { checked -> updateFilters { it.copy(hideLowQuality = checked) } },
        )
    }
}

@Composable
private fun SmartBestSheet(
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

@Composable
private fun InfoRow(label: String, value: String) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, modifier = Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
        )
    }
}

@Composable
private fun SettingSegmentRow(title: String, control: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.nuvio.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        control()
    }
}

@Composable
internal fun SmartFiltersEmptyBlock(onClear: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.nuvio.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.smart_streams_empty_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
        )
        Text(
            text = stringResource(Res.string.smart_streams_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textMuted,
        )
        SecondaryButton(
            text = stringResource(Res.string.smart_streams_clear_filters),
            onClick = {
                updateFilters { SmartStreamFilters() }
                onClear()
            },
            modifier = Modifier.width(200.dp),
        )
    }
}
