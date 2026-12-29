package com.nuvio.app.features.livetv

internal fun isWebLink(value: String): Boolean =
    value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)

/** What the user typed as a web link, with the scheme they may have left out. Null when it cannot be one. */
internal fun webLink(typed: String): String? {
    val text = typed.trim()
    return when {
        text.isEmpty() || text.any(Char::isWhitespace) -> null
        isWebLink(text) -> text
        "://" in text || '.' !in text -> null
        else -> "http://$text"
    }
}

/** The server's name, without a login or port. */
internal fun hostOf(link: String): String =
    link.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@').substringBefore(':').removePrefix("www.")
