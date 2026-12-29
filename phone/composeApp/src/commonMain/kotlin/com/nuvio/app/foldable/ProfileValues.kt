package com.nuvio.app.foldable

import com.nuvio.app.core.sync.LiveTvAgreement
import com.nuvio.app.core.sync.ProviderCredentialAgreement
import com.nuvio.app.features.downloads.KeptShows
import com.nuvio.app.features.player.PlayerExtrasRepository
import com.nuvio.app.features.player.RepairMemory
import com.nuvio.app.features.streams.LastPlayedStreams
import com.nuvio.app.features.streams.PinnedStreamSources
import com.nuvio.app.features.streams.SmartStreamSettingsRepository
import com.nuvio.app.features.streams.SourceFailures
import kotlinx.serialization.json.JsonObject

/** Every [ProfileValue], for sign-out and for deleted profiles. */
internal object ProfileValues {
    private val settings: List<ProfileValue<*>> = listOf(
        SmartStreamSettingsRepository.value,
        PinnedStreamSources.value,
        PlayerExtrasRepository.value,
    )
    private val all = settings + LastPlayedStreams.value + SourceFailures.value + KeptShows.value + RepairMemory.value +
        ProviderCredentialAgreement.stored + LiveTvAgreement.stored

    fun forgetProfile(profileId: Int) = all.forEach { it.forgetProfile(profileId) }

    /** What a settings backup holds: what the user chose, not what they watched. */
    fun export(): JsonObject = JsonObject(settings.mapNotNull { it.export() }.toMap())

    fun import(values: JsonObject) = settings.forEach { it.import(values) }

    fun clearLocalState() = all.forEach { it.clearLocalState() }
}
