package com.jerrey.monoicon.hook

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.os.UserHandle
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.archive.ThemeIconZip
import io.github.libxposed.api.XposedInterface
import java.io.File

/**
 * The native HyperOS 4 launcher reads resource shortcuts directly from the publisher APK.
 * For a shortcut with no file, URI or resource flag it instead reads the inline bitmap.
 * Only replace outgoing clones. The publisher and ShortcutService's stored records stay intact.
 */
internal object HyperOs4ShortcutIcons {
    private const val TAG = "MonoIcon.Shortcuts"
    private const val HOME = "com.miui.home"
    private const val SERVICE = "com.android.server.pm.ShortcutService\$LocalService"
    @Volatile private var notifyLauncher: ((String) -> Unit)? = null
    val cache = ShortcutIconCache { pkg ->
        runCatching { notifyLauncher?.invoke(pkg) }.onFailure { logw(TAG, "Shortcut refresh unavailable", it) }
    }

    fun install(api: XposedInterface, loader: ClassLoader, systemContext: () -> Context) {
        val local = loader.loadClass(SERVICE)
        val adapter = ShortcutIconAdapter(systemContext)
        // LauncherApps' ordinary and asynchronous queries both use this method for pinned
        // records. Wait for the framework to enforce user visibility and release its lock.
        val query = local.declaredMethods.single {
            it.name == "getShortcuts" && it.returnType == List::class.java &&
                it.parameterTypes.getOrNull(0) == Int::class.javaPrimitiveType &&
                it.parameterTypes.getOrNull(1) == String::class.java
        }
        val listener = runCatching {
            val owner = local.declaredFields.single { it.type == local.enclosingClass }.apply { isAccessible = true }
            val notify = owner.type.getDeclaredMethod("notifyListeners", String::class.java, Integer.TYPE)
                .apply { isAccessible = true }
            owner to notify
        }.getOrNull()
        runCatching { api.deoptimize(query) }
        HookRegistry.intercept(api, query) { call ->
            val original = call.proceed()
            if (call.getArg(0) != 0 || call.getArg(1) != HOME || original !is List<*> || original.isEmpty()) {
                return@intercept original
            }
            try {
                if (listener != null && notifyLauncher == null) {
                    val service = listener.first.get(call.thisObject)
                    notifyLauncher = { pkg -> listener.second.invoke(service, pkg, 0) }
                }
                val snapshot = cache.snapshot
                if (snapshot.isEmpty()) original else adapter.replace(original, snapshot)
            } catch (failure: Throwable) {
                logw(TAG, "Keeping original shortcut icons", failure)
                original
            }
        }
    }
}

/** Only the theme observer worker opens the archive or decodes PNGs, never a Binder call. */
internal class ShortcutIconCache(private val notifyChanged: (String) -> Unit) {
    data class Tile(val bitmap: Bitmap?, val changedAt: Long, val bytes: ByteArray? = null)
    private val paths = HyperOs4Shortcut.catalog.mapValues { it.value.path }
    @Volatile var snapshot = emptyMap<String, Tile>()
        private set

    /** A failed first read keeps the previous snapshot until the observer's one delayed retry. */
    fun reload(archive: File, retryOnFailure: Boolean): Boolean {
        val previous = snapshot
        val pngs = runCatching { ThemeIconZip.shortcutPngs(archive, paths) }.getOrElse {
            if (retryOnFailure && it is java.io.IOException) return false
            logw("MonoIcon.Shortcuts", "Shortcut icon archive unavailable", it)
            emptyMap()
        }
        val next = previous.toMutableMap()
        for (pkg in paths.keys) {
            val bytes = pngs[pkg]
            val old = previous[pkg]
            if (old?.bytes.contentEquals(bytes)) continue
            val bitmap = bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
            if (bitmap == null && old?.bitmap == null) continue
            // Keep a timestamp after removal so a launcher caching the themed bitmap refetches
            // the publisher resource. Unchanged archives never advance this timestamp.
            val changedAt = maxOf(System.currentTimeMillis(), (old?.changedAt ?: 0L) + 1)
            next[pkg] = Tile(bitmap, changedAt, if (bitmap == null) null else bytes)
        }
        snapshot = next
        for ((pkg, tile) in next) if (previous[pkg] !== tile) {
            logd("MonoIcon.Shortcuts") { "Shortcut icon changed package=$pkg themed=${tile.bitmap != null}" }
            notifyChanged(pkg)
        }
        return true
    }
}

internal class ShortcutIconAdapter(systemContext: () -> Context) {
    private val system by lazy(systemContext)
    private val type = ShortcutInfo::class.java
    private val clone = type.getMethod("clone", Integer.TYPE)
    private val getFlags = type.getMethod("getFlags")
    private val clearFlags = type.getMethod("clearFlags", Integer.TYPE)
    private val copyFields = type.getMethod("copyNonNullFieldsFrom", type)
    private val setTimestamp = runCatching { type.getMethod("setTimestamp", java.lang.Long.TYPE) }.getOrNull()
    private val owner = UserHandle.getUserHandleForUid(0)

    fun replace(original: List<*>, tiles: Map<String, ShortcutIconCache.Tile>): List<*> {
        var updated: ArrayList<Any?>? = null
        for ((index, item) in original.withIndex()) {
            if (item !is ShortcutInfo) continue
            val target = HyperOs4Shortcut.catalog[item.`package`] ?: continue
            if (item.id != target.id || !item.isPinned || !item.isEnabled || item.isImmutable || item.userHandle != owner ||
                item.activity?.let { it.packageName != target.pkg || it.className != target.activity } == true) continue
            val flags = getFlags.invoke(item) as Int
            if (flags and (RESOURCE or FILE or URI) != RESOURCE) continue
            val tile = tiles[target.pkg] ?: continue
            // ShortcutInfo's key-only parcel includes flags and timestamp but no Icon.
            val bitmap = if (flags and KEY_FIELDS_ONLY == 0) tile.bitmap else null
            val stamp = setTimestamp?.takeIf { tile.changedAt > item.lastChangedTimestamp }
            if (bitmap == null && stamp == null) continue
            val copy = clone.invoke(item, 0) as ShortcutInfo
            if (bitmap != null) {
                // Give the framework an icon-only update with the same user, package and ID.
                // Its normal merge clears all obsolete resource, URI and file metadata together.
                val publisher = object : ContextWrapper(system) {
                    override fun getPackageName() = target.pkg
                }
                val patch = ShortcutInfo.Builder(publisher, target.id)
                    .setIcon(Icon.createWithBitmap(bitmap)).build()
                copyFields.invoke(copy, patch)
                clearFlags.invoke(copy, RESOURCE or ADAPTIVE_BITMAP)
            }
            stamp?.invoke(copy, tile.changedAt)
            if (updated == null) updated = ArrayList(original)
            updated[index] = copy
        }
        return updated ?: original
    }

    private companion object {
        // android.content.pm.ShortcutInfo flags used by the launcher's native loader.
        const val RESOURCE = 1 shl 2
        const val FILE = 1 shl 3
        const val KEY_FIELDS_ONLY = 1 shl 4
        const val ADAPTIVE_BITMAP = 1 shl 9
        const val URI = 1 shl 15
    }
}
