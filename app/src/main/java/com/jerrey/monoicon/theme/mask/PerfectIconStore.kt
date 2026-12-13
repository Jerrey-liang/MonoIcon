package com.jerrey.monoicon.theme.mask

import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

/** The asset lists only package names and the two Git blob IDs from the pinned tree. */
internal data class PerfectIconEntry(val background: String, val foreground: String)

internal object PerfectIconStore {
    const val MAX_LAYER_BYTES = 1024 * 1024
    private const val MAX_LAYER_SIDE = 4096
    private const val MAGIC = 0x50494331 // PIC1, then two big-endian lengths and the original PNGs.
    const val EXTENSION = ".pair"
    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*")
    private val blobPattern = Regex("[a-f0-9]{40}")
    private val pngSignature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    private val pngEnd = byteArrayOf(0, 0, 0, 0, 73, 69, 78, 68, -82, 66, 96, -126)

    fun validPackage(name: String) = name.length in 1..240 && packagePattern.matches(name)

    fun readCatalog(reader: BufferedReader, commit: String): Map<String, PerfectIconEntry> {
        require(reader.readLine() == commit) { "Perfect Icons catalog revision mismatch" }
        return buildMap {
            reader.forEachLine { line ->
                val fields = line.split('\t')
                require(fields.size == 3 && validPackage(fields[0]) &&
                    blobPattern.matches(fields[1]) && blobPattern.matches(fields[2]))
                require(put(fields[0], PerfectIconEntry(fields[1], fields[2])) == null)
            }
        }
    }

    data class Layers(val background: ByteArray, val foreground: ByteArray)

    fun read(input: InputStream, entry: PerfectIconEntry): Layers {
        val stream = DataInputStream(input.buffered())
        if (stream.readInt() != MAGIC) throw IOException("Invalid Perfect Icons pair")
        val bgSize = stream.readInt()
        val fgSize = stream.readInt()
        if (bgSize !in 57..MAX_LAYER_BYTES || fgSize !in 57..MAX_LAYER_BYTES) {
            throw IOException("Invalid Perfect Icons layer size")
        }
        val bg = ByteArray(bgSize).also(stream::readFully)
        val fg = ByteArray(fgSize).also(stream::readFully)
        if (stream.read() != -1) throw IOException("Unexpected trailing layer data")
        validate(bg, entry.background)
        validate(fg, entry.foreground)
        return Layers(bg, fg)
    }

    /** Reject oversized images before handing them to the decoder, including images read over IPC. */
    fun validate(bytes: ByteArray, expectedBlob: String) {
        if (bytes.size !in 57..MAX_LAYER_BYTES || !pngSignature.indices.all { bytes[it] == pngSignature[it] } ||
            !pngEnd.indices.all { bytes[bytes.size - pngEnd.size + it] == pngEnd[it] }) {
            throw IOException("Invalid Perfect Icons PNG")
        }
        val header = DataInputStream(bytes.inputStream(8, 16))
        if (header.readInt() != 13 || header.readInt() != 0x49484452 ||
            header.readInt() !in 1..MAX_LAYER_SIDE || header.readInt() !in 1..MAX_LAYER_SIDE) {
            throw IOException("Invalid Perfect Icons dimensions")
        }
        val hash = MessageDigest.getInstance("SHA-1")
        hash.update("blob ${bytes.size}\u0000".toByteArray(Charsets.US_ASCII))
        val actual = hash.digest(bytes)
        if (!actual.indices.all { i ->
                val octet = actual[i].toInt() and 255
                (octet ushr 4) == expectedBlob[i * 2].digitToInt(16) &&
                    (octet and 15) == expectedBlob[i * 2 + 1].digitToInt(16)
            }) {
            throw IOException("Perfect Icons blob differs from the pinned catalog")
        }
    }

    /** A reader, including another process holding a file descriptor, sees exactly one complete pair. */
    fun publish(file: File, layers: Layers) {
        val directory = file.parentFile ?: throw IOException("Missing cache directory")
        Files.createDirectories(directory.toPath())
        val temporary = File.createTempFile("layers-", ".tmp", directory)
        try {
            temporary.outputStream().use { raw ->
                val out = DataOutputStream(raw.buffered())
                out.writeInt(MAGIC)
                out.writeInt(layers.background.size)
                out.writeInt(layers.foreground.size)
                out.write(layers.background)
                out.write(layers.foreground)
                out.flush()
                raw.fd.sync()
            }
            Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }
}
