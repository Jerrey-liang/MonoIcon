package com.jerrey.monoicon.hook

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.archive.ThemeIconZip
import java.io.File

/**
 * These are pinned launch entries for otherwise hidden apps. Other shortcuts (contacts,
 * conversations, documents) must keep their individual artwork, even in the same package.
 */
internal data class HyperOs4Shortcut(val pkg: String, val id: String, val activity: String) {
    val path = ThemeIconZip.DRAWABLES + ThemeIconZip.activityIconFileName(pkg, activity)

    /** Pinned artwork is never a package-wide fallback for other entry points. */
    fun entries(rendered: Map<String, File>): Map<String, File> =
        rendered[activity]?.let { mapOf(path to it) }.orEmpty()

    @SuppressLint("DiscouragedApi")
    fun resolve(pm: PackageManager): ActivityInfo? {
        return try {
            val info = pm.getActivityInfo(ComponentName(pkg, activity), PackageManager.ComponentInfoFlags.of(0))
            if (!info.enabled || !info.applicationInfo.enabled) return null
            // Resolve against the installed APK. Resource IDs can change on every system update.
            val icon = pm.getResourcesForApplication(info.applicationInfo).getIdentifier("shortcut_icon", "drawable", pkg)
            if (icon == 0) return null
            ActivityInfo(info).also { it.icon = icon }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (failure: Exception) {
            logw("MonoIcon.Shortcuts", "Shortcut artwork unavailable for $pkg", failure)
            null
        }
    }

    companion object {
        val catalog = listOf(
            HyperOs4Shortcut("com.miui.cloudservice", "micloud_shortcutId", "com.miui.cloudservice.ui.MiCloudMainActivity"),
            HyperOs4Shortcut("com.miui.newmidrive", "newmidrive_shortcutId", "com.miui.newmidrive.ui.MiDriveFamilyActivity"),
        ).associateBy { it.pkg }
    }
}
