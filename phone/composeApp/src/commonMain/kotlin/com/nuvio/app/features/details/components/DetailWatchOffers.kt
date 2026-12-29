package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.WatchOffers
import com.nuvio.app.features.tmdb.WatchService
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_watch_offers
import nuvio.composeapp.generated.resources.details_watch_offers_free
import nuvio.composeapp.generated.resources.details_watch_offers_source
import org.jetbrains.compose.resources.stringResource

/** The services that stream [meta] in the person's country. Nothing until TMDB knows any. */
@Composable
internal fun DetailWatchOffers(meta: MetaDetails, modifier: Modifier = Modifier) {
    val country = Locale.current.region
    val offers by produceState<WatchOffers?>(null, meta.id, country) {
        value = TmdbMetadataService.watchOffers(meta.id, meta.type, country)
    }
    offers?.let { WatchOffersSection(it, modifier) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WatchOffersSection(offers: WatchOffers, modifier: Modifier = Modifier) {
    val links = LocalUriHandler.current
    val open = offers.link?.let { link -> { runCatching { links.openUri(link) }; Unit } }
    DetailSection(title = stringResource(Res.string.details_watch_offers), modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                offers.services.forEach { Service(it, open) }
            }
            Text(
                stringResource(Res.string.details_watch_offers_source),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.nuvio.colors.textMuted,
            )
        }
    }
}

@Composable
private fun Service(service: WatchService, onClick: (() -> Unit)?) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceCard)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        service.logo?.let { AsyncImage(it, contentDescription = null, modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))) }
        Column {
            Text(service.name, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            if (service.isFree) {
                Text(
                    stringResource(Res.string.details_watch_offers_free),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}
