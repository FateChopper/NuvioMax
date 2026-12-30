package com.nuvio.app.foldable

import com.nuvio.app.core.deeplink.buildMetaDeepLinkUrl
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlinx.serialization.Serializable

/** One title on the home screen widget. */
@Serializable
internal data class ResumeWidgetTitle(
    val title: String,
    val subtitle: String = "",
    val imageUrl: String? = null,
    /** How much has been watched, or 0 for an episode that is next. */
    val progress: Float = 0f,
    val deepLink: String,
) {
    companion object {
        /** More than the largest widget shows. */
        const val Limit = 12

        fun of(items: List<ContinueWatchingItem>): List<ResumeWidgetTitle> =
            items.filter { it.parentMetaId.isNotBlank() && it.title.isNotBlank() }
                .distinctBy { it.parentMetaId }
                .take(Limit)
                .map { item ->
                    ResumeWidgetTitle(
                        title = item.title,
                        subtitle = item.subtitle,
                        imageUrl = listOf(item.imageUrl, item.background, item.poster).firstOrNull { !it.isNullOrBlank() },
                        progress = if (item.isNextUp) 0f else item.progressFraction.coerceIn(0f, 1f),
                        deepLink = buildMetaDeepLinkUrl(item.parentMetaType, item.parentMetaId),
                    )
                }
    }
}

/** How many columns and rows of cards fit a widget of this size, in dp. */
internal fun resumeWidgetGrid(widthDp: Float, heightDp: Float): Pair<Int, Int> =
    ((widthDp - 8f) / 148f).toInt().coerceIn(1, 4) to ((heightDp - 8f) / 104f).toInt().coerceIn(1, 3)

/** Continue Watching on the phone's home screen. It shows what the row on Home shows. */
internal expect object ResumeWidget {
    fun publish(titles: List<ResumeWidgetTitle>)
}
