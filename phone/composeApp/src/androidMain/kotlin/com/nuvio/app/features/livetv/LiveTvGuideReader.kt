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
                    parser.texts("display-name").forEach { builder.channel(id, it) }
                }
                "programme" -> {
                    val id = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
                    if (!builder.wants(id)) continue
                    val start = parser.getAttributeValue(null, "start")?.let(::parseGuideTime)
                    val stop = parser.getAttributeValue(null, "stop")?.let(::parseGuideTime)
                    val title = parser.texts("title").firstOrNull()
                    if (start != null && stop != null && title != null) builder.programme(id, title, start, stop)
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

/** From an element's start to its end: the texts of its direct children called [child]. */
private fun XmlPullParser.texts(child: String): List<String> {
    val texts = ArrayList<String>(1)
    val outer = depth
    while (next() != XmlPullParser.END_DOCUMENT) {
        if (eventType == XmlPullParser.END_TAG && depth == outer) break
        if (eventType == XmlPullParser.START_TAG && depth == outer + 1 && name == child) {
            val text = StringBuilder()
            while (next() != XmlPullParser.END_DOCUMENT && !(eventType == XmlPullParser.END_TAG && depth == outer + 1)) {
                if (eventType == XmlPullParser.TEXT) text.append(getText())
            }
            text.trim().toString().takeIf(String::isNotEmpty)?.let(texts::add)
        }
    }
    return texts
}
