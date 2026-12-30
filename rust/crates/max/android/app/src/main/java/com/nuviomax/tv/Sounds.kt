package com.nuviomax.tv

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool

/**
 * The quiet sounds of the menus, the same ones as on a computer. `sound/android.rs` says which one is due, on a thread of
 * its own.
 */
internal class Sounds(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val ready = HashSet<Int>()
    private val pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build(),
    ).build().apply {
        setOnLoadCompleteListener { _, sound, status -> if (status == 0) synchronized(ready) { ready += sound } }
    }
    private val sounds = FILES.map { pool.load(context, it, 1) }

    /** [at] is a place in [FILES]. Nothing is heard over music, also another app's, or a call. */
    fun play(at: Int, loud: Float) {
        val sound = sounds.getOrNull(at) ?: return
        if (synchronized(ready) { sound !in ready }) return
        if (audio.isMusicActive || audio.mode != AudioManager.MODE_NORMAL) return
        pool.play(sound, loud, loud, 1, 0, 1f)
    }

    private companion object {
        /** In the order of `sound/android.rs`. */
        val FILES = intArrayOf(
            R.raw.ui_move, R.raw.ui_move_2, R.raw.ui_move_3, R.raw.ui_move_4, R.raw.ui_choose, R.raw.ui_back, R.raw.ui_on,
            R.raw.ui_off, R.raw.ui_error, R.raw.ui_done,
        )
    }
}
