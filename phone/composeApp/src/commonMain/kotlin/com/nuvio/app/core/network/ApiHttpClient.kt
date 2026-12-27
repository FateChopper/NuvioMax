package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readRemaining
import kotlinx.io.IOException
import kotlinx.io.readByteArray

internal expect fun createApiHttpClient(): HttpClient

internal const val API_RESPONSE_MAX_BYTES = 16 * 1024 * 1024

internal suspend fun readBoundedResponseBody(
    channel: ByteReadChannel,
    contentLength: Long?,
    maxBytes: Int = API_RESPONSE_MAX_BYTES,
): String = readBoundedResponseBytes(channel, contentLength, maxBytes).decodeToString()

internal suspend fun readBoundedResponseBytes(
    channel: ByteReadChannel,
    contentLength: Long?,
    maxBytes: Int,
): ByteArray {
    if (contentLength != null && contentLength > maxBytes) throw IOException("Response exceeds size limit")
    // One extra byte distinguishes an exact fit from truncation without relying on Content-Length.
    val bytes = channel.readRemaining(maxBytes + 1L).readByteArray()
    if (bytes.size > maxBytes) throw IOException("Response exceeds size limit")
    return bytes
}
