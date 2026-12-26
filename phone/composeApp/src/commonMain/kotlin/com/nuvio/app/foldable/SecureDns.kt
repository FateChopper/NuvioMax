package com.nuvio.app.foldable

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.fold_secure_dns_cloudflare
import nuvio.composeapp.generated.resources.fold_secure_dns_google
import nuvio.composeapp.generated.resources.fold_secure_dns_off
import nuvio.composeapp.generated.resources.fold_secure_dns_quad9
import org.jetbrains.compose.resources.StringResource

/** Where the app's own connections look up addresses (N12): the system's DNS, or one public resolver over HTTPS. */
internal enum class SecureDns {
    Off,
    Cloudflare,
    Google,
    Quad9,
    ;

    // Not a constructor value: a text loads its entry for every language, too much work for a list the app reads as it starts.
    val label: StringResource
        get() = when (this) {
            Off -> Res.string.fold_secure_dns_off
            Cloudflare -> Res.string.fold_secure_dns_cloudflare
            Google -> Res.string.fold_secure_dns_google
            Quad9 -> Res.string.fold_secure_dns_quad9
        }
}

/** The [SecureDns] choice, one for the whole device. It is about the network, not the account, so sign-out keeps it. */
internal object SecureDnsSettings {
    private val choice = MutableStateFlow(SecureDns.Off)
    val state: StateFlow<SecureDns> = choice.asStateFlow()

    /** Reads the stored choice; [SecureDns.Off] until then. */
    fun load() {
        choice.value = SecureDns.entries.firstOrNull { it.name == SecureDnsStorage.load() } ?: SecureDns.Off
    }

    fun set(value: SecureDns) {
        if (choice.value == value) return
        choice.value = value
        SecureDnsStorage.save(value.name.takeIf { value != SecureDns.Off })
    }
}

/** The stored [SecureDns] choice on this device. */
internal expect object SecureDnsStorage {
    /** Whether the choice applies here: on Android, whose connections go through OkHttp. */
    val supported: Boolean

    fun load(): String?
    fun save(name: String?) // null deletes
}
