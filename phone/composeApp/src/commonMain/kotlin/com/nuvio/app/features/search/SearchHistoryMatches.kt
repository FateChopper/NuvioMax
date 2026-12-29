package com.nuvio.app.features.search

import com.nuvio.app.foldable.motion.movingItem
import com.nuvio.app.foldable.motion.movingItems
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_search_recent_searches
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

// Use only the current profile's existing history. Matching never contacts a provider.
internal fun foldCompletions(term: String, history: List<String>): List<String> {
    if (term.isEmpty()) return emptyList()
    val prefix = mutableListOf<String>()
    val other = mutableListOf<String>()
    for (entry in history) {
        if (entry.equals(term, ignoreCase = true)) continue
        val start = entry.indexOf(term, ignoreCase = true)
        if (start == 0) prefix.add(entry)
        else if (start > 0 && other.size < 5) other.add(entry)
        if (prefix.size == 5) break
    }
    return (prefix + other).take(5)
}

@Composable
internal fun FoldHistoryMatches(term: String, matches: List<String>, select: (String) -> Unit) {
    val palette = MaterialTheme.colorScheme
    val heading = stringResource(Res.string.compose_search_recent_searches)
    key(term) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            movingItem {
                Text(heading, style = MaterialTheme.typography.labelMedium,
                    color = palette.onSurfaceVariant, modifier = Modifier.widthIn(max = 112.dp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            movingItems(matches) { value ->
                val label = remember(value, term, palette.primary) {
                    buildAnnotatedString {
                        append(value)
                        val start = value.indexOf(term, ignoreCase = true)
                        if (start >= 0 && term.isNotEmpty()) {
                            addStyle(SpanStyle(color = palette.primary, fontWeight = FontWeight.Bold),
                                start, start + term.length)
                        }
                    }
                }
                Box(
                    modifier = Modifier.widthIn(max = 248.dp).heightIn(min = 48.dp)
                        .sinks()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.surfaceContainerHigh)
                        .clickable(role = Role.Button) { select(value) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(text = label, color = palette.onSurface,
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
