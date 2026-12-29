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
    fun a_message_never_names_a_server() {
        listOf(
            "Hostname media.example.net not verified:",
            "CLEARTEXT communication to example.net not permitted by network security policy",
            "Unable to resolve host \"example.net\": No address associated with hostname",
            "Failed to connect to example.net/192.168.1.20:443",
            "failed to connect to 192.168.1.20 (port 8080)",
            "Connection to EXAMPLE.NET:8080 refused",
            "Hostname example not verified",
            "CLEARTEXT communication to example not permitted by network security policy",
            "failed to connect to example (port 8080) after 10000ms",
            "timeout at example:8096",
            "No route to 2001:db8::7",
            "Connect timed out: Example.Net",
        ).forEach { message ->
            val told = safeMessage(message)
            assertFalse(listOf("example", "192.168", "2001").any { it in told.lowercase() }, told)
        }
        assertEquals("Expected 1.5 but was 2.0.1", safeMessage("Expected 1.5 but was 2.0.1"))
        assertEquals("java.lang.String cannot be cast to kotlin.Int", safeMessage("java.lang.String cannot be cast to kotlin.Int"))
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
