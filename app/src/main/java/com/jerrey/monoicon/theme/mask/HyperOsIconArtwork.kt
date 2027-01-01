package com.jerrey.monoicon.theme.mask

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import com.jerrey.monoicon.cache.BoundedSingleFlightCache
import com.jerrey.monoicon.theme.archive.ThemeIconZip
import java.io.File

/** Stock HyperOS artwork. The active theme can already contain our own rendered icons. */
internal object HyperOsIconArtwork {
    private val roots = listOf(
        File("/system/media/theme/miui_mod_icons"),
        File("/product/media/theme/miui_mod_icons"),
    )
    // A directory may allow lookup of known names without allowing enumeration.
    private val fileNames by lazy {
        roots.associateWith { root ->
            try {
                root.list()?.toHashSet()
            } catch (_: SecurityException) {
                null
            }
        }
    }
    private val activityName = Regex("""\.?[\p{L}_$][\p{L}\p{N}_$]*(?:\.[\p{L}_$][\p{L}\p{N}_$]*)*""")

    // Both partitions are read-only. Cache misses too, and share package artwork across aliases.
    private class Entry(val bitmap: Bitmap?)
    private val cache = BoundedSingleFlightCache<File, Entry>(
        maxEntries = 256, maxWeight = 4L * 1024 * 1024,
        weigher = { it.bitmap?.allocationByteCount?.toLong() ?: 0L },
    )

    /** Shared immutable software bitmap. Callers must not recycle it. */
    fun load(identity: String): Bitmap? = candidates(identity).firstNotNullOfOrNull { file ->
        if (fileNames[requireNotNull(file.parentFile)]?.contains(file.name) == false) return@firstNotNullOfOrNull null
        cache.getOrCreate(file) { Entry(decode(file)) }?.bitmap
    }

    internal fun candidates(identity: String): List<File> {
        if (identity.length > 512) return emptyList()
        val pkg = identity.substringBefore('/')
        if (pkg == "unknown" || !ThemeIconZip.validPackage(pkg) || pkg.length > 251) return emptyList()
        val packageFiles = roots.map { File(it, "$pkg.png") }
        if ('/' !in identity) return packageFiles
        val activity = identity.substringAfter('/')
        if (!activityName.matches(activity)) return emptyList()
        val name = ThemeIconZip.activityIconFileName(pkg, activity)
        if (name.toByteArray().size > 255) return packageFiles
        return roots.map { File(it, name) } + packageFiles
    }

    private fun decode(file: File): Bitmap? = try {
        // /system/media/theme can itself be a symlink to the product partition.
        if (!ThemeIconZip.isRenderedPng(file)) null
        else ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            require(!info.isAnimated && info.mimeType == "image/png")
            require(info.size.width in 1..1024 && info.size.height in 1..1024)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (_: Exception) {
        null
    }
}
