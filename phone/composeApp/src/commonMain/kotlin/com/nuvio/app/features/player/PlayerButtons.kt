package com.nuvio.app.features.player

import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cd_stream_info
import nuvio.composeapp.generated.resources.compose_player_audio
import nuvio.composeapp.generated.resources.compose_player_chapters
import nuvio.composeapp.generated.resources.compose_player_episodes
import nuvio.composeapp.generated.resources.compose_player_sources
import nuvio.composeapp.generated.resources.compose_player_speed
import nuvio.composeapp.generated.resources.compose_player_subtitles
import nuvio.composeapp.generated.resources.player_action_video_settings
import nuvio.composeapp.generated.resources.player_buttons_picture_size
import nuvio.composeapp.generated.resources.player_next_episode
import nuvio.composeapp.generated.resources.player_quality_title
import nuvio.composeapp.generated.resources.streams_open_external_player
import nuvio.composeapp.generated.resources.submit_intro_action
import org.jetbrains.compose.resources.StringResource

/** The buttons of the player whose order can be chosen, in the usual order. A video shows only those that it has. */
internal enum class PlayerButton(val label: StringResource) {
    Quality(Res.string.player_quality_title),
    NextEpisode(Res.string.player_next_episode),
    Subtitles(Res.string.compose_player_subtitles),
    Audio(Res.string.compose_player_audio),
    Chapters(Res.string.compose_player_chapters),
    Sources(Res.string.compose_player_sources),
    Episodes(Res.string.compose_player_episodes),
    Speed(Res.string.compose_player_speed),
    PictureSize(Res.string.player_buttons_picture_size),
    ExternalPlayer(Res.string.streams_open_external_player),
    StreamInfo(Res.string.cd_stream_info),
    VideoSettings(Res.string.player_action_video_settings),
    SubmitIntro(Res.string.submit_intro_action),
    ;

    companion object {
        /** The order for stored [names]: unknown names are left out, and buttons added since come last. */
        fun order(names: List<String>): List<PlayerButton> {
            val known = names.mapNotNull { name -> entries.firstOrNull { it.name == name } }.distinct()
            return if (known.isEmpty()) entries else known + (entries - known.toSet())
        }
    }
}

/** The buttons in the viewer's [order]. One that isn't in it, such as the private viewing mark, stays in front. */
internal fun List<PlayerControlAction>.inOrder(order: List<PlayerButton>): List<PlayerControlAction> =
    if (order == PlayerButton.entries) this else sortedBy { action -> action.button?.let(order::indexOf) ?: -1 }
