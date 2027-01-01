package com.jerrey.monoicon

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.hook.HyperOs4Environment
import com.jerrey.monoicon.ui.AppLanguage
import com.jerrey.monoicon.ui.AppStrings
import com.jerrey.monoicon.ui.MonoIconApp
import com.jerrey.monoicon.ui.UiLanguage
import com.jerrey.monoicon.ui.screens.LocalWallpaperPreview
import com.jerrey.monoicon.ui.screens.WallpaperColorSourceStrings
import com.jerrey.monoicon.ui.stringsFor
import com.jerrey.monoicon.ui.systemPrefersChinese
import com.jerrey.monoicon.ui.systemPrefersJapanese
import com.jerrey.monoicon.ui.theme.paletteStyleForVariant
import com.jerrey.monoicon.ui.uiLanguage
import com.jerrey.monoicon.ui.settings.UiPreferences
import com.jerrey.monoicon.ui.settings.UiSettings
import com.jerrey.monoicon.ui.settings.AppUpdateChecker
import com.jerrey.monoicon.ui.settings.UpdateState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

/** Navigation regression coverage for KernelSU's four-page Miuix pager. */
@RunWith(AndroidJUnit4::class)
class SettingsScreenComposeTest {
    @get:Rule(order = 0)
    val isolatedManagerSettings = object : ExternalResource() {
        private var savedPreferences: SharedPreferences? = null
        private lateinit var savedSettings: UiSettings
        private var savedUpdateChecked = false
        private lateinit var savedUpdateState: UpdateState

        override fun before() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            UiPreferences.init(context)
            savedPreferences = uiField("preferences").get(null) as SharedPreferences?
            savedSettings = uiState().value
            val isolated = context.getSharedPreferences("settings_screen_test", Context.MODE_PRIVATE)
            isolated.edit().clear().commit()
            uiField("preferences").set(null, isolated)
            uiState().value = UiSettings()
            // Keep the public release feed out of navigation assertions while
            // exercising the same always-enabled manager settings as the app.
            savedUpdateChecked = updateField("checkedThisSession").getBoolean(null)
            savedUpdateState = updateState().value
            updateField("checkedThisSession").setBoolean(null, true)
            updateState().value = UpdateState()
        }

        override fun after() {
            // This outer rule restores preferences only after Compose disposed
            // every screen, so restoration cannot start an update/background job.
            uiField("preferences").set(null, savedPreferences)
            uiState().value = savedSettings
            updateField("checkedThisSession").setBoolean(null, savedUpdateChecked)
            updateState().value = savedUpdateState
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun homeRendersFourTabsInRequestedOrder() {
        val strings = currentStrings()
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { MonoIconApp() }
        }
        assertNavigation(strings, selectedIndex = 0)

        val centers = labels(strings).map { tab(it).fetchSemanticsNode().boundsInRoot.center.x }
        centers.zipWithNext().forEach { (left, right) ->
            assertTrue("Home, style, diagnostics and module settings must appear in order", left < right)
        }
    }

    @Test
    fun homeDefersOtherControlsAndOnlyPreviewPagesRequestWallpaperImages() {
        val strings = currentStrings()
        val requests = mutableListOf<Boolean>()
        val preview: (Boolean) -> Unit = { requests.add(it) }
        composeRule.setContent {
            CompositionLocalProvider(LocalWallpaperPreview provides preview) { MonoIconApp() }
        }
        assertNavigation(strings, selectedIndex = 0)
        listOf("icon-style-preview", "default-icon-source-priority", "configuration-environment", "hide-launcher-icon")
            .forEach { composeRule.onNodeWithTag(it).assertDoesNotExist() }
        composeRule.runOnIdle { assertTrue(requests.isEmpty()) }

        tab(strings.iconStyle).performClick()
        assertNavigation(strings, selectedIndex = 1)
        composeRule.onNodeWithTag("icon-style-preview").assertIsDisplayed()
        composeRule.onNodeWithTag("configuration-environment").assertDoesNotExist()
        composeRule.onNodeWithTag("hide-launcher-icon").assertDoesNotExist()
        composeRule.revealStyleRow("open-icon-roundness").performClick()
        composeRule.onNodeWithTag("icon-roundness-page").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(strings.back).performClick()
        assertNavigation(strings, selectedIndex = 1)
        composeRule.runOnIdle { assertEquals(listOf(true), requests) }

        tab(strings.overview).performClick()
        assertNavigation(strings, selectedIndex = 0)
        composeRule.runOnIdle { assertEquals(listOf(true, false), requests) }
        tab(strings.iconStyle).performClick()
        assertNavigation(strings, selectedIndex = 1)
        composeRule.onNodeWithTag("icon-style-preview").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(listOf(true, false, true), requests) }
    }

    @Test
    fun jumpingToSettingsDoesNotRequestStylePreviewsOnTheWay() {
        val strings = currentStrings()
        val requests = mutableListOf<Boolean>()
        val preview: (Boolean) -> Unit = { requests.add(it) }
        composeRule.setContent {
            CompositionLocalProvider(LocalWallpaperPreview provides preview) { MonoIconApp() }
        }
        tab(strings.moduleSettings).performClick()
        assertNavigation(strings, selectedIndex = 3)
        composeRule.onNodeWithTag("hide-launcher-icon").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("icon-style-preview").assertDoesNotExist()
        composeRule.runOnIdle { assertTrue(requests.isEmpty()) }
    }

    @Test
    fun compactBarKeepsFullTabNamesAndSelectionAtLargeFontScale() {
        val strings = currentStrings()
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                Box(Modifier.widthIn(max = 320.dp)) { MonoIconApp() }
            }
        }
        assertNavigation(strings, selectedIndex = 0)
        val bounds = labels(strings).map { tab(it).fetchSemanticsNode().boundsInRoot }.sortedBy { it.left }
        assertTrue(bounds.zipWithNext().all { (a, b) -> a.right <= b.left })
        tab(strings.runtimeDiagnostics).performTouchInput { click() }
        assertNavigation(strings, selectedIndex = 2)
    }

    @Test
    fun homeShowsModuleVersionAndSystemVersionsWithoutHeroAction() {
        val language = currentStrings().uiLanguage
        val home = hasAnyAncestor(hasTestTag("main-page-0"))
        val hero = hasAnyAncestor(hasTestTag("home-status-hero"))
        val wallpaperStrings = WallpaperColorSourceStrings(language)
        val versionLabels = when (language) {
            UiLanguage.CHINESE -> listOf("LSPosed版本", "系统界面版本", "桌面版本", "系统框架版本")
            UiLanguage.ENGLISH -> listOf("LSPosed version", "System UI version", "Launcher version", "System framework version")
            UiLanguage.JAPANESE -> listOf(
                "LSPosed バージョン",
                "System UI バージョン",
                "ランチャーのバージョン",
                "システムフレームワークのバージョン",
            )
        } + wallpaperStrings.title
        val modeName = wallpaperStrings.modeName(ConfigManager.wallpaperColorMode.value)
        composeRule.setContent { MonoIconApp() }

        composeRule.onNodeWithTag("home-status-hero").assertIsDisplayed().assertHasNoClickAction()
        val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        composeRule.onNode(hero and hasText(version, substring = true)).assertIsDisplayed().assertHasNoClickAction()

        composeRule.onNode(home and hasText(modeName)).performScrollTo().assertIsDisplayed()
        val versionRows = versionLabels.map { composeRule.onNode(home and hasText(it)).fetchSemanticsNode() }
        assertTrue(versionRows.zipWithNext().all { (first, second) -> first.positionInRoot.y < second.positionInRoot.y })
        val removedLabels = when (language) {
            UiLanguage.CHINESE -> listOf("管理器版本", "内核版本", "系统指纹")
            UiLanguage.ENGLISH -> listOf("Manager version", "Kernel version", "Fingerprint")
            UiLanguage.JAPANESE -> listOf("マネージャーのバージョン", "カーネルのバージョン", "フィンガープリント")
        }
        removedLabels.forEach { composeRule.onNode(home and hasText(it)).assertDoesNotExist() }
    }

    @Test
    fun appIconCustomizationFollowsInstalledAppsPermission() {
        val strings = currentStrings()
        val granted = mutableStateOf(false)
        composeRule.setContent {
            MonoIconApp(canCustomizeAppIcons = granted.value, onRequestInstalledAppsPermission = { granted.value = true })
        }
        tab(strings.iconStyle).performClick()

        val appIcons = "open-app-icon-settings"
        composeRule.revealStyleRow(appIcons).assertIsNotEnabled()
        val grant = composeRule.revealStyleRow("grant-installed-apps-permission")
        grant.performClick()

        grant.assertDoesNotExist()
        composeRule.revealStyleRow(appIcons).assertHasClickAction().performClick()
        val appPage = composeRule.onNodeWithTag("app-icon-settings-page")
        appPage.assertIsDisplayed()

        composeRule.runOnIdle { granted.value = false }
        appPage.assertDoesNotExist()
        composeRule.revealStyleRow(appIcons).assertIsNotEnabled()
    }

    @Test
    fun bottomBarOpensDiagnosticsAndSettings() {
        val strings = currentStrings()
        composeRule.setContent { MonoIconApp() }

        tab(strings.runtimeDiagnostics).performClick()
        assertNavigation(strings, selectedIndex = 2)
        composeRule.onNodeWithTag("configuration-environment").assertIsDisplayed()
        composeRule.onAllNodes(hasText("Import Profile") or hasText("导入 Profile")).assertCountEquals(0)

        tab(strings.moduleSettings).performClick()
        assertNavigation(strings, selectedIndex = 3)
        composeRule.onNodeWithText(strings.about).performScrollTo().assertIsDisplayed()

        tab(strings.overview).performClick()
        assertNavigation(strings, selectedIndex = 0)
    }

    @Test
    fun moduleSwitchIsOnlyAvailableOnHome() {
        val strings = currentStrings()
        composeRule.setContent { MonoIconApp() }

        composeRule.onNodeWithText(strings.masterSwitch).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodes(hasText(strings.masterSwitch)).assertCountEquals(1)
        composeRule.onNode(isToggleable() and hasAnyAncestor(hasTestTag("main-page-0")))
            .assertIsDisplayed().assertHasClickAction()

        tab(strings.moduleSettings).performClick()
        assertNavigation(strings, selectedIndex = 3)
        composeRule.onAllNodes(hasText(strings.masterSwitch) and hasAnyAncestor(hasTestTag("main-page-3")))
            .assertCountEquals(0)
        composeRule.onNode(hasTestTag("hide-launcher-icon") and hasAnyAncestor(hasTestTag("main-page-3")))
            .performScrollTo().assertIsDisplayed().assertHasClickAction()
        composeRule.onNode(hasTestTag("verbose-logging") and hasAnyAncestor(hasTestTag("main-page-3")))
            .performScrollTo().assertIsDisplayed().assertHasClickAction()
        composeRule.onNodeWithText(strings.masterSwitch).assertIsNotDisplayed()

        tab(strings.overview).performClick()
        assertNavigation(strings, selectedIndex = 0)
        composeRule.onNodeWithText(strings.masterSwitch).assertIsDisplayed()
    }

    @Test
    fun drawerExperimentsOnlyAppearOnHyperOs3() {
        val strings = currentStrings()
        composeRule.setContent { MonoIconApp() }
        tab(strings.moduleSettings).performClick()
        assertNavigation(strings, selectedIndex = 3)
        val card = composeRule.onNodeWithTag("drawer-experiments")
        if (HyperOs4Environment.isVersion3()) {
            for (tag in listOf("drawer-prewarm", "drawer-suggestions")) {
                composeRule.onNode(hasTestTag(tag) and isToggleable())
                    .performScrollTo().assertIsDisplayed().assertHasClickAction()
            }
        } else {
            card.assertDoesNotExist()
        }
    }

    @Test
    fun pageTransitionsFollowTabOrderInLtr() {
        exercisePageTransitionDirections(LayoutDirection.Ltr)
    }

    @Test
    fun pageTransitionsMirrorTabOrderInRtl() {
        exercisePageTransitionDirections(LayoutDirection.Rtl)
    }

    @Test
    fun themeKeepsSwipeBackWithoutOfferingPagerModes() {
        val strings = currentStrings()
        val (theme, swipeBack, pagerMode) = when (strings.uiLanguage) {
            UiLanguage.CHINESE -> Triple("主题设置", "横移返回手势", "页面切换手势")
            UiLanguage.ENGLISH -> Triple("Theme", "Swipe back gesture", "Pager gesture mode")
            UiLanguage.JAPANESE -> Triple("テーマ", "スワイプで戻るジェスチャー", "ページ切り替えジェスチャー")
        }
        composeRule.setContent { MonoIconApp() }
        tab(strings.moduleSettings).performClick()
        composeRule.onNodeWithText(theme).performScrollTo().performClick()
        composeRule.onNodeWithText(swipeBack).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(pagerMode).assertDoesNotExist()
    }

    @Test
    fun horizontalSwipesKeepTabsAndPagesInSync() {
        val strings = currentStrings()
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { MonoIconApp() }
        }
        assertNavigation(strings, selectedIndex = 0)
        for (page in 0..2) {
            composeRule.onNodeWithTag("main-page-$page").performTouchInput { swipeLeft() }
            assertNavigation(strings, selectedIndex = page + 1)
        }
        for (page in 3 downTo 1) {
            composeRule.onNodeWithTag("main-page-$page").performTouchInput { swipeRight() }
            assertNavigation(strings, selectedIndex = page - 1)
        }
    }

    @Test
    fun rapidTabChangesKeepTheLastRequestedPage() {
        val strings = currentStrings()
        composeRule.setContent { MonoIconApp() }
        assertNavigation(strings, selectedIndex = 0)
        composeRule.mainClock.autoAdvance = false
        try {
            listOf(strings.iconStyle, strings.moduleSettings, strings.runtimeDiagnostics, strings.overview, strings.iconStyle)
                .forEach { label ->
                    tab(label).performClick()
                    composeRule.mainClock.advanceTimeBy(64)
                    composeRule.waitForIdle()
                }
            composeRule.mainClock.advanceTimeBy(2_000)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        assertNavigation(strings, selectedIndex = 1)
    }

    @Test
    fun switchingTabsPreservesEachPagesScrollPosition() {
        val strings = currentStrings()
        composeRule.setContent { MonoIconApp() }
        tab(strings.iconStyle).performClick()
        assertNavigation(strings, selectedIndex = 1)
        // The colour engine row sits near the bottom of the scrolling page.
        val anchor = composeRule.onNodeWithText(strings.colorEngine)
        val unscrolledY = anchor.fetchSemanticsNode().positionInRoot.y
        anchor.performScrollTo().assertIsDisplayed()
        val originalY = anchor.fetchSemanticsNode().positionInRoot.y
        assertTrue("The style page must actually scroll before checking restoration", originalY < unscrolledY - 1f)

        tab(strings.runtimeDiagnostics).performClick()
        assertNavigation(strings, selectedIndex = 2)
        tab(strings.iconStyle).performClick()
        assertNavigation(strings, selectedIndex = 1)
        anchor.assertIsDisplayed()
        assertEquals(
            "Returning to icon style must preserve its independent scroll position",
            originalY,
            anchor.fetchSemanticsNode().positionInRoot.y,
            1f,
        )
    }

    @Test
    fun aboutAndLogsReturnToSettingsThroughToolbarAndSystemBack() {
        val strings = currentStrings()
        composeRule.setContent { MonoIconApp() }
        tab(strings.moduleSettings).performClick()
        assertNavigation(strings, selectedIndex = 3)
        scrollToSettingsFooter()

        // About's shader is intentionally continuous. Waiting for all animation
        // frames to finish would never become idle; advance only navigation time.
        composeRule.mainClock.autoAdvance = false
        listOf(true, false).forEach { about ->
            openSecondary(strings, about)
            assertSecondary(strings, about)
            composeRule.onAllNodes(isTab).assertCountEquals(0)
            composeRule.onNodeWithContentDescription(strings.back).performClick()
            composeRule.mainClock.advanceTimeBy(2_000)
            assertNavigation(strings, selectedIndex = 3)

            openSecondary(strings, about)
            assertSecondary(strings, about)
            pressBack()
            composeRule.mainClock.advanceTimeBy(2_000)
            assertNavigation(strings, selectedIndex = 3)
        }
        composeRule.mainClock.autoAdvance = true
    }

    @Test
    fun predictiveBackCanCancelThenReturnToTheSameSettingsTab() {
        val strings = currentStrings()
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { MonoIconApp() }
        }
        tab(strings.moduleSettings).performClick()
        assertNavigation(strings, selectedIndex = 3)
        scrollToSettingsFooter()
        composeRule.mainClock.autoAdvance = false
        openSecondary(strings, about = true)
        assertSecondary(strings, about = true)

        lateinit var backDispatcher: OnBackPressedDispatcher
        composeRule.runOnUiThread {
            val activity = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED).filterIsInstance<ComponentActivity>().single()
            backDispatcher = activity.onBackPressedDispatcher
        }
        fun event(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)
        composeRule.runOnUiThread { backDispatcher.dispatchOnBackStarted(event(0f)) }
        composeRule.runOnUiThread { backDispatcher.dispatchOnBackProgressed(event(0.45f)) }
        composeRule.mainClock.advanceTimeBy(64)
        composeRule.runOnUiThread { backDispatcher.dispatchOnBackCancelled() }
        composeRule.mainClock.advanceTimeBy(2_000)
        assertSecondary(strings, about = true)
        composeRule.onAllNodes(isTab).assertCountEquals(0)

        composeRule.runOnUiThread { backDispatcher.dispatchOnBackStarted(event(0f)) }
        composeRule.runOnUiThread { backDispatcher.dispatchOnBackProgressed(event(0.45f)) }
        composeRule.mainClock.advanceTimeBy(64)
        composeRule.runOnUiThread { backDispatcher.onBackPressed() }
        composeRule.mainClock.advanceTimeBy(2_000)
        assertNavigation(strings, selectedIndex = 3)
        // On a failed assertion keep the clock paused until the rule disposes
        // About; reenabling it in finally would revive the endless frame waiter.
        composeRule.mainClock.autoAdvance = true
    }

    private fun scrollToSettingsFooter() {
        // Scroll while frames can still advance. On HyperOS 3 the experiment card puts
        // the last two rows below the floating navigation bar on a phone-sized window.
        composeRule.onNode(hasTestTag("kernel-page-scroll") and hasAnyAncestor(hasTestTag("main-page-3")))
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        composeRule.waitForIdle()
    }

    private fun openSecondary(strings: AppStrings, about: Boolean) {
        if (about) {
            composeRule.onNodeWithText(strings.about).assertIsDisplayed().performClick()
        } else {
            val sendLog = when (strings.uiLanguage) {
                UiLanguage.CHINESE -> "发送日志"
                UiLanguage.ENGLISH -> "Send logs"
                UiLanguage.JAPANESE -> "ログを送信"
            }
            composeRule.onNodeWithText(sendLog).assertIsDisplayed().performClick()
            // With About's infinite shader animation keeping the clock paused,
            // the overlay needs explicit frames before its log entry exists.
            if (!composeRule.mainClock.autoAdvance) composeRule.mainClock.advanceTimeBy(2_000)
            composeRule.onNodeWithText(strings.logsTitle).assertIsDisplayed().performClick()
        }
        if (!composeRule.mainClock.autoAdvance) composeRule.mainClock.advanceTimeBy(2_000)
    }

    private fun assertSecondary(strings: AppStrings, about: Boolean) {
        composeRule.waitForIdle()
        if (about) composeRule.onNodeWithTag("about-page").assertIsDisplayed()
        else composeRule.onNodeWithText(strings.logsExport).assertIsDisplayed()
    }

    /** Check the actual moving pages, independently of their labels and card contents. */
    private fun exercisePageTransitionDirections(direction: LayoutDirection) {
        val strings = currentStrings()
        val labels = labels(strings)
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) { MonoIconApp() }
        }
        val settledX = labels.indices.map { index ->
            tab(labels[index]).performClick()
            composeRule.waitForIdle()
            pageX(index)
        }
        tab(strings.overview).performClick()
        assertNavigation(strings, selectedIndex = 0)
        composeRule.mainClock.autoAdvance = false
        try {
            listOf(0 to 1, 1 to 2, 2 to 3, 3 to 2, 2 to 1, 1 to 0).forEach { (from, to) ->
                val navigationSign = if (to > from) 1f else -1f
                val layoutSign = if (direction == LayoutDirection.Ltr) 1f else -1f
                val enteringSide = navigationSign * layoutSign
                tab(labels[to]).performClick()
                composeRule.mainClock.advanceTimeBy(64)
                composeRule.waitForIdle()
                val outgoingX = pageX(from)
                val incomingX = pageX(to)
                assertTrue("Outgoing page $from moves opposite to entry for $direction", (outgoingX - settledX[from]) * enteringSide < -1f)
                assertTrue("Incoming page $to enters from the navigation side for $direction", (incomingX - settledX[to]) * enteringSide > 1f)

                composeRule.mainClock.advanceTimeBy(48)
                composeRule.waitForIdle()
                assertTrue("Outgoing page $from continues moving for $direction", (pageX(from) - outgoingX) * enteringSide < -1f)
                assertTrue("Incoming page $to continues moving for $direction", (pageX(to) - incomingX) * enteringSide < -1f)
                composeRule.mainClock.advanceTimeBy(2_000)
                assertNavigation(strings, selectedIndex = to)
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    private fun pageX(index: Int): Float = composeRule.onNodeWithTag("main-page-$index").fetchSemanticsNode().positionInRoot.x

    @Test
    fun liquidBarLightLtrMaintainsNavigationAcrossTouchAndKeyboard() = exerciseLiquidNavigation(false, LayoutDirection.Ltr)

    @Test
    fun liquidBarDarkLtrMaintainsNavigationAcrossTouchAndKeyboard() = exerciseLiquidNavigation(true, LayoutDirection.Ltr)

    @Test
    fun liquidBarLightRtlMaintainsNavigationAcrossTouchAndKeyboard() = exerciseLiquidNavigation(false, LayoutDirection.Rtl)

    @Test
    fun liquidBarDarkRtlMaintainsNavigationAcrossTouchAndKeyboard() = exerciseLiquidNavigation(true, LayoutDirection.Rtl)

    /** Local theme/direction overrides leave the device and module preferences unchanged. */
    private fun exerciseLiquidNavigation(darkTheme: Boolean, direction: LayoutDirection) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val strings = currentStrings()
        val configuration = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (darkTheme) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalConfiguration provides configuration, LocalLayoutDirection provides direction) { MonoIconApp() }
        }
        assertNavigation(strings, selectedIndex = 0)
        val centers = labels(strings).map { tab(it).fetchSemanticsNode().boundsInRoot.center.x }
        centers.zipWithNext().forEach { (first, second) ->
            assertTrue("Tab placement follows $direction", if (direction == LayoutDirection.Ltr) first < second else first > second)
        }
        tab(strings.iconStyle).performTouchInput { click() }
        assertNavigation(strings, selectedIndex = 1)
        longPressDrag(strings.iconStyle, strings.moduleSettings, false) { assertNavigation(strings, 1) }
        assertNavigation(strings, selectedIndex = 3)
        longPressDrag(strings.moduleSettings, strings.overview, true) { assertNavigation(strings, 3) }
        assertNavigation(strings, selectedIndex = 3)
        tab(strings.runtimeDiagnostics).performTouchInput { click() }
        assertNavigation(strings, selectedIndex = 2)
        activateWithKey(strings.iconStyle, Key.Enter)
        assertNavigation(strings, selectedIndex = 1)
        activateWithKey(strings.moduleSettings, Key.Spacebar)
        assertNavigation(strings, selectedIndex = 3)
        activateWithKey(strings.overview, Key.Enter)
        assertNavigation(strings, selectedIndex = 0)
    }

    private fun longPressDrag(fromLabel: String, toLabel: String, cancelGesture: Boolean, assertWhileHeld: () -> Unit) {
        val root = composeRule.onRoot()
        val rootOrigin = root.fetchSemanticsNode().boundsInRoot.topLeft
        val from = tab(fromLabel).fetchSemanticsNode().boundsInRoot.center - rootOrigin
        val to = tab(toLabel).fetchSemanticsNode().boundsInRoot.center - rootOrigin
        root.performTouchInput { down(from) }
        try {
            composeRule.mainClock.advanceTimeBy(650)
            composeRule.waitForIdle()
            assertWhileHeld()
            for (step in 1..6) {
                val position: Offset = from + (to - from) * (step / 6f)
                root.performTouchInput { moveTo(position, delayMillis = 32) }
                composeRule.mainClock.advanceTimeBy(32)
                composeRule.waitForIdle()
            }
            assertWhileHeld()
        } finally {
            root.performTouchInput { if (cancelGesture) cancel() else up() }
        }
        composeRule.waitForIdle()
    }

    private fun activateWithKey(label: String, key: Key) {
        tab(label).performSemanticsAction(SemanticsActions.RequestFocus)
        tab(label).assertIsFocused().performKeyInput { pressKey(key) }
    }

    private fun assertNavigation(strings: AppStrings, selectedIndex: Int) {
        composeRule.waitForIdle()
        composeRule.onAllNodes(isTab).assertCountEquals(4)
        labels(strings).forEachIndexed { index, label ->
            val node = tab(label).assertIsDisplayed().assertHasClickAction()
            if (index == selectedIndex) node.assertIsSelected() else node.assertIsNotSelected()
            val page = composeRule.onNodeWithTag("main-page-$index")
            // The pager keeps neighbors alive; offscreen pages are not removed.
            if (index == selectedIndex) page.assertIsDisplayed() else page.assertIsNotDisplayed()
        }
    }

    private val hiddenFromAccessibility = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)
    private val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
        hasAnyAncestor(hasTestTag("main-navigation")) and
        !hiddenFromAccessibility and !hasAnyAncestor(hiddenFromAccessibility)
    private fun tab(label: String) = composeRule.onNode(isTab and hasText(label))
    private fun labels(strings: AppStrings) = listOf(strings.overview, strings.iconStyle, strings.runtimeDiagnostics, strings.moduleSettings)

    private fun currentStrings(): AppStrings {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return stringsFor(
            AppLanguage.fromId(ConfigManager.getLanguageFromUi()),
            systemPrefersChinese(context),
            systemPrefersJapanese(context),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun uiState() = uiField("mutableState").get(null) as MutableStateFlow<UiSettings>

    private fun uiField(name: String) = UiPreferences::class.java.getDeclaredField(name).apply { isAccessible = true }

    private fun updateField(name: String) = AppUpdateChecker::class.java.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun updateState() = updateField("mutableState").get(null) as MutableStateFlow<UpdateState>

    @Test
    fun variantIdsMapToPaletteStyles() {
        assertEquals(ThemePaletteStyle.TonalSpot, paletteStyleForVariant("tonal_spot"))
        assertEquals(ThemePaletteStyle.Neutral, paletteStyleForVariant("neutral"))
        assertEquals(ThemePaletteStyle.Vibrant, paletteStyleForVariant("vibrant"))
        assertEquals(ThemePaletteStyle.Expressive, paletteStyleForVariant("expressive"))
        assertEquals(ThemePaletteStyle.Fidelity, paletteStyleForVariant("fidelity"))
        assertEquals(ThemePaletteStyle.Content, paletteStyleForVariant("content"))
        assertEquals(ThemePaletteStyle.Rainbow, paletteStyleForVariant("rainbow"))
        assertEquals(ThemePaletteStyle.FruitSalad, paletteStyleForVariant("fruit_salad"))
        assertEquals(ThemePaletteStyle.Monochrome, paletteStyleForVariant("monochrome"))
        assertEquals(ThemePaletteStyle.TonalSpot, paletteStyleForVariant(null))
        assertEquals(ThemePaletteStyle.TonalSpot, paletteStyleForVariant("nonsense"))
    }
}
