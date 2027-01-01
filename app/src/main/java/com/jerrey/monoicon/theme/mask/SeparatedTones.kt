package com.jerrey.monoicon.theme.mask

/** Zero is the main ink, higher values are highlights. Keep the same polarity across themes. */
internal object SeparatedTones {
    fun normalize(glyph: IntArray, original: IntArray) {
        require(glyph.size == original.size)
        val histogram = IntArray(256)
        val dominant = IntArray(3)
        var body = 0L
        var field = 0L
        var subjects = 0
        var removed = 0
        for (i in glyph.indices) {
            val coverage = glyph[i] ushr 24
            if (coverage >= 192) {
                val rgb = glyph[i]
                val tone = luminance(rgb)
                val r = rgb ushr 16 and 255
                val g = rgb ushr 8 and 255
                val b = rgb and 255
                val peak = maxOf(r, g, b)
                if (peak - minOf(r, g, b) >= 96) {
                    val channel = when (peak) {
                        r -> 0
                        g -> 1
                        else -> 2
                    }
                    dominant[channel]++
                }
                histogram[tone]++
                body += tone
                subjects++
            } else if (coverage == 0 && original[i] ushr 24 >= 240) {
                field += luminance(original[i])
                removed++
            }
        }
        // An embossed white mark on a coloured plate has the opposite polarity
        // to a dark mark on a pale plate. Ignore the faint outer shadow in both.
        val reverse = removed > 0 && body * removed > field * subjects
        fun endpoint(start: Int, step: Int): Int {
            var left = subjects / 100
            var tone = start
            while (tone in 0..255) {
                left -= histogram[tone]
                if (left < 0) return tone
                tone += step
            }
            return start
        }
        val low = endpoint(0, 1)
        val high = endpoint(255, -1)
        // A translucent white emblem on a bright plate should not acquire the
        // same weight as opaque white. Estimate transmission relative to the field.
        val translucent = reverse && low >= 192 && high >= 232 && high - low >= 12
        val whitePoint = if (translucent) 255 else high
        // When adjacent highly saturated hues make up one mark, their RGB
        // luminances can differ wildly even where the surface is equally bright.
        val multicolor = subjects > 0 && dominant.sum() * 8 >= subjects * 7 &&
            dominant.all { it * 16 >= subjects }
        // Do not stretch a subtle gradient (or PNG rounding noise) across
        // the whole palette. Reserve some contrast for the brightest detail.
        val span = if (translucent) maxOf(64, (255 - (field / removed).toInt()) * 7 / 10)
            else maxOf(128, high - low)
        // A few flat colour blocks often *are* the logo. Keep more contrast
        // between them than between neighbouring hues on a continuous surface.
        val flatRegions = subjects >= 64 && histogram.max() * 16 >= subjects
        // A handful of highlights can otherwise make the entire body of a dark
        // embossed control look like another faint highlight.
        val faintBody = reverse && high - low >= 128 && body < (low + (high - low) / 4) * subjects.toLong()
        val range = when {
            multicolor && flatRegions -> 170
            // Overlapping petals and ribbons still need a visible boundary.
            // Keep the lightest region above 60% of the palette's contrast.
            multicolor && subjects >= 64 -> 116
            multicolor -> 44
            faintBody -> 126
            else -> 216
        }
        val table = IntArray(256) { value ->
            val distance = if (reverse) whitePoint - value else value - low
            val detail = (distance.coerceIn(0, span) * range + span / 2) / span
            detail * 0x010101
        }
        for (i in glyph.indices) {
            val pixel = glyph[i]
            val alpha = pixel and -0x1000000
            if (alpha == 0) continue
            glyph[i] = alpha or table[luminance(pixel)]
        }
    }

    private fun luminance(pixel: Int): Int =
        ((pixel ushr 16 and 255) * 54 + (pixel ushr 8 and 255) * 183 + (pixel and 255) * 19 + 128) ushr 8
}
