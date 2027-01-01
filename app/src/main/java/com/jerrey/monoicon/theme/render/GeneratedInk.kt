package com.jerrey.monoicon.theme.render

/** A dominant tone in an unseparated grayscale foreground, independent of the current theme. */
internal data class GeneratedInk(val dark: Boolean, val detailScale: Float) {
    class Measure {
        private var total = 0L
        private var dark = 0L
        private var light = 0L
        private var black = 0L
        private var white = 0L
        private var solidBlack = false
        private var solidWhite = false
        private var low = 255
        private var high = 0
        private var alphaSquared = 0L
        private var count = 0L

        fun add(pixel: Int) {
            count++
            val alpha = pixel ushr 24
            if (alpha < 32) return
            val tone = pixel ushr 16 and 255
            total += alpha
            alphaSquared += alpha * alpha
            low = minOf(low, tone)
            high = maxOf(high, tone)
            if (tone < 96) dark += alpha
            if (tone >= 160) light += alpha
            if (tone < 16) black += alpha
            if (tone >= 240) white += alpha
            if (alpha >= 240) {
                if (tone < 16) solidBlack = true
                if (tone >= 240) solidWhite = true
            }
        }

        fun result(): GeneratedInk? {
            if (total == 0L) return null
            if (high - low < 12) return GeneratedInk(low < 128, 0f)
            // A full-bleed image has no independent silhouette to tint.
            if (total * 10 >= count * 255 * 9) return null
            // A genuine black-and-white drawing can have a very small but important
            // second mark. Keep its brightness order even if most of it is white.
            if (solidBlack && solidWhite && (black + white) * 20 >= total * 19) return null
            // White lettering on a softer tinted emblem can have less area
            // than the emblem. Only reverse when two distinct bands remain,
            // and only the bright band is concentrated at its endpoint.
            val darkInk = when {
                maxOf(dark, light) * 4 >= total * 3 -> dark > light
                (dark + light) * 10 >= total * 9 && white * 4 >= total &&
                    white * 4 >= light * 3 && black * 2 < dark -> false
                else -> return null
            }
            // Translucent strokes are already attenuated by coverage. Limit the
            // additional attenuation, particularly when the glyph punches out alpha.
            val meanCoverage = alphaSquared.toFloat() / (total * 255)
            return GeneratedInk(darkInk, meanCoverage.coerceIn(0.5f, 1f))
        }
    }
}
