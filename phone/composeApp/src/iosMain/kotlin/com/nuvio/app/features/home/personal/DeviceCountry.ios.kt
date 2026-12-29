package com.nuvio.app.features.home.personal

import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleCountryCode
import platform.Foundation.currentLocale

internal actual fun deviceCountry(): Country? {
    val locale = NSLocale.currentLocale
    val code = (locale.objectForKey(NSLocaleCountryCode) as? String)?.takeIf { it.length == 2 } ?: return null
    return Country(code, countryName(code))
}

internal actual fun countryName(code: String): String = NSLocale.currentLocale.displayNameForKey(NSLocaleCountryCode, value = code) ?: code
