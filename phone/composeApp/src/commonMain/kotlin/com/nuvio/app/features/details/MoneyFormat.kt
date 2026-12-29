package com.nuvio.app.features.details

import kotlin.math.roundToLong

/** A film's budget or box office in US dollars, short enough to compare at a glance: $950K, $160M, $2.92B. */
internal fun formatUsd(amount: Long): String {
    val (unit, suffix) = when {
        amount >= 999_500_000L -> 1_000_000_000.0 to "B"
        amount >= 999_500L -> 1_000_000.0 to "M"
        amount >= 1_000L -> 1_000.0 to "K"
        else -> return "$$amount"
    }
    val value = amount / unit
    // Three digits at most, so the last one still says something.
    val steps = if (value >= 99.95) 1 else if (value >= 9.995) 10 else 100
    val rounded = (value * steps).roundToLong()
    val digits = steps.toString().length - 1
    val fraction = if (digits == 0) "" else (rounded % steps).toString().padStart(digits, '0').trimEnd('0')
    val point = if (fraction.isEmpty()) "" else "."
    return "$" + (rounded / steps) + point + fraction + suffix
}
