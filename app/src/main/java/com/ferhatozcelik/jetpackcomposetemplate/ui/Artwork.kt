package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** Embedded cover art, which ExoPlayer has already read from the file. */
object Artwork {
    /** Decodes at the smallest power-of-two scale that is still at least [minPx] on each side. */
    fun decode(bytes: ByteArray, minPx: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        var sample = 1
        while (options.outWidth / (sample * 2) >= minPx && options.outHeight / (sample * 2) >= minPx) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
