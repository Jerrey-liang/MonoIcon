package com.jerrey.monoicon.theme.mask

import android.graphics.Bitmap

/** Keeps the edge coverage separate from the ink strength of the extracted subject. */
internal object SeparatedArtwork {
    fun fromBitmap(bitmap: Bitmap?, targetSize: Int): Bitmap? {
        if (bitmap == null || bitmap.isRecycled || bitmap.config == Bitmap.Config.HARDWARE ||
            bitmap.width != bitmap.height || bitmap.width < 16
        ) return null
        val size = minOf(bitmap.width, 512)
        val input = if (bitmap.width == size) bitmap else Bitmap.createScaledBitmap(bitmap, size, size, true)
        val colors = IntArray(size * size)
        try {
            input.getPixels(colors, 0, size, 0, 0, size, size)
        } finally {
            if (input !== bitmap) input.recycle()
        }
        return fromPixels(colors, size, targetSize)
    }

    fun fromPixels(pixels: IntArray, size: Int, targetSize: Int): Bitmap? {
        val glyph = ArtworkSeparation.extract(pixels, size, size) ?: return null
        SeparatedTones.normalize(glyph, pixels)
        val mask = Bitmap.createBitmap(glyph, size, size, Bitmap.Config.ARGB_8888)
        if (size == targetSize) return mask
        return try {
            Bitmap.createScaledBitmap(mask, targetSize, targetSize, true)
        } finally {
            mask.recycle()
        }
    }
}
