package com.jerrey.monoicon.config

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.jerrey.monoicon.cache.BoundedSingleFlightCache

/** Share the same package classification between the launcher, SystemUI and the manager. */
internal object IconSourceGroups {
    @Volatile private var manager: PackageManager? = null
    private data class Installed(val group: IconSourceGroup, val nonSystemApp: Boolean)

    private val installed = BoundedSingleFlightCache<String, Installed>(
        maxEntries = 2048, maxWeight = 2048L, weigher = { 1L },
    )

    fun initialize(context: Context) {
        manager = (context.applicationContext ?: context).packageManager
    }

    @Suppress("DEPRECATION") // Some older games publish only android:isGame.
    fun classify(pkg: String, info: ApplicationInfo): IconSourceGroup = IconSourceGroup.classify(
        pkg, info.category == ApplicationInfo.CATEGORY_GAME || info.flags and ApplicationInfo.FLAG_IS_GAME != 0,
    )

    private val systemPartitions = listOf(
        "/system/", "/system_ext/", "/product/", "/vendor/", "/odm/", "/oem/", "/apex/", "/mi_ext/",
    )

    private fun packageOf(identity: String?) = identity?.trim()?.substringBefore('/')
        ?.takeUnless { it.isBlank() || it == "unknown" || ':' in it }

    /** Recheck the package even if a preview or offline recipe supplied its own classification. */
    fun canBeUserApp(identity: String?): Boolean {
        val pkg = packageOf(identity) ?: return false
        return !HyperOsPreinstalledApps.contains(pkg)
    }

    /** Keep the requested package even when a launcher supplies incomplete ApplicationInfo. */
    fun isNonSystemApp(info: ApplicationInfo, pkg: String = info.packageName.orEmpty()): Boolean {
        if (info.packageName != pkg) return false
        if (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return false
        if (systemPartitions.any { info.sourceDir?.startsWith(it) == true || info.publicSourceDir?.startsWith(it) == true }) {
            return false
        }
        return canBeUserApp(pkg)
    }

    /** Only a confirmed non-system package is eligible. Framework samples and anonymous icons are not. */
    fun isNonSystemApp(identity: String?, allowLookup: Boolean = true): Boolean {
        val pkg = packageOf(identity) ?: return false
        val metadata = installed.getIfPresent(pkg) ?: if (allowLookup) lookup(pkg) else null
        return metadata?.nonSystemApp == true
    }

    /** Capture metadata already obtained for the correct launcher profile, without another IPC. */
    fun observe(pkg: String, info: ApplicationInfo): IconSourceGroup {
        val resolved = Installed(classify(pkg, info), isNonSystemApp(info, pkg))
        if (installed.getIfPresent(pkg) != resolved) installed.replace(pkg, resolved)
        return resolved.group
    }

    /** Identities without ActivityInfo (including notifications) need at most one lookup per package. */
    fun resolve(pkg: String?, allowLookup: Boolean = true): IconSourceGroup {
        if (pkg.isNullOrEmpty()) return IconSourceGroup.OTHER
        installed.getIfPresent(pkg)?.let { return it.group }
        val fallback = IconSourceGroup.classify(pkg)
        if (!allowLookup || fallback == IconSourceGroup.GAME || ':' in pkg) return fallback
        return lookup(pkg)?.group ?: fallback
    }

    private fun lookup(pkg: String): Installed? {
        val pm = manager ?: return null
        return installed.getOrCreate(pkg) {
            try {
                val info = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                Installed(classify(pkg, info), isNonSystemApp(info, pkg))
            } catch (_: Exception) {
                // A missing or inaccessible package can be retried on the next bind.
                null
            }
        }
    }

    fun invalidate(pkg: String) = installed.invalidate { it == pkg }
}
