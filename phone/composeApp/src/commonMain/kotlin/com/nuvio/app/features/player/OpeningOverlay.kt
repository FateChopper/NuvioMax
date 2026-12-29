package com.nuvio.app.features.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.foldable.motion.OpeningWords
import com.nuvio.app.foldable.motion.PlaybackFlight
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_close
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun OpeningOverlay(
    artwork: String?,
    /** Read aloud with a screen reader. The page itself has no words. */
    title: String?,
    onBack: () -> Unit,
    horizontalSafePadding: Dp,
    modifier: Modifier = Modifier,
    /** Set when the tapped picture is on its way here: it goes on as the picture, and the logo waits for it. */
    flight: PlaybackFlight? = null,
) {
    val words = flight?.words ?: remember { OpeningWords() }
    LaunchedEffect(words) { words.appear { flight?.landed != false } }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val picture = flight?.painter
        if (picture != null || artwork != null) {
            if (picture != null) {
                Image(picture, contentDescription = null, Modifier.fillMaxSize(), Alignment.TopCenter, ContentScale.Crop)
            } else {
                AsyncImage(
                    model = artwork,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = words.alpha }
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color.Black.copy(alpha = 0.3f),
                                0.35f to Color.Black.copy(alpha = 0.6f),
                                0.7f to Color.Black.copy(alpha = 0.8f),
                                1f to Color.Black.copy(alpha = 0.9f),
                            ),
                        ),
                    ),
            )
        }

        NuvioBackButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(LocalVerticalBarPadding.current)
                .windowInsetsPadding(WindowInsets.safeContent.only(WindowInsetsSides.Top))
                .padding(top = 20.dp, start = horizontalSafePadding, end = horizontalSafePadding + 20.dp),
            containerColor = Color.Black.copy(alpha = 0.3f),
            contentColor = Color.White,
            buttonSize = 44.dp,
            iconSize = 24.dp,
            contentDescription = stringResource(Res.string.compose_player_close),
        )

        LoadingAnimation(
            Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    alpha = words.alpha
                    scaleX = words.scale
                    scaleY = words.scale
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .semantics { if (!title.isNullOrBlank()) contentDescription = title },
            size = minOf(LoadingSize, maxHeight * 0.3f),
        )
    }
}

private val LoadingSize = 128.dp
