package com.nuvio.app.features.themestore

/**
 * What the themes are called, all in one place. A theme is named after the service or console that inspired it; its look, icons
 * and art are the app's own. Set [AfterServices] to false for names of our own, as a public release may need. Ids never change.
 */
internal object SkinNames {
    const val AfterServices = true

    private val names = mapOf(
        "nuvio" to Pair("Nuvio", "Nuvio"),
        "liquid-glass" to Pair("Liquid Glass", "Liquid Glass"),
        "plaza" to Pair("Wii U", "Plaza"),
        "handheld" to Pair("Switch", "Handheld"),
        "binge-night" to Pair("Netflix", "Binge Night"),
        "blue-hour" to Pair("Prime Video", "Blue Hour"),
        "storybook" to Pair("Disney+", "Storybook"),
        "channels" to Pair("Twitch", "Channels"),
        "spotlight" to Pair("PlayStation", "Spotlight"),
        "bubbles" to Pair("PS Vita", "Bubbles"),
        "mosaic" to Pair("Xbox", "Mosaic"),
        "swipe" to Pair("TikTok", "Swipe"),
        "mixtape" to Pair("Spotify", "Mixtape"),
        "screening" to Pair("Apple TV", "Screening"),
        "tonal" to Pair("Material You", "Tonal"),
        "marquee" to Pair("Max", "Marquee"),
        "greenroom" to Pair("Hulu", "Green Room"),
        "uploads" to Pair("YouTube", "Uploads"),
        "coverflow" to Pair("iPod", "Cover Wheel"),
        "crossbar" to Pair("PS3", "Crossbar"),
        "livetiles" to Pair("Windows Phone", "Live Tiles"),
        "dual" to Pair("Nintendo 3DS", "Two Screens"),
        "picks" to Pair("Tinder", "Quick Picks"),
        "pinboard" to Pair("Pinterest", "Pinboard"),
        "spatial" to Pair("Vision Pro", "Open Air"),
        "rewind" to Pair("Blockbuster", "Rewind"),
    )

    fun of(id: String, afterServices: Boolean = AfterServices): String =
        names.getValue(id).let { (service, own) -> if (afterServices) service else own }
}
