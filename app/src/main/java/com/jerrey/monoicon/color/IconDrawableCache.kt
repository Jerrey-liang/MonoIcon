package com.jerrey.monoicon.color

import android.graphics.drawable.Drawable
import java.util.LinkedHashMap

/** Keeps original APK drawables by component before HyperOS replaces them with themed layers. */
object IconDrawableCache {

    /** Maximum retained raw drawables (LRU eviction beyond this). */
    private const val MAX_ENTRIES = 256

    private val lock = Any()

    private val store = object : LinkedHashMap<String, Drawable>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Drawable>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    fun put(identity: String, drawable: Drawable) {
        synchronized(lock) {
            store[identity] = drawable
        }
    }

    fun get(identity: String): Drawable? = synchronized(lock) {
        store[identity]
    }

    fun remove(identity: String) {
        synchronized(lock) {
            store.remove(identity)
        }
    }

    /**
     * Removes every entry whose key starts with [prefix]
     * (e.g. `"com.pkg/"` invalidates all `com.pkg/`-prefixed identities).
     */
    fun removeByPrefix(prefix: String) {
        synchronized(lock) {
            val pkg = prefix.removeSuffix("/")
            store.keys.removeAll { it == pkg || it.startsWith(prefix) }
        }
    }

    /**
     * First cached raw drawable for [packageName] — either the bare
     * package key (SystemUI notification icons) or a
     * `"<packageName>/<class>"` entry (task/launcher identities) — or null.
     *
     * Recents hands us the *task's* top component, which is frequently not the
     * launcher activity captured by the RawIconProvider hook — this
     * package-level fallback keeps the raw-APK mask tier working there.
     */
    fun getByPackage(packageName: String): Drawable? {
        if (packageName.isEmpty()) return null
        val prefix = packageName + "/"
        return synchronized(lock) {
            store[packageName] ?: store.entries.firstOrNull { it.key.startsWith(prefix) }?.value
        }
    }

    fun clear() {
        synchronized(lock) {
            store.clear()
        }
    }
}
