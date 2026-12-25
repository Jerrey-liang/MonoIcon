package com.jerrey.monoicon.ui.liquid

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.highlight.BloomStroke
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.highlight.LightPosition
import top.yukonga.miuix.kmp.blur.highlight.LightSource
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val ThumbWidth = 36.dp
internal val ThumbHeight = 24.dp

private val Rim = Highlight(
    width = 0.85.dp,
    style = BloomStroke(
        color = Color.White.copy(alpha = 0.22f),
        innerBlurRadius = 2.dp,
        primaryLight = LightSource(LightPosition(-0.2f, -0.3f, -0.2f)),
        dualPeak = true,
    ),
)

/**
 * Refract a local track layer, keeping the thumb out of its own sampling pass.
 * See the AndroidLiquidGlass references in docs/THIRD_PARTY_NOTICES.md.
 */
@Composable
internal fun LiquidThumb(
    track: Backdrop,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val surface = MiuixTheme.colorScheme.surfaceContainer
    val dark = surface.luminance() < 0.5f
    val press by animateFloatAsState(
        if (active) 1f else 0f,
        spring(dampingRatio = 0.68f, stiffness = 650f),
        label = "Glass thumb lift",
    )
    val shadow = remember(dark) {
        Shadow(
            radius = 5.dp,
            color = Color.Black.copy(alpha = if (dark) 0.48f else 0.22f),
            offset = DpOffset(0.dp, 1.5.dp),
        )
    }
    Spacer(
        modifier
            .size(ThumbWidth, ThumbHeight)
            .dropShadow(CircleShape, shadow)
            .drawBackdrop(
                backdrop = track,
                shape = { CircleShape },
                effects = {
                    val lift = press.coerceIn(0f, 1f)
                    blur(lerp(2.dp.toPx(), 0.6.dp.toPx(), lift))
                    lens(
                        refractionHeight = 10.dp.toPx(),
                        refractionAmount = lerp(7.dp.toPx(), 15.dp.toPx(), lift),
                        depthEffect = true,
                        chromaticAberration = 0.24f * lift,
                    )
                },
                highlight = { Rim },
                // The blur kernel also samples beyond the rail, especially at the endpoints.
                onDrawBackdrop = { drawTrack ->
                    drawRect(surface, topLeft = -center, size = size * 2f)
                    drawTrack()
                },
                layerBlock = {
                    scaleX = 1f + 0.22f * press
                    scaleY = 1f + 0.32f * press
                },
            )
            .drawWithCache {
                val radius = CornerRadius(size.height / 2)
                val sheen = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.64f),
                    0.45f to Color.Transparent,
                    0.76f to Color.Black.copy(alpha = 0.05f),
                    1f to Color.White.copy(alpha = 0.32f),
                    start = Offset(size.width * 0.2f, 0f),
                    end = Offset(size.width * 0.5f, size.height),
                )
                onDrawBehind {
                    drawRoundRect(
                        Color.White,
                        cornerRadius = radius,
                        alpha = lerp(if (dark) 0.4f else 0.56f, 0.15f, press),
                    )
                    drawRoundRect(sheen, cornerRadius = radius)
                }
            },
    )
}
