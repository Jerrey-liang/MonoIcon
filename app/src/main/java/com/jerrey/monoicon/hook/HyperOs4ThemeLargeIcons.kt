package com.jerrey.monoicon.hook

import android.content.Context
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.theme.archive.LargeIconResources
import com.jerrey.monoicon.theme.archive.LargeIconPatch
import java.io.File
import java.io.IOException

internal object HyperOs4ThemeLargeIcons {
    private const val TAG = "MonoIcon.LargeIcons"

    fun renderPatch(context: Context, work: File, catalog: List<LargeIconResources.Asset>,
                    isCurrent: () -> Boolean): File? = ThemePngWriter().use { writer ->
        val settings = lazy { HyperOs4RenderSettings.current(context) }
        val pm = context.packageManager
        val images = mutableMapOf<String, File>()
        for ((pkg, assets) in catalog.groupBy { it.pkg }) {
            if (!isCurrent()) return null
            val activities = launcherActivities(pm, pkg)
            val activity = if (activities.size <= 1) activities.firstOrNull() else {
                val main = pm.getLaunchIntentForPackage(pkg)?.component?.className
                activities.firstOrNull { it.name == main } ?: activities.first()
            }
            if (activity == null) {
                logd(TAG) { "package=$pkg skipped, no visible launcher activity" }
                continue
            }
            val size = assets.maxOf { minOf(it.width, it.height) }
            val drawable = try {
                HyperOs4ApkIcons(context, activity.applicationInfo, settings.value.configuration).use { resources ->
                    settings.value.drawable(context, resources, activity, size)
                }
            } catch (failure: Exception) {
                throw IOException("Could not load the large icon source for $pkg", failure)
            }
            if (drawable == null) {
                logd(TAG) { "package=$pkg activity=${activity.name} skipped, no themed drawable" }
                continue
            }
            for ((sizePx, variants) in assets.groupBy { it.width to it.height }) {
                if (!isCurrent()) return null
                val (width, height) = sizePx
                val image = File(work, "$pkg-$width-$height.png")
                try {
                    writer.write(drawable.forLargeIcon(width, height), image, width, height)
                } catch (failure: Exception) {
                    throw IOException("Could not write the ${width}×$height large icon for $pkg", failure)
                }
                variants.forEach { images[it.path] = image }
                logd(TAG) { "package=$pkg size=${width}x$height variants=${variants.size} bytes=${image.length()}" }
            }
        }
        if (!isCurrent()) return null
        val patch = File(work, "large-images.bin")
        LargeIconPatch.write(patch, catalog, images)
        logd(TAG) { "Large patch assets=${catalog.size} rendered=${images.size} bytes=${patch.length()}" }
        patch.takeIf { isCurrent() }
    }
}
