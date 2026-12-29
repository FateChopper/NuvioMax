package com.nuvio.app.foldable

import android.app.Application
import android.content.Context
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.trakt.TraktConfig
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TraktUserKeysTest {
    private val context = RuntimeEnvironment.getApplication()
    private val stored = context.getSharedPreferences("nuvio_fold_trakt_user_keys", Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        TraktUserKeyStorage.initialize(context, SealingCipher)
        TraktUserKeys.clear()
    }

    @After
    fun tearDown() = TraktUserKeys.clear()

    @Test
    fun `without user keys the build's values are used, and this build has none`() {
        assertNull(TraktUserKeys.keys.value)
        assertEquals(TraktConfig.CLIENT_ID, TraktCredentials.clientId)
        assertEquals(TraktConfig.CLIENT_SECRET, TraktCredentials.clientSecret)
        assertFalse(TraktAuthRepository.hasRequiredCredentials())
    }

    @Test
    fun `saved keys are trimmed, used, and stored only through the cipher`() {
        TraktUserKeys.save("  my-client-id ", "my-client-secret\n")

        assertEquals(TraktAppKeys("my-client-id", "my-client-secret"), TraktUserKeys.keys.value)
        assertEquals("my-client-id", TraktCredentials.clientId)
        assertEquals("my-client-secret", TraktCredentials.clientSecret)
        assertTrue(TraktAuthRepository.hasRequiredCredentials())
        assertEquals(TraktUserKeys.keys.value, decodeTraktAppKeys(TraktUserKeyStorage.load()), "Stored on the device")
        val raw = stored.all.values.joinToString()
        assertFalse("my-client-id" in raw || "my-client-secret" in raw, "Stored in plain text: $raw")
    }

    @Test
    fun `clear, or a blank value, goes back to no keys`() {
        TraktUserKeys.save("id", "secret")
        TraktUserKeys.clear()
        assertNull(TraktUserKeys.keys.value)
        assertFalse(TraktAuthRepository.hasRequiredCredentials())
        assertNull(TraktUserKeyStorage.load())

        TraktUserKeys.save("id", "secret")
        TraktUserKeys.save("   ", "secret")
        assertNull(TraktUserKeys.keys.value)
        assertFalse(stored.contains(PAYLOAD))
    }

    @Test
    fun `without a secret Trakt signs in with a proof instead`() {
        TraktUserKeys.save("id", "")
        assertTrue(TraktAuthRepository.hasRequiredCredentials())

        val page = assertNotNull(TraktAuthRepository.onConnectRequested(profileId = 77))

        assertTrue(page.startsWith("https://auth.trakt.tv/oauth/authorize?"), page)
        assertTrue(Regex("&code_challenge=[A-Za-z0-9_-]{43}&code_challenge_method=S256").containsMatchIn(page), page)
        assertEquals(page, TraktAuthRepository.pendingAuthorizationUrl(profileId = 77), "The page changed on the way")
        TraktAuthRepository.onCancelAuthorization(profileId = 77)
    }

    @Test
    fun `a payload stored before initialize is read by initialize`() {
        val payload = SealingCipher.encrypt("""{"clientId":"id","clientSecret":"secret"}""")
        stored.edit().putString(PAYLOAD, payload).commit()
        assertEquals(TraktConfig.CLIENT_ID, TraktCredentials.clientId)

        TraktUserKeyStorage.initialize(context, SealingCipher)

        assertEquals("id", TraktCredentials.clientId)
        assertEquals("secret", TraktCredentials.clientSecret)
    }

    @Test
    fun `toString never prints the keys`() {
        val text = TraktAppKeys("my-client-id", "my-client-secret").toString()

        assertFalse("my-client" in text, text)
    }

    @Test
    fun `a payload that cannot be decrypted loads as null and is deleted`() {
        stored.edit().putString(PAYLOAD, "tampered").commit()

        assertNull(TraktUserKeyStorage.load())
        assertFalse(stored.contains(PAYLOAD))
    }

    @Test
    fun `a payload that decrypts to no usable keys decodes as null`() {
        assertNull(decodeTraktAppKeys("{\"clientId\":"))
        assertNull(decodeTraktAppKeys("{\"clientId\":\" \",\"clientSecret\":\"secret\"}"))
        assertNull(decodeTraktAppKeys(null))
    }

    @Test
    fun `a failing cipher stores nothing and never throws`() {
        TraktUserKeyStorage.initialize(context, FailingCipher)

        TraktUserKeys.save("id", "secret")
        assertNull(TraktUserKeys.keys.value, "Keys that were not stored are not used")
        stored.edit().putString(PAYLOAD, "sealed:x").commit()

        assertNull(TraktUserKeyStorage.load())
        assertFalse(stored.contains(PAYLOAD))
    }

    /** Stands in for the `AndroidKeyStore` cipher, which Robolectric lacks: reversible, and rejects foreign input. */
    private object SealingCipher : PayloadCipher {
        override fun encrypt(plain: String) = "sealed:" + plain.reversed()
        override fun decrypt(stored: String) = stored.removePrefix("sealed:").also { require(it != stored) }.reversed()
    }

    private object FailingCipher : PayloadCipher {
        override fun encrypt(plain: String): String = throw IllegalStateException("keystore unavailable")
        override fun decrypt(stored: String): String = throw IllegalStateException("keystore unavailable")
    }

    private companion object {
        const val PAYLOAD = "payload"
    }
}
