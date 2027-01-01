package com.jerrey.monoicon.theme.mask

import android.graphics.Bitmap
import java.nio.ByteBuffer

/** ALPHA_8 rows can be padded when an icon has an odd intrinsic width. */
internal object MaskBitmapIO {
    fun create(alpha: ByteArray, width: Int, height: Int): Bitmap {
        require(alpha.size == width * height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
        val rows = if (bitmap.rowBytes == width) alpha else {
            ByteArray(bitmap.rowBytes * height).also { padded ->
                repeat(height) { y -> alpha.copyInto(padded, y * bitmap.rowBytes, y * width, (y + 1) * width) }
            }
        }
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(rows))
        return bitmap
    }

    /** [pixels] is caller-owned scratch and may be rewritten before copying to the bitmap. */
    fun createGeneratedArtwork(
        pixels: IntArray, width: Int, height: Int,
        range: GeneratedMaskProcessor.ToneRange = GeneratedMaskProcessor.analyze(pixels),
    ): Bitmap {
        if (GeneratedMaskProcessor.mapMultiToneInPlace(pixels, range)) {
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
        return create(ByteArray(pixels.size) { (pixels[it] ushr 24).toByte() }, width, height)
    }

    fun read(bitmap: Bitmap): ByteArray {
        if (bitmap.config == Bitmap.Config.ALPHA_8 && bitmap.rowBytes == bitmap.width) {
            val alpha = ByteArray(bitmap.width * bitmap.height)
            bitmap.copyPixelsToBuffer(ByteBuffer.wrap(alpha))
            return alpha
        }
        return coverage(bitmap) { it ushr 24 }
    }

    inline fun coverage(bitmap: Bitmap, value: (Int) -> Int): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val alpha = ByteArray(width * height)
        // getPixels handles color conversion and row padding. Bound the scratch
        // space for large APK resources instead of allocating a second full image.
        val rows = (16384 / width).coerceIn(1, height)
        val pixels = IntArray(width * rows)
        var y = 0
        while (y < height) {
            val count = minOf(rows, height - y)
            bitmap.getPixels(pixels, 0, width, 0, y, width, count)
            val offset = y * width
            for (i in 0 until width * count) alpha[offset + i] = value(pixels[i]).toByte()
            y += count
        }
        return alpha
    }
}
