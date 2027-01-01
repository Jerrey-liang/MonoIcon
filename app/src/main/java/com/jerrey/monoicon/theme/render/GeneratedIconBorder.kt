package com.jerrey.monoicon.theme.render

import kotlin.math.abs

/** Uniform artwork zoom inside a fixed outer plate; source pixels are never edited. */
internal class GeneratedIconBorder private constructor(
    private val outline: FloatArray,
    private val sourceWidth: Int,
    private val sourceHeight: Int,
    private val defaultExtent: Float,
    val offsetX: Float,
    val offsetY: Float,
) {
    private data class Geometry(val width: Float, val height: Float, val radius: Float)
    // Publish one immutable result: different views can use the same recipe
    // concurrently at different sizes without mixing their scale factors.
    private data class Fit(val geometry: Geometry, val limit: Float, val default: Float)
    @Volatile private var lastFit: Fit? = null

    /** 100% uses a common exterior margin; 0% fits the complete authored artwork. */
    fun glyphScale(width: Float, height: Float, radius: Float, ratio: Float): Float {
        require(width > 0f && height > 0f && width.isFinite() && height.isFinite() && radius.isFinite())
        val amount = normalizeRatio(ratio)
        val geometry = Geometry(width, height, radius.coerceIn(0f, minOf(width, height) / 2f))
        val fit = lastFit?.takeIf { it.geometry == geometry } ?: run {
            val baseScale = minOf(width / sourceWidth, height / sourceHeight)
            val limit = fitArtwork(geometry)
            // Fit the full outline, including faint edges outside the visible extent.
            val default = minOf(limit,
                DEFAULT_ARTWORK_FRACTION * minOf(width, height) / (2f * defaultExtent * baseScale))
            Fit(geometry, limit, default).also { lastFit = it }
        }
        return fit.default * amount + fit.limit * (1f - amount)
    }

    /**
     * The first occupied pixel to touch the rounded plate limits uniform zoom.
     * This also applies to dense plates and closed frames: covering the whole
     * plate would cut their corners off. A wide tile must not stretch the glyph
     * or enlarge it past the short sides just to fill its long axis.
     */
    private fun fitArtwork(geometry: Geometry): Float {
        val (width, height, radius) = geometry
        val baseScale = minOf(width / sourceWidth, height / sourceHeight)
        val halfWidth = width / 2f
        val halfHeight = height / 2f
        var fit = Float.POSITIVE_INFINITY
        for (i in outline.indices step 2) {
            val dx = abs(outline[i] - sourceWidth / 2f + offsetX) * baseScale
            val dy = abs(outline[i + 1] - sourceHeight / 2f + offsetY) * baseScale
            var high = minOf(if (dx > 0f) halfWidth / dx else Float.POSITIVE_INFINITY,
                if (dy > 0f) halfHeight / dy else Float.POSITIVE_INFINITY)
            if (!high.isFinite()) continue
            if (radius > 0f) {
                var low = 0f
                repeat(18) {
                    val scale = (low + high) / 2f
                    val x = maxOf(dx * scale - (halfWidth - radius), 0f)
                    val y = maxOf(dy * scale - (halfHeight - radius), 0f)
                    if (x * x + y * y <= radius * radius) low = scale else high = scale
                }
                high = low
            }
            fit = minOf(fit, high)
        }
        // Some full-bleed or offset sources already cross a rounded corner at
        // scale 1. Allow shrinking them so the original pattern stays intact.
        return if (fit.isFinite()) fit else 1f
    }

    companion object {
        // The visible motif (excluding transparent padding) spans about two thirds of the plate.
        const val DEFAULT_ARTWORK_FRACTION = 0.65f

        fun normalizeRatio(ratio: Float): Float = if (ratio.isFinite()) ratio.coerceIn(0f, 1f) else 1f

        /** Each source's real alpha footprint determines its no-border size. */
        fun fromAlpha(alpha: ByteArray, width: Int, height: Int, separated: Boolean = false): GeneratedIconBorder? {
            require(width > 0 && height > 0 && alpha.size == width * height)
            // A removed plate often leaves an asymmetric cast shadow. Use the solid
            // mark for alignment while retaining all shadow pixels for edge fitting.
            val cutoff = if (separated) 192 else 32
            var maximumAlpha = 0
            for (byte in alpha) {
                maximumAlpha = maxOf(maximumAlpha, byte.toInt() and 255)
                if (maximumAlpha >= cutoff) break
            }
            if (maximumAlpha == 0) return null
            val threshold = if (maximumAlpha >= cutoff) cutoff else minOf(32, maximumAlpha)
            var visibleLeft = width
            var visibleTop = height
            var visibleRight = -1
            var visibleBottom = -1
            // A rounded rectangle is convex. Each row's left/right occupied
            // pixel-cell corners bound all artwork, including disconnected
            // strokes and enclosed holes, without filling or editing its alpha.
            val outline = FloatArray(height * 8)
            var size = 0
            for (y in 0 until height) {
                val row = y * width
                var left = 0
                while (left < width && alpha[row + left].toInt() == 0) left++
                if (left == width) continue
                var right = width - 1
                while (alpha[row + right].toInt() == 0) right--

                // Only the first and last pixel above threshold affect extent.
                var first = left
                while (first <= right && (alpha[row + first].toInt() and 255) < threshold) first++
                if (first <= right) {
                    var last = right
                    while ((alpha[row + last].toInt() and 255) < threshold) last--
                    visibleLeft = minOf(visibleLeft, first)
                    visibleRight = maxOf(visibleRight, last)
                    visibleTop = minOf(visibleTop, y)
                    visibleBottom = y
                }
                for (edgeY in y..y + 1) {
                    outline[size++] = left.toFloat()
                    outline[size++] = edgeY.toFloat()
                    outline[size++] = (right + 1).toFloat()
                    outline[size++] = edgeY.toFloat()
                }
            }
            val centerX = if (separated) (visibleLeft + visibleRight + 1) / 2f else width / 2f
            val centerY = if (separated) (visibleTop + visibleBottom + 1) / 2f else height / 2f
            val defaultExtent = maxOf(centerX - visibleLeft, visibleRight + 1f - centerX,
                centerY - visibleTop, visibleBottom + 1f - centerY)
            return GeneratedIconBorder(outline.copyOf(size), width, height, defaultExtent,
                width / 2f - centerX, height / 2f - centerY)
        }
    }
}
