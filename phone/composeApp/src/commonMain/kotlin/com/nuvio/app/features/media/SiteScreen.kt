package com.nuvio.app.features.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.TwoColumns
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.SettingsSwitchRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_find_on_youtube
import nuvio.composeapp.generated.resources.media_save
import nuvio.composeapp.generated.resources.media_unsave
import nuvio.composeapp.generated.resources.media_site_close
import nuvio.composeapp.generated.resources.media_site_open_app
import nuvio.composeapp.generated.resources.media_streams_about
import nuvio.composeapp.generated.resources.media_streams_block_ads_about
import nuvio.composeapp.generated.resources.media_streams_browse
import nuvio.composeapp.generated.resources.media_streams_empty
import nuvio.composeapp.generated.resources.media_streams_find
import nuvio.composeapp.generated.resources.media_streams_saved
import nuvio.composeapp.generated.resources.media_youtube_about
import nuvio.composeapp.generated.resources.media_youtube_block_ads
import nuvio.composeapp.generated.resources.media_youtube_block_ads_about
import nuvio.composeapp.generated.resources.media_youtube_browse
import nuvio.composeapp.generated.resources.media_youtube_empty
import nuvio.composeapp.generated.resources.media_youtube_idea_comedy
import nuvio.composeapp.generated.resources.media_youtube_idea_cooking
import nuvio.composeapp.generated.resources.media_youtube_idea_documentaries
import nuvio.composeapp.generated.resources.media_youtube_idea_football
import nuvio.composeapp.generated.resources.media_youtube_idea_gaming
import nuvio.composeapp.generated.resources.media_youtube_idea_music
import nuvio.composeapp.generated.resources.media_youtube_idea_trailers
import nuvio.composeapp.generated.resources.media_youtube_ideas
import nuvio.composeapp.generated.resources.media_youtube_music_about
import nuvio.composeapp.generated.resources.media_youtube_music_empty
import nuvio.composeapp.generated.resources.media_youtube_music_find
import nuvio.composeapp.generated.resources.media_youtube_music_open
import nuvio.composeapp.generated.resources.media_youtube_music_videos_of
import nuvio.composeapp.generated.resources.media_youtube_saved
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val Ideas = listOf(
    Res.string.media_youtube_idea_music,
    Res.string.media_youtube_idea_trailers,
    Res.string.media_youtube_idea_gaming,
    Res.string.media_youtube_idea_football,
    Res.string.media_youtube_idea_comedy,
    Res.string.media_youtube_idea_cooking,
    Res.string.media_youtube_idea_documentaries,
)

/** Below the search field of the YouTube section: ways in, and what the user keeps. */
@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.youTubeStart(query: String, library: MediaLibrary, layout: MediaLayout, onOpen: (String) -> Unit) {
    item(key = "youtube-open") {
        if (query.isEmpty()) {
            MediaActionRow(Icons.Rounded.SmartDisplay, stringResource(Res.string.media_youtube_browse)) { onOpen(YouTube.Home) }
        } else {
            MediaActionRow(Icons.Rounded.Search, stringResource(Res.string.media_find_on_youtube, query)) { onOpen(VideoSite.YouTube.open(query)) }
        }
    }
    item(key = "youtube-ideas") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(stringResource(Res.string.media_youtube_ideas))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Ideas.forEach { idea ->
                    val words = stringResource(idea)
                    Chip(words, selected = false, onClick = { onOpen(YouTube.search(words)) })
                }
            }
        }
    }
    item(key = "youtube-saved") { SectionTitle(stringResource(Res.string.media_youtube_saved)) }
    val saved = library.pages.filter { VideoSite.of(it.url) == VideoSite.YouTube }
    if (saved.isEmpty()) item(key = "youtube-empty") { MediaNote(stringResource(Res.string.media_youtube_empty)) }
    savedPages(saved, layout, onOpen)
    item(key = "youtube-ads") { AdSwitch(library, stringResource(Res.string.media_youtube_block_ads_about)) }
    item(key = "youtube-about") { SourceNote(stringResource(Res.string.media_youtube_about)) }
}

/** YouTube as a place for music: YouTube Music, videos of each genre, and what the user keeps. */
@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.youTubeMusic(query: String, genres: List<StringResource>, library: MediaLibrary, layout: MediaLayout, onOpen: (String) -> Unit) {
    item(key = "youtube-music") {
        if (query.isEmpty()) {
            MediaActionRow(Icons.Rounded.MusicNote, stringResource(Res.string.media_youtube_music_open)) { onOpen(YouTube.MusicHome) }
        } else {
            MediaActionRow(Icons.Rounded.MusicNote, stringResource(Res.string.media_youtube_music_find, query)) { onOpen(YouTube.searchMusic(query)) }
        }
    }
    if (query.isEmpty()) item(key = "youtube-genres") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(stringResource(Res.string.media_youtube_idea_music))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                genres.forEach { genre ->
                    val name = stringResource(genre)
                    val words = stringResource(Res.string.media_youtube_music_videos_of, name)
                    Chip(name, selected = false, onClick = { onOpen(YouTube.search(words)) })
                }
            }
        }
    }
    val saved = library.pages.filter { VideoSite.of(it.url) == VideoSite.YouTube && it.title.contains(query, ignoreCase = true) }
    if (saved.isNotEmpty() || query.isEmpty()) item(key = "youtube-saved") { SectionTitle(stringResource(Res.string.media_youtube_saved)) }
    if (saved.isEmpty() && query.isEmpty()) item(key = "youtube-empty") { MediaNote(stringResource(Res.string.media_youtube_music_empty)) }
    savedPages(saved, layout, onOpen)
    item(key = "youtube-about") { SourceNote(stringResource(Res.string.media_youtube_music_about)) }
}

/** Below the search field of the live streams: the sites, some busy categories, and the channels the user keeps. */
@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.streamsStart(query: String, site: VideoSite, library: MediaLibrary, layout: MediaLayout, onOpen: (String) -> Unit) {
    item(key = "streams-open") {
        if (query.isEmpty()) {
            MediaActionRow(Icons.Rounded.LiveTv, stringResource(Res.string.media_streams_browse, site.label)) {
                onOpen(if (site == VideoSite.YouTube) YouTube.live() else site.home)
            }
        } else {
            MediaActionRow(Icons.Rounded.Search, stringResource(Res.string.media_streams_find, query, site.label)) { onOpen(streamSearch(site, query)) }
        }
    }
    if (site == VideoSite.Twitch) item(key = "streams-ideas") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TwitchCategories.forEach { (name, slug) -> Chip(name, selected = false, onClick = { onOpen("${site.home}directory/category/$slug") }) }
        }
    }
    item(key = "streams-saved") { SectionTitle(stringResource(Res.string.media_streams_saved)) }
    val saved = library.pages.filter { VideoSite.of(it.url) != VideoSite.YouTube }
    if (saved.isEmpty()) item(key = "streams-empty") { MediaNote(stringResource(Res.string.media_streams_empty)) }
    savedPages(saved, layout, onOpen)
    item(key = "streams-ads") { AdSwitch(library, stringResource(Res.string.media_streams_block_ads_about)) }
    item(key = "streams-about") { SourceNote(stringResource(Res.string.media_streams_about)) }
}

/** A link opens as it is, also one to another site than the one chosen. */
internal fun streamSearch(site: VideoSite, typed: String): String {
    val url = site.open(typed)
    return if (site == VideoSite.YouTube && url == site.search(typed.trim())) YouTube.live(typed) else url
}

/** Names of games and Twitch's own categories, which are not translated there either. */
private val TwitchCategories = listOf(
    "Just Chatting" to "just-chatting", "Music" to "music", "Sports" to "sports", "Fortnite" to "fortnite", "Minecraft" to "minecraft",
    "League of Legends" to "league-of-legends", "Grand Theft Auto V" to "grand-theft-auto-v",
)

private fun LazyListScope.savedPages(pages: List<SavedPage>, layout: MediaLayout, onOpen: (String) -> Unit) {
    val perRow = if (layout.twoColumns) 2 else 1
    items(pages.chunked(perRow), key = { "page|${it.first().url}" }) { row ->
        val cells = @Composable { row.forEach { page -> PageRow(page, onOpen = { onOpen(page.url) }, onRemove = { MediaRepository.toggle(page) }) } }
        if (layout.twoColumns) TwoColumns(layout.grid, cells) else cells()
    }
}

/** One switch for all sites. */
@Composable
private fun AdSwitch(library: MediaLibrary, about: String) {
    Box(Modifier.fillMaxWidth().clip(RowShape).background(MaterialTheme.nuvio.colors.surfaceCard)) {
        SettingsSwitchRow(
            title = stringResource(Res.string.media_youtube_block_ads),
            description = about,
            checked = library.blockAds,
            isTablet = false,
            onCheckedChange = MediaRepository::blockAds,
        )
    }
}

/** The site's own page under a bar of ours. The page has all the room below it, and nothing is laid over it. */
@Composable
internal fun SiteScreen(startUrl: String, onClose: () -> Unit) {
    val library by MediaRepository.library.collectAsStateWithLifecycle()
    // Turning the text larger, or a while in the background, builds this screen anew: on the page it was on.
    var address by rememberSaveable(startUrl) { mutableStateOf(startUrl) }
    val state = remember(startUrl) { SiteBrowserState(VideoSite.of(startUrl) ?: VideoSite.YouTube, address, library.blockAds) }
    LaunchedEffect(state) { snapshotFlow { state.url }.collect { address = it } }
    val profile = ProfileRepository.activeProfileId
    var attempt by remember { mutableIntStateOf(0) }
    val ready by produceState(false, profile, attempt) {
        value = SiteData.claim(profile)
        if (value) return@produceState
        state.loading = false
        state.failed = true
        state.onReload = {
            state.failed = false
            state.loading = true
            attempt++
        }
    }
    val uriHandler = LocalUriHandler.current
    val tokens = MaterialTheme.nuvio
    Column(Modifier.fillMaxSize().background(tokens.colors.background).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.Rounded.Close, stringResource(Res.string.media_site_close, state.site.label), tint = tokens.colors.textPrimary) }
            val title = state.title.ifEmpty { state.site.label }
            Text(
                text = title,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                color = tokens.colors.textPrimary,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            state.site.saveable(state.url)?.let { url ->
                val saved = library.pages.any { it.url == url }
                IconButton(onClick = { state.name { MediaRepository.toggle(SavedPage(url, it)) } }) {
                    Icon(
                        if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        stringResource(if (saved) Res.string.media_unsave else Res.string.media_save, title),
                        tint = if (saved) tokens.colors.accent else tokens.colors.textPrimary,
                    )
                }
            }
            IconButton(onClick = { runCatching { uriHandler.openUri(state.url) } }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(Res.string.media_site_open_app, state.site.label), tint = tokens.colors.textPrimary)
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxSize(), color = tokens.colors.accent, trackColor = tokens.colors.background)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (ready) SiteBrowser(state, Modifier.fillMaxSize())
            if (state.failed) {
                Box(Modifier.fillMaxSize().background(tokens.colors.background).padding(24.dp), Alignment.Center) { MediaFailed(state::reload) }
            }
        }
    }
}
