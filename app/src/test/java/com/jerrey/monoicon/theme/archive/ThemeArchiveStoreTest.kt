package com.jerrey.monoicon.theme.archive

import com.jerrey.monoicon.hook.ThemeIconEntries
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.DataOutputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ThemeArchiveStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private val theme by lazy { temporary.newFolder("theme") }
    private val state by lazy { temporary.newFolder("state") }
    private val live get() = File(theme, "icons")
    private val draw = "res/drawable-xxhdpi/"
    private val parent = "com.Example"
    private val child = "com.Example.pro"
    private val defaultIcon = DefaultIconSetting(null)

    private fun store(setting: DefaultIconSetting = defaultIcon, sync: (File) -> Unit = {},
                      refresh: () -> String? = setting::refresh) =
        ThemeArchiveStore(live, state, { _, _ -> }, sync, refresh,
            readDefaultIcon = { setting.value }, writeDefaultIcon = setting::write)

    private fun png(value: Int) = temporary.newFile().apply {
        DataOutputStream(outputStream()).use { out ->
            fun chunk(type: String, data: ByteArray) {
                val body = type.toByteArray() + data
                out.writeInt(data.size)
                out.write(body)
                out.writeInt(CRC32().also { it.update(body) }.value.toInt())
            }
            out.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
            chunk("IHDR", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 1, 8, 0, 0, 0, 0))
            val pixel = ByteArrayOutputStream()
            DeflaterOutputStream(pixel).use { it.write(byteArrayOf(0, value.toByte())) }
            chunk("IDAT", pixel.toByteArray())
            chunk("IEND", byteArrayOf())
        }
    }

    private fun patch(packages: Map<String, Map<String, File>>) =
        temporary.newFile().also { ThemeIconZip.writePatch(it, packages) }

    private fun one(pkg: String, icon: File) = patch(mapOf(pkg to mapOf("$draw$pkg.png" to icon)))

    private fun original(vararg entries: Pair<String, String>): ByteArray {
        ZipOutputStream(live.outputStream()).use { zip ->
            zip.setComment("Existing theme")
            for ((name, value) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
        return live.readBytes()
    }

    private fun content(name: String): ByteArray = ZipFile(live).use { zip ->
        zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
    }

    private class DefaultIconSetting(var value: String?) {
        val writes = mutableListOf<String?>()
        val refreshValues = mutableListOf<String?>()
        var refreshSucceeds = true
        var writeFailure = false

        fun write(newValue: String?) {
            if (writeFailure) throw IOException("Settings provider unavailable")
            writes.add(newValue)
            value = newValue
        }

        fun refresh(): String? {
            refreshValues.add(value)
            return if (refreshSucceeds) null else "Configuration unavailable"
        }
    }

    @Test fun patchKeepsAliasBytesAcrossSmallAndStreamingEntries() {
        val small = png(42)
        val large = png(7).apply {
            // Insert a valid ancillary PNG chunk just before IEND to exceed the transfer buffer.
            val bytes = readBytes()
            DataOutputStream(outputStream()).use { out ->
                out.write(bytes, 0, bytes.size - 12)
                val body = "miOn".toByteArray() + ByteArray(65536)
                out.writeInt(body.size - 4)
                out.write(body)
                out.writeInt(CRC32().also { it.update(body) }.value.toInt())
                out.write(bytes, bytes.size - 12, 12)
            }
        }
        val images = linkedMapOf(
            "$draw$parent.png" to small,
            "$draw$parent.Main.png" to small,
            "$draw$parent.Large.png" to large,
            "$draw$parent.Other.png" to small,
        )
        val update = patch(mapOf(parent to images))
        val archive = store()
        assertTrue(archive.apply(update, true).changed)
        for ((name, image) in images) assertArrayEquals(image.readBytes(), content(name))
        assertFalse(archive.apply(update, false).changed)
        assertTrue(archive.restore().changed)
        assertFalse(live.exists())
    }

    @Test fun patchRejectsBadHeaderAndTailOnBufferedPath() {
        for (offset in listOf(0, 12, 16, -1)) {
            val image = png(1)
            val data = image.readBytes()
            val index = if (offset < 0) data.size + offset else offset
            data[index] = (data[index].toInt() xor 0x40).toByte()
            image.writeBytes(data)
            assertFalse(ThemeIconZip.isRenderedPng(image))
            assertThrows(IllegalArgumentException::class.java) { one(parent, image) }
        }
    }

    @Test fun appliesThirdPartyModeBeforeRefreshAndRestoresTheOriginalValueExactly() {
        val update = one(parent, png(1))
        for (startingValue in listOf("0", null, "1")) {
            val setting = DefaultIconSetting(startingValue)
            assertTrue(store(setting).apply(update, true).refreshSucceeded)
            assertEquals("1", setting.value)
            assertFalse(store(setting).apply(update, true).changed)
            assertTrue(store(setting).restore().refreshSucceeded)
            assertEquals(startingValue, setting.value)
            assertFalse(store(setting).restore().changed)
            assertEquals(listOf("1", startingValue), setting.refreshValues)
            assertEquals(if (startingValue == "1") emptyList() else listOf("1", startingValue), setting.writes)
            assertFalse(live.exists())
        }
    }

    @Test fun unchangedArchiveRepairsTheLauncherModeAndKeepsTheOriginalSetting() {
        val baseline = original("metadata.xml" to "previous theme")
        val setting = DefaultIconSetting(null)
        val update = one(parent, png(1))
        assertTrue(store(setting).apply(update, true).refreshSucceeded)
        val published = Files.createLink(File(temporary.root, "published.icons").toPath(), live.toPath())

        // A quick toggle can leave the same archive installed while the mode resets.
        setting.value = "0"
        assertEquals(ThemeArchiveResult(true, true, refreshSent = true), store(setting).apply(update, true))
        assertTrue(Files.isSameFile(published, live.toPath()))
        assertEquals(ThemeArchiveResult(false, true), store(setting).reconcileIconMode())
        assertEquals(listOf("1", "1"), setting.writes)
        assertEquals(listOf("1", "1"), setting.refreshValues)

        assertTrue(store(setting).restore().refreshSucceeded)
        assertNull(setting.value)
        assertArrayEquals(baseline, live.readBytes())
    }

    @Test fun reenableRetriesWhenTheSystemRefreshResetsTheIconMode() {
        val setting = DefaultIconSetting(null)
        val update = one(parent, png(1))
        val initial = store(setting)
        assertTrue(initial.apply(update, true).refreshSucceeded)
        assertTrue(initial.restore().refreshSucceeded)
        assertNull(setting.value)

        val resetOnRefresh = store(setting, refresh = {
            setting.refresh()
            setting.value = "0"
            null
        })
        assertFalse(resetOnRefresh.apply(update, true).refreshSucceeded)
        assertEquals(ThemeArchiveStatus.ACTIVE, initial.status())
        val reopened = store(setting)
        assertEquals(ThemeArchiveResult(true, true, refreshSent = true), reopened.reconcileIconMode())
        assertEquals(listOf("1", null, "1", "1"), setting.refreshValues)
        assertTrue(reopened.restore().refreshSucceeded)
        assertNull(setting.value)
    }

    @Test fun iconModeReconciliationLeavesExternalArchivesAndSettingsIntact() {
        val setting = DefaultIconSetting("0")
        val store = store(setting)
        assertEquals(ThemeArchiveResult(false, true), store.reconcileIconMode())
        assertTrue(store.apply(one(parent, png(1)), true).refreshSucceeded)

        val external = original("metadata.xml" to "another theme")
        setting.value = "0"
        assertThrows(ThemeArchiveConflictException::class.java) { store.reconcileIconMode() }
        assertEquals("0", setting.value)
        assertEquals(listOf("1"), setting.writes)
        assertEquals(listOf("1"), setting.refreshValues)
        assertArrayEquals(external, live.readBytes())
    }

    @Test fun sharedThemeRefreshUsesTheManagedModeEvenWhenTheIconArchiveIsUnchanged() {
        val setting = DefaultIconSetting("1")
        val store = store(setting)
        assertTrue(store.apply(one(parent, png(1)), true).refreshSucceeded)
        setting.value = "0"

        assertEquals(ThemeArchiveResult(true, true, refreshSent = true), store.reconcileIconMode(forceRefresh = true))
        assertEquals(ThemeArchiveResult(false, true, refreshSent = true), store.reconcileIconMode(forceRefresh = true))
        assertEquals(listOf("1"), setting.writes)
        assertEquals(listOf("1", "1", "1"), setting.refreshValues)
        assertTrue(store.restore().refreshSucceeded)
        assertEquals("1", setting.value)
    }

    @Test fun failedForcedRefreshRetriesWithoutReplacingTheInstalledIcons() {
        val setting = DefaultIconSetting("1")
        val store = store(setting)
        val update = one(parent, png(1))
        assertTrue(store.apply(update, true).refreshSucceeded)
        val published = Files.createLink(File(temporary.root, "published.icons").toPath(), live.toPath())

        setting.refreshSucceeds = false
        assertEquals(ThemeArchiveResult(false, false, "Configuration unavailable"), store.reconcileIconMode(forceRefresh = true))
        setting.refreshSucceeds = true
        val reopened = store(setting)
        assertEquals(ThemeArchiveResult(false, true, refreshSent = true), reopened.apply(update, true))
        assertEquals(ThemeArchiveResult(false, true), reopened.reconcileIconMode())
        assertEquals(listOf("1", "1", "1"), setting.refreshValues)
        assertTrue(setting.writes.isEmpty())
        assertTrue(Files.isSameFile(published, live.toPath()))
    }

    private fun installWithLegacyJournal(update: File): ByteArray {
        ThemeIconZip.merge(null, null, update, true, live)
        val previousBytes = live.readBytes()
        val sha = ThemeIconZip.hex(MessageDigest.getInstance("SHA-256").digest(previousBytes))
        File(state, "state-v1").writeText("-\n$sha\n$sha\n0")
        return previousBytes
    }

    @Test fun previousFourLineJournalUpgradesWithUnchangedPngs() {
        val update = one(parent, png(1))
        val previousBytes = installWithLegacyJournal(update)
        val setting = DefaultIconSetting("0")
        assertEquals(ThemeArchiveStatus.ACTIVE, store(setting).status())
        assertTrue(store(setting).apply(update, true).refreshSucceeded)
        assertArrayEquals(previousBytes, live.readBytes())
        assertEquals(listOf("1"), setting.refreshValues)
        assertFalse(store(setting).apply(update, true).changed)
        assertEquals(listOf("1"), setting.refreshValues)
        assertTrue(store(setting).restore().refreshSucceeded)
        assertEquals(listOf("1", "0"), setting.writes)
        assertEquals(listOf("1", "0"), setting.refreshValues)
    }

    @Test fun restoringLegacyInstallationLeavesUnmanagedSettingUntouched() {
        installWithLegacyJournal(one(parent, png(1)))
        val setting = DefaultIconSetting("1")
        assertTrue(store(setting).restore().refreshSucceeded)
        assertFalse(live.exists())
        assertTrue(setting.writes.isEmpty())
        assertEquals("1", setting.value)
    }

    @Test fun retriesRefreshOnBothTransitionsWithoutWritingTheSettingTwice() {
        val update = one(parent, png(1))
        val setting = DefaultIconSetting(null)
        setting.refreshSucceeds = false
        assertEquals("Configuration unavailable", store(setting).apply(update, true).refreshFailure)
        assertEquals("1", setting.value)
        setting.refreshSucceeds = true
        assertTrue(store(setting).apply(update, true).refreshSucceeded)
        setting.refreshSucceeds = false
        assertEquals("Configuration unavailable", store(setting).restore().refreshFailure)
        assertNull(setting.value)
        setting.refreshSucceeds = true
        assertTrue(store(setting).restore().refreshSucceeded)
        assertEquals(listOf("1", null), setting.writes)
        assertEquals(listOf("1", "1", null, null), setting.refreshValues)
    }

    @Test fun failedSettingWritesCanBeRetriedAfterReopeningTheStore() {
        val update = one(parent, png(1))
        val setting = DefaultIconSetting("0")
        setting.writeFailure = true
        assertThrows(IOException::class.java) { store(setting).apply(update, true) }
        assertEquals("0", setting.value)
        assertTrue(setting.refreshValues.isEmpty())
        setting.writeFailure = false
        assertTrue(store(setting).apply(update, true).refreshSucceeded)
        setting.writeFailure = true
        assertThrows(IOException::class.java) { store(setting).restore() }
        assertEquals("1", setting.value)
        assertEquals(listOf("1"), setting.refreshValues)
        setting.writeFailure = false
        assertTrue(store(setting).restore().refreshSucceeded)
        assertEquals("0", setting.value)
        assertEquals(listOf("1", "0"), setting.refreshValues)
        assertEquals(listOf("1", "0"), setting.writes)
        assertFalse(File(state, "state-v1").exists())
    }

    @Test fun traceFailuresCannotInterruptArchivePublicationOrRefresh() {
        val messages = mutableListOf<String>()
        val store = ThemeArchiveStore(live, state, { _, _ -> }, {}, defaultIcon::refresh,
            { defaultIcon.value }, defaultIcon::write, onTrace = {
                messages += it
                throw IOException("Diagnostic sink unavailable")
            })
        val patch = one(parent, png(1))
        assertTrue(store.apply(patch, true).refreshSent)
        assertEquals(ThemeArchiveStatus.ACTIVE, store.status())
        assertFalse(store.apply(patch, true).refreshSent)
        assertTrue(store.reconcileIconMode(forceRefresh = true).refreshSent)
        assertTrue(messages.any { "change=INSTALL" in it })
        assertTrue(messages.any { "change=NONE" in it })
        assertTrue(messages.any { "force=true" in it })
        assertEquals(2, messages.count { "delivered=true" in it })
    }

    @Test fun unconfirmedSettingWriteKeepsThemeRefreshPending() {
        val update = one(parent, png(1))
        val setting = DefaultIconSetting(null)
        val ignoredWrite = ThemeArchiveStore(live, state, { _, _ -> }, {}, setting::refresh,
            readDefaultIcon = { setting.value }, writeDefaultIcon = {})
        assertThrows(IOException::class.java) { ignoredWrite.apply(update, true) }
        assertTrue(setting.refreshValues.isEmpty())
        assertTrue(store(setting).apply(update, true).refreshSucceeded)
        assertEquals(listOf("1"), setting.refreshValues)
        assertTrue(store(setting).restore().refreshSucceeded)
        assertNull(setting.value)
    }

    @Test fun restoresOriginalArchiveWhilePreservingAnExternalChangeToTheSetting() {
        val baseline = original("metadata.xml" to "previous theme")
        val setting = DefaultIconSetting(null)
        store(setting).apply(one(parent, png(1)), true)
        setting.value = "0"
        assertTrue(store(setting).restore().refreshSucceeded)
        assertEquals("0", setting.value)
        assertEquals(listOf("1"), setting.writes)
        assertArrayEquals(baseline, live.readBytes())
    }

    @Test fun partialUpdatesUseExactOwnersAndRestoreOriginalEntries() {
        val parentName = "$draw$parent.png"
        val childName = "$draw$child.png"
        val component = "$draw$parent#outside.Launcher.png"
        val config = "transform_config.xml"
        val original = original(parentName to "stock", config to "existing mapping", "fancy_icons/clock/manifest.xml" to "clock")
        val a = png(1)
        val b = png(2)
        val s = store()
        val initial = patch(mapOf(parent to mapOf(parentName to a, component to a), child to mapOf(childName to b)))
        assertTrue(s.apply(initial, true).changed)
        assertEquals(ThemeArchiveStatus.ACTIVE, s.status())
        assertFalse(s.apply(initial, true).changed)
        assertEquals("existing mapping", content(config).decodeToString())
        assertArrayEquals(a.readBytes(), content(component))
        assertTrue(s.apply(patch(mapOf(parent to emptyMap())), false).changed)
        assertEquals("stock", content(parentName).decodeToString())
        assertArrayEquals(b.readBytes(), content(childName))
        assertNull(ZipFile(live).use { it.getEntry(component) })
        assertEquals("clock", content("fancy_icons/clock/manifest.xml").decodeToString())
        assertTrue(s.apply(patch(emptyMap()), true).changed)
        assertEquals(ThemeArchiveStatus.INACTIVE, s.status())
        assertArrayEquals(original, live.readBytes())
    }

    @Test fun launcherAliasesRoundTripThroughFullAndIncrementalSync() {
        val baseline = original("metadata.xml" to "stock")
        val main = png(1)
        val alternate = png(2)
        val stockApp = png(3)
        val updatedApp = png(4)
        val mainAlias = "$parent.1-Launcher"
        val alternateAlias = "outside.home.Launcher-Night"
        val entries = ThemeIconEntries.entries(parent, mainAlias,
            linkedMapOf(alternateAlias to alternate, mainAlias to main))
        val s = store()

        assertTrue(s.apply(patch(mapOf(parent to entries, child to mapOf("$draw$child.png" to stockApp))), true).changed)
        assertTrue(s.apply(one(child, updatedApp), false).changed)
        assertArrayEquals(main.readBytes(), content("$draw$parent.png"))
        assertArrayEquals(main.readBytes(), content("$draw$mainAlias.png"))
        assertArrayEquals(alternate.readBytes(), content("$draw$parent#$alternateAlias.png"))
        assertArrayEquals(updatedApp.readBytes(), content("$draw$child.png"))

        assertTrue(s.restore().changed)
        assertArrayEquals(baseline, live.readBytes())
    }

    @Test fun stockThemeWithoutIconsAndFailedRefreshCanBeRetried() {
        var refreshed = false
        val s = store { if (refreshed) null else "Notification failed" }
        val update = one(parent, png(1))
        assertEquals(ThemeArchiveResult(true, false, "Notification failed"), s.apply(update, true))
        refreshed = true
        assertEquals(ThemeArchiveResult(false, true, refreshSent = true), s.apply(update, true))
        refreshed = false
        assertEquals(ThemeArchiveResult(true, false, "Notification failed"), s.restore())
        assertFalse(live.exists())
        refreshed = true
        assertEquals(ThemeArchiveResult(false, true, refreshSent = true), s.restore())
        assertFalse(File(state, "state-v1").exists())
    }

    @Test fun disableAfterSystemRemovesTheArchiveRestoresTheOriginalSetting() {
        val s = store()
        s.apply(one(parent, png(1)), true)
        assertTrue(live.delete())
        assertEquals(ThemeArchiveStatus.CONFLICT, s.status())
        assertThrows(ThemeArchiveConflictException::class.java) { s.apply(one(parent, png(2)), true) }
        assertEquals(ThemeArchiveResult(true, true, refreshSent = true), store().restore())
        assertNull(defaultIcon.value)
        assertEquals(listOf("1", null), defaultIcon.writes)
        assertEquals(listOf("1", null), defaultIcon.refreshValues)
        assertFalse(live.exists())
        assertFalse(File(state, "state-v1").exists())
        assertEquals(ThemeArchiveStatus.INACTIVE, s.status())
    }

    @Test fun disableAfterUserRestoresOriginalBytesPreservesTheExistingInode() {
        val baseline = original("settings.xml" to "stock")
        val update = one(parent, png(1))
        for (externalValue in listOf("1", "0", null)) {
            val setting = DefaultIconSetting("0")
            val s = store(setting)
            s.apply(update, true)
            live.writeBytes(baseline)
            val restored = Files.createLink(File(temporary.root, "restored-$externalValue").toPath(), live.toPath())
            setting.value = externalValue
            assertEquals(ThemeArchiveStatus.CONFLICT, s.status())
            val needsWrite = externalValue == "1"
            assertEquals(ThemeArchiveResult(needsWrite, true, refreshSent = needsWrite), s.restore())
            val expectedChanges = if (needsWrite) listOf("1", "0") else listOf("1")
            assertEquals(expectedChanges, setting.writes)
            assertEquals(expectedChanges, setting.refreshValues)
            assertEquals(if (needsWrite) "0" else externalValue, setting.value)
            assertTrue(Files.isSameFile(restored, live.toPath()))
            assertArrayEquals(baseline, live.readBytes())
            assertEquals(ThemeArchiveStatus.INACTIVE, s.status())
        }
    }

    @Test fun retriesSettingCleanupAfterExternalArchiveRemovalWithoutRecreatingTheArchive() {
        val setting = DefaultIconSetting("0")
        store(setting).apply(one(parent, png(1)), true)
        assertTrue(live.delete())
        setting.writeFailure = true
        assertThrows(IOException::class.java) { store(setting).restore() }
        assertEquals("1", setting.value)
        assertEquals(listOf("1"), setting.refreshValues)
        assertTrue(File(state, "state-v1").exists())
        setting.writeFailure = false
        setting.refreshSucceeds = false
        assertFalse(store(setting).restore().refreshSucceeded)
        assertEquals("0", setting.value)
        setting.refreshSucceeds = true
        assertTrue(store(setting).restore().refreshSucceeded)
        assertEquals(listOf("1", "0"), setting.writes)
        assertEquals(listOf("1", "0", "0"), setting.refreshValues)
        assertFalse(live.exists())
        assertFalse(File(state, "state-v1").exists())
    }

    @Test fun packageAndActivitySharingANameSurviveIncrementalChanges() {
        val name = "$draw$child.png"
        val parentActivity = png(1)
        val updatedActivity = png(2)
        val childApp = png(3)
        val s = store()
        val initial = patch(mapOf(parent to mapOf(name to parentActivity), child to mapOf(name to childApp)))
        s.apply(initial, true)
        assertArrayEquals(childApp.readBytes(), content(name))
        s.apply(patch(mapOf(parent to mapOf(name to updatedActivity))), false)
        assertArrayEquals(childApp.readBytes(), content(name))
        s.apply(patch(mapOf(child to emptyMap())), false)
        assertArrayEquals(updatedActivity.readBytes(), content(name))
        s.apply(one(child, childApp), false)
        assertArrayEquals(childApp.readBytes(), content(name))
    }

    @Test fun externalThemeRequiresExplicitAdoptionAndBecomesNewRestoreTarget() {
        val old = original("old" to "original")
        val update = one(parent, png(1))
        val s = store()
        s.apply(update, true)
        val external = original("new" to "selected theme")
        defaultIcon.value = "0"
        assertEquals(ThemeArchiveStatus.CONFLICT, s.status())
        assertFalse(s.canRecoverMissingOriginal())
        assertThrows(ThemeArchiveConflictException::class.java) { s.recoverMissingOriginal() }
        assertThrows(ThemeArchiveConflictException::class.java) { s.restore() }
        assertThrows(ThemeArchiveConflictException::class.java) { s.apply(update, true) }
        assertArrayEquals(external, live.readBytes())
        s.acceptCurrentTheme()
        assertEquals("0", defaultIcon.value)
        assertEquals(listOf("1"), defaultIcon.writes)
        assertArrayEquals(old, File(state, "previous-original.icons").readBytes())
        assertEquals(ThemeArchiveStatus.INACTIVE, s.status())
        s.apply(update, true)
        assertEquals("selected theme", content("new").decodeToString())
        s.restore()
        assertEquals("0", defaultIcon.value)
        assertEquals(listOf("1", "1", "0"), defaultIcon.writes)
        assertArrayEquals(external, live.readBytes())
    }

    @Test fun deletingManagedArchiveAllowsExplicitRecoveryOfVerifiedOriginalOnly() {
        val stock = original("assets.xml" to "my original theme")
        val update = one(parent, png(1))
        val s = store()
        s.apply(update, true)
        assertTrue(live.delete())
        assertEquals(ThemeArchiveStatus.CONFLICT, s.status())
        assertThrows(ThemeArchiveConflictException::class.java) { s.restore() }
        assertTrue(s.canRecoverMissingOriginal())
        val backup = File(state, "original.icons")
        backup.writeText("truncated")
        assertFalse(s.canRecoverMissingOriginal())
        assertThrows(ThemeArchiveConflictException::class.java) { s.recoverMissingOriginal() }
        assertFalse(live.exists())
        backup.writeBytes(stock)
        assertEquals(ThemeArchiveResult(true, true, refreshSent = true), s.recoverMissingOriginal())
        assertArrayEquals(stock, live.readBytes())
        assertEquals(ThemeArchiveStatus.INACTIVE, s.status())
    }

    @Test fun themeServiceRemovalDuringNotificationIsReportedAsConflict() {
        val stock = original("assets.xml" to "original")
        val s = store {
            live.delete()
            null
        }
        assertThrows(ThemeArchiveConflictException::class.java) { s.apply(one(parent, png(1)), true) }
        assertTrue(s.canRecoverMissingOriginal())
        store().recoverMissingOriginal()
        assertArrayEquals(stock, live.readBytes())
    }

    @Test fun newThemeWinsIfItArrivesDuringExplicitRecovery() {
        original("assets.xml" to "previous theme")
        val s = store()
        s.apply(one(parent, png(1)), true)
        assertTrue(live.delete())
        var selected = byteArrayOf()
        val race = store(sync = { dir ->
            if (dir == state && !live.exists()) selected = original("selected" to "newer theme")
        })
        assertThrows(ThemeArchiveConflictException::class.java) { race.recoverMissingOriginal() }
        assertArrayEquals(selected, live.readBytes())
        assertFalse(s.canRecoverMissingOriginal())
        assertEquals(ThemeArchiveStatus.CONFLICT, s.status())
    }

    @Test fun externalThemeCanBeAdoptedEvenIfFormerBackupIsDamaged() {
        original("original.xml" to "old selection")
        val s = store()
        s.apply(one(parent, png(1)), true)
        File(state, "original.icons").writeText("damaged backup")
        val selected = original("new.xml" to "new selection")
        s.acceptCurrentTheme()
        assertEquals(ThemeArchiveStatus.INACTIVE, s.status())
        assertArrayEquals(selected, live.readBytes())
        assertEquals("damaged backup", File(state, "previous-damaged.icons").readText())
    }

    @Test fun liveAliasesKeepTheirPngAndRestoreTheOriginalTemplateOnSourceChange() {
        val pkg = "com.android.calendar"
        val activity = "$pkg.Home"
        val path = "fancy_icons/$pkg/manifest.xml"
        val quiet = "fancy_icons/$pkg/quietImage.png"
        val alias = "fancy_icons/$activity/manifest.xml"
        val baseline = original(path to "stock calendar", quiet to "stock quiet", "theme.xml" to "untouched")
        val xml = temporary.newFile().apply {
            writeBytes(LiveIconManifest.create(pkg, 0x5a4310, 0xfadeac, 192, 36, 100, true))
        }
        val main = png(1)
        val entries = ThemeIconEntries.entries(pkg, activity, mapOf(activity to main, "$pkg.Other" to png(2)),
            liveManifest = xml)
        val s = store()
        val update = patch(mapOf(pkg to entries))
        assertTrue(s.apply(update, true).changed)
        assertFalse(s.apply(update, true).changed)
        assertTrue(s.apply(one(parent, png(7)), false).changed)
        assertArrayEquals(main.readBytes(), content(quiet))
        assertArrayEquals(main.readBytes(), content("$draw$pkg.png"))
        assertArrayEquals(main.readBytes(), content("fancy_icons/$activity/quietImage.png"))
        assertArrayEquals(xml.readBytes(), content(path))
        assertArrayEquals(xml.readBytes(), content(alias))
        assertNull(ZipFile(live).use { it.getEntry("fancy_icons/$pkg.Other/manifest.xml") })
        assertTrue(s.apply(one(pkg, png(5)), false).changed)
        assertEquals("stock calendar", content(path).decodeToString())
        assertEquals("stock quiet", content(quiet).decodeToString())
        assertNull(ZipFile(live).use { it.getEntry(alias) })
        assertTrue(s.restore().changed)
        assertArrayEquals(baseline, live.readBytes())
    }

    @Test fun staticFacesTravelWithBothLiveAliasesWithoutReplacingTheirQuietSnapshots() {
        val pkg = "com.miui.weather2"
        val main = "com.miui.weather2.Weather"
        val manifest = temporary.newFile().apply {
            writeBytes(LiveIconManifest.create(pkg, 0, 0xffffff, 184, 80, 50, false))
        }
        val face = png(1)
        val quiet = png(2)
        val baseline = original("fancy_icons/$pkg/face.png" to "previous", "meta.xml" to "keep")
        val files = ThemeIconEntries.entries(pkg, main, mapOf(main to quiet), liveManifest = manifest, liveFace = face)
        val s = store()
        assertTrue(s.apply(patch(mapOf(pkg to files)), true).changed)
        for (name in listOf(pkg, main)) {
            assertArrayEquals(face.readBytes(), content("fancy_icons/$name/face.png"))
            assertArrayEquals(quiet.readBytes(), content("fancy_icons/$name/quietImage.png"))
            assertArrayEquals(manifest.readBytes(), content("fancy_icons/$name/manifest.xml"))
            assertArrayEquals(quiet.readBytes(), content("$draw$name.png"))
        }
        assertTrue(s.apply(one(parent, png(3)), false).changed)
        assertArrayEquals(face.readBytes(), content("fancy_icons/$main/face.png"))
        assertTrue(s.apply(one(pkg, quiet), false).changed)
        assertEquals("previous", content("fancy_icons/$pkg/face.png").decodeToString())
        assertNull(ZipFile(live).use { it.getEntry("fancy_icons/$main/face.png") })
        assertTrue(s.restore().changed)
        assertArrayEquals(baseline, live.readBytes())
    }

    @Test fun previouslyInstalledClockWithoutFaceSurvivesUnrelatedUpdatesAndCanBeUpgraded() {
        val pkg = "com.android.deskclock"
        val path = "fancy_icons/$pkg/manifest.xml"
        val quiet = "fancy_icons/$pkg/quietImage.png"
        val face = "fancy_icons/$pkg/face.png"
        val previous = temporary.newFile().apply { writeText("""<Icon version="1"><Circle r="42"/></Icon>""") }
        val icon = png(5)
        val old = indexedArchive(pkg, mapOf(path to previous, quiet to icon))
        // A previously installed archive is already fingerprinted. The same
        // archive may not be supplied as a new patch without a matching face.
        assertThrows(IllegalArgumentException::class.java) {
            ThemeIconZip.merge(null, null, old, true, temporary.newFile())
        }
        val retained = temporary.newFile()
        assertEquals(ThemeIconZip.Change.INSTALL, ThemeIconZip.merge(null, old, one(parent, png(6)), false, retained))
        ZipFile(retained).use { zip ->
            assertArrayEquals(previous.readBytes(), zip.getInputStream(zip.getEntry(path)).use { it.readBytes() })
            assertNull(zip.getEntry(face))
        }
        val xml = temporary.newFile().apply {
            writeBytes(LiveIconManifest.create(pkg, 0, 0xffffff, 180, 100, 0, true))
        }
        val current = patch(mapOf(pkg to mapOf(path to xml, quiet to icon, face to png(7))))
        val output = temporary.newFile()
        assertEquals(ThemeIconZip.Change.INSTALL, ThemeIconZip.merge(null, retained, current, false, output))
        ZipFile(output).use { zip ->
            assertArrayEquals(xml.readBytes(), zip.getInputStream(zip.getEntry(path)).use { it.readBytes() })
            assertNotNull(zip.getEntry(face))
            assertNotNull(zip.getEntry("$draw$parent.png"))
        }
    }

    @Test fun rejectsArbitraryOrIncompleteLiveResourcesBeforePublishing() {
        val pkg = "com.android.deskclock"
        val path = "fancy_icons/$pkg/manifest.xml"
        val quiet = "fancy_icons/$pkg/quietImage.png"
        val face = "fancy_icons/$pkg/face.png"
        val baseline = original("theme.xml" to "existing")
        val icon = png(4)
        val bytes = LiveIconManifest.create(pkg, 0, 0xffffff, 180, 100, 0, false)
        val xml = temporary.newFile().apply { writeBytes(bytes) }
        assertThrows(IllegalArgumentException::class.java) { patch(mapOf(pkg to mapOf(path to xml))) }
        assertThrows(IllegalArgumentException::class.java) { patch(mapOf(pkg to mapOf(quiet to icon))) }
        assertThrows(IllegalArgumentException::class.java) { patch(mapOf(pkg to mapOf(path to xml, quiet to icon))) }
        xml.writeBytes(bytes + 0)
        assertThrows(IllegalArgumentException::class.java) { patch(mapOf(pkg to mapOf(path to xml, quiet to icon, face to icon))) }
        // Simulate a patch from outside the renderer with consistent entry hashes.
        val forged = indexedArchive(pkg, mapOf(path to xml, quiet to icon, face to icon))
        assertThrows(IllegalArgumentException::class.java) { store().apply(forged, true) }
        assertArrayEquals(baseline, live.readBytes())
    }

    private fun indexedArchive(pkg: String, files: Map<String, File>): File {
        val archive = temporary.newFile()
        ZipOutputStream(archive.outputStream()).use { zip ->
            val index = StringBuilder().appendLine(pkg)
            for ((name, file) in files) {
                val data = file.readBytes()
                val hash = ThemeIconZip.hex(MessageDigest.getInstance("SHA-256").digest(data))
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
                index.appendLine("$pkg\t$name\t$hash")
            }
            zip.putNextEntry(ZipEntry("META-INF/monoicon-theme-v1.tsv"))
            zip.write(index.toString().toByteArray())
            zip.closeEntry()
        }
        return archive
    }

    @Test fun truncatedPngFailsBeforeAffectingActiveTheme() {
        val broken = png(1)
        val bytes = broken.readBytes()
        broken.writeBytes(bytes.copyOf(bytes.size - 6))
        assertFalse(ThemeIconZip.isRenderedPng(broken))
        assertThrows(IllegalArgumentException::class.java) { one(parent, broken) }
    }

    @Test fun interruptedRenameReconcilesThroughDigest() {
        val stock = original("asset.xml" to "original")
        val update = one(parent, png(1))
        // The target has been renamed, but its completed record has not yet been written.
        assertThrows(IOException::class.java) {
            store(sync = { if (it == theme) throw IOException("simulated interruption") }).apply(update, true)
        }
        assertEquals(ThemeArchiveStatus.ACTIVE, store().status())
        assertTrue(store().restore().changed)
        assertArrayEquals(stock, live.readBytes())
    }

    @Test fun interruptedBeforeFirstRenameLeavesOriginalUnmanaged() {
        val stock = original("asset.xml" to "original")
        val update = one(parent, png(1))
        assertThrows(IOException::class.java) {
            store(sync = {
                if (it == state && File(state, "state-v1").exists()) throw IOException("simulated interruption")
            }).apply(update, true)
        }
        assertEquals(ThemeArchiveStatus.INACTIVE, store().status())
        assertArrayEquals(stock, live.readBytes())
    }

    @Test fun missingOrCorruptBackupCannotOverwriteActiveArchive() {
        original("data.xml" to "original")
        val s = store()
        s.apply(one(parent, png(1)), true)
        val activeBytes = live.readBytes()
        File(state, "original.icons").writeText("damaged")
        assertThrows(IOException::class.java) { s.restore() }
        assertArrayEquals(activeBytes, live.readBytes())
        assertTrue(File(state, "state-v1").delete())
        assertEquals(ThemeArchiveStatus.CONFLICT, s.status())
        assertThrows(ThemeArchiveConflictException::class.java) { s.acceptCurrentTheme() }
    }

    @Test fun unsafeArchivePathsAndSignedThemesFailBeforeAnyChange() {
        val s = store()
        val update = one(parent, png(1))
        for (entry in listOf("../other", "META-INF/SIGNATURE.RSA")) {
            val stock = original(entry to "preserve")
            assertThrows(IllegalArgumentException::class.java) { s.apply(update, true) }
            assertArrayEquals(stock, live.readBytes())
            assertFalse(File(state, "state-v1").exists())
        }
        assertThrows(IllegalArgumentException::class.java) {
            patch(mapOf(parent to mapOf("$draw$parent.Bad/../../icons.png" to png(2))))
        }
    }

    @Test fun metadataFailurePreservesOriginal() {
        val stock = original("data.xml" to "original")
        val s = ThemeArchiveStore(live, state, { _, _ -> throw IOException("label unavailable") }, {},
            { null }, { defaultIcon.value }, defaultIcon::write)
        assertThrows(IOException::class.java) { s.apply(one(parent, png(1)), true) }
        assertArrayEquals(stock, live.readBytes())
        assertEquals(ThemeArchiveStatus.INACTIVE, s.status())
    }

    @Test fun stagedAndAbandonedFilesStayInsidePrivateDirectory() {
        original("stock.xml" to "original")
        val s = ThemeArchiveStore(live, state, { _, staged ->
            assertEquals(state, staged.parentFile)
            assertEquals(listOf("icons"), theme.list()?.toList())
        }, {}, { null }, { defaultIcon.value }, defaultIcon::write)
        s.apply(one(parent, png(1)), true)
        val abandoned = File(state, "stage-12345.tmp").apply { writeText("interrupted") }
        val unrelated = File(state, "other-12345.tmp").apply { writeText("keep") }
        val external = File(theme, "stage-12345.tmp").apply { writeText("user file") }
        s.cleanInterruptedWork()
        assertFalse(abandoned.exists())
        assertTrue(unrelated.exists())
        assertTrue(external.exists())
        assertEquals(ThemeArchiveStatus.ACTIVE, s.status())
    }
}
