package com.jerrey.monoicon.theme.mask

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Base64

class PerfectIconStoreTest {
    @get:Rule val temporary = TemporaryFolder()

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

    @Test fun readsBothOriginalLayersAndChecksTheirOrderAndHash() {
        val file = File(temporary.root, "revision/com.Example.pair")
        PerfectIconStore.publish(file, PerfectIconStore.Layers(bg, fg))
        val decoded = file.inputStream().use { PerfectIconStore.read(it, entry) }
        assertArrayEquals(bg, decoded.background)
        assertArrayEquals(fg, decoded.foreground)
        assertEquals(listOf(file.name), file.parentFile!!.list()!!.toList())
        val reversed = PerfectIconEntry(entry.foreground, entry.background)
        assertThrows(IOException::class.java) { file.inputStream().use { PerfectIconStore.read(it, reversed) } }
        val changed = file.readBytes().apply { this[lastIndex - 20] = (this[lastIndex - 20] + 1).toByte() }
        assertThrows(IOException::class.java) { PerfectIconStore.read(changed.inputStream(), entry) }
    }

    @Test fun rejectsPartialOversizedAndTrailingDataBeforePublishingItToRenderers() {
        val file = temporary.newFile()
        PerfectIconStore.publish(file, PerfectIconStore.Layers(bg, fg))
        val bytes = file.readBytes()
        listOf(bytes.copyOf(7), bytes.copyOf(bytes.size - 1), bytes + 0.toByte(),
            bytes.copyOf().apply { this[4] = 0x7f }).forEach { bad ->
            assertThrows(IOException::class.java) { PerfectIconStore.read(bad.inputStream(), entry) }
        }
        val oversized = bg.copyOf().apply { this[16] = 1 }
        assertThrows(IOException::class.java) { PerfectIconStore.validate(oversized, entry.background) }
    }
}
