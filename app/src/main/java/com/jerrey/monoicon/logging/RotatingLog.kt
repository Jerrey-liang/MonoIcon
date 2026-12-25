package com.jerrey.monoicon.logging

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Caller serializes appends, rotation and export on LogStore's lock. Keep complete UTF-8 records. */
internal class RotatingLog(
    private val file: File,
    private val limit: Long = 4L * 1024 * 1024,
) : Closeable {
    private val previous = File(file.parentFile, file.name + ".1")
    private var size = file.length()
    private var writer = FileOutputStream(file, true).buffered()

    fun append(line: String) {
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
        if (size > 0 && size + bytes.size > limit) {
            writer.close()
            Files.move(file.toPath(), previous.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            writer = FileOutputStream(file).buffered()
            size = 0
        }
        writer.write(bytes)
        size += bytes.size
    }

    fun flush() = writer.flush()

    fun text(): String {
        flush()
        return buildString {
            if (previous.isFile && previous.length() <= limit) append(previous.readText())
            append(file.readText())
        }
    }

    override fun close() = writer.close()
}
