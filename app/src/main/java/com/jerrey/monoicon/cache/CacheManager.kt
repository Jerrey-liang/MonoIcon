package com.jerrey.monoicon.cache

import com.jerrey.monoicon.color.IconColorCache
import com.jerrey.monoicon.color.IconDrawableCache
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.identity.IdentityResolver
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine
import com.jerrey.monoicon.theme.mask.PackageIconEligibility
import com.jerrey.monoicon.theme.render.LauncherIconRenderer
import com.jerrey.monoicon.theme.render.LauncherPaletteSnapshot

/** Invalidates cached icons and colors when packages or display settings change. */
object CacheManager {

    /**
     * Invalidates every cache entry belonging to [packageName].
     *
     * Prefix `"$packageName/"` matches `pkg/cls` identity keys; the
     * bare-`pkg` fallback identity is also matched because mask keys are
     * `"identity|..."` and a package-prefix entry covers both forms.
     */
    fun invalidatePackage(packageName: String) {
        if (packageName.isBlank()) return
        IconSourceGroups.invalidate(packageName)
        LauncherIconRenderer.invalidatePackage(packageName)
        PackageIconEligibility.invalidatePackage(packageName)
        val prefix = packageName + "/"
        IconDrawableCache.removeByPrefix(prefix)
        IconColorCache.removeByPrefix(prefix)
        MonochromeCache.shared.removeByPrefix(prefix)
    }

    /** Drops all cached content across every cache. */
    fun clearAll() {
        LauncherIconRenderer.clear()
        IconDrawableCache.clear()
        IconColorCache.clear()
        MonochromeCache.shared.clear()
        IdentityResolver.clearViews()
        invalidateDynamicColor()
    }

    /**
     * Forces the dynamic color provider to re-read the system
     * palette on the next call. Called on theme switch or configuration
     * change (light/dark toggle) so the icon color updates immediately
     * without waiting for the internal 60s TTL.
     */
    fun invalidateDynamicColor() {
        PixelMonetColorEngine.invalidate()
        LauncherPaletteSnapshot.refresh()
    }
}
