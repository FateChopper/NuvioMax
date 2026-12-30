package com.nuvio.app.features.settings

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsBackupRestoreTest {
    @Test
    fun `a damaged file is refused instead of closing the app`() = runBlocking {
        val backup = assertNotNull(SettingsBackup.parse("""{"format":"nuvio_max_settings","version":1,"settings":{"features":3}}"""))
        assertNull(SettingsBackups.restore(backup))
    }
}
