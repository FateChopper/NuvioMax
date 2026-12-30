package com.nuvio.app.features.aisearch

import android.app.Application
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AiSearchRepositoryTest {
    private val realAi = AiSearchRepository.ai

    @AfterTest
    fun reset() {
        AiSearchRepository.clear()
        AiSearchRepository.ai = realAi
    }

    private fun item(name: String, type: String = "movie") = MetaPreview(id = name, type = type, name = name, releaseInfo = "2020")

    private fun source(vararg names: String, delayMs: Long = 0) = AiSearchSource(isSeries = false) { title ->
        delay(delayMs)
        names.filter { it == title }.map(::item)
    }

    private fun suggest(vararg names: String) {
        AiSearchRepository.ai = FakePhoneAi { names.joinToString("\n") { "$it | 2020 | movie" } }
    }

    private fun search(request: String, vararg sources: AiSearchSource, pool: List<MetaPreview> = emptyList()) {
        val meaning = runBlocking { TitlePool.meaning() }
        AiSearchRepository.search(request, sources.toList()) { pooled(pool, meaning) }
        AiSearchRepository.submit()
    }

    private fun settled(): AiSearchUiState = runBlocking {
        withTimeout(5_000) { AiSearchRepository.uiState.first { !it.isLoading } }
    }

    private fun found() = settled().titles.map { it.name }

    @Test
    fun keepsTheAisOrderAndDropsTitlesNoSourceHas() {
        suggest("Slow", "Invented", "Fast")
        search("mood", source("Slow", delayMs = 200), source("Fast"))
        assertEquals(listOf("Slow", "Fast"), found())
    }

    @Test
    fun aBrokenSourceDoesNotHideTheNextOne() {
        suggest("Film")
        search("mood", AiSearchSource(false) { error("down") }, source("Film"))
        assertEquals(listOf("Film"), found())
    }

    @Test
    fun mixesInNewTitlesTheAiHasNeverHeardOf() {
        val year = CurrentDateProvider.todayIsoDate().year()
        val pool = listOf(item("New Fit"), item("New Miss")).map { it.copy(releaseInfo = "$year") } + item("Old")
        AiSearchRepository.ai = FakePhoneAi { request ->
            when {
                "New titles:" !in request -> "Classic | 2020 | movie\nOther | 2020 | movie"
                "Old" in request -> error("Only new titles are offered")
                else -> "1 | New Fit"
            }
        }
        search("mood", source("Classic", "Other"), pool = pool)
        assertEquals(listOf("Classic", "New Fit", "Other"), found())
    }

    @Test
    fun aPhoneWithoutTheLargeModelFindsWhatATitleIsAbout() {
        AiSearchRepository.ai = null
        val pool = listOf(
            item("Jaws").copy(description = "A giant great white shark terrorises the beaches of a small island town."),
            item("Chef").copy(description = "A cook quits his restaurant and starts a food truck with his son."),
        )
        search("sharks attacking swimmers", pool = pool)
        assertEquals(listOf("Jaws"), settled().alike.map { it.name })
        search("cooking in a kitchen", pool = pool)
        assertEquals(listOf("Chef"), settled().alike.map { it.name })
    }

    @Test
    fun aFailingAiLeavesTheRestStanding() {
        AiSearchRepository.ai = FakePhoneAi { throw AiSearchException(AiSearchProblem.Unavailable) }
        search("shark", pool = listOf(item("Shark").copy(description = "A shark.")))
        assertEquals(listOf("Shark"), settled().alike.map { it.name })
    }

    @Test
    fun whatTheAiNamedBeforeItFailedStays() {
        AiSearchRepository.ai = FakePhoneAi { request ->
            if ("New titles:" in request) throw AiSearchException(AiSearchProblem.Unavailable) else "Slow | 2020 | movie"
        }
        val year = CurrentDateProvider.todayIsoDate().year()
        search("mood", source("Slow", delayMs = 300), pool = listOf(item("New").copy(releaseInfo = "$year")))
        assertEquals(listOf("Slow"), found())
    }

    @Test
    fun aFilmThatBeginsStopsTheAiAndKeepsWhatWasFound() {
        val never = CompletableDeferred<String>()
        AiSearchRepository.ai = FakePhoneAi { never.await() }
        search("shark", pool = listOf(item("Shark").copy(description = "A shark.")))
        runBlocking { withTimeout(5_000) { AiSearchRepository.uiState.first { it.alike.isNotEmpty() } } }
        AiSearchRepository.stopThinking()
        assertEquals(listOf("Shark"), settled().alike.map { it.name })
    }

    @Test
    fun aNewerRequestReplacesOneStillRunning() {
        val never = CompletableDeferred<String>()
        AiSearchRepository.ai = FakePhoneAi { if (it == "old") never.await() else "Film | 2020 | movie" }
        search("old", source("Film"))
        search("new", source("Film"))
        never.complete("none")
        assertEquals(listOf("Film"), found())
        assertEquals("new", settled().request)
    }

    @Test
    fun downloadsOnlyWhenAskedAndCanBeTriedAgain() {
        var fails = true
        AiSearchRepository.ai = FakePhoneAi(
            status = PhoneAiStatus.NeedsDownload,
            download = {
                emit(40)
                if (fails) throw AiSearchException(AiSearchProblem.NoSpace)
            },
        )
        AiSearchRepository.checkSetup()
        awaitSetup(AiSearchSetup.NeedsDownload())
        AiSearchRepository.download()
        awaitSetup(AiSearchSetup.NeedsDownload(AiSearchProblem.NoSpace))
        fails = false
        AiSearchRepository.download()
        awaitSetup(AiSearchSetup.Ready)
    }

    @Test
    fun aPhoneWithoutAiSaysSo() {
        AiSearchRepository.ai = FakePhoneAi(status = PhoneAiStatus.Unavailable)
        AiSearchRepository.checkSetup()
        awaitSetup(AiSearchSetup.Unavailable)
    }

    @Test
    fun followsADownloadStartedEarlierAndCanStopIt() {
        AiSearchRepository.ai = FakePhoneAi(
            status = PhoneAiStatus.Downloading,
            download = {
                emit(12)
                awaitCancellation()
            },
        )
        AiSearchRepository.checkSetup()
        awaitSetup(AiSearchSetup.Downloading(12))
        AiSearchRepository.removeModel()
        awaitSetup(AiSearchSetup.NeedsDownload())
    }

    @Test
    fun showsTitlesWhileTheAiIsStillWriting() {
        val rest = CompletableDeferred<Unit>()
        AiSearchRepository.ai = object : PhoneAi by FakePhoneAi() {
            override fun answer(instructions: String, request: String) = flow {
                emit("First | 2020 | movie\nSec")
                rest.await()
                emit("ond | 2020 | movie")
            }
        }
        search("mood", source("First", "Second"))
        val early = runBlocking { withTimeout(5_000) { AiSearchRepository.uiState.first { it.titles.isNotEmpty() } } }
        assertEquals(true, early.isLoading)
        rest.complete(Unit)
        assertEquals(listOf("First", "Second"), found())
    }

    @Test
    fun findsATitleTheAiFiledUnderTheWrongKind() {
        AiSearchRepository.ai = FakePhoneAi { "Film | 2020 | series" }
        search("mood", source("Film"))
        assertEquals(listOf("Film"), found())
    }

    private fun awaitSetup(wanted: AiSearchSetup) = runBlocking {
        withTimeout(5_000) { AiSearchRepository.setup.first { it == wanted } }
        // The job that set it may still be finishing, and a running one ignores the next call.
        delay(100)
    }
}
