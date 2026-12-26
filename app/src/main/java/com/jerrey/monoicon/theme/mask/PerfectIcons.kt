package com.jerrey.monoicon.theme.mask

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.jerrey.monoicon.BuildConfig
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import java.io.IOException

/** One immutable APK bundle per process. No package request leaves the device. */
object PerfectIcons {
    const val UPSTREAM_COMMIT = "fdbfc004a6ec068641b5a0d83c32a63452d05e30"
    private const val TAG = "MonoIcon.Perfect"
    private const val MIB = 1024 * 1024
    private class Bundle(val assets: AssetManager, val entries: Map<String, PerfectIconEntry>)

    @Volatile private var loaded: Bundle? = null
    private val memory = object : LruCache<String, Foreground>(
        (Runtime.getRuntime().maxMemory() / 32).coerceIn(4L * MIB, 12L * MIB).toInt(),
    ) {
        override fun sizeOf(key: String, value: Foreground) = value.byteCount
    }

    private fun bundle(context: Context): Bundle = loaded ?: synchronized(this) {
        loaded ?: run {
            val module = if (context.packageName == BuildConfig.APPLICATION_ID) context
                else context.createPackageContext(BuildConfig.APPLICATION_ID, 0)
            val assets = module.assets
            val catalog = assets.open("perfect-icons/packages.tsv").bufferedReader(Charsets.US_ASCII).use {
                PerfectIconStore.readCatalog(it, UPSTREAM_COMMIT)
            }
            logd(TAG) { "Opened APK catalog revision=$UPSTREAM_COMMIT packages=${catalog.size}" }
            Bundle(assets, catalog).also { loaded = it }
        }
    }

    fun isSupported(context: Context, packageName: String): Boolean {
        if (!PerfectIconStore.validPackage(packageName)) return false
        return try {
            packageName in bundle(context).entries
        } catch (failure: Exception) {
            logw(TAG, "Could not read bundled catalog", failure)
            false
        }
    }

    internal fun clearDecoded() = memory.evictAll()

    internal fun mask(
        context: Context, packageName: String, size: Int, eligible: () -> Boolean = { true },
    ): Bitmap? {
        if (!PerfectIconStore.validPackage(packageName)) return null
        return try {
            val bundle = bundle(context)
            val entry = bundle.entries[packageName] ?: return null
            // Only query the package manager for packages present in the catalog.
            if (!eligible()) return null
            val cached = memory.get(entry.foreground)
            val artwork = cached ?: decodeForeground(PerfectIconStore.read(entry) { path ->
                bundle.assets.open(path, AssetManager.ACCESS_STREAMING)
            }).also { memory.put(entry.foreground, it) }
            artwork.clippedMask(size).also {
                logd(TAG) { "package=$packageName source=apk cached=${cached != null} size=$size usable=${it != null}" }
            }
        } catch (failure: Exception) {
            logw(TAG, "Bundled artwork unavailable for $packageName, trying next source", failure)
            null
        }
    }

    internal class Foreground(private val mask: Bitmap?) {
        // Keep empty artwork cached, allowing the next source to supply the glyph.
        val byteCount get() = mask?.byteCount ?: 1

        // 1.png already includes adaptive overscan. Apply the same viewport as other AOSP masks.
        fun clippedMask(size: Int): Bitmap? = mask?.let { AospMonochromeFactory.rasterizeClipped(it, size) }
    }

    /** Only foreground artwork supplies a glyph. MonoIcon draws the plate. */
    internal fun decodeForeground(layers: PerfectIconStore.Layers): Foreground {
        val bytes = layers.foreground
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Unreadable Perfect Icons foreground")
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > 512) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IOException("Unreadable Perfect Icons foreground")
        val mask = try {
            LabMonochromeExtractor.extractFromBitmap(bitmap, luminanceDelta = null)
        } finally {
            bitmap.recycle()
        }
        // Clipping an opaque single-color placeholder creates transparent corners that could
        // otherwise be mistaken for a glyph. Inspect coverage and detail before that crop.
        val tonal = mask?.config == Bitmap.Config.ARGB_8888
        if (mask != null && !AospMonochromeMaskStrategy.hasUsableGlyph(mask, tonal)) {
            mask.recycle()
            return Foreground(null)
        }
        return Foreground(mask)
    }
}
