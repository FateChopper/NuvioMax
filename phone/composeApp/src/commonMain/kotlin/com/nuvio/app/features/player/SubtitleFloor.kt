package com.nuvio.app.features.player

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How much of the window's bottom the player's controls cover while they show; subtitles stay above it. */
internal val LocalSubtitleFloor = compositionLocalOf { 0.dp }

/** The room between a subtitle and the controls under it. */
internal val SubtitleFloorGap: Dp = 8.dp

/**
 * How far from the bottom subtitles stand, as a part of the [height] they are drawn in, which ends [below] above the
 * window's bottom: where the style wants them ([wanted]), or just above the controls' [floor].
 */
internal fun subtitleBottomFraction(wanted: Float, floor: Float, below: Float, height: Float): Float =
    if (floor <= 0f || height <= 0f) wanted else maxOf(wanted, ((floor - below) / height).coerceAtMost(MaxFloor))

/** Controls that cover more of a low window than this leave the subtitles where they still have room. */
private const val MaxFloor = 0.6f
