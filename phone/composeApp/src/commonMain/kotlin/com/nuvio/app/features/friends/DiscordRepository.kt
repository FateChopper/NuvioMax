package com.nuvio.app.features.friends

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.foldable.FoldProfileStorage
import io.ktor.client.HttpClient
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal enum class DiscordResult { Sent, Gone, Failed }

/**
 * Posts watch party invites to a Discord channel through a webhook its owner made. The link lets anyone post there, so
 * it stays on this device, is never logged, and is wiped at sign-out.
 */
internal object DiscordRepository {
    private const val BaseKey = "fold_discord_webhook"
    private val Link = Regex("^https://(?:(?:ptb|canary)\\.)?discord(?:app)?\\.com/api/(?:v[0-9]{1,2}/)?webhooks/([0-9]{15,22})/([A-Za-z0-9_-]{30,100})/?$")

    internal var client: () -> HttpClient = ::createApiHttpClient
    private var profileId: Int? = null
    private val mutableConnected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = mutableConnected.asStateFlow()

    fun activate(profile: Int) {
        profileId = profile
        mutableConnected.value = stored() != null
    }

    /** Returns false when [link] isn't a Discord webhook. */
    fun connect(link: String): Boolean {
        val profile = profileId ?: return false
        val (id, token) = Link.matchEntire(link.trim())?.destructured ?: return false
        // Rebuilt from its parts, so the invite can only ever go to Discord itself.
        FoldProfileStorage.save(ProfileScopedKey.of(BaseKey, profile), "https://discord.com/api/webhooks/$id/$token")
        mutableConnected.value = true
        return true
    }

    fun disconnect() {
        profileId?.let(::forgetProfile)
    }

    fun forgetProfile(profile: Int) {
        FoldProfileStorage.save(ProfileScopedKey.of(BaseKey, profile), null)
        if (profile == profileId) mutableConnected.value = false
    }

    fun clearLocalState() {
        profileId = null
        mutableConnected.value = false
    }

    suspend fun send(message: String, title: String, detail: String, link: String, poster: String?): DiscordResult {
        val webhook = stored() ?: return DiscordResult.Gone
        val body = buildJsonObject {
            put("username", "NUVIO MAX")
            put("content", message)
            // Titles come from catalogues, so nothing in them may ping a server.
            putJsonObject("allowed_mentions") { putJsonArray("parse") {} }
            putJsonArray("embeds") {
                addJsonObject {
                    put("title", title.take(256))
                    put("description", detail)
                    put("url", link)
                    if (poster != null) putJsonObject("thumbnail") { put("url", poster) }
                }
            }
        }
        val http = client()
        return try {
            val status = http.preparePost(webhook) {
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }.execute { it.status }
            when {
                status.isSuccess() -> DiscordResult.Sent
                status.value == 401 || status.value == 404 -> DiscordResult.Gone
                else -> DiscordResult.Failed
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            DiscordResult.Failed
        } finally {
            http.close()
        }
    }

    private fun stored(): String? = profileId?.let { FoldProfileStorage.load(ProfileScopedKey.of(BaseKey, it)) }?.takeIf(Link::matches)
}
