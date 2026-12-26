package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals

class MoneyFormatTest {
    @Test
    fun amountsAreShort() {
        assertEquals("$2.92B", formatUsd(2_923_706_026))
        assertEquals("$160M", formatUsd(160_000_000))
        assertEquals("$1B", formatUsd(999_900_000))
        assertEquals("$6.5M", formatUsd(6_500_000))
        assertEquals("$60K", formatUsd(60_000))
        assertEquals("$1.05M", formatUsd(1_050_000))
        assertEquals("$500", formatUsd(500))
    }
}
