package com.jerrey.monoicon

import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.hook.HyperOs4Shortcut
import com.jerrey.monoicon.hook.ShortcutIconAdapter
import com.jerrey.monoicon.hook.ShortcutIconCache
import com.jerrey.monoicon.theme.archive.ThemeIconZip
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class HyperOs4ShortcutInstrumentedTest {
    @get:Rule val temporary = TemporaryFolder()
    private val catalog = HyperOs4Shortcut.catalog
    private val type = ShortcutInfo::class.java
    private val tile = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }

    private fun shortcut(entry: HyperOs4Shortcut, flags: Int = 6): ShortcutInfo {
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getPackageName() = entry.pkg
        }
        val component = ComponentName(entry.pkg, entry.activity)
        return ShortcutInfo.Builder(context, entry.id)
            .setShortLabel("Cloud")
            .setActivity(component)
            .setIntent(Intent(Intent.ACTION_VIEW).setComponent(component))
            .build().also {
                type.getMethod("addFlags", Integer.TYPE).invoke(it, flags)
                type.getMethod("setIconResourceId", Integer.TYPE).invoke(it, 123)
            }
    }

    private fun parcelCopy(item: ShortcutInfo): ShortcutInfo {
        val parcel = Parcel.obtain()
        return try {
            item.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            ShortcutInfo.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }

    @Test fun launcherReceivesInlineBitmapAndOriginalShortcutRecordIsUnchanged() {
        val adapter = ShortcutIconAdapter { InstrumentationRegistry.getInstrumentation().targetContext }
        val original = catalog.values.map { shortcut(it) }
        val updated = adapter.replace(original, catalog.mapValues { ShortcutIconCache.Tile(tile, 0) })
        val flags = type.getMethod("getFlags")
        val icon = type.getMethod("getIcon")
        val resource = type.getMethod("getIconResourceId")
        for ((index, source) in original.withIndex()) {
            assertNotSame(source, updated[index])
            val outgoing = parcelCopy(updated[index] as ShortcutInfo)
            assertEquals(source.id, outgoing.id)
            assertEquals(source.activity, outgoing.activity)
            assertEquals(source.intent?.component, outgoing.intent?.component)
            assertEquals(source.shortLabel, outgoing.shortLabel)
            assertTrue(outgoing.isPinned)
            assertEquals(0, (flags.invoke(outgoing) as Int) and 4)
            assertEquals(0, resource.invoke(outgoing))
            assertEquals(Icon.TYPE_BITMAP, (icon.invoke(outgoing) as Icon).type)
            assertEquals(4, (flags.invoke(source) as Int) and 4)
            assertEquals(123, resource.invoke(source))
            assertNull(icon.invoke(source))
        }
    }

    @Test fun unrelatedShortcutsAndMissingTilesAreUntouched() {
        val adapter = ShortcutIconAdapter { error("Unrelated records need no publisher context") }
        val target = catalog.values.first()
        val items = listOf(
            shortcut(target.copy(id = "other")),
            shortcut(target.copy(pkg = "com.example")),
            shortcut(target.copy(activity = "different.Activity")),
            shortcut(target, 4), shortcut(target, 2), shortcut(target, 6 or 8),
            shortcut(target, 6 or (1 shl 6)), shortcut(target, 6 or (1 shl 8)),
            shortcut(target, 6 or (1 shl 15)),
        )
        val tiles = catalog.mapValues { ShortcutIconCache.Tile(tile, Long.MAX_VALUE) }
        assertSame(items, adapter.replace(items, tiles))
        val missing = listOf(shortcut(target))
        assertSame(missing, adapter.replace(missing, emptyMap()))
    }

    @Test fun keyOnlyNotificationsAndFullQueriesShareAStableTimeIncludingRestoration() {
        val entry = catalog.values.first()
        val adapter = ShortcutIconAdapter { InstrumentationRegistry.getInstrumentation().targetContext }
        val source = shortcut(entry)
        type.getMethod("setTimestamp", java.lang.Long.TYPE).invoke(source, 10L)
        // Framework CLONE_REMOVE_NON_KEY_INFO preserves flags and omits the payload.
        val key = type.getMethod("clone", Integer.TYPE).invoke(source, 4) as ShortcutInfo
        val icon = type.getMethod("getIcon")
        val resource = type.getMethod("getIconResourceId")
        val flags = type.getMethod("getFlags")
        val originals = listOf(key, source)
        fun query(bitmap: Bitmap?, time: Long) = adapter.replace(originals,
            mapOf(entry.pkg to ShortcutIconCache.Tile(bitmap, time))).map { parcelCopy(it as ShortcutInfo) }
        val themed = query(tile, 20)
        assertEquals(listOf(20L, 20L), themed.map { it.lastChangedTimestamp })
        assertEquals(flags.invoke(key), flags.invoke(themed.first()))
        assertNull(icon.invoke(themed.first()))
        assertEquals(123, resource.invoke(themed.first()))
        assertNotNull(icon.invoke(themed.last()))
        val restored = query(null, 30)
        assertEquals(listOf(30L, 30L), restored.map { it.lastChangedTimestamp })
        for (item in restored) {
            assertEquals(123, resource.invoke(item))
            assertNull(icon.invoke(item))
        }
        assertEquals(listOf(10L, 10L), query(tile, 5).map { it.lastChangedTimestamp })
        assertEquals(listOf(10L, 10L), originals.map { it.lastChangedTimestamp })
    }

    @Test fun retryPreservesTheLastTileAndConfirmedRemovalNotifiesOnce() {
        val target = catalog.values.first()
        val notices = mutableListOf<String>()
        val cache = ShortcutIconCache { notices += it }
        val png = temporary.newFile()
        png.outputStream().use { assertTrue(tile.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val archive = temporary.newFile()
        fun install() = ThemeIconZip.writePatch(archive, mapOf(target.pkg to target.entries(mapOf(target.activity to png))))
        install()
        assertTrue(cache.reload(archive, true))
        val original = cache.snapshot.getValue(target.pkg)
        assertNotNull(original.bitmap)
        archive.writeText("incomplete ZIP")
        assertFalse(cache.reload(archive, true))
        assertSame(original, cache.snapshot[target.pkg])
        install()
        assertTrue(cache.reload(archive, false))
        assertSame(original, cache.snapshot[target.pkg])
        assertEquals(listOf(target.pkg), notices)
        archive.writeText("incomplete ZIP")
        assertFalse(cache.reload(archive, true))
        assertTrue(cache.reload(archive, false))
        val restored = cache.snapshot.getValue(target.pkg)
        assertTrue(restored.changedAt > original.changedAt)
        assertNull(restored.bitmap)
        assertTrue(archive.delete())
        assertTrue(cache.reload(archive, true))
        assertSame(restored, cache.snapshot[target.pkg])
        assertEquals(listOf(target.pkg, target.pkg), notices)
    }

    @Test fun archiveReaderAcceptsOnlyIndexedIntactLauncherSizePngs() {
        val target = catalog.values.first()
        val requested = catalog.mapValues { it.value.path }
        fun write(bitmap: Bitmap) = temporary.newFile().apply {
            outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        val png = write(tile)
        val archive = temporary.newFile()
        fun patch(file: java.io.File) = ThemeIconZip.writePatch(archive, mapOf(target.pkg to mapOf(target.path to file)))
        patch(png)
        assertArrayEquals(png.readBytes(), ThemeIconZip.shortcutPngs(archive, requested)[target.pkg])
        val altered = temporary.newFile()
        tile.eraseColor(Color.RED)
        val other = write(tile)
        ZipFile(archive).use { zip ->
            ZipOutputStream(altered.outputStream()).use { output ->
                for (entry in zip.entries()) {
                    output.putNextEntry(ZipEntry(entry.name))
                    if (entry.name == target.path) output.write(other.readBytes())
                    else zip.getInputStream(entry).use { it.copyTo(output) }
                    output.closeEntry()
                }
            }
        }
        assertTrue(ThemeIconZip.shortcutPngs(altered, requested).isEmpty())
        // A package named like the activity owns the visible path. The shortcut can only
        // use its own alternate, and never the other package's otherwise valid tile.
        val collision = mapOf(target.activity to mapOf(target.path to other))
        ThemeIconZip.writePatch(archive, collision)
        assertTrue(ThemeIconZip.shortcutPngs(archive, requested).isEmpty())
        ThemeIconZip.writePatch(archive, collision + (target.pkg to mapOf(target.path to png)))
        assertArrayEquals(png.readBytes(), ThemeIconZip.shortcutPngs(archive, requested)[target.pkg])
        patch(write(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)))
        assertTrue(ThemeIconZip.shortcutPngs(archive, requested).isEmpty())
        ThemeIconZip.writePatch(archive, mapOf(target.pkg to emptyMap()))
        assertTrue(ThemeIconZip.shortcutPngs(archive, requested).isEmpty())
    }
}
