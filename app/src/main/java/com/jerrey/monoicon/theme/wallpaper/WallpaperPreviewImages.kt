package com.jerrey.monoicon.theme.wallpaper

import android.app.WallpaperColors
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.ParcelFileDescriptor
import androidx.core.graphics.drawable.toBitmap
import java.io.File

internal object WallpaperPreviewImages {
    fun androidSeedsFromBitmap(bitmap: Bitmap): List<Int> =
        androidSeeds(WallpaperColors.fromBitmap(bitmap))

    fun androidSeeds(colors: WallpaperColors?): List<Int> =
        listOfNotNull(colors?.primaryColor, colors?.secondaryColor, colors?.tertiaryColor)
            .map { it.toArgb() }
            .distinct()

    fun seedsFromBitmap(bitmap: Bitmap): List<Int> {
        val maxEdge = WallpaperImagePolicy.MAX_SEED_EDGE
        val (width, height) = WallpaperImagePolicy.dimensions(bitmap.width, bitmap.height, maxEdge, maxEdge * maxEdge)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val sourceY = ((y + 0.5) * bitmap.height / height).toInt()
            for (x in 0 until width) {
                val sourceX = ((x + 0.5) * bitmap.width / width).toInt()
                pixels[y * width + x] = bitmap.getPixel(sourceX, sourceY)
            }
        }
        return WallpaperImagePolicy.seedsFromPixels(pixels)
    }

    fun decode(descriptor: ParcelFileDescriptor): Bitmap? {
        if (descriptor.statSize !in 1..WallpaperImagePolicy.MAX_ENCODED_BYTES.toLong()) return null
        return decode { BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, it) }
    }

    fun decode(file: File): Bitmap? {
        if (file.length() !in 1..WallpaperImagePolicy.MAX_ENCODED_BYTES.toLong()) return null
        return decode { BitmapFactory.decodeFile(file.path, it) }
    }

    fun render(drawable: Drawable, width: Int, height: Int): Bitmap {
        val (outputWidth, outputHeight) = WallpaperImagePolicy.previewDimensions(
            drawable.intrinsicWidth.takeIf { it > 0 } ?: width,
            drawable.intrinsicHeight.takeIf { it > 0 } ?: height,
        )
        val preview = drawable.toBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        // toBitmap may return a shared drawable resource instead of a new bitmap.
        return if (drawable is BitmapDrawable && preview === drawable.bitmap) {
            preview.copy(Bitmap.Config.ARGB_8888, false)
        } else preview
    }

    private fun decode(decode: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val (width, height) = WallpaperImagePolicy.previewDimensions(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (bounds.outWidth.toLong() / sample * (bounds.outHeight / sample) > WallpaperImagePolicy.MAX_IMAGE_PIXELS ||
            maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > WallpaperImagePolicy.MAX_IMAGE_EDGE) {
            sample *= 2
        }
        val bitmap = decode(BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: return null
        if (bitmap.width <= width && bitmap.height <= height) return bitmap
        return Bitmap.createScaledBitmap(bitmap, width, height, true).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }
}
