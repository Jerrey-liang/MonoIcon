package com.jerrey.monoicon

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.ui.liquid.LiquidSlider
import com.jerrey.monoicon.ui.liquid.LiquidSwitchPreference
import com.jerrey.monoicon.ui.liquid.elasticPress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class LiquidControlsComposeTest {
    @get:Rule val compose = createComposeRule()
    private val theme = ThemeController()

    @Test
    fun rowAndThumbShareOneSwitchAndCancelledDragsDoNotCommit() {
        var checked by mutableStateOf(false)
        val changes = mutableListOf<Boolean>()
        compose.setContent {
            MiuixTheme(controller = theme) {
                LiquidSwitchPreference("Module", checked, onCheckedChange = {
                    checked = it
                    changes.add(it)
                })
            }
        }
        compose.onAllNodes(isToggleable(), useUnmergedTree = true).assertCountEquals(1)
        val row = compose.onNode(isToggleable())
        row.assertIsOff().performTouchInput { click(centerLeft + Offset(24.dp.toPx(), 0f)) }.assertIsOn()
        row.performTouchInput {
            down(Offset(right - 35.dp.toPx(), center.y))
            moveTo(Offset(right - 65.dp.toPx(), center.y))
            cancel()
        }.assertIsOn()
        row.performTouchInput {
            swipe(Offset(right - 35.dp.toPx(), center.y), Offset(right - 65.dp.toPx(), center.y))
        }.assertIsOff()
        compose.runOnIdle { assertEquals(listOf(true, false), changes) }
    }

    @Test
    fun switchFollowsTravelFromTheThumbEvenWhenDraggingFromTheOppositeEdge() {
        var checked by mutableStateOf(false)
        val changes = mutableListOf<Boolean>()
        compose.setContent {
            MiuixTheme(controller = theme) {
                LiquidSwitchPreference(
                    "Module", checked, { checked = it; changes.add(it) },
                    insideMargin = PaddingValues(0.dp),
                )
            }
        }
        val row = compose.onNode(isToggleable())
        // Both fingers end on the right half. Only the rightward drag should turn it on.
        row.performTouchInput {
            swipe(Offset(right - 2.dp.toPx(), center.y), Offset(right - 25.dp.toPx(), center.y))
        }.assertIsOff()
        row.performTouchInput {
            swipe(Offset(right - 39.dp.toPx(), center.y), Offset(right - 2.dp.toPx(), center.y))
        }.assertIsOn()
        row.performTouchInput {
            swipe(Offset(right - 58.dp.toPx(), center.y), Offset(right - 35.dp.toPx(), center.y))
        }.assertIsOn()
        compose.runOnIdle { assertEquals(listOf(true), changes) }
    }

    @Test
    fun rtlSwitchDragsTowardsTheLeftAndBlocksInputWhileBusy() {
        var checked by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MiuixTheme(controller = theme) {
                    LiquidSwitchPreference("Module", checked, { checked = it }, enabled = !checked)
                }
            }
        }
        val row = compose.onNode(isToggleable())
        row.performTouchInput {
            swipe(Offset(62.dp.toPx(), center.y), Offset(28.dp.toPx(), center.y))
        }.assertIsOn().assertIsNotEnabled()
        row.performTouchInput { click(center) }.assertIsOn()
        row.performTouchInput {
            swipe(Offset(28.dp.toPx(), center.y), Offset(62.dp.toPx(), center.y))
        }.assertIsOn()
    }

    @Test
    fun sliderSnapsNearScaleMarksAndFinishesEachAdjustmentOnce() {
        var value by mutableFloatStateOf(0.8f)
        val finished = mutableListOf<Float>()
        compose.setContent {
            MiuixTheme(controller = theme) {
                LiquidSlider(
                    value = value,
                    onValueChange = { value = it },
                    onValueChangeFinished = { finished.add(value) },
                    valueRange = 0.8f..1.1f,
                    keyPoints = listOf(0.8f, 0.9f, 1f, 1.1f),
                    modifier = Modifier.testTag("scale"),
                )
            }
        }
        val slider = compose.onNodeWithTag("scale")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(1.002f) }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.97f) }
        slider.performTouchInput { swipe(center, centerRight) }
        compose.runOnIdle { assertEquals(listOf(1f, 0.97f, 1.1f), finished) }
    }

    @Test
    fun cancelledSliderPressLeavesTheNextTapIndependent() {
        var value by mutableFloatStateOf(50f)
        val finished = mutableListOf<Float>()
        compose.setContent {
            MiuixTheme(controller = theme) {
                LiquidSlider(value, { value = it }, { finished.add(value) }, 0f..100f, Modifier.testTag("size"))
            }
        }
        val slider = compose.onNodeWithTag("size")
        slider.performTouchInput { down(centerLeft + Offset(10.dp.toPx(), 0f)) }
        slider.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(50f, value, 0f)
            assertTrue(finished.isEmpty())
        }
        slider.performTouchInput { click(centerRight - Offset(10.dp.toPx(), 0f)) }
        compose.runOnIdle { assertEquals(listOf(100f), finished) }
    }

    @Test
    fun rtlSliderStartsAtRightAndIgnoresEditsWhenDisabled() {
        var enabled by mutableStateOf(true)
        var value by mutableFloatStateOf(50f)
        var saves = 0
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MiuixTheme(controller = theme) {
                    LiquidSlider(
                        value, { value = it }, { saves++ }, 0f..100f,
                        modifier = Modifier.testTag("size"), enabled = enabled,
                    )
                }
            }
        }
        val slider = compose.onNodeWithTag("size")
        slider.performTouchInput { click(centerRight - Offset(12.dp.toPx(), 0f)) }
        compose.runOnIdle {
            assertEquals(0f, value, 0f)
            enabled = false
        }
        slider.assertIsNotEnabled().performTouchInput { click(centerLeft + Offset(12.dp.toPx(), 0f)) }
        compose.runOnIdle {
            assertEquals(0f, value, 0f)
            assertEquals(1, saves)
        }
    }

    @Test
    fun quickPressCanBeInterruptedAndOnlyItsOwnReleaseEndsTheNewPress() {
        val source = MutableInteractionSource()
        compose.setContent {
            Box(Modifier.size(48.dp).elasticPress(source, enabled = true), contentAlignment = Alignment.Center) {
                Spacer(Modifier.size(20.dp).testTag("face"))
            }
        }
        val face = compose.onNodeWithTag("face")
        fun width() = face.fetchSemanticsNode().boundsInRoot.width
        val rest = width()
        val first = PressInteraction.Press(Offset.Zero)
        val second = PressInteraction.Press(Offset.Zero)
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle {
                source.tryEmit(first)
                source.tryEmit(second)
                source.tryEmit(PressInteraction.Release(first))
            }
            compose.mainClock.advanceTimeBy(1000)
            assertTrue(width() > rest)
            compose.runOnIdle { source.tryEmit(PressInteraction.Cancel(second)) }
            compose.mainClock.advanceTimeBy(1000)
            assertEquals(rest, width(), 0.1f)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
