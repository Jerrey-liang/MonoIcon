package com.jerrey.monoicon.theme.render

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BlendModeColorFilter
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrixColorFilter
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.content.res.ColorStateList
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine

/** Draws a plate and tinted mask. Folder previews clone the drawable through [getConstantState]. */
class ColoredMonochromeDrawable private constructor(
    mask: Bitmap,
    color: Int,
    plateColor: Int,
    shape: IconShape,
    private val largeIconWidth: Int,
    private val largeIconHeight: Int,
    private var appearance: IconAppearance?,
    private val dynamicColors: Boolean,
    generatedBorderRatio: Float,
    private val adjustGeneratedBorder: Boolean,
    private val tonal: Boolean,
    private val identity: String?,
    generatedArtworkRadiusFraction: Float,
    private val perfectIcon: PerfectIconStyle?,
    sharedArtwork: GeneratedArtworkCache?,
    cutoutTarget: ArtworkCutoutTarget?,
    cutoutTransparency: Int,
    private val masks: ArtworkMasks,
) : Drawable() {

    constructor(
        mask: Bitmap,
        color: Int,
        plateColor: Int = 0,
        shape: IconShape = IconShape.SQUIRCLE,
    ) : this(mask, color, plateColor, shape, 0, 0, null, true, 1f, false, false, null, 0f, null, null, null,
        DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY, ArtworkMasks())

    internal constructor(
        mask: Bitmap,
        color: Int,
        plateColor: Int = 0,
        roundnessPercent: Int,
        sizePercent: Int,
        dynamicColors: Boolean = true,
        generatedBorderRatio: Float = 1f,
        adjustGeneratedBorder: Boolean = false,
        tonal: Boolean = false,
        identity: String? = null,
        generatedArtworkRadiusFraction: Float = 0f,
        perfectIcon: PerfectIconStyle? = null,
        sharedArtwork: GeneratedArtworkCache? = null,
        cutoutTarget: ArtworkCutoutTarget? = null,
        cutoutTransparency: Int = DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY,
        masks: ArtworkMasks = ArtworkMasks(tonal = tonal),
    ) : this(mask, color, plateColor,
        if (roundnessPercent >= 100) IconShape.CIRCLE else IconShape.SQUIRCLE,
        0, 0, IconAppearance(roundnessPercent, sizePercent), dynamicColors,
        generatedBorderRatio, adjustGeneratedBorder, tonal, identity, generatedArtworkRadiusFraction, perfectIcon,
        sharedArtwork, cutoutTarget, cutoutTransparency, masks)

    /** The source mask (retained for ConstantState copy). */
    private val sourceMask: Bitmap = mask
    // Resolve package-only preferences without slicing a component on every frame.
    private val preferencePackage = identity?.substringBefore('/')
    private val sourceColor: Int = color
    private val sourcePlateColor: Int = plateColor
    private val sourceShape: IconShape = shape

    @Volatile private var palette = ArtworkPalette(color, plateColor, cutoutTarget, cutoutTransparency, masks)
    @Volatile private var paletteObserved = false
    private var alphaValue: Int = 255
    private var composite: AdaptiveIconDrawable? = null
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val plateRect = RectF()
    private val glyphRect = RectF()
    private val adjustedGlyphRect = RectF()
    private var generatedGlyphScale = 1f
    private val shadowRect = RectF()
    private var shadow: GeneratedArtworkCache.Shadow? = null
    private val largeClip = Path()
    private var largeGeometryBounds: Rect? = null
    private var largeRadius = 0f
    private var glyphPalette: ArtworkPalette? = null
    private var borderRatio = GeneratedIconBorder.normalizeRatio(generatedBorderRatio)
    private var artworkRadiusFraction = GeneratedArtworkShape.normalizeRadiusFraction(generatedArtworkRadiusFraction)
    private val artwork = sharedArtwork ?: if (adjustGeneratedBorder) GeneratedArtworkCache(mask) else null
    internal val liveArtwork = artwork?.live?.takeIf { largeIconWidth == 0 }
    internal val livePalette: ArtworkPalette? get() = if (liveArtwork != null) palette else null
    private var roundedArtwork: GeneratedArtworkCache.Rounded? = null
    private var appliedArtworkRadiusFraction = 0f

    /** Cached circle clip for the current bounds (null = no clipping). */
    @Volatile private var clipPath: Path? = null
    @Volatile private var clipBounds: Rect? = null
    @Volatile private var contentBounds: Rect? = null

    override fun draw(canvas: Canvas) {
        if (sourceMask.isRecycled) return
        refreshAppearance()
        refreshArtworkShape()
        refreshDynamicColors()
        val target = bounds
        if (target.width() <= 0 || target.height() <= 0) return
        if (appearance != null || largeIconWidth > 0 || target.width() != target.height()) {
            drawPlateAndGlyph(canvas, target)
            return
        }
        val content = contentBoundsFor(target)
        // The direct plate path above never needs a framework adaptive icon.
        val composite = composite ?: buildComposite(palette.ink, palette.plate).also {
            it.alpha = alphaValue
            composite = it
        }
        composite.bounds = content
        val clip = clipPathFor(target, content)
        if (clip == null) {
            composite.draw(canvas)
        } else {
            val save = canvas.save()
            try {
                canvas.clipPath(clip)
                composite.draw(canvas)
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }

    /**
     * Draw a centered, uniformly scaled glyph into the requested silhouette.
     * The adaptive composite's foreground expansion and reciprocal compensation
     * cancel to this same glyph size. Rendering directly also avoids imposing
     * the framework mask when a preview asks for a different corner radius.
     */
    private fun drawPlateAndGlyph(canvas: Canvas, target: Rect) {
        val changedBounds = largeGeometryBounds != target
        if (changedBounds) {
            val content = appearance?.contentBounds(target)
                ?: if (sourceShape == IconShape.CIRCLE) CircleIconShape.insetBounds(target) else target
            if (content.isEmpty) return
            plateRect.set(content)
            val shortSide = minOf(plateRect.width(), plateRect.height())
            largeRadius = appearance?.cornerRadius(plateRect.width(), plateRect.height())
                ?: shortSide * if (sourceShape == IconShape.CIRCLE) 0.5f else 0.25f
            val scale = minOf(plateRect.width() / sourceMask.width, plateRect.height() / sourceMask.height)
            val halfWidth = sourceMask.width * scale / 2f
            val halfHeight = sourceMask.height * scale / 2f
            glyphRect.set(
                plateRect.centerX() - halfWidth, plateRect.centerY() - halfHeight,
                plateRect.centerX() + halfWidth, plateRect.centerY() + halfHeight,
            )
            largeClip.rewind()
            largeClip.addRoundRect(plateRect, largeRadius, largeRadius, Path.Direction.CW)
            val footprint = if (adjustGeneratedBorder && liveArtwork == null) {
                roundedArtwork?.footprint ?: artwork?.footprint
            } else null
            generatedGlyphScale = liveArtwork?.fraction(borderRatio)
                ?: footprint?.glyphScale(plateRect.width(), plateRect.height(), largeRadius, borderRatio)
                ?: perfectIcon?.scale ?: 1f
            adjustedGlyphRect.set(
                plateRect.centerX() - halfWidth * generatedGlyphScale,
                plateRect.centerY() - halfHeight * generatedGlyphScale,
                plateRect.centerX() + halfWidth * generatedGlyphScale,
                plateRect.centerY() + halfHeight * generatedGlyphScale,
            )
            if (footprint != null) {
                val factor = scale * generatedGlyphScale
                adjustedGlyphRect.offset(footprint.offsetX * factor, footprint.offsetY * factor)
            }
            largeGeometryBounds = Rect(target)
        }
        val colors = palette
        platePaint.color = colors.plate
        val punched = if ((colors.throughToWallpaper || colors.outline) && tonal && liveArtwork == null) {
            perfectIcon?.cutout ?: roundedArtwork?.cutout ?: artwork?.cutout
        } else null
        val changedColors = glyphPalette !== colors
        if (changedColors) {
            glyphPaint.colorFilter = when {
                liveArtwork != null -> null
                colors.throughToWallpaper && tonal && punched == null ->
                    ColorMatrixColorFilter(GeneratedTonePalette.cutoutMatrix(colors.ink))
                colors.throughToWallpaper -> null
                colors.outline || colors.solid -> BlendModeColorFilter(colors.ink, BlendMode.SRC_IN)
                else -> artworkFilter(colors.foreground, colors.plate)
            }
            glyphPalette = colors
        }
        if ((changedColors || changedBounds) && artwork?.separated == true && liveArtwork == null) {
            // Keep the cast shadow out of the measured mask and out of punched holes.
            shadow = if (!colors.cutout && Color.alpha(colors.plate) == 255 && Color.luminance(colors.plate) > 0.5f) {
                roundedArtwork?.shadow ?: artwork.shadow
            } else null
            shadow?.position(adjustedGlyphRect, minOf(plateRect.width(), plateRect.height()), shadowRect)
        }
        glyphPaint.alpha = colors.glyphAlpha
        val adjustGlyph = adjustedGlyphRect != glyphRect && Color.alpha(colors.plate) > 0
        val opaquePlate = Color.alpha(colors.plate) == 255
        // SRC_ATOP confines scaled artwork to the plate's existing alpha,
        // including its antialiased edge. No extra edge pixels can enlarge the
        // icon. The layer isolates this operation from the wallpaper underneath.
        // Drawable alpha fades the completed icon once. Applying it to both
        // source layers changes their overlap and makes border zoom affect
        // opacity during launcher/folder animations.
        val layer = when {
            alphaValue < 255 -> canvas.saveLayerAlpha(plateRect, alphaValue)
            opaquePlate || adjustGlyph || colors.cutout -> canvas.saveLayer(plateRect, null)
            else -> -1
        }
        canvas.drawRoundRect(plateRect, largeRadius, largeRadius, platePaint)
        // At full transparency even a gradient in the plate color can leave
        // rounding artifacts. Skip the glyph and any live update scheduling.
        if (colors.glyphAlpha == 0) {
            if (layer >= 0) canvas.restoreToCount(layer)
            return
        }
        shadow?.let {
            platePaint.color = (colors.ink and 0xffffff) or (44 shl 24)
            platePaint.blendMode = BlendMode.SRC_ATOP
            platePaint.isFilterBitmap = true
            canvas.drawBitmap(it.bitmap, null, shadowRect, platePaint)
            platePaint.blendMode = BlendMode.SRC_OVER
        }
        // Use the same layer and plate alpha at every border setting. Drawing
        // 100% with SRC_OVER could add glyph coverage to the antialiased edge,
        // while scaled artwork retained only the plate's coverage.
        glyphPaint.blendMode = when {
            colors.throughToWallpaper -> BlendMode.DST_OUT
            opaquePlate || adjustGlyph || colors.cutout -> BlendMode.SRC_ATOP
            else -> BlendMode.SRC_OVER
        }
        val save = canvas.save()
        try {
            if (liveArtwork != null) {
                canvas.clipPath(largeClip)
                liveArtwork.draw(canvas, adjustedGlyphRect, colors.ink, colors.throughToWallpaper,
                    host = if (dynamicColors) this else null, plate = colors.plate, outline = colors.outline)
            } else {
                if (!adjustGlyph && !opaquePlate) canvas.clipPath(largeClip)
                val coverage = punched ?: roundedArtwork?.mask ?: sourceMask
                val glyph = when {
                    colors.solid -> masks.solid(coverage)
                    colors.outline -> masks.outline(coverage)
                    else -> coverage
                }
                canvas.drawBitmap(glyph, null,
                    if (adjustGlyph) adjustedGlyphRect else glyphRect, glyphPaint)
            }
        } finally {
            canvas.restoreToCount(save)
            glyphPaint.blendMode = BlendMode.SRC_OVER
            if (layer >= 0) canvas.restoreToCount(layer)
        }
    }

    /** Preserve the tile's aspect ratio through launcher bitmap conversion and clones. */
    fun forLargeIcon(width: Int, height: Int): ColoredMonochromeDrawable {
        require(width > 0 && height > 0)
        return ColoredMonochromeDrawable(
            sourceMask, sourceColor, sourcePlateColor, sourceShape, width, height, appearance, dynamicColors,
            borderRatio, adjustGeneratedBorder, tonal, identity, artworkRadiusFraction, perfectIcon, artwork, palette.target,
            palette.transparency, masks,
        ).also {
            it.setBounds(0, 0, width, height)
            it.alpha = alphaValue
        }
    }

    /**
     * Bounds the composite is drawn into.
     *
     * With [IconShape.CIRCLE] this is the AOSP-normalized inset rect
     * (`BaseIconFactory.drawIconBitmap()`): the whole icon — plate included —
     * is scaled to `sqrt(375/576 / maskArea)` ≈ 0.913 and centred, so the ring
     * around it stays **transparent** (wallpaper shows through) exactly like a
     * Pixel icon. [IconShape.SQUIRCLE] keeps the previous full-bleed behavior.
     */
    private fun contentBoundsFor(target: Rect): Rect {
        if (appearance == null && sourceShape != IconShape.CIRCLE) return target
        if (clipBounds == target) contentBounds?.let { return it }
        return (appearance?.contentBounds(target) ?: CircleIconShape.insetBounds(target))
            .also { contentBounds = it }
    }

    /**
     * Circle clip for the circle shape (applied to the already inset
     * [content] rect, so the visible circle matches the AOSP diameter) or null
     * for [IconShape.SQUIRCLE]. Recomputed only when the bounds change.
     */
    private fun clipPathFor(target: Rect, content: Rect): Path? {
        val cachedBounds = clipBounds
        if (cachedBounds != null && cachedBounds == target) return clipPath
        val computed = appearance?.clipPath(content) ?: CircleIconShape.clipPath(sourceShape, content)
        clipPath = computed
        clipBounds = Rect(target)
        return computed
    }

    private fun refreshDynamicColors() {
        if (!dynamicColors) return
        if (sourceColor == 0 || sourcePlateColor == 0) return
        if (!paletteObserved) paletteObserved = LauncherPaletteSnapshot.observe(this)
        val colors = try {
            LauncherPaletteSnapshot.currentOrNull() ?: PixelMonetColorEngine.getIconColors()
        } catch (_: Throwable) { return }
        if (colors.foreground == palette.foreground && colors.background == palette.background) return
        synchronized(this) {
            if (colors.foreground == palette.foreground && colors.background == palette.background) return
            palette = palette.copy(foreground = colors.foreground, background = colors.background)
            composite = null
        }
    }

    /** Production icons follow remote preferences; fixed previews keep their supplied values. */
    private fun refreshAppearance() {
        if (appearance == null || !dynamicColors) return
        val preferences = com.jerrey.monoicon.config.ConfigManager.getEffectiveIconStyle(
            preferencePackage, allowPackageLookup = false,
        )
        val current = appearance ?: return
        val colors = palette
        // A view can outlive package invalidation. Never query PackageManager on the draw thread.
        val target = preferences.activeCutout.takeUnless {
            it == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID && masks.supportsSolidFill &&
                !IconSourceGroups.isNonSystemApp(preferencePackage, allowLookup = false)
        }
        val updated = colors.withCutout(target, preferences.artworkCutoutTransparency)
        if (updated !== colors) palette = updated
        val updatedBorder = if (adjustGeneratedBorder) GeneratedIconBorder.normalizeRatio(
            preferences.generatedBorderRatio,
        ) else borderRatio
        val updatedArtworkRadius = if (adjustGeneratedBorder) GeneratedArtworkShape.normalizeRadiusFraction(
            preferences.generatedArtworkRadiusFraction,
        ) else artworkRadiusFraction
        if (current.roundnessPercent != preferences.roundnessPercent || current.sizePercent != preferences.sizePercent) {
            appearance = IconAppearance(preferences.roundnessPercent, preferences.sizePercent)
        } else if (borderRatio == updatedBorder && artworkRadiusFraction == updatedArtworkRadius) return
        borderRatio = updatedBorder
        artworkRadiusFraction = updatedArtworkRadius
        clipBounds = null
        contentBounds = null
        largeGeometryBounds = null
    }

    private fun refreshArtworkShape() {
        if (artwork == null || liveArtwork != null || artworkRadiusFraction == appliedArtworkRadiusFraction) return
        // Other bindings may still draw the previous mask after this view changes radius.
        roundedArtwork = artwork.rounded(artworkRadiusFraction)
        appliedArtworkRadiusFraction = artworkRadiusFraction
        largeGeometryBounds = null
    }

    private fun buildComposite(foregroundColor: Int, backgroundColor: Int): AdaptiveIconDrawable {
        // AOSP ThemedIconDrawable.drawInternal(): the background plate is
        // drawn first and the mono mask is tinted with the glyph color via
        // SRC_IN on top of it. No SRC plate-mask layer, no center scaling.
        val plate = ColorDrawable(backgroundColor)
        val glyph = MonoGlyphDrawable(sourceMask).apply {
            colorFilter = artworkFilter(foregroundColor, backgroundColor)
        }
        return AdaptiveIconDrawable(plate, glyph)
    }

    private fun artworkFilter(foreground: Int, background: Int): ColorFilter = when {
        !tonal -> BlendModeColorFilter(foreground, BlendMode.SRC_IN)
        perfectIcon != null -> ColorMatrixColorFilter(perfectIcon.colorMatrix(foreground, background))
        artwork?.separated == true -> ColorMatrixColorFilter(GeneratedTonePalette.inkMatrix(foreground, background))
        else -> ColorMatrixColorFilter(GeneratedTonePalette.artworkMatrix(foreground, background, artwork?.ink))
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        composite?.bounds = bounds
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha.coerceIn(0, 255)
        composite?.alpha = alphaValue
        invalidateSelf()
    }

    /**
     * Intentional no-op — the color is fixed at construction.
     * The launcher may try to tint this drawable after setIconDrawable;
     * silently ignore to preserve the app-specific color.
     */
    override fun setTintList(tint: ColorStateList?) {
        // Ignore launcher tints to preserve the chosen icon colors.
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        // no-op — the baked color controls all rendering
    }

    override fun getIntrinsicWidth(): Int = largeIconWidth.takeIf { it > 0 } ?: sourceMask.width

    override fun getIntrinsicHeight(): Int = largeIconHeight.takeIf { it > 0 } ?: sourceMask.height

    override fun getConstantState(): ConstantState =
        ColoredMonoState(sourceMask, sourceColor, sourcePlateColor, sourceShape, largeIconWidth, largeIconHeight,
            appearance, dynamicColors, borderRatio, adjustGeneratedBorder, tonal, identity, artworkRadiusFraction,
            perfectIcon, artwork, palette.target, palette.transparency, masks)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    /**
     * Mono glyph drawable: the mask bitmap drawn with the viewport
     * compensation scale.
     *
     * AOSP's ThemedIconDrawable is a FastBitmapDrawable drawn directly, so it
     * renders the mask at full bounds. Our container must stay an
     * AdaptiveIconDrawable for the HyperOS hooks, and AdaptiveIconDrawable
     * expands its foreground canvas by (1 + 2·extraInsetFraction) before
     * clipping back to the viewport. Drawing the mask scaled by
     * 1/(1 + 2·extraInsetFraction) around the center cancels that expansion
     * exactly, keeping the AOSP motif size.
     */
    private class MonoGlyphDrawable(private val bitmap: Bitmap) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val scale = 1.0f / ((AdaptiveIconDrawable.getExtraInsetFraction() * 2f) + 1f)

        override fun draw(canvas: Canvas) {
            if (bitmap.isRecycled) return
            val target = bounds
            if (target.width() <= 0 || target.height() <= 0) return
            val save = canvas.save()
            canvas.scale(scale, scale, target.exactCenterX(), target.exactCenterY())
            canvas.drawBitmap(bitmap, null, target, paint)
            canvas.restoreToCount(save)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        override fun getColorFilter(): ColorFilter? = paint.colorFilter
        override fun getAlpha(): Int = paint.alpha
        override fun getIntrinsicWidth(): Int = bitmap.width
        override fun getIntrinsicHeight(): Int = bitmap.height

        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /**
     * [ConstantState] for [ColoredMonochromeDrawable].
     * [newDrawable] creates a fresh pre-tinted bitmap copy so each
     * cloned drawable is independent (same behavior as BitmapDrawable).
     */
    private class ColoredMonoState(
        private val mask: Bitmap,
        private val color: Int,
        private val plateColor: Int,
        private val shape: IconShape,
        private val width: Int,
        private val height: Int,
        private val appearance: IconAppearance?,
        private val dynamicColors: Boolean,
        private val borderRatio: Float,
        private val adjustGeneratedBorder: Boolean,
        private val tonal: Boolean,
        private val identity: String?,
        private val artworkRadiusFraction: Float,
        private val perfectIcon: PerfectIconStyle?,
        private val sharedArtwork: GeneratedArtworkCache?,
        private val cutoutTarget: ArtworkCutoutTarget?,
        private val cutoutTransparency: Int,
        private val masks: ArtworkMasks,
    ) : ConstantState() {
        override fun newDrawable(): Drawable =
            ColoredMonochromeDrawable(mask, color, plateColor, shape, width, height, appearance, dynamicColors,
                borderRatio, adjustGeneratedBorder, tonal, identity, artworkRadiusFraction, perfectIcon, sharedArtwork,
                cutoutTarget, cutoutTransparency, masks)
        override fun getChangingConfigurations(): Int = 0
    }
}
