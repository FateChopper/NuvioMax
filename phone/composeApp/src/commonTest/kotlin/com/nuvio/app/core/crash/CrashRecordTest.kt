package com.nuvio.app.core.crash

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashRecordTest {
    @Test
    fun a_message_keeps_what_is_wrong_and_nothing_about_the_user() {
        assertEquals("Key \"…\" was already used.", safeMessage("Key \"movie:tt0133093\" was already used."))
        assertEquals("Failed to connect to …", safeMessage("Failed to connect to https://user:pass@my.server:8080/list?token=abc"))
        assertEquals("open … failed", safeMessage("open /data/user/0/app/files/Dune.mkv failed"))
        assertEquals("Bad key …", safeMessage("Bad key 8f3a9c21d4e7b6509a1c"))
        assertEquals("LayoutNode should be attached to an owner", safeMessage("LayoutNode should be attached to an owner\nand more"))
        assertEquals("", safeMessage(null))
    }

    @Test
    fun an_error_is_told_with_its_causes_and_where_it_happened() {
        val told = describeCrash(IllegalStateException("outer https://a.b/c", IllegalArgumentException("Unexpected JSON 'secret'")))
        assertTrue("IllegalStateException: outer …" in told, told)
        assertTrue("caused by" in told && "IllegalArgumentException: Unexpected JSON \"…\"" in told, told)
        assertTrue("CrashRecordTest" in told, told)
        assertFalse("a.b/c" in told || "secret" in told, told)
    }
}
