package com.jerrey.monoicon

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot
import com.jerrey.monoicon.theme.wallpaper.WallpaperStatus
import com.jerrey.monoicon.ui.screens.LawniconsApp
import com.jerrey.monoicon.ui.AppLanguage
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.MonoIconApp
import com.jerrey.monoicon.ui.screens.IconStyleScreen
import com.jerrey.monoicon.ui.screens.KernelPage
import com.jerrey.monoicon.ui.screens.LawniconsAppsScreen
import com.jerrey.monoicon.ui.screens.WallpaperColorSourceScreen
import com.jerrey.monoicon.ui.settings.UiPreferences
import com.jerrey.monoicon.ui.settings.UiSettings
import com.jerrey.monoicon.ui.settings.AppUpdateChecker
import com.jerrey.monoicon.ui.settings.UpdateState
import com.jerrey.monoicon.ui.stringsFor
import com.jerrey.monoicon.ui.theme.MonoIconTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/** App source and colour choices must persist without changing navigation. */
@RunWith(AndroidJUnit4::class)
class IconStylePreferencesComposeTest {
    private val strings = stringsFor(AppLanguage.ENGLISH, false)

    @get:Rule(order = 0)
    val isolatedSettings = object : ExternalResource() {
        private val savedConfig = mutableMapOf<String, Any?>()
        private var savedListeners = emptySet<(String?) -> Unit>()
        private var savedUiPreferences: SharedPreferences? = null
        private lateinit var savedUiSettings: UiSettings
        private var savedUpdateChecked = false
        private lateinit var savedUpdateState: UpdateState

        override fun before() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            savedListeners = configListeners().toSet()
            configListeners().clear()
            val local = context.getSharedPreferences("icon_style_compose_test", Context.MODE_PRIVATE)
            local.edit().clear().putString("ui_language", "en").commit()
            for (name in listOf("fallbackPrefs", "uiRemotePrefs", "remotePrefsProvider")) {
                savedConfig[name] = configField(name).get(null)
                configField(name).set(null, if (name == "fallbackPrefs") local else null)
            }
            savedConfig["service"] = serviceState().value
            serviceState().value = null
            UiPreferences.init(context)
            savedUiPreferences = uiField("preferences").get(null) as SharedPreferences?
            savedUiSettings = uiState().value
            val ui = context.getSharedPreferences("icon_style_manager_compose_test", Context.MODE_PRIVATE)
            ui.edit().clear().commit()
            uiField("preferences").set(null, ui)
            uiState().value = UiSettings()
            savedUpdateChecked = updateField("checkedThisSession").getBoolean(null)
            savedUpdateState = updateState().value
            updateField("checkedThisSession").setBoolean(null, true)
            updateState().value = UpdateState()
        }

        override fun after() {
            // The Compose rule has disposed all listeners before this runs.
            savedConfig.forEach { (name, value) ->
                if (name == "service") serviceState().value = value else configField(name).set(null, value)
            }
            configListeners().addAll(savedListeners)
            uiField("preferences").set(null, savedUiPreferences)
            uiState().value = savedUiSettings
            updateField("checkedThisSession").setBoolean(null, savedUpdateChecked)
            updateState().value = savedUpdateState
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun appSettingsEntryIsAlwaysAvailableAndReturnsToTheStyleTab() {
        ConfigManager.setDefaultIconSourceChain(IconSourceChain.DEFAULT.withEnabled(IconSource.LAWNICONS, false))
        composeRule.setContent { MonoIconApp() }
        val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        composeRule.onNode(tabRole and androidx.compose.ui.test.hasText(strings.iconStyle)).performClick()
        composeRule.revealStyleRow("open-app-icon-settings").performClick()
        composeRule.onNodeWithTag("app-icon-settings-page").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(strings.back).performClick()
        composeRule.onNode(tabRole and androidx.compose.ui.test.hasText(strings.iconStyle)).assertIsDisplayed()
        composeRule.revealStyleRow("open-app-icon-settings").performClick()
        pressBack()
        composeRule.onNode(tabRole and androidx.compose.ui.test.hasText(strings.iconStyle)).assertIsDisplayed()
    }

    @Test
    fun wallpaperColorSourceOpensItsOwnPageFromIconStyle() {
        composeRule.setContent { MonoIconApp() }
        val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        composeRule.onNode(tabRole and hasText(strings.iconStyle)).performClick()
        composeRule.revealStyleRow("open-wallpaper-color-source").performClick()
        composeRule.onNodeWithTag("wallpaper-color-source-page").assertIsDisplayed()
        composeRule.onNodeWithText("Wallpaper preview").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(strings.back).performClick()
        composeRule.onNodeWithTag("open-wallpaper-color-source").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun wallpaperColorSourceSelectsOneModeAndPreviewsItsSeedColors() {
        val originalMode = ConfigManager.wallpaperColorMode.value
        val wallpaper = mutableStateOf(WallpaperSnapshot(
            bitmap = Bitmap.createBitmap(20, 40, Bitmap.Config.ARGB_8888),
            systemColor = 0xFF123456.toInt(),
            status = WallpaperStatus.READY,
            rootColor = 0xFFABCDEF.toInt(),
            systemSecondaryColors = listOf(0xFF52789A.toInt()),
            rootSecondaryColors = listOf(0xFFFEDCBA.toInt()),
            systemColorsResolved = true,
        ))
        fun option(mode: WallpaperColorMode) = composeRule.onNodeWithTag("wallpaper-color-mode-${mode.id}")
        fun assertColors(first: String, second: String) {
            composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(0)
            composeRule.onNodeWithTag("wallpaper-seed-preview").assert(hasAnyDescendant(hasText(first)))
            composeRule.onNodeWithTag("wallpaper-seed-preview").assert(hasAnyDescendant(hasText(second)))
        }

        try {
            ConfigManager.setWallpaperColorMode(WallpaperColorMode.SYSTEM_ONLY)
            composeRule.setContent {
                MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                    CompositionLocalProvider(LocalStrings provides strings) {
                        WallpaperColorSourceScreen(onBack = {}, wallpaperSnapshot = wallpaper.value)
                    }
                }
            }
            composeRule.onNodeWithTag("wallpaper-color-source-image").assertIsDisplayed()
            composeRule.onNodeWithTag("icon-style-preview").assertDoesNotExist()

            WallpaperColorMode.entries.forEach { mode ->
                option(mode).performScrollTo().performClick()
                composeRule.runOnIdle { assertEquals(mode, ConfigManager.wallpaperColorMode.value) }
                WallpaperColorMode.entries.forEach { candidate ->
                    option(candidate).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, candidate == mode))
                }
                if (mode == WallpaperColorMode.ROOT_ONLY) assertColors("#ABCDEF", "#FEDCBA")
                else assertColors("#123456", "#52789A")
            }

            option(WallpaperColorMode.SYSTEM_FIRST).performScrollTo().performClick()
            composeRule.runOnUiThread { wallpaper.value = wallpaper.value.copy(systemColor = null) }
            assertColors("#ABCDEF", "#FEDCBA")
        } finally {
            ConfigManager.setWallpaperColorMode(originalMode)
        }
    }

    @Test
    fun draggingAcrossMultipleRowsReordersDefaultSourcesAndKeepsTheirSwitchesIndependent() {
        ConfigManager.setDefaultIconSourceChain(IconSourceChain.DEFAULT)
        showStyleScreen()
        val perfectIcons = IconSource.PERFECT_ICONS
        defaultSourceControl(perfectIcons, "toggle").performScrollTo().assertIsOn()
            .performTouchInput { click(Offset(right - 36.dp.toPx(), center.y)) }.assertIsOff()
        val handle = defaultSourceControl(perfectIcons, "reorder").performScrollTo()
        val lastHandle = defaultSourceControl(IconSource.GENERATED, "reorder").performScrollTo()
        val fromY = handle.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y
        val destination = lastHandle.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val toY = destination.center.y + destination.height / 4f
        handle.performTouchInput {
            swipe(start = center, end = center + Offset(0f, toY - fromY), durationMillis = 600L)
        }

        val order = listOf(IconSource.NATIVE, IconSource.LAWNICONS, IconSource.GENERATED, perfectIcons)
        assertDefaultSourceOrder(order)
        var expected = IconSourceChain(order, IconSource.entries.toSet() - perfectIcons)
        composeRule.runOnIdle { assertEquals(expected, ConfigManager.getDefaultIconSourceChainFromUi()) }
        defaultSourceControl(perfectIcons, "toggle").assertIsOff()

        for (source in expected.enabledInOrder) {
            defaultSourceControl(source, "toggle").performScrollTo().assertIsOn().performClick().assertIsOff()
            expected = expected.withEnabled(source, false)
            composeRule.runOnIdle { assertEquals(expected, ConfigManager.getDefaultIconSourceChainFromUi()) }
        }
        val originalIconHint = composeRule.onNodeWithText("All sources are off. The original app icon is used.")
        originalIconHint.performScrollTo().assertIsDisplayed()
        for (source in IconSource.entries) {
            defaultSourceControl(source, "toggle").performScrollTo().assertIsOff().performClick().assertIsOn()
            expected = expected.withEnabled(source, true)
            composeRule.runOnIdle { assertEquals(expected, ConfigManager.getDefaultIconSourceChainFromUi()) }
        }
        originalIconHint.assertDoesNotExist()
        assertDefaultSourceOrder(order)
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun reorderHandlesOfferAccessibleMovesAtBothEndsOnANarrowScreen() {
        ConfigManager.setDefaultIconSourceChain(IconSourceChain.DEFAULT)
        showStyleScreen(modifier = Modifier.width(320.dp))
        val firstHandle = defaultSourceControl(IconSource.NATIVE, "reorder").performScrollTo().assertIsDisplayed()
            .assert(hasContentDescription("Reorder App native"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Position 1 of 4"))
        val moveDown = "Move App native down"
        assertEquals(listOf(moveDown), firstHandle.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label })
        firstHandle.performCustomAccessibilityActionWithLabel(moveDown)
        firstHandle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Position 2 of 4"))

        val lastHandle = defaultSourceControl(IconSource.GENERATED, "reorder").performScrollTo().assertIsDisplayed()
        val moveUp = "Move MonoIcon generated up"
        assertEquals(listOf(moveUp), lastHandle.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label })
        lastHandle.performCustomAccessibilityActionWithLabel(moveUp)

        val order = listOf(IconSource.PERFECT_ICONS, IconSource.NATIVE, IconSource.GENERATED, IconSource.LAWNICONS)
        assertDefaultSourceOrder(order)
        composeRule.runOnIdle { assertEquals(IconSourceChain(order), ConfigManager.getDefaultIconSourceChainFromUi()) }
    }

    @Test
    fun allColourEnginesAreSelectableAndKeepThePaletteVariant() {
        assertEquals("material_2025", ConfigManager.getColorEngineIdFromUi())
        val originalMode = ConfigManager.wallpaperColorMode.value
        try {
            ConfigManager.setWallpaperColorMode(WallpaperColorMode.ROOT_ONLY)
            showStyleScreen()
            composeRule.onNodeWithTag("icon-color-style").performScrollTo().performClick()
            composeRule.onNodeWithText(strings.colorVariants[3]).performClick()

            for ((label, id) in listOf(
                strings.colorEngineMaterial3 to "material_3",
                strings.colorEngineAndroidWallpaper to "android_wallpaper",
                strings.colorEngine2025 to "material_2025",
            )) {
                composeRule.onNodeWithTag("icon-color-engine").performScrollTo().performClick()
                composeRule.onNodeWithText(label).performClick()
                composeRule.runOnIdle {
                    assertEquals(id, ConfigManager.getColorEngineIdFromUi())
                    assertEquals("vibrant", ConfigManager.getVariantIdFromUi())
                }
            }
        } finally {
            ConfigManager.setWallpaperColorMode(originalMode)
        }
    }

    @Test
    fun colourEngineFollowsTheResolvedWallpaperSourceAndRetainsItsChoice() {
        val originalMode = ConfigManager.wallpaperColorMode.value
        val wallpaper = mutableStateOf(WallpaperSnapshot(null, null, WallpaperStatus.LOADING))
        val engine = composeRule.onNodeWithTag("icon-color-engine")

        try {
            ConfigManager.setWallpaperColorMode(WallpaperColorMode.SYSTEM_FIRST)
            showStyleScreen(wallpaper)
            engine.performScrollTo().assertIsNotEnabled().assert(hasText(strings.colorEngineRootRequired))

            composeRule.runOnUiThread {
                wallpaper.value = wallpaper.value.copy(systemColor = 0xFF123456.toInt(), systemColorsResolved = true)
            }
            engine.assertIsNotEnabled()

            composeRule.runOnUiThread {
                wallpaper.value = wallpaper.value.copy(systemColor = null, rootColorLoading = true)
            }
            engine.assertIsEnabled().performClick()
            composeRule.onNodeWithText(strings.colorEngineAndroidWallpaper).performClick()
            composeRule.runOnIdle { assertEquals("android_wallpaper", ConfigManager.getColorEngineIdFromUi()) }

            composeRule.runOnUiThread {
                wallpaper.value = wallpaper.value.copy(rootColor = 0xFFABCDEF.toInt(), rootColorLoading = false)
                ConfigManager.setWallpaperColorMode(WallpaperColorMode.SYSTEM_ONLY)
            }
            engine.assertIsNotEnabled()

            composeRule.runOnUiThread {
                wallpaper.value = WallpaperSnapshot(null, null, WallpaperStatus.LOADING)
                ConfigManager.setWallpaperColorMode(WallpaperColorMode.ROOT_ONLY)
            }
            engine.assertIsEnabled().assert(hasText(strings.colorEngineAndroidWallpaper))
        } finally {
            ConfigManager.setWallpaperColorMode(originalMode)
        }
    }

    @Test
    fun styleTabKeepsItsPreviewAboveTheScrollingSettings() {
        composeRule.setContent { MonoIconApp() }
        composeRule.onNodeWithTag("icon-style-preview").assertDoesNotExist()
        val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        composeRule.onNode(tabRole and androidx.compose.ui.test.hasText(strings.iconStyle)).performClick()
        composeRule.onNodeWithTag("icon-color-style").performScrollTo()
        composeRule.onNodeWithTag("pinned-preview-host").assertIsDisplayed()
        composeRule.onNodeWithTag("icon-style-preview").assertIsDisplayed()
        val preview = composeRule.onNodeWithTag("pinned-preview-host").fetchSemanticsNode().boundsInRoot
        val style = composeRule.onNodeWithTag("icon-color-style").fetchSemanticsNode().boundsInRoot
        assertTrue("Scrolling the settings keeps the preview above them", preview.bottom <= style.top)
    }

    @Test
    fun eachParameterHasItsOwnPageWithLivePreviewAboveTheSlider() {
        // Every example on this page must actually use the adjustable generated mask.
        ConfigManager.setDefaultIconSourceChain(IconSourceChain(enabled = setOf(IconSource.GENERATED)))
        composeRule.setContent { MonoIconApp() }
        val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        composeRule.onNode(tabRole and androidx.compose.ui.test.hasText(strings.iconStyle)).performClick()
        for ((tag, value) in listOf("icon-roundness" to 37, "icon-size" to 62, "icon-border-size" to 24, "artwork-roundness" to 81)) {
            composeRule.revealStyleRow("open-$tag").performClick()
            composeRule.onNodeWithTag("$tag-page").assertIsDisplayed()
            // The style tab also keeps a preview composed behind the detail page.
            val detail = hasAnyAncestor(hasTestTag("$tag-page"))
            val preview = composeRule.onNode(detail and hasTestTag("icon-style-preview"))
            preview.assertIsDisplayed()
            val slider = composeRule.onNodeWithTag(tag).performScrollTo()
            val previewBottom = composeRule.onNode(detail and hasTestTag("pinned-preview-host")).fetchSemanticsNode().boundsInRoot.bottom
            assertTrue("The pinned preview is above the controls", previewBottom <= slider.fetchSemanticsNode().boundsInRoot.top)
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(value.toFloat()) }
            slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo,
                ProgressBarRangeInfo(value.toFloat(), 0f..100f)))
            composeRule.waitUntil(5_000) {
                preview.fetchSemanticsNode()
                    .config[SemanticsProperties.StateDescription].contains(strings.iconBorderSize)
            }
            preview.assert(SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription, strings.iconRoundness + ": ${ConfigManager.getIconRoundnessPercentFromUi()}%, " +
                    strings.iconSize + ": ${ConfigManager.getIconSizePercentFromUi()}%, " +
                    strings.iconBorderSize + ": ${Math.round(ConfigManager.getGeneratedIconBorderRatioFromUi() * 100)}%, " +
                    "Artwork roundness: ${ConfigManager.getGeneratedArtworkRoundnessPercentFromUi()}%"))
            composeRule.onNodeWithContentDescription(strings.back).performClick()
        }
        composeRule.runOnIdle {
            assertEquals(37, ConfigManager.getIconRoundnessPercentFromUi())
            assertEquals(62, ConfigManager.getIconSizePercentFromUi())
            assertEquals(0.24f, ConfigManager.getGeneratedIconBorderRatioFromUi(), 0f)
            assertEquals(81, ConfigManager.getGeneratedArtworkRoundnessPercentFromUi())
        }
    }

    @Test
    fun artworkEndpointsPersistAndFollowingTemporarilyDisablesIndependentControl() {
        ConfigManager.setDefaultIconSourceChain(IconSourceChain(enabled = setOf(IconSource.GENERATED)))
        val parameter = mutableStateOf(com.jerrey.monoicon.ui.screens.IconStyleParameter.ARTWORK_ROUNDNESS)
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    com.jerrey.monoicon.ui.screens.IconStyleParameterScreen(parameter.value, {})
                }
            }
        }
        val artwork = composeRule.onNodeWithTag("artwork-roundness").performScrollTo()
        artwork.performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        composeRule.runOnIdle { assertEquals(0, ConfigManager.getGeneratedArtworkRoundnessPercentFromUi()) }
        artwork.performSemanticsAction(SemanticsActions.SetProgress) { it(100f) }
        composeRule.runOnIdle { assertEquals(100, ConfigManager.getGeneratedArtworkRoundnessPercentFromUi()) }
        composeRule.runOnUiThread { parameter.value = com.jerrey.monoicon.ui.screens.IconStyleParameter.ROUNDNESS }
        composeRule.onNodeWithTag("artwork-follow-icon-roundness").performScrollTo().performClick()
        composeRule.runOnIdle { assertTrue(ConfigManager.getGeneratedArtworkFollowIconRoundnessFromUi()) }
        composeRule.runOnUiThread { parameter.value = com.jerrey.monoicon.ui.screens.IconStyleParameter.ARTWORK_ROUNDNESS }
        composeRule.onNodeWithTag("artwork-roundness").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("Following icon roundness; turn off following to adjust").assertIsDisplayed()
        composeRule.runOnUiThread { ConfigManager.setGeneratedArtworkFollowIconRoundness(false) }
        composeRule.onNodeWithTag("artwork-roundness").assert(SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(100f, 0f..100f, 0)))
        composeRule.runOnIdle { assertEquals(100, ConfigManager.getGeneratedArtworkRoundnessPercentFromUi()) }
    }

    @Test
    fun compactSubpageKeepsThePinnedPreviewAndSliderReachable() {
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    Box(Modifier.fillMaxWidth().height(360.dp)) {
                        com.jerrey.monoicon.ui.screens.IconStyleParameterScreen(
                            com.jerrey.monoicon.ui.screens.IconStyleParameter.SIZE, {})
                    }
                }
            }
        }
        composeRule.onNodeWithTag("icon-size").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(55f) }
        composeRule.onNodeWithTag("pinned-preview-host").assertIsDisplayed()
        composeRule.onNodeWithTag("icon-size").assertIsDisplayed()
        val preview = composeRule.onNodeWithTag("pinned-preview-host").fetchSemanticsNode().boundsInRoot
        val controls = composeRule.onNodeWithTag("kernel-page-scroll").fetchSemanticsNode().boundsInRoot
        assertTrue(preview.height > 0 && controls.height > 0)
        assertTrue(preview.bottom <= controls.top)
        composeRule.runOnIdle { assertEquals(55, ConfigManager.getIconSizePercentFromUi()) }
    }

    @Test
    fun borderEndpointsAndExternalUpdatesRefreshTheSubpage() {
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    com.jerrey.monoicon.ui.screens.IconStyleParameterScreen(
                        com.jerrey.monoicon.ui.screens.IconStyleParameter.BORDER, {})
                }
            }
        }
        val border = composeRule.onNodeWithTag("icon-border-size").performScrollTo()
        border.performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        composeRule.runOnIdle { assertEquals(0f, ConfigManager.getGeneratedIconBorderRatioFromUi(), 0f) }
        border.performSemanticsAction(SemanticsActions.SetProgress) { it(100f) }
        composeRule.runOnIdle { assertEquals(1f, ConfigManager.getGeneratedIconBorderRatioFromUi(), 0f) }
        composeRule.runOnUiThread { ConfigManager.setGeneratedIconBorderRatio(0.43f) }
        border.assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo,
            ProgressBarRangeInfo(43f, 0f..100f)))
    }

    private fun defaultSourceControl(source: IconSource, action: String) =
        composeRule.onNodeWithTag("default-icon-source-${source.id}-$action")

    private fun assertDefaultSourceOrder(expected: List<IconSource>) {
        val positions = IconSource.entries.associateWith { source ->
            composeRule.onNodeWithTag("default-icon-source-${source.id}").fetchSemanticsNode().positionInRoot.y
        }
        assertEquals(expected.size, positions.values.toSet().size)
        assertEquals(expected, IconSource.entries.sortedBy(positions::getValue))
    }

    private fun showStyleScreen(wallpaper: State<WallpaperSnapshot>? = null, modifier: Modifier = Modifier) {
        val variant = mutableStateOf("tonal_spot")
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    KernelPage(title = strings.iconStyle, modifier = modifier) {
                        IconStyleScreen(variant.value, { variant.value = it }, wallpaperSnapshot = wallpaper?.value)
                    }
                }
            }
        }
    }
    private fun configField(name: String) = ConfigManager::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun uiField(name: String) = UiPreferences::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun updateField(name: String) = AppUpdateChecker::class.java.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun configListeners() = configField("configListeners").get(null) as MutableSet<(String?) -> Unit>

    @Suppress("UNCHECKED_CAST")
    private fun serviceState() = configField("mutableServiceState").get(null) as MutableStateFlow<Any?>

    @Suppress("UNCHECKED_CAST")
    private fun uiState() = uiField("mutableState").get(null) as MutableStateFlow<UiSettings>

    @Suppress("UNCHECKED_CAST")
    private fun updateState() = updateField("mutableState").get(null) as MutableStateFlow<UpdateState>
}

/** Scroll past the floating bar as well as the list boundary before a touch click. */
internal fun SemanticsNodeInteractionsProvider.revealStyleRow(tag: String): SemanticsNodeInteraction {
    val row = onNodeWithTag(tag).performScrollTo()
    val barTop = onNodeWithTag("main-navigation").fetchSemanticsNode().boundsInRoot.top
    val overlap = row.fetchSemanticsNode().boundsInRoot.bottom - barTop
    if (overlap > 0f) {
        onNode(hasTestTag("kernel-page-scroll") and hasAnyAncestor(hasTestTag("main-page-1")))
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, overlap) }
    }
    assertTrue("The tap target must clear the floating bar", row.fetchSemanticsNode().boundsInRoot.center.y < barTop)
    return row.assertIsDisplayed()
}
