package com.nuvio.app.core.poster

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationArtworkTest {
    @Test
    fun normalAndLargePostersAreSampledBeforeDecoding() {
        assertEquals(1, notificationSampleSize(1_024, 576))
        assertEquals(2, notificationSampleSize(600, 1_025))
        assertEquals(4, notificationSampleSize(3_840, 2_160))
        assertEquals(8, notificationSampleSize(4_320, 7_680))
        assertEquals(2_097_152, notificationSampleSize(Int.MAX_VALUE, 1))
    }

    @Test
    fun invalidDimensionsFallBackToText() {
        assertNull(notificationSampleSize(-1, 1080))
        assertNull(notificationSampleSize(1920, 0))
    }
}
