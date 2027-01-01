package com.jerrey.monoicon

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.test.assertIsSelected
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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.color.dynamic.CustomIconColors
import com.jerrey.monoicon.theme.color.dynamic.IconColorEngineId
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot
import com.jerrey.monoicon.theme.wallpaper.WallpaperStatus
import com.jerrey.monoicon.ui.screens.LawniconsApp
import com.jerrey.monoicon.ui.AppLanguage
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.MonoIconApp
import com.jerrey.monoicon.ui.liquid.LiquidOverlayHost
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
            refreshColors()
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
            refreshColors()
            configListeners().addAll(savedListeners)
            uiField("preferences").set(null, savedUiPreferences)
            uiState().value = savedUiSettings
            updateField("checkedThisSession").setBoolean(null, savedUpdateChecked)
            updateState().value = savedUpdateState
        }

        private fun refreshColors() {
            ConfigManager::class.java.getDeclaredMethod("updateUiWallpaperColorSettings")
                .apply { isAccessible = true }.invoke(ConfigManager)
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

            WallpaperColorMode.entries.filterNot { it == WallpaperColorMode.CUSTOM }.forEach { mode ->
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
    fun customColorWheelPreviewsTheSelectedEngineAndCommitsOnlyOnSave() {
        val originalMode = ConfigManager.wallpaperColorMode.value
        val originalEngine = ConfigManager.getColorEngineIdFromUi()
        val original = ConfigManager.customIconColors.value
        val initial = CustomIconColors(seed = 0xFFFF0000.toInt(), lightForeground = 0xFF123456.toInt())
        val custom = composeRule.onNodeWithTag("wallpaper-color-mode-custom")
        val wheel = composeRule.onNodeWithTag("icon-color-wheel")
        val brightness = composeRule.onNodeWithTag("icon-color-brightness")
        fun hex(rgb: Int) = "#%06X".format(rgb and 0xFFFFFF)
        fun swatch(role: String) = composeRule.onNodeWithTag("custom-$role")
        fun setBrightness(level: Float) {
            brightness.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(level) }
        }
        try {
            ConfigManager.setCustomIconColors(initial)
            ConfigManager.setWallpaperColorMode(WallpaperColorMode.SYSTEM_ONLY)
            ConfigManager.setColorEngineId("material_3")
            ConfigManager.setVariantId("vibrant")
            composeRule.setContent {
                MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                    CompositionLocalProvider(LocalStrings provides strings) {
                        Box(Modifier.width(320.dp)) {
                            LiquidOverlayHost { WallpaperColorSourceScreen(onBack = {}) }
                        }
                    }
                }
            }

            custom.performScrollTo().performClick()
            swatch("seed").assertIsSelected().assert(hasText("#FF0000"))
            wheel.performScrollTo().performTouchInput { swipe(center, Offset(0f, center.y)) }
            swatch("seed").assert(hasText("#00FFFF"))
            composeRule.onNodeWithText("Cancel").performClick()
            composeRule.runOnIdle {
                assertEquals(initial, ConfigManager.customIconColors.value)
                assertEquals(WallpaperColorMode.SYSTEM_ONLY, ConfigManager.wallpaperColorMode.value)
            }

            custom.performScrollTo().performClick()
            swatch("light_foreground").assert(hasText("#123456"))
            wheel.performScrollTo().performTouchInput { click(center) }
            val white = CustomIconColors(seed = 0xFFFFFFFF.toInt())
            for (dark in listOf(false, true)) {
                val mode = if (dark) "dark" else "light"
                val generated = white.resolve(dark, "vibrant", IconColorEngineId.MATERIAL_3)
                swatch("${mode}_foreground").assert(hasText(hex(generated.foreground)))
                swatch("${mode}_background").assert(hasText(hex(generated.background)))
            }
            val overrides = listOf("light_foreground", "light_background", "dark_foreground", "dark_background")
            overrides.forEachIndexed { index, role ->
                swatch(role).performScrollTo().performClick().assertIsSelected()
                wheel.performScrollTo().performTouchInput { click(center) }
                setBrightness(index * 0.2f)
            }
            composeRule.runOnIdle { assertEquals(initial, ConfigManager.customIconColors.value) }
            composeRule.onNodeWithText("Save").performClick()
            custom.assertIsSelected()
            val saved = white.copy(lightForeground = 0xFF000000.toInt(), lightBackground = 0xFF333333.toInt(),
                darkForeground = 0xFF666666.toInt(), darkBackground = 0xFF999999.toInt())
            composeRule.runOnIdle { assertEquals(saved, ConfigManager.customIconColors.value) }

            composeRule.onNodeWithTag("edit-custom-colors").performScrollTo().performClick()
            swatch("seed").assertIsSelected()
            composeRule.onNodeWithText("Cancel").performClick()
            composeRule.onNodeWithTag("preview-custom-dark_foreground").performScrollTo().performClick()
            swatch("dark_foreground").assertIsSelected().assert(hasText("#666666"))
            composeRule.onNodeWithTag("reset-custom-color").performScrollTo().performClick()
            composeRule.onNodeWithText("Save").performClick()
            composeRule.runOnIdle {
                assertEquals(saved.copy(darkForeground = null), ConfigManager.customIconColors.value)
            }
        } finally {
            ConfigManager.setColorEngineId(originalEngine)
            ConfigManager.setCustomIconColors(original)
            ConfigManager.setWallpaperColorMode(originalMode)
        }
    }

    @Test
    fun artworkCutoutPersistsAndFollowsConfigUpdates() {
        showStyleScreen(modifier = Modifier.width(320.dp))
        val picker = composeRule.onNodeWithTag("artwork-cutout-target")
        picker.assertDoesNotExist()
        val toggle = composeRule.onNodeWithTag("artwork-cutout").performScrollTo().assertIsOff()
        toggle.tapArtworkCutout().assertIsOn()
        val wallpaper = composeRule.onNodeWithText("Wallpaper")
        val background = composeRule.onNodeWithText("Icon background")
        picker.performScrollTo().assertIsDisplayed()
        background.assertIsSelected()
        val styles = composeRule.onNodeWithTag("artwork-cutout-style")
        val slider = composeRule.onNodeWithTag("artwork-cutout-transparency")
        val solid = composeRule.onNodeWithText("Solid fill")
        val outline = composeRule.onNodeWithText("Inner outline")
        val translucent = composeRule.onNodeWithText("Translucent")
        styles.performScrollTo().assertIsDisplayed()
        solid.assertIsSelected()
        val positions = listOf(solid, outline, translucent).map { it.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left }
        assertTrue(positions[0] < positions[1] && positions[1] < positions[2])
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
        val notice = composeRule.onNodeWithTag("solid-fill-notice")
        val help = notice.performScrollTo().assertIsDisplayed().fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertTrue(help.text.contains("not a system app"))
        assertTrue(help.text.contains("removable preinstalled utility"))
        assertTrue(help.text.contains("MonoIcon generated the icon"))
        assertTrue(help.text.contains("Results vary by app"))
        val report = help.getLinkAnnotations(0, help.length).single()
        assertEquals("open an issue", help.text.substring(report.start, report.end))
        assertEquals("https://github.com/Jerrey-liang/MonoIcon/issues/new",
            (report.item as androidx.compose.ui.text.LinkAnnotation.Url).url)
        slider.assertDoesNotExist()
        outline.performScrollTo().performClick().assertIsSelected()
        notice.assertDoesNotExist()
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
        slider.assertDoesNotExist()
        translucent.performClick().assertIsSelected()
        slider.performScrollTo().assertIsDisplayed()
        assertEquals(50, ConfigManager.getArtworkCutoutTransparencyFromUi())
        for (percent in listOf(0, 100, 37)) {
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(percent.toFloat()) }
            composeRule.runOnIdle {
                assertEquals(percent, ConfigManager.getArtworkCutoutTransparencyFromUi())
                assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
            }
        }
        solid.performScrollTo().performClick().assertIsSelected()
        slider.assertDoesNotExist()
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
        assertEquals(37, ConfigManager.getArtworkCutoutTransparencyFromUi())
        wallpaper.performScrollTo().performClick().assertIsSelected()
        styles.assertDoesNotExist()
        slider.assertDoesNotExist()
        background.performClick().assertIsSelected()
        solid.assertIsSelected()
        composeRule.runOnIdle { ConfigManager.setArtworkCutout(false) }
        toggle.assertIsOff()
        picker.assertDoesNotExist()
        toggle.performScrollTo().tapArtworkCutout().assertIsOn()
        picker.performScrollTo()
        background.assertIsSelected()
        solid.assertIsSelected()
        translucent.performScrollTo().performClick().assertIsSelected()
        slider.performScrollTo().assertIsDisplayed().assert(SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(37f, 0f..100f)))
        assertEquals(37, ConfigManager.getArtworkCutoutTransparencyFromUi())
        wallpaper.performScrollTo().performClick().assertIsSelected()
        background.performClick().assertIsSelected()
        translucent.assertIsSelected()
        composeRule.runOnIdle { ConfigManager.setArtworkCutoutTarget(ArtworkCutoutTarget.WALLPAPER) }
        wallpaper.assertIsSelected()
    }

    @Test
    fun draggingTransparencyPreviewsWithoutWritingUntilRelease() {
        ConfigManager.setArtworkCutout(true)
        ConfigManager.setArtworkCutoutTarget(ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT)
        var draft: Int? = null
        showStyleScreen(Modifier.width(320.dp)) { draft = it }
        val slider = composeRule.onNodeWithTag("artwork-cutout-transparency").performScrollTo().assertIsDisplayed()
        slider.performTouchInput {
            down(center)
            moveTo(Offset(right * 0.65f, center.y))
            moveTo(Offset(right * 0.82f, center.y))
        }
        val preview = composeRule.runOnIdle {
            assertEquals(50, ConfigManager.getArtworkCutoutTransparencyFromUi())
            requireNotNull(draft).also { assertTrue(it in 65..99) }
        }
        slider.performTouchInput { up() }
        composeRule.runOnIdle {
            assertEquals(null, draft)
            assertEquals(preview, ConfigManager.getArtworkCutoutTransparencyFromUi())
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
        val lastHandle = defaultSourceControl(IconSource.LAWNICONS, "reorder").performScrollTo()
        val fromY = handle.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y
        val destination = lastHandle.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val toY = destination.center.y + destination.height / 4f
        handle.performTouchInput {
            swipe(start = center, end = center + Offset(0f, toY - fromY), durationMillis = 600L)
        }

        val order = listOf(IconSource.HYPER_OS, IconSource.NATIVE, IconSource.GENERATED, IconSource.LAWNICONS, perfectIcons)
        assertDefaultSourceOrder(order)
        var expected = IconSourceChain(order, IconSourceChain.DEFAULT.enabled - perfectIcons)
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
        val firstHandle = defaultSourceControl(IconSource.HYPER_OS, "reorder").performScrollTo().assertIsDisplayed()
            .assert(hasContentDescription("Reorder HyperOS stock icon"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Position 1 of 5"))
        val moveDown = "Move HyperOS stock icon down"
        assertEquals(listOf(moveDown), firstHandle.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label })
        firstHandle.performCustomAccessibilityActionWithLabel(moveDown)
        firstHandle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Position 2 of 5"))

        val lastHandle = defaultSourceControl(IconSource.LAWNICONS, "reorder").performScrollTo().assertIsDisplayed()
        val moveUp = "Move Lawnicons 3 up"
        assertEquals(listOf(moveUp), lastHandle.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label })
        lastHandle.performCustomAccessibilityActionWithLabel(moveUp)

        val order = listOf(IconSource.NATIVE, IconSource.HYPER_OS, IconSource.PERFECT_ICONS, IconSource.LAWNICONS, IconSource.GENERATED)
        assertDefaultSourceOrder(order)
        composeRule.runOnIdle { assertEquals(IconSourceChain(order, IconSourceChain.DEFAULT.enabled), ConfigManager.getDefaultIconSourceChainFromUi()) }
    }

    @Test
    fun sourceGroupsHaveIndependentOrdersSwitchesAndEmptyStates() {
        showStyleScreen(modifier = Modifier.width(320.dp))
        val other = composeRule.onNodeWithText("Other apps")
        val mainland = composeRule.onNodeWithText("Mainland China")
        other.assertIsSelected()
        assertDefaultSourceOrder(listOf(IconSource.HYPER_OS, IconSource.NATIVE, IconSource.PERFECT_ICONS,
            IconSource.GENERATED, IconSource.LAWNICONS))
        defaultSourceControl(IconSource.LAWNICONS, "toggle").assertIsOff()
        mainland.performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
        defaultSourceControl(IconSource.LAWNICONS, "toggle").assertDoesNotExist()
        val order = listOf(IconSource.PERFECT_ICONS, IconSource.HYPER_OS, IconSource.NATIVE,
            IconSource.GENERATED, IconSource.LAWNICONS)
        assertSourceOrder(order, "mainland")
        fun control(source: IconSource, action: String) =
            composeRule.onNodeWithTag("mainland-icon-source-${source.id}-$action")
        control(IconSource.LAWNICONS, "toggle").performScrollTo().assertIsOff().performClick().assertIsOn()
        val handle = control(IconSource.PERFECT_ICONS, "reorder").performScrollTo()
        val next = control(IconSource.HYPER_OS, "reorder").performScrollTo()
        val rowDistance = next.fetchSemanticsNode().boundsInRoot.center.y - handle.fetchSemanticsNode().boundsInRoot.center.y
        handle.assert(hasContentDescription("Reorder Perfect Icons"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Position 1 of 5"))
            .performTouchInput { swipe(center, center + Offset(0f, rowDistance), durationMillis = 600L) }
        val edited = IconSourceChain.MAINLAND_DEFAULT.move(IconSource.PERFECT_ICONS, 1)
            .withEnabled(IconSource.LAWNICONS, true)
        assertSourceOrder(edited.order, "mainland")
        other.performScrollTo().performClick().assertIsSelected()
        defaultSourceControl(IconSource.LAWNICONS, "toggle").assertIsOff()
        composeRule.runOnIdle {
            assertEquals(edited, ConfigManager.getMainlandIconSourceChainFromUi())
            assertEquals(IconSourceChain.DEFAULT, ConfigManager.getDefaultIconSourceChainFromUi())
            ConfigManager.setMainlandIconSourceChain(IconSourceChain(edited.order, emptySet()))
        }
        val empty = composeRule.onNodeWithText("All sources are off. The original app icon is used.")
        empty.assertDoesNotExist()
        mainland.performScrollTo().performClick()
        empty.performScrollTo().assertIsDisplayed()
        assertSourceOrder(edited.order, "mainland")
        control(IconSource.LAWNICONS, "toggle").assertIsOff()
        other.performScrollTo().performClick()
        empty.assertDoesNotExist()
    }

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun gamesStartWithLawniconsAndRetainTheirOwnSwitchesAndOrder() {
        showStyleScreen(modifier = Modifier.width(320.dp))
        val games = composeRule.onNodeWithText("Games")
        games.performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
        val order = listOf(IconSource.LAWNICONS, IconSource.PERFECT_ICONS, IconSource.HYPER_OS,
            IconSource.NATIVE, IconSource.GENERATED)
        assertSourceOrder(order, "game")
        fun gameControl(source: IconSource, action: String) =
            composeRule.onNodeWithTag("game-icon-source-${source.id}-$action")
        for (source in order) gameControl(source, "toggle").assertIsOn()
        gameControl(IconSource.LAWNICONS, "toggle").performScrollTo().performClick().assertIsOff()
        gameControl(IconSource.LAWNICONS, "reorder").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Position 1 of 5"))
            .performCustomAccessibilityActionWithLabel("Move Lawnicons 3 down")
        val edited = IconSourceChain.GAME_DEFAULT.withEnabled(IconSource.LAWNICONS, false)
            .move(IconSource.LAWNICONS, 1)
        assertSourceOrder(edited.order, "game")
        composeRule.onNodeWithText("Mainland China").performScrollTo().performClick()
        gameControl(IconSource.LAWNICONS, "toggle").assertDoesNotExist()
        assertSourceOrder(IconSourceChain.MAINLAND_DEFAULT.order, "mainland")
        composeRule.onNodeWithText("Other apps").performScrollTo().performClick()
        assertDefaultSourceOrder(IconSourceChain.DEFAULT.order)
        games.performScrollTo().performClick()
        assertSourceOrder(edited.order, "game")
        gameControl(IconSource.LAWNICONS, "toggle").assertIsOff()
        composeRule.runOnIdle {
            assertEquals(edited, ConfigManager.getGameIconSourceChainFromUi())
            assertEquals(IconSourceChain.DEFAULT, ConfigManager.getDefaultIconSourceChainFromUi())
            assertEquals(IconSourceChain.MAINLAND_DEFAULT, ConfigManager.getMainlandIconSourceChainFromUi())
            ConfigManager.setGameIconSourceChain(IconSourceChain(edited.order, emptySet()))
        }
        val empty = composeRule.onNodeWithText("All sources are off. The original app icon is used.")
        empty.performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Other apps").performScrollTo().performClick()
        empty.assertDoesNotExist()
    }

    @Test
    fun sourceGroupsRemainReadableAndSelectableInAllLanguagesAtLargeFontScale() {
        val language = mutableStateOf(AppLanguage.ENGLISH)
        composeRule.setContent {
            val localized = stringsFor(language.value, false)
            MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(
                    LocalStrings provides localized,
                    LocalDensity provides Density(LocalDensity.current.density, 1.5f),
                ) {
                    KernelPage(title = localized.iconStyle, modifier = Modifier.width(320.dp)) {
                        IconStyleScreen("tonal_spot", {})
                    }
                }
            }
        }
        for ((locale, groups) in listOf(
            AppLanguage.ENGLISH to listOf("Mainland China", "Games", "Other apps"),
            AppLanguage.CHINESE to listOf("中国大陆应用", "游戏", "其他应用"),
            AppLanguage.JAPANESE to listOf("中国本土のアプリ", "ゲーム", "その他のアプリ"),
        )) {
            composeRule.runOnIdle { language.value = locale }
            for (group in groups) {
                composeRule.onNodeWithText(group).performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
                val layouts = mutableListOf<TextLayoutResult>()
                composeRule.onNodeWithText(group, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertTrue("Missing text layout for $group", layouts.isNotEmpty())
                for (layout in layouts) {
                    assertTrue(
                        "$group overflow at ${layout.layoutInput.style.fontSize} in ${layout.size}, " +
                            "${layout.lineCount} lines, width=${layout.didOverflowWidth}, height=${layout.didOverflowHeight}",
                        !layout.hasVisualOverflow,
                    )
                }
            }
        }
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
    fun colourEngineRemainsSelectableAcrossWallpaperModes() {
        val originalMode = ConfigManager.wallpaperColorMode.value
        try {
            ConfigManager.setWallpaperColorMode(WallpaperColorMode.SYSTEM_ONLY)
            showStyleScreen()
            val engine = composeRule.onNodeWithTag("icon-color-engine")
            engine.performScrollTo().assertIsEnabled().performClick()
            composeRule.onNodeWithText(strings.colorEngineMaterial3).performClick()
            for (mode in WallpaperColorMode.entries) {
                composeRule.runOnUiThread { ConfigManager.setWallpaperColorMode(mode) }
                engine.performScrollTo().assertIsEnabled().assert(hasText(strings.colorEngineMaterial3))
                composeRule.runOnIdle { assertEquals("material_3", ConfigManager.getColorEngineIdFromUi()) }
            }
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
        ConfigManager.setMainlandIconSourceChain(IconSourceChain(enabled = setOf(IconSource.GENERATED)))
        ConfigManager.setGameIconSourceChain(IconSourceChain(enabled = setOf(IconSource.GENERATED)))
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
        ConfigManager.setMainlandIconSourceChain(IconSourceChain(enabled = setOf(IconSource.GENERATED)))
        ConfigManager.setGameIconSourceChain(IconSourceChain(enabled = setOf(IconSource.GENERATED)))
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

    private fun assertDefaultSourceOrder(expected: List<IconSource>) = assertSourceOrder(expected, "default")

    private fun assertSourceOrder(expected: List<IconSource>, group: String) {
        val positions = IconSource.entries.associateWith { source ->
            composeRule.onNodeWithTag("$group-icon-source-${source.id}").fetchSemanticsNode().positionInRoot.y
        }
        assertEquals(expected.size, positions.values.toSet().size)
        assertEquals(expected, IconSource.entries.sortedBy(positions::getValue))
    }

    private fun showStyleScreen(modifier: Modifier = Modifier, onPreview: (Int?) -> Unit = {}) {
        val variant = mutableStateOf("tonal_spot")
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    KernelPage(title = strings.iconStyle, modifier = modifier) {
                        IconStyleScreen(variant.value, { variant.value = it }, onCutoutPreview = onPreview)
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

internal fun SemanticsNodeInteraction.tapArtworkCutout(): SemanticsNodeInteraction {
    val row = assertIsDisplayed().fetchSemanticsNode()
    assertEquals("Cutout row fits the available width", row.size.width.toFloat(), row.boundsInRoot.width, 1f)
    assertEquals("Cutout row scrolls fully into view", row.size.height.toFloat(), row.boundsInRoot.height, 1f)
    return performTouchInput { click(Offset(right - 36.dp.toPx(), center.y)) }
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
