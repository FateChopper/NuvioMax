package com.nuvio.app.features.player

/** The players on iOS keep their connections to themselves. */
internal actual fun openPlaybackConnections(origins: List<String>) = Unit
