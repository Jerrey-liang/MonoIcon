// Adapted from KernelSU BlurExt.kt, GPL-3.0-or-later. See docs/THIRD_PARTY_NOTICES.md.
package com.jerrey.monoicon.ui.liquid

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

// Keep the title on the strong part of the blur. At the lower edge the list is pixel-sharp.
private val topEdge = ProgressiveBlur(startFraction = 0.68f, curve = 1.5f)

@Composable
fun rememberBlurBackdrop(enableBlur: Boolean): LayerBackdrop? {
    if (!enableBlur || LocalLiquidAccessibility.current.reduceTransparency || !liquidOpticsAvailable()) return null
    val surfaceColor = MiuixTheme.colorScheme.surface
    return rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }
}

@Composable
fun BlurredBar(
    backdrop: LayerBackdrop?,
    backgroundAlpha: Float = 1f,
    content: @Composable () -> Unit,
) {
    val surface = MiuixTheme.colorScheme.surface
    Box {
        if (backdrop == null) {
            Spacer(Modifier.matchParentSize().background(surface))
        } else {
            val highContrast = LocalLiquidAccessibility.current.highContrast
            val colors = remember(surface, highContrast) {
                val cover = when {
                    highContrast -> 0.9f
                    surface.luminance() < 0.18f -> 0.68f
                    else -> 0.58f
                }
                BlurColors(
                    blendColors = listOf(BlendColorEntry(surface.copy(alpha = cover))),
                    saturation = if (highContrast) 1f else 1.35f,
                )
            }
            // Only the sampled page fades. Titles, search and actions stay sharp and interactive.
            Spacer(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = backgroundAlpha }
                    .progressiveTextureBlur(
                        backdrop = backdrop,
                        shape = RectangleShape,
                        blurRadius = 18f,
                        gradient = topEdge,
                        colors = colors,
                    ),
            )
        }
        CompositionLocalProvider(LocalBarBackdrop provides backdrop, content = content)
    }
}
