package com.nuvio.app.features.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.settings.SettingsSwitchRow
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_word_action
import nuvio.composeapp.generated.resources.player_word_none
import nuvio.composeapp.generated.resources.player_word_offline
import nuvio.composeapp.generated.resources.player_word_setting
import nuvio.composeapp.generated.resources.player_word_setting_description
import nuvio.composeapp.generated.resources.player_word_source
import nuvio.composeapp.generated.resources.player_word_translate
import nuvio.composeapp.generated.resources.player_word_translate_line
import org.jetbrains.compose.resources.stringResource

/** A [word] of the subtitle [line], in [language] if the subtitles say which. [resumes] when the video waits only for it. */
internal data class AskedWord(val word: String, val line: String, val language: String?, val resumes: Boolean)

/** What a tap on a word of the subtitles does; null where words are only read. */
internal val LocalWordAsk = compositionLocalOf<((word: String, line: String) -> Unit)?> { null }

private val Dictionary = Wiktionary()

/** The word of this text at [position], or null beside the words. */
internal fun TextLayoutResult.wordAt(position: Offset, reach: Float): String? {
    val text = layoutInput.text.text
    if (text.isEmpty()) return null
    val at = getOffsetForPosition(position).coerceAtMost(text.length - 1)
    val word = getWordBoundary(at)
    var start = word.start
    var end = word.end
    while (start < end && !text[start].isPartOfWord()) start++
    while (end > start && !text[end - 1].isPartOfWord()) end--
    if (start == end || (start until end).none { text[it].isLetter() }) return null
    return text.substring(start, end).takeIf { getPathForRange(start, end).getBounds().inflate(reach).contains(position) }
}

private fun Char.isPartOfWord() = isLetterOrDigit() || category in Marks

/** Vowel signs belong to their letters. */
private val Marks = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK)

/** A tap on a word asks for it. Anything else, such as a swipe, stays with the player. [origin] places the text in the row's width. */
@Composable
internal fun Modifier.asksWords(layout: TextLayoutResult, origin: (width: Float) -> Offset): Modifier {
    val ask = LocalWordAsk.current ?: return this
    val latestAsk by rememberUpdatedState(ask)
    val latestLayout by rememberUpdatedState(layout)
    val latestOrigin by rememberUpdatedState(origin)
    val line = layout.layoutInput.text.text
    val actions = remember(line) { Words.findAll(line).map { it.value }.distinct().take(ActionsShown).toList() }
        .map { word -> CustomAccessibilityAction(stringResource(Res.string.player_word_action, word)) { latestAsk(word, line).let { true } } }
    return semantics { customActions = actions }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            // The subtitle can change under the finger.
            val touched = latestLayout
            val word = touched.wordAt(down.position - latestOrigin(size.width.toFloat()), WordReach.toPx()) ?: return@awaitEachGesture
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                val moved = (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                if (moved || change.isConsumed || change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
                if (change.changedToUp()) {
                    change.consume()
                    latestAsk(word, touched.layoutInput.text.text)
                    return@awaitEachGesture
                }
            }
        }
    }
}

private val WordReach = 6.dp
private val Words = Regex("""\p{L}[\p{L}\p{M}'’]*""")
private const val ActionsShown = 16

/** Null while the player is locked, or when the user wants no words looked up. */
@Composable
internal fun PlayerScreenRuntime.wordAsk(): ((String, String) -> Unit)? {
    val wanted = remember(this) { FoldPlaybackMemory.Default.wordMeanings() }
    val ask = remember(this) { { word: String, line: String -> askAbout(word, line) } }
    return ask.takeIf { wanted && !playerControlsLocked }
}

internal fun PlayerScreenRuntime.askAbout(word: String, line: String) {
    // A party goes on without the one who looks something up.
    val waits = shouldPlay && (playbackSnapshot.isPlaying || playbackSnapshot.isLoading) && !isPartySynced
    if (waits) setPlaybackPlaying(false)
    val language = if (useCustomSubtitles) selectedAddonSubtitle?.language else subtitleTracks.firstOrNull { it.index == selectedSubtitleIndex }?.language
    askedWord = AskedWord(word, line, normalizeLanguageCode(language)?.substringBefore('-'), resumes = waits)
}

internal fun PlayerScreenRuntime.endAsking() {
    val asked = askedWord ?: return
    askedWord = null
    if (asked.resumes) setPlaybackPlaying(true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerScreenRuntime.RenderAskedWord() {
    val asked = askedWord ?: return
    NuvioModalBottomSheet(onDismissRequest = ::endAsking, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        WordCard(asked)
    }
}

private sealed interface Found {
    data object Looking : Found
    data object Offline : Found
    data class Meanings(val all: List<WordMeaning>) : Found
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordCard(asked: AskedWord, dictionary: Wiktionary = Dictionary) {
    var word by remember(asked) { mutableStateOf(asked.word) }
    val found by produceState<Found>(Found.Looking, word) {
        value = Found.Looking
        value = try {
            Found.Meanings(dictionary.look(word, asked.language))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Found.Offline
        }
    }
    val colors = MaterialTheme.nuvio.colors
    val links = LocalUriHandler.current
    fun translate(text: String) {
        val address = "https://translate.google.com/?sl=auto&tl=${Locale.current.language}&op=translate&text=${text.encodeURLParameter()}"
        // No browser, no translation.
        runCatching { links.openUri(address) }
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(word, color = colors.textPrimary, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        when (val answer = found) {
            Found.Looking -> LoadingAnimation(size = 40.dp)
            Found.Offline -> Text(stringResource(Res.string.player_word_offline), color = colors.textSecondary)
            is Found.Meanings -> {
                if (answer.all.isEmpty()) Text(stringResource(Res.string.player_word_none), color = colors.textSecondary)
                answer.all.take(KindsShown).forEach { Meaning(it, onWord = { base -> word = base }) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { translate(word) }) { Text(stringResource(Res.string.player_word_translate)) }
            if (asked.line != asked.word) TextButton(onClick = { translate(asked.line) }) { Text(stringResource(Res.string.player_word_translate_line)) }
        }
        if ((found as? Found.Meanings)?.all?.isNotEmpty() == true) {
            Text(stringResource(Res.string.player_word_source), color = colors.textSecondary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Meaning(meaning: WordMeaning, onWord: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val colors = MaterialTheme.nuvio.colors
    Text(
        listOf(meaning.language, meaning.kind).filter { it.isNotEmpty() }.joinToString("  ·  "),
        color = colors.textSecondary,
        style = MaterialTheme.typography.labelLarge,
    )
    meaning.senses.take(SensesShown).forEachIndexed { index, sense ->
        Text("${index + 1}. ${sense.text}", color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
        sense.example?.let { Text(it, Modifier.padding(start = 20.dp), color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic) }
    }
    meaning.senses.firstNotNullOfOrNull { it.baseWord }?.let { base -> TextButton(onClick = { onWord(base) }) { Text(base) } }
}

private const val KindsShown = 6
private const val SensesShown = 3

/** Settings → Playback → Subtitles, per profile. */
@Composable
internal fun WordMeaningsRow(isTablet: Boolean) {
    var checked by remember { mutableStateOf(FoldPlaybackMemory.Default.wordMeanings()) }
    SettingsSwitchRow(
        title = stringResource(Res.string.player_word_setting),
        description = stringResource(Res.string.player_word_setting_description),
        checked = checked,
        isTablet = isTablet,
        onCheckedChange = {
            FoldPlaybackMemory.Default.setWordMeanings(it)
            checked = it
        },
    )
}
