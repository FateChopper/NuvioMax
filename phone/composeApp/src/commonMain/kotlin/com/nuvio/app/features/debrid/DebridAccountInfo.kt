package com.nuvio.app.features.debrid

import com.nuvio.app.core.time.isoDateFromEpochDay
import kotlinx.coroutines.CancellationException

/** The user's plan with a service, as far as the service tells. */
internal data class DebridAccountInfo(
    /** The name of the plan, as the service itself writes it. */
    val plan: String? = null,
    val isFree: Boolean = false,
    /** The last day, as an ISO date. */
    val paidUntil: String? = null,
    /** How much of the fair use allowance is gone, in percent. */
    val usedPercent: Int? = null,
)

/** Null if the service didn't answer. */
internal suspend fun loadDebridAccountInfo(providerId: String, apiKey: String): DebridAccountInfo? =
    try {
        when (providerId) {
            DebridProviders.TORBOX_ID -> TorboxApiClient.accountInfo(apiKey).body?.data?.toAccountInfo()
            DebridProviders.REAL_DEBRID_ID -> RealDebridApiClient.accountInfo(apiKey).body?.toAccountInfo()
            DebridProviders.PREMIUMIZE_ID -> PremiumizeApiClient.accountInfo(apiKey).body?.toAccountInfo()
            else -> null
        }
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        null
    }

internal fun TorboxUserDto.toAccountInfo(): DebridAccountInfo? {
    val name = when (plan ?: return null) {
        0 -> null
        1 -> "Essential"
        2 -> "Pro"
        3 -> "Standard"
        else -> null
    }
    return DebridAccountInfo(plan = name, isFree = plan == 0, paidUntil = premiumExpiresAt.isoDate().takeIf { plan != 0 })
}

internal fun RealDebridUserDto.toAccountInfo(): DebridAccountInfo? {
    val isFree = !(type ?: return null).equals("premium", ignoreCase = true)
    return DebridAccountInfo(
        plan = "Premium".takeUnless { isFree },
        isFree = isFree,
        paidUntil = expiration.isoDate().takeUnless { isFree },
    )
}

internal fun PremiumizeAccountInfoDto.toAccountInfo(): DebridAccountInfo? {
    if (!status.equals("success", ignoreCase = true)) return null
    val until = premiumUntil?.takeIf { it > 0 }
    return DebridAccountInfo(
        plan = "Premium".takeIf { until != null },
        isFree = until == null,
        paidUntil = until?.let { isoDateFromEpochDay(it / SECONDS_PER_DAY) },
        usedPercent = limitUsed?.takeIf { until != null }?.let { (it * 100).toInt().coerceIn(0, 100) },
    )
}

private fun String?.isoDate(): String? = this?.trim()?.take(10)?.takeIf { isoDay.matches(it) }

private val isoDay = Regex("\\d{4}-\\d{2}-\\d{2}")
private const val SECONDS_PER_DAY = 86_400L
