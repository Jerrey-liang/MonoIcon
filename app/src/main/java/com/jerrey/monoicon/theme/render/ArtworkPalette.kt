package com.jerrey.monoicon.theme.render

import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY

/** A saved choice only takes effect for the app and mask that won source resolution. */
internal fun ArtworkCutoutTarget?.forSource(masks: ArtworkMasks?): ArtworkCutoutTarget? =
    if (this == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID && masks?.supportsSolidFill != true) null else this

/** The plate is never recolored. Only the artwork over it changes. */
internal data class ArtworkPalette(
    val foreground: Int,
    val background: Int,
    private val requestedTarget: ArtworkCutoutTarget?,
    val transparency: Int = DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY,
    private val masks: ArtworkMasks? = null,
) {
    // Filter before deciding on the tint, shadow and blend mode, including after a palette copy.
    val target = requestedTarget.forSource(masks)

    fun withCutout(request: ArtworkCutoutTarget?, transparency: Int): ArtworkPalette =
        if (request == requestedTarget && transparency == this.transparency) this
        else copy(requestedTarget = request, transparency = transparency)

    // A glyph without a plate has nothing to cut through. Keep its original tint.
    val cutout = target != null && background ushr 24 != 0
    val throughToWallpaper = cutout && target == ArtworkCutoutTarget.WALLPAPER
    val solid = cutout && target == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID
    val outline = cutout && target == ArtworkCutoutTarget.ICON_BACKGROUND
    private val translucent = cutout && target == ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT
    val plate get() = background
    val glyphAlpha = if (translucent) ((100 - transparency.coerceIn(0, 100)) * 255 + 50) / 100 else 255

    // Live gradients and exported clock hands need the same visible color as a
    // mask faded onto the plate, without making the plate itself transparent.
    val ink = if (translucent) {
        val amount = transparency.coerceIn(0, 100)
        fun channel(shift: Int) = (((foreground ushr shift and 255) * (100 - amount) +
            (background ushr shift and 255) * amount + 50) / 100) shl shift
        (foreground and -0x1000000) or channel(16) or channel(8) or channel(0)
    } else foreground
}
