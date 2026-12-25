package com.nuvio.app.features.cast

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream

/**
 * One message of the Cast v2 protocol: a protobuf with a fixed, tiny schema, behind its length.
 * https://chromium.googlesource.com/openscreen/+/HEAD/cast/common/channel/proto/cast_channel.proto
 */
internal data class CastMessage(val source: String, val destination: String, val namespace: String, val payload: String) {
    fun writeTo(output: OutputStream) {
        val body = ByteArrayOutputStream()
        body.write(1 shl 3)
        body.write(0)
        body.text(2, source)
        body.text(3, destination)
        body.text(4, namespace)
        body.write(5 shl 3)
        body.write(0)
        body.text(6, payload)
        val size = body.size()
        val framed = ByteArray(4 + size)
        for (i in 0..3) framed[i] = (size ushr (24 - 8 * i)).toByte()
        body.toByteArray().copyInto(framed, 4)
        output.write(framed)
        output.flush()
    }

    companion object {
        private const val MaxSize = 1 shl 20

        /** The next message, or null for one with a binary payload, which nothing here uses. */
        fun read(input: DataInputStream): CastMessage? {
            val size = input.readInt()
            if (size !in 0..MaxSize) throw IOException("Bad message length")
            val bytes = ByteArray(size).also(input::readFully)
            val texts = arrayOfNulls<String>(8)
            var at = 0
            fun varint(): Long {
                var value = 0L
                var shift = 0
                while (true) {
                    if (at >= size || shift > 63) throw IOException("Bad message")
                    val byte = bytes[at++].toInt()
                    value = value or ((byte and 0x7f).toLong() shl shift)
                    if (byte and 0x80 == 0) return value
                    shift += 7
                }
            }
            while (at < size) {
                val tag = varint().toInt()
                when (tag and 7) {
                    0 -> varint()
                    1 -> at += 8
                    2 -> {
                        val length = varint()
                        if (length < 0 || length > size - at) throw IOException("Bad message")
                        val field = tag ushr 3
                        if (field in 2..6) texts[field] = String(bytes, at, length.toInt(), Charsets.UTF_8)
                        at += length.toInt()
                    }
                    5 -> at += 4
                    else -> throw IOException("Bad message")
                }
            }
            return CastMessage(texts[2].orEmpty(), texts[3].orEmpty(), texts[4].orEmpty(), texts[6] ?: return null)
        }

        private fun ByteArrayOutputStream.text(field: Int, value: String) {
            write(field shl 3 or 2)
            val bytes = value.toByteArray()
            var length = bytes.size
            while (length > 0x7f) {
                write(length and 0x7f or 0x80)
                length = length ushr 7
            }
            write(length)
            write(bytes, 0, bytes.size)
        }
    }
}
