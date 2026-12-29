package com.nuvio.app.foldable

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nuvio.app.R
import com.nuvio.app.features.settings.AppIconPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Keeps the titles on the device, so the widget can be drawn while the app isn't running. */
internal actual object ResumeWidget {
    private const val Preferences = "nuvio_resume_widget"
    private const val TitlesKey = "titles"
    private const val ImageWidthPx = 480
    private const val ImageHeightPx = 270
    private const val ImageTimeoutMs = 7_000L

    private val json = Json { ignoreUnknownKeys = true }
    private val titlesSerializer = ListSerializer(ResumeWidgetTitle.serializer())

    /** One update at a time, so an older one never lands on top of a newer one. */
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var context: Context? = null

    fun initialize(context: Context) {
        this.context = context.applicationContext
    }

    actual fun publish(titles: List<ResumeWidgetTitle>) {
        val context = context ?: return
        work.launch {
            val stored = json.encodeToString(titlesSerializer, titles)
            val preferences = context.getSharedPreferences(Preferences, Context.MODE_PRIVATE)
            if (preferences.getString(TitlesKey, null) == stored) return@launch
            preferences.edit().putString(TitlesKey, stored).apply()
            drawAll(context)
        }
    }

    /** Draws every placed widget again, for a new size, a restart or another launcher icon. */
    fun refresh(context: Context): Job = work.launch { drawAll(context.applicationContext) }

    private suspend fun drawAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, ResumeWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val titles = context.getSharedPreferences(Preferences, Context.MODE_PRIVATE).getString(TitlesKey, null)
            ?.let { runCatching { json.decodeFromString(titlesSerializer, it) }.getOrNull() }
            .orEmpty()
        val sizes = ids.associateWith { manager.getAppWidgetOptions(it).sizes() }
        val most = sizes.values.flatten().maxOf { size -> resumeWidgetGrid(size.width, size.height).let { it.first * it.second } }
        val images = coroutineScope {
            titles.take(most).map { title -> async { title.imageUrl?.let { load(context, it) } } }.awaitAll()
        }
        sizes.forEach { (id, forWidget) ->
            val views = forWidget.associateWith { draw(context, titles, images, it) }
            val drawn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) RemoteViews(views) else views.values.first()
            runCatching { manager.updateAppWidget(id, drawn) }
        }
    }

    /** The sizes that the launcher may show: on a foldable, one for each screen. */
    private fun Bundle.sizes(): List<SizeF> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val listed = getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            if (!listed.isNullOrEmpty()) return listed.distinct()
        }
        return listOf(
            SizeF(
                getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300).toFloat(),
                getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110).toFloat(),
            ),
        )
    }

    private suspend fun load(context: Context, url: String): Bitmap? = withTimeoutOrNull(ImageTimeoutMs) {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(ImageWidthPx, ImageHeightPx)
            // The launcher draws it in its own process, which a hardware bitmap can't reach.
            .allowHardware(false)
            .build()
        (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()?.small()
    }

    /** A launcher refuses an update with too many pixels, so a large picture is brought down to a card's size. */
    private fun Bitmap.small(): Bitmap {
        val scale = maxOf(ImageWidthPx / width.toFloat(), ImageHeightPx / height.toFloat())
        if (scale >= 1f) return this
        return Bitmap.createScaledBitmap(this, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true)
    }

    fun draw(context: Context, titles: List<ResumeWidgetTitle>, images: List<Bitmap?>, size: SizeF): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.widget_resume)
        root.removeAllViews(R.id.widget_rows)
        root.setViewVisibility(R.id.widget_empty, if (titles.isEmpty()) View.VISIBLE else View.GONE)
        root.setOnClickPendingIntent(android.R.id.background, open(context, null))
        val (columns, rows) = resumeWidgetGrid(size.width, size.height)
        titles.take(columns * rows).withIndex().chunked(columns).forEach { shown ->
            val row = RemoteViews(context.packageName, R.layout.widget_resume_row)
            shown.forEach { (index, title) -> row.addView(R.id.widget_row, card(context, title, images.getOrNull(index))) }
            // A last row that isn't full keeps its cards as wide as those above.
            if (titles.size > columns) {
                repeat(columns - shown.size) {
                    row.addView(R.id.widget_row, RemoteViews(context.packageName, R.layout.widget_resume_gap))
                }
            }
            root.addView(R.id.widget_rows, row)
        }
        return root
    }

    private fun card(context: Context, title: ResumeWidgetTitle, image: Bitmap?) =
        RemoteViews(context.packageName, R.layout.widget_resume_card).apply {
            setTextViewText(R.id.widget_title, title.title)
            setTextViewText(R.id.widget_subtitle, title.subtitle)
            setViewVisibility(R.id.widget_subtitle, if (title.subtitle.isBlank()) View.GONE else View.VISIBLE)
            if (image != null) setImageViewBitmap(R.id.widget_image, image)
            setViewVisibility(R.id.widget_progress, if (title.progress > 0f) View.VISIBLE else View.GONE)
            setProgressBar(R.id.widget_progress, 100, (title.progress * 100).toInt(), false)
            setOnClickPendingIntent(R.id.widget_card, open(context, title.deepLink))
        }

    private fun open(context: Context, deepLink: String?): PendingIntent {
        val launcher = AppIconPlatform.currentLauncherComponent(context)
        val intent = if (deepLink == null) Intent(Intent.ACTION_MAIN) else Intent(Intent.ACTION_VIEW, Uri.parse(deepLink))
        return PendingIntent.getActivity(
            context,
            0,
            intent.setComponent(launcher).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class ResumeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context)

    private fun draw(context: Context) {
        val done = goAsync()
        ResumeWidget.refresh(context).invokeOnCompletion { done.finish() }
    }
}
