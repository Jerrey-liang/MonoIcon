package com.jerrey.monoicon.ui.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.provider.Settings

internal object InstalledAppsPermission {
    const val NAME = "com.android.permission.GET_INSTALLED_APPS"
    private const val PERMISSION_OWNER = "com.lbe.security.miui"

    fun isGranted(context: Context): Boolean =
        context.checkSelfPermission(NAME) == PackageManager.PERMISSION_GRANTED || !requiresRuntimeGrant(context)

    // AOSP exposes launcher activities through the manifest's <queries> declaration.
    fun requiresRuntimeGrant(context: Context): Boolean = try {
        val info = context.packageManager.getPermissionInfo(NAME, 0)
        info.packageName == PERMISSION_OWNER && info.protection == PermissionInfo.PROTECTION_DANGEROUS
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun openSettings(activity: Activity) {
        val editor = Intent("miui.intent.action.APP_PERM_EDITOR")
            .setPackage("com.miui.securitycenter")
            .putExtra("extra_pkgname", activity.packageName)
        try {
            activity.startActivity(editor)
            return
        } catch (_: ActivityNotFoundException) {
            // Some HyperOS versions only expose the standard app-details page.
        } catch (_: SecurityException) {
            // The vendor editor can also be restricted to system callers.
        }
        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", activity.packageName, null)))
    }
}
