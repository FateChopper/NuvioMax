package com.nuvio.app.features.cast

import com.nuvio.app.features.player.SubtitleSyncCue

/** WebVTT, the only subtitle text a cast receiver reads. */
internal fun webVtt(cues: List<SubtitleSyncCue>): String = buildString {
    append("WEBVTT\n\n")
    for (cue in cues) {
        val text = cue.text.lines().filter { it.isNotBlank() }.joinToString("\n") {
            it.replace("&", "&amp;").replace("<", "&lt;").replace("-->", "->")
        }
        if (text.isEmpty() || cue.endTimeMs <= cue.startTimeMs) continue
        append(vttTime(cue.startTimeMs)).append(" --> ").append(vttTime(cue.endTimeMs)).append('\n').append(text).append("\n\n")
    }
}

private fun vttTime(ms: Long): String {
    fun two(value: Long) = value.toString().padStart(2, '0')
    val time = ms.coerceAtLeast(0L)
    return "${two(time / 3_600_000)}:${two(time / 60_000 % 60)}:${two(time / 1000 % 60)}.${(time % 1000).toString().padStart(3, '0')}"
}
