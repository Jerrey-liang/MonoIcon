package com.jerrey.monoicon.ui.liquid

import kotlin.math.abs

// FlClash's standard preset uses the wide blur alone for a pill. A menu or an alert
// needs more cover than a toolbar button, particularly over a list in dark mode.
enum class LiquidProfile(internal val blurDp: Float) {
    Button(2.5f), Pill(15.6f), Menu(12f), Alert(16f);

    internal fun optics(dark: Boolean): GlassOptics = when (this) {
        Button -> if (dark) darkButton else lightButton
        Pill -> if (dark) darkPill else lightPill
        Menu, Alert -> if (dark) darkPanel else lightPanel
    }
}

internal data class GlassOptics(
    val cover: Float,
    val contrast: Float,
    val saturation: Float,
    val brightness: Float,
    val rim: Float,
    val hairline: Float,
)

private val lightButton = GlassOptics(0.54f, 0.4f, 2.08f, 1f, 0.28f, 0.25f)
private val darkButton = GlassOptics(0.62f, -0.4f, 2.84f, 1f, 0.28f, 0f)
private val lightPill = GlassOptics(0.576f, 0.4f, 2.1f, 1f, 0.60f, 0.35f)
private val darkPill = GlassOptics(0.48f, -0.4f, 1.925f, 1f, 0.35f, 0f)
// Prism paints a separate rim on a menu. Here it shares the material pass.
private val lightPanel = GlassOptics(0.55f, 0f, 2f, 1.1f, 0.52f, 0.25f)
private val darkPanel = GlassOptics(0.63f, -0.53f, 1.75f, 1.8f, 0.34f, 0.12f)

internal fun pressGrowth(longSide: Float, maxGrowth: Float): Float =
    if (longSide <= 0f) 0f else minOf(0.25f, maxGrowth / longSide)

internal fun pressPull(distance: Float, shortSide: Float): Float {
    val limit = shortSide * (7f / 32f)
    if (limit <= 0f) return 0f
    return distance * 0.55f / (1f + abs(distance) * 0.55f / limit)
}
