package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SourceIsGoneTest {
    @Test
    fun `only an address with nothing behind it is gone`() {
        assertTrue("HTTP 404 Not Found [ERROR_CODE_IO_BAD_HTTP_STATUS]".saysSourceIsGone())
        assertTrue("loading failed\nhttps: HTTP error 410 Gone".saysSourceIsGone())
        assertFalse("HTTP 403 Forbidden [ERROR_CODE_IO_BAD_HTTP_STATUS]".saysSourceIsGone())
        assertFalse("Decoder init failed: 404".saysSourceIsGone())
    }
}
