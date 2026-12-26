package com.nuvio.app.features.collection.builtin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.features.collection.CollectionFolder
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collection_trending_tag
import org.jetbrains.compose.resources.stringResource

/**
 * The app's own drawing for a built-in folder: three colours and a simple motif. Everything is drawn here, so nothing
 * is downloaded and no studio's or film's artwork ships with the app.
 */
internal class FolderArt(val deep: Color, val mid: Color, val light: Color, val motif: Motif)

internal enum class Motif {
    Burst, Peaks, Bubbles, Arcs, Blinds, Lens, Curtain, Moon, Forest, Keyhole, Hearts, Planet, Spiral, Mesas, Rain, Pages,
    Stripes, Grid, Beam, Road, Tree, Snow,
}

/** The drawing for this folder, unless its owner chose a picture or an emoji for it. */
internal fun CollectionFolder.builtInArt(): FolderArt? {
    val builtIn = builtInFolder(id) ?: return null
    val keepsCover = coverImageUrl.isNullOrBlank() && focusGifUrl.isNullOrBlank() && coverEmoji == builtIn.emoji
    return if (keepsCover) FolderArts[id] else null
}

private fun art(deep: Long, mid: Long, light: Long, motif: Motif) = FolderArt(Color(deep), Color(mid), Color(light), motif)

internal val FolderArts: Map<String, FolderArt> = mapOf(
    "trending-movies" to art(0xFF4F0A2A, 0xFFE2384D, 0xFFFFC857, Motif.Burst),
    "trending-series" to art(0xFF150F4D, 0xFF4F46E5, 0xFF7FF0D2, Motif.Grid),
    "trending-new-movies" to art(0xFF4A0D12, 0xFFB3252E, 0xFFFFD9B0, Motif.Curtain),
    "trending-new-series" to art(0xFF06394A, 0xFF1593A5, 0xFFFFF0A8, Motif.Bubbles),
    "trending-soon" to art(0xFF140B33, 0xFF5A35A8, 0xFFFFB38A, Motif.Road),
    "trending-best" to art(0xFF3B2A08, 0xFFB98A21, 0xFFFFF0BF, Motif.Beam),
    "season-christmas-movies" to art(0xFF0A3323, 0xFF1C7A4A, 0xFFFF5A4F, Motif.Tree),
    "season-christmas-family" to art(0xFF5C0F16, 0xFFC4303A, 0xFFFFF3E2, Motif.Snow),
    "season-christmas-romance" to art(0xFF1B2A55, 0xFF5B7FC4, 0xFFFFFFFF, Motif.Snow),
    "season-christmas-classics" to art(0xFF2D1B10, 0xFF8A5A2B, 0xFFFFE3A3, Motif.Tree),
    "season-christmas-together" to art(0xFF0E3F4F, 0xFF2C93A0, 0xFFFFE08A, Motif.Bubbles),
    "season-christmas-fire" to art(0xFF4A1207, 0xFFC4511C, 0xFFFFD27A, Motif.Hearts),
    "season-christmas-magic" to art(0xFF1D1450, 0xFF5B4BB8, 0xFFFFE9A6, Motif.Moon),
    "season-valentine-romance" to art(0xFF5B0A2E, 0xFFE03A6B, 0xFFFFD0C8, Motif.Hearts),
    "season-valentine-comedy" to art(0xFF8A2A3A, 0xFFFF7D7D, 0xFFFFF2C2, Motif.Arcs),
    "season-valentine-drama" to art(0xFF3A0618, 0xFF97163F, 0xFFFFA9A0, Motif.Curtain),
    "season-valentine-classics" to art(0xFF2A1720, 0xFF80505F, 0xFFF7E3D3, Motif.Beam),
    "season-awards-best" to art(0xFF33240A, 0xFFAD7F1E, 0xFFFFF1C4, Motif.Beam),
    "season-awards-drama" to art(0xFF3A0A1E, 0xFF9B1F42, 0xFFFFB6A3, Motif.Curtain),
    "season-awards-true" to art(0xFF1D2B3A, 0xFF4E6E8E, 0xFFF3E9D2, Motif.Pages),
    "season-awards-documentary" to art(0xFF15261E, 0xFF3F6B52, 0xFFE9DFB8, Motif.Lens),
    "season-blockbusters-action" to art(0xFF5A1A05, 0xFFF0641E, 0xFFFFE066, Motif.Burst),
    "season-blockbusters-space" to art(0xFF081338, 0xFF2F55D4, 0xFFA5F0FF, Motif.Planet),
    "season-blockbusters-family" to art(0xFF0B5A73, 0xFF22B1C9, 0xFFFFE27A, Motif.Peaks),
    "season-blockbusters-laughs" to art(0xFF7A2E00, 0xFFFFA22B, 0xFFFFF3C0, Motif.Mesas),
    "season-halloween-movies" to art(0xFF1C0B2E, 0xFF5D2A8C, 0xFFFF8A1F, Motif.Moon),
    "season-halloween-horror" to art(0xFF0C0708, 0xFF6B0F14, 0xFFF0452F, Motif.Forest),
    "season-halloween-family" to art(0xFF3D1A02, 0xFFD9701A, 0xFFFFF0C9, Motif.Bubbles),
    "season-halloween-mystery" to art(0xFF0B1A14, 0xFF2C5C46, 0xFFC8F28A, Motif.Keyhole),
    "season-halloween-classics" to art(0xFF141414, 0xFF55505A, 0xFFEDE6F2, Motif.Blinds),
    "genre-action" to art(0xFF5A0F12, 0xFFD8432B, 0xFFFFC145, Motif.Burst),
    "genre-comedy" to art(0xFF8A3A00, 0xFFF39B1F, 0xFFFFE9A8, Motif.Arcs),
    "genre-scifi" to art(0xFF0B1238, 0xFF3E4BC4, 0xFF8FE3FF, Motif.Planet),
    "genre-thriller" to art(0xFF10181F, 0xFF1F5C63, 0xFFE6F2C4, Motif.Spiral),
    "genre-drama" to art(0xFF3A0A1E, 0xFF9B1F42, 0xFFFFB6A3, Motif.Curtain),
    "genre-animation" to art(0xFF28105E, 0xFF7A3FF2, 0xFFFF8AD0, Motif.Bubbles),
    "genre-horror" to art(0xFF0C0708, 0xFF6B0F14, 0xFFF0452F, Motif.Forest),
    "genre-romance" to art(0xFF5B0F3A, 0xFFE0457B, 0xFFFFC2B8, Motif.Hearts),
    "genre-adventure" to art(0xFF0E3B3A, 0xFF2F8F6B, 0xFFFFD27A, Motif.Peaks),
    "genre-crime" to art(0xFF11141C, 0xFF39465F, 0xFFF2C879, Motif.Blinds),
    "genre-fantasy" to art(0xFF1B1147, 0xFF5E3FA8, 0xFFFFE2A0, Motif.Moon),
    "genre-mystery" to art(0xFF0D1F2D, 0xFF27566B, 0xFFFFCF70, Motif.Keyhole),
    "genre-family" to art(0xFF0B4A6F, 0xFF27A3C9, 0xFFFFD95A, Motif.Bubbles),
    "genre-documentary" to art(0xFF15261E, 0xFF3F6B52, 0xFFE9DFB8, Motif.Lens),
    "genre-war" to art(0xFF23230F, 0xFF6A6432, 0xFFE8B25A, Motif.Beam),
    "genre-western" to art(0xFF5C1F0B, 0xFFC9582A, 0xFFFFD08A, Motif.Mesas),
    "mood-feel-good" to art(0xFFB24A12, 0xFFFF9D3C, 0xFFFFF0B8, Motif.Arcs),
    "mood-edge" to art(0xFF180B33, 0xFF6A1FB0, 0xFFFFD23F, Motif.Burst),
    "mood-mind" to art(0xFF0A2540, 0xFF0F7C8A, 0xFFB8FFE4, Motif.Spiral),
    "mood-date" to art(0xFF3D0C2E, 0xFFB3305F, 0xFFFFD2A6, Motif.Hearts),
    "mood-scare" to art(0xFF050608, 0xFF25303A, 0xFFF5F0C8, Motif.Beam),
    "mood-epic" to art(0xFF1C2350, 0xFF6C5BB5, 0xFFFFB88A, Motif.Peaks),
    "mood-cry" to art(0xFF10233F, 0xFF3C6796, 0xFFCBE6FF, Motif.Rain),
    "mood-true" to art(0xFF33241A, 0xFF8A6546, 0xFFF6E7CC, Motif.Pages),
    "decade-2020" to art(0xFF111133, 0xFF5B4BFF, 0xFF7CF5D6, Motif.Bubbles),
    "decade-2010" to art(0xFF0C2B45, 0xFF1E88C9, 0xFFFFE066, Motif.Lens),
    "decade-2000" to art(0xFF1D2A35, 0xFF5E8296, 0xFFE4F6FF, Motif.Planet),
    "decade-1990" to art(0xFF07403F, 0xFF12A08E, 0xFFFF6FA8, Motif.Stripes),
    "decade-1980" to art(0xFF1E0A4A, 0xFFC02BA5, 0xFFFFA24D, Motif.Grid),
    "decade-1970" to art(0xFF4A1E0A, 0xFFC4561C, 0xFFFFC65C, Motif.Arcs),
    "decade-classics" to art(0xFF161616, 0xFF5B5750, 0xFFEFE7D6, Motif.Beam),
    "studio-420" to art(0xFF4B0A0E, 0xFFC2202B, 0xFFFFD9C7, Motif.Pages),
    "studio-3" to art(0xFF0C3C66, 0xFF3C95D6, 0xFFFFF2B0, Motif.Bubbles),
    "studio-41077" to art(0xFF101010, 0xFF4A4A4A, 0xFFF4F1EA, Motif.Stripes),
    "studio-10342" to art(0xFF1E4D3A, 0xFF62A86F, 0xFFF3F0C2, Motif.Peaks),
    "studio-174" to art(0xFF0F2352, 0xFF33599F, 0xFFF0CF7A, Motif.Arcs),
    "studio-2" to art(0xFF121C56, 0xFF4458C0, 0xFFE3E9FF, Motif.Moon),
    "studio-33" to art(0xFF07142B, 0xFF1F5B8F, 0xFFBFE8FF, Motif.Planet),
    "studio-1" to art(0xFF0D2016, 0xFF2E6E47, 0xFFD6F5C9, Motif.Beam),
    "network-49" to art(0xFF17101F, 0xFF4F3A6B, 0xFFE9DDF7, Motif.Grid),
    "network-213" to art(0xFF1C0507, 0xFF97121B, 0xFFFF8B7A, Motif.Curtain),
    "network-2552" to art(0xFF1B1D22, 0xFF59606E, 0xFFF1F4FA, Motif.Lens),
    "franchise-10" to art(0xFF07070F, 0xFF2B2F63, 0xFFFFE071, Motif.Planet),
    "franchise-119" to art(0xFF1D2413, 0xFF66743A, 0xFFF2D08B, Motif.Peaks),
    "franchise-1241" to art(0xFF1A1236, 0xFF5A3C78, 0xFFFFD98A, Motif.Moon),
    "franchise-726871" to art(0xFF6A2F12, 0xFFD98440, 0xFFFFE0AE, Motif.Mesas),
    "franchise-86311" to art(0xFF14204A, 0xFF5146A8, 0xFF9FE6FF, Motif.Burst),
    "franchise-263" to art(0xFF0A0E16, 0xFF27405F, 0xFFF3C26B, Motif.Blinds),
    "franchise-2344" to art(0xFF020D07, 0xFF0E5A33, 0xFF8CFFB4, Motif.Rain),
    "franchise-328" to art(0xFF1E2A10, 0xFF557A2B, 0xFFFFB04A, Motif.Forest),
    "franchise-645" to art(0xFF101114, 0xFF444A55, 0xFFF2EBDD, Motif.Lens),
    "franchise-404609" to art(0xFF12081F, 0xFF7A1E78, 0xFF67E8FF, Motif.Blinds),
    "franchise-87359" to art(0xFF3B0C0A, 0xFFB5321C, 0xFFFFD66B, Motif.Stripes),
    "franchise-9485" to art(0xFF0B1530, 0xFF1C4FA8, 0xFFFF8A3C, Motif.Road),
    "franchise-84" to art(0xFF3E2410, 0xFF9C6428, 0xFFFFDB94, Motif.Keyhole),
    "franchise-264" to art(0xFF1A0E44, 0xFF5B35C9, 0xFFFFAA3D, Motif.Grid),
    "franchise-8091" to art(0xFF050A08, 0xFF1F3B30, 0xFFB9F27C, Motif.Spiral),
    "franchise-10194" to art(0xFF2A74B8, 0xFF6DB9EC, 0xFFFFFFFF, Motif.Bubbles),
)

/**
 * A built-in folder's cover with its [title] on it. [tilt], from -1 to 1 on both axes, is read while drawing: the motif
 * slides over its background as the card tips, so it reads as standing in front of it.
 */
@Composable
internal fun BuiltInFolderCover(
    art: FolderArt,
    title: String?,
    modifier: Modifier = Modifier,
    tilt: () -> Offset = { Offset.Zero },
    liveCover: String? = null,
    posters: List<String> = emptyList(),
    corner: Dp = 10.dp,
    isHot: Boolean = false,
) {
    // On a dark page the picture sinks into the page's own colour, with a trace of the folder's.
    val page = MaterialTheme.colorScheme.background
    val scrim = if (page.luminance() < 0.1f) lerp(art.deep.scrim(), page.copy(alpha = 0.92f), 0.6f) else art.deep.scrim()
    BoxWithConstraints(modifier.clipToBounds()) {
        val hasFan = liveCover != null && posters.size == 2 && maxWidth > maxHeight * 1.3f
        Canvas(Modifier.fillMaxSize()) { drawFolderArt(art, tilt()) }
        if (liveCover != null) {
            AsyncImage(
                model = liveCover,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // A little larger than the tile, to slide under the finger like the drawings do.
                        scaleX = 1.08f
                        scaleY = 1.08f
                        translationX = tilt().x * size.minDimension * 0.03f
                        translationY = tilt().y * size.minDimension * 0.03f
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0.3f to Color.Transparent, 1f to scrim))
                    },
                contentScale = ContentScale.Crop,
            )
        }
        if (hasFan) PosterFan(posters, corner, tilt, Modifier.align(Alignment.TopEnd).height(maxHeight))
        if (isHot) {
            Text(
                stringResource(Res.string.collection_trending_tag),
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
            BasicText(
                text = title,
                modifier = Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth(if (hasFan) 0.55f else 1f)
                    .padding(start = 12.dp, end = if (hasFan) 0.dp else 12.dp, top = 11.dp, bottom = 11.dp),
                style = MaterialTheme.typography.titleLarge.copy(
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.02).em,
                    lineHeight = 1.05.em,
                ),
                autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 22.sp, stepSize = 1.sp),
                maxLines = title.count { it == ' ' }.plus(1).coerceAtMost(3), // shrinks a long word instead of breaking it
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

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
