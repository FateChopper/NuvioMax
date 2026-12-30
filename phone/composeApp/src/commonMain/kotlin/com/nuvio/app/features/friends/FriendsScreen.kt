package com.nuvio.app.features.friends

import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import com.nuvio.app.foldable.motion.ComesAndGoes
import com.nuvio.app.foldable.motion.fadesIn
import com.nuvio.app.foldable.motion.ComingAndGoing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.NuvioIconActionButton
import com.nuvio.app.core.ui.NuvioPosterCard
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioPlatformExtraTopPadding
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.pageTop
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsSection
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.foldable.FoldWidthClass
import com.nuvio.app.foldable.HingeSplit
import com.nuvio.app.foldable.glass.foldScreenBackground
import com.nuvio.app.foldable.hasVerticalHinge
import com.nuvio.app.foldable.of
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.friends_accept
import nuvio.composeapp.generated.resources.friends_decline
import nuvio.composeapp.generated.resources.friends_empty
import nuvio.composeapp.generated.resources.friends_invite_decline
import nuvio.composeapp.generated.resources.friends_invite_from
import nuvio.composeapp.generated.resources.friends_invite_join
import nuvio.composeapp.generated.resources.friends_invites_title
import nuvio.composeapp.generated.resources.friends_loading
import nuvio.composeapp.generated.resources.friends_picks_empty
import nuvio.composeapp.generated.resources.friends_picks_title
import nuvio.composeapp.generated.resources.friends_request_received
import nuvio.composeapp.generated.resources.friends_request_sent
import nuvio.composeapp.generated.resources.friends_requests_title
import nuvio.composeapp.generated.resources.friends_title
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FriendsScreen(
    initialCode: String,
    onBack: () -> Unit,
    onOpen: (type: String, id: String, title: String, poster: String?) -> Unit,
    onJoinParty: (code: String) -> Unit,
) {
    val state by FriendsRepository.state.collectAsStateWithLifecycle()
    val watched by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val progress by WatchProgressRepository.uiState.collectAsStateWithLifecycle()
    val seen = remember(watched.items, progress.entries) {
        watched.items.mapTo(HashSet()) { it.id }.apply { progress.entries.mapTo(this) { it.parentMetaId } }
    }
    DisposableEffect(Unit) {
        FriendsRepository.pageOpen.value = true
        onDispose { FriendsRepository.pageOpen.value = false }
    }
    FriendsContent(state, seen, initialCode, onBack, onOpen, onJoinParty)
}

@Composable
internal fun FriendsContent(
    state: FriendsUiState,
    seen: Set<String>,
    initialCode: String,
    onBack: () -> Unit,
    onOpen: (type: String, id: String, title: String, poster: String?) -> Unit,
    onJoinParty: (code: String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val runner = rememberFriendsRunner()
    val snapshot = state.snapshot
    val statusBarTop = WindowInsets.pageTop.asPaddingValues().calculateTopPadding()
    val open = { media: FriendMedia -> onOpen(media.type, media.id, media.title, posterOf(media.id, media.poster)) }
    var selected by remember { mutableStateOf<String?>(null) }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .foldScreenBackground(tokens.colors.background)
            .imePadding()
            .padding(top = tokens.spacing.screenTop + statusBarTop + nuvioPlatformExtraTopPadding)
            .padding(horizontal = tokens.spacing.screenHorizontal),
    ) {
        val wide = snapshot != null && (hasVerticalHinge() || FoldWidthClass.of(maxWidth) != FoldWidthClass.Compact)
        val paneWidth = maxWidth / 2
        var waited by remember { mutableStateOf(snapshot == null) }
        LaunchedEffect(snapshot == null) {
            if (snapshot == null) return@LaunchedEffect
            // Folding shows the other layout, which was not waited for.
            delay(ArrivalMillis)
            waited = false
        }
        Column(Modifier.fillMaxSize()) {
            NuvioScreenHeader(title = stringResource(Res.string.friends_title), onBack = onBack, includeStatusBarPadding = false)
            when {
                snapshot == null -> Pane(Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally)) {
                    if (state.joined) Waiting(state.problem) else Intro(runner)
                    DiscordSettings()
                }
                wide -> HingeSplit(
                    modifier = Modifier.weight(1f).fadesIn(waited),
                    fallbackStartWidth = paneWidth,
                    start = {
                        Pane(Modifier.padding(end = PaneGap)) {
                            Column {
                                Requests(snapshot, runner)
                                FriendsList(snapshot, state.problem) { selected = it.id }
                            }
                            AddFriend(snapshot.me, initialCode, runner)
                            Privacy(snapshot, runner)
                            DiscordSettings()
                        }
                    },
                    end = {
                        Pane(Modifier.padding(start = PaneGap)) {
                            Column {
                                Invites(snapshot, runner, onJoinParty)
                                Picks(snapshot, seen, wrap = true, open)
                            }
                        }
                    },
                )
                else -> Pane(Modifier.weight(1f).fadesIn(waited)) {
                    Column {
                        Invites(snapshot, runner, onJoinParty)
                        Requests(snapshot, runner)
                        FriendsList(snapshot, state.problem) { selected = it.id }
                    }
                    Picks(snapshot, seen, wrap = false, open)
                    AddFriend(snapshot.me, initialCode, runner)
                    Privacy(snapshot, runner)
                    DiscordSettings()
                }
            }
        }
    }
    snapshot?.friends?.firstOrNull { it.id == selected }?.let { friend ->
        FriendSheet(friend, runner, onDismiss = { selected = null }) { media ->
            selected = null
            open(media)
        }
    }
}

@Composable
private fun Pane(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Column(
    modifier = modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(top = 12.dp, bottom = nuvioSafeBottomPadding(MaterialTheme.nuvio.spacing.screenBottom)),
    verticalArrangement = Arrangement.spacedBy(SectionGap),
) { content() }

@Composable
private fun Waiting(problem: FriendsProblem?) =
    Note(stringResource(problem?.messageRes ?: Res.string.friends_loading), Modifier.padding(vertical = 24.dp))

@Composable
private fun Invites(now: FriendsSnapshot, runner: FriendsRunner, onJoinParty: (String) -> Unit) = ComesAndGoes(
    now.takeIf { it.invites.isNotEmpty() }, Modifier.padding(bottom = SectionGap), upright = true,
) { snapshot ->
    SettingsSection(title = stringResource(Res.string.friends_invites_title), isTablet = false) {
        SettingsGroup(isTablet = false) {
            ComingAndGoing(snapshot.invites, { it.id }) { invite ->
                Column(Modifier.padding(bottom = 12.dp)) {
                    FriendRow(
                        friend = invite.from,
                        detail = "${stringResource(Res.string.friends_invite_from, invite.from.name)}\n${titleLine(invite.title, invite.season, invite.episode)}",
                    )
                    AnswerButtons(
                        yes = stringResource(Res.string.friends_invite_join),
                        no = stringResource(Res.string.friends_invite_decline),
                        enabled = !runner.busy,
                        onYes = { runner.run(onDone = { onJoinParty(invite.partyCode) }) { FriendsRepository.answerInvite(invite.id, true) } },
                        onNo = { runner.run { FriendsRepository.answerInvite(invite.id, false) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun AnswerButtons(yes: String, no: String, enabled: Boolean, onYes: () -> Unit, onNo: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    DialogButton(text = no, onClick = onNo, enabled = enabled, modifier = Modifier.weight(1f))
    DialogButton(text = yes, onClick = onYes, enabled = enabled, style = DialogButtonStyle.Primary, modifier = Modifier.weight(1f))
}

@Composable
private fun Requests(now: FriendsSnapshot, runner: FriendsRunner) = ComesAndGoes(
    now.takeIf { it.received.isNotEmpty() || it.sent.isNotEmpty() }, Modifier.padding(bottom = SectionGap), upright = true,
) { snapshot ->
    SettingsSection(title = stringResource(Res.string.friends_requests_title), isTablet = false) {
        SettingsGroup(isTablet = false) {
            ComingAndGoing(snapshot.received, { it.id }) { person ->
                Column(Modifier.padding(bottom = 12.dp)) {
                    FriendRow(friend = person, detail = stringResource(Res.string.friends_request_received))
                    AnswerButtons(
                        yes = stringResource(Res.string.friends_accept),
                        no = stringResource(Res.string.friends_decline),
                        enabled = !runner.busy,
                        onYes = { runner.run { FriendsRepository.answer(person.id, true) } },
                        onNo = { runner.run { FriendsRepository.answer(person.id, false) } },
                    )
                }
            }
            ComingAndGoing(snapshot.sent, { it.id }) { person ->
                FriendRow(friend = person, detail = stringResource(Res.string.friends_request_sent)) {
                    NuvioIconActionButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = stringResource(Res.string.action_cancel),
                        tint = MaterialTheme.nuvio.colors.textMuted,
                        onClick = { runner.run { FriendsRepository.remove(person.id) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun FriendsList(snapshot: FriendsSnapshot, problem: FriendsProblem?, onSelect: (Friend) -> Unit) {
    val tokens = MaterialTheme.nuvio
    SettingsSection(title = stringResource(Res.string.friends_title), isTablet = false) {
        if (problem == FriendsProblem.Network) Note(stringResource(problem.messageRes), Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp))
        SettingsGroup(isTablet = false) {
            if (snapshot.friends.isEmpty()) Note(stringResource(Res.string.friends_empty), Modifier.padding(16.dp))
            // Whoever is watching now stands first, then whoever watched last.
            snapshot.friends.sortedWith(compareBy({ friend -> friend.activity.minOfOrNull { it.ago } ?: Long.MAX_VALUE }, { it.name })).let { friends -> ComingAndGoing(friends, { it.id }) { friend ->
                val playing = friend.activity.any { it.isPlaying }
                FriendRow(
                    friend = friend,
                    detail = friend.activityLine(),
                    detailColor = if (playing) tokens.colors.accent else tokens.colors.textMuted,
                    onClick = { onSelect(friend) },
                )
            } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Picks(snapshot: FriendsSnapshot, seen: Set<String>, wrap: Boolean, onOpen: (FriendMedia) -> Unit) {
    val picks = remember(snapshot.friends, seen) { pickFromFriends(snapshot.friends, seen) }
    when {
        picks.isEmpty() || wrap -> SettingsSection(title = stringResource(Res.string.friends_picks_title), isTablet = false) {
            if (picks.isEmpty()) {
                Note(stringResource(Res.string.friends_picks_empty), Modifier.padding(horizontal = 16.dp))
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    picks.forEach { PickCard(it, onOpen) }
                }
            }
        }
        else -> NuvioShelfSection(title = stringResource(Res.string.friends_picks_title), entries = picks, key = { it.media.key }) {
            PickCard(it, onOpen)
        }
    }
}

@Composable
private fun PickCard(pick: FriendPick, onOpen: (FriendMedia) -> Unit) = NuvioPosterCard(
    title = pick.media.title,
    imageUrl = posterOf(pick.media.id, pick.media.poster),
    detailLine = pick.reasonLine(),
    onClick = { onOpen(pick.media) },
)

private val PaneGap = 14.dp
private val SectionGap = 24.dp

private const val ArrivalMillis = 500L
