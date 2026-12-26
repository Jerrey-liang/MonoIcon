package com.jerrey.monoicon.cache

import android.graphics.Bitmap
import android.util.LruCache
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.theme.mask.MaskStrategy

private const val TAG = "MonoIcon.MonoCache"

/**
 * In-memory LRU cache for generated monochrome mask [Bitmap]s.
 *
 * Key format (Phase 2.9):
 * `identity + "|" + width + "x" + height + "@" + fingerprint`
 * Example: `com.pkg/.MainActivity|108x108@A3F29E4D`
 *
 * **Stores raw [Bitmap] masks**, not [android.graphics.drawable.Drawable]
 * instances. Drawable objects may carry state and should not be blindly
 * shared; the caller wraps the cached bitmap each time.
 *
 * Identity resolution (package/component name) is done in the identity
 * layer ([com.jerrey.monoicon.identity.IdentityResolver]) and passed in
 * as [identity].
 *
 * Fingerprint is computed from the **key bitmap** via **FNV-1a 32-bit** —
 * the source render (or the generated mask itself) that drives generation.
 * This distinguishes different visuals from the same component and makes
 * the cache lookup meaningful before re-running the mask pipeline.
 *
 * Phase 3.18-D: byte-based budgeting — [LruCache.sizeOf] returns
 * [Bitmap.byteCount], so [maxBytes] bounds total bitmap memory instead of
 * entry count (a 284x284 folder mask is ~323 KB vs ~47 KB desktop mask).
 *
 * @param maxBytes Maximum total bitmap bytes to retain (default: maxMemory/16).
 */
class MonochromeCache(
    private val maxBytes: Int = (Runtime.getRuntime().maxMemory() / 16).toInt()
) {

    /** Stores [Bitmap] masks, keyed by identity + size + fingerprint. */
    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** Current total bytes retained (LruCache byte budget). */
    val size: Int get() = cache.size()

    // ── Key construction ──────────────────────────────────────────────

    /**
     * Builds a stable cache key from component identity and bitmap content.
     *
     * Format: `"$identity|${width}x${height}@$fingerprint"`
     *
     * @param identity Resolved component identity (e.g. "com.pkg/.MainActivity"
     *                 or a fallback such as "com.pkg").
     * @param bitmap The monochrome mask bitmap whose content fingerprint
     *               is used to distinguish different visual states of the
     *               same component.
     * @return Cache key, or `null` if [identity] is blank or [bitmap] is recycled.
     */
    /**
     * Builds a stable cache key from theme ID, context, component identity,
     * bitmap content, and icon source type (Phase 5).
     *
     * Format: `"$themeId|$context|$identity|${w}x${h}@$fp|$src"`
     *
     * Theme ID and context prefix prevent cache collisions between different
     * themes applied to the same component (e.g. Pixel Default vs Pure Mono
     * produce different masks for the same icon).
     *
     * @param themeId  Theme identifier (e.g. "pixel_default").
     * @param context  Rendering context ("desktop" / "folder").
     * @param identity Resolved component identity.
     * @param bitmap   The key bitmap for the fingerprint — the source render
     *                 for NATIVE/RAW paths, the generated mask for FG/LUMA paths.
     * @param source   Source type: SOURCE_NATIVE, SOURCE_FOREGROUND or SOURCE_LUMINANCE.
     * @return Cache key, or `null` if identity/bitmap invalid.
     */
    fun buildKey(themeId: String, context: String,
                 identity: String?, bitmap: Bitmap?, source: Int): String? {
        if (identity.isNullOrBlank()) return null
        if (bitmap == null || bitmap.isRecycled) return null
        val w = bitmap.width
        val h = bitmap.height
        val fp = computeFingerprint(bitmap)
        val src = when (source) {
            SOURCE_NATIVE -> "NATIVE"
            SOURCE_FOREGROUND -> "FG"
            SOURCE_AOSP_ADAPTIVE -> "AOSP_ADAPTIVE"
            SOURCE_AOSP_ADAPTIVE_SILHOUETTE -> "AOSP_ADAPTIVE_SILHOUETTE"
            SOURCE_AOSP_LEGACY -> "AOSP_LEGACY"
            SOURCE_LAWNICONS -> "LAWNICONS"
            MaskStrategy.SOURCE_PERFECT_ICONS -> "PERFECT_ICONS"
            else -> "LUMA"
        }
        return "$themeId|$context|$identity|${w}x${h}@$fp|$src"
    }

    // ── Source constants (synced with IconThemeHook / MaskStrategy) ────
    companion object {
        const val SOURCE_NATIVE = 1
        const val SOURCE_FOREGROUND = 2
        const val SOURCE_LUMINANCE = 3
        const val SOURCE_AOSP_ADAPTIVE = 4
        const val SOURCE_AOSP_LEGACY = 5
        const val SOURCE_AOSP_ADAPTIVE_SILHOUETTE = 6

        /** Lawnicons 内置 bundle（与 MaskStrategy.SOURCE_LAWNICONS 同步）。 */
        const val SOURCE_LAWNICONS = 7

        /**
         * Process-wide shared instance (Phase 4.0-A).
         * Both the mask pipeline (AospMonochromeMaskStrategy) and lifecycle
         * management (CacheManager) operate on this single instance so
         * invalidation and statistics see the same data.
         */
        val shared: MonochromeCache by lazy { MonochromeCache() }
    }

    // ── Cache operations ──────────────────────────────────────────────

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

    /**
     * Phase 4.0-A: removes every entry whose key starts with [prefix].
     * Mask keys are `"identity|WxH@fp|src"` — prefix `"com.pkg/"` matches
     * all `com.pkg/`-prefixed identities (also removes bare-`pkg` keys).
     */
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

    // ── Fingerprint ───────────────────────────────────────────────────

    /**
     * Computes a deterministic 32-bit content fingerprint of [bitmap]
     * using the **FNV-1a** hash algorithm.
     *
     * ## Inclusion
     * - Bitmap width and height
     * - Sampled ARGB pixel values (step = max(1, min(w,h) / 16))
     *
     * ## Not included
     * - [Bitmap.hashCode()] — object identity, not content
     * - [android.graphics.drawable.Drawable.hashCode()] — same reason
     *
     * ## Collision resistance
     * 32-bit space is sufficient for icon-scale datasets (hundreds of
     * entries per process). The same visual input always produces the
     * same hash; different inputs are very likely to produce different
     * hashes.
     *
     * Internal operations use [Long] and an explicit 32-bit mask
     * (`and 0xFFFFFFFFL`) to avoid Kotlin UInt dependency.
     */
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
