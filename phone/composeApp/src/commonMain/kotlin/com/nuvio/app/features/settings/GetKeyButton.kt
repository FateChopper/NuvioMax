package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.debrid.DebridProviders
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.get_key
import org.jetbrains.compose.resources.stringResource

/** The services that ask for a key of the user's own, each with its [page] where the user finds or makes it. */
internal enum class KeyService(val page: String) {
    Tmdb("https://www.themoviedb.org/settings/api"),
    MdbList("https://mdblist.com/preferences/"),
    Torbox("https://torbox.app/settings?section=account"),
    Premiumize("https://www.premiumize.me/account"),
    RealDebrid("https://real-debrid.com/apitoken"),
    Trakt("https://developer.trakt.tv/apps"),
    AnimeSkip("https://anime-skip.com/"),
    IntroDb("https://introdb.app/account"),
    ;

    companion object {
        fun ofDebrid(providerId: String): KeyService? = when (providerId) {
            DebridProviders.TORBOX_ID -> Torbox
            DebridProviders.PREMIUMIZE_ID -> Premiumize
            DebridProviders.REAL_DEBRID_ID -> RealDebrid
            else -> null
        }
    }
}

/** Opens the page with the user's own key in the browser. */
@Composable
internal fun GetKeyButton(service: KeyService, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    TextButton(
        // A device without a browser throws.
        onClick = { runCatching { uriHandler.openUri(service.page) } },
        modifier = modifier,
    ) {
        Text(stringResource(Res.string.get_key))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = null,
            modifier = Modifier.padding(start = 8.dp).size(18.dp),
        )
    }
}
