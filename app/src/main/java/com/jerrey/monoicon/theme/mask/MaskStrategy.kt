package com.jerrey.monoicon.theme.mask

import android.graphics.drawable.Drawable
import com.jerrey.monoicon.cache.MonochromeCache
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.mask.GenerateResult

/** Resolves a drawable to a mask and reports its source and cache status. */
interface MaskStrategy {

    /**
     * Generates (or retrieves from cache) the monochrome mask for [d].
     *
     * @param d        The source drawable.
     * @param identity Resolved "pkg/cls" identity; null → generate without cache.
     * @return A [GenerateResult] with the mask, or null on failure.
     */
    fun generate(d: Drawable, identity: String?): GenerateResult?

    /** Scope [MonochromeCache] keys to the theme and icon context. */
    fun configureCache(themeId: String, context: String)

    companion object {
        const val SOURCE_NATIVE = 1
        const val SOURCE_FOREGROUND = 2
        const val SOURCE_LUMINANCE = 3
        const val SOURCE_AOSP_ADAPTIVE = 4
        const val SOURCE_AOSP_LEGACY = 5
        const val SOURCE_AOSP_ADAPTIVE_SILHOUETTE = 6
        const val SOURCE_LAWNICONS = 7
        const val SOURCE_PERFECT_ICONS = 8
        const val SOURCE_HYPER_OS = 9
        const val SOURCE_SEPARATED = 10
        const val SOURCE_HYPER_OS_LEGACY = 11

        /** New or missing source tags must not inherit generated-only effects. */
        fun iconSource(maskSource: Int?): IconSource? = when (maskSource) {
            SOURCE_HYPER_OS, SOURCE_HYPER_OS_LEGACY -> IconSource.HYPER_OS
            SOURCE_NATIVE -> IconSource.NATIVE
            SOURCE_LAWNICONS -> IconSource.LAWNICONS
            SOURCE_PERFECT_ICONS -> IconSource.PERFECT_ICONS
            SOURCE_SEPARATED, SOURCE_FOREGROUND, SOURCE_LUMINANCE, SOURCE_AOSP_ADAPTIVE,
            SOURCE_AOSP_ADAPTIVE_SILHOUETTE, SOURCE_AOSP_LEGACY -> IconSource.GENERATED
            else -> null
        }
    }
}
