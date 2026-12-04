package com.jerrey.monoicon.theme.wallpaper

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import com.jerrey.monoicon.config.ConfigManager

/** Shares home-wallpaper seed colors with the verified same-user hook processes. */
class WallpaperColorProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        require(method == METHOD_READ && arg == null)
        val app = context ?: return Bundle.EMPTY
        val uid = Binder.getCallingUid()
        val sameUser = uid / PER_USER_RANGE == Process.myUid() / PER_USER_RANGE
        val allowed = sameUser && (uid == Process.myUid() || HOOK_PACKAGES.any { packageName ->
            runCatching { app.packageManager.getApplicationInfo(packageName, 0).uid == uid }.getOrDefault(false)
        })
        if (!allowed) throw SecurityException("Wallpaper colors are restricted to same-user hook processes")
        val identity = Binder.clearCallingIdentity()
        try {
            ConfigManager.init(app)
            val colors = WallpaperSourceRepository.readColorsForProvider(app)
            return Bundle().apply {
                putIntArray(SYSTEM_COLORS, colors.system.toIntArray())
                putIntArray(ROOT_COLORS, colors.root.toIntArray())
                putBoolean(ROOT_FROM_ANDROID, colors.rootFromAndroid)
            }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    internal data class Colors(
        val system: List<Int> = emptyList(),
        val root: List<Int> = emptyList(),
        val rootFromAndroid: Boolean = false,
    )

    companion object {
        private const val PER_USER_RANGE = 100_000
        private const val METHOD_READ = "readHomeColors"
        private const val SYSTEM_COLORS = "systemColors"
        private const val ROOT_COLORS = "rootColors"
        private const val ROOT_FROM_ANDROID = "rootFromAndroid"
        private val HOOK_PACKAGES = listOf("com.miui.home", "com.android.systemui")
        internal val URI: Uri = Uri.parse("content://${WallpaperSourceRepository.MODULE}.wallpaper.color/home")

        internal fun read(context: Context): Colors? = runCatching {
            val colors = context.contentResolver.call(URI, METHOD_READ, null, null) ?: return null
            Colors(
                colors.getIntArray(SYSTEM_COLORS)?.toList().orEmpty(),
                colors.getIntArray(ROOT_COLORS)?.toList().orEmpty(),
                colors.getBoolean(ROOT_FROM_ANDROID),
            )
        }.getOrNull()
    }
}
