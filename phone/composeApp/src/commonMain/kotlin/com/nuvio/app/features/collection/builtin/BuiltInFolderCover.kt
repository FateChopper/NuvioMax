package com.nuvio.app.features.collection.builtin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collection_trending_tag
import org.jetbrains.compose.resources.stringResource

/**
 * A built-in folder's cover: its [picture] with its [title] or its studio's logo on it. [liveCover] takes the picture's
 * place on the tiles about what is popular now. [tilt], from -1 to 1 on both axes, is read while drawing: the picture
 * slides under the frame as the card tips.
 */
@Composable
internal fun BuiltInFolderCover(
    picture: FolderPicture,
    title: String?,
    modifier: Modifier = Modifier,
    tilt: () -> Offset = { Offset.Zero },
    liveCover: String? = null,
    posters: List<String> = emptyList(),
    corner: Dp = 10.dp,
    isHot: Boolean = false,
    tag: String? = null,
) {
    // On a dark page the picture sinks into the page's own colour, with a trace of the folder's.
    val page = MaterialTheme.colorScheme.background
    val scrim = if (page.luminance() < 0.1f) lerp(picture.deep.scrim(), page.copy(alpha = 0.92f), 0.6f) else picture.deep.scrim()
    BoxWithConstraints(modifier.clipToBounds().background(Brush.linearGradient(listOf(picture.mid, picture.deep)))) {
        val hasFan = liveCover != null && posters.size == 2 && maxWidth > maxHeight * 1.3f
        // As wide as the picture gets when it fills the tile.
        val drawnWidth = with(LocalDensity.current) { maxOf(maxWidth, maxHeight * 16 / 9).toPx() }
        val sources = listOfNotNull(liveCover, if (drawnWidth > 780) picture.url else picture.smallUrl, picture.backupUrl)
        var failed by remember(liveCover, picture) { mutableIntStateOf(0) }
        sources.getOrNull(failed)?.let { source ->
            AsyncImage(
                model = source,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    // A little larger than the tile, to have something to slide in from its edges.
                    scaleX = 1.08f
                    scaleY = 1.08f
                    translationX = tilt().x * size.minDimension * 0.03f
                    translationY = tilt().y * size.minDimension * 0.03f
                },
                contentScale = ContentScale.Crop,
                alignment = if (source == liveCover) Alignment.Center else FocusAlignment(picture.focus),
                onError = { failed++ },
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to scrim)))
        if (hasFan) PosterFan(posters, corner, tilt, Modifier.align(Alignment.TopEnd).height(maxHeight))
        val label = if (isHot) stringResource(Res.string.collection_trending_tag) else tag
        if (label != null) {
            Text(
                label,
                Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
            )
        }
        if (title != null) {
            FolderName(
                picture,
                Modifier.align(Alignment.BottomStart).padding(12.dp).widthIn(max = maxWidth * 0.6f).height(maxHeight * 0.3f),
            ) {
                val style = MaterialTheme.typography.titleLarge.copy(
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.02).em,
                    lineHeight = 1.05.em,
                )
                val share = if (hasFan) 0.55f else 1f
                val end = if (hasFan) 0.dp else 12.dp
                BasicText(
                    text = title,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .fillMaxWidth(share)
                        .padding(start = 12.dp, end = end, top = 11.dp, bottom = 11.dp),
                    style = style,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = MinTitleSize.sp,
                        maxFontSize = titleSize(title, style, maxWidth * share - 12.dp - end).sp,
                        stepSize = 1.sp,
                    ),
                    maxLines = title.count { it == ' ' }.plus(1).coerceAtMost(3),
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val MinTitleSize = 12
private const val MaxTitleSize = 22

/** The largest size at which the longest word of [title] is no wider than [width], so that no name breaks inside a word. */
@Composable
private fun titleSize(title: String, style: TextStyle, width: Dp): Int {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(title, style, width, density) {
        val longest = title.split(' ').maxOf { word ->
            measurer.measure(word, style.copy(fontSize = MaxTitleSize.sp), softWrap = false, maxLines = 1).size.width
        }
        val room = with(density) { width.toPx() }
        // A pixel less, as each size rounds its letters in its own way.
        if (longest < room) MaxTitleSize else ((room - 1) / longest * MaxTitleSize).toInt().coerceIn(MinTitleSize, MaxTitleSize)
    }
}

/** The logo of the folder's studio or network. Its name as [text] until the logo is there, and for every other folder. */
@Composable
internal fun FolderName(picture: FolderPicture?, modifier: Modifier, text: @Composable () -> Unit) {
    val logo = picture?.logoUrl
    var isShown by remember(logo) { mutableStateOf(false) }
    if (!isShown) text()
    if (logo != null) {
        AsyncImage(
            model = logo,
            contentDescription = null, // the tile says the name
            modifier = modifier,
            alignment = Alignment.BottomStart,
            contentScale = ContentScale.Fit,
            colorFilter = picture.logoColours,
            onSuccess = { isShown = true },
        )
    }
}

private fun Color.scrim(): Color = Color(red * 0.35f, green * 0.35f, blue * 0.35f, 0.88f)

/** The posters of a folder's next titles, held like two cards at the edge of its tile. They lean the most of all. */
@Composable
private fun PosterFan(posters: List<String>, corner: Dp, tilt: () -> Offset, modifier: Modifier) {
    BoxWithConstraints(modifier.aspectRatio(0.86f)) {
        val height = maxHeight * 0.72f
        posters.reversed().forEachIndexed { index, poster ->
            val isFront = index == posters.lastIndex
            AsyncImage(
                model = poster,
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = maxWidth * if (isFront) 0.06f else 0.4f, y = maxHeight * if (isFront) 0.05f else -0.02f)
                    .size(width = height * 0.675f, height = height)
                    .graphicsLayer {
                        val depth = size.minDimension * if (isFront) 0.14f else 0.08f
                        translationX = tilt().x * depth
                        translationY = tilt().y * depth
                        rotationZ = if (isFront) -5f else 7f
                        shadowElevation = 6.dp.toPx()
                        shape = RoundedCornerShape(corner * 0.6f)
                        clip = true
                    },
                contentScale = ContentScale.Crop,
            )
        }
    }
}
