package com.nuvio.app.features.player.models

import android.content.Context
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.PublicKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val TAG = "ModelUpdates"

/** Loads newer models from the project's website, without a new version of the app. A set is about 600 kB. */
internal object ModelUpdates {
    private const val SITE = "https://fatechopper.github.io/NuvioMax/site/"
    private const val LARGEST_LIST = 256 shl 10
    private const val KEY_LOOKED = "looked"
    private val EVERY = 1.days
    private val AFTER_FAILURE = 15.minutes

    /** The start of the app has better things to do. */
    val AfterStart = 20.seconds
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val looking = Mutex()
    private var failedAtMs = 0L

    /** Looks at most once a day, and only when [wanted], which is asked later and off the main thread. */
    fun look(context: Context, after: Duration = Duration.ZERO, wanted: () -> Boolean = { true }) {
        scope.launch {
            delay(after)
            if (!looking.tryLock()) return@launch
            try {
                if (wanted() && due(context, System.currentTimeMillis())) lookNow(context)
            } finally {
                looking.unlock()
            }
        }
    }

    private fun due(context: Context, nowMs: Long): Boolean {
        val sinceLook = nowMs - preferences(context).getLong(KEY_LOOKED, 0L)
        // A clock that was set back doesn't stop this for years.
        val looked = sinceLook in 0 until EVERY.inWholeMilliseconds
        return !looked && nowMs - failedAtMs !in 0 until AFTER_FAILURE.inWholeMilliseconds
    }

    private fun lookNow(context: Context) {
        try {
            update(context, ::load)
            preferences(context).edit().putLong(KEY_LOOKED, System.currentTimeMillis()).apply()
        } catch (error: Exception) {
            // Offline, or the website has a bad day. The models on the device go on working.
            Log.i(TAG, "No news about models", error)
            failedAtMs = System.currentTimeMillis()
        }
    }

    /** Returns whether there are new models now. [load] gets a place on the website and the most it may hold. */
    fun update(context: Context, load: (place: String, limit: Int) -> ByteArray, key: PublicKey = ModelsKey): Boolean {
        val feed = ModelFeed.parse(load("models.json", LARGEST_LIST).decodeToString())
        val (signed, catalogue) = feed.newest(key) ?: return false
        if (!ModelStore.wants(context, catalogue.number)) return false
        val have = ModelStore.current(context)
        val files = catalogue.needed.associateWith { file ->
            // Most sets change one model.
            val same = have.catalogue.files[file]?.takeIf { it == catalogue.files.getValue(file) && file in have.catalogue.needed }
            val bytes = if (same != null) {
                modelBytes(context, file, have.folder?.path)
            } else {
                load("models/${catalogue.number}/$file", catalogue.files.getValue(file).size)
            }
            bytes.also { catalogue.check(file, it) }
        }
        ModelStore.add(context, signed, catalogue, files)
        Log.i(TAG, "Models are now set ${catalogue.number}")
        return true
    }

    private fun load(place: String, limit: Int): ByteArray {
        val connection = URL(SITE + place).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("$place: ${connection.responseCode}")
            return connection.inputStream.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(16 shl 10)
                while (true) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    if (bytes.size() + count > limit) throw IOException("$place is larger than expected")
                    bytes.write(chunk, 0, count)
                }
                bytes.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }
}
