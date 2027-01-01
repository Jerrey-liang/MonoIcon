package com.jerrey.monoicon

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.ui.liquid.LiquidAccessibility
import com.jerrey.monoicon.ui.liquid.LiquidDialog
import com.jerrey.monoicon.ui.liquid.LiquidDropdownPreference
import com.jerrey.monoicon.ui.liquid.LiquidOptionsPopup
import com.jerrey.monoicon.ui.liquid.LiquidOverlayHost
import com.jerrey.monoicon.ui.liquid.LiquidSegmentedPicker
import com.jerrey.monoicon.ui.liquid.LiquidTextButton
import com.jerrey.monoicon.ui.liquid.LocalLiquidAccessibility
import com.jerrey.monoicon.ui.liquid.MenuMotion
import com.jerrey.monoicon.ui.liquid.MenuPose
import com.jerrey.monoicon.ui.liquid.menuTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import top.yukonga.miuix.kmp.theme.MiuixTheme

class LiquidPickersComposeTest {
    @get:Rule val rule = createComposeRule()

    private fun show(content: @Composable () -> Unit) {
        rule.setContent {
            MiuixTheme { Box(Modifier.width(300.dp)) { content() } }
        }
    }

    @Test
    fun dropdownExpandsAndCommitsOneChoice() {
        var selected by mutableIntStateOf(0)
        show {
            LiquidOverlayHost {
                LiquidDropdownPreference(
                    title = "Appearance",
                    items = listOf("Light appearance", "Dark appearance"),
                    selectedIndex = selected,
                    onSelectedIndexChange = { selected = it },
                    modifier = Modifier.testTag("appearance"),
                )
            }
        }
        val dropdown = rule.onNodeWithTag("appearance")
        dropdown
            .assert(expectValue(SemanticsProperties.Role, Role.DropdownList))
            .performSemanticsAction(SemanticsActions.Expand) { assertTrue(it()) }
        rule.onNode(
            androidx.compose.ui.test.hasText("Light appearance") and
                expectValue(SemanticsProperties.Role, Role.RadioButton),
        ).assertIsSelected()
        rule.onNodeWithText("Dark appearance").performClick()
        rule.runOnIdle { assertEquals(1, selected) }
    }

    @Test
    fun segmentedPickerSelectsTappedTab() {
        var selected by mutableIntStateOf(0)
        show {
            LiquidSegmentedPicker(
                tabs = listOf("System", "Light", "Dark"),
                selectedTabIndex = selected,
                onTabSelected = { selected = it },
                modifier = Modifier.testTag("segments"),
            )
        }
        rule.onNodeWithText("Dark").performClick()
        rule.runOnIdle { assertEquals(2, selected) }
        rule.onNodeWithText("Dark")
            .assert(expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsSelected()
    }

    @Test
    fun dismissingTheMenuLeavesTheCurrentChoiceUnchanged() {
        show {
            LiquidOverlayHost {
                LiquidDropdownPreference(
                    title = "Appearance",
                    items = listOf("System", "Dark"),
                    selectedIndex = 0,
                    onSelectedIndexChange = { error("Dismissal must not select an option") },
                    modifier = Modifier.testTag("appearance"),
                )
            }
        }
        rule.onNodeWithTag("appearance").performClick()
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss) { assertTrue(it()) }
        rule.onNodeWithText("Dark").assertDoesNotExist()
        rule.onNodeWithTag("appearance").assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
    }

    @Test
    fun reopeningDuringTheReturnKeepsTheGlassAndRestoresTheTriggerAfterDismissal() {
        var open by mutableStateOf(true)
        val menu = MenuMotion()
        show {
            CompositionLocalProvider(
                LocalLiquidAccessibility provides LiquidAccessibility(reduceMotion = false, reduceTransparency = true),
            ) {
                LiquidOverlayHost {
                    Box {
                        Box(Modifier.size(48.dp).menuTrigger(menu))
                        LiquidOptionsPopup(
                            show = open,
                            motion = menu,
                            items = listOf("First", "Second"),
                            onSelectedIndexChange = { error("No option was selected") },
                            onDismissRequest = { open = false },
                        )
                    }
                }
            }
        }
        rule.runOnIdle { assertEquals(MenuPose.Open, menu.pose) }
        rule.mainClock.autoAdvance = false
        try {
            fun setOpen(value: Boolean) = rule.runOnIdle {
                open = value
                Snapshot.sendApplyNotifications()
            }
            setOpen(false)
            // A host may schedule the first animation frame after layout.
            // Pause on the actual hand-off instead of assuming its start time.
            val samples = mutableListOf<Float>()
            for (i in 1..48) {
                rule.mainClock.advanceTimeByFrame()
                samples += rule.runOnIdle { menu.pose.glassAlpha }
                if (samples.last() < 0.85f) break
            }
            val returning = samples.last()
            assertTrue("Return opacity samples $samples", returning in 0.2f..0.85f)
            setOpen(true)
            rule.mainClock.advanceTimeByFrame()
            // One more 16 ms frame of the 215 ms fade may run before recomposition.
            rule.runOnIdle { assertEquals(returning, menu.pose.glassAlpha, 0.09f) }
            rule.mainClock.advanceTimeBy(600)
            rule.runOnIdle { assertEquals(MenuPose.Open, menu.pose) }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.onNodeWithText("Second").assertExists()
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss) { assertTrue(it()) }
        rule.onNodeWithText("Second").assertDoesNotExist()
        rule.runOnIdle { assertEquals(MenuPose.Closed, menu.pose) }
    }

    @Test
    fun tappingDialogActionOnceRestoresTheTrigger() {
        var open by mutableStateOf(false)
        var calls = 0
        show {
            LiquidOverlayHost {
                LiquidTextButton("Open", onClick = { open = true })
                LiquidDialog(
                    show = open,
                    title = "Choose a setting",
                    onDismissRequest = { open = false },
                    actions = {
                        LiquidTextButton("Apply", primary = true, onClick = { calls++; open = false })
                    },
                ) {}
            }
        }
        rule.onNodeWithText("Open").performTouchInput { click() }
        rule.onNodeWithText("Apply").performTouchInput { click() }
        rule.onNodeWithText("Apply").assertDoesNotExist()
        rule.onNodeWithText("Open").assertExists()
        rule.runOnIdle { assertEquals(1, calls) }
    }

    @Test
    fun emptyDropdownHasNoExpandAction() {
        show {
            LiquidDropdownPreference(
                title = "Source", items = emptyList(), selectedIndex = -1,
                onSelectedIndexChange = { error("Empty dropdown must stay closed") },
                modifier = Modifier.testTag("source"),
            )
        }
        rule.onNodeWithTag("source").assertIsNotEnabled()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Expand))
    }

    @Test
    fun rtlDragSelectsTheLastSegmentOnceWithMotionDisabled() {
        var selected by mutableIntStateOf(0)
        var calls = 0
        show {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalLiquidAccessibility provides LiquidAccessibility(reduceMotion = true, reduceTransparency = true),
            ) {
                LiquidSegmentedPicker(
                    tabs = listOf("Light", "Dark"),
                    selectedTabIndex = selected,
                    onTabSelected = { calls++; selected = it },
                    modifier = Modifier.testTag("segments"),
                )
            }
        }
        rule.onNodeWithTag("segments").performTouchInput { swipeLeft() }
        rule.onNodeWithText("Dark").assertIsSelected()
        rule.runOnIdle { assertEquals(1, calls) }
    }
}
