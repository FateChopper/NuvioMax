package com.nuvio.app.features.cast

import android.os.SystemClock
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Plays on a TV with Google's own receiver, over the Cast v2 protocol. The app speaks it itself, so it
 * needs neither Google's closed library nor Play services.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CastV2Session(
    private val open: () -> Socket,
    private val relay: (Socket) -> CastRelay,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val onClosed: () -> Unit = {},
) : CastSession {
    private val _playback = MutableStateFlow(CastPlayback())
    override val playback: StateFlow<CastPlayback> = _playback.asStateFlow()

    // Everything below runs one step at a time on this scope.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val steps = Channel<() -> Unit>(Channel.UNLIMITED)
    private var output: OutputStream? = null
    private var shares: CastRelay? = null
    private var requestId = 0
    private var transport: String? = null
    private var receiverSession: String? = null
    private var mediaSession: Int? = null
    private var media: CastMedia? = null
    private var ways = emptyList<Pair<String, String>>()
    private var way = 0
    private var loadRequest: Int? = null
    private var loadTimeout: Job? = null
    private var launching: Job? = null
    @Volatile private var positionAt = 0L to 0L
    private val loads = AtomicInteger()

    // What the viewer wants, for whatever was asked while the TV was still opening the video.
    private var wantPlay = true
    private var wantSpeed = 1f
    private var wantSeek: Long? = null
    private var sentPlay = true
    @Volatile private var closed = false

    init {
        scope.launch { for (step in steps) runCatching(step).onFailure { if (it is CancellationException) throw it } }
        scope.launch(Dispatchers.IO) { stayConnected() }
    }

    override fun positionMs(): Long {
        val playback = _playback.value
        val (position, at) = positionAt
        if (!playback.playing || playback.loading) return position
        val moved = position + ((now() - at) * playback.speed).toLong()
        return if (playback.durationMs > 0) moved.coerceAtMost(playback.durationMs) else moved
    }

    override fun load(media: CastMedia): Int {
        val number = loads.incrementAndGet()
        step { begin(media, number) }
        return number
    }

    private fun begin(media: CastMedia, number: Int) {
        this.media = media
        wantPlay = media.play
        wantSeek = null
        ways = emptyList()
        way = 0
        mediaSession = null
        place(media.startPositionMs)
        _playback.update { it.copy(load = number, loading = true, playing = false, ended = false, durationMs = 0L, problem = null) }
        if (transport != null) loadNow()
    }

    override fun play() = control("PLAY") { _playback.update { it.copy(playing = true) } }
    override fun pause() = control("PAUSE") {
        val position = positionMs()
        _playback.update { it.copy(playing = false) }
        place(position)
    }

    override fun seekTo(positionMs: Long) = step {
        val target = positionMs.coerceAtLeast(0L)
        place(target)
        if (mediaSession == null) wantSeek = target.takeIf { loadRequest != null }
        else sendMedia("SEEK") { put("currentTime", target / 1000.0) }
    }

    override fun setSpeed(speed: Float) = step {
        // What the default receiver takes.
        val rate = speed.coerceIn(0.5f, 2f)
        place(positionMs())
        wantSpeed = rate
        _playback.update { it.copy(speed = rate) }
        sendMedia("SET_PLAYBACK_RATE") { put("playbackRate", rate) }
    }

    override fun setVolume(volume: Float) = step {
        val level = volume.coerceIn(0f, 1f)
        _playback.update { it.copy(volume = level) }
        request(ReceiverId, Receiver, "SET_VOLUME") { putJsonObject("volume") { put("level", level) } }
    }

    override fun setMuted(muted: Boolean) = step {
        _playback.update { it.copy(muted = muted) }
        request(ReceiverId, Receiver, "SET_VOLUME") { putJsonObject("volume") { put("muted", muted) } }
    }

    override fun close() {
        if (closed) return
        closed = true
        step {
            receiverSession?.let { id -> request(ReceiverId, Receiver, "STOP") { put("sessionId", id) } }
            runCatching { send(ReceiverId, Connection, buildJsonObject { put("type", "CLOSE") }) }
            runCatching { output?.close() }
            shares?.close()
            scope.cancel()
            onClosed()
        }
    }

    private fun step(block: () -> Unit) {
        steps.trySend(block)
    }

    private fun control(type: String, then: () -> Unit) = step {
        wantPlay = type == "PLAY"
        if (wantPlay && _playback.value.ended) return@step replay()
        then()
        sendMedia(type)
    }

    /** The TV forgets a video that has ended, so it opens it again. */
    private fun replay() {
        val playback = _playback.value
        if (positionMs() >= playback.durationMs - 1_000) place(0L)
        _playback.update { it.copy(loading = true, ended = false) }
        if (transport != null) loadNow()
    }

    private fun place(positionMs: Long) {
        positionAt = positionMs to now()
    }

    /** Connects, and again after a short break in the network: the TV plays on meanwhile. */
    private suspend fun stayConnected() {
        var failures = 0
        while (scope.isActive && !closed) {
            val socket = try {
                runInterruptible(Dispatchers.IO) { open() }
            } catch (_: IOException) {
                null
            }
            if (socket != null) {
                val beat = scope.launch {
                    while (true) {
                        delay(BeatMs)
                        send(ReceiverId, Heartbeat, buildJsonObject { put("type", "PING") })
                        if (mediaSession != null) sendMedia("GET_STATUS")
                    }
                }
                try {
                    step { connected(socket) }
                    socket.soTimeout = SilenceMs
                    val input = DataInputStream(socket.getInputStream().buffered())
                    while (true) {
                        val message = CastMessage.read(input) ?: continue
                        failures = 0
                        step { received(message) }
                    }
                } catch (_: IOException) {
                    // Lost, or closed by us.
                } finally {
                    beat.cancel()
                    runCatching { socket.close() }
                    step { disconnected() }
                }
            }
            if (closed) return
            if (++failures > MaxFailures) {
                _playback.update { it.copy(connected = false, loading = false, playing = false, problem = CastProblem.Unreachable) }
                return
            }
            delay(RetryMs)
        }
    }

    private fun connected(socket: Socket) {
        output = socket.getOutputStream()
        if (shares == null) shares = relay(socket)
        send(ReceiverId, Connection, buildJsonObject { put("type", "CONNECT") })
        // After a break the player may still be there.
        if (receiverSession != null) request(ReceiverId, Receiver, "GET_STATUS")
        else request(ReceiverId, Receiver, "LAUNCH") { put("appId", DefaultReceiver) }
        launching?.cancel()
        launching = scope.launch {
            delay(LaunchMs)
            step { if (transport == null && _playback.value.problem == null) finished(CastProblem.Unreachable) }
        }
    }

    private fun disconnected() {
        launching?.cancel()
        output = null
        transport = null
    }

    private fun received(message: CastMessage) {
        val body = runCatching { Json.parseToJsonElement(message.payload).jsonObject }.getOrNull() ?: return
        val type = body.text("type")
        when (message.namespace) {
            Heartbeat -> if (type == "PING") send(message.source, Heartbeat, buildJsonObject { put("type", "PONG") })
            Connection -> if (type == "CLOSE" && message.source == transport) finished(CastProblem.Ended)
            Receiver -> when (type) {
                "RECEIVER_STATUS" -> receiverStatus(body["status"] as? JsonObject ?: return)
                "LAUNCH_ERROR" -> finished(CastProblem.Unreachable)
            }
            Media -> when (type) {
                "MEDIA_STATUS" -> ((body["status"] as? JsonArray)?.firstOrNull() as? JsonObject)?.let { mediaStatus(it, body.number("requestId")?.toInt()) }
                "LOAD_FAILED", "LOAD_CANCELLED", "INVALID_REQUEST", "ERROR" ->
                    if (loadRequest != null && body.number("requestId")?.toInt() == loadRequest) tryNextWay()
            }
        }
    }

    private fun receiverStatus(status: JsonObject) {
        (status["volume"] as? JsonObject)?.let { volume ->
            _playback.update {
                it.copy(
                    volume = (volume["level"] as? JsonPrimitive)?.floatOrNull ?: it.volume,
                    muted = (volume["muted"] as? JsonPrimitive)?.booleanOrNull ?: it.muted,
                )
            }
        }
        val app = (status["applications"] as? JsonArray)?.filterIsInstance<JsonObject>()?.firstOrNull { it.text("appId") == DefaultReceiver }
        val session = app?.text("sessionId")
        if (session == null) {
            // Somebody started something else on the TV, or turned it off.
            if (receiverSession != null) finished(CastProblem.Ended)
            return
        }
        val returned = receiverSession == session && mediaSession != null
        if (receiverSession == session && transport != null) return
        receiverSession = session
        transport = app.text("transportId") ?: return
        _playback.update { it.copy(connected = true) }
        send(transport.orEmpty(), Connection, buildJsonObject { put("type", "CONNECT") })
        if (returned) sendMedia("GET_STATUS") else if (media != null) loadNow()
    }

    private fun loadNow() {
        val media = media ?: return
        val shares = shares ?: return
        if (ways.isEmpty()) {
            val type = castContentType(media.url, media.streamType)
            ways = buildList {
                if (canCastDirectly(media.url, media.headers)) add(media.url to type)
                // The parts of a DASH video are named in ways only the TV works out, so those can't go through here.
                if (type == "application/dash+xml") return@buildList
                val shared = shares.share(media.url, media.headers, type)
                add(shared to type)
                // Many TVs play Matroska, but only when it isn't called that.
                if (type == "video/x-matroska") add(shared to "video/mp4")
            }
        }
        val (url, type) = ways.getOrNull(way) ?: return finished(CastProblem.CannotPlay)
        val captions = media.captions?.let { shares.shareText(it, "text/vtt; charset=utf-8") }
        mediaSession = null
        sentPlay = wantPlay
        loadTimeout?.cancel()
        loadRequest = request(transport ?: return, Media, "LOAD") {
            put("sessionId", receiverSession)
            put("autoplay", wantPlay)
            put("currentTime", positionAt.first / 1000.0)
            putJsonObject("media") {
                put("contentId", url)
                put("contentUrl", url)
                put("contentType", type)
                put("streamType", if (media.isLive) "LIVE" else "BUFFERED")
                putJsonObject("metadata") {
                    put("metadataType", 0)
                    put("title", media.title)
                    media.subtitle?.let { put("subtitle", it) }
                    media.artworkUrl?.takeIf { it.startsWith("http") }?.let { art -> putJsonArray("images") { addJsonObject { put("url", art) } } }
                }
                if (captions != null) {
                    putJsonArray("tracks") {
                        addJsonObject {
                            put("trackId", CaptionsTrack)
                            put("type", "TEXT")
                            put("subtype", "SUBTITLES")
                            put("trackContentId", captions)
                            put("trackContentType", "text/vtt")
                            put("name", "Nuvio")
                            put("language", "en")
                        }
                    }
                    putJsonObject("textTrackStyle") {
                        put("backgroundColor", "#00000000")
                        put("foregroundColor", "#FFFFFFFF")
                        put("edgeType", "OUTLINE")
                        put("edgeColor", "#000000FF")
                    }
                }
            }
            if (captions != null) putJsonArray("activeTrackIds") { add(CaptionsTrack) }
        }
        loadTimeout = scope.launch {
            delay(LoadMs)
            step { if (loadRequest != null) tryNextWay() }
        }
    }

    private fun tryNextWay() {
        loadRequest = null
        loadTimeout?.cancel()
        if (++way < ways.size) loadNow() else finished(CastProblem.CannotPlay)
    }

    private fun mediaStatus(status: JsonObject, request: Int?) {
        val session = status.number("mediaSessionId")?.toInt() ?: return
        val state = status.text("playerState")
        val reason = status.text("idleReason")
        if (loadRequest != null) {
            // Reports on what played before still come in.
            if (request != loadRequest && !(state == "IDLE" && reason == "ERROR")) return
            if (state == "IDLE" && reason == "ERROR") return tryNextWay()
            loadRequest = null
            loadTimeout?.cancel()
            mediaSession = session
            if (state != "IDLE") catchUp()
        }
        if (session != mediaSession) return
        val seconds = status.number("currentTime")
        if (state == "IDLE") {
            when (reason) {
                "FINISHED" -> {
                    mediaSession = null
                    place(_playback.value.durationMs)
                    _playback.update { it.copy(loading = false, playing = false, ended = true) }
                }
                "ERROR" -> tryNextWay()
                "CANCELLED", "INTERRUPTED" -> finished(CastProblem.Ended)
            }
            return
        }
        val duration = ((status["media"] as? JsonObject)?.number("duration"))?.takeIf { it.isFinite() && it > 0 }?.let { (it * 1000).toLong() }
        if (seconds != null) place((seconds * 1000).toLong())
        _playback.update {
            it.copy(
                connected = true,
                loading = state == "BUFFERING" || state == "LOADING",
                playing = state != "PAUSED",
                ended = false,
                durationMs = duration ?: it.durationMs,
                speed = status.number("playbackRate")?.toFloat()?.takeIf { rate -> rate > 0f } ?: it.speed,
                problem = null,
            )
        }
    }

    /** Tells the TV what was asked of it while it was opening the video. */
    private fun catchUp() {
        wantSeek?.let { target -> sendMedia("SEEK") { put("currentTime", target / 1000.0) } }
        wantSeek = null
        if (wantSpeed != 1f) sendMedia("SET_PLAYBACK_RATE") { put("playbackRate", wantSpeed) }
        if (wantPlay != sentPlay) sendMedia(if (wantPlay) "PLAY" else "PAUSE")
    }

    private fun finished(problem: CastProblem) {
        place(positionMs())
        loadTimeout?.cancel()
        loadRequest = null
        mediaSession = null
        _playback.update { it.copy(loading = false, playing = false, problem = problem) }
    }

    private fun sendMedia(type: String, build: JsonObjectBuilder.() -> Unit = {}) {
        val session = mediaSession ?: return
        request(transport ?: return, Media, type) {
            put("mediaSessionId", session)
            build()
        }
    }

    private fun request(destination: String, namespace: String, type: String, build: JsonObjectBuilder.() -> Unit = {}): Int {
        val id = ++requestId
        send(destination, namespace, buildJsonObject {
            put("type", type)
            put("requestId", id)
            build()
        })
        return id
    }

    private fun send(destination: String, namespace: String, body: JsonObject) {
        try {
            output?.let { CastMessage(Sender, destination, namespace, body.toString()).writeTo(it) }
        } catch (_: IOException) {
            // The reader notices, and connects again.
        }
    }

    private fun JsonObject.text(name: String) = (get(name) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.number(name: String) = (get(name) as? JsonPrimitive)?.doubleOrNull

    private companion object {
        const val Sender = "sender-0"
        const val ReceiverId = "receiver-0"
        const val DefaultReceiver = "CC1AD845"
        const val Connection = "urn:x-cast:com.google.cast.tp.connection"
        const val Heartbeat = "urn:x-cast:com.google.cast.tp.heartbeat"
        const val Receiver = "urn:x-cast:com.google.cast.receiver"
        const val Media = "urn:x-cast:com.google.cast.media"
        const val CaptionsTrack = 1
        const val BeatMs = 5_000L
        const val SilenceMs = 15_000
        const val LoadMs = 60_000L
        const val LaunchMs = 25_000L
        const val RetryMs = 1_500L
        const val MaxFailures = 4
    }
}
