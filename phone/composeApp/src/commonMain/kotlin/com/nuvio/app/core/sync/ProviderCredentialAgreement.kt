package com.nuvio.app.core.sync

import com.nuvio.app.features.profiles.ProfilePinCrypto
import com.nuvio.app.foldable.ProfileValue
import kotlinx.serialization.Serializable

/**
 * What a profile's keys were in the account of [userId] when this device last synced them, as one mark per service.
 * It outlives a restart, so a key typed while offline or as a guest is told apart from one another device removed.
 */
@Serializable
internal data class ProviderCredentialAgreement(
    val userId: String = "",
    val marks: Map<String, String> = emptyMap(),
) {
    companion object {
        val stored = ProfileValue("fold_synced_keys", serializer(), ProviderCredentialAgreement())

        fun of(userId: String, snapshot: ProviderCredentialSnapshot) = ProviderCredentialAgreement(
            userId = userId,
            marks = snapshot.values.associate { it.provider to markOf(it.value) },
        )

        /** Tells keys apart without holding another copy of them. Blank for none. */
        private fun markOf(value: String): String =
            value.trim().let { if (it.isEmpty()) "" else ProfilePinCrypto.sha256Hex(it) }
    }

    /**
     * The keys both sides should have, from the [local] ones and the [remote] ones of the account of [userId].
     *
     * A key changed here since the last sync stays, and every other one follows the account. The first time, the
     * account's key wins, but no key goes away.
     */
    fun merge(
        userId: String,
        local: ProviderCredentialSnapshot,
        remote: ProviderCredentialSnapshot,
    ): ProviderCredentialSnapshot {
        val known = if (userId == this.userId) marks else emptyMap()
        val theirs = remote.values.associateBy(ProviderCredentialValue::provider)
        return local.copy(
            values = local.values.map { mine ->
                val there = theirs.getValue(mine.provider)
                val keepsMine = known[mine.provider]?.let { it != markOf(mine.value) } ?: there.value.isBlank()
                if (keepsMine) mine else there
            },
        )
    }
}
