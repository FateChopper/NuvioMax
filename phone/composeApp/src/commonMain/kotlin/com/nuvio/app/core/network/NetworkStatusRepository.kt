package com.nuvio.app.core.network

import androidx.compose.runtime.Composable
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.foldable.supportsAccountSignIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_check_connection
import nuvio.composeapp.generated.resources.details_servers_unreachable
import nuvio.composeapp.generated.resources.network_cannot_reach_servers
import nuvio.composeapp.generated.resources.network_connection_issue
import nuvio.composeapp.generated.resources.network_no_internet_connection
import nuvio.composeapp.generated.resources.network_please_check_connection
import org.jetbrains.compose.resources.stringResource

enum class NetworkCondition {
    Unknown,
    Checking,
    Online,
    NoInternet,
    ServersUnreachable,
}

data class NetworkStatusUiState(
    val condition: NetworkCondition = NetworkCondition.Unknown,
) {
    val isOnline: Boolean
        get() = condition == NetworkCondition.Online

    val isOfflineLike: Boolean
        get() = condition == NetworkCondition.NoInternet || condition == NetworkCondition.ServersUnreachable
}

@Composable
fun NetworkCondition.titleForEmptyState(): String =
    when (this) {
        NetworkCondition.ServersUnreachable -> stringResource(Res.string.network_cannot_reach_servers)
        NetworkCondition.NoInternet -> stringResource(Res.string.network_no_internet_connection)
        else -> stringResource(Res.string.network_connection_issue)
    }

@Composable
fun NetworkCondition.messageForEmptyState(): String =
    when (this) {
        NetworkCondition.ServersUnreachable -> stringResource(Res.string.details_servers_unreachable)
        NetworkCondition.NoInternet -> stringResource(Res.string.details_check_connection)
        else -> stringResource(Res.string.network_please_check_connection)
    }

object NetworkStatusRepository {
    private const val REQUEST_TIMEOUT_MS = 4_500L
    private const val SLOW_REQUEST_TIMEOUT_MS = 12_000L
    private const val FOREGROUND_REFRESH_DELAY_MS = 6_000L
    private const val FOREGROUND_FAILURE_CONFIRM_DELAY_MS = 2_000L
    private const val PUBLIC_PROBE_PRIMARY = "https://www.gstatic.com/generate_204"
    private const val PUBLIC_PROBE_FALLBACK = "https://cloudflare.com/cdn-cgi/trace"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(NetworkStatusUiState())
    val uiState: StateFlow<NetworkStatusUiState> = _uiState.asStateFlow()

    private var started = false
    private var probeInFlight = false
    private var pendingProbeAfterCurrent = false
    private var pendingProbeConfirmFailures = false
    private var foregroundRefreshJob: Job? = null
    private var recoveryJob: Job? = null
    private var recoveryChecks = 0

    fun ensureStarted() {
        if (started) return
        started = true
        requestRefresh(force = true)
    }

    fun requestForegroundRefresh() {
        ensureStarted()
        foregroundRefreshJob?.cancel()
        foregroundRefreshJob = scope.launch {
            delay(FOREGROUND_REFRESH_DELAY_MS)
            requestRefresh(force = true, confirmFailures = true)
        }
    }

    fun requestRefresh(force: Boolean = false, confirmFailures: Boolean = false) {
        recoveryChecks = 0
        refresh(force, confirmFailures)
    }

    private fun refresh(force: Boolean, confirmFailures: Boolean) {
        if (!started) started = true
        if (probeInFlight) {
            if (force) {
                pendingProbeAfterCurrent = true
                pendingProbeConfirmFailures = pendingProbeConfirmFailures || confirmFailures
            }
            return
        }

        scope.launch {
            var nextConfirmFailures = confirmFailures
            do {
                val runConfirmFailures = nextConfirmFailures || pendingProbeConfirmFailures
                nextConfirmFailures = false
                pendingProbeAfterCurrent = false
                pendingProbeConfirmFailures = false
                probeInFlight = true
                runProbe(confirmFailures = runConfirmFailures)
                probeInFlight = false
            } while (pendingProbeAfterCurrent)
        }
    }

    /** Asks now, for work that goes on while nobody is looking at the app. */
    suspend fun check(): NetworkCondition {
        started = true
        runProbe(confirmFailures = true)
        return _uiState.value.condition
    }

    private suspend fun runProbe(confirmFailures: Boolean) {
        if (_uiState.value.condition == NetworkCondition.Unknown) {
            _uiState.value = NetworkStatusUiState(condition = NetworkCondition.Checking)
        }

        val previousCondition = _uiState.value.condition
        val confirms = confirmFailures && previousCondition == NetworkCondition.Online
        var nextCondition = probeCondition(patient = !confirms)
        if (confirms && nextCondition.isOfflineLike()) {
            delay(FOREGROUND_FAILURE_CONFIRM_DELAY_MS)
            nextCondition = probeCondition(patient = true)
        }

        _uiState.value = NetworkStatusUiState(condition = nextCondition)
        if (nextCondition.isOfflineLike()) checkAgainLater() else recoveryChecks = 0
    }

    /** Notices by itself when the connection is back, while a page is there to show it. */
    private fun checkAgainLater() {
        recoveryJob?.cancel()
        recoveryJob = scope.launch {
            delay(networkRecoveryDelayMs(recoveryChecks++))
            _uiState.subscriptionCount.first { it > 0 }
            refresh(force = true, confirmFailures = false)
        }
    }

    private suspend fun probeCondition(patient: Boolean): NetworkCondition {
        val internetReachable = probePublicInternet(patient)
        if (!internetReachable) {
            return NetworkCondition.NoInternet
        }

        // Guest-only builds have no account backend to probe.
        if (!ServerConfigurationRepository.active.value.supportsAccountSignIn()) {
            return NetworkCondition.Online
        }

        val supabaseReachable = SupabaseEndpointConfig.restEndpointUrls().any { url ->
            probeReachable(
                url = url,
                headers = mapOf("apikey" to ServerConfigurationRepository.active.value.publishableKey),
            )
        }
        if (!supabaseReachable) {
            return NetworkCondition.ServersUnreachable
        }

        return NetworkCondition.Online
    }

    /** A slow connection is not a missing one: when nothing answered in time, both addresses get longer once more. */
    private suspend fun probePublicInternet(patient: Boolean): Boolean {
        val reached = probePublicInternet(REQUEST_TIMEOUT_MS)
        return reached ?: (patient && probePublicInternet(SLOW_REQUEST_TIMEOUT_MS) == true)
    }

    /** Whether one of the two answered; null when time ran out for one of them first. */
    private suspend fun probePublicInternet(timeoutMs: Long): Boolean? {
        val answers = listOf(PUBLIC_PROBE_PRIMARY, PUBLIC_PROBE_FALLBACK)
            .map { url -> flow { emit(withTimeoutOrNull(timeoutMs) { reaches(url) }) } }
            .merge()
        var ranOut = false
        val reached = answers.onEach { if (it == null) ranOut = true }.firstOrNull { it == true }
        return reached ?: if (ranOut) null else false
    }

    private suspend fun probeReachable(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): Boolean = withTimeoutOrNull(SLOW_REQUEST_TIMEOUT_MS) { reaches(url, headers) } == true

    private suspend fun reaches(url: String, headers: Map<String, String> = emptyMap()): Boolean {
        val response = runCatching {
            httpRequestRaw(
                method = "GET",
                url = url,
                headers = headers,
                body = "",
            )
        }.getOrNull()
        return response != null && response.status in 100..599
    }

    private fun NetworkCondition.isOfflineLike(): Boolean =
        this == NetworkCondition.NoInternet || this == NetworkCondition.ServersUnreachable
}

/** How long to wait before looking again whether the connection is back: soon at first, then at most once a minute. */
internal fun networkRecoveryDelayMs(checks: Int): Long = (5_000L shl checks.coerceIn(0, 4)).coerceAtMost(60_000L)
