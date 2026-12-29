package com.nuvio.app.core.crash

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AndroidCrashRecordTest {
    private val before = Thread.getDefaultUncaughtExceptionHandler()
    private val closed = mutableListOf<Throwable>()
    private val app = RuntimeEnvironment.getApplication()
    private val record = AndroidCrashRecord(app)
    private val kept get() = File(app.filesDir, "crashes.txt").takeIf { it.exists() }?.readText().orEmpty()

    @Before
    fun install() {
        Thread.setDefaultUncaughtExceptionHandler { _, error -> synchronized(closed) { closed += error } }
        record.install()
    }

    @After
    fun restore() = Thread.setDefaultUncaughtExceptionHandler(before)

    @Test
    fun `an error in the background is kept and the app goes on`() {
        assertTrue(record.isEmpty)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        runBlocking { listOf(scope.launch { error("a sign-in page instead of a list") }, scope.launch { }).joinAll() }
        assertEquals(emptyList(), closed)
        assertTrue("a sign-in page instead of a list" in kept && "the app went on" in kept, kept)
    }

    @Test
    fun `no memory left in the background still closes it`() {
        runBlocking { CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { throw OutOfMemoryError("full") }.join() }
        assertEquals(1, closed.size)
    }

    @Test
    fun `an error elsewhere is kept, and the app closes as before`() {
        thread(name = "main") { error("broken page") }.join()
        assertEquals("broken page", closed.single().message)
        assertTrue("broken page" in kept)
    }

    @Test
    fun `the last six are kept, and what fails over and over once`() {
        val same = IllegalStateException("again")
        repeat(5) { record.add(same, survived = true) }
        assertEquals(1, Regex("IllegalStateException").findAll(kept).count())
        for (number in 'a'..'j') record.add(IllegalStateException("failed $number"), survived = false)
        assertEquals(('e'..'j').map { "failed $it" }, Regex("failed \\w").findAll(kept).map { it.value }.toList())
    }
}
