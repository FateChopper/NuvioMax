package com.nuvio.app.foldable.onscreen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_people_cast
import nuvio.composeapp.generated.resources.player_people_on_screen
import nuvio.composeapp.generated.resources.player_people_original_voices
import nuvio.composeapp.generated.resources.player_people_voices
import org.jetbrains.compose.resources.stringResource

/** The size and the room of one line of [PeopleList]. */
internal enum class PeopleSize(val face: Dp, val between: Dp, val width: Dp) {
    Small(34.dp, 8.dp, 210.dp),
    Large(48.dp, 12.dp, 280.dp),
}

private val HeadingRoom = 26.dp

/** More names than these are a list to read, not a glance. */
private const val MostPeople = 8

/** How many people fit below each other in [height]. */
internal fun peopleThatFit(height: Dp, size: PeopleSize): Int =
    ((height - HeadingRoom).value / (size.face + size.between).value).toInt().coerceIn(0, 6)

/** Who is in the paused picture, with photo, name and role, in [rows] of [columns]. */
@Composable
internal fun PeopleList(shown: PeopleShown, rows: Int, size: PeopleSize, modifier: Modifier = Modifier, columns: Int = 1) {
    if (rows <= 0) return
    AnimatedContent(shown, modifier, transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(180)) }) { now ->
        Column(Modifier.widthIn(max = size.width * columns), verticalArrangement = Arrangement.spacedBy(size.between)) {
            Text(
                text = stringResource(
                    when (now.kind) {
                        PeopleShown.Kind.OnScreen -> Res.string.player_people_on_screen
                        PeopleShown.Kind.Cast -> Res.string.player_people_cast
                        PeopleShown.Kind.Voices -> Res.string.player_people_voices
                        PeopleShown.Kind.OriginalVoices -> Res.string.player_people_original_voices
                    },
                ),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.nuvioTypeScale.labelSm,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.nuvio.colors.accent,
                maxLines = 1,
            )
            now.people.take(minOf(rows * columns, MostPeople)).chunked(columns).forEachIndexed { row, people ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    people.forEachIndexed { column, person -> Someone(person, row * columns + column, size, Modifier.weight(1f)) }
                    repeat(columns - people.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Someone(person: Actor, at: Int, size: PeopleSize, modifier: Modifier) {
    val here = remember { Animatable(0f) }
    LaunchedEffect(Unit) { here.animateTo(1f, tween(420, delayMillis = at * 60)) }
    val type = MaterialTheme.nuvioTypeScale
    Row(
        modifier.graphicsLayer {
            alpha = here.value
            translationX = (1f - here.value) * 16.dp.toPx()
        }.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(size.face).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)), Alignment.Center) {
            Text(initials(person.name), style = type.labelSm, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.84f), maxLines = 1)
            if (person.photo != null) {
                AsyncImage(
                    model = photoRequest(LocalPlatformContext.current, person.photo),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    // The face is in the upper part of a tall photo.
                    alignment = BiasAlignment(0f, -0.7f),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column {
            Text(person.name, style = if (size == PeopleSize.Large) type.titleMd else type.bodyMd, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (person.role.isNotEmpty()) {
                Text(person.role, style = type.bodySm, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

internal fun initials(name: String): String {
    val letters = name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }
    return if (letters.size > 1) letters.first() + letters.last() else letters.joinToString("")
}

internal fun photoRequest(context: PlatformContext, photo: String): ImageRequest = ImageRequest.Builder(context).data(photo).apply {
    if (isOnCommons(photo)) httpHeaders(NetworkHeaders.Builder().set("User-Agent", WikimediaAgent).build())
}.build()
