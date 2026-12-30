package com.nuvio.app.features.media

import kotlinx.serialization.Serializable

/**
 * An addon as made for the Eclipse music app: a web address that answers searches and says where a song can be played. The
 * user brings it; the app comes with none.
 */
@Serializable
internal data class MusicAddon(
    /** As its maker calls it. Installing the same one again replaces it. */
    val id: String,
    val name: String,
    /** The address without /manifest.json. It can hold the user's own key, so it is never shown or logged. */
    val base: String,
    /** What came after the question mark, which every request repeats. */
    val query: String = "",
    val about: String = "",
    /** Whether it knows more of a song than the address its search gave. */
    val streams: Boolean = true,
    val books: Boolean = false,
    val shelves: List<AddonShelf> = emptyList(),
    val settings: List<AddonSetting> = emptyList(),
    val searchable: Boolean = true,
    val resolvesIsrc: Boolean = false,
) {
    val kind: AudioKind get() = if (books) AudioKind.Book else AudioKind.Music
}

/** A list the addon makes by itself, such as this week's best. */
@Serializable
internal data class AddonShelf(val id: String, val name: String)

@Serializable
internal data class AddonSetting(
    val key: String,
    val type: Type,
    val label: String,
    val help: String = "",
    val value: String = "",
    val options: List<Option> = emptyList(),
) {
    @Serializable
    enum class Type { Select, Toggle, Text, Number }

    @Serializable
    data class Option(val value: String, val label: String)
}

/** What an addon found. */
internal data class AddonResults(val addon: MusicAddon, val title: String, val songs: List<AudioTrack>, val collections: List<AudioCollection>)
