package com.nuvio.app.features.livetv

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.nuvio.app.core.network.IPv4FirstDns
import com.nuvio.app.core.rust.rustEngine
import com.nuvio.app.core.ui.NuvioToastController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_problem_not_a_playlist
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.compose.resources.getString
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Date
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

internal actual object LiveTvFiles {
    /** Only the channels are kept, so films next to them may take up this much. */
    private const val MaxPlaylistBytes = 1024L * 1024 * 1024

    /** The channels are also held in memory. */
    private const val MaxKeptPlaylistChars = 64L * 1024 * 1024
    private const val MaxGuideBytes = 150L * 1024 * 1024

    /** A small compressed guide can unpack to gigabytes, so the reader stops here. */
    private const val MaxUnpackedGuideBytes = 1024L * 1024 * 1024

    private var playlists: File? = null
    private var guides: File? = null

    /** Its own client: the add-on client reports each request's address to the crash log. */
    private val client by lazy {
        OkHttpClient.Builder()
            .dns(IPv4FirstDns())
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    actual val supported: Boolean = true

    fun initialize(context: Context) {
        playlists = File(context.filesDir, "live_tv")
        guides = File(context.cacheDir, "live_tv_guide")
    }

    actual suspend fun download(id: String, url: String, onChannels: (List<LiveTvChannel>) -> Unit): ParsedLiveTvPlaylist =
        withContext(Dispatchers.IO) { fetch(url) { store(id, it, onChannels) } }

    /** Reads a playlist from [input] and keeps its channels under [id]. */
    private suspend fun store(id: String, input: InputStream, onChannels: (List<LiveTvChannel>) -> Unit): ParsedLiveTvPlaylist =
        replace(playlistFile(id)) { partial ->
            partial.bufferedWriter().use { writer ->
                var kept = 0L
                val keep = { line: String ->
                    kept += line.length + 1
                    if (kept > MaxKeptPlaylistChars) throw LiveTvException(LiveTvProblem.TooLarge)
                    writer.write(line)
                    writer.write("\n")
                }
                input.readUnpacked(MaxPlaylistBytes) {
                    parseLiveTvPlaylist(ShortLines(it).bufferedReader().lineSequence(), id, keep, onChannels)
                }.orNotAPlaylist()
            }
        }

    actual suspend fun keep(id: String, lines: List<String>, onChannels: (List<LiveTvChannel>) -> Unit): ParsedLiveTvPlaylist =
        withContext(Dispatchers.IO) { store(id, lines.joinToString("\n").byteInputStream(), onChannels) }

    actual suspend fun text(url: String, headers: Map<String, String>): String = withContext(Dispatchers.IO) {
        fetch(url, headers) { Bounded(it, MaxKeptPlaylistChars).readBytes().decodeToString() }
    }

    actual suspend fun read(id: String, playlistId: String): ParsedLiveTvPlaylist = withContext(Dispatchers.IO) {
        val file = playlistFile(id)
        if (!file.isFile) throw LiveTvException(LiveTvProblem.FileMissing)
        parse(file, playlistId)
    }

    private suspend fun parse(file: File, id: String): ParsedLiveTvPlaylist =
        file.readUnpacked(MaxPlaylistBytes) { parseLiveTvPlaylist(ShortLines(it).bufferedReader().lineSequence(), id) }.orNotAPlaylist()

    private fun ParsedLiveTvPlaylist.orNotAPlaylist(): ParsedLiveTvPlaylist =
        if (channels.isEmpty() && !isStream) throw LiveTvException(LiveTvProblem.NotAPlaylist) else this

    actual suspend fun guide(url: String, channels: List<LiveTvChannel>, nowMs: Long, maxAgeMs: Long): LiveTvGuide =
        withContext(Dispatchers.IO) {
            val file = guideFile(url)
            val age = System.currentTimeMillis() - file.lastModified()
            if (!file.isFile || age !in 0..maxAgeMs) {
                try {
                    fetch(url) { input -> replace(file) { partial -> partial.outputStream().use { copy(Bounded(input, MaxGuideBytes), it) } } }
                } catch (error: LiveTvException) {
                    if (!file.isFile) throw error // an old copy may still cover the next hours
                }
            }
            readWithRust(file, savedGuideFile(url), channels, nowMs)?.let { return@withContext it }
            val builder = LiveTvGuideBuilder(channels, nowMs)
            file.readUnpacked(MaxUnpackedGuideBytes) { readGuide(it, builder) }
            builder.build().also { guide ->
                try {
                    replace(savedGuideFile(url)) { partial ->
                        partial.bufferedWriter().use { writer -> guide.save(channels, nowMs) { writer.write(it); writer.write("\n") } }
                    }
                } catch (_: IOException) {
                    // It is made again next time.
                }
            }
        }

    /** Reads the guide in [file] and keeps it in [saved]. Null when Rust isn't there or can't. */
    private suspend fun readWithRust(file: File, saved: File, channels: List<LiveTvChannel>, nowMs: Long): LiveTvGuide? {
        val rust = rustEngine ?: return null
        LiveTvPlayback.awaitStarted()
        return try {
            replace(saved) { partial ->
                val ids = channels.mapNotNullTo(LinkedHashSet()) { it.guideId?.lowercase() }
                val names = channels.mapTo(LinkedHashSet()) { guideName(it.name) }
                val isSaved = rust.saveGuide(
                    file.path, partial.path, savedGuideHeader(channels, nowMs), ids.joinToString("\n"), names.joinToString("\n"),
                    nowMs, LiveTvGuideAheadMs, programmesPerChannel(channels),
                )
                if (!isSaved) throw IOException("Could not read the guide")
                partial.bufferedReader().useLines { savedLiveTvGuide(it, channels) }?.guide
            }
        } catch (_: IOException) {
            null
        }
    }

    actual suspend fun savedGuide(url: String, channels: List<LiveTvChannel>): SavedLiveTvGuide? = withContext(Dispatchers.IO) {
        try {
            savedGuideFile(url).bufferedReader().useLines { savedLiveTvGuide(it, channels) }
        } catch (_: IOException) {
            null
        }
    }

    private fun guideFile(url: String): File =
        File(guides ?: throw LiveTvException(LiveTvProblem.FileMissing), liveTvChannelId("guide", url).substringAfter(':'))

    private fun savedGuideFile(url: String): File = guideFile(url).let { File(it.parentFile, it.name + ".saved") }

    actual fun delete(id: String) {
        playlists?.let { File(it, id).delete() }
    }

    /** Sign-out: every playlist and guide of every profile. */
    fun wipe(context: Context) {
        initialize(context)
        playlists?.deleteRecursively()
        guides?.deleteRecursively()
    }

    /** Keeps the channels of a picked document. Null when it cannot be read or holds none. */
    internal suspend fun import(context: Context, uri: Uri): Pair<String, String>? {
        val id = newLiveTvPlaylistId()
        return try {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { store(id, it) {} }
            id to name.orEmpty()
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: LiveTvException) {
            null
        }
    }

    private fun playlistFile(id: String): File =
        File(playlists ?: throw LiveTvException(LiveTvProblem.FileMissing), id)

    private suspend fun <T> fetch(url: String, headers: Map<String, String> = emptyMap(), read: suspend (InputStream) -> T): T {
        val request = try {
            Request.Builder().url(url).header("User-Agent", LiveTvUserAgent)
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .build()
        } catch (_: IllegalArgumentException) {
            throw LiveTvException(LiveTvProblem.NotAPlaylist)
        }
        // OkHttp's own messages name the host, so only the kind of failure goes on.
        try {
            return client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw LiveTvException(LiveTvProblem.Refused, isDenied = response.code == 401 || response.code == 403)
                read(NetworkStream(response.body.byteStream()))
            }
        } catch (_: IOException) {
            throw LiveTvException(LiveTvProblem.NoConnection)
        }
    }

    /** Writes next to [target] and swaps it in only when complete. */
    private suspend fun <T> replace(target: File, write: suspend (File) -> T): T {
        val folder = checkNotNull(target.parentFile).apply { mkdirs() }
        val partial = File.createTempFile("partial", null, folder)
        try {
            val written = write(partial)
            if (!partial.renameTo(target)) throw IOException("Could not keep the file")
            return written
        } finally {
            partial.delete()
        }
    }
}

private suspend fun copy(input: InputStream, output: OutputStream) {
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) return
        output.write(buffer, 0, read)
        coroutineContext.ensureActive()
        LiveTvPlayback.awaitStarted()
    }
}

internal actual fun newLiveTvPlaylistId(): String = UUID.randomUUID().toString()

@Composable
internal actual fun rememberLiveTvFilePicker(onPicked: (id: String, fileName: String) -> Unit): (() -> Unit)? {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val picked = withContext(Dispatchers.IO) { LiveTvFiles.import(context, uri) }
            if (picked == null) {
                NuvioToastController.show(getString(Res.string.live_tv_problem_not_a_playlist))
            } else {
                latest.value(picked.first, picked.second)
            }
        }
    }
    // Providers report playlists under many types, so the picker shows every file and reading it decides.
    return { launcher.launch(arrayOf("*/*")) }
}

@Composable
internal actual fun rememberLiveTvClock(): (epochMs: Long) -> String {
    val context = LocalContext.current
    return remember(context) {
        val format = DateFormat.getTimeFormat(context)
        val formatted: (Long) -> String = { format.format(Date(it)) }
        formatted
    }
}
