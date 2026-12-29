package com.nuvio.app.features.player.translation

import android.content.Context
import com.nuvio.app.core.rust.rustEngine
import com.nuvio.app.features.autosync.AutoSyncPlayerController
import com.nuvio.app.features.autosync.AutoSyncSubtitleCandidate
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.SubtitleSyncCue
import com.nuvio.app.features.player.SubtitleTranslation
import com.nuvio.app.features.player.SubtitleTranslation.Status
import com.nuvio.app.features.player.TranslatingPlayerController
import com.nuvio.app.features.player.nextLines
import com.nuvio.app.features.player.nextLinesAgain
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val MOST_SOURCES = 6
private const val LINES_FOR_LANGUAGE = 40
private const val SILENT_TRACK_MS = 90_000L

/** The longest that a better model may take for a line on average, and after how many lines that shows. */
private const val SLOW_LINE_MS = 900L
private const val LINES_FOR_SPEED = 24

/** The languages are loaded for one player at a time. */
private val engineLock = Mutex()
private var engineOwner: Any? = null

/**
 * A player's controller that also shows the translations of [SubtitleTranslation]. Their urls are handled here, and
 * every other choice of a subtitle ends the translation and goes on to [inner], which has AutoSync in it: a file that a
 * translation is made from is put in step with the film like any other.
 */
internal class TranslatingController(
    context: Context,
    private val scope: CoroutineScope,
    private val inner: PlayerEngineController,
    private val autoSync: AutoSyncPlayerController,
    private val screen: TranslationScreen,
) : PlayerEngineController by inner, AutoSyncPlayerController by autoSync, TranslatingPlayerController {
    private val models = TranslationModels(context)
    private var candidates: List<AutoSyncSubtitleCandidate> = emptyList()
    private var chosen: String? = null
    private var sourceUrl: String? = null
    private var job: Job? = null

    override fun canTranslateTo(language: String, withoutAsking: Boolean): Boolean {
        val target = SubtitleTranslation.engineCode(language) ?: return false
        val sources = sources(target)
        if (!withoutAsking) return sources.isNotEmpty()
        val files = sources.firstNotNullOfOrNull { files(it, target) } ?: return false
        return models.isDownloadFree || models.areHere(files)
    }

    override fun setAutoSyncSubtitleCandidates(candidates: List<AutoSyncSubtitleCandidate>) {
        this.candidates = candidates
        autoSync.setAutoSyncSubtitleCandidates(candidates)
    }

    override fun setAutoSyncAppliedListener(listener: ((subtitleUrl: String, delayMs: Int) -> Unit)?) {
        autoSync.setAutoSyncAppliedListener(
            listener?.let {
                { url, delayMs ->
                    val language = chosen.takeIf { url == sourceUrl }
                    listener(language?.let(SubtitleTranslation::subtitle)?.url ?: url, delayMs)
                }
            },
        )
    }

    override fun setSubtitleUri(url: String) = choose(url, inner::setSubtitleUri)

    override fun setSubtitleUriWithAutoSync(url: String) = choose(url, autoSync::setSubtitleUriWithAutoSync)

    override fun setSubtitleUriWithSelectedAutoSync(url: String) = choose(url, autoSync::setSubtitleUriWithSelectedAutoSync)

    override fun setSubtitleUriWithRestoredAutoSync(url: String) = choose(url, autoSync::setSubtitleUriWithRestoredAutoSync)

    override fun selectSubtitleTrack(index: Int) {
        stop()
        inner.selectSubtitleTrack(index)
    }

    override fun clearExternalSubtitle() {
        stop()
        inner.clearExternalSubtitle()
    }

    override fun clearExternalSubtitleAndSelect(trackIndex: Int) {
        stop()
        inner.clearExternalSubtitleAndSelect(trackIndex)
    }

    private fun choose(url: String, show: (String) -> Unit) {
        val language = SubtitleTranslation.languageOf(url)
        if (language != null && language == chosen && job?.isActive == true) return
        val before = job
        stop()
        if (language == null) return show(url)
        chosen = language
        job = scope.launch(Dispatchers.Main.immediate) {
            before?.join()
            val owner = Any()
            try {
                SubtitleTranslation.publish(translate(language, owner))
            } finally {
                screen.close()
                withContext(NonCancellable + Dispatchers.Default) {
                    engineLock.withLock { if (engineOwner === owner) rustEngine?.unloadTranslation() }
                }
            }
        }
    }

    private fun stop() {
        job?.cancel()
        // Closed here as well, so that what is shown next doesn't meet what is left of this.
        if (chosen != null) screen.close()
        chosen = null
        sourceUrl = null
        SubtitleTranslation.publish(null)
    }

    /** What can be translated to [target], best first: what is in step for sure, and English, which every language has. */
    private fun sources(target: String): List<TranslationSource> {
        val files = candidates.map { TranslationSource.File(it.url, it.language, it.name, it.headers) }
        fun rank(source: TranslationSource): Int {
            val language = SubtitleTranslation.engineCode(source.language)
            val isLater = if (source is TranslationSource.File) 1 else 0
            return isLater + when (language) {
                "en" -> 0
                null -> 4
                else -> 2
            }
        }
        return (screen.tracks + files)
            .filterNot { it.name.orEmpty().contains("forced", ignoreCase = true) }
            .filter { SubtitleTranslation.engineCode(it.language) == null || files(it, target) != null }
            // Of tracks alike, one for the hard of hearing has sounds in it that nobody asked for.
            .sortedBy { rank(it) * 2 + if (it.name.orEmpty().contains("SDH", ignoreCase = true)) 1 else 0 }
            .take(MOST_SOURCES)
    }

    private fun files(source: TranslationSource, target: String): String? =
        SubtitleTranslation.engineCode(source.language)?.let { files(it, target) }

    /** Null when there is no way, or nothing to do. */
    private fun files(from: String, to: String): String? = rustEngine?.translationFiles(from, to)?.takeIf { it.isNotEmpty() }

    /** Shows the translation until it is cancelled. Returns why it can't. */
    private suspend fun translate(language: String, owner: Any): Status {
        val engine = rustEngine ?: return Status.Failed
        val target = SubtitleTranslation.engineCode(language) ?: return Status.Failed
        val sources = sources(target)
        for ((index, source) in sources.withIndex()) {
            sourceUrl = (source as? TranslationSource.File)?.url
            if (!screen.open(source)) continue
            val from = languageOf(source) ?: continue
            val files = files(from, target) ?: continue
            if (!models.areHere(files)) {
                SubtitleTranslation.publish(Status.Downloading(0))
                try {
                    models.download(files) { SubtitleTranslation.publish(Status.Downloading(it)) }
                } catch (_: IOException) {
                    return Status.NoDownload
                }
            }
            val isLoaded = withContext(Dispatchers.Default) {
                engineLock.withLock {
                    engineOwner = owner
                    engine.loadTranslation(from, target, models.folder.path)
                }
            }
            if (!isLoaded) return Status.Failed
            SubtitleTranslation.publish(Status.Working)
            if (!show(from, target, hasOther = index < sources.lastIndex)) return Status.Failed
            screen.close()
        }
        return Status.NoSource
    }

    /** The language that a source is in. A track that doesn't say has to load a few lines first. */
    private suspend fun languageOf(source: TranslationSource): String? {
        SubtitleTranslation.engineCode(source.language)?.takeIf { source is TranslationSource.Track }?.let { return it }
        while (true) {
            val lines = screen.lines().cues
            if (!screen.isGrowing || lines.size >= LINES_FOR_LANGUAGE) {
                val text = lines.take(LINES_FOR_LANGUAGE).joinToString("\n") { it.text }
                return rustEngine?.translationLanguage(source.language.orEmpty(), text)
            }
            delay(500)
        }
    }

    /** A larger model that takes over from the small one, once it is here and has been read. */
    private inner class Better(private val from: String, private val to: String) {
        private var files = if (models.wasTooSlow()) null else rustEngine?.translationFiles(from, to, better = true)
        private var isLoaded = false
        private var lines = 0
        private var tookMs = 0L

        init {
            files?.let(models::downloadLater)
        }

        suspend fun isReady(): Boolean {
            val files = files ?: return false
            if (isLoaded) return true
            if (!withContext(Dispatchers.IO) { models.areHere(files) }) return false
            isLoaded = withContext(Dispatchers.Default) {
                engineLock.withLock { rustEngine?.loadTranslation(from, to, models.folder.path, better = true) == true }
            }
            if (!isLoaded) this.files = null
            return isLoaded
        }

        /** Null when it can't be used any more. */
        suspend fun translate(cues: List<SubtitleSyncCue>, threads: Int): Array<String>? {
            val began = System.nanoTime()
            val translated = translate(cues, threads, better = true)
            tookMs += (System.nanoTime() - began) / 1_000_000
            lines += cues.size
            val isTooSlow = lines >= LINES_FOR_SPEED && tookMs > lines * SLOW_LINE_MS
            if (isTooSlow) withContext(Dispatchers.IO) { models.rememberTooSlow() }
            if (translated == null || isTooSlow) {
                files = null
                isLoaded = false
                withContext(Dispatchers.Default) { engineLock.withLock { rustEngine?.unloadTranslation(better = true) } }
            }
            return translated
        }
    }

    private suspend fun translate(cues: List<SubtitleSyncCue>, threads: Int, better: Boolean): Array<String>? =
        withContext(Dispatchers.Default) {
            engineLock.withLock {
                rustEngine?.translate(
                    startsMs = LongArray(cues.size) { cues[it].startTimeMs },
                    endsMs = LongArray(cues.size) { cues[it].endTimeMs },
                    texts = Array(cues.size) { cues[it].text },
                    threads = threads,
                    better = better,
                )
            }
        }

    /**
     * Translates what [screen] reads, as long as it is chosen. False after a failure; true when the source turned out to
     * have nothing in it and there is another.
     */
    private suspend fun show(from: String, to: String, hasOther: Boolean): Boolean {
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        val translations = Translations()
        val better = Better(from, to)
        val good = Translations()
        var isRound = false
        var hasMoreGood = false
        var waitedMs = 0L
        while (true) {
            val lines = screen.lines()
            val next = nextLines(lines.cues, { lines.keys[it] in translations }, screen.positionMs, screen.isGrowing)
            if (next.isEmpty()) {
                // What still waits for the end of its sentence isn't due yet.
                val isGood = { line: Int -> lines.keys[line] in good || lines.keys[line] !in translations }
                val again = nextLinesAgain(lines.cues, isGood, screen.positionMs)
                if (!again.isEmpty() && better.isReady()) {
                    val translated = better.translate(lines.cues.slice(again), threads)
                    if (translated != null) {
                        val positionMs = screen.positionMs
                        again.forEachIndexed { i, line ->
                            good[lines.keys[line]] = translated[i]
                            // What is being read by now stays as it is.
                            if (lines.cues[line].startTimeMs > positionMs) translations[lines.keys[line]] = translated[i]
                        }
                        // The first lines are read soonest. The others come together, because some players blink.
                        screen.show(translations, isNew = !isRound)
                        hasMoreGood = isRound
                        isRound = true
                    }
                    continue
                }
                screen.show(translations, isNew = hasMoreGood)
                hasMoreGood = false
                isRound = false
                if (lines.cues.isEmpty() && hasOther && waitedMs > SILENT_TRACK_MS) return true
                delay(300)
                waitedMs += 300
                continue
            }
            val translated = translate(lines.cues.slice(next), threads, better = false) ?: return false
            next.forEachIndexed { i, line -> translations[lines.keys[line]] = translated[i] }
            screen.show(translations, isNew = true)
        }
    }
}
