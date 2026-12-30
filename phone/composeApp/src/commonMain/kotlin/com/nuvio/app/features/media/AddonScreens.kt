package com.nuvio.app.features.media

import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.movingItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.features.settings.SettingsSwitchRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What one question to one addon gave. */
internal class AddonFind(val key: String, val name: String, val answer: Load<AddonResults>)

/** Each addon answers in its own time: a search for [words], or without any its own lists. */
@Composable
internal fun rememberAddonFinds(addons: List<MusicAddon>, words: String): List<AddonFind> = addons.filter { words.isEmpty() || it.searchable }.flatMap { addon ->
    key(addon.id) {
        if (words.isNotEmpty()) {
            listOf(AddonFind(addon.id, addon.name, rememberLoad(addon to words, settle = true) { MediaCatalog.search(addon, words) }))
        } else addon.shelves.map { shelf ->
            key(shelf.id) { AddonFind("${addon.id}/${shelf.id}", shelf.name, rememberLoad(addon to shelf) { MediaCatalog.shelf(addon, shelf) }) }
        }
    }
}

internal fun LazyListScope.addonFinds(
    finds: List<AddonFind>,
    words: String,
    songs: LazyListScope.(key: String, List<AudioTrack>) -> Unit,
    covers: LazyListScope.(key: String, List<AudioCollection>) -> Unit,
) {
    finds.forEach { find ->
        movingItem(key = "find|${find.key}") { SectionTitle(find.name) }
        when (val answer = find.answer) {
            Load.Loading -> movingItem(key = "find-loading|${find.key}") { MediaLoading() }
            is Load.Failed -> movingItem(key = "find-failed|${find.key}") { MediaFailed(answer.retry) }
            is Load.Ready -> {
                val results = answer.items.first()
                if (results.songs.isEmpty() && results.collections.isEmpty()) {
                    movingItem(key = "find-empty|${find.key}") { SourceNote(stringResource(if (words.isEmpty()) Res.string.media_addon_shelf_empty else Res.string.media_empty_search)) }
                }
                songs(find.key, results.songs)
                covers(find.key, results.collections)
            }
        }
    }
}

/** The addons themselves, and the way to add one. */
@Composable
internal fun rememberAddonList(addons: List<MusicAddon>, kind: AudioKind, onOpen: (AudioCollection) -> Unit, onCloud: () -> Unit, onConnectCloud: () -> Unit): LazyListScope.() -> Unit {
    val connected = rememberCloudConnected()
    var adding by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var addingMagnet by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    if (advanced) AdvancedSheet(onMagnet = { addingMagnet = true }, onDismiss = { advanced = false })
    if (adding) AddAddonSheet(onDismiss = { adding = false })
    if (addingMagnet) AddMagnetSheet(kind, onOpen, onDismiss = { addingMagnet = false })
    addons.firstOrNull { it.id == openId }?.let { AddonSheet(it, onDismiss = { openId = null }) }
    return {
        movingItem(key = "addons-built-in") {
            SectionTitle(stringResource(Res.string.media_addon_built_in))
            SourceNote(stringResource(Res.string.media_addon_built_in_about))
        }
        // Part of the app, and at work as soon as the account is there.
        movingItem(key = "addons-cloud") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MediaActionRow(Icons.Rounded.CloudQueue, stringResource(if (connected) Res.string.media_addon_cloud_on else Res.string.media_addon_cloud_off), if (connected) onCloud else onConnectCloud)
                SourceNote(stringResource(Res.string.media_addon_cloud_about))
            }
        }
        movingItem(key = "addons-title") { SectionTitle(stringResource(Res.string.media_addons_yours)) }
        if (addons.isEmpty()) movingItem(key = "addons-about") { SourceNote(stringResource(Res.string.media_addons_about)) }
        movingItems(addons, key = { "addon|${it.id}" }) { addon -> MediaActionRow(Icons.Rounded.Extension, addon.name) { openId = addon.id } }
        movingItem(key = "addons-add") { MediaActionRow(Icons.Rounded.Add, stringResource(Res.string.media_addon_add)) { adding = true } }
        movingItem(key = "addons-advanced") { MediaActionRow(Icons.Rounded.Tune, stringResource(Res.string.media_advanced)) { advanced = true } }
    }
}

/** What most people never need: how much data the music takes, and links and torrents of one's own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdvancedSheet(onMagnet: () -> Unit, onDismiss: () -> Unit) {
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Advanced(onMagnet = {
            onDismiss()
            onMagnet()
        })
    }
}

@Composable
internal fun Advanced(onMagnet: () -> Unit) {
    val library by MediaRepository.library.collectAsStateWithLifecycle()
    val connected = rememberCloudConnected()
    LazyColumn(contentPadding = SheetPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        movingItem { SectionTitle(stringResource(Res.string.media_advanced)) }
        movingItem { MediaSwitch(stringResource(Res.string.media_lossless_prefer), stringResource(Res.string.media_lossless_prefer_about), library.lossless, MediaRepository::lossless) }
        if (connected) {
            movingItem { MediaSwitch(stringResource(Res.string.media_cloud_free), stringResource(Res.string.media_cloud_free_about), library.freeToCloud, MediaRepository::freeToCloud) }
            movingItem { CloudAddRow() }
        }
        movingItem { P2pRows(onMagnet) }
    }
}

internal val SheetPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddAddonSheet(onDismiss: () -> Unit) {
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { AddAddon(onDismiss) }
}

@Composable
internal fun AddAddon(onDone: () -> Unit) {
    val profile = MediaRepository.profile
    var address by remember(profile) { mutableStateOf("") }
    val suggestions = remember(profile) { SharedMusicAddresses.suggestions(MediaRepository.library.value.addons) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    var asking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val add = {
        if (address.isNotBlank() && !asking) scope.launch {
            asking = true
            problem = null
            try {
                val manifest = MediaCatalog.addons.read(address)
                if (MediaRepository.profile != profile) return@launch
                MediaRepository.install(manifest)
                onDone()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: NotAnAddon) {
                problem = Res.string.media_addon_none
            } catch (_: Exception) {
                problem = Res.string.media_addon_unreachable
            } finally {
                asking = false
            }
        }
        Unit
    }
    LazyColumn(contentPadding = SheetPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        movingItem { SectionTitle(stringResource(Res.string.media_addon_add)) }
        movingItem { SourceNote(stringResource(Res.string.media_addon_add_about)) }
        movingItem { NuvioInputField(address, { address = it; problem = null }, stringResource(Res.string.media_addon_address), onSearch = add) }
        if (address.isEmpty()) movingItems(suggestions, key = { "public|$it" }) { origin ->
            MediaActionRow(Icons.Rounded.Extension, origin.removePrefix("https://")) { address = origin }
        }
        problem?.let { item { SourceNote(stringResource(it)) } }
        movingItem { NuvioPrimaryButton(stringResource(if (asking) Res.string.media_addon_asking else Res.string.media_addon_install), enabled = address.isNotBlank() && !asking, onClick = add) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddonSheet(addon: MusicAddon, onDismiss: () -> Unit) {
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(contentPadding = SheetPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            movingItem { SectionTitle(addon.name) }
            if (addon.about.isNotEmpty()) item { SourceNote(addon.about) }
            movingItems(addon.settings, key = { it.key }) { setting -> AddonSettingRow(setting) { MediaRepository.setAddon(addon.id, setting.key, it) } }
            movingItem {
                MediaActionRow(Icons.Rounded.Delete, stringResource(Res.string.media_addon_remove, addon.name)) {
                    MediaRepository.removeAddon(addon.id)
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun AddonSettingRow(setting: AddonSetting, onChange: (String) -> Unit) {
    if (setting.type == AddonSetting.Type.Toggle) {
        return SettingsSwitchRow(setting.label, setting.help, checked = setting.value == "true", isTablet = false, onCheckedChange = { onChange(it.toString()) })
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(setting.label)
        if (setting.help.isNotEmpty()) SourceNote(setting.help)
        if (setting.type == AddonSetting.Type.Select) {
            ChipRow(margin = 20.dp) { movingItems(setting.options) { Chip(it.label, it.value == setting.value, onClick = { onChange(it.value) }) } }
        } else {
            var typed by remember(setting.key) { mutableStateOf(setting.value) }
            val save by rememberUpdatedState { if (typed.trim() != setting.value) onChange(typed.trim()) }
            LaunchedEffect(typed) {
                delay(300)
                save()
            }
            // The sheet can close before that.
            DisposableEffect(Unit) { onDispose { save() } }
            NuvioInputField(typed, { typed = it }, setting.label)
        }
    }
}
