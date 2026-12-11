package com.jerrey.monoicon.theme.mask

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager.ComponentInfoFlags
import com.jerrey.monoicon.cache.BoundedSingleFlightCache

/** Package artwork may replace the application icon shared by activities. */
internal object PackageIconEligibility {
    private val components = BoundedSingleFlightCache<ComponentName, Boolean>(
        maxEntries = 512, maxWeight = 512L, weigher = { 1L },
    )

    fun usesApplicationIcon(activity: ActivityInfo): Boolean =
        activity.iconResource == activity.applicationInfo.icon

    fun isPackageDefault(context: Context, identity: String): Boolean {
        if ('/' !in identity) return identity.isNotBlank()
        val component = ComponentName.unflattenFromString(identity) ?: return false
        return components.getOrCreate(component) {
            runCatching { context.packageManager.getActivityInfo(component, ComponentInfoFlags.of(0)) }
                .getOrNull()?.let(::usesApplicationIcon)
        } == true
    }

    fun invalidatePackage(packageName: String) {
        components.invalidate { it.packageName == packageName }
    }
}
