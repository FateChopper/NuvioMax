package com.nuvio.app.features.home.personal

/** A country by its two-letter [code], with its [name] in the phone's language. */
internal data class Country(val code: String, val name: String)

/** The region set on the phone. Null when it has none. */
internal expect fun deviceCountry(): Country?
