package com.jerrey.monoicon.theme.render

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.theme.IconContext
import com.jerrey.monoicon.theme.ThemeManager
import com.jerrey.monoicon.theme.mask.MaskBitmapIO

/**
 * The single place where a themed icon drawable is produced (Phase 10).
 *
 * Desktop icons (Hook 5) and HyperOS recents task icons (Hook 11) both call
 * [build], so both surfaces share the mask/colour caches and render
 * identically — including the shared corner-radius and whole-icon size controls.
 *
 * Generation is split in two so callers that see the same component
 * repeatedly (the launcher rebinds every icon on each drawer scroll) can cache
 * [Recipe] — the expensive, identity-stable part — while still handing each
 * bind its own [ColoredMonochromeDrawable]. Drawables carry mutable bounds,
 * callback and alpha, so they are never shared between views.
 */
object ThemedIconBuilder {

    internal fun generatedFootprint(source: Int?, mask: Bitmap): Lazy<GeneratedIconBorder?>? =
        if (source != null && adjustsGeneratedBorder(source)) lazy(LazyThreadSafetyMode.PUBLICATION) {
            GeneratedIconBorder.fromAlpha(MaskBitmapIO.read(mask), mask.width, mask.height)
        } else null

    /** A generated icon: the drawable handed to the launcher plus its mask. */
    class Result(
        val drawable: ColoredMonochromeDrawable,
        val mask: Bitmap,
        /** Mask source tier (`MaskStrategy.SOURCE_*`), including border eligibility. */
        val source: Int,
        val tonal: Boolean = false,
    )

    /**
     * The reusable half of a generated icon: the mask bitmap and the colour
     * pair it is tinted with.
     *
     * [mask] is already the private copy described in [recipe], so it is
     * safe to draw from more than one [ColoredMonochromeDrawable].
     * The Phase 9 shape is deliberately *not* baked in — [drawable] reads it
     * fresh, so changing the shape setting does not require invalidation.
     */
    class Recipe(
        val mask: Bitmap,
        val color: Int,
        val plate: Int,
        /** Mask source tier (`MaskStrategy.SOURCE_*`), including border eligibility. */
        val source: Int,
        val tonal: Boolean = false,
        val identity: String? = null,
    ) {
        // The same mask can be rebound many times while scrolling the launcher.
        // Share only geometry, never drawable state or the temporary alpha plane.
        internal val footprint = generatedFootprint(source, mask)
        internal val perfectIcon = PerfectIconStyle.fromMask(source, mask)
    }

    /**
     * Generates the themed drawable for [source] ([identity] is the
     * `"pkg/cls"` cache/lookup key; null is allowed for unknown icons).
     *
     * Equivalent to `recipe(source, identity)?.let(::drawable)`.
     *
     * @return the themed icon, or null when no mask could be generated — the
     *  caller must then keep the original drawable (fail-open).
     */
    fun build(source: Drawable, identity: String?): Result? =
        recipe(source, identity)?.let(::drawable)

    /**
     * Runs the mask + colour pipeline for [source].
     *
     * @return the reusable recipe, or null when no mask could be generated.
     */
    fun recipe(source: Drawable, identity: String?): Recipe? =
        recipe(ThemeManager.currentTheme.generateIcon(source, identity, IconContext.DESKTOP), identity)

    internal fun recipe(iconResult: IconRenderResult, identity: String?): Recipe? {
        val mask = iconResult.mask ?: return null
        // Phase 3.18-D: hand the launcher a private copy (cache bitmap never shared)
        // High-resolution Lawnicons masks only contain alpha. Keep their one
        // byte/pixel storage in the per-bind recipe instead of quadrupling the
        // cache cost; the renderer supplies the glyph colour in either format.
        val copyConfig = if (mask.config == Bitmap.Config.ALPHA_8) Bitmap.Config.ALPHA_8 else Bitmap.Config.ARGB_8888
        val safeMask = mask.copy(copyConfig, false) ?: mask
        return Recipe(safeMask, iconResult.color, iconResult.plate, iconResult.source, iconResult.tonal, identity)
    }

    /**
     * Wraps [recipe] in a fresh drawable for one bind.
     *
     * Appearance is read here rather than cached in the recipe; the resulting
     * drawable also follows geometry changes at draw time.
     */
    fun drawable(recipe: Recipe): Result =
        drawable(recipe, ConfigManager.getEffectiveIconStyle(recipe.identity), dynamicColors = true)

    internal fun drawable(recipe: Recipe, preferences: EffectiveIconStyle, dynamicColors: Boolean): Result {
        return Result(
            drawable = ColoredMonochromeDrawable(
                recipe.mask,
                recipe.color,
                recipe.plate,
                roundnessPercent = preferences.roundnessPercent,
                sizePercent = preferences.sizePercent,
                dynamicColors = dynamicColors,
                generatedBorderRatio = preferences.generatedBorderRatio,
                generatedArtworkRadiusFraction = preferences.generatedArtworkRadiusFraction,
                adjustGeneratedBorder = adjustsGeneratedBorder(recipe.source),
                perfectIcon = recipe.perfectIcon,
                sharedFootprint = recipe.footprint,
                tonal = recipe.tonal,
                identity = recipe.identity,
            ),
            mask = recipe.mask,
            source = recipe.source,
            tonal = recipe.tonal,
        )
    }
}
