package com.nuvio.app.features.details

/** What TMDB knows a title by: enough to tell which collections it is in. */
data class TitleMarks(
    val isSeries: Boolean = false,
    val franchise: Int? = null,
    val companies: Set<Int> = emptySet(),
    val networks: Set<Int> = emptySet(),
    val directors: Set<Int> = emptySet(),
    /** The first of the cast: a star who only walks through a scene doesn't make it their film. */
    val cast: Set<Int> = emptySet(),
    val genres: Set<Int> = emptySet(),
    val keywords: List<String> = emptyList(),
    val language: String? = null,
    val countries: List<String> = emptyList(),
)
