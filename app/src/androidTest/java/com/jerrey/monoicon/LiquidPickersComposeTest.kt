package com.jerrey.monoicon

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.ui.liquid.LiquidDropdownPreference
import com.jerrey.monoicon.ui.liquid.LiquidOverlayHost
import com.jerrey.monoicon.ui.liquid.LiquidSegmentedPicker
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
}
