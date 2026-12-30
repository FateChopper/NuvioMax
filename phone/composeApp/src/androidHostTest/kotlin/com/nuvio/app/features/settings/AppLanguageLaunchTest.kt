package com.nuvio.app.features.settings

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.nuvio.app.LinkActivity
import com.nuvio.app.MainActivity
import com.nuvio.app.core.storage.ProfileScopedKey
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class, qualifiers = "en")
class AppLanguageLaunchTest {
    private val savedLocales = LocaleList.getDefault()
    private val preferences get() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("nuvio_theme_settings", Context.MODE_PRIVATE)

    @Before
    fun reset() {
        preferences.edit().clear().commit()
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
    }

    @After
    fun restore() {
        reset()
        LocaleList.setDefault(savedLocales)
    }

    // LinkActivity forwards the URL as an extra to the launcher. Inspect the moment after
    // attachBaseContext, before onCreate opens the player, sync or any network services.
    private fun attachLauncher() {
        val url = "nuvio://detail/movie/tt0000001"
        val intent = Intent(Intent.ACTION_MAIN).putExtra(LinkActivity.EXTRA_LINK, url)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).get()
        assertEquals(url, activity.intent.getStringExtra(LinkActivity.EXTRA_LINK))
    }

    @Test
    fun coldLinkHasTheSavedLanguageBeforeCreation() {
        preferences.edit().putString("selected_app_language", "el").commit()
        attachLauncher()
        assertEquals("el", AppCompatDelegate.getApplicationLocales().toLanguageTags())
    }

    @Test
    fun coldLinkMigratesAnOlderProfileSetting() {
        preferences.edit().putString(ProfileScopedKey.of("selected_app_language"), "pt-BR").commit()
        attachLauncher()
        assertEquals("pt-BR", AppCompatDelegate.getApplicationLocales().toLanguageTags())
        assertEquals("pt-BR", preferences.getString("selected_app_language", null))
    }

    @Test
    fun warmLinkRestoresTheActivityLanguageAndKeepsFallbacks() {
        preferences.edit().putString("selected_app_language", "el").commit()
        attachLauncher()
        val activityLocales = LocaleList.forLanguageTags("el,en-US")
        LocaleList.setDefault(LocaleList(Locale.US))
        ThemeSettingsStorage.restoreLinkLanguage(activityLocales)
        assertEquals("el", Locale.getDefault().language)
        assertEquals(activityLocales, LocaleList.getDefault())
    }

    @Test
    fun deviceLanguageDoesNotForceAnOverride() {
        preferences.edit().putString("selected_app_language", "device").commit()
        attachLauncher()
        assertTrue(AppCompatDelegate.getApplicationLocales().isEmpty)
        LocaleList.setDefault(LocaleList(Locale.US))
        ThemeSettingsStorage.restoreLinkLanguage(LocaleList.forLanguageTags("el,en-US"))
        assertEquals(Locale.US, Locale.getDefault())
    }
}
