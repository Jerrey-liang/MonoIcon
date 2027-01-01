package com.jerrey.monoicon

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.ui.screens.KernelSearchPager
import com.jerrey.monoicon.ui.screens.KernelSearchStatus
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import top.yukonga.miuix.kmp.theme.MiuixTheme

class KernelSearchComposeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun searchCanOpenAndDismissWithoutVerticalTravel() {
        var status by mutableStateOf(KernelSearchStatus(current = KernelSearchStatus.Status.EXPANDING))
        compose.setContent {
            MiuixTheme {
                val top = WindowInsets.systemBars.asPaddingValues().calculateTopPadding() + 5.dp
                KernelSearchPager(status.copy(offsetY = top), { status = it }, "Clear") {}
            }
        }
        compose.onNodeWithTag("app-icon-search-cancel").assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithTag("app-icon-search-overlay").assertDoesNotExist()
        compose.runOnIdle { assertTrue(status.isCollapsed()) }
    }
}
