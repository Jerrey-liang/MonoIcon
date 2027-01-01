package com.jerrey.monoicon.theme.archive

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** A patch contains complete replacements for the listed packages. Only exact indexed names
 * belong to MonoIcon. In particular, com.example.pro never belongs to com.example. */
internal object ThemeIconZip {
    private const val INDEX = "META-INF/monoicon-theme-v1.tsv"
    private const val SHADOW = "META-INF/monoicon-theme-alternates/"
    const val DRAWABLES = "res/drawable-xxhdpi/"
    internal const val MAX_ARCHIVE = 384L * 1024 * 1024
    private const val MAX_EXPANDED = 768L * 1024 * 1024
    private const val MAX_FILES = 32768
    private const val MAX_PNG = 8L * 1024 * 1024
    private const val MAX_INDEX = 6L * 1024 * 1024
    private val packagePattern = Regex("[a-zA-Z_][a-zA-Z_0-9]*(\\.[a-zA-Z_][a-zA-Z_0-9]*)*")
    private val digestPattern = Regex("[a-f0-9]{64}")
    private val pngHeader = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

    private data class Resource(val pkg: String, val name: String)
    private data class Index(val packages: Set<String>, val hashes: Map<Resource, String>) {
        val names by lazy(LazyThreadSafetyMode.NONE) { storageNames(hashes.keys) }
    }

    // HyperOS has one visible filename for an activity com.a.b and the package com.a.b.
    // Prefer the most specific package and retain the other PNG so uninstall can reveal it.
    private fun storageNames(resources: Set<Resource>): Map<Resource, String> = buildMap {
        for ((name, owners) in resources.groupBy { it.name }) {
            val visible = owners.maxBy { it.pkg.length }
            for (owner in owners) {
                put(owner, if (owner == visible) name else SHADOW + owner.pkg + "/" + name.removePrefix(DRAWABLES))
            }
        }
    }

    enum class Change { NONE, INSTALL, RESTORE }

    /** Cheap cache check for the PNG header, dimensions and complete IEND chunk. */
    fun isRenderedPng(file: File): Boolean {
        if (!file.isFile || file.length() !in 57..MAX_PNG) return false
        return try {
            RandomAccessFile(file, "r").use { input ->
                // Bulk reads avoid a native read per byte on some RandomAccessFile implementations.
                val edges = ByteArray(36)
                input.readFully(edges, 0, 24)
                input.seek(input.length() - 12)
                input.readFully(edges, 24, 12)
                validEdges(edges, edges.size)
            }
        } catch (_: IOException) {
            false
        }
    }

    private fun validEdges(bytes: ByteArray, length: Int): Boolean {
        val data = ByteBuffer.wrap(bytes)
        return pngHeader.indices.all { bytes[it] == pngHeader[it] } &&
            data.getInt(8) == 13 && data.getInt(12) == 0x49484452 &&
            data.getInt(16) in 1..4096 && data.getInt(20) in 1..4096 &&
            data.getInt(length - 12) == 0 && data.getInt(length - 8) == 0x49454e44 &&
            data.getInt(length - 4) == 0xae426082.toInt()
    }

    fun writePatch(file: File, packages: Map<String, Map<String, File>>) {
        val files = buildMap {
            for ((pkg, images) in packages) {
                validatePackage(pkg)
                for ((name, image) in images) {
                    validateName(pkg, name)
                    put(Resource(pkg, name), image)
                }
            }
        }
        require(files.size < MAX_FILES) { "Theme patch contains too many icon files" }
        validateLiveResources(files.keys, requireFace = true)
        val names = storageNames(files.keys)
        val entries = mutableMapOf<Resource, String>()
        var total = 0L
        // The package fallback and its launcher alias usually share a staged file.
        // Keep only the most recent small PNG. Larger images still stream under the same limits.
        val buffer = ByteArray(64 * 1024)
        val sha = MessageDigest.getInstance("SHA-256")
        var lastFile: File? = null
        var lastSize = 0
        var lastHash = ""
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            zip.setLevel(1)
            for ((resource, image) in files) {
                val manifest = resource.name.endsWith(LiveIconManifest.XML)
                val size = if (!manifest && image == lastFile) lastSize.toLong() else image.length()
                require(size in 57..MAX_PNG) { "Invalid rendered icon for ${resource.name}" }
                total += size
                require(total <= MAX_ARCHIVE) { "Rendered icons exceed the theme patch size limit" }
                zip.putNextEntry(ZipEntry(names.getValue(resource)))
                if (manifest) {
                    require(image.isFile && size <= LiveIconManifest.MAX_BYTES)
                    val bytes = image.inputStream().use { it.readNBytes(LiveIconManifest.MAX_BYTES + 1) }
                    require(bytes.size.toLong() == size)
                    LiveIconManifest.validate(resource.pkg, bytes)
                    zip.write(bytes)
                    entries[resource] = hex(sha.digest(bytes))
                } else if (size <= buffer.size) {
                    if (image != lastFile) {
                        require(image.isFile)
                        DataInputStream(image.inputStream()).use { input ->
                            input.readFully(buffer, 0, size.toInt())
                            require(input.read() == -1 && validEdges(buffer, size.toInt())) {
                                "Invalid rendered PNG for ${resource.name}"
                            }
                        }
                        lastFile = image
                        lastSize = size.toInt()
                        sha.update(buffer, 0, lastSize)
                        lastHash = hex(sha.digest())
                    }
                    zip.write(buffer, 0, lastSize)
                    entries[resource] = lastHash
                } else {
                    lastFile = null
                    require(isRenderedPng(image)) { "Invalid rendered PNG for ${resource.name}" }
                    image.inputStream().use { input -> transfer(input, zip, size, buffer, sha = sha) }
                    entries[resource] = hex(sha.digest())
                }
                zip.closeEntry()
            }
            writeIndex(zip, Index(packages.keys, entries))
        }
        require(file.length() <= MAX_ARCHIVE) { "Theme patch exceeds the compressed size limit" }
    }

    fun isManaged(file: File): Boolean =
        file.isFile && ZipFile(file).use { it.getEntry(INDEX) != null }

    /** Read only module-owned launch entries. Never substitute an unrelated theme's PNG. */
    fun shortcutPngs(file: File, paths: Map<String, String>): Map<String, ByteArray> {
        if (file.length() !in 1..MAX_ARCHIVE) return emptyMap()
        return ZipFile(file).use { zip ->
            if (zip.getEntry(INDEX) == null || paths.values.none { zip.getEntry(it) != null }) return emptyMap()
            val index = readIndex(zip, validateTemplates = false, shortcutPaths = paths.values)
            buildMap {
                for ((pkg, name) in paths) {
                    val resource = Resource(pkg, name)
                    val expected = index.hashes[resource] ?: continue
                    val entry = zip.getEntry(index.names.getValue(resource)) ?: continue
                    // One 192px ARGB tile, allowing for PNG overhead.
                    if (entry.size !in 57L..256L * 1024) continue
                    val bytes = zip.getInputStream(entry).use { it.readNBytes(entry.size.toInt() + 1) }
                    if (bytes.size.toLong() != entry.size || !validEdges(bytes, bytes.size)) continue
                    val header = ByteBuffer.wrap(bytes)
                    if (header.getInt(16) != LiveIconManifest.SIZE || header.getInt(20) != LiveIconManifest.SIZE) continue
                    if (hex(MessageDigest.getInstance("SHA-256").digest(bytes)) == expected) put(pkg, bytes)
                }
            }
        }
    }

    fun merge(original: File?, active: File?, patch: File, full: Boolean, output: File): Change =
        ZipFile(patch).use { updates ->
            val incoming = readIndex(updates, validateTemplates = true)
            active?.let(::ZipFile).use { previous ->
                val oldIndex = previous?.let { readIndex(it, validateTemplates = false) }
                val old = oldIndex?.hashes.orEmpty()
                val retained = if (full) emptyMap() else old.filterKeys { it.pkg !in incoming.packages }
                val wanted = retained + incoming.hashes
                when {
                    wanted == old -> Change.NONE
                    wanted.isEmpty() -> Change.RESTORE
                    else -> {
                        val names = if (retained.isEmpty()) incoming.names else storageNames(wanted.keys)
                        val covered = names.values.toSet()
                        val buffer = ByteArray(64 * 1024)
                        ZipOutputStream(output.outputStream().buffered()).use { zip ->
                            zip.setLevel(1)
                            original?.let(::ZipFile).use { base ->
                                if (base != null) {
                                    validateBase(base)
                                    base.comment?.let(zip::setComment)
                                    for (entry in base.entries()) {
                                        if (entry.name !in covered) copyEntry(base, entry, zip, buffer)
                                    }
                                }
                                if (base?.getEntry("transform_config.xml") == null) {
                                    zip.putNextEntry(ZipEntry("transform_config.xml"))
                                    zip.write("<IconTransform/>".toByteArray())
                                    zip.closeEntry()
                                }
                            }
                            for ((resource, hash) in wanted) {
                                val isNew = resource in incoming.hashes
                                val source = if (isNew) updates else checkNotNull(previous)
                                val sourceName = (if (isNew) incoming.names else checkNotNull(oldIndex).names).getValue(resource)
                                val entry = requireNotNull(source.getEntry(sourceName)) { "Theme archive is missing $sourceName" }
                                copyEntry(source, entry, zip, buffer, names.getValue(resource), hash)
                            }
                            writeIndex(zip, Index(wanted.keys.map { it.pkg }.toSet(), wanted))
                        }
                        require(output.length() <= MAX_ARCHIVE) { "Theme archive exceeds size limit" }
                        Change.INSTALL
                    }
                }
            }
        }

    private fun validateBase(zip: ZipFile) {
        require(zip.getEntry(INDEX) == null) { "Original theme already has MonoIcon metadata" }
        require(zip.size() <= MAX_FILES) { "Original theme archive contains too many files" }
        val names = HashSet<String>()
        var expanded = 0L
        for (entry in zip.entries()) {
            val name = entry.name
            require(name.isNotEmpty() && name.length <= 1024 && names.add(name)) {
                "Original theme archive contains a duplicate or invalid file name"
            }
            require(!name.startsWith(SHADOW)) { "Original theme contains reserved MonoIcon resources" }
            require(!name.startsWith('/') && '\\' !in name && name.none { it.code < 32 } &&
                name.removeSuffix("/").split('/').none { it == ".." || it == "." || it.isEmpty() }) {
                "Original theme archive contains an invalid file path"
            }
            require(entry.size in 0..MAX_ARCHIVE && entry.compressedSize in 0..MAX_ARCHIVE) {
                "Original theme archive contains a file of invalid size"
            }
            expanded += entry.size
            require(expanded <= MAX_EXPANDED) { "Original theme archive exceeds the expanded size limit" }
            val upper = name.uppercase(java.util.Locale.ROOT)
            require(!(upper.startsWith("META-INF/") &&
                listOf(".RSA", ".DSA", ".EC", ".SF").any(upper::endsWith))) { "Signed theme archive" }
        }
    }

    private fun writeIndex(zip: ZipOutputStream, index: Index) {
        val text = buildString {
            for (pkg in index.packages.sorted()) append(pkg).append('\n')
            for ((resource, hash) in index.hashes) {
                append(resource.pkg).append('\t').append(resource.name).append('\t').append(hash).append('\n')
            }
        }.toByteArray()
        require(text.size <= MAX_INDEX) { "MonoIcon theme metadata exceeds the size limit" }
        zip.putNextEntry(ZipEntry(INDEX))
        zip.write(text)
        zip.closeEntry()
    }

    private fun readIndex(zip: ZipFile, validateTemplates: Boolean, shortcutPaths: Collection<String>? = null): Index {
        require(zip.size() <= 2 * MAX_FILES + 2) { "MonoIcon theme archive contains too many files" }
        val index = requireNotNull(zip.getEntry(INDEX)) { "Missing MonoIcon theme metadata" }
        require(index.size in 0..MAX_INDEX) { "MonoIcon theme metadata has an invalid size" }
        val packages = HashSet<String>()
        val entries = LinkedHashMap<Resource, String>()
        val body = ByteArray(index.size.toInt())
        DataInputStream(zip.getInputStream(index)).use { input ->
            input.readFully(body)
            if (input.read() != -1) throw IOException("Oversized theme resource")
        }
        var resources = 0
        for (line in body.inputStream().bufferedReader().lineSequence()) {
            if (line.isEmpty()) continue
            // In system_server retain only the requested paths and ALL their owners, including
            // package/activity collisions. The installer still checks every resource in the ZIP.
            if (shortcutPaths != null) {
                val first = line.indexOf('\t')
                if (first >= 0) {
                    require(++resources < MAX_FILES) { "Too many theme resources" }
                    val start = first + 1
                    val length = line.indexOf('\t', start) - start
                    if (shortcutPaths.none { it.length == length && line.regionMatches(start, it, 0, length) }) continue
                } else if (shortcutPaths.none { it.startsWith(DRAWABLES + line) }) continue
            }
            val fields = line.split('\t', limit = 4)
            val pkg = fields.first()
            validatePackage(pkg)
            if (fields.size == 1) {
                require(packages.add(pkg)) { "MonoIcon theme metadata contains a duplicate package" }
            } else {
                require(fields.size == 3 && pkg in packages && digestPattern.matches(fields[2])) {
                    "MonoIcon theme metadata contains an invalid icon entry"
                }
                val name = fields[1]
                validateName(pkg, name)
                require(entries.size < MAX_FILES && entries.put(Resource(pkg, name), fields[2]) == null) {
                    "MonoIcon theme metadata contains too many or duplicate icon entries"
                }
            }
        }
        validateLiveResources(entries.keys, requireFace = validateTemplates)
        val result = Index(packages, entries)
        for ((resource, name) in result.names) {
            val entry = requireNotNull(zip.getEntry(name)) { "Missing icon resource" }
            require(entry.size in pngHeader.size.toLong()..MAX_PNG) {
                "MonoIcon theme archive contains a missing or invalid icon file"
            }
            if (resource.name.endsWith(LiveIconManifest.XML)) {
                require(entry.size <= LiveIconManifest.MAX_BYTES)
                // The active archive is already fingerprinted by ThemeArchiveStore. Permit
                // old recipes there across upgrades, but verify every new descriptor.
                if (validateTemplates) {
                    val bytes = zip.getInputStream(entry).use { it.readNBytes(LiveIconManifest.MAX_BYTES + 1) }
                    LiveIconManifest.validate(resource.pkg, bytes)
                }
            }
        }
        return result
    }

    fun validPackage(pkg: String): Boolean = pkg.length in 1..255 && packagePattern.matches(pkg)

    private fun validatePackage(pkg: String) {
        require(validPackage(pkg)) { "Invalid theme package name" }
    }

    /** Stock artwork and exported icons use the same case-sensitive launcher aliases. */
    fun activityIconFileName(pkg: String, activity: String): String {
        val cls = if (activity.startsWith('.')) pkg + activity else activity
        return if (cls.startsWith("$pkg.")) "$cls.png" else "$pkg#$cls.png"
    }

    private fun validateName(pkg: String, name: String) {
        require(isValidIconPath(pkg, name) || LiveIconManifest.validPath(pkg, name)) {
            "Invalid icon path in MonoIcon theme archive for $pkg"
        }
    }

    private fun validateLiveResources(resources: Set<Resource>, requireFace: Boolean) {
        val directories = mutableMapOf<String, MutableSet<String>>()
        for (entry in resources) {
            if (entry.name.startsWith(DRAWABLES)) continue
            val directory = entry.name.substringBeforeLast('/')
            val owned = directories.getOrPut(entry.pkg) { mutableSetOf() }
            if (!owned.add(directory)) continue
            // One package and its primary launcher alias. Previously installed templates
            // drew all geometry in XML and remain readable during an incremental migration.
            require(owned.size <= 2) { "Too many live icon resources" }
            fun has(suffix: String) = Resource(entry.pkg, directory + suffix) in resources
            require(has(LiveIconManifest.XML) && has(LiveIconManifest.QUIET)) { "Incomplete live icon" }
            if (requireFace && LiveIconManifest.needsFace(entry.pkg)) {
                require(has(LiveIconManifest.FACE)) { "Missing live icon face" }
            }
        }
    }

    fun isValidIconPath(pkg: String, name: String): Boolean {
        if (name.length > 1024 || !name.startsWith(DRAWABLES) || !name.endsWith(".png")) {
            return false
        }
        val stem = name.removePrefix(DRAWABLES).removeSuffix(".png")
        if (stem == pkg) return true
        if (!stem.startsWith("$pkg#") && !stem.startsWith("$pkg.")) return false

        // Android activity aliases need only fit in a single UTF-8 ZIP entry and index field.
        val component = stem.substring(pkg.length + 1)
        return component.isNotEmpty() && component.none { it == '/' || it == '\\' || it.isISOControl() } &&
            Charsets.UTF_8.newEncoder().canEncode(component)
    }

    private fun copyEntry(from: ZipFile, entry: ZipEntry, to: ZipOutputStream, buffer: ByteArray, name: String = entry.name,
                          expectedHash: String? = null) {
        val copy = if (name == entry.name) ZipEntry(entry) else ZipEntry(name)
        if (copy.method == ZipEntry.DEFLATED) copy.compressedSize = -1
        to.putNextEntry(copy)
        val crc = CRC32()
        val sha = expectedHash?.let { MessageDigest.getInstance("SHA-256") }
        from.getInputStream(entry).use { transfer(it, to, entry.size, buffer, crc, sha) }
        if (crc.value != entry.crc || (sha != null && hex(sha.digest()) != expectedHash)) {
            throw IOException("Theme entry checksum mismatch")
        }
        to.closeEntry()
    }

    private fun transfer(input: InputStream, output: OutputStream, size: Long, buffer: ByteArray, crc: CRC32? = null,
                         sha: MessageDigest? = null) {
        var remaining = size
        while (remaining > 0) {
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (count <= 0) throw IOException("Truncated theme resource")
            output.write(buffer, 0, count)
            crc?.update(buffer, 0, count)
            sha?.update(buffer, 0, count)
            remaining -= count
        }
        if (input.read() != -1) throw IOException("Oversized theme resource")
    }

    internal fun hex(bytes: ByteArray): String = buildString(2 * bytes.size) {
        for (byte in bytes) {
            val value = byte.toInt() and 255
            append("0123456789abcdef"[value ushr 4])
            append("0123456789abcdef"[value and 15])
        }
    }
}
