package com.jerrey.monoicon

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot
import com.jerrey.monoicon.theme.wallpaper.WallpaperStatus
import com.jerrey.monoicon.ui.AppLanguage
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.screens.IconStyleExample
import com.jerrey.monoicon.ui.screens.IconStylePreview
import com.jerrey.monoicon.ui.stringsFor
import com.jerrey.monoicon.ui.theme.MonoIconTheme
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

@RunWith(AndroidJUnit4::class)
class IconStylePreviewComposeTest {
    @get:Rule val composeRule = createComposeRule()
    private val strings = stringsFor(AppLanguage.ENGLISH, false)
    private val baseChain = IconSourceChain(enabled = setOf(IconSource.NATIVE, IconSource.GENERATED))
    private val wallpaper = WallpaperSnapshot(
        Bitmap.createBitmap(20, 40, Bitmap.Config.ARGB_8888), 0xFF4285F4.toInt(),
        WallpaperStatus.READY,
    )

    // The load and render callbacks write plain lists. Synchronize the composition
    // before polling them, just as a semantics query does for a visible control.
    private fun updatePreview(change: () -> Unit) {
        composeRule.runOnUiThread(change)
        composeRule.waitForIdle()
    }

    @Test
    fun borderOnlyFlagClearsReloadsAndFiltersSourcesWithoutReloadingForTheSlider() {
        val generatedBorderOnly = mutableStateOf(false)
        val border = mutableFloatStateOf(1f)
        val restrictedLoad = CompletableDeferred<Unit>()
        val loads = CopyOnWriteArrayList<Boolean>()
        val renders = CopyOnWriteArrayList<Pair<List<String>, Float>>()
        val mask = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val mixed = listOf(
            IconStyleExample("generated-app", "Generated", mask, MaskStrategy.SOURCE_AOSP_LEGACY),
            IconStyleExample("stock-app", "Stock", mask, MaskStrategy.SOURCE_HYPER_OS),
            IconStyleExample("native-app", "Native", mask, MaskStrategy.SOURCE_NATIVE),
            IconStyleExample("lawnicons-app", "Lawnicons", mask, MaskStrategy.SOURCE_LAWNICONS),
            IconStyleExample("perfect-app", "Perfect", mask, MaskStrategy.SOURCE_PERFECT_ICONS),
            IconStyleExample("framework:42", "Framework", mask, MaskStrategy.SOURCE_AOSP_LEGACY),
            IconStyleExample("sample-app", "Sample", mask, MaskStrategy.SOURCE_AOSP_LEGACY, bundledSample = true),
        )
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    IconStylePreview(
                        0, 0, "material_2025", "tonal_spot", baseChain, 0,
                        generatedIconBorderRatio = border.floatValue,
                        wallpaperSnapshot = wallpaper,
                        generatedBorderOnly = generatedBorderOnly.value,
                        loadExamples = { _, _ ->
                            val restricted = generatedBorderOnly.value
                            loads += restricted
                            if (restricted) restrictedLoad.await()
                            mixed
                        },
                        renderExamples = { apps, _, _, _, borderRatio ->
                            renders += apps.map { it.identity } to borderRatio
                            apps.map { it.bitmap }
                        },
                    )
                }
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-native-app").fetchSemanticsNodes().isNotEmpty()
        }

        updatePreview { generatedBorderOnly.value = true }
        composeRule.waitUntil(5_000) { loads.contains(true) }
        composeRule.onNodeWithTag("icon-preview-native-app").assertDoesNotExist()
        composeRule.onNodeWithText(strings.iconPreviewLoading).assertIsDisplayed()

        restrictedLoad.complete(Unit)
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-generated-app").fetchSemanticsNodes().isNotEmpty()
        }
        for (identity in listOf("native-app", "lawnicons-app", "perfect-app", "framework:42", "sample-app")) {
            composeRule.onNodeWithTag("icon-preview-$identity").assertDoesNotExist()
        }
        composeRule.runOnIdle {
            assertEquals(listOf("generated-app", "stock-app"), renders.last().first)
        }

        updatePreview { border.floatValue = 0.42f }
        composeRule.waitUntil(5_000) {
            renders.any { it.first == listOf("generated-app", "stock-app") && it.second == 0.42f }
        }
        composeRule.runOnIdle {
            assertEquals("The flag reloads masks, while its slider only rerenders them",
                listOf(false, true), loads.toList())
        }
    }

    @Test
    fun liveGeometryAndBorderRenderAgainWithoutLoadingSourcesOrWritingPreferences() {
        val persistedRoundness = ConfigManager.getIconRoundnessPercentFromUi()
        val persistedSize = ConfigManager.getIconSizePercentFromUi()
        val persistedBorder = ConfigManager.getGeneratedIconBorderRatioFromUi()
        val persistedArtworkRoundness = ConfigManager.getGeneratedArtworkRoundnessPercentFromUi()
        val persistedCutout = ConfigManager.getArtworkCutoutFromUi()
        val persistedTarget = ConfigManager.getArtworkCutoutTargetFromUi()
        val persistedTransparency = ConfigManager.getArtworkCutoutTransparencyFromUi()
        val transparency = mutableIntStateOf(50)
        val roundness = mutableIntStateOf(0)
        val size = mutableIntStateOf(0)
        val border = mutableFloatStateOf(1f)
        val artworkRadius = mutableFloatStateOf(0f)
        val cutout = mutableStateOf<ArtworkCutoutTarget?>(null)
        val variant = mutableStateOf("tonal_spot")
        val frames = CopyOnWriteArrayList<Triple<Int, Int, Float>>()
        val palettes = CopyOnWriteArrayList<Pair<Int, Int>>()
        var loads = 0
        val examples = listOf(IconStyleExample("test-app", "Test app", Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888),
            MaskStrategy.SOURCE_AOSP_LEGACY, nonSystemApp = true))
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    IconStylePreview(
                        roundness.intValue, size.intValue, "material_2025", variant.value, baseChain, 0,
                        generatedIconBorderRatio = border.floatValue,
                        generatedArtworkRadiusFraction = artworkRadius.floatValue,
                        cutoutTarget = cutout.value,
                        cutoutTransparency = transparency.intValue,
                        wallpaperSnapshot = wallpaper,
                        loadExamples = { _, _ -> loads++; examples },
                        renderExamples = { apps, colors, round, scale, borderRatio ->
                            frames += Triple(round, scale, borderRatio)
                            palettes += colors.foreground to colors.background
                            apps.map { Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888) }
                        },
                    )
                }
            }
        }
        composeRule.waitUntil(5_000) { frames.contains(Triple(0, 0, 1f)) }
        composeRule.onNodeWithTag("icon-preview-test-app").assertIsDisplayed()
        composeRule.onNodeWithTag("icon-preview-wallpaper").assertIsDisplayed()
        updatePreview { roundness.intValue = 35; size.intValue = 80 }
        composeRule.waitUntil(5_000) { frames.contains(Triple(35, 80, 1f)) }
        updatePreview { border.floatValue = 0.24f }
        composeRule.waitUntil(5_000) { frames.contains(Triple(35, 80, 0.24f)) }
        updatePreview { border.floatValue = 0f }
        composeRule.waitUntil(5_000) { frames.contains(Triple(35, 80, 0f)) }
        val framesBeforeArtworkUpdate = frames.size
        updatePreview { artworkRadius.floatValue = 0.5f }
        composeRule.waitUntil(5_000) { frames.size > framesBeforeArtworkUpdate }
        val framesBeforeCutout = frames.size
        updatePreview { cutout.value = ArtworkCutoutTarget.WALLPAPER }
        composeRule.waitUntil(5_000) { frames.size > framesBeforeCutout }
        val wallpaperFrames = frames.size
        updatePreview { cutout.value = ArtworkCutoutTarget.ICON_BACKGROUND }
        composeRule.waitUntil(5_000) { frames.size > wallpaperFrames }
        composeRule.onNodeWithTag("icon-style-preview").assert(SemanticsMatcher("Announces the cutout target") {
            it.config[SemanticsProperties.StateDescription].contains("Icon background")
        })
        val outlineFrames = frames.size
        updatePreview { cutout.value = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT }
        composeRule.waitUntil(5_000) { frames.size > outlineFrames }
        val translucentFrames = frames.size
        updatePreview { transparency.intValue = 73 }
        composeRule.waitUntil(5_000) { frames.size > translucentFrames }
        composeRule.onNodeWithTag("icon-style-preview").assert(SemanticsMatcher("Announces artwork transparency") {
            it.config[SemanticsProperties.StateDescription].contains("73%")
        })
        val framesBeforeSolid = frames.size
        updatePreview { cutout.value = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID }
        composeRule.waitUntil(5_000) { frames.size > framesBeforeSolid }
        composeRule.onNodeWithTag("icon-style-preview").assert(SemanticsMatcher("Announces solid fill without transparency") {
            it.config[SemanticsProperties.StateDescription].endsWith("Icon background, Solid fill")
        })
        updatePreview { variant.value = "monochrome" }
        composeRule.waitUntil(5_000) { palettes.distinct().size > 1 }
        composeRule.runOnIdle {
            assertEquals("Only source selection should reload masks", 1, loads)
            assertEquals(persistedRoundness, ConfigManager.getIconRoundnessPercentFromUi())
            assertEquals(persistedSize, ConfigManager.getIconSizePercentFromUi())
            assertEquals(persistedBorder, ConfigManager.getGeneratedIconBorderRatioFromUi(), 0f)
            assertEquals(persistedArtworkRoundness, ConfigManager.getGeneratedArtworkRoundnessPercentFromUi())
            assertEquals(persistedCutout, ConfigManager.getArtworkCutoutFromUi())
            assertEquals(persistedTarget, ConfigManager.getArtworkCutoutTargetFromUi())
            assertEquals(persistedTransparency, ConfigManager.getArtworkCutoutTransparencyFromUi())
        }
    }

    @Test
    fun lawniconsToggleReloadsSourcesAndIdentifiesBundledExampleHonestly() {
        val enabled = mutableStateOf(false)
        val loads = CopyOnWriteArrayList<Boolean>()
        val mask = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    IconStylePreview(
                        0, 0, "material_2025", "tonal_spot", baseChain.withEnabled(IconSource.LAWNICONS, enabled.value), 0,
                        wallpaperSnapshot = wallpaper,
                        loadExamples = { _, chain ->
                            val pack = IconSource.LAWNICONS in chain.enabled
                            loads += pack
                            val source = if (pack) MaskStrategy.SOURCE_LAWNICONS else MaskStrategy.SOURCE_NATIVE
                            listOf(IconStyleExample("sample", null, mask, source, bundledSample = pack))
                        },
                        renderExamples = { apps, _, _, _, _ -> apps.map { mask } },
                    )
                }
            }
        }
        composeRule.waitUntil(5_000) { loads.contains(false) }
        updatePreview { enabled.value = true }
        composeRule.waitUntil(5_000) { loads.contains(true) }
        composeRule.onNodeWithContentDescription("Lawnicons 3 example, Lawnicons 3")
            .assertIsDisplayed()
    }

    @Test
    fun reorderingSourcesReloadsPreviewWithoutChangingPreferences() {
        val sourceChain = mutableStateOf(baseChain)
        val loadedChains = CopyOnWriteArrayList<IconSourceChain>()
        val persistedChain = ConfigManager.getDefaultIconSourceChainFromUi()
        val reordered = baseChain.move(IconSource.GENERATED, -3)
        val mask = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    IconStylePreview(
                        0, 0, "material_2025", "tonal_spot", sourceChain.value, 0,
                        wallpaperSnapshot = wallpaper,
                        loadExamples = { _, chain ->
                            loadedChains += chain
                            listOf(IconStyleExample("style-example", "Example", mask, MaskStrategy.SOURCE_AOSP_LEGACY))
                        },
                        renderExamples = { apps, _, _, _, _ -> apps.map { mask } },
                    )
                }
            }
        }
        composeRule.waitUntil(5_000) { baseChain in loadedChains }
        updatePreview { sourceChain.value = reordered }
        composeRule.waitUntil(5_000) { reordered in loadedChains }
        composeRule.runOnIdle {
            assertEquals(persistedChain, ConfigManager.getDefaultIconSourceChainFromUi())
        }
    }

    @Test
    fun gamePriorityAloneInvalidatesThePreviewWithoutChangingOtherGroups() {
        val games = mutableStateOf(IconSourceChain.GAME_DEFAULT)
        val loaded = CopyOnWriteArrayList<IconSourceChain>()
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    val gameChain = games.value
                    IconStylePreview(
                        0, 0, "material_2025", "tonal_spot", baseChain, 0,
                        mainlandSourceChain = IconSourceChain.MAINLAND_DEFAULT,
                        gameSourceChain = gameChain,
                        wallpaperSnapshot = wallpaper,
                        loadExamples = { _, other ->
                            assertEquals(baseChain, other)
                            loaded += gameChain
                            val source = if (gameChain.enabledInOrder.first() == IconSource.LAWNICONS)
                                MaskStrategy.SOURCE_LAWNICONS else MaskStrategy.SOURCE_PERFECT_ICONS
                            listOf(IconStyleExample("game", "Game", bitmap, source))
                        },
                        renderExamples = { apps, _, _, _, _ -> apps.map { it.bitmap } },
                    )
                }
            }
        }
        fun assertGamePreview(chain: IconSourceChain, title: String) {
            composeRule.waitUntil(5_000) {
                loaded.lastOrNull() == chain &&
                    composeRule.onAllNodesWithTag("icon-preview-game").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("Game, $title").assertIsDisplayed()
        }
        assertGamePreview(IconSourceChain.GAME_DEFAULT, "Lawnicons 3")
        val edited = IconSourceChain.GAME_DEFAULT.move(IconSource.LAWNICONS, 1)
        updatePreview { games.value = edited }
        assertGamePreview(edited, "Perfect Icons")
        updatePreview { games.value = IconSourceChain.GAME_DEFAULT }
        assertGamePreview(IconSourceChain.GAME_DEFAULT, "Lawnicons 3")
        assertEquals(listOf(IconSourceChain.GAME_DEFAULT, edited, IconSourceChain.GAME_DEFAULT), loaded.toList())
    }

    @Test
    fun loadingShowsNoInventedIconAndWallpaperFallbacksAreExplained() {
        val result = CompletableDeferred<List<IconStyleExample>>()
        val previewWallpaper = mutableStateOf(wallpaper.copy(bitmap = null, status = WallpaperStatus.UNAVAILABLE))
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    IconStylePreview(
                        0, 0, "material_2025", "tonal_spot", baseChain, 0,
                        wallpaperSnapshot = previewWallpaper.value,
                        loadExamples = { _, _ -> result.await() },
                        renderExamples = { apps, _, _, _, _ -> apps.map { it.bitmap } },
                    )
                }
            }
        }
        composeRule.onNodeWithText(strings.iconPreviewLoading).assertIsDisplayed()
        composeRule.onNodeWithTag("icon-preview-wallpaper").assertDoesNotExist()
        result.complete(listOf(IconStyleExample("app", "An app", Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888), MaskStrategy.SOURCE_AOSP_LEGACY)))
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-app").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("icon-preview-wallpaper").assertDoesNotExist()
        composeRule.onNodeWithText(strings.iconPreviewUnavailable).assertIsDisplayed()

        composeRule.runOnUiThread { previewWallpaper.value = wallpaper.copy(status = WallpaperStatus.THUMBNAIL) }
        composeRule.onNodeWithTag("icon-preview-wallpaper").assertIsDisplayed()
        composeRule.onNodeWithText(strings.iconPreviewWallpaperThumbnail).assertIsDisplayed()
        composeRule.onNodeWithText(strings.iconPreviewUnavailable).assertDoesNotExist()

        composeRule.runOnUiThread { previewWallpaper.value = wallpaper }
        composeRule.onNodeWithTag("icon-preview-wallpaper").assertIsDisplayed()
        composeRule.onNodeWithText(strings.iconPreviewWallpaperThumbnail).assertDoesNotExist()
    }

    @Test
    fun changingAppsClearsThePreviousIconWhileTheNextAppLoads() {
        val identity = mutableStateOf("first-app")
        val nextApp = CompletableDeferred<List<IconStyleExample>>()
        val mask = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    IconStylePreview(
                        0, 0, "material_2025", "tonal_spot", baseChain, 0,
                        wallpaperSnapshot = wallpaper,
                        previewKey = identity.value,
                        singleIcon = true,
                        loadExamples = { _, _ ->
                            if (identity.value == "first-app") {
                                listOf(IconStyleExample("first-app", "First", mask, MaskStrategy.SOURCE_AOSP_LEGACY))
                            } else nextApp.await()
                        },
                        renderExamples = { apps, _, _, _, _ -> apps.map { it.bitmap } },
                    )
                }
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-first-app").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.runOnUiThread { identity.value = "next-app" }
        composeRule.onNodeWithTag("icon-preview-first-app").assertDoesNotExist()
        composeRule.onNodeWithText(strings.iconPreviewLoading).assertIsDisplayed()
        nextApp.complete(listOf(
            IconStyleExample("next-app", "Next", mask, MaskStrategy.SOURCE_AOSP_LEGACY),
            IconStyleExample("unrelated-app", "Unrelated", mask, MaskStrategy.SOURCE_AOSP_LEGACY),
        ))
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-next-app").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("icon-preview-next-app").assertIsDisplayed()
        composeRule.onNodeWithTag("icon-preview-unrelated-app").assertDoesNotExist()
    }

    @Test
    fun anEmptyReloadRemovesThePreviouslyRenderedApp() {
        val revision = mutableIntStateOf(0)
        val mask = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    IconStylePreview(
                        0, 0, "material_2025", "tonal_spot", baseChain, revision.intValue,
                        wallpaperSnapshot = wallpaper,
                        previewKey = "removed-app",
                        singleIcon = true,
                        loadExamples = { _, _ ->
                            if (revision.intValue == 0) {
                                listOf(IconStyleExample("removed-app", "Removed", mask, MaskStrategy.SOURCE_AOSP_LEGACY))
                            } else emptyList()
                        },
                        renderExamples = { apps, _, _, _, _ -> apps.map { it.bitmap } },
                    )
                }
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-removed-app").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.runOnUiThread { revision.intValue++ }
        composeRule.onNodeWithTag("icon-preview-removed-app").assertDoesNotExist()
        composeRule.onNodeWithText(strings.iconPreviewEmpty).assertIsDisplayed()
    }

    @Test
    fun failedReloadRemovesThePreviouslyRenderedSourceAndShowsTheError() {
        val revision = mutableIntStateOf(0)
        val mask = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    IconStylePreview(
                        0, 0, "material_2025", "tonal_spot", baseChain, revision.intValue,
                        wallpaperSnapshot = wallpaper,
                        previewKey = "test-app",
                        singleIcon = true,
                        loadExamples = { _, _ ->
                            if (revision.intValue > 0) error("Temporary source failure")
                            listOf(IconStyleExample("test-app", "Test", mask, MaskStrategy.SOURCE_NATIVE))
                        },
                        renderExamples = { apps, _, _, _, _ -> apps.map { it.bitmap } },
                    )
                }
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("icon-preview-test-app").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.runOnUiThread { revision.intValue++ }
        composeRule.onNodeWithTag("icon-preview-test-app").assertDoesNotExist()
        composeRule.onNodeWithText(strings.iconPreviewError).assertIsDisplayed()
    }

    @Test
    fun previewDescribesBorderOnlyWhenItsRealSourceCanAdjustIt() {
        val source = mutableStateOf<Int?>(MaskStrategy.SOURCE_NATIVE)
        val assetRevision = mutableIntStateOf(0)
        val mask = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        composeRule.setContent {
            MonoIconTheme(seedColor = 0, paletteStyle = ThemePaletteStyle.TonalSpot) {
                CompositionLocalProvider(LocalStrings provides strings) {
                    IconStylePreview(
                        12, 34, "material_2025", "tonal_spot", baseChain, 0,
                        wallpaperSnapshot = wallpaper,
                        sourceAssetRevision = assetRevision.intValue.toLong(),
                        generatedIconBorderRatio = 0.56f,
                        loadExamples = { _, _ ->
                            listOf(IconStyleExample("test-app", "Test", mask, source.value))
                        },
                        renderExamples = { apps, _, _, _, _ -> apps.map { it.bitmap } },
                    )
                }
            }
        }
        val geometry = strings.iconRoundness + ": 12%, " + strings.iconSize + ": 34%"
        val sources = listOf(
            MaskStrategy.SOURCE_NATIVE to "App native",
            MaskStrategy.SOURCE_PERFECT_ICONS to "Perfect Icons",
            MaskStrategy.SOURCE_LAWNICONS to "Lawnicons 3",
            MaskStrategy.SOURCE_AOSP_ADAPTIVE to "MonoIcon generated",
            MaskStrategy.SOURCE_HYPER_OS to "HyperOS stock icon",
            null to "Original app icon",
        )
        for ((value, label) in sources) {
            composeRule.runOnUiThread {
                source.value = value
                assetRevision.intValue++
            }
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("icon-preview-test-app").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("Test, $label").assertIsDisplayed()
            val expected = geometry + if (value == MaskStrategy.SOURCE_AOSP_ADAPTIVE || value == MaskStrategy.SOURCE_HYPER_OS)
                ", " + strings.iconBorderSize + ": 56%, Artwork roundness: 0%" else ""
            composeRule.onNodeWithTag("icon-style-preview").assert(SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription, expected))
        }
    }
}
