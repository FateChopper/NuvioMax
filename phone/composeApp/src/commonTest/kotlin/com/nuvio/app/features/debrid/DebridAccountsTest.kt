package com.nuvio.app.features.debrid

import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.toCloudLibraryItem
import com.nuvio.app.features.cloud.torboxItems
import com.nuvio.app.features.streams.StreamDebridCacheState
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DebridAccountsTest {
    private val torbox = DebridServiceCredential(DebridProviders.Torbox, "tb")
    private val premiumize = DebridServiceCredential(DebridProviders.Premiumize, "pm")

    @Test
    fun `the next account is asked when the first does not have it`() = runTest {
        val success = DirectDebridResolveResult.Success(url = "https://cdn/x", filename = null, videoSize = null)

        assertEquals(success, firstDebridSuccess(listOf(torbox, premiumize)) { if (it == premiumize) success else DirectDebridResolveResult.NotCached })
        assertEquals(
            DirectDebridResolveResult.NotCached,
            firstDebridSuccess(listOf(torbox, premiumize)) { if (it == torbox) DirectDebridResolveResult.NotCached else DirectDebridResolveResult.Error },
        )
        assertEquals(DirectDebridResolveResult.MissingApiKey, firstDebridSuccess(emptyList()) { success })
    }

    @Test
    fun `a torrent is only known not to be ready when every account answered`() {
        val held = mapOf("h" to LocalDebridCachedItem(name = "Movie", size = 5))

        val second = debridCacheStatusOf("h", listOf(DebridProviders.Torbox to emptyMap(), DebridProviders.Premiumize to held), true)
        assertEquals(StreamDebridCacheState.CACHED, second.state)
        assertEquals(DebridProviders.PREMIUMIZE_ID, second.providerId)

        val nobody = listOf(DebridProviders.Torbox to emptyMap<String, LocalDebridCachedItem>())
        assertEquals(StreamDebridCacheState.NOT_CACHED, debridCacheStatusOf("h", nobody, true).state)
        assertEquals(StreamDebridCacheState.UNKNOWN, debridCacheStatusOf("h", nobody, false).state)
    }

    @Test
    fun `reads what the user pasted`() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        assertEquals(CloudSource(CloudSource.Kind.Magnet, "magnet:?xt=urn:btih:$hash"), CloudSource.of(" $hash "))
        assertEquals(CloudSource.Kind.Magnet, CloudSource.of("magnet:?xt=urn:btih:$hash")?.kind)
        assertEquals(CloudSource.Kind.Nzb, CloudSource.of("https://example.com/a.nzb?key=1")?.kind)
        assertEquals(CloudSource.Kind.Web, CloudSource.of("https://example.com/file")?.kind)
        assertNull(CloudSource.of("hello"))
        assertNull(CloudSource.of("https://"))
        assertNull(CloudSource.of("look at https://example.com"))
    }

    @Test
    fun `saving goes to the preferred account that takes it`() {
        val settings = DebridSettings(
            providerApiKeys = mapOf(DebridProviders.TORBOX_ID to "tb", DebridProviders.REAL_DEBRID_ID to "rd"),
            preferredResolverProviderId = DebridProviders.REAL_DEBRID_ID,
        )

        assertEquals(DebridProviders.RealDebrid, DebridCloudSaver.serviceFor(CloudSource(CloudSource.Kind.Magnet, "m"), settings))
        assertEquals(DebridProviders.Torbox, DebridCloudSaver.serviceFor(CloudSource(CloudSource.Kind.Nzb, "n"), settings))
        assertNull(DebridCloudSaver.serviceFor(CloudSource(CloudSource.Kind.Web, "w"), DebridSettings()))
    }

    @Test
    fun `saving falls back and otherwise gives the first reason`() = runTest {
        val refused = CloudSaveResult.Failed(DebridProviders.Torbox, "Limit reached.", refused = true)

        assertEquals(
            CloudSaveResult.Saved(DebridProviders.Premiumize),
            saveWith(listOf(torbox, premiumize)) { if (it == torbox) refused else CloudSaveResult.Saved(it.provider) },
        )
        assertEquals(refused, saveWith(listOf(torbox, premiumize)) { if (it == torbox) refused else error("offline") })
        assertEquals(CloudSaveResult.NoAccount, saveWith(emptyList()) { refused })
    }

    @Test
    fun `an account that did not answer is not followed by another one`() = runTest {
        val asked = mutableListOf<DebridServiceCredential>()

        val result = saveWith(listOf(torbox, premiumize)) {
            asked += it
            if (it == torbox) error("timeout") else CloudSaveResult.Saved(it.provider)
        }

        assertEquals(CloudSaveResult.Failed(DebridProviders.Torbox, reason = null), result)
        assertEquals(listOf(torbox), asked)
    }

    @Test
    fun `switching link resolving off lasts`() {
        assertTrue(linkResolvingEnabled(chosen = null, hasResolver = true))
        assertTrue(linkResolvingEnabled(chosen = true, hasResolver = true))
        assertFalse(linkResolvingEnabled(chosen = false, hasResolver = true))
        assertFalse(linkResolvingEnabled(chosen = null, hasResolver = false))
    }

    @Test
    fun `torbox answers say whether it was saved`() {
        fun answer(status: Int, success: Boolean, error: String? = null) =
            DebridApiResponse(status, TorboxEnvelopeDto<String>(success = success, error = error, detail = "Why."), "")

        val saved = CloudSaveResult.Saved(DebridProviders.Torbox)
        assertEquals(saved, answer(200, true).toSaveResult(DebridProviders.Torbox))
        assertEquals(saved, answer(400, false, "DUPLICATE_ITEM").toSaveResult(DebridProviders.Torbox))
        assertEquals(
            CloudSaveResult.Failed(DebridProviders.Torbox, "Why.", refused = true),
            answer(400, false, "ACTIVE_LIMIT").toSaveResult(DebridProviders.Torbox),
        )
        val unreadable = DebridApiResponse<TorboxEnvelopeDto<String>>(200, body = null, rawBody = "<html>")
        assertEquals(CloudSaveResult.Failed(DebridProviders.Torbox, reason = null), unreadable.toSaveResult(DebridProviders.Torbox))
    }

    @Test
    fun `reads each service's plan`() {
        assertEquals(
            DebridAccountInfo(plan = "Pro", paidUntil = "2027-05-03"),
            TorboxUserDto(plan = 2, premiumExpiresAt = "2027-05-03T10:00:00Z").toAccountInfo(),
        )
        assertEquals(DebridAccountInfo(isFree = true), TorboxUserDto(plan = 0, premiumExpiresAt = "2020-01-01T00:00:00Z").toAccountInfo())
        assertEquals(
            DebridAccountInfo(plan = "Premium", paidUntil = "2027-05-03"),
            RealDebridUserDto(type = "premium", expiration = "2027-05-03T10:00:00.000Z").toAccountInfo(),
        )
        assertEquals(
            DebridAccountInfo(plan = "Premium", paidUntil = "2027-01-15", usedPercent = 25),
            PremiumizeAccountInfoDto(status = "success", premiumUntil = 1_800_000_000, limitUsed = 0.25).toAccountInfo(),
        )
        assertNull(PremiumizeAccountInfoDto(status = "error").toAccountInfo())
    }

    @Test
    fun `torbox torrents must load but the other lists may be missing`() {
        val item = CloudLibraryItem("torbox", "TorBox", "1", CloudLibraryItemType.Torrent, "Movie")
        val failure = Result.failure<List<CloudLibraryItem>>(IllegalStateException("Plan"))

        assertEquals(listOf(item), listOf(Result.success(listOf(item)), failure, failure).torboxItems())
        assertFailsWith<IllegalStateException> { listOf(failure, Result.success(listOf(item)), Result.success(emptyList())).torboxItems() }
    }

    @Test
    fun `running premiumize transfers are listed until their files are`() {
        val running = PremiumizeTransferDto(id = "t", name = "Movie", status = "running", progress = 0.5)

        assertEquals(0.5f, running.toCloudLibraryItem()?.progressFraction)
        assertNull(running.copy(status = "finished").toCloudLibraryItem())
    }
}
