package com.jerrey.monoicon

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.config.AppIconOverrides
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.ui.AppLanguage
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.screens.LawniconsApp
import com.jerrey.monoicon.ui.screens.LawniconsAppsScreen
import com.jerrey.monoicon.ui.screens.AppIconSettingsScreen
import com.jerrey.monoicon.ui.screens.IconStyleExample
import com.jerrey.monoicon.ui.screens.supportsSource
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.ui.settings.UiPreferences
import com.jerrey.monoicon.ui.settings.UiSettings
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
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class PerAppIconSettingsComposeTest {
    private val strings = stringsFor(AppLanguage.ENGLISH, false)
    private val first = LawniconsApp("com.example.alpha", "Alpha 相机", "com.example.alpha/.MainActivity", true, false, true)
    private val second = LawniconsApp("com.example.beta", "Beta", "com.example.beta/.MainActivity", false, true)

    private val generatedOnly = IconSourceChain(IconSource.entries, setOf(IconSource.GENERATED))
    private val nativeThenGenerated = generatedOnly.withEnabled(IconSource.NATIVE, true)
    private val lawniconsFirst = nativeThenGenerated.withEnabled(IconSource.LAWNICONS, true).move(IconSource.LAWNICONS, -2)

    @get:Rule(order = 0)
    val isolatedSettings = object : ExternalResource() {
        private val savedConfig = mutableMapOf<String, Any?>()
        private var savedListeners = emptySet<(String?) -> Unit>()
        private var savedUiPreferences: SharedPreferences? = null
        private lateinit var savedUiSettings: UiSettings

        override fun before() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            savedListeners = configListeners().toSet()
            configListeners().clear()
            val local = context.getSharedPreferences("per_app_icon_compose_test", Context.MODE_PRIVATE)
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
            val ui = context.getSharedPreferences("per_app_icon_manager_compose_test", Context.MODE_PRIVATE)
            ui.edit().clear().commit()
            uiField("preferences").set(null, ui)
            uiState().value = UiSettings()
        }

        override fun after() {
            savedConfig.forEach { (name, value) ->
                if (name == "service") serviceState().value = value else configField(name).set(null, value)
            }
            configListeners().addAll(savedListeners)
            uiField("preferences").set(null, savedUiPreferences)
            uiState().value = savedUiSettings
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private fun showApps(
        load: suspend (Context) -> List<LawniconsApp> = { listOf(first, second) },
        loadOriginal: suspend (Context, LawniconsApp) -> Bitmap? = { _, _ -> null },
        onOpenApp: (LawniconsApp) -> Unit = {},
        compact: Boolean = false,
    ) {
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    Box(if (compact) Modifier.fillMaxWidth().height(300.dp) else Modifier) {
                        LawniconsAppsScreen(onBack = {}, loadApps = load, loadOriginalIcon = loadOriginal,
                            onOpenApp = onOpenApp)
                    }
                }
            }
        }
    }

    private fun showDetail(
        app: LawniconsApp = first,
        rendered: MutableList<EffectiveIconStyle> = CopyOnWriteArrayList(),
        loaded: MutableList<IconSourceChain> = CopyOnWriteArrayList(),
        modifier: Modifier = Modifier,
        loadResources: suspend (Context, LawniconsApp) -> LawniconsApp = { _, value -> value },
        actualSource: (suspend (LawniconsApp, IconSourceChain) -> Int?)? = null,
        nonSystemApp: Boolean = true,
        renderFailure: (() -> Boolean)? = null,
        onArtworkLoaded: (IconArtwork?) -> Unit = {},
    ) {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        var selectedChain = IconSourceChain.DEFAULT
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    Box(modifier) {
                        AppIconSettingsScreen(
                            app = app,
                            onBack = {},
                            loadAppResources = loadResources,
                            loadExample = { _, selectedApp, chain, artwork ->
                                selectedChain = chain
                                loaded += chain
                                onArtworkLoaded(artwork)
                                val source = if (artwork == IconArtwork.HYPER_OS) MaskStrategy.SOURCE_HYPER_OS
                                else if (artwork == IconArtwork.APK) MaskStrategy.SOURCE_AOSP_LEGACY
                                else if (actualSource != null) actualSource(selectedApp, chain)
                                else chain.enabledInOrder.firstNotNullOfOrNull {
                                    when (it) {
                                        IconSource.HYPER_OS -> MaskStrategy.SOURCE_HYPER_OS.takeIf { selectedApp.hasHyperOsArtwork }
                                        IconSource.NATIVE -> MaskStrategy.SOURCE_NATIVE.takeIf { selectedApp.hasNativeMonochrome }
                                        IconSource.PERFECT_ICONS -> MaskStrategy.SOURCE_PERFECT_ICONS.takeIf { selectedApp.hasPerfectIcons }
                                        IconSource.LAWNICONS -> MaskStrategy.SOURCE_LAWNICONS.takeIf { selectedApp.hasLawnicons }
                                        IconSource.GENERATED -> MaskStrategy.SOURCE_AOSP_LEGACY
                                    }
                                }
                                listOf(
                                    IconStyleExample(selectedApp.identity, selectedApp.label, bitmap, source, nonSystemApp = nonSystemApp),
                                    IconStyleExample("unrelated", "Other app", bitmap, MaskStrategy.SOURCE_AOSP_LEGACY),
                                )
                            },
                            renderExamples = { examples, _, roundness, size, border ->
                                if (renderFailure?.invoke() == true) error("Temporary render failure")
                                rendered += EffectiveIconStyle(selectedChain, roundness, size, (border * 100).toInt())
                                examples.map { bitmap }
                            },
                        )
                    }
                }
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-${app.identity}").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun followGlobal(app: LawniconsApp = first) =
        composeRule.onNodeWithTag("app-icon-follow-global-${app.packageName}")

    private fun sourceControl(source: IconSource, action: String, app: LawniconsApp = first) =
        composeRule.onNodeWithTag("app-icon-source-${app.packageName}-${source.id}-$action")

    private fun assertCustomSources(chain: IconSourceChain, app: LawniconsApp, visible: List<IconSource> = chain.order.filter(app::supportsSource)) {
        for (source in IconSource.entries - visible.toSet()) {
            sourceControl(source, "toggle", app).assertDoesNotExist()
            sourceControl(source, "reorder", app).assertDoesNotExist()
        }
        val positions = visible.associateWith { source ->
            composeRule.onNodeWithTag("app-icon-source-${app.packageName}-${source.id}")
                .fetchSemanticsNode().positionInRoot.y
        }
        assertEquals(visible.size, positions.values.toSet().size)
        assertEquals(visible, visible.sortedBy(positions::getValue))
        for (source in visible) {
            val toggle = sourceControl(source, "toggle", app)
            if (source in chain.enabled) toggle.assertIsOn() else toggle.assertIsOff()
        }
    }

    private fun assertSourceStatus(text: String) {
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(0)
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    private fun awaitLoaded() {
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("app-icon-result-count").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun awaitAppCard(app: LawniconsApp) {
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("app-icon-card-${app.packageName}").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openSearch() {
        composeRule.onNodeWithTag("app-icon-search-open").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("app-icon-search").assertIsDisplayed()
    }

    @Test
    fun choosingArtworkRefreshesThePreviewAndRestoresTheOriginalPriority() {
        val app = second.copy(hasHyperOsArtwork = true)
        val original = AppIconOverrides(sourceChain = lawniconsFirst, sizePercent = 33)
        ConfigManager.setAppIconOverrides(app.packageName, original)
        val choices = CopyOnWriteArrayList<IconArtwork?>()
        showDetail(app, onArtworkLoaded = { choices += it })
        val tag = "app-icon-artwork-${app.packageName}"
        composeRule.onNodeWithTag("$tag-auto").assertIsSelected()
        for (choice in listOf(IconArtwork.HYPER_OS, IconArtwork.APK)) {
            composeRule.onNodeWithTag("$tag-${choice.id}").performScrollTo().performClick().assertIsSelected()
            composeRule.waitUntil(5_000) { choices.lastOrNull() == choice }
            assertSourceStatus(if (choice == IconArtwork.HYPER_OS) "Using HyperOS stock icon" else "Using MonoIcon generated")
            followGlobal(app).assertDoesNotExist()
            assertEquals(original.copy(artwork = choice), ConfigManager.getAppIconOverridesFromUi(app.packageName))
            assertEquals(AppIconOverrides(), ConfigManager.getAppIconOverridesFromUi(first.packageName))
        }
        composeRule.onNodeWithTag("$tag-auto").performScrollTo().performClick().assertIsSelected()
        assertSourceStatus("Using Lawnicons 3")
        assertEquals(original, ConfigManager.getAppIconOverridesFromUi(app.packageName))
        followGlobal(app).performScrollTo().assertIsOff()
        composeRule.onNodeWithTag("$tag-apk").performScrollTo().performClick()
        val reset = "app-icon-reset-${app.packageName}"
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToNode(hasTestTag(reset))
        composeRule.onNodeWithTag(reset).performClick()
        assertEquals(AppIconOverrides(), ConfigManager.getAppIconOverridesFromUi(app.packageName))
    }

    @Test
    fun automaticStockSourceCanBeDisabledWithoutForcingAnotherImage() {
        val app = second.copy(hasHyperOsArtwork = true)
        showDetail(app)
        assertSourceStatus("Using HyperOS stock icon")
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToNode(hasTestTag("app-icon-follow-global-${app.packageName}"))
        followGlobal(app).performScrollTo().performClick()
        sourceControl(IconSource.HYPER_OS, "toggle", app).performScrollTo().assertIsOn().performClick().assertIsOff()
        assertSourceStatus("Using MonoIcon generated")
        assertEquals(AppIconOverrides(sourceChain = IconSourceChain.DEFAULT.withEnabled(IconSource.HYPER_OS, false)),
            ConfigManager.getAppIconOverridesFromUi(app.packageName))
    }

    @Test
    fun mainlandAppInheritsItsGroupUntilAnExplicitOverrideAndCanReturnToIt() {
        val app = first.copy(packageName = "com.tencent.mm", identity = "com.tencent.mm/.MainActivity")
        val loaded = CopyOnWriteArrayList<IconSourceChain>()
        ConfigManager.setDefaultIconSourceChain(generatedOnly)
        showDetail(app, loaded = loaded)
        assertSourceStatus("Using Perfect Icons")
        assertEquals(IconSourceChain.MAINLAND_DEFAULT, loaded.last())
        composeRule.onNodeWithText("Using the priority for “Mainland China”. Turn off to customize this app.")
            .performScrollTo().assertIsDisplayed()
        followGlobal(app).performScrollTo().assertIsOn().performClick().assertIsOff()
        assertCustomSources(IconSourceChain.MAINLAND_DEFAULT, app)
        composeRule.runOnIdle {
            assertEquals(IconSourceChain.MAINLAND_DEFAULT, ConfigManager.getAppIconOverridesFromUi(app.packageName).sourceChain)
            ConfigManager.setMainlandIconSourceChain(nativeThenGenerated)
        }
        assertSourceStatus("Using Perfect Icons")
        followGlobal(app).performScrollTo().performClick().assertIsOn()
        assertSourceStatus("Using App native")
        assertEquals(nativeThenGenerated, loaded.last())
        assertEquals(AppIconOverrides(), ConfigManager.getAppIconOverridesFromUi(app.packageName))
        assertEquals(generatedOnly, ConfigManager.getDefaultIconSourceChainFromUi())
    }

    @Test
    fun mainlandGameUsesGamePriorityBeforeRegionalPriority() {
        checkGameInheritance("com.miHoYo.Yuanshen")
    }

    @Test
    fun internationalGameUsesGamePriorityBeforeOtherApps() {
        checkGameInheritance("com.mojang.minecraftpe")
    }

    @Test
    fun restoredAppDetailsUseTheGameCategoryDiscoveredDuringResourceLoading() {
        val pkg = "org.example.recentgame"
        val app = first.copy(packageName = pkg, identity = "$pkg/.MainActivity", hasLawnicons = true)
        val loaded = CopyOnWriteArrayList<IconSourceChain>()
        ConfigManager.setDefaultIconSourceChain(generatedOnly)
        try {
            showDetail(app, loaded = loaded, loadResources = { _, value ->
                IconSourceGroups.observe(pkg, ApplicationInfo().apply { category = ApplicationInfo.CATEGORY_GAME })
                value
            })
            assertSourceStatus("Using Lawnicons 3")
            assertEquals(listOf(IconSourceChain.GAME_DEFAULT), loaded.toList())
            composeRule.onNodeWithText("Using the priority for “Games”. Turn off to customize this app.")
                .performScrollTo().assertIsDisplayed()
        } finally {
            IconSourceGroups.invalidate(pkg)
        }
    }

    private fun checkGameInheritance(pkg: String) {
        val app = first.copy(packageName = pkg, identity = "$pkg/.MainActivity", hasLawnicons = true)
        val loaded = CopyOnWriteArrayList<IconSourceChain>()
        ConfigManager.setDefaultIconSourceChain(generatedOnly)
        showDetail(app, loaded = loaded)
        assertSourceStatus("Using Lawnicons 3")
        assertEquals(IconSourceChain.GAME_DEFAULT, loaded.last())
        composeRule.onNodeWithText("Using the priority for “Games”. Turn off to customize this app.")
            .performScrollTo().assertIsDisplayed()
        followGlobal(app).performScrollTo().assertIsOn().performClick().assertIsOff()
        assertCustomSources(IconSourceChain.GAME_DEFAULT, app)
        sourceControl(IconSource.LAWNICONS, "toggle", app).performScrollTo().performClick().assertIsOff()
        val custom = IconSourceChain.GAME_DEFAULT.withEnabled(IconSource.LAWNICONS, false)
        composeRule.runOnIdle {
            assertEquals(custom, ConfigManager.getAppIconOverridesFromUi(pkg).sourceChain)
            ConfigManager.setGameIconSourceChain(nativeThenGenerated)
        }
        assertSourceStatus("Using Perfect Icons")
        assertEquals(custom, loaded.last())
        followGlobal(app).performScrollTo().performClick().assertIsOn()
        assertSourceStatus("Using App native")
        assertEquals(nativeThenGenerated, loaded.last())
        assertEquals(AppIconOverrides(), ConfigManager.getAppIconOverridesFromUi(pkg))
        assertEquals(generatedOnly, ConfigManager.getDefaultIconSourceChainFromUi())
        assertEquals(IconSourceChain.MAINLAND_DEFAULT, ConfigManager.getMainlandIconSourceChainFromUi())
    }

    @Test
    fun nativeCutoutCanOverrideTheDefaultAndReturnToInheritanceWithoutReloadingMasks() {
        ConfigManager.setArtworkCutoutTarget(ArtworkCutoutTarget.WALLPAPER)
        ConfigManager.setArtworkCutout(true)
        val loaded = CopyOnWriteArrayList<IconSourceChain>()
        showDetail(loaded = loaded, modifier = Modifier.width(320.dp))
        assertSourceStatus("Using App native")
        val tag = "app-artwork-cutout-${first.packageName}"
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToNode(hasTestTag("$tag-mode"))
        val picker = composeRule.onNodeWithTag("$tag-target")
        picker.assertDoesNotExist()
        val mode = composeRule.onNodeWithTag("$tag-mode")
        mode.performScrollTo().performClick()
        composeRule.onNodeWithText("Custom").performClick()
        picker.performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Wallpaper").assertIsSelected()
        val background = composeRule.onNodeWithText("Icon background")
        background.performClick().assertIsSelected()
        val solid = composeRule.onNodeWithText("Solid fill")
        solid.assertDoesNotExist()
        composeRule.onNodeWithText("Inner outline").performScrollTo().assertIsSelected()
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND, ConfigManager.getEffectiveIconStyleFromUi(first.packageName).activeCutout)
        assertEquals(ArtworkCutoutTarget.WALLPAPER, ConfigManager.getEffectiveIconStyleFromUi(second.packageName).activeCutout)
        composeRule.onNodeWithTag(tag).performScrollTo().assertIsOn().tapArtworkCutout().assertIsOff()
        picker.assertDoesNotExist()
        assertEquals(AppIconOverrides(artworkCutout = false, artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND,
            artworkCutoutTransparency = 50), ConfigManager.getAppIconOverridesFromUi(first.packageName))
        assertTrue(ConfigManager.getEffectiveIconStyleFromUi(second.packageName).artworkCutout)
        composeRule.onNodeWithTag(tag).performScrollTo().tapArtworkCutout().assertIsOn()
        picker.performScrollTo()
        background.assertIsSelected()
        composeRule.onNodeWithTag("$tag-style").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Inner outline").assertIsSelected()
        val slider = composeRule.onNodeWithTag("$tag-transparency")
        slider.assertDoesNotExist()
        composeRule.onNodeWithText("Translucent").performClick().assertIsSelected()
        slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(74f) }
        composeRule.runOnIdle {
            val custom = ConfigManager.getAppIconOverridesFromUi(first.packageName)
            assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT, custom.artworkCutoutTarget)
            assertEquals(74, custom.artworkCutoutTransparency)
            assertEquals(50, ConfigManager.getEffectiveIconStyleFromUi(second.packageName).artworkCutoutTransparency)
            ConfigManager.setArtworkCutoutTransparency(29)
        }
        assertEquals(74, ConfigManager.getEffectiveIconStyleFromUi(first.packageName).artworkCutoutTransparency)
        solid.assertDoesNotExist()
        composeRule.onNodeWithText("Inner outline").performScrollTo().performClick().assertIsSelected()
        slider.assertDoesNotExist()
        assertEquals(AppIconOverrides(artworkCutout = true, artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND,
            artworkCutoutTransparency = 74), ConfigManager.getAppIconOverridesFromUi(first.packageName))
        assertEquals(ArtworkCutoutTarget.WALLPAPER, ConfigManager.getEffectiveIconStyleFromUi(second.packageName).activeCutout)
        composeRule.onNodeWithText("Translucent").performClick().assertIsSelected()
        slider.performScrollTo().assertIsDisplayed()
        assertEquals(74, ConfigManager.getEffectiveIconStyleFromUi(first.packageName).artworkCutoutTransparency)
        mode.performScrollTo().performClick()
        composeRule.onNode(androidx.compose.ui.test.hasText("Follow default") and
            SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Selected, false)).performClick()
        composeRule.runOnIdle {
            assertEquals(AppIconOverrides(), ConfigManager.getAppIconOverridesFromUi(first.packageName))
            assertEquals(ArtworkCutoutTarget.WALLPAPER, ConfigManager.getEffectiveIconStyleFromUi(first.packageName).activeCutout)
            assertEquals(29, ConfigManager.getEffectiveIconStyleFromUi(first.packageName).artworkCutoutTransparency)
            assertEquals(1, loaded.size)
        }
    }

    @Test
    fun removableNotesKeepsApkGenerationButCannotInheritOrSelectSolidFill() {
        val pkg = "com.miui.notes"
        val notes = LawniconsApp(pkg, "Notes", "$pkg/.notesui.feature.note.presentation.list.AINoteListActivity",
            hasHyperOsArtwork = true)
        val tag = "app-artwork-cutout-$pkg"
        ConfigManager.setArtworkCutoutTarget(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID)
        ConfigManager.setArtworkCutout(true)
        val forced = AppIconOverrides(artwork = IconArtwork.APK)
        ConfigManager.setAppIconOverrides(pkg, forced)
        // Simulate a cached preview from a data install that had neither Android system flag.
        showDetail(notes, nonSystemApp = true)
        assertSourceStatus("Using MonoIcon generated")
        composeRule.onNodeWithText("Solid fill is unavailable for this app.").assertExists()
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToNode(hasTestTag("$tag-mode"))
        composeRule.onNodeWithText("Follow default (Solid fill inactive)").assertExists()
        assertEquals(forced, ConfigManager.getAppIconOverridesFromUi(pkg))
        composeRule.onNodeWithTag("$tag-mode").performScrollTo().performClick()
        composeRule.onNodeWithText("Custom").performClick()
        composeRule.onNodeWithTag(tag).performScrollTo().assertIsOff().tapArtworkCutout().assertIsOn()
        composeRule.onNodeWithText("Inner outline").performScrollTo().assertIsSelected()
        composeRule.onNodeWithText("Solid fill").assertDoesNotExist()
    }

    @Test
    fun generatedSystemIconIgnoresInheritedSolidAndCannotSelectItEvenWithForcedApkArtwork() {
        val app = first.copy(hasHyperOsArtwork = true)
        val tag = "app-artwork-cutout-${app.packageName}"
        ConfigManager.setArtworkCutoutTarget(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID)
        ConfigManager.setArtworkCutout(true)
        val forced = AppIconOverrides(artwork = IconArtwork.APK)
        ConfigManager.setAppIconOverrides(app.packageName, forced)
        showDetail(app, nonSystemApp = false)
        assertSourceStatus("Using MonoIcon generated")
        val preview = composeRule.onNodeWithTag("icon-style-preview").fetchSemanticsNode()
        assertTrue("Solid fill" !in preview.config[SemanticsProperties.StateDescription])
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToNode(hasTestTag("$tag-mode"))
        composeRule.onNodeWithText("Follow default (Solid fill inactive)").assertExists()
        composeRule.onNodeWithTag("solid-fill-notice").performScrollTo().assertIsDisplayed()
        assertEquals(forced, ConfigManager.getAppIconOverridesFromUi(app.packageName))
        composeRule.onNodeWithTag("$tag-mode").performScrollTo().performClick()
        composeRule.onNodeWithText("Custom").performClick()
        composeRule.onNodeWithTag(tag).performScrollTo().assertIsOff().tapArtworkCutout().assertIsOn()
        composeRule.onNodeWithText("Inner outline").performScrollTo().assertIsSelected()
        composeRule.onNodeWithText("Solid fill").assertDoesNotExist()
        composeRule.onNodeWithText("Wallpaper").performClick().assertIsSelected()
        composeRule.onNodeWithText("Icon background").performClick().assertIsSelected()
        composeRule.onNodeWithText("Solid fill").assertDoesNotExist()
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND, ConfigManager.getEffectiveIconStyleFromUi(app.packageName).activeCutout)
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
    }

    @Test
    fun savedSolidFillIsInactiveUntilTheActualSourceIsGeneratedAgain() {
        val app = first.copy(hasLawnicons = true, hasHyperOsArtwork = true)
        val tag = "app-artwork-cutout-${app.packageName}"
        val page = composeRule.onNodeWithTag("kernel-page-scroll")
        val saved = AppIconOverrides(artworkCutout = true, artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID)
        ConfigManager.setAppIconOverrides(app.packageName, saved.copy(sourceChain = generatedOnly))
        showDetail(app)
        val solid = composeRule.onNodeWithText("Solid fill")
        fun checkGenerated() {
            assertSourceStatus("Using MonoIcon generated")
            page.performScrollToNode(hasTestTag(tag))
            composeRule.onNodeWithTag(tag).assertIsOn()
            solid.performScrollTo().assertIsSelected()
        }
        checkGenerated()
        for ((chain, label) in listOf(nativeThenGenerated to "App native",
            IconSourceChain.DEFAULT to "HyperOS stock icon", lawniconsFirst to "Lawnicons 3",
            IconSourceChain(listOf(IconSource.PERFECT_ICONS)) to "Perfect Icons",
            IconSourceChain(enabled = emptySet()) to "Original app icon")) {
            val updated = saved.copy(sourceChain = chain)
            composeRule.runOnIdle { ConfigManager.setAppIconOverrides(app.packageName, updated) }
            assertSourceStatus("Using $label")
            page.performScrollToNode(hasTestTag(tag))
            composeRule.onNodeWithTag(tag).assertIsOff()
            composeRule.onNodeWithText("Custom (Solid fill inactive)").assertExists()
            solid.assertDoesNotExist()
            composeRule.onNodeWithTag("$tag-target").assertDoesNotExist()
            assertEquals(updated, ConfigManager.getAppIconOverridesFromUi(app.packageName))
        }
        composeRule.runOnIdle { ConfigManager.setAppIconOverrides(app.packageName, saved.copy(artwork = IconArtwork.APK)) }
        checkGenerated()
        composeRule.onNodeWithText("Translucent").performClick().assertIsSelected()
        solid.performScrollTo().performClick().assertIsSelected()
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID,
            ConfigManager.getEffectiveIconStyleFromUi(app.packageName).activeCutout)
    }

    @Test
    fun appsWithoutStockArtworkKeepTheirExistingControls() {
        showDetail()
        composeRule.onNodeWithTag("app-icon-artwork-${first.packageName}-auto").assertDoesNotExist()
        followGlobal().assertIsOn()
    }

    @Test
    fun stockIconFilterFindsSupportedAppsAndClears() {
        showApps(load = { listOf(first, second.copy(hasHyperOsArtwork = true)) })
        awaitLoaded()
        openSearch()
        val filters = composeRule.onNodeWithTag("app-icon-filters")
        filters.performClick()
        composeRule.onNodeWithTag("app-icon-filter-hyperos-artwork").performScrollTo().performClick()
        composeRule.onNodeWithText("Available").performClick()
        filters.performScrollTo().performClick()
        awaitAppCard(second)
        composeRule.onNodeWithTag("app-icon-card-${first.packageName}").assertDoesNotExist()
        filters.performClick()
        composeRule.onNodeWithTag("app-icon-clear-filters").performScrollTo().performClick()
        filters.performScrollTo().performClick()
        awaitAppCard(first)
    }

    @Test
    fun cardsAreDistinctAndSearchMatchesLabelOrPackageWithoutCaseSensitivity() {
        showApps(load = { listOf(first, first.copy(identity = "duplicate"), second) })
        awaitLoaded()
        composeRule.onAllNodesWithTag("app-icon-card-${first.packageName}").assertCountEquals(1)
        openSearch()
        composeRule.onNodeWithTag("app-icon-search").performTextInput("相机")
        awaitAppCard(first)
        composeRule.onNodeWithText("1 app").assertIsDisplayed()
        composeRule.onNodeWithTag("app-icon-card-${first.packageName}").assertIsDisplayed()
        composeRule.onNodeWithTag("app-icon-search").performTextClearance()
        composeRule.onNodeWithTag("app-icon-search").performTextInput("COM.EXAMPLE.BETA")
        awaitAppCard(second)
        composeRule.onNodeWithTag("app-icon-card-${second.packageName}").assertIsDisplayed()
        composeRule.onAllNodesWithTag("app-icon-card-${first.packageName}").assertCountEquals(0)
    }

    @Test
    fun artworkRoundnessAndFollowingInheritIndependentlyAndResetTogether() {
        ConfigManager.setDefaultIconSourceChain(generatedOnly)
        ConfigManager.setGeneratedArtworkRoundnessPercent(28)
        ConfigManager.setGeneratedArtworkFollowIconRoundness(true)
        ConfigManager.setAppIconOverrides(first.packageName,
            AppIconOverrides(generatedArtworkRoundnessPercent = 63))
        showDetail()
        val artworkTag = "app-artwork-roundness-${first.packageName}"
        val followTag = "app-artwork-follow-icon-roundness-${first.packageName}"
        composeRule.onNodeWithTag(artworkTag).performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("$followTag-mode").performScrollTo().performClick()
        composeRule.onNode(androidx.compose.ui.test.hasText("Custom") and
            SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Selected, false)).performClick()
        composeRule.onNodeWithTag(followTag).performScrollTo().performClick()
        composeRule.onNodeWithTag(artworkTag).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(77f) }
        composeRule.runOnIdle {
            assertEquals(AppIconOverrides(generatedArtworkRoundnessPercent = 77, generatedArtworkFollowIconRoundness = false),
                ConfigManager.getAppIconOverridesFromUi(first.packageName))
            ConfigManager.setGeneratedArtworkRoundnessPercent(42)
        }
        composeRule.runOnIdle {
            val style = ConfigManager.getEffectiveIconStyleFromUi(first.packageName)
            assertEquals(77, style.generatedArtworkRoundnessPercent)
            assertEquals(false, style.generatedArtworkFollowIconRoundness)
        }
        composeRule.onNodeWithTag("$followTag-mode").performScrollTo().performClick()
        composeRule.onNode(androidx.compose.ui.test.hasText("Follow default") and
            SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Selected, false)).performClick()
        composeRule.onNodeWithTag(artworkTag).performScrollTo().assertIsNotEnabled()
        val reset = "app-icon-reset-${first.packageName}"
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToNode(hasTestTag(reset))
        composeRule.onNodeWithTag(reset).performScrollTo().performClick()
        composeRule.runOnIdle {
            assertEquals(AppIconOverrides(), ConfigManager.getAppIconOverridesFromUi(first.packageName))
            assertEquals(42, ConfigManager.getEffectiveIconStyleFromUi(first.packageName).generatedArtworkRoundnessPercent)
        }
    }

    @Test
    fun artworkControlsFollowTheConfirmedNativeOrGeneratedSource() {
        ConfigManager.setDefaultIconSourceChain(nativeThenGenerated)
        val loaded = CopyOnWriteArrayList<IconSourceChain>()
        showDetail(loaded = loaded)
        composeRule.onNodeWithTag("app-icon-roundness-${first.packageName}-mode").performScrollTo()
        composeRule.onAllNodesWithTag("app-artwork-follow-icon-roundness-${first.packageName}-mode").assertCountEquals(0)
        composeRule.onAllNodesWithTag("app-artwork-roundness-${first.packageName}-mode").assertCountEquals(0)
        composeRule.runOnUiThread { ConfigManager.setDefaultIconSourceChain(generatedOnly) }
        composeRule.waitUntil(5_000) { loaded.lastOrNull() == generatedOnly }
        composeRule.onNodeWithTag("app-artwork-roundness-${first.packageName}-mode").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun sourceAndNumericEditsPersistAndRefreshTheSingleIconPreview() {
        ConfigManager.setDefaultIconSourceChain(nativeThenGenerated)
        val calls = CopyOnWriteArrayList<EffectiveIconStyle>()
        val metadataLoads = CopyOnWriteArrayList<LawniconsApp>()
        showDetail(rendered = calls, loadResources = { _, app -> app.also { metadataLoads += it } })
        composeRule.onNodeWithTag("app-icon-detail-restart").assertIsDisplayed()
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        followGlobal().performScrollTo().assertIsOn().performClick().assertIsOff()
        sourceControl(IconSource.NATIVE, "toggle").performScrollTo().assertIsOn().performClick().assertIsOff()
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(3)
        composeRule.onNodeWithTag("app-icon-size-${first.packageName}-mode").performScrollTo().performClick()
        composeRule.onNodeWithText("Custom").performClick()
        composeRule.onNodeWithTag("app-icon-size-${first.packageName}").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(37f) }
        composeRule.runOnIdle {
            assertEquals(AppIconOverrides(sourceChain = generatedOnly, sizePercent = 37),
                ConfigManager.getAppIconOverridesFromUi(first.packageName))
        }
        composeRule.waitUntil(5_000) {
            calls.any { it.sourceChain == generatedOnly && it.sizePercent == 37 }
        }
        composeRule.onNodeWithTag("icon-preview-${first.identity}").assertIsDisplayed()
        composeRule.onAllNodesWithTag("icon-preview-unrelated").assertCountEquals(0)
        val previewBottom = composeRule.onNodeWithTag("pinned-preview-host").fetchSemanticsNode().boundsInRoot.bottom
        val controlsTop = composeRule.onNodeWithTag("kernel-page-scroll").fetchSemanticsNode().boundsInRoot.top
        assertTrue("Preview remains above the scrollable controls", previewBottom <= controlsTop)
        val reset = "app-icon-reset-${first.packageName}"
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToNode(hasTestTag(reset))
        composeRule.onNodeWithTag(reset).performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(AppIconOverrides(), ConfigManager.getAppIconOverridesFromUi(first.packageName)) }
        composeRule.waitUntil(5_000) { calls.lastOrNull() == ConfigManager.getEffectiveIconStyleFromUi(null) }
        assertEquals("Changing source and geometry reuses the current package metadata", listOf(first), metadataLoads)
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        followGlobal().assertIsOn()
        sourceControl(IconSource.NATIVE, "reorder").assertDoesNotExist()
    }

    @Test
    fun listShowsOriginalIconsAndOpensTheSelectedApp() {
        val originals = CopyOnWriteArrayList<String>()
        var selected: LawniconsApp? = null
        showApps(loadOriginal = { _, app ->
            originals += app.identity
            Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        }, onOpenApp = { selected = it })
        awaitLoaded()
        composeRule.waitUntil(5_000) { first.identity in originals }
        val originalIcon = composeRule.onNodeWithContentDescription(
            "${first.label}, original app icon", useUnmergedTree = true,
        )
        originalIcon.assertIsDisplayed()
        val iconWidthDp = originalIcon
            .fetchSemanticsNode().boundsInRoot.width /
            InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        assertEquals(40f, iconWidthDp, 0.5f)
        composeRule.onNodeWithTag("app-icon-list-restart").assertIsDisplayed()
        composeRule.onAllNodesWithTag("icon-style-preview").assertCountEquals(0)
        composeRule.onNodeWithTag("app-icon-edit-${first.packageName}").performClick()
        composeRule.runOnIdle { assertEquals(first, selected) }
    }

    @Test
    fun followingGlobalPriorityClearsOnlyTheSourceOverride() {
        val custom = AppIconOverrides(sourceChain = nativeThenGenerated, borderPercent = 24)
        ConfigManager.setAppIconOverrides(first.packageName, custom)
        val calls = CopyOnWriteArrayList<EffectiveIconStyle>()
        val sources = CopyOnWriteArrayList<IconSourceChain>()
        showDetail(rendered = calls, loaded = sources)
        composeRule.runOnIdle {
            ConfigManager.setIconSizePercent(61)
            ConfigManager.setDefaultIconSourceChain(generatedOnly)
        }
        composeRule.waitUntil(5_000) { calls.lastOrNull()?.let { it.sizePercent == 61 && it.borderPercent == 24 } == true }
        assertEquals(nativeThenGenerated, sources.last())
        composeRule.runOnIdle { assertEquals(custom, ConfigManager.getAppIconOverridesFromUi(first.packageName)) }
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        followGlobal().performScrollTo().assertIsOff().performClick().assertIsOn()
        composeRule.waitUntil(5_000) { sources.lastOrNull() == generatedOnly }
        composeRule.runOnIdle {
            assertEquals(AppIconOverrides(borderPercent = 24), ConfigManager.getAppIconOverridesFromUi(first.packageName))
        }
    }

    @Test
    fun compactDetailKeepsPreviewAboveScrollableParameters() {
        ConfigManager.setAppIconOverrides(first.packageName,
            AppIconOverrides(sourceChain = generatedOnly, borderPercent = 72))
        showDetail(modifier = Modifier.fillMaxWidth().height(340.dp))
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(4)
        composeRule.onNodeWithTag("app-icon-border-size-${first.packageName}").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(19f) }
        composeRule.runOnIdle { assertEquals(19, ConfigManager.getAppIconOverridesFromUi(first.packageName).borderPercent) }
        val preview = composeRule.onNodeWithTag("pinned-preview-host").fetchSemanticsNode().boundsInRoot
        val controls = composeRule.onNodeWithTag("kernel-page-scroll").fetchSemanticsNode().boundsInRoot
        assertTrue("Controls retain space below preview", preview.bottom <= controls.top && controls.height > 0)
    }

    @Test
    fun positionMenuOnlyCountsAvailableSourcesAndPreservesHiddenSlots() {
        val globalPriority = generatedOnly.move(IconSource.GENERATED, -3)
        ConfigManager.setDefaultIconSourceChain(globalPriority)
        showDetail(app = second)
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        followGlobal(second).performScrollTo().assertIsOn().performClick().assertIsOff()
        val visible = listOf(IconSource.LAWNICONS, IconSource.GENERATED)
        sourceControl(IconSource.LAWNICONS, "reorder", second).performScrollTo().performTouchInput { click() }
        composeRule.onNodeWithText("Position 2").assertIsSelected()
        composeRule.onNodeWithText("Position 3").assertDoesNotExist()
        val topPosition = composeRule.onNodeWithText("Position 1")
        topPosition.assertIsDisplayed().performTouchInput { click() }.assertDoesNotExist()
        val reordered = IconSourceChain(
            order = listOf(IconSource.HYPER_OS, IconSource.LAWNICONS, IconSource.NATIVE, IconSource.PERFECT_ICONS, IconSource.GENERATED),
            enabled = globalPriority.enabled,
        )
        assertCustomSources(reordered, second, visible)
        sourceControl(IconSource.LAWNICONS, "toggle", second)
            .performScrollTo().assertIsOff().performTouchInput { click() }.assertIsOn()
        val priority = reordered.withEnabled(IconSource.LAWNICONS, true)
        composeRule.runOnIdle {
            assertEquals(priority, ConfigManager.getAppIconOverridesFromUi(second.packageName).sourceChain)
            assertEquals(globalPriority, ConfigManager.getDefaultIconSourceChainFromUi())
        }
        assertSourceStatus("Using Lawnicons 3")
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        sourceControl(IconSource.LAWNICONS, "toggle", second).performScrollTo().performClick()
        sourceControl(IconSource.GENERATED, "toggle", second).performScrollTo().performClick()
        assertCustomSources(reordered.withEnabled(IconSource.GENERATED, false), second, visible)
        assertSourceStatus("Using Original app icon")
        composeRule.onNodeWithContentDescription("${second.label}, Original app icon").assertIsDisplayed()
    }

    @Test
    fun customPriorityCopiesTheCurrentGlobalOrderAndSwitchesEachTime() {
        ConfigManager.setDefaultIconSourceChain(lawniconsFirst)
        val app = first.copy(hasLawnicons = true)
        showDetail(app)
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        val inherit = followGlobal().performScrollTo().assertIsOn()
        sourceControl(IconSource.LAWNICONS, "reorder").assertDoesNotExist()
        assertSourceStatus("Using Lawnicons 3")
        inherit.performScrollTo().performClick().assertIsOff()
        assertCustomSources(lawniconsFirst, app)
        composeRule.runOnIdle {
            assertEquals(lawniconsFirst, ConfigManager.getAppIconOverridesFromUi(first.packageName).sourceChain)
            ConfigManager.setDefaultIconSourceChain(generatedOnly)
        }
        assertCustomSources(lawniconsFirst, app)
        assertSourceStatus("Using Lawnicons 3")
        inherit.performScrollTo().performClick().assertIsOn()
        sourceControl(IconSource.LAWNICONS, "reorder").assertDoesNotExist()
        assertSourceStatus("Using MonoIcon generated")
        inherit.performScrollTo().performClick().assertIsOff()
        assertCustomSources(generatedOnly, app)
        composeRule.runOnIdle {
            assertEquals(generatedOnly, ConfigManager.getAppIconOverridesFromUi(first.packageName).sourceChain)
        }
    }

    @Test
    fun authoredSourcesHideBorderAndGeneratedSourceRestoresTheSavedControl() {
        val nativeOverride = AppIconOverrides(sourceChain = nativeThenGenerated, borderPercent = 72)
        ConfigManager.setAppIconOverrides(first.packageName, nativeOverride)
        showDetail(app = first.copy(hasLawnicons = true))
        val borderMode = "app-icon-border-size-${first.packageName}-mode"
        val perfectOnly = IconSourceChain(enabled = setOf(IconSource.PERFECT_ICONS))
        for ((chain, source) in listOf(nativeThenGenerated to "App native", perfectOnly to "Perfect Icons",
            lawniconsFirst to "Lawnicons 3")) {
            composeRule.runOnIdle { ConfigManager.setAppIconOverrides(first.packageName, nativeOverride.copy(sourceChain = chain)) }
            assertSourceStatus("Using $source")
            composeRule.onAllNodesWithTag(borderMode).assertCountEquals(0)
        }
        val generatedOverride = nativeOverride.copy(sourceChain = generatedOnly)
        composeRule.runOnIdle { ConfigManager.setAppIconOverrides(first.packageName, generatedOverride) }
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(4)
        composeRule.onNodeWithTag(borderMode).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("app-icon-border-size-${first.packageName}").performScrollTo().assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(generatedOverride, ConfigManager.getAppIconOverridesFromUi(first.packageName))
        }
    }

    @Test
    fun borderAvailabilityUsesTheLoadedMaskEvenWhenPreferredNativeFallsBack() {
        ConfigManager.setAppIconOverrides(first.packageName,
            AppIconOverrides(sourceChain = nativeThenGenerated, borderPercent = 24))
        showDetail(actualSource = { _, _ -> MaskStrategy.SOURCE_AOSP_ADAPTIVE })
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(4)
        composeRule.onNodeWithTag("app-icon-border-size-${first.packageName}-mode").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun refreshedResourcesReplaceStaleDetailCapabilitiesAndKeepSavedOverrides() {
        ConfigManager.setAppIconOverrides(first.packageName,
            AppIconOverrides(sourceChain = nativeThenGenerated, borderPercent = 24))
        val current = AtomicReference(first.copy(hasNativeMonochrome = true, hasLawnicons = true))
        val loaded = CopyOnWriteArrayList<IconSourceChain>()
        showDetail(loaded = loaded, loadResources = { _, _ -> current.get() })
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        sourceControl(IconSource.LAWNICONS, "toggle").assertIsOff()
        composeRule.onAllNodesWithTag("app-icon-border-size-${first.packageName}-mode").assertCountEquals(0)
        current.set(first.copy(hasNativeMonochrome = false, hasLawnicons = false))
        composeRule.runOnIdle { configListeners().toList().forEach { it(null) } }
        composeRule.waitUntil(5_000) {
            loaded.size >= 2 && composeRule.onAllNodesWithTag("icon-preview-${first.identity}")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        sourceControl(IconSource.LAWNICONS, "toggle").assertDoesNotExist()
        sourceControl(IconSource.NATIVE, "toggle").assertDoesNotExist()
        sourceControl(IconSource.PERFECT_ICONS, "toggle").assertIsOff()
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(4)
        composeRule.onNodeWithTag("app-icon-border-size-${first.packageName}-mode").performScrollTo().assertIsDisplayed()
        assertSourceStatus("Using MonoIcon generated")
        composeRule.runOnIdle {
            assertEquals(AppIconOverrides(sourceChain = nativeThenGenerated, borderPercent = 24),
                ConfigManager.getAppIconOverridesFromUi(first.packageName))
        }
    }

    @Test
    fun returningToGeneratedSourceWaitsForItsNewMaskBeforeShowingBorder() {
        ConfigManager.setDefaultIconSourceChain(nativeThenGenerated)
        val generatedMask = CompletableDeferred<Int>()
        val sources = CopyOnWriteArrayList<IconSourceChain>()
        var generatedLoads = 0
        ConfigManager.setAppIconOverrides(first.packageName,
            AppIconOverrides(sourceChain = generatedOnly, borderPercent = 72))
        showDetail(loaded = sources, actualSource = { _, chain ->
            if (chain == generatedOnly) {
                if (++generatedLoads == 1) MaskStrategy.SOURCE_AOSP_LEGACY else generatedMask.await()
            } else MaskStrategy.SOURCE_NATIVE
        })
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        followGlobal().performScrollTo().performClick()
        composeRule.waitUntil(5_000) { sources.lastOrNull() == nativeThenGenerated }
        composeRule.runOnIdle {
            assertEquals(AppIconOverrides(borderPercent = 72),
                ConfigManager.getAppIconOverridesFromUi(first.packageName))
        }
        followGlobal().performScrollTo().performClick()
        sourceControl(IconSource.NATIVE, "toggle").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { generatedLoads == 2 }
        assertEquals(generatedOnly, sources.last())
        val borderMode = "app-icon-border-size-${first.packageName}-mode"
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(4)
        composeRule.onAllNodesWithTag(borderMode).assertCountEquals(0)
        composeRule.onNodeWithTag("icon-preview-${first.identity}").assertDoesNotExist()
        assertSourceStatus("Loading icon source…")
        generatedMask.complete(MaskStrategy.SOURCE_AOSP_ADAPTIVE)
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-${first.identity}").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(4)
        composeRule.onNodeWithTag(borderMode).performScrollTo().assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(AppIconOverrides(sourceChain = generatedOnly, borderPercent = 72),
                ConfigManager.getAppIconOverridesFromUi(first.packageName))
        }
    }

    @Test
    fun failedSourceRefreshHidesBorderAndRetryRestoresTheConfirmedCapability() {
        val sources = CopyOnWriteArrayList<IconSourceChain>()
        var attempts = 0
        ConfigManager.setAppIconOverrides(first.packageName,
            AppIconOverrides(sourceChain = generatedOnly, borderPercent = 24))
        showDetail(loaded = sources, actualSource = { _, _ ->
            if (++attempts == 2) error("Temporary mask failure")
            MaskStrategy.SOURCE_AOSP_LEGACY
        })
        composeRule.runOnUiThread { configListeners().toList().forEach { it(null) } }
        composeRule.waitUntil(5_000) { sources.size >= 2 }
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(4)
        composeRule.onAllNodesWithTag("app-icon-border-size-${first.packageName}-mode").assertCountEquals(0)
        composeRule.onNodeWithTag("icon-preview-${first.identity}").assertDoesNotExist()
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(1)
        followGlobal().performScrollTo().assertIsOff()
        assertSourceStatus("Icon source is temporarily unavailable")
        composeRule.onNodeWithText(strings.retry).performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-${first.identity}").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(4)
        composeRule.onNodeWithTag("app-icon-border-size-${first.packageName}-mode").performScrollTo().assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(24, ConfigManager.getAppIconOverridesFromUi(first.packageName).borderPercent) }
    }

    @Test
    fun renderFailureKeepsTheCapabilityAlreadyConfirmedByTheLoadedMask() {
        var failRender = false
        ConfigManager.setAppIconOverrides(first.packageName, AppIconOverrides(sourceChain = generatedOnly))
        showDetail(renderFailure = { failRender })
        composeRule.runOnUiThread { failRender = true; ConfigManager.setIconSizePercent(61) }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(strings.retry).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("kernel-page-scroll").performScrollToIndex(4)
        composeRule.onNodeWithTag("app-icon-border-size-${first.packageName}-mode").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun filtersCombineWithSearchAndCanBeCleared() {
        ConfigManager.setAppIconOverrides(first.packageName, AppIconOverrides(sourceChain = nativeThenGenerated))
        showApps()
        awaitLoaded()
        composeRule.onNodeWithTag("app-icon-filters").performClick()
        composeRule.onNodeWithTag("app-icon-filter-source-priority").performScrollTo().performClick()
        composeRule.onNodeWithText("Custom").performClick()
        composeRule.onNodeWithTag("app-icon-filter-perfect-icons").performScrollTo().performClick()
        composeRule.onNodeWithText("Available").performClick()
        composeRule.onNodeWithTag("app-icon-filters").performScrollTo().performClick()
        openSearch()
        composeRule.onNodeWithTag("app-icon-search").performTextInput("beta")
        awaitLoaded()
        composeRule.onNodeWithText("No matching apps").assertIsDisplayed()
        composeRule.onNodeWithTag("app-icon-filters").performScrollTo().performClick()
        composeRule.onNodeWithTag("app-icon-clear-filters").performScrollTo().performClick()
        composeRule.onNodeWithTag("app-icon-filters").performScrollTo().performClick()
        awaitLoaded()
        composeRule.onNodeWithTag("app-icon-card-${second.packageName}").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithTag("app-icon-card-${first.packageName}").assertCountEquals(0)
    }

    @Test
    fun searchClearAndCancelKeepTheSelectedFilters() {
        ConfigManager.setAppIconOverrides(first.packageName, AppIconOverrides(sourceChain = nativeThenGenerated))
        showApps()
        awaitLoaded()
        composeRule.onNodeWithTag("app-icon-filters").performClick()
        composeRule.onNodeWithTag("app-icon-filter-source-priority").performScrollTo().performClick()
        composeRule.onNodeWithText("Custom").performClick()
        composeRule.onNodeWithTag("app-icon-filters").performScrollTo().performClick()
        openSearch()
        composeRule.onNodeWithTag("app-icon-search").performTextInput("beta")
        awaitLoaded()
        composeRule.onNodeWithText("No matching apps").assertIsDisplayed()
        composeRule.onNodeWithTag("app-icon-search-clear").performClick()
        awaitLoaded()
        composeRule.onNodeWithTag("app-icon-card-${first.packageName}").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithTag("app-icon-card-${second.packageName}").assertCountEquals(0)
        composeRule.onNodeWithTag("app-icon-search").performTextInput("beta")
        composeRule.onNodeWithTag("app-icon-search-cancel").performClick()
        composeRule.onAllNodesWithTag("app-icon-search").assertCountEquals(0)
        composeRule.onNodeWithTag("app-icon-search-open").assertIsDisplayed()
        awaitLoaded()
        composeRule.onNodeWithTag("app-icon-card-${first.packageName}").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithTag("app-icon-card-${second.packageName}").assertCountEquals(0)
    }

    @Test
    fun loadingThenEmptyDoesNotInventAppRows() {
        val result = CompletableDeferred<List<LawniconsApp>>()
        showApps(load = { result.await() })
        composeRule.onNodeWithText("Loading apps…").assertIsDisplayed()
        result.complete(emptyList())
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("No apps available").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("No apps available").assertIsDisplayed()
    }

    @Test
    fun failedLoadCanBeRetried() {
        var attempts = 0
        showApps(load = {
            if (++attempts == 1) error("Temporary query failure")
            emptyList()
        })
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Couldn't load apps").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(strings.retry).performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("No apps available").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.runOnIdle { assertEquals(2, attempts) }
    }

    @Test
    fun longListsScrollWithinCompactLandscapeHeight() {
        val apps = (0 until 50).map {
            LawniconsApp("com.example.long.package.application$it", "An application with a very long name $it", "app-$it")
        }
        showApps(load = { apps }, compact = true)
        awaitLoaded()
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToIndex(apps.size)
        composeRule.onNodeWithText(apps.last().packageName).assertIsDisplayed()
        composeRule.onNodeWithTag("app-icon-edit-${apps.last().packageName}").assertIsDisplayed()
    }

    private fun configField(name: String) = ConfigManager::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun uiField(name: String) = UiPreferences::class.java.getDeclaredField(name).apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST")
    private fun configListeners() = configField("configListeners").get(null) as MutableSet<(String?) -> Unit>
    @Suppress("UNCHECKED_CAST")
    private fun serviceState() = configField("mutableServiceState").get(null) as MutableStateFlow<Any?>
    @Suppress("UNCHECKED_CAST")
    private fun uiState() = uiField("mutableState").get(null) as MutableStateFlow<UiSettings>
}
