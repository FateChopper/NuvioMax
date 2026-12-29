package com.nuvio.app.features.streams

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.fadingColor
import com.nuvio.app.foldable.motion.SignSwap
import com.nuvio.app.foldable.motion.ComesAndGoes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.backdropControlColor
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** "Play best for this device", and the row that sorts, filters and searches the streams. */
@Composable
internal fun SmartStreamControls(state: SmartStreamsState, onPlay: (StreamItem) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.nuvio.colors
    var sheet by remember { mutableStateOf<SmartSheetKind?>(null) }
    var searching by rememberSaveable { mutableStateOf(state.query.isNotEmpty()) }
    val result = state.result
    val filters = state.settings.filters

    Column(modifier = modifier.fillMaxWidth()) {
        ComesAndGoes(result?.best, Modifier.padding(bottom = 10.dp), upright = true) { best ->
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
        ComesAndGoes(Unit.takeIf { searching }, Modifier.padding(top = 10.dp), upright = true) {
            NuvioInputField(
                value = state.query,
                onValueChange = { state.query = it },
                placeholder = stringResource(Res.string.smart_streams_search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ActiveFilterChips(filters)
        ComesAndGoes(result?.takeIf { it.shownCount < it.totalCount }, Modifier.padding(top = 10.dp), upright = true) {
            Text(
                text = stringResource(Res.string.smart_streams_count, it.shownCount, it.totalCount),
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
            .sinks()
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
    ComesAndGoes(chips.ifEmpty { null }, Modifier.padding(top = 10.dp), upright = true) { shown -> Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        shown.forEach { chip ->
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .sinks()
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
                .sinks()
                .clip(RoundedCornerShape(8.dp))
                .clickable { updateSmartFilters { SmartStreamFilters() } }
                .padding(horizontal = 8.dp, vertical = 10.dp),
        )
    } }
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
            .border(1.dp, fadingColor(colors.accent.copy(alpha = if (count > 0) 0.55f else 0f)), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        SignSwap(icon to contentDescription) { (sign, name) ->
            Icon(sign, contentDescription = name, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
        }
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp),
            )
        }
        ComesAndGoes(count.takeIf { it > 0 }, Modifier.padding(start = 8.dp)) { number ->
            Text(
                text = number.toString(),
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
        add(SmartFilterChip(value.label) { updateSmartFilters { it.copy(resolutions = it.resolutions - value) } })
    }
    SmartHdrFilter.entries.filter { it in filters.hdr }.forEach { value ->
        add(SmartFilterChip(value.label) { updateSmartFilters { it.copy(hdr = it.hdr - value) } })
    }
    SmartCodec.entries.filter { it in filters.codecs }.forEach { value ->
        add(SmartFilterChip(labels.codec(value)) { updateSmartFilters { it.copy(codecs = it.codecs - value) } })
    }
    SmartAudio.entries.filter { it in filters.audio }.forEach { value ->
        add(SmartFilterChip(labels.audio(value)) { updateSmartFilters { it.copy(audio = it.audio - value) } })
    }
    SmartSource.entries.reversed().filter { it in filters.sources }.forEach { value ->
        add(SmartFilterChip(value.label) { updateSmartFilters { it.copy(sources = it.sources - value) } })
    }
    filters.maxSizeGb?.let { gb ->
        add(SmartFilterChip(labels.underSize(gb)) { updateSmartFilters { it.copy(maxSizeGb = null) } })
    }
    if (filters.instantOnly) add(SmartFilterChip(labels.instantOnly) { updateSmartFilters { it.copy(instantOnly = false) } })
    if (filters.hideLowQuality) {
        add(SmartFilterChip(labels.hideLowQuality) { updateSmartFilters { it.copy(hideLowQuality = false) } })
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
                updateSmartFilters { SmartStreamFilters() }
                onClear()
            },
            modifier = Modifier.width(200.dp),
        )
    }
}
