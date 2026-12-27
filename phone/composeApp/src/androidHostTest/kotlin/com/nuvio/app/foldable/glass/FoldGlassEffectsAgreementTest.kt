package com.nuvio.app.foldable.glass

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.nuvio.app.FoldOptions
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.themestore.LocalSkinPreview
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What Alpha's slow-device effects reduction (EffectsPolicy → FoldOptions.reduced) does to the FoldGlass tiers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FoldGlassEffectsAgreementTest {
    @get:Rule
    val compose = createComposeRule()

    @BeforeTest
    fun initialize() {
        PlayerSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        FoldGlassSettings.setPreference(FoldGlassPreference.Liquid)
        FoldOptions.reduced = false
    }

    @AfterTest
    fun reset() {
        FoldOptions.reduced = false
        PlayerSettingsStorage.saveFoldDeviceSettings("")
    }

    @Test
    fun `the lens-off rule`() {
        assertFalse(foldGlassLensOff(automaticEffects = true, effectsReduced = false))
        assertTrue(foldGlassLensOff(automaticEffects = true, effectsReduced = true))
        assertFalse(foldGlassLensOff(automaticEffects = false, effectsReduced = true), "automatic off: user's choice")
    }

    @Test
    fun `theme thumbnails leave live glass slots free for the page and its sheet`() {
        val before = FoldGlassLiveSlots.queued
        compose.setContent {
            CompositionLocalProvider(LocalSkinPreview provides true) {
                Text("policy ${rememberFoldGlassPolicyTier()} surface ${rememberFoldGlassTier(FoldGlassTier.Liquid, hasBackdrop = true)}")
            }
        }
        compose.onNodeWithText("policy Tinted surface Tinted").assertExists()
        compose.runOnIdle { assertTrue(FoldGlassLiveSlots.queued == before) }
    }

    @Test
    fun `missed frames never turn clear glass into frost`() {
        assertTrue(FoldOptions.automatic)
        compose.setContent {
            Text("policy ${rememberFoldGlassPolicyTier()} surface ${rememberFoldGlassTier(FoldGlassTier.Liquid, hasBackdrop = true)}")
        }
        compose.onNodeWithText("policy Liquid surface Liquid").assertExists()

        FoldOptions.reduced = true
        compose.waitForIdle()
        assertFalse(FoldOptions.opaqueDock, "the dock stays glass")
        compose.onNodeWithText("policy Frosted surface Liquid").assertExists()

        FoldOptions.reduced = false
        compose.waitForIdle()
        compose.onNodeWithText("policy Liquid surface Liquid").assertExists()
    }
}
