package com.nuvio.app.features.streams

import android.app.ActivityManager
import android.content.Context
import android.content.res.Resources
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.os.Build
import android.view.Display

internal object SmartStreamDeviceContext {
    /** The application context, set by [ConnectionSpeedStorage.initialize]. */
    var context: Context? = null
}

private const val MIME_HEVC = "video/hevc"
private const val MIME_AV1 = "video/av01"
private const val MIME_DOLBY_VISION = "video/dolby-vision"

internal actual fun readSmartScreenInfo(): SmartScreenInfo {
    val context = SmartStreamDeviceContext.context
    val displayManager = context?.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
    val mode = display?.mode
    val metrics = Resources.getSystem().displayMetrics
    val width = mode?.physicalWidth ?: metrics.widthPixels
    val height = mode?.physicalHeight ?: metrics.heightPixels
    val longSide = maxOf(width, height)
    val shortSide = minOf(width, height)
    val externalDisplay = (displayManager?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.size ?: 0) > 0
    return SmartScreenInfo(
        longSidePx = longSide,
        shortSidePx = shortSide,
        hdrFormats = displayHdrFormats(display, hasDolbyVisionDecoder = decoding.dolbyVision),
        hevcHardware = decoding.hevc,
        av1Hardware = decoding.av1,
        decodes4k = decoding.in4k,
        externalDisplay = externalDisplay,
        memoryMb = context?.let(::deviceMemoryMb) ?: 4096,
    )
}

private class Decoding(val hevc: Boolean, val av1: Boolean, val dolbyVision: Boolean, val in4k: Boolean)

/** Slow to ask for, and the same for as long as the app runs. */
private val decoding by lazy {
    val decoders = hardwareVideoDecoders()
    val hevc = decoders.filter { it.supports(MIME_HEVC) }
    val av1 = decoders.filter { it.supports(MIME_AV1) }
    Decoding(
        hevc = hevc.isNotEmpty(),
        av1 = av1.isNotEmpty(),
        dolbyVision = decoders.any { it.supports(MIME_DOLBY_VISION) },
        in4k = hevc.any { it.decodes4k(MIME_HEVC, CodecProfileLevel.HEVCProfileMain10) } ||
            av1.any { it.decodes4k(MIME_AV1, CodecProfileLevel.AV1ProfileMain10) },
    )
}

private fun deviceMemoryMb(context: Context): Int? {
    val manager = context.getSystemService(ActivityManager::class.java) ?: return null
    val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return (info.totalMem / (1024 * 1024)).toInt().takeIf { it > 0 }
}

@Suppress("DEPRECATION")
private fun displayHdrFormats(display: Display?, hasDolbyVisionDecoder: Boolean): Set<SmartHdr> {
    val types = runCatching { display?.hdrCapabilities?.supportedHdrTypes }.getOrNull() ?: return emptySet()
    return buildSet {
        types.forEach { type ->
            when (type) {
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> add(SmartHdr.HDR10)
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> add(SmartHdr.HDR10_PLUS)
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> if (hasDolbyVisionDecoder) add(SmartHdr.DOLBY_VISION)
            }
        }
    }
}

private fun hardwareVideoDecoders(): List<MediaCodecInfo> = runCatching {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
        !info.isEncoder && info.isHardwareDecoder()
    }
}.getOrDefault(emptyList())

private fun MediaCodecInfo.isHardwareDecoder(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        isHardwareAccelerated
    } else {
        val lower = name.lowercase()
        !lower.startsWith("omx.google.") && !lower.startsWith("c2.android.") && !lower.contains(".sw.")
    }

private fun MediaCodecInfo.supports(mime: String): Boolean =
    supportedTypes.any { it.equals(mime, ignoreCase = true) }

private fun MediaCodecInfo.decodes4k(mime: String, main10Profile: Int): Boolean = runCatching {
    val type = supportedTypes.first { it.equals(mime, ignoreCase = true) }
    val capabilities = getCapabilitiesForType(type)
    val video = capabilities.videoCapabilities ?: return@runCatching false
    val sizeOk = video.isSizeSupported(3840, 2160) || video.isSizeSupported(3840, 1600)
    val rateOk = video.areSizeAndRateSupported(3840, 2160, 23.976) ||
        video.areSizeAndRateSupported(3840, 1600, 23.976)
    val main10 = capabilities.profileLevels.any { it.profile == main10Profile }
    sizeOk && rateOk && main10
}.getOrDefault(false)
