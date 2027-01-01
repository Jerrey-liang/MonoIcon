package com.jerrey.monoicon.theme.render

import android.graphics.Bitmap
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.theme.mask.MaskBitmapIO
import java.lang.ref.WeakReference

/** Keep just the most recent palette-independent effect across bindings and folder clones. */
internal class ArtworkMasks(
    sourceType: Int? = null,
    private val tonal: Boolean = false,
    nonSystemApp: Boolean = false,
    identity: String? = null,
) {
    val supportsSolidFill = nonSystemApp && isGeneratedSource(sourceType) && IconSourceGroups.canBeUserApp(identity)

    private class Entry(source: Bitmap, val solid: Boolean, val mask: Bitmap) {
        // A rounded source can be replaced while a slider moves.
        val source = WeakReference(source)
    }

    @Volatile private var last: Entry? = null

    fun outline(source: Bitmap) = cached(source, solid = false)

    fun solid(source: Bitmap) = if (supportsSolidFill) cached(source, solid = true) else source

    private fun cached(source: Bitmap, solid: Boolean): Bitmap {
        fun hit() = last?.takeIf { it.solid == solid && it.source.get() === source }?.mask
        hit()?.let { return it }
        return synchronized(this) {
            hit() ?: run {
                val result = if (solid) filledMask(source) else {
                    val edge = innerEdge(MaskBitmapIO.read(source), source.width, source.height)
                    MaskBitmapIO.create(edge, source.width, source.height)
                }
                result.also { last = Entry(source, solid, it) }
            }
        }
    }

    private fun filledMask(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val tone = if (tonal && source.config != Bitmap.Config.ALPHA_8) ByteArray(width * height) else null
        var index = 0
        val alpha = if (tone == null) MaskBitmapIO.read(source) else MaskBitmapIO.coverage(source) {
            tone[index++] = (it ushr 16).toByte()
            it ushr 24
        }
        val filled = SolidArtwork.coverage(alpha, width, height, tone)
        return if (filled.contentEquals(alpha)) source else MaskBitmapIO.create(filled, width, height)
    }

    companion object {
        /** Subtract an eroded copy. Thin strokes survive and no pixel outside the glyph gains coverage. */
        internal fun innerEdge(alpha: ByteArray, width: Int, height: Int): ByteArray {
            require(width > 0 && height > 0 && alpha.size == width * height)
            // About 1.4% of the mask, so line icons still have an open center.
            val radius = maxOf(1, (minOf(width, height) + 36) / 72)
            val squareRadius = (radius * 2 + 2) / 5
            val first = ByteArray(alpha.size)
            val second = if (radius > 1) ByteArray(alpha.size) else first
            var input = alpha
            var covered = 0
            // Combine square and cross neighborhoods to approximate a disk.
            // A pass can reuse the whole neighborhood covered by the last pass.
            while (covered < radius) {
                val output = if (input === first) second else first
                if (covered > 1) output.fill(0)
                val diagonal = covered < squareRadius
                val dx = if (diagonal) minOf(squareRadius - covered, 2 * covered + 1)
                    else minOf(radius - covered, maxOf(1, covered / 2))
                val dy = dx * width
                covered += dx
                for (y in covered until height - covered) {
                    for (i in y * width + covered until (y + 1) * width - covered) {
                        var a = input[i].toInt() and 255
                        if (a == 0) continue
                        a = minOf(a, input[i - dx].toInt() and 255, input[i + dx].toInt() and 255)
                        a = minOf(a, input[i - dy].toInt() and 255, input[i + dy].toInt() and 255)
                        if (diagonal) {
                            a = minOf(a, input[i - dy - dx].toInt() and 255, input[i - dy + dx].toInt() and 255)
                            a = minOf(a, input[i + dy - dx].toInt() and 255, input[i + dy + dx].toInt() and 255)
                        }
                        output[i] = a.toByte()
                    }
                }
                input = output
            }
            for (i in alpha.indices) input[i] = (alpha[i] - input[i]).toByte()
            return input
        }
    }
}
