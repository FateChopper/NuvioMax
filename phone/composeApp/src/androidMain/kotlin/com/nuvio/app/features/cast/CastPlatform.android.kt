package com.nuvio.app.features.cast

import android.annotation.SuppressLint
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import com.nuvio.app.features.player.PlayerPlaybackNetworking
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

actual object CastPlatform {
    private const val ServiceType = "_googlecast._tcp"
    private const val ConnectMs = 6_000
    private var context: Context? = null

    fun initialize(context: Context) {
        this.context = context.applicationContext
    }

    actual val available: Boolean
        get() = context != null

    @Suppress("DEPRECATION") // The replacement for resolveService needs Android 14.
    actual fun devices(): Flow<List<CastDevice>> = callbackFlow {
        val nsd = context?.getSystemService(NsdManager::class.java)
        val found = LinkedHashMap<String, CastDevice>()
        val waiting = ArrayDeque<NsdServiceInfo>()
        var resolving = false
        val lock = Any()

        fun publish() = trySend(synchronized(lock) { found.values.distinctBy { it.id }.sortedBy { it.name.lowercase() } })

        // Android resolves one at a time.
        fun next() {
            val service = synchronized(lock) {
                if (resolving) return
                waiting.removeFirstOrNull()?.also { resolving = true } ?: return
            }
            fun done() {
                synchronized(lock) { resolving = false }
                next()
            }
            val listener = object : NsdManager.ResolveListener {
                override fun onServiceResolved(info: NsdServiceInfo) {
                    castDevice(info)?.let { synchronized(lock) { found[service.serviceName] = it } }
                    publish()
                    done()
                }

                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = done()
            }
            runCatching { nsd?.resolveService(service, listener) }.onFailure { done() }
        }

        val discovery = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                synchronized(lock) { waiting += info }
                next()
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                synchronized(lock) { found -= info.serviceName }
                publish()
            }

            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(type: String, errorCode: Int) = Unit
        }
        runCatching { nsd?.discoverServices(ServiceType, NsdManager.PROTOCOL_DNS_SD, discovery) }
        awaitClose { runCatching { nsd?.stopServiceDiscovery(discovery) } }
    }

    actual fun connect(device: CastDevice): CastSession {
        val context = checkNotNull(context)
        val locks = CastLocks(context)
        CastService.start(context, device.name)
        return CastV2Session(
            open = { castSocket(device) },
            relay = { socket -> CastRelay(PlayerPlaybackNetworking.loopbackPlaybackHttpClient, socket.localAddress) },
            onClosed = {
                locks.release()
                CastService.stop(context)
            },
        )
    }

    // A cast device signs its own certificate, so there is no authority to ask about it. Only this socket trusts it.
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object DeviceTrust : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun castSocket(device: CastDevice): Socket {
        val plain = Socket()
        try {
            plain.connect(InetSocketAddress(device.host, device.port), ConnectMs)
            plain.soTimeout = ConnectMs
            plain.tcpNoDelay = true
            val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(DeviceTrust), SecureRandom()) }
            return tls.socketFactory.createSocket(plain, device.host, device.port, true).also {
                (it as javax.net.ssl.SSLSocket).startHandshake()
            }
        } catch (error: Exception) {
            plain.close()
            throw error as? java.io.IOException ?: java.io.IOException(error)
        }
    }
}

/** Keeps the network and the relay awake with the screen off. */
private class CastLocks(context: Context) {
    private val wifi = context.getSystemService(WifiManager::class.java)
        ?.createWifiLock(@Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF, "nuvio:cast") // The low-latency one only works with the screen on.
    private val power = context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nuvio:cast")

    init {
        runCatching { wifi?.acquire() }
        runCatching { power?.acquire(MaxMs) }
    }

    fun release() {
        runCatching { if (wifi?.isHeld == true) wifi.release() }
        runCatching { if (power?.isHeld == true) power.release() }
    }

    private companion object {
        const val MaxMs = 8 * 60 * 60 * 1000L
    }
}

private fun castDevice(info: NsdServiceInfo): CastDevice? {
    val addresses = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else @Suppress("DEPRECATION") listOfNotNull(info.host)
    val host = (addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull())?.hostAddress ?: return null
    fun text(key: String) = info.attributes[key]?.decodeToString().orEmpty()
    return castDevice(text("id").ifBlank { info.serviceName }, text("fn").ifBlank { info.serviceName }, text("md"), text("ca"), host, info.port)
}

/** Null for speakers, which have no screen. */
internal fun castDevice(id: String, name: String, model: String, capabilities: String, host: String, port: Int): CastDevice? {
    val able = capabilities.toIntOrNull()
    if (able != null && able and 1 == 0) return null
    return CastDevice(id, name, model, host, port)
}
