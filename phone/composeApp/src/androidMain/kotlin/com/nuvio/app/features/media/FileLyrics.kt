package com.nuvio.app.features.media

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import java.nio.charset.Charset

/** The words of the song as its file has them: in an ID3 tag, in the notes of a FLAC or Ogg file, or in those of an M4A file. */
@OptIn(UnstableApi::class)
internal fun Metadata.lyrics(): String? {
    val entries = (0 until length()).map(::get)
    // Timed ones are often in there as well, under a name of their own.
    return VorbisNames.firstNotNullOfOrNull { name -> entries.firstOrNull { it is VorbisComment && it.key.equals(name, ignoreCase = true) }?.let { (it as VorbisComment).value } }
        ?: entries.firstNotNullOfOrNull { entry ->
            when {
                entry is TextInformationFrame && entry.id == UnsyncedLyrics -> entry.values.firstOrNull()
                entry is BinaryFrame && entry.id == UnsyncedLyrics -> unsyncedLyrics(entry.data)
                else -> null
            }
        }
}

/** ID3: a byte for the encoding, three for the language, a description that ends in zero, and the words. */
internal fun unsyncedLyrics(data: ByteArray): String? {
    if (data.size < 5) return null
    val wide = data[0].toInt() in 1..2
    val encoding = listOf("ISO-8859-1", "UTF-16", "UTF-16BE", "UTF-8").getOrNull(data[0].toInt())?.let(Charset::forName) ?: return null
    val step = if (wide) 2 else 1
    var end = 4
    while (end + step <= data.size && (0 until step).any { data[end + it] != 0.toByte() }) end += step
    val start = end + step
    return if (start >= data.size) null else String(data, start, data.size - start, encoding).trimEnd('\u0000')
}

private const val UnsyncedLyrics = "USLT"
private val VorbisNames = listOf("SYNCEDLYRICS", "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS")
