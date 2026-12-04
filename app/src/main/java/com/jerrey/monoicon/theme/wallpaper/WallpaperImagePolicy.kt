package com.jerrey.monoicon.theme.wallpaper

import com.jerrey.monoicon.material2025.quantize.QuantizerCelebi
import com.jerrey.monoicon.material2025.score.Score
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt

/** Limit the memory used to decode the system's preview image. */
internal object WallpaperImagePolicy {
    const val MAX_ENCODED_BYTES = 32 * 1024 * 1024
    const val MAX_IMAGE_PIXELS = 1_500_000
    const val MAX_IMAGE_EDGE = 1536
    const val MAX_SEED_EDGE = 128
    const val MAX_SEED_COLORS = 4
    const val STABLE_FALLBACK_COLOR = 0xff4285f4.toInt()

    fun previewDimensions(width: Int, height: Int): Pair<Int, Int> =
        dimensions(width, height, MAX_IMAGE_EDGE, MAX_IMAGE_PIXELS)

    fun dimensions(width: Int, height: Int, edge: Int, pixels: Int): Pair<Int, Int> {
        require(width > 0 && height > 0 && edge > 0 && pixels > 0)
        val scale = min(1.0, min(edge.toDouble() / maxOf(width, height), sqrt(pixels.toDouble() / width / height)))
        return maxOf(1, floor(width * scale).toInt()) to maxOf(1, floor(height * scale).toInt())
    }

    fun seedsFromPixels(pixels: IntArray): List<Int> {
        require(pixels.size <= MAX_SEED_EDGE * MAX_SEED_EDGE)
        val opaque = IntArray(pixels.size)
        var count = 0
        for (pixel in pixels) {
            if (pixel ushr 24 >= 128) opaque[count++] = pixel or 0xff000000.toInt()
        }
        if (count == 0) return emptyList()
        val population = QuantizerCelebi.quantize(opaque.copyOf(count), MAX_SEED_EDGE)
        val dominant = population.maxByOrNull { it.value }?.key ?: return emptyList()
        // Keep the wallpaper's dominant color when Material's chroma filter excludes every color.
        return Score.score(population, MAX_SEED_COLORS, dominant, true)
    }
}
