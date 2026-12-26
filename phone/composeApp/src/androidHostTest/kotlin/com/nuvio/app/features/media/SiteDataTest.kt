package com.nuvio.app.features.media

import android.app.Application
import android.os.Looper
import android.webkit.CookieManager
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
class SiteDataTest {
    private val cookies get() = CookieManager.getInstance()

    @Before
    fun start() {
        FoldProfileStorage.initialize(RuntimeEnvironment.getApplication())
        SiteData.clearLocalState()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun claim(profile: Int) {
        var done = false
        CoroutineScope(Dispatchers.Unconfined).launch {
            done = SiteData.claim(profile)
        }
        idle()
        assertTrue(done)
    }

    @Test
    fun signInsStayWithTheirProfile() {
        claim(1)
        cookies.setCookie("https://www.twitch.tv", "login=one")
        claim(1)
        assertEquals("login=one", cookies.getCookie("https://www.twitch.tv"))
        claim(2)
        assertFalse(cookies.hasCookies())
    }

    /** A new profile gets the number of the deleted one. */
    @Test
    fun aDeletedProfileLeavesNoSignIns() {
        claim(2)
        cookies.setCookie("https://www.twitch.tv", "login=two")
        SiteData.forgetProfile(3)
        idle()
        assertTrue(cookies.hasCookies())
        SiteData.forgetProfile(2)
        idle()
        assertFalse(cookies.hasCookies())
    }

    @Test
    fun signingOutForgetsThem() {
        claim(1)
        cookies.setCookie("https://kick.com", "login=one")
        SiteData.clearLocalState()
        idle()
        assertFalse(cookies.hasCookies())
    }
}
