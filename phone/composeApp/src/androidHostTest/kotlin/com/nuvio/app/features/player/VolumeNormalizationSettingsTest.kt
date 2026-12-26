package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import com.nuvio.app.core.sync.decodeSyncBoolean
import kotlinx.serialization.json.buildJsonObject
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VolumeNormalizationSettingsTest {
    private val isOn get() = PlayerSettingsRepository.uiState.value.volumeNormalization

    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_player_settings", Context.MODE_PRIVATE).edit().clear().commit()
        PlayerSettingsStorage.initialize(context)
        PlayerSettingsRepository.clearLocalState()
    }

    @AfterTest
    fun clearState() {
        PlayerSettingsRepository.clearLocalState()
    }

    @Test
    fun `off until it is chosen, and the choice is kept`() {
        PlayerSettingsRepository.ensureLoaded()
        assertFalse(isOn)
        PlayerSettingsRepository.setVolumeNormalization(true)
        PlayerSettingsRepository.onProfileChanged()
        assertTrue(isOn)
    }

    @Test
    fun `it goes along with the account's settings`() {
        PlayerSettingsRepository.setVolumeNormalization(true)
        val payload = PlayerSettingsStorage.exportToSyncPayload()
        assertEquals(true, payload.decodeSyncBoolean("volume_normalization"))

        PlayerSettingsStorage.replaceFromSyncPayload(buildJsonObject {})
        PlayerSettingsRepository.onProfileChanged()
        assertFalse(isOn)

        PlayerSettingsStorage.replaceFromSyncPayload(payload)
        PlayerSettingsRepository.onProfileChanged()
        assertTrue(isOn)
    }
}
