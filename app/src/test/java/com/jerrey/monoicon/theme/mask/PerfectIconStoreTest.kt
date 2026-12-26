package com.jerrey.monoicon.theme.mask

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.Base64

class PerfectIconStoreTest {

    // Synthetic solid PNGs of different dimensions. Git hash-object includes the blob header.
    private val bg = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAAFUlEQVR4nGPkCvjwn4GBgYEJRIAwACHiAk3vQruUAAAAAElFTkSuQmCC")
    private val fg = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAMAAAADCAYAAABWKLW/AAAAFElEQVR4nGP8z8DQwAAFTDAGBgcAN/YBhSR7ol8AAAAASUVORK5CYII=")
    private val entry = PerfectIconEntry("5717ca930e9a30fead9edc8ba4589e7ec3adc415", "709627860739e72341fb8151a3c7a6ebfa71fd4b")

    @Test fun catalogRequiresExactNamesCompletePairsAndCorrectRevision() {
        val line = "com.Example\t${entry.background}\t${entry.foreground}"
        fun read(text: String) = PerfectIconStore.readCatalog(text.reader().buffered(), "pinned")
        assertEquals(mapOf("com.Example" to entry), read("pinned\n$line\n"))
        assertFalse(PerfectIconStore.validPackage("../com.Example"))
        assertFalse(PerfectIconStore.validPackage("com.Example/.Alternative"))
        assertThrows(IllegalArgumentException::class.java) { read("other\n$line") }
        assertThrows(IllegalArgumentException::class.java) { read("pinned\ncom.Example\t${entry.background}") }
        assertThrows(IllegalArgumentException::class.java) { read("pinned\n$line\n$line") }
    }

    @Test fun readsBundledLayersAndRejectsWrongOrderOrCorruption() {
        val images = mapOf("perfect-icons/layers/${entry.background}.icon" to bg,
            "perfect-icons/layers/${entry.foreground}.icon" to fg)
        val result = PerfectIconStore.read(entry) { images.getValue(it).inputStream() }
        assertArrayEquals(bg, result.background)
        assertArrayEquals(fg, result.foreground)
        assertThrows(IOException::class.java) { PerfectIconStore.read(entry) { fg.inputStream() } }
        val changed = bg.copyOf().apply { this[lastIndex - 20] = (this[lastIndex - 20] + 1).toByte() }
        assertThrows(IOException::class.java) { PerfectIconStore.read(entry) { changed.inputStream() } }
    }

    @Test fun rejectsInvalidOrOversizedLayersAndNonCatalogPaths() {
        for (bad in listOf(bg.copyOf(7), bg.copyOf(bg.size - 1), bg + 0.toByte(),
            bg.copyOf().apply { this[16] = 1 }, ByteArray(PerfectIconStore.MAX_LAYER_BYTES + 1))) {
            assertThrows(IOException::class.java) { PerfectIconStore.read(entry) { bad.inputStream() } }
        }
        assertThrows(IllegalArgumentException::class.java) {
            PerfectIconStore.read(entry.copy(background = "../a")) { error("Invalid path was opened") }
        }
    }

    @Test fun pinnedCatalogResolvesEveryOriginalLayerOffline() {
        val assets = File("src/main/assets")
        val catalog = File(assets, "perfect-icons/packages.tsv").bufferedReader().use {
            PerfectIconStore.readCatalog(it, PerfectIcons.UPSTREAM_COMMIT)
        }
        assertEquals(2363, catalog.size)
        val files = mutableSetOf<String>()
        for (entry in catalog.values) {
            PerfectIconStore.read(entry) { name ->
                files.add(name)
                File(assets, name).inputStream()
            }
        }
        val expected = File(assets, "perfect-icons/layers").listFiles()!!
            .map { it.relativeTo(assets).invariantSeparatorsPath }.toSet()
        assertEquals(expected, files)
        val webp = File(assets, "perfect-icons/layers/${catalog.getValue("com.twitter.android").foreground}.icon")
        val bytes = webp.readBytes()
        assertEquals("WEBP", String(bytes, 8, 4, Charsets.US_ASCII))
        assertThrows(IOException::class.java) {
            bytes[26] = 1
            PerfectIconStore.validate(bytes, catalog.getValue("com.twitter.android").foreground)
        }
    }
}
