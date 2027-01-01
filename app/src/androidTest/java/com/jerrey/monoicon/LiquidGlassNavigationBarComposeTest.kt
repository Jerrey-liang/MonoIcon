package com.jerrey.monoicon

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.ui.icons.MonoIcons
import com.jerrey.monoicon.ui.liquid.DampedDragAnimation
import com.jerrey.monoicon.ui.liquid.LiquidGlassNavigationBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class LiquidGlassNavigationBarComposeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun indicatorReturnsToRestAfterTapAndInterruptedReverseMotion() {
        lateinit var indicator: DampedDragAnimation
        compose.setContent {
            val scope = rememberCoroutineScope()
            indicator = remember(scope) {
                DampedDragAnimation(
                    animationScope = scope,
                    initialValue = 0f,
                    valueRange = 0f..3f,
                    visibilityThreshold = 0.001f,
                    initialScale = 1f,
                    pressedScale = 64f / 56f,
                    onDragStarted = {},
                    onDragStopped = {},
                    onDrag = { _, _ -> },
                )
            }
        }
        fun assertSettled(index: Float) {
            compose.mainClock.advanceTimeBy(1_500)
            compose.runOnUiThread {
                assertEquals(index, indicator.value, 0f)
                assertEquals(0f, indicator.velocity, 0f)
                assertEquals(0f, indicator.pressProgress, 0f)
                assertEquals(1f, indicator.scaleX, 0f)
                assertEquals(1f, indicator.scaleY, 0f)
            }
        }

        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread {
                indicator.updateValue(3f)
                indicator.press()
                indicator.updateValue(3f)
                indicator.release()
            }
            compose.mainClock.advanceTimeBy(64)
            compose.runOnUiThread { assertTrue(indicator.velocity > 0f) }
            assertSettled(3f)
            compose.runOnUiThread { indicator.animateToValue(0f) }
            compose.mainClock.advanceTimeBy(64)
            compose.runOnUiThread {
                assertTrue(indicator.velocity < 0f)
                indicator.animateToValue(2f)
            }
            assertSettled(2f)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun centeredTabsShrinkThenReclaimMarginsAndMirrorTouchAfterResize() {
        val items = listOf(
            NavigationItem(icon = MonoIcons.Home, label = "Home"),
            NavigationItem(icon = MonoIcons.IconStyle, label = "Style"),
            NavigationItem(icon = MonoIcons.Diagnostics, label = "Diagnostics"),
            NavigationItem(icon = MonoIcons.Settings, label = "Settings"),
        )
        val theme = ThemeController()
        var frameWidth by mutableIntStateOf(416)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var selected by mutableIntStateOf(0)
        compose.setContent {
            MiuixTheme(controller = theme) {
                CompositionLocalProvider(
                    LocalDensity provides Density(1f),
                    LocalLayoutDirection provides direction,
                ) {
                    Box(Modifier.requiredWidth(frameWidth.dp).testTag("frame"), contentAlignment = Alignment.Center) {
                        LiquidGlassNavigationBar(
                            items = items,
                            selectedIndex = selected,
                            onItemClick = { selected = it },
                            backdrop = rememberLayerBackdrop(),
                            isBlurEnabled = false,
                            compactLabel = { items[it].label.take(3) },
                            badges = mapOf(1 to 2),
                        )
                    }
                }
            }
        }

        val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        fun tab(index: Int) = compose.onNode(isTab and hasText(items[index].label))
        fun assertGeometry(tabWidth: Int) {
            val frame = compose.onNodeWithTag("frame").fetchSemanticsNode()
            val start = frame.positionInRoot.x + (frame.size.width - items.size * tabWidth) / 2f
            items.indices.forEach { index ->
                val node = tab(index).fetchSemanticsNode()
                val slot = if (direction == LayoutDirection.Ltr) index else items.lastIndex - index
                assertEquals(tabWidth, node.size.width)
                assertEquals(start + slot * tabWidth, node.positionInRoot.x, 0.5f)
            }
        }

        assertGeometry(76)
        tab(1).performTouchInput { click() }.assertIsSelected()
        compose.runOnIdle { frameWidth = 320 }
        assertGeometry(64)
        compose.runOnIdle {
            frameWidth = 240
            direction = LayoutDirection.Rtl
        }
        assertGeometry(48)
        tab(2).performTouchInput { click() }.assertIsSelected()
    }
}
