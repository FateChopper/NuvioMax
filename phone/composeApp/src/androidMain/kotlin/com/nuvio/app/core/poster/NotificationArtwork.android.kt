package com.nuvio.app.core.poster

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** Read the bounds first so a compressed poster never needs a full-size bitmap in a worker. */
internal fun decodeNotificationArtwork(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val sample = notificationSampleSize(bounds.outWidth, bounds.outHeight) ?: return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

private const val MaxEdgePx = 1_024

internal fun notificationSampleSize(width: Int, height: Int): Int? {
    if (width <= 0 || height <= 0) return null
    val edge = maxOf(width, height)
    var sample = 1
    while (edge > MaxEdgePx.toLong() * sample) sample *= 2
    return sample
}
