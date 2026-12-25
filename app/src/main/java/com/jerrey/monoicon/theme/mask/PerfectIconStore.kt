package com.jerrey.monoicon.theme.mask

import java.io.BufferedReader
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** Exact package lookup. Identical assets share the same pinned Git blob ID. */
internal data class PerfectIconEntry(val background: String, val foreground: String)

internal object PerfectIconStore {
    const val MAX_LAYER_BYTES = 1024 * 1024
    private const val MAX_LAYER_SIDE = 4096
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

    fun read(entry: PerfectIconEntry, open: (String) -> InputStream): Layers {
        fun layer(blob: String): ByteArray {
            require(blobPattern.matches(blob))
            val bytes = open("perfect-icons/layers/$blob.icon").use { it.readNBytes(MAX_LAYER_BYTES + 1) }
            validate(bytes, blob)
            return bytes
        }
        return Layers(layer(entry.background), layer(entry.foreground))
    }

    /** The upstream file extension is not authoritative. Check dimensions before decoding. */
    fun validate(bytes: ByteArray, expectedBlob: String) {
        if (bytes.size !in 57..MAX_LAYER_BYTES || !blobPattern.matches(expectedBlob)) {
            throw IOException("Invalid Perfect Icons layer size or ID")
        }
        val header = DataInputStream(bytes.inputStream())
        val valid = when {
            pngSignature.indices.all { bytes[it] == pngSignature[it] } &&
                pngEnd.indices.all { bytes[bytes.size - pngEnd.size + it] == pngEnd[it] } -> {
                header.skipBytes(8)
                header.readInt() == 13 && header.readInt() == 0x49484452 &&
                    header.readInt() in 1..MAX_LAYER_SIDE && header.readInt() in 1..MAX_LAYER_SIDE
            }
            // Static extended WebP (e.g. the pinned com.twitter.android foreground).
            else -> {
                fun side(offset: Int) = (bytes[offset].toInt() and 255) or
                    ((bytes[offset + 1].toInt() and 255) shl 8) or ((bytes[offset + 2].toInt() and 255) shl 16)
                header.readInt() == 0x52494646 && Integer.reverseBytes(header.readInt()) == bytes.size - 8 &&
                    header.readInt() == 0x57454250 && header.readInt() == 0x56503858 &&
                    Integer.reverseBytes(header.readInt()) == 10 && bytes[20].toInt() and 2 == 0 &&
                    side(24) < MAX_LAYER_SIDE && side(27) < MAX_LAYER_SIDE
            }
        }
        if (!valid) throw IOException("Invalid Perfect Icons image or dimensions")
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
}
