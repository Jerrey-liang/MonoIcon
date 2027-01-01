package com.jerrey.monoicon.theme.mask

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import com.jerrey.monoicon.config.IconSourceGroups

/** Read the declared drawable directly. OEM application-icon getters can apply the active theme. */
internal object ApkIconArtwork {
    fun findActivityInfo(pm: PackageManager, identity: String): ActivityInfo? =
        ComponentName.unflattenFromString(identity)?.let {
            runCatching { pm.getActivityInfo(it, PackageManager.ComponentInfoFlags.of(0)) }.getOrNull()
        }

    fun load(pm: PackageManager, identity: String): Drawable =
        load(pm, identity.substringBefore('/'), findActivityInfo(pm, identity))

    fun load(pm: PackageManager, packageName: String, activity: ActivityInfo?): Drawable {
        val info = activity?.applicationInfo
            ?: pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
        if (info.packageName == packageName) IconSourceGroups.observe(packageName, info)
        val iconId = activity?.iconResource?.takeIf { it != 0 } ?: info.icon
        return if (iconId != 0) pm.getResourcesForApplication(info).getDrawable(iconId, null).mutate()
        else pm.defaultActivityIcon.mutate()
    }
}
