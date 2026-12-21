package com.bepinex.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.InputStream

internal fun imageSampleSize(width: Int, height: Int, maxEdge: Int): Int {
    require(maxEdge > 0)
    var sample = 1
    val edge = maxOf(width, height)
    while (edge / sample / 2 >= maxEdge || (width.toLong() / sample) * (height / sample) > 3_000_000L) {
        sample *= 2
    }
    return sample
}

internal fun decodeIcon(maxEdge: Int, open: () -> InputStream?): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = imageSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
    }
    open()?.use { BitmapFactory.decodeStream(it, null, options) }
}.getOrNull()
