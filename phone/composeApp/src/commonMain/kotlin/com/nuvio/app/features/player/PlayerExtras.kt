package com.nuvio.app.features.player

import com.nuvio.app.foldable.ProfileValue
import kotlinx.serialization.Serializable

/** Player settings that no Nuvio release has, kept per profile on this device. */
@Serializable
internal data class PlayerExtras(
    /** Plays without a trace: no progress, no history, nothing to trackers, servers, addons or friends. */
    val privateViewing: Boolean = false,
    /** How far in counts as watched when the credits are unknown. */
    val watchedPercent: Int = DefaultWatchedPercent,
    /** Moves the start of Skip intro, recap and credits: later when positive. */
    val skipOffsetSeconds: Int = 0,
    /** Suggests another film near the end of one. */
    val suggestFilms: Boolean = true,
    /** Ignores fingers that rest on the edges of the unfolded screen. */
    val gripGuard: Boolean = true,
    /** Lets a film fill a wide screen when only the black bars in its own picture are lost. */
    val wideFilms: Boolean = true,
    /** The pause scene names the actors in the picture, or the voices of a drawn title. */
    val onScreen: Boolean = true,
    /** Names of [PlayerButton], first to last; empty for the usual order. */
    val buttonOrder: List<String> = emptyList(),
) {
    companion object {
        const val DefaultWatchedPercent = 90
        val WatchedPercentRange = 80..99
        val SkipOffsetRange = -5..10
    }
}

internal object PlayerExtrasRepository {
    val value = ProfileValue("fold_player_extras", PlayerExtras.serializer(), PlayerExtras())

    val privateViewing: Boolean get() = value.current.privateViewing

    fun setPrivateViewing(on: Boolean) = value.update { it.copy(privateViewing = on) }
    fun setSuggestFilms(on: Boolean) = value.update { it.copy(suggestFilms = on) }
    fun setGripGuard(on: Boolean) = value.update { it.copy(gripGuard = on) }

    fun setOnScreen(on: Boolean) = value.update { it.copy(onScreen = on) }

    fun setWideFilms(on: Boolean) = value.update { it.copy(wideFilms = on) }

    fun setButtonOrder(order: List<PlayerButton>) =
        value.update { it.copy(buttonOrder = if (order == PlayerButton.entries) emptyList() else order.map(PlayerButton::name)) }

    fun setWatchedPercent(percent: Int) =
        value.update { it.copy(watchedPercent = percent.coerceIn(PlayerExtras.WatchedPercentRange)) }

    fun setSkipOffsetSeconds(seconds: Int) =
        value.update { it.copy(skipOffsetSeconds = seconds.coerceIn(PlayerExtras.SkipOffsetRange)) }

    /**
     * The fraction that counts as watched for a playback whose credits are unknown, or null for the app's own rule.
     * The default stays null, so a row it completes carries no fraction, as before this setting.
     */
    fun watchedFraction(profileId: Int): Double? =
        value.of(profileId).watchedPercent.takeIf { it != PlayerExtras.DefaultWatchedPercent }?.div(100.0)
}

/** Nothing about this playback is saved or sent. */
internal val PlayerScreenRuntime.leavesNoTrace: Boolean
    get() = isLiveTv || PlayerExtrasRepository.privateViewing
