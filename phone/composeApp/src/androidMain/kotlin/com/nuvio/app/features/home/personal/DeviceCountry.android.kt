package com.nuvio.app.features.home.personal

import android.content.res.Resources
import java.util.Locale

/** From the system's own languages, because the app's language can be one without a region. */
internal actual fun deviceCountry(): Country? {
    val locales = Resources.getSystem().configuration.locales
    val code = (0 until locales.size()).map { locales[it].country }.firstOrNull { it.length == 2 } ?: return null
    return Country(code, countryName(code))
}

internal actual fun countryName(code: String): String = Locale("", code).getDisplayCountry(Locale.getDefault())
