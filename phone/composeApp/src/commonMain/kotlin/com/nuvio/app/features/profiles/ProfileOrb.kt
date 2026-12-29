package com.nuvio.app.features.profiles

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.icons.Icon
import kotlin.math.ceil

/** The colour of a person: of their picture where it has one, else the one they chose. */
@Composable
internal fun profileColor(profile: NuvioProfile): Color {
    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    return remember(profile.avatarColorHex, profile.avatarId, avatars) {
        parseHexColor(profile.avatarItem(avatars)?.bgColor ?: profile.avatarColorHex)
    }
}

private fun NuvioProfile.avatarItem(avatars: List<AvatarCatalogItem>) = avatarId?.let { id -> avatars.find { it.id == id } }

/** A person as a glass orb in their colour, with their picture or the first letter of their name in it. */
@Composable
internal fun ProfileOrb(profile: NuvioProfile, size: Dp, modifier: Modifier = Modifier) {
    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    val color = profileColor(profile)
    val picture = remember(profile, avatars) { profileAvatarImageUrl(profile, profile.avatarItem(avatars)) }
    Box(modifier.size(size).glassBall(color, gloss = picture == null), contentAlignment = Alignment.Center) {
        when {
            picture != null -> {
                AsyncImage(
                    model = picture,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
                Box(Modifier.fillMaxSize().glassGloss(color))
            }
            else -> ProfileLetter(profile, size, Color.White)
        }
    }
}

/** The same picture or letter without the glass, on whatever [modifier] draws. */
@Composable
internal fun ProfilePicture(profile: NuvioProfile, size: Dp, modifier: Modifier, ink: Color) {
    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    val picture = remember(profile, avatars) { profileAvatarImageUrl(profile, profile.avatarItem(avatars)) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (picture != null) AsyncImage(picture, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else ProfileLetter(profile, size, ink)
    }
}

/** The first letter of the name as large as an orb of this [size] has it, whatever the system's text size. */
@Composable
internal fun ProfileLetter(profile: NuvioProfile, size: Dp, color: Color) {
    val letter = remember(profile.name) { profile.name.firstLetter() }
    if (letter == null) {
        Icon(Icons.Rounded.Person, contentDescription = null, tint = color, modifier = Modifier.size(size * 0.5f))
        return
    }
    val textSize = with(LocalDensity.current) { (size * LetterShare).toSp() }
    Text(
        text = letter,
        style = MaterialTheme.typography.headlineLarge.copy(fontSize = textSize, lineHeight = textSize),
        color = color,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
    )
}

/** An emoji or a rare script takes two chars. */
internal fun String.firstLetter(): String? {
    val name = trim()
    return when {
        name.isEmpty() -> null
        name.length > 1 && name[0].isHighSurrogate() -> name.take(2)
        else -> name.take(1).uppercase()
    }
}

private fun Modifier.glassBall(color: Color, gloss: Boolean): Modifier = drawWithCache {
    val body = picture { drawBody(color) }
    val light = if (gloss) picture { drawGloss(color) } else null
    onDrawWithContent {
        drawImage(body)
        drawContent()
        light?.let { drawImage(it) }
    }
}

private fun Modifier.glassGloss(color: Color): Modifier = drawWithCache {
    val light = picture { drawGloss(color) }
    onDrawBehind { drawImage(light) }
}

/** The glass is drawn once for its size; whatever moves it only moves this picture. */
private fun CacheDrawScope.picture(draw: DrawScope.() -> Unit): ImageBitmap {
    val bitmap = ImageBitmap(ceil(size.width).toInt().coerceAtLeast(1), ceil(size.height).toInt().coerceAtLeast(1))
    CanvasDrawScope().draw(this, layoutDirection, Canvas(bitmap), size, draw)
    return bitmap
}

private fun DrawScope.drawBody(color: Color) = drawCircle(
    Brush.radialGradient(
        0f to lerp(color, Color.White, 0.3f),
        0.34f to color,
        0.72f to lerp(color, Color.Black, 0.34f),
        1f to lerp(color, Color.Black, 0.52f),
        center = Offset(size.width / 2, size.height * 1.18f),
        radius = size.width * 1.2815f,
    ),
)

/** Glass is brightest where it curves away: a thin edge that is lit from above and answers from below. */
private fun DrawScope.drawGloss(color: Color) {
    val width = size.width
    val glow = lerp(color, Color.White, 0.45f)
    faded(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f)) {
        drawCircle(Brush.radialGradient(0.52f to glow.copy(alpha = 0f), 0.72f to glow, radius = width * 0.7071f))
    }
    faded(0f to Color.Black.copy(alpha = 0.75f), 0.46f to Color.Transparent) {
        drawCircle(
            Brush.radialGradient(
                0.57f to Color.White.copy(alpha = 0f),
                0.69f to Color.White.copy(alpha = 0.44f),
                0.71f to Color.White.copy(alpha = 0f),
                center = Offset(width / 2, width * 0.62f),
                radius = width * 0.7965f,
            ),
        )
    }
    val rim = width * 0.015f
    val answer = lerp(color, Color.White, 0.7f)
    rotate(-90f) {
        drawCircle(
            Brush.sweepGradient(
                0f to Color.White,
                0.13f to Color.White.copy(alpha = 0.19f),
                0.3f to Color.White.copy(alpha = 0.06f),
                0.5f to answer,
                0.7f to Color.White.copy(alpha = 0.06f),
                0.87f to Color.White.copy(alpha = 0.19f),
                1f to Color.White,
            ),
            radius = (width - rim) / 2,
            style = Stroke(rim),
        )
    }
}

/** What [draw] draws, as opaque from the top to the bottom as [stops] are. */
private fun DrawScope.faded(vararg stops: Pair<Float, Color>, draw: DrawScope.() -> Unit) {
    val canvas = drawContext.canvas
    canvas.saveLayer(size.toRect(), Paint())
    draw()
    drawRect(Brush.verticalGradient(*stops), blendMode = BlendMode.DstIn)
    canvas.restore()
}

private const val LetterShare = 0.4f
