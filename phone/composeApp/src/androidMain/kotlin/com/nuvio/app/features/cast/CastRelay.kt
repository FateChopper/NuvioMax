package com.nuvio.app.features.cast

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Hands a TV what only this phone can fetch: downloads, torrents, sources that ask for headers, and
 * subtitles. It listens on the address the TV is reached from, and answers only for what was shared,
 * under a name that can't be guessed.
 */
internal class CastRelay(private val client: OkHttpClient, private val address: InetAddress) : Closeable {
    private class Shared(val url: String?, val headers: Map<String, String>, val type: String?, val text: String? = null)

    private val server = ServerSocket(0, 50, address)
    private val key = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    // A live channel's list keeps growing; what the TV hasn't asked for in a long time goes.
    private val shared: MutableMap<String, Shared> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Shared>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Shared>) = size > MaxShared
        },
    )
    private val names = ConcurrentHashMap<String, String>()
    private val open = ConcurrentHashMap.newKeySet<Socket>()
    private val threads = Executors.newCachedThreadPool { task -> Thread(task, "NuvioCastRelay").apply { isDaemon = true } }

    init {
        threads.execute {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                open += socket
                runCatching { threads.execute { serve(socket) } }.onFailure { socket.close() }
            }
        }
    }

    /** The address a TV finds [url] at. */
    fun share(url: String, headers: Map<String, String>, type: String?): String = place(url, Shared(url, headers, type))

    fun shareText(text: String, type: String): String = place("text:${text.hashCode()}:${text.length}", Shared(null, emptyMap(), type, text))

    private fun place(id: String, item: Shared): String {
        val name = names.getOrPut(id) { names.size.toString(36) + "-" + Integer.toHexString(id.hashCode()) }
        shared[name] = item
        val host = address.hostAddress.orEmpty().substringBefore('%').let { if (address is Inet6Address) "[$it]" else it }
        return "http://$host:${server.localPort}/$key/$name"
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = 15_000
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val request = input.line()?.split(' ') ?: return
            val headers = HashMap<String, String>()
            while (true) {
                val line = input.line() ?: return
                if (line.isEmpty()) break
                if (headers.size < MaxHeaders) headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
            }
            val output = socket.getOutputStream()
            val method = request[0]
            val path = request.getOrNull(1).orEmpty().substringBefore('?')
            val item = path.removePrefix("/$key/").takeIf { it != path }?.let { shared[it] }
            when {
                method == "OPTIONS" -> output.head(204, "No Content", mapOf("Content-Length" to "0"))
                item == null -> output.head(404, "Not Found", mapOf("Content-Length" to "0"))
                method != "GET" && method != "HEAD" -> output.head(405, "Method Not Allowed", mapOf("Content-Length" to "0"))
                item.text != null -> output.text(item.text, item.type.orEmpty(), method == "GET")
                else -> {
                    val file = item.url.orEmpty().localFile()
                    if (file != null) output.file(file, item.type, headers["range"], method == "GET")
                    else output.forward(item, headers["range"], method == "GET")
                }
            }
        } catch (_: IOException) {
            // The TV hung up, as it does on every seek, or the source did.
        } catch (_: RuntimeException) {
        } finally {
            open -= socket
            runCatching { socket.close() }
        }
    }

    private fun OutputStream.forward(item: Shared, range: String?, body: Boolean) {
        val request = Request.Builder().url(item.url.orEmpty()).apply {
            item.headers.forEach { (name, value) -> if (!name.equals("Range", true) && !name.equals("Host", true)) header(name, value) }
            if (range != null) header("Range", range)
        }.build()
        val response = try {
            client.newCall(request).execute()
        } catch (_: IOException) {
            head(502, "Bad Gateway", mapOf("Content-Length" to "0"))
            return
        }
        response.use {
            val url = response.request.url
            val type = response.header("Content-Type")
            if (response.isSuccessful && response.isPlaylist(item)) {
                text(playlist(response.body.string(), url, item.headers), "application/vnd.apple.mpegurl", body)
                return
            }
            val generic = type == null || type.startsWith("application/octet-stream", true) || type.startsWith("text/plain", true)
            head(
                response.code,
                response.message.ifBlank { "OK" },
                listOf("Content-Length", "Content-Range", "Accept-Ranges").mapNotNull { name -> response.header(name)?.let { name to it } }.toMap() +
                    listOfNotNull((if (item.type != null && (generic || item.url?.endsWith(".m3u8") == false)) item.type else type)?.let { "Content-Type" to it }),
            )
            if (body) response.body.byteStream().copyTo(this, BufferSize)
        }
    }

    private fun Response.isPlaylist(item: Shared): Boolean =
        header("Content-Type").orEmpty().contains("mpegurl", true) || request.url.encodedPath.endsWith(".m3u8", true) ||
            item.type.orEmpty().contains("mpegurl", true) && peekBody(7).string() == "#EXTM3U"

    /** [text] with every address in it going through here, as the TV can't send the headers either. */
    private fun playlist(text: String, base: HttpUrl, headers: Map<String, String>): String = text.lineSequence().joinToString("\n") { line ->
        fun through(address: String) = base.resolve(address)?.let { share(it.toString(), headers, null) } ?: address
        when {
            line.isBlank() -> line
            line.startsWith("#") -> UriAttribute.replace(line) { "URI=\"${through(it.groupValues[1])}\"" }
            else -> through(line.trim())
        }
    }

    private fun OutputStream.text(text: String, type: String, body: Boolean) {
        val bytes = text.toByteArray()
        head(200, "OK", mapOf("Content-Type" to type, "Content-Length" to "${bytes.size}"))
        if (body) write(bytes)
    }

    private fun OutputStream.file(file: File, type: String?, range: String?, body: Boolean) {
        val size = file.length()
        val asked = range?.let { RangeHeader.find(it) }?.destructured?.let { (from, to) ->
            when {
                from.isNotEmpty() -> from.toLong()..minOf(to.toLongOrNull() ?: Long.MAX_VALUE, size - 1)
                to.isNotEmpty() -> maxOf(0L, size - to.toLong())..size - 1
                else -> null
            }
        }
        if (!file.isFile || asked != null && asked.isEmpty()) {
            head(if (file.isFile) 416 else 404, "Not Available", mapOf("Content-Length" to "0", "Content-Range" to "bytes */$size"))
            return
        }
        val part = asked ?: 0L..<size
        head(
            if (asked == null) 200 else 206,
            if (asked == null) "OK" else "Partial Content",
            buildMap {
                put("Content-Type", type ?: "video/mp4")
                put("Accept-Ranges", "bytes")
                put("Content-Length", "${part.last - part.first + 1}")
                if (asked != null) put("Content-Range", "bytes ${part.first}-${part.last}/$size")
            },
        )
        if (!body) return
        RandomAccessFile(file, "r").use { source ->
            source.seek(part.first)
            var left = part.last - part.first + 1
            val buffer = ByteArray(BufferSize)
            while (left > 0) {
                val read = source.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (read < 0) break
                write(buffer, 0, read)
                left -= read
            }
        }
    }

    private fun OutputStream.head(code: Int, message: String, headers: Map<String, String>) {
        val text = buildString {
            append("HTTP/1.1 $code ${message.filter { it >= ' ' }}\r\n")
            // Receivers are web pages: without these they may not read lists and subtitles.
            append("Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Headers: *\r\n")
            append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\nConnection: close\r\n")
            headers.forEach { (name, value) -> append("$name: $value\r\n") }
            append("\r\n")
        }
        write(text.toByteArray(Charsets.ISO_8859_1))
    }

    override fun close() {
        runCatching { server.close() }
        open.toList().forEach { runCatching { it.close() } }
        threads.shutdownNow()
    }

    private companion object {
        const val MaxShared = 20_000
        const val MaxHeaders = 64
        const val MaxLine = 8_192
        const val BufferSize = 128 * 1024
        val UriAttribute = Regex("""URI="([^"]+)"""")
        val RangeHeader = Regex("""^bytes=(\d*)-(\d*)$""")

        fun InputStream.line(): String? {
            val text = StringBuilder()
            while (true) {
                val next = read()
                if (next < 0) return null
                if (next == '\n'.code) return text.toString().trimEnd('\r')
                if (text.length >= MaxLine) throw IOException("Line too long")
                text.append(next.toChar())
            }
        }
    }
}

internal fun String.localFile(): File? = when {
    startsWith("file:") -> runCatching { File(URI(this)) }.getOrNull()
    startsWith("/") -> File(this)
    else -> null
}

/** Whether a TV can open [url] by itself. */
internal fun canCastDirectly(url: String, headers: Map<String, String>): Boolean {
    if (headers.isNotEmpty()) return false
    val host = url.toHttpUrlOrNull()?.host ?: return false
    return host != "localhost" && host != "::1" && !host.startsWith("127.") && host != "0.0.0.0"
}

internal fun castContentType(url: String, streamType: String?): String {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    val type = streamType?.lowercase().orEmpty()
    return when {
        path.endsWith(".m3u8") || "hls" in type || "mpegurl" in type -> "application/vnd.apple.mpegurl"
        path.endsWith(".mpd") || "dash" in type -> "application/dash+xml"
        path.endsWith(".webm") -> "video/webm"
        path.endsWith(".mkv") -> "video/x-matroska"
        path.endsWith(".ts") || path.endsWith(".m2ts") -> "video/mp2t"
        else -> "video/mp4"
    }
}
