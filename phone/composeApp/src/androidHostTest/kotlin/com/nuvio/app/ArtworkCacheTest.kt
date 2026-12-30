package com.nuvio.app

import android.content.ComponentCallbacks2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@Suppress("DEPRECATION")
class ArtworkCacheTest {
    @Test
    fun onlyMemoryWarningsTrimPosters() {
        assertNull(artworkCacheTarget(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, 100))
        assertNull(artworkCacheTarget(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, 100))
        assertEquals(25L, artworkCacheTarget(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, 100))
        assertEquals(25L, artworkCacheTarget(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, 100))
        assertEquals(0L, artworkCacheTarget(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, 100))
        assertEquals(0L, artworkCacheTarget(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, 100))
    }
}
