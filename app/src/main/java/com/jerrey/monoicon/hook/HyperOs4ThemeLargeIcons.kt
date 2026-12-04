package com.jerrey.monoicon.hook

import android.content.Context
import com.jerrey.monoicon.theme.archive.LargeIconResources
import com.jerrey.monoicon.theme.archive.LargeIconPatch
import java.io.File
import java.io.IOException

internal object HyperOs4ThemeLargeIcons {
    fun renderPatch(context: Context, work: File, catalog: List<LargeIconResources.Asset>,
                    isCurrent: () -> Boolean): File? {
        val settings = lazy { HyperOs4RenderSettings.current(context) }
        val pm = context.packageManager
        val images = mutableMapOf<String, File>()
        for ((pkg, assets) in catalog.groupBy { it.pkg }) {
            if (!isCurrent()) return null
            val main = pm.getLaunchIntentForPackage(pkg)?.component?.className
            val activities = launcherActivities(pm, pkg).sortedByDescending { it.name == main }
            val app = activities.firstOrNull()?.applicationInfo ?: continue
            val size = assets.maxOf { minOf(it.width, it.height) }
            val drawable = try {
                HyperOs4ApkIcons(context, app, settings.value.configuration).use { resources ->
                    activities.firstNotNullOfOrNull { settings.value.drawable(resources, it, size) }
                }
            } catch (failure: Exception) {
                throw IOException("Could not load the large icon source for $pkg", failure)
            } ?: continue
            for ((sizePx, variants) in assets.groupBy { it.width to it.height }) {
                if (!isCurrent()) return null
                val (width, height) = sizePx
                val image = File(work, "$pkg-$width-$height.png")
                try {
                    drawable.forLargeIcon(width, height).writeHyperOsPng(image, width, height)
                } catch (failure: Exception) {
                    throw IOException("Could not write the ${width}×$height large icon for $pkg", failure)
                }
                variants.forEach { images[it.path] = image }
            }
        }
        if (!isCurrent()) return null
        val patch = File(work, "large-images.bin")
        LargeIconPatch.write(patch, catalog, images)
        return patch.takeIf { isCurrent() }
    }
}
