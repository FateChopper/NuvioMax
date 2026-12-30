package com.nuviomax.tv.motion

import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/** Colours that only a Dolby Vision decoder can read. Media3 has no other for profile 7 either. */
private val OnlyDolbyVision = Regex("dv(he|h1|a1|av)\\.0[57].*")

/**
 * Whether pictures can be filled in for a film in this format while it stays HDR: HDR10, HDR10+ and HLG, and Dolby Vision that
 * has one of those underneath. The player's GPU steps work with the film's own light then.
 */
@OptIn(UnstableApi::class)
internal fun Format.keepsHdrInMotion(): Boolean {
    val colours = colorInfo ?: return false
    if (!colours.isDataSpaceValid || colours.colorSpace != C.COLOR_SPACE_BT2020) return false
    if (codecs?.lowercase()?.matches(OnlyDolbyVision) == true) return false
    return when (colours.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> GpuHdr.pq
        // As Media3 does it: Android 13 shows it as PQ.
        C.COLOR_TRANSFER_HLG -> if (Build.VERSION.SDK_INT < 34) GpuHdr.pq else GpuHdr.hlg
        else -> false
    }
}

/** What this device's GPU can hand to the screen. Without it Media3 would turn the film into one without HDR. */
@OptIn(UnstableApi::class)
private object GpuHdr {
    val pq by lazy { readsFilms && supports { GlUtil.isBt2020PqExtensionSupported() } }
    val hlg by lazy { readsFilms && supports { GlUtil.isBt2020HlgExtensionSupported() } }
    private val readsFilms by lazy { supports { GlUtil.isYuvTargetExtensionSupported() } }

    private fun supports(ask: () -> Boolean): Boolean = try {
        ask()
    } catch (_: GlUtil.GlException) {
        false
    }
}

/** Finds no Dolby Vision decoder, so that the player takes the HDR picture underneath: a GPU can't read the other one. */
@OptIn(UnstableApi::class)
internal val WithoutDolbyVision = MediaCodecSelector { mimeType, secure, tunneling ->
    if (mimeType == MimeTypes.VIDEO_DOLBY_VISION) emptyList()
    else MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
}
