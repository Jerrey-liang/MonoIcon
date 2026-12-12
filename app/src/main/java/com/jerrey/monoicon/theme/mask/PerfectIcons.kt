package com.jerrey.monoicon.theme.mask

import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.LruCache
import com.jerrey.monoicon.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** On-demand, package-level adaptive artwork shared by MonoIcon and its hook hosts. */
object PerfectIcons {
    internal const val UPSTREAM_COMMIT = "fdbfc004a6ec068641b5a0d83c32a63452d05e30"
    private const val RAW = "https://raw.githubusercontent.com/pzcn/Perfect-Icons-Completion-Project"
    private const val RETRY_MS = 60_000L
    private const val MISSING_RETRY_MS = 24 * 60 * RETRY_MS
    private const val MIB = 1024 * 1024

    private val lock = Any()
    private val catalogLock = Any()
    @Volatile private var catalog: Map<String, PerfectIconEntry>? = null
    private val pending = mutableSetOf<String>()
    private val retryAfter = mutableMapOf<String, Long>()
    private val revisions = mutableMapOf<String, Long>()
    private val announced = mutableMapOf<String, FileIdentity?>()
    private var serial = 0L
    private val listeners = CopyOnWriteArraySet<(String) -> Unit>()
    private val changes = MutableStateFlow(0L)
    val availability: StateFlow<Long> = changes.asStateFlow()

    // At most one queued request per exact package, with room for the full pinned catalog.
    private val workers = ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, ArrayBlockingQueue(2560),
        { job -> Thread(job, "MonoIcon-PerfectIcons").apply { isDaemon = true } },
    ).apply { allowCoreThreadTimeOut(true) }
    private val memory = object : LruCache<String, Foreground>(
        (Runtime.getRuntime().maxMemory() / 32).coerceIn(4L * MIB, 12L * MIB).toInt(),
    ) {
        override fun sizeOf(key: String, value: Foreground) = value.byteCount
    }

    /** Catalog lookups are local. Scanners can load the index once on their existing I/O thread. */
    fun isSupported(context: Context, packageName: String): Boolean =
        PerfectIconStore.validPackage(packageName) && runCatching { packageName in index(context) }.getOrDefault(false)

    /** Only archive and preview workers may read stored artwork on the calling thread. */
    internal fun mask(context: Context, packageName: String, size: Int, readStored: Boolean): Bitmap? {
        val foreground = memory.get(packageName) ?: if (readStored) cachedForeground(context, packageName) else null
        if (foreground != null) return foreground.clippedMask(size)
        request(context, packageName)
        return null
    }

    private fun cachedForeground(context: Context, packageName: String): Foreground? {
        if (!PerfectIconStore.validPackage(packageName)) return null
        return runCatching {
            val entry = index(context)[packageName] ?: return null
            val layers = if (isOwner(context)) readLocal(context, packageName, entry)
                else readRemote(context, packageName, entry, requestMissing = false)
            layers?.let(::decodeForeground)?.also { remember(packageName, it) }
        }.getOrNull()
    }

    /** Committed pairs in this user's module-owned store, for archive reconciliation on an I/O thread. */
    fun cachedPackages(context: Context): Set<String> {
        if (!isOwner(context)) return emptySet()
        return runCatching {
            directory(context).listFiles().orEmpty().mapNotNullTo(mutableSetOf()) { file ->
                if (!file.name.endsWith(PerfectIconStore.EXTENSION)) return@mapNotNullTo null
                val name = file.name.removeSuffix(PerfectIconStore.EXTENSION)
                name.takeIf { verifiedFile(context, name) != null }
            }
        }.getOrDefault(emptySet())
    }

    /** A retry becoming eligible must also invalidate a cached lower-priority launcher recipe. */
    fun revision(packageName: String): Long = synchronized(lock) {
        clearExpiredRetry(packageName)
        revisions[packageName] ?: 0L
    }

    fun addListener(listener: (String) -> Unit) { listeners.add(listener) }
    fun removeListener(listener: (String) -> Unit) { listeners.remove(listener) }

    internal fun request(context: Context, packageName: String) {
        if (catalog?.containsKey(packageName) == false || !PerfectIconStore.validPackage(packageName)) return
        synchronized(lock) {
            clearExpiredRetry(packageName)
            if (packageName in retryAfter || !pending.add(packageName)) return
        }
        val app = context.applicationContext ?: context
        try {
            workers.execute {
                var delay = RETRY_MS
                var loaded = false
                try {
                    val entry = index(app)[packageName] ?: return@execute
                    if (isOwner(app)) {
                        loadOwned(app, packageName, entry)
                    } else {
                        observe(app, packageName)
                        val layers = readRemote(app, packageName, entry, requestMissing = true)
                            ?: throw IOException("Pair pending")
                        remember(packageName, decodeForeground(layers))
                    }
                    loaded = true
                } catch (_: MissingLayer) {
                    delay = MISSING_RETRY_MS
                } catch (_: Exception) {
                    // Cached artwork from other sources remains usable until a later request.
                } finally {
                    val reread = synchronized(lock) {
                        pending.remove(packageName)
                        if (!loaded && catalog?.containsKey(packageName) != false) {
                            retryAfter[packageName] = SystemClock.elapsedRealtime() + delay
                        }
                        if (loaded) watching.remove(packageName)
                        signaled.remove(packageName) && !loaded
                    }
                    if (reread) onPublished(app, packageName)
                }
            }
        } catch (_: RejectedExecutionException) {
            synchronized(lock) {
                pending.remove(packageName)
                retryAfter[packageName] = SystemClock.elapsedRealtime() + 1_000L
            }
        }
    }

    private fun clearExpiredRetry(name: String) {
        val deadline = retryAfter[name] ?: return
        if (SystemClock.elapsedRealtime() >= deadline) {
            retryAfter.remove(name)
            revisions[name] = ++serial
        }
    }

    private fun index(context: Context): Map<String, PerfectIconEntry> = catalog ?: synchronized(catalogLock) {
        catalog ?: run {
            val module = if (isOwner(context)) context else context.createPackageContext(BuildConfig.APPLICATION_ID, 0)
            module.assets.open("perfect-icons/packages.tsv").bufferedReader(Charsets.US_ASCII).use {
                PerfectIconStore.readCatalog(it, UPSTREAM_COMMIT)
            }.also { catalog = it }
        }
    }

    private fun isOwner(context: Context) =
        context.packageName == BuildConfig.APPLICATION_ID && context.applicationInfo.uid == Process.myUid()

    private fun directory(context: Context) = File(context.noBackupFilesDir, "perfect-icons/$UPSTREAM_COMMIT")

    private data class FileIdentity(val size: Long, val modified: FileTime, val key: Any?)
    private val verified = ConcurrentHashMap<String, FileIdentity>()

    private fun fileIdentity(file: File): FileIdentity? = try {
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            .takeIf { it.isRegularFile && it.size() in 126..(12L + 2L * PerfectIconStore.MAX_LAYER_BYTES) }
            ?.let { FileIdentity(it.size(), it.lastModifiedTime(), it.fileKey()) }
    } catch (_: IOException) { null }

    internal fun verifiedFile(context: Context, packageName: String): File? {
        if (!PerfectIconStore.validPackage(packageName)) return null
        val entry = index(context)[packageName] ?: return null
        val file = pairFile(context, packageName)
        val identity = fileIdentity(file) ?: return null
        if (verified[packageName] == identity) return file
        return if (readFile(file, entry, packageName, identity) != null) file else null
    }

    private fun pairFile(context: Context, name: String) = File(directory(context), name + PerfectIconStore.EXTENSION)

    private fun readLocal(context: Context, name: String, entry: PerfectIconEntry): PerfectIconStore.Layers? {
        val file = pairFile(context, name)
        val identity = fileIdentity(file) ?: return null
        return readFile(file, entry, name, identity)
    }

    private fun readFile(file: File, entry: PerfectIconEntry, name: String, identity: FileIdentity): PerfectIconStore.Layers? {
        return try {
            file.inputStream().use { PerfectIconStore.read(it, entry) }.also { verified[name] = identity }
        } catch (_: IOException) {
            verified.remove(name, identity)
            null
        }
    }

    private fun loadOwned(context: Context, name: String, entry: PerfectIconEntry) {
        val cached = readLocal(context, name, entry)
        if (cached != null) {
            remember(name, decodeForeground(cached))
            return
        }
        val layers = PerfectIconStore.Layers(
            download(name, 0, entry.background),
            download(name, 1, entry.foreground),
        )
        val foreground = decodeForeground(layers)
        val file = pairFile(context, name)
        PerfectIconStore.publish(file, layers)
        fileIdentity(file)?.let { verified[name] = it }
        remember(name, foreground, published = true)
        // Content observer registration is managed by Android. Keep the publicly observable
        // URI free of package names; the provider checks the caller before reporting readiness.
        context.contentResolver.notifyChange(PerfectIconProvider.base, null, 0)
    }

    private class MissingLayer : IOException()

    private fun download(name: String, layer: Int, expectedBlob: String): ByteArray {
        val connection = URL("$RAW/$UPSTREAM_COMMIT/icons/$name/$layer.png").openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 6_000
            connection.readTimeout = 8_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "image/png")
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_NOT_FOUND, HttpURLConnection.HTTP_GONE -> throw MissingLayer()
                else -> throw IOException("Perfect Icons HTTP ${connection.responseCode}")
            }
            if (connection.contentLengthLong > PerfectIconStore.MAX_LAYER_BYTES) throw IOException("Oversized icon")
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > PerfectIconStore.MAX_LAYER_BYTES - output.size()) throw IOException("Oversized icon")
                    output.write(buffer, 0, count)
                }
                output.toByteArray().also { PerfectIconStore.validate(it, expectedBlob) }
            }
        } finally { connection.disconnect() }
    }

    internal class Foreground(private val mask: Bitmap?) {
        // Cache verified empty artwork too, so a later source can serve it without another download.
        val byteCount get() = mask?.byteCount ?: 1

        // 1.png already includes adaptive overscan. Apply the same viewport as other AOSP masks.
        fun clippedMask(size: Int): Bitmap? = mask?.let { AospMonochromeFactory.rasterizeClipped(it, size) }
    }

    /** Existing pinned pairs remain readable on disk and over IPC. Decode only their artwork. */
    internal fun decodeForeground(layers: PerfectIconStore.Layers): Foreground {
        val bytes = layers.foreground
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Unreadable Perfect Icons foreground")
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > 512) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IOException("Unreadable Perfect Icons foreground")
        val mask = try {
            LabMonochromeExtractor.extractFromBitmap(bitmap, luminanceDelta = null)
        } finally {
            bitmap.recycle()
        }
        // Clipping an opaque single-color placeholder creates transparent corners that could
        // otherwise be mistaken for a glyph. Inspect coverage and detail before that crop.
        val tonal = mask?.config == Bitmap.Config.ARGB_8888
        if (mask != null && !AospMonochromeMaskStrategy.hasUsableGlyph(mask, tonal)) {
            mask.recycle()
            return Foreground(null)
        }
        return Foreground(mask)
    }

    private fun remember(name: String, foreground: Foreground, published: Boolean = false) {
        val notify = synchronized(lock) {
            if (memory.put(name, foreground) == null) revisions[name] = ++serial
            retryAfter.remove(name)
            val identity = verified[name]
            val changed = name !in announced || (published && announced[name] != identity)
            if (changed) {
                announced[name] = identity
                changes.value++
            }
            changed
        }
        if (notify) listeners.forEach { runCatching { it(name) } }
    }

    // Register before asking the owner for a pair. A callback racing with an in-flight
    // miss records a reread so that commit notifications are never lost.
    private val watching = mutableSetOf<String>()
    private val signaled = mutableSetOf<String>()
    private val observerLock = Any()
    @Volatile private var observer: ContentObserver? = null
    private var checking = false
    private var checkAgain = false

    private fun observe(context: Context, name: String) {
        synchronized(lock) { watching.add(name) }
        if (observer != null) return
        synchronized(observerLock) {
            if (observer != null) return
            PerfectIconProvider.requireTrustedProvider(context)
            val subscription = object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    if (uri == PerfectIconProvider.base) checkPublished(context)
                }
            }
            context.contentResolver.registerContentObserver(PerfectIconProvider.base, false, subscription)
            observer = subscription
        }
    }

    private fun checkPublished(context: Context) {
        synchronized(lock) {
            if (watching.isEmpty()) return
            if (checking) {
                checkAgain = true
                return
            }
            checking = true
        }
        try {
            workers.execute {
                while (true) {
                    val candidates = synchronized(lock) {
                        checkAgain = false
                        watching.toList()
                    }
                    runCatching { PerfectIconProvider.ready(context, candidates) }.getOrDefault(emptyList())
                        .forEach { onPublished(context, it) }
                    synchronized(lock) {
                        if (!checkAgain) {
                            checking = false
                            return@execute
                        }
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            synchronized(lock) { checking = false }
        }
    }

    private fun onPublished(context: Context, name: String) {
        synchronized(lock) {
            if (name !in watching) return
            retryAfter.remove(name)
            if (name in pending) {
                signaled.add(name)
                return
            }
        }
        request(context, name)
    }

    private fun readRemote(context: Context, name: String, entry: PerfectIconEntry,
                           requestMissing: Boolean): PerfectIconStore.Layers? {
        PerfectIconProvider.requireTrustedProvider(context)
        val uri = PerfectIconProvider.uri(name, requestMissing)
        val fd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use { PerfectIconStore.read(it, entry) }
    }
}
