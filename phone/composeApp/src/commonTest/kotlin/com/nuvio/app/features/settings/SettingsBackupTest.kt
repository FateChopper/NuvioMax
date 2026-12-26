package com.nuvio.app.features.settings

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SettingsBackupTest {
    private val backup = SettingsBackup(settings = JsonObject(mapOf("version" to JsonPrimitive(4))), addonLinks = listOf("https://a.test/manifest.json"))

    @Test
    fun aBackupReadsBackTheSame() {
        assertEquals(backup, SettingsBackup.parse(backup.toJson()))
        assertEquals(backup, SettingsBackup.parse("\uFEFF" + backup.toJson() + "\n"))
    }

    @Test
    fun otherFilesAndNewerBackupsAreRefused() {
        assertNull(SettingsBackup.parse("hello"))
        assertNull(SettingsBackup.parse("""{"format":"something else"}"""))
        assertNull(SettingsBackup.parse(backup.copy(version = SettingsBackup.Version + 1).toJson()))
    }
}
