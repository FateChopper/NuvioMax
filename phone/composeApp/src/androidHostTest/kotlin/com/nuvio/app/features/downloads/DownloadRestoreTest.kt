package com.nuvio.app.features.downloads

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DownloadRestoreTest {
    @Test
    fun damagedSiblingAndRepeatedIdsDoNotHidePlayableItems() {
        val saved = downloadItem(id = "saved").copy(status = DownloadStatus.Completed, localFileUri = "file:/video.mkv")
        val pending = downloadItem(id = "pending").copy(fileName = "other.mkv")
        val payload = """{"items":[${Json.encodeToString(saved)},{"status":"unknown"},${Json.encodeToString(pending)},${Json.encodeToString(saved)}]}"""
        assertEquals(listOf(saved, pending), DownloadsCodec.decodeItems(payload))
    }

    @Test
    fun restoreRejectsUnusableIdsAndKeepsTheOrderOfValidDownloads() {
        val newer = downloadItem(id = "newer")
        val older = downloadItem(id = "older").copy(fileName = "other.mkv")
        val payload = DownloadsCodec.encodeItems(listOf(newer, newer.copy(id = " "), older, older))
        assertEquals(listOf(newer, older), DownloadsCodec.decodeItems(payload))
        for (invalid in listOf("{}", "[]", "{", """{"items":false}""")) {
            assertTrue(DownloadsCodec.decodeItems(invalid).isEmpty())
        }
    }
}
