package com.nuvio.app.features.tmdb

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a title is streaming in one country, from JustWatch by way of TMDB. The idea is from Nuviofy (GPL-3.0). */
internal data class WatchOffers(val services: List<WatchService>, val link: String?)

internal data class WatchService(val name: String, val logo: String?, val isFree: Boolean)

@Serializable
internal data class TmdbWatchProviders(val results: Map<String, Country> = emptyMap()) {
    @Serializable
    internal data class Country(
        val link: String? = null,
        val flatrate: List<Offer> = emptyList(),
        val free: List<Offer> = emptyList(),
        val ads: List<Offer> = emptyList(),
    )

    @Serializable
    internal data class Offer(
        @SerialName("provider_name") val name: String = "",
        @SerialName("logo_path") val logo: String? = null,
        @SerialName("display_priority") val priority: Int = Int.MAX_VALUE,
    )

    /** What a subscription or nothing at all pays for in [country], each service once. */
    fun offersIn(country: String): WatchOffers? {
        val here = results[country.uppercase()] ?: return null
        val services = (here.flatrate.sortedBy(Offer::priority).map { it to false } +
            (here.free + here.ads).sortedBy(Offer::priority).map { it to true })
            .filter { (offer) -> offer.name.isNotBlank() }
            .distinctBy { (offer) -> offer.service() }
            .map { (offer, free) -> WatchService(offer.name.trim(), offer.logo?.let { "https://image.tmdb.org/t/p/w154$it" }, free) }
        return if (services.isEmpty()) null else WatchOffers(services, here.link)
    }

    /** "Netflix" and "Netflix Standard with Ads" are one service. */
    private fun Offer.service(): String =
        name.trim().lowercase().removeSuffix("with ads").trim().removeSuffix("standard").removeSuffix("basic").trim()
}
