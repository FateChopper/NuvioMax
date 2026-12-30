package com.nuvio.app.features.settings

import com.nuvio.app.features.debrid.DebridProviders
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KeyServiceTest {
    @Test
    fun everyServiceHasASecurePage() {
        KeyService.entries.forEach { assertTrue(it.page.startsWith("https://"), it.name) }
    }

    @Test
    fun everyDebridServiceHasAPage() {
        DebridProviders.visible().forEach { assertNotNull(KeyService.ofDebrid(it.id), it.id) }
    }
}
