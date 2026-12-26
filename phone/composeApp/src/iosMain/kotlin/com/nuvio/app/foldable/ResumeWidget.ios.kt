package com.nuvio.app.foldable

/** A widget on iOS needs an extension of its own, which the app doesn't have. */
internal actual object ResumeWidget {
    actual fun publish(titles: List<ResumeWidgetTitle>) = Unit
}
