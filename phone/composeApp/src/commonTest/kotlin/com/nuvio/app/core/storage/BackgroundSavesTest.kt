package com.nuvio.app.core.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class BackgroundSavesTest {
    private val written = mutableListOf<Pair<Int, String>>()
    private var encoded = 0

    private fun TestScope.saves(whileEncoding: () -> Unit = {}) = BackgroundSaves<List<Int>>(
        scope = this,
        encode = { encoded++; whileEncoding(); it.joinToString() },
        write = { profile, text -> written += profile to text },
    )

    @Test
    fun of_several_saves_only_the_newest_is_written() = runTest {
        val saves = saves()
        repeat(5) { saves.save(1, listOf(it)) }
        assertEquals(0, encoded, "the caller doesn't wait")
        assertEquals(listOf(4), saves.waiting(1), "a load finds what isn't written yet")
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(1 to "4"), written)
        assertNull(saves.waiting(1))
    }

    @Test
    fun each_profile_keeps_its_own() = runTest {
        val saves = saves()
        saves.save(1, listOf(1))
        saves.save(2, listOf(2))
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(1 to "1", 2 to "2"), written)
    }

    @Test
    fun one_that_comes_during_the_work_is_written_after_it() = runTest {
        var during: (() -> Unit)? = null
        val saves = saves { during?.also { during = null }?.invoke() }
        during = { saves.save(1, listOf(2)) }
        saves.save(1, listOf(1))
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(1 to "1", 1 to "2"), written)
    }

    @Test
    fun flush_writes_what_waits_at_once() = runTest {
        val saves = saves()
        saves.save(1, listOf(1))
        saves.save(2, listOf(2))
        saves.flush()
        assertEquals(listOf(1 to "1", 2 to "2"), written)
        testScheduler.advanceUntilIdle()
        assertEquals(2, written.size, "and not once more")
        saves.save(1, listOf(3))
        testScheduler.advanceUntilIdle()
        assertEquals(1 to "3", written.last())
    }

    @Test
    fun an_older_one_never_replaces_a_newer_one() = runTest {
        var during: (() -> Unit)? = null
        val saves = saves { during?.also { during = null }?.invoke() }
        during = {
            saves.save(1, listOf(2))
            saves.flush()
        }
        saves.save(1, listOf(1))
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(1 to "2"), written)
    }

    @Test
    fun nothing_is_written_after_signing_out() = runTest {
        var during: (() -> Unit)? = null
        val saves = saves { during?.invoke() }
        saves.save(1, listOf(1))
        saves.forget()
        testScheduler.advanceUntilIdle()
        during = { saves.forget() }
        saves.save(1, listOf(2)) // and in the middle of the work
        testScheduler.advanceUntilIdle()
        assertEquals(emptyList(), written)
    }

    @Test
    fun what_is_saved_while_the_storage_is_emptied_is_dropped_and_later_saves_work() = runTest {
        val saves = saves()
        saves.forget {
            saves.save(1, listOf(1))
            written.clear()
        }
        testScheduler.advanceUntilIdle()
        assertEquals(emptyList(), written)
        saves.save(1, listOf(2)) // the next account
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(1 to "2"), written)
    }
}
