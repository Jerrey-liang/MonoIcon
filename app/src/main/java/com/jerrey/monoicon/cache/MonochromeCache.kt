package com.jerrey.monoicon.cache

import android.graphics.Bitmap
import android.util.LruCache
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.theme.mask.MaskStrategy

private const val TAG = "MonoIcon.MonoCache"

/** Byte-bounded mask cache. Each view wraps the shared bitmap in its own stateful drawable. */
class MonochromeCache(
    private val maxBytes: Int = (Runtime.getRuntime().maxMemory() / 16).toInt()
) {

    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** Current total bytes retained (LruCache byte budget). */
    val size: Int get() = cache.size()

    /** Include the rendering context and sampled pixels so a component can have distinct masks. */
    fun buildKey(themeId: String, context: String,
                 identity: String?, bitmap: Bitmap?, source: Int): String? {
        if (identity.isNullOrBlank()) return null
        if (bitmap == null || bitmap.isRecycled) return null
        val w = bitmap.width
        val h = bitmap.height
        val src = when (source) {
            MaskStrategy.SOURCE_NATIVE -> "NATIVE"
            MaskStrategy.SOURCE_FOREGROUND -> "FG"
            MaskStrategy.SOURCE_AOSP_ADAPTIVE -> "AOSP_ADAPTIVE"
            MaskStrategy.SOURCE_AOSP_ADAPTIVE_SILHOUETTE -> "AOSP_ADAPTIVE_SILHOUETTE"
            MaskStrategy.SOURCE_AOSP_LEGACY -> "AOSP_LEGACY"
            MaskStrategy.SOURCE_LAWNICONS -> "LAWNICONS"
            MaskStrategy.SOURCE_PERFECT_ICONS -> "PERFECT_ICONS"
            MaskStrategy.SOURCE_HYPER_OS -> "HYPER_OS"
            MaskStrategy.SOURCE_HYPER_OS_LEGACY -> "HYPER_OS_LEGACY"
            MaskStrategy.SOURCE_SEPARATED -> "SEPARATED"
            MaskStrategy.SOURCE_LUMINANCE -> "LUMA"
            else -> return null
        }
        val fp = computeFingerprint(bitmap)
        return "$themeId|$context|$identity|${w}x${h}@$fp|$src"
    }

    companion object {
        /** Generation and invalidation use the same process-local cache. */
        val shared: MonochromeCache by lazy { MonochromeCache() }
    }

    /**
     * Returns the cached monochrome mask [Bitmap] for [key], or `null`.
     */
    fun get(key: String): Bitmap? {
        val bmp = cache.get(key)
        if (bmp != null) {
            logd(TAG) { "Cache HIT: $key (size=${cache.size()}/${cache.maxSize()})" }
        } else {
            logd(TAG) { "Cache MISS: $key" }
        }
        return bmp
    }

    /** Stores [maskBitmap] under [key]. Replaces any existing entry. */
    fun put(key: String, maskBitmap: Bitmap) {
        // LruCache would evict the entire working set before evicting
        // this oversized item itself. The caller can still draw it at full size.
        if (maskBitmap.byteCount > maxBytes) return
        cache.put(key, maskBitmap)
        logd(TAG) { "Cache PUT: $key (size=${cache.size()}/${cache.maxSize()})" }
    }

    /** Removes all entries (e.g., on theme change). */
    fun clear() {
        cache.evictAll()
        logd(TAG, "Cache CLEARED")
    }

    /** Removes both bare package identities and component identities for the package. */
    fun removeByPrefix(prefix: String) {
        val packageName = prefix.removeSuffix("/")
        val stale = cache.snapshot().keys.filter { key ->
            // Namespaced masks are theme|context|identity|size@fingerprint|src.
            // Lawnicons' immutable asset entries have no package identity.
            val first = key.indexOf('|')
            val second = if (first >= 0) key.indexOf('|', first + 1) else -1
            val third = if (second >= 0) key.indexOf('|', second + 1) else -1
            val identity = if (third >= 0 && !key.startsWith("lawnicons|")) {
                key.substring(second + 1, third)
            } else {
                key.substringBefore('|')
            }
            identity == packageName || identity.startsWith(prefix)
        }
        stale.forEach { cache.remove(it) }
        if (stale.isNotEmpty()) {
            logd(TAG, "Cache removeByPrefix: $prefix removed=${stale.size}")
        }
    }

    /** Samples dimensions and pixels with 32-bit FNV-1a so equivalent bitmap instances share a key. */
    fun computeFingerprint(bitmap: Bitmap): String {
        var hash = 0x811c9dc5L

        // Include dimensions
        hash = ((hash xor bitmap.width.toLong()) * 0x01000193L) and 0xFFFFFFFFL
        hash = ((hash xor bitmap.height.toLong()) * 0x01000193L) and 0xFFFFFFFFL

        val w = bitmap.width
        val h = bitmap.height
        val step = maxOf(1, minOf(w, h) / 16)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                hash = ((hash xor bitmap.getPixel(x, y).toLong()) * 0x01000193L) and 0xFFFFFFFFL
                x += step
            }
            y += step
        }

        return hash.toString(16).padStart(8, '0')
    }
}
