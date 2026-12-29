package com.nuvio.app.features.livetv

import android.util.Xml
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.coroutineContext

/** Reads an XMLTV file with a pull parser, so its size does not matter. A broken end keeps what came before it. */
internal suspend fun readGuide(input: InputStream, builder: LiveTvGuideBuilder) {
    val parser = Xml.newPullParser()
    try {
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        var elements = 0
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (++elements % 1_000 == 0) {
                coroutineContext.ensureActive()
                LiveTvPlayback.awaitStarted()
            }
            when (parser.name) {
                "channel" -> {
                    val id = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                    parser.texts("display-name").forEach { (_, name) -> builder.channel(id, name) }
                }
                "programme" -> {
                    val id = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
                    if (!builder.wants(id)) continue
                    val start = parser.getAttributeValue(null, "start")?.let(::parseGuideTime)
                    val stop = parser.getAttributeValue(null, "stop")?.let(::parseGuideTime)
                    val texts = parser.texts("title", "category", "sub-title", "desc", "live", "previously-shown")
                    fun first(name: String) = texts.firstOrNull { it.first == name }?.second
                    val title = first("title")
                    val detail = guideDetail(first("sub-title"), first("desc"), isLive = first("live") != null, isRepeat = first("previously-shown") != null)
                    val categories = texts.filter { it.first == "category" }.map { it.second }
                    if (start != null && stop != null && title != null) builder.programme(id, title, start, stop, categories, detail)
                }
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: XmlPullParserException) {
    } catch (_: IOException) {
    } catch (_: LiveTvException) {
    }
}

/** Of these it only matters that they are there. */
private val EmptyElements = setOf("live", "previously-shown")

/** From an element's start to its end: the names and texts of its direct children called one of [children]. */
private fun XmlPullParser.texts(vararg children: String): List<Pair<String, String>> {
    val texts = ArrayList<Pair<String, String>>(2)
    val outer = depth
    while (next() != XmlPullParser.END_DOCUMENT) {
        if (eventType == XmlPullParser.END_TAG && depth == outer) break
        if (eventType == XmlPullParser.START_TAG && depth == outer + 1 && name in children) {
            val child = name
            val text = StringBuilder()
            while (next() != XmlPullParser.END_DOCUMENT && !(eventType == XmlPullParser.END_TAG && depth == outer + 1)) {
                if (eventType == XmlPullParser.TEXT) text.append(getText())
            }
            text.trim().toString().takeIf { it.isNotEmpty() || child in EmptyElements }?.let { texts += child to it }
        }
    }
    return texts
}
