package com.jerrey.monoicon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.ui.liquid.BlurredBar
import com.jerrey.monoicon.ui.liquid.LiquidAccessibility
import com.jerrey.monoicon.ui.liquid.LocalLiquidAccessibility
import com.jerrey.monoicon.ui.liquid.rememberBlurBackdrop
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

class BlurredBarComposeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyTheBackgroundBlursAndItsLowerEdgeReturnsToSharpContent() {
        var opacity by mutableFloatStateOf(1f)
        var reduceTransparency by mutableStateOf(false)
        compose.setContent {
            MiuixTheme {
                CompositionLocalProvider(LocalLiquidAccessibility provides
                    LiquidAccessibility(reduceTransparency = reduceTransparency)) {
                    val backdrop = rememberBlurBackdrop(true)
                    Box(Modifier.size(180.dp, 100.dp).testTag("bar")) {
                        Spacer(Modifier.matchParentSize()
                            .then(if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop))
                            .drawBehind {
                                drawRect(Color.White)
                                val stripe = 5.dp.toPx()
                                repeat(18) {
                                    drawRect(Color.Blue, Offset(2 * it * stripe, 0f), Size(stripe, size.height))
                                }
                            })
                        BlurredBar(backdrop, backgroundAlpha = opacity) {
                            Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                                Spacer(Modifier.size(20.dp).background(Color.Magenta))
                            }
                        }
                    }
                }
            }
        }

        // Sample away from the edges and the foreground marker. Clear stripes span the full red range.
        fun contrastAt(heightFraction: Float): Float {
            val pixels = compose.onNodeWithTag("bar").captureToImage().toPixelMap()
            val center = pixels[pixels.width / 2, pixels.height / 2]
            assertTrue(center.red > 0.95f && center.blue > 0.95f && center.green < 0.05f)
            val y = (pixels.height * heightFraction).toInt()
            val stripe = (pixels.width / 8 .. pixels.width / 3).map { x -> pixels[x, y].red }
            return stripe.max() - stripe.min()
        }

        assertTrue(contrastAt(0.5f) < 0.1f)
        assertTrue(contrastAt(0.99f) > 0.8f)
        compose.runOnIdle { opacity = 0.5f }
        assertTrue(contrastAt(0.5f) in 0.35f..0.65f)
        compose.runOnIdle { opacity = 0f }
        assertTrue(contrastAt(0.5f) > 0.8f)
        compose.runOnIdle { reduceTransparency = true }
        assertTrue(contrastAt(0.5f) < 0.05f)
    }
}
