package com.nuvio.app.core.network

import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class BoundedResponseBytesTest {
    @Test
    fun preservesBinaryDataAcrossChunksAtTheLimit() = runTest {
        val bytes = ByteArray(8_193) { it.toByte() }
        assertContentEquals(bytes, readBoundedResponseBytes(ByteReadChannel(bytes), null, bytes.size))
    }

    @Test
    fun rejectsOversizedResponsesEvenWhenLengthIsMissingOrWrong() = runTest {
        val bytes = byteArrayOf(1, 2, 3)
        assertFailsWith<IOException> { readBoundedResponseBytes(ByteReadChannel(bytes), 4L, 3) }
        assertFailsWith<IOException> { readBoundedResponseBytes(ByteReadChannel(bytes), null, 2) }
        assertFailsWith<IOException> { readBoundedResponseBytes(ByteReadChannel(bytes), 2L, 2) }
    }
}
