package com.nuvio.app.features.livetv

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Live TV isn't offered on iOS yet, so its wall never opens there. */
@Composable
internal actual fun LiveTvWallPicture(
    channel: LiveTvChannel,
    attempt: Int,
    sound: Boolean,
    playing: Boolean,
    onState: (WallTileState) -> Unit,
    modifier: Modifier,
) = Unit

@Composable
internal actual fun LiveTvWallAudio(playing: Boolean, onPlayingChange: (Boolean) -> Unit) = Unit
