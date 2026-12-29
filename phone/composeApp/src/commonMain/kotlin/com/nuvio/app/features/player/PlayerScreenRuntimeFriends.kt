package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.nuvio.app.features.friends.FriendsRepository
import com.nuvio.app.features.friends.PlaybackMoment
import com.nuvio.app.features.friends.followPlayback

/** Tells friends what plays here, only while this profile shares. */
@Composable
internal fun PlayerScreenRuntime.BindFriendsSharing() {
    val friends by FriendsRepository.state.collectAsState()
    val sharing = friends.snapshot?.me?.sharing == true
    val key = partyKey
    val private = PlayerExtrasRepository.value.collect().privateViewing
    LaunchedEffect(sharing, private, key) {
        if (!sharing || private) return@LaunchedEffect
        followPlayback(
            read = { playbackSnapshot.let { PlaybackMoment(it.isPlaying, it.positionMs, it.durationMs) } },
            report = { finished -> FriendsRepository.report(currentPartyMedia(), finished) },
        )
    }
}
