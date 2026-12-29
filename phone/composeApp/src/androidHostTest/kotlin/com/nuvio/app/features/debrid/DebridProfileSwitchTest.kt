package com.nuvio.app.features.debrid

import android.app.Application
import com.nuvio.app.features.profiles.ProfileRepository
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Debrid keys belong to one profile, on the real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DebridProfileSwitchTest {
    @BeforeTest
    fun initialize() {
        DebridSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        ProfileRepository.selectProfile(1)
    }

    @AfterTest
    fun reset() {
        ProfileRepository.selectProfile(1)
        DebridSettingsRepository.setTorboxApiKey("")
        DebridSettingsRepository.clearLocalState()
    }

    @Test
    fun `another profile doesn't use the keys of the one before`() {
        DebridSettingsRepository.setTorboxApiKey("first")

        ProfileRepository.selectProfile(2)
        assertEquals("", DebridSettingsRepository.snapshot().torboxApiKey)

        ProfileRepository.selectProfile(1)
        assertEquals("first", DebridSettingsRepository.snapshot().torboxApiKey)
    }
}
