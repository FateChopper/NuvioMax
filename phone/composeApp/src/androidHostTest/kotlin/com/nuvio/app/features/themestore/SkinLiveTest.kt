package com.nuvio.app.features.themestore

import android.app.Application
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.nuvio.app.FoldOptions
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.math.roundToInt
import kotlin.test.assertTrue

/** A live theme moves, and stands still for everybody who asked their device for less. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
class SkinLiveTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = RuntimeEnvironment.getApplication()
    private val motion = FoldOptions.animateTabs

    @Before
    fun withMotion() {
        FoldOptions.change("motion", true)
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @After
    fun restore() {
        FoldOptions.change("motion", motion)
    }

    private fun secondsAfterTwo(on: Boolean = true, preview: Boolean = false): Float {
        compose.mainClock.autoAdvance = false
        lateinit var live: SkinLive
        var before = 0f
        compose.setContent { CompositionLocalProvider(LocalSkinPreview provides preview) { live = rememberSkinLive(on) } }
        compose.mainClock.advanceTimeBy(100)
        before = live.seconds
        compose.mainClock.advanceTimeBy(2_000)
        return live.seconds - before
    }

    @Test
    fun moves() = assertEquals(2f, secondsAfterTwo(), 0.2f)

    @Test
    fun stillInOtherThemes() = assertEquals(0f, secondsAfterTwo(on = false))

    @Test
    fun stillInPreviews() = assertEquals(0f, secondsAfterTwo(preview = true))

    @Test
    fun stillWithMotionOff() {
        FoldOptions.change("motion", false)
        assertEquals(0f, secondsAfterTwo())
    }

    @Test
    fun stillWithoutSystemAnimations() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertEquals(0f, secondsAfterTwo())
    }

    @Test
    fun stillInBatterySaver() {
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(true)
        assertEquals(0f, secondsAfterTwo())
    }

    @Test
    fun leansWithTheDeviceAndSettles() {
        val live = SkinLive()
        live.onGravity(0f, 7f)
        live.onGravity(3f, 7f)
        repeat(30) { live.step(0.033f) }
        assertTrue(live.tiltX > 0.6f, "leans: ${live.tiltX}")
        repeat(600) {
            live.onGravity(3f, 7f)
            live.step(0.033f)
        }
        assertEquals(0f, live.tiltX, 0.05f, "however it is held becomes level")
    }

    private fun LivePace.movesIn(seconds: Float, frame: Float, untouched: Float): Int = (0 until (seconds / frame).roundToInt()).count { moves(frame, untouched) }

    @Test
    fun movesWithEveryFrameAndRestsLater() {
        assertEquals(240, LivePace(30f).movesIn(2f, 1f / 120, untouched = 1f), "every frame at 120 Hz")
        assertEquals(120, LivePace(30f).movesIn(2f, 1f / 120, untouched = 31f), "every other one once nobody touches it")
    }

    @Test
    fun makesRoomWhenFramesComeLate() {
        val pace = LivePace(30f)
        repeat(240) { pace.moves(if (it % 4 == 0) 1f / 40 else 1f / 120, 1f) }
        assertEquals(60, pace.movesIn(1f, 1f / 120, 1f), "half the frames are left to the scroll")
    }

    @Test
    fun anotherRefreshRateIsNotLate() {
        val pace = LivePace(30f)
        pace.movesIn(2f, 1f / 120, 1f)
        pace.movesIn(12f, 1f / 60, 1f)
        pace.movesIn(12f, 1f / 60, 1f)
        assertEquals(60, pace.movesIn(1f, 1f / 60, 1f), "a screen that went to 60 Hz keeps every frame")
    }

    @Test
    fun aPhoneThatMissesFramesGetsHalfOfThem() {
        val pace = LivePace(30f)
        assertEquals(60, (1..120).count { pace.moves(1f / 120, 1f, reduced = true) })
    }

    @Test
    @Config(sdk = [34])
    fun aWarmPhoneGetsHalfTheFrames() {
        val power = app.getSystemService(PowerManager::class.java)
        secondsAfterTwo()
        assertEquals(false, SkinLive.shared.warm)
        shadowOf(power).setCurrentThermalStatus(PowerManager.THERMAL_STATUS_MODERATE)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(SkinLive.shared.warm)
        shadowOf(power).setCurrentThermalStatus(PowerManager.THERMAL_STATUS_NONE)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(false, SkinLive.shared.warm)
    }
}
