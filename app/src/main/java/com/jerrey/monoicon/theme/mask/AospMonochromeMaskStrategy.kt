package com.jerrey.monoicon.theme.mask

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.VectorDrawable
import com.jerrey.monoicon.cache.MonochromeCache
import com.jerrey.monoicon.color.IconDrawableCache
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.image.DrawableConverter
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.mask.GenerateResult

/** Resolves the configured sources and renders the first usable mask with AOSP geometry. */
class AospMonochromeMaskStrategy(
    private val generatedBorderRatio: Float? = null,
    private val sourceChain: IconSourceChain? = null,
    /** Offline rendering supplies the raw drawable and the actual destination resolution. */
    private val apkRenderSize: Int? = null,
    private val resourceContext: Context? = null,
) : MaskStrategy {

    private data class SourceMask(
        val bitmap: Bitmap,
        val source: Int,
        val keyBitmap: Bitmap = bitmap,
        val tonal: Boolean = false,
    )

    private var themeId: String = ""
    private var contextStr: String = ""

    override fun configureCache(themeId: String, context: String) {
        this.themeId = themeId
        this.contextStr = context
    }

    override fun generate(d: Drawable, identity: String?): GenerateResult? =
        generate(d, identity, packageDefault = null)

    /** Exports can still resolve external artwork if their APK icon cannot be loaded. */
    fun generate(
        d: Drawable?, identity: String?, packageDefault: Boolean?, captured: Boolean = false,
    ): GenerateResult? {
        val preferences = if (generatedBorderRatio == null || sourceChain == null)
            ConfigManager.getEffectiveIconStyle(identity) else null
        val borderRatio = generatedBorderRatio ?: checkNotNull(preferences).generatedBorderRatio
        val chain = sourceChain ?: checkNotNull(preferences).sourceChain

        // AOSP receives the raw APK AdaptiveIconDrawable before launcher
        // theming. HyperOS hands the display hook a LayerAdaptiveIconDrawable,
        // so Hook 7's isolated raw copy is the authoritative AOSP input when
        // available.
        // A concurrent bind for another profile may have replaced the component-only entry.
        val rawCached = when {
            captured -> d
            apkRenderSize == null && identity != null -> IconDrawableCache.get(identity)
            else -> null
        }
        val preferred = rawCached ?: d
        val rawUsed = rawCached != null && rawCached !== d
        val size = apkRenderSize ?: preferred?.let {
            runCatching { aospTargetSize(it, d ?: it) }.getOrNull()
        } ?: 192
        val resolved = chain.enabledInOrder.firstNotNullOfOrNull { source ->
            runCatching {
                when (source) {
                    IconSource.NATIVE -> preferred?.let { nativeMask(it, size) }
                    IconSource.PERFECT_ICONS -> perfectMask(identity, packageDefault, size)
                    IconSource.LAWNICONS -> lawniconsMask(identity, size)
                    IconSource.GENERATED -> preferred?.let {
                        generatedMask(it, d ?: it, size, borderRatio, rawCached != null)
                    }
                }
            }.onSuccess { result ->
                logd(TAG) { "icon=$identity attempted=$source size=$size usable=${result != null}" }
            }.onFailure { failure ->
                logw(TAG, "icon=$identity source=$source failed, trying next source", failure)
            }.getOrNull()
        }
        if (resolved == null) {
            logd(TAG) { "icon=$identity no usable mask enabled=${chain.enabledInOrder} rawAvailable=${preferred != null}" }
            return null
        }

        val (mask, source, keyBitmap, tonal) = resolved
        logd(TAG) { "[AospMask] source=$source raw=$rawUsed identity=$identity" }
        // Offline PNGs already have a versioned package cache. Reuse the actual mask just
        // computed, even when an updated APK matches the launcher's sampled bitmap fingerprint.
        // Captured requests already have a profile/configuration-aware recipe cache.
        // Avoid fingerprinting and retaining a second copy after doing all the work.
        if (captured || apkRenderSize != null) return GenerateResult(mask, source, rawUsed, cacheHit = false, tonal = tonal)
        val cacheKey = MonochromeCache.shared.buildKey(
            "generated_v7_visible_plate_${borderRatio.toBits()}_$themeId", contextStr, identity, keyBitmap, source)
        if (cacheKey != null) {
            val cached = MonochromeCache.shared.get(cacheKey)
            if (cached != null) {
                return GenerateResult(cached, source, rawUsed, cacheHit = true, tonal = tonal)
            }
            MonochromeCache.shared.put(cacheKey, mask)
        }
        return GenerateResult(mask, source, rawUsed, cacheHit = false, tonal = tonal)
    }

    /**
     * Closest available equivalent to AOSP's BaseIconFactory.iconBitmapSize.
     */
    private fun aospTargetSize(source: Drawable, display: Drawable): Int {
        // Some APKs ship 2000px+ launcher icons. A mask that large is never shown
        // at that size (a 2x2 icon is about 500px) but costs ~20 MB, which is
        // more than the whole generated-icon cache, so it was re-rendered on the
        // UI thread at every bind. Cap it at the largest on-screen size.
        return rawTargetSize(source, display).coerceAtMost(MAX_TARGET_SIZE)
    }

    private fun rawTargetSize(source: Drawable, display: Drawable): Int {
        val bitmap = (source as? BitmapDrawable)?.bitmap
        if (bitmap != null && !bitmap.isRecycled) {
            return maxOf(bitmap.width, bitmap.height).coerceAtLeast(1)
        }
        val sourceSize = maxOf(source.intrinsicWidth, source.intrinsicHeight)
        if (sourceSize > 0) return sourceSize
        return maxOf(display.intrinsicWidth, display.intrinsicHeight).coerceAtLeast(1)
    }

    private fun lawniconsMask(identity: String?, size: Int): SourceMask? {
        val mask = identity?.let { LawniconsAssetSource.lookupMask(it, size) } ?: return null
        return SourceMask(mask, MaskStrategy.SOURCE_LAWNICONS)
    }

    private fun nativeMask(source: Drawable, size: Int): SourceMask? {
        val adaptive = source as? AdaptiveIconDrawable ?: return null
        val layer = DrawableConverter.getMonochromeLayer(adaptive) ?: return null
        val mask = LabMonochromeExtractor.extractPixelNativeMonochrome(layer, size) ?: return null
        return usableMask(mask, MaskStrategy.SOURCE_NATIVE, tonal = false)
    }

    private fun perfectMask(identity: String?, packageDefault: Boolean?, size: Int): SourceMask? {
        val context = resourceContext ?: processContext ?: return null
        val name = identity ?: return null
        if (packageDefault == false) return null
        val packageName = name.substringBefore('/')
        val mask = PerfectIcons.mask(context, packageName, size.coerceIn(96, 512)) {
            packageDefault ?: PackageIconEligibility.isPackageDefault(context, name)
        } ?: return null
        return usableMask(mask, MaskStrategy.SOURCE_PERFECT_ICONS)
    }

    /** All of these paths generate a mask from the same app-provided icon. */
    private fun generatedMask(
        preferred: Drawable, display: Drawable, size: Int, borderRatio: Float, rawCached: Boolean,
    ): SourceMask? {
        val aosp = runCatching {
            if (preferred is AdaptiveIconDrawable) {
                AospMonochromeFactory.adaptiveMask(preferred, size)?.let { (bitmap, source) ->
                    usableMask(bitmap, source)
                }
            } else if (apkRenderSize != null || rawCached || display is BitmapDrawable || display is VectorDrawable) {
                val wrapped = DrawableConverter.wrapAospLegacyIcon(preferred, size)
                wrapped?.let { AospMonochromeFactory.wrap(it, size, borderRatio) }?.let { mask ->
                    usableMask(mask, MaskStrategy.SOURCE_AOSP_LEGACY, keyBitmap = (preferred as? BitmapDrawable)?.bitmap ?: mask)
                }
            } else {
                null
            }
        }.getOrNull()
        if (aosp != null) return aosp
        val bounds = Rect(display.bounds)
        val render = try {
            DrawableConverter.renderToBitmap(display, apkRenderSize)
        } finally {
            display.bounds = bounds
        } ?: return null
        return try {
            LabMonochromeExtractor.extractFromBitmap(
                render, luminanceDelta = null, borderRatio = borderRatio,
            )?.let { usableMask(it, MaskStrategy.SOURCE_LUMINANCE) }
        } finally {
            render.recycle()
        }
    }

    private fun usableMask(
        bitmap: Bitmap, source: Int, keyBitmap: Bitmap = bitmap,
        tonal: Boolean = bitmap.config == Bitmap.Config.ARGB_8888,
    ): SourceMask? {
        if (hasUsableGlyph(bitmap, tonal)) return SourceMask(bitmap, source, keyBitmap, tonal)
        bitmap.recycle()
        return null
    }

    companion object {
        @Volatile private var processContext: Context? = null

        internal fun initialize(context: Context) {
            processContext = context.applicationContext ?: context
        }

        private const val TAG = "MonoIcon.AospMask"

        /** Largest mask edge ever drawn: a 2x2 launcher icon is about 500 px. */
        private const val MAX_TARGET_SIZE = 512

        internal fun hasUsableGlyph(mask: Bitmap, tonal: Boolean = false): Boolean {
            // Early exit only helps memory bandwidth if the readback also stops.
            val width = mask.width
            val height = mask.height
            val rows = (16384 / width).coerceIn(1, height)
            val pixels = IntArray(width * rows)
            var min = 255
            var max = 0
            var minTone = 255
            var maxTone = 0
            var y = 0
            while (y < height) {
                val count = minOf(rows, height - y)
                mask.getPixels(pixels, 0, width, 0, y, width, count)
                y += count
                for (i in 0 until width * count) {
                    val pixel = pixels[i]
                    val alpha = pixel ushr 24
                    min = minOf(min, alpha)
                    max = maxOf(max, alpha)
                    if (tonal && alpha >= 32) {
                        // Fully opaque generated artwork can carry its entire glyph in RGB.
                        val tone = pixel ushr 16 and 255
                        minTone = minOf(minTone, tone)
                        maxTone = maxOf(maxTone, tone)
                    }
                    if (max >= 32 && (max - min >= 16 || maxTone - minTone >= 16)) return true
                }
            }
            return false
        }
    }
}
