package com.jerrey.monoicon.hook

import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.logging.LogcatLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HyperOs4ThemeRenderTest {
    @get:Rule val temp = TemporaryFolder()
    private val black = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAAAAAA6fptVAAAACklEQVR4nGNgAAAAAgABSK+kcQAAAABJRU5ErkJggg==")
    private val white = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAAAAAA6fptVAAAACklEQVR4nGP4DwABAQEAsTj2FAAAAABJRU5ErkJggg==")

    @Test fun packageCacheChangesWithStylePaletteAndBaseOrSplitUpdates() {
        val style = EffectiveIconStyle(IconSourceChain.DEFAULT, 50, 10, 100)
        fun stamp(environment: String = "light", appearance: EffectiveIconStyle = style, version: Long = 1L,
                  updated: Long = 100L, base: String = "/base.apk", splits: Array<String>? = null,
                  nonSystemApp: Boolean = true) =
            HyperOs4ThemeRenderer.apkStamp(environment, appearance, version, updated, base, splits, nonSystemApp)
        val initial = stamp()
        assertEquals(initial, stamp(splits = emptyArray()))
        assertNotEquals(initial, stamp("other-wallpaper"))
        assertEquals(3, (listOf(initial) + IconArtwork.entries.map { stamp(appearance = style.copy(artwork = it)) }).distinct().size)
        val cutoutStamps = ArtworkCutoutTarget.entries.map {
            stamp(appearance = style.copy(artworkCutout = true, artworkCutoutTarget = it))
        }
        assertEquals(ArtworkCutoutTarget.entries.size + 1, (cutoutStamps + initial).distinct().size)
        val solid = style.copy(artworkCutout = true, artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID)
        assertEquals(initial, stamp(appearance = solid, nonSystemApp = false))
        assertNotEquals(stamp(appearance = solid), stamp(appearance = solid, nonSystemApp = false))
        for (target in ArtworkCutoutTarget.entries) {
            val active = style.copy(artworkCutout = true, artworkCutoutTarget = target)
            assertEquals(target == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID,
                stamp(appearance = active) != stamp(appearance = active, nonSystemApp = false))
            assertEquals(target == ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT,
                stamp(appearance = active) != stamp(appearance = active.copy(artworkCutoutTransparency = 80)))
        }
        assertEquals(initial, stamp(appearance = style.copy(artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND)))
        assertNotEquals(initial, stamp(appearance = style.copy(sourceChain = IconSourceChain(enabled = setOf(IconSource.GENERATED)))))
        assertNotEquals(initial, stamp(updated = 101L))
        assertNotEquals(initial, stamp(version = 2L))
        assertNotEquals(initial, stamp(base = "/reinstalled/base.apk"))
        assertNotEquals(initial, stamp(splits = arrayOf("/feature.apk")))
    }

    @Test fun pinnedShortcutArtworkNeverReplacesThePackageOrUnrelatedActivities() {
        val tile = temp.newFile()
        for (shortcut in HyperOs4Shortcut.catalog.values) {
            val unrelated = mapOf("${shortcut.pkg}.Other" to temp.newFile())
            assertTrue(shortcut.entries(unrelated).isEmpty())
            val entries = shortcut.entries(unrelated + (shortcut.activity to tile))
            assertEquals(mapOf(shortcut.path to tile), entries)
            assertFalse(entries.containsKey("res/drawable-xxhdpi/${shortcut.pkg}.png"))
        }
    }

    @Test fun onlyFullModeSwitchesCanUseTheSecondWriter() {
        val budget = 256L * 1024 * 1024
        val change = ThemeRenderPlan(emptySet(), fullScan = true, modeSwitch = true)
        assertTrue(change.parallelSwitch(100, 4, budget))
        assertFalse(change.parallelSwitch(1, 4, budget))
        assertFalse(change.parallelSwitch(100, 1, budget))
        assertFalse(change.parallelSwitch(100, 4, 128L * 1024 * 1024))
        assertFalse(ThemeRenderPlan(emptySet(), fullScan = true).parallelSwitch(100, 4, budget))
        assertFalse(ThemeRenderPlan(emptySet(), modeSwitch = true).parallelSwitch(100, 4, budget))
    }

    @Test fun twoWritersPreservePackageOrderAndLogScopeWithoutSharingPixels() {
        val names = (1..60).map { "sample.package$it" }
        val writers = ConcurrentHashMap.newKeySet<ThemePngWriter>()
        val seen = ConcurrentHashMap.newKeySet<String>()
        val bothReady = CyclicBarrier(2)
        val result = LogcatLogger.scoped("test-switch") {
            HyperOs4ThemeRenderer.renderPackages(names, parallel = true, isCurrent = { true }) { name, writer ->
                if (writers.add(writer)) bothReady.await(5, TimeUnit.SECONDS)
                assertEquals("test-switch", LogcatLogger.currentScope)
                assertTrue(seen.add(name))
                mapOf(name to File(name))
            }
        }
        assertEquals(2, writers.size)
        assertEquals(names, result?.keys?.toList())
        for (name in names) assertEquals(File(name), result?.get(name)?.get(name))
    }

    @Test fun cancelledOrFailedWorkNeverReturnsAPartialArchive() {
        val names = (1..100).map { "sample.package$it" }
        for (parallel in listOf(false, true)) {
            val count = AtomicInteger()
            assertNull(HyperOs4ThemeRenderer.renderPackages(names, parallel, { count.get() < 4 }) { _, _ ->
                count.incrementAndGet()
                emptyMap()
            })
            assertTrue(count.get() in 4..5)
            val live = AtomicInteger()
            assertThrows(IOException::class.java) {
                HyperOs4ThemeRenderer.renderPackages(names, parallel, { true }) { name, _ ->
                    live.incrementAndGet()
                    try {
                        if (name == names[1]) throw IOException("Broken PNG")
                        emptyMap()
                    } finally {
                        live.decrementAndGet()
                    }
                }
            }
            assertEquals(0, live.get())
        }
    }

    @Test fun packageArtworkKeepsTheIndependentLauncherActivityEntries() {
        val pkg = "com.example"
        val packageIcon = File("package")
        val main = File("main")
        val alternate = File("alternate")
        val entries = ThemeIconEntries.entries(pkg, ".Main",
            linkedMapOf(".Main" to main, ".Alternate" to alternate), packageIcon)
        val prefix = "res/drawable-xxhdpi/$pkg"
        assertEquals(mapOf("$prefix.png" to packageIcon, "$prefix.Main.png" to main,
            "$prefix.Alternate.png" to alternate), entries)
    }

    @Test fun activityEntriesPreserveCaseAndThePrimaryLaunchAlias() {
        val pkg = "com.MobileTicket"
        val main = File("main")
        val other = File("second")
        val foreign = File("foreign")
        val icons = ThemeIconEntries.entries(pkg, ".Main", linkedMapOf(
            ".Secondary" to other, ".Main" to main, "com.MobileTicketing.External" to foreign))
        val prefix = "res/drawable-xxhdpi/$pkg"
        assertEquals(mapOf("$prefix.png" to main, "$prefix.Main.png" to main,
            "$prefix.Secondary.png" to other, "$prefix#com.MobileTicketing.External.png" to foreign), icons)
        assertTrue(ThemeIconEntries.entries(pkg, ".Removed", emptyMap()).isEmpty())
        assertEquals(other, ThemeIconEntries.entries(pkg, ".Removed", mapOf(".Secondary" to other))["$prefix.png"])
    }

    @Test fun keepsPackageFallbackWhenActivityCannotBeStoredInOneZipEntry() {
        val pkg = "com.example"
        val main = File("main")
        val alternate = File("alternate")
        val mainAlias = "$pkg.Bad/Name"
        val rendered = linkedMapOf(
            mainAlias to main,
            "$pkg.Bad\\Name" to alternate,
            "$pkg.Bad\tName" to alternate,
            "$pkg.Bad\nName" to alternate,
            "$pkg.\uD800" to alternate,
            "$pkg." + "a".repeat(1024) to alternate,
            "$pkg.Main" to alternate,
        )
        val prefix = "res/drawable-xxhdpi/$pkg"
        assertEquals(mapOf("$prefix.png" to main, "$prefix.Main.png" to alternate),
            ThemeIconEntries.entries(pkg, mainAlias, rendered))
    }

    @Test fun sharesCachedRendersAcrossBatchesAndReplacesOnlyTheRequestedPackage() {
        val cacheDirectory = temp.newFolder()
        val first = ThemePngCache(cacheDirectory, temp.newFolder())
        val previous = first.png("com.example", "component", false) { it.writeBytes(black); true }!!
        first.png("com.example.extra", "other", false) { it.writeBytes(black); true }
        val next = ThemePngCache(cacheDirectory, temp.newFolder())
        val hit = next.png("com.example", "component", false) { error("cache hit rendered again") }
        assertArrayEquals(black, hit!!.readBytes())
        val forced = ThemePngCache(cacheDirectory, temp.newFolder()).png("com.example", "component", true) {
            it.writeBytes(white)
            true
        }
        assertArrayEquals(white, forced!!.readBytes())
        assertArrayEquals(black, previous.readBytes())
        first.retain("com.example", emptySet())
        assertFalse(File(cacheDirectory, "com.example").exists())
        assertTrue(File(cacheDirectory, "com.example.extra/other.png").isFile)
        assertArrayEquals(white, forced.readBytes())
    }

    @Test fun switchingModesRetainsOnlyTheLatestPngForEachMode() {
        val directory = temp.newFolder()
        val pkg = "com.example"
        fun cache(dark: Boolean) = ThemePngCache.forMode(directory, temp.newFolder(), dark)
        fun write(dark: Boolean, key: String, bytes: ByteArray) = cache(dark).apply {
            png(pkg, key, false) { it.writeBytes(bytes); true }
            retain(pkg, setOf(key))
            retainPackages(setOf(pkg))
        }
        write(false, "light", white)
        write(true, "dark", black)
        write(true, "dark-v2", black)
        val light = cache(false).png(pkg, "light", false) { error("light cache lost") }
        val dark = cache(true).png(pkg, "dark-v2", false) { error("dark cache lost") }
        assertArrayEquals(white, light!!.readBytes())
        assertArrayEquals(black, dark!!.readBytes())
        assertEquals(null, cache(true).png(pkg, "dark", false) { false })
        cache(true).retain(pkg, emptySet())
        assertEquals(null, cache(true).png(pkg, "dark-v2", false) { false })
        assertArrayEquals(white, cache(false).png(pkg, "light", false) { error("wrong cache cleared") }!!.readBytes())
    }

    @Test fun failedReplacementLeavesThePreviousCompletePng() {
        val root = temp.newFolder()
        val first = ThemePngCache(root, temp.newFolder())
        first.png("com.example", "component", false) { it.writeBytes(black); true }
        val next = ThemePngCache(root, temp.newFolder())
        try {
            next.png("com.example", "component", true) {
                it.writeText("partial")
                throw IOException("render interrupted")
            }
            error("expected render failure")
        } catch (_: IOException) {}
        val result = next.png("com.example", "component", false) { error("previous cache lost") }
        assertArrayEquals(black, result!!.readBytes())
    }

    @Test fun truncatedCachedImageIsRenderedAgain() {
        val root = temp.newFolder()
        val cache = ThemePngCache(root, temp.newFolder())
        val dir = File(root, "com.example")
        assertTrue(dir.mkdir())
        File(dir, "component.png").writeBytes(black.copyOf(black.size - 4))
        val image = cache.png("com.example", "component", false) { it.writeBytes(white); true }
        assertArrayEquals(white, image!!.readBytes())
    }

    @Test fun manualRefreshReplacesCachedFallbackButOrdinaryScanCanReuseIt() {
        val root = temp.newFolder()
        val pkg = "demo.app"
        val key = "unchanged-input"
        val staged = ThemePngCache(root, temp.newFolder()).png(pkg, key, false) { it.writeBytes(black); true }!!
        val scan = ThemeRenderPlan(emptySet(), fullScan = true)
        val manual = ThemeRenderPlan(emptySet(), forceRefresh = true)
        assertTrue(scan.full && manual.full)
        assertEquals(null, manual.selection)
        fun render(plan: ThemeRenderPlan) = ThemePngCache(root, temp.newFolder()).png(pkg, key, plan.redraw(pkg)) {
            it.writeBytes(white)
            true
        }!!.readBytes()
        assertArrayEquals(black, render(scan))
        assertArrayEquals(white, render(manual))
        assertArrayEquals(white, render(scan))
        assertArrayEquals(black, staged.readBytes())
    }

    @Test fun scanCoalescedWithAPackageEventForcesOnlyTheChangedPackage() {
        val changed = setOf("demo.app")
        val incremental = ThemeRenderPlan(changed)
        assertEquals(changed, incremental.selection)
        assertTrue(incremental.redraw("demo.app"))
        val combined = ThemeRenderPlan(changed, fullScan = true)
        assertEquals(null, combined.selection)
        assertTrue(combined.redraw("demo.app"))
        assertFalse(combined.redraw("demo.other"))
        assertTrue(ThemeRenderPlan(changed, fullScan = true, forceRefresh = true).redraw("demo.other"))
    }
}
