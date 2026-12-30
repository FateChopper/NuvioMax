package com.nuvio.app.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ProviderCredentialAgreementTest {
    @Test
    fun `the first sync loses no key`() {
        val merged = ProviderCredentialAgreement().merge("alex", keys("mine", "typed as a guest"), keys("theirs", ""))

        assertEquals(keys("theirs", "typed as a guest"), merged)
    }

    @Test
    fun `a key changed or removed here since the last sync stays so`() {
        val agreed = ProviderCredentialAgreement.of("alex", keys("old", "old"))

        assertEquals(keys("new", ""), agreed.merge("alex", keys("new", ""), keys("old", "changed there too")))
    }

    @Test
    fun `a key changed or removed on another device follows`() {
        val agreed = ProviderCredentialAgreement.of("alex", keys("old", "old"))

        assertEquals(keys("new", ""), agreed.merge("alex", keys("old", "old"), keys("new", "")))
    }

    @Test
    fun `another account starts with a first sync`() {
        val agreed = ProviderCredentialAgreement.of("alex", keys("mine", "mine"))

        assertEquals(keys("mine", "theirs"), agreed.merge("sam", keys("mine", "mine"), keys("", "theirs")))
    }

    @Test
    fun `no key is stored a second time`() {
        val agreed = ProviderCredentialAgreement.of("alex", keys("secret-key", ""))

        assertFalse("secret-key" in agreed.toString())
        assertEquals("", agreed.marks["mdblist"])
    }

    private fun keys(tmdb: String, mdbList: String) = ProviderCredentialSnapshot(
        profileId = 1,
        values = listOf(
            ProviderCredentialValue(ProviderCredentialIds.TMDB, PROVIDER_API_KEY_FIELD, tmdb),
            ProviderCredentialValue(ProviderCredentialIds.MDBLIST, PROVIDER_API_KEY_FIELD, mdbList),
        ),
    )
}
