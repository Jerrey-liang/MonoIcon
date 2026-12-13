package com.jerrey.monoicon.theme.mask

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import com.jerrey.monoicon.BuildConfig
import java.io.FileNotFoundException

/** The module owns both Internet access and cache storage. Verified hook hosts can only read pinned pairs. */
class PerfectIconProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Perfect Icons are read-only")
        val app = context ?: throw FileNotFoundException()
        checkCaller(app)
        val name = packageFrom(uri) ?: throw FileNotFoundException()
        val identity = Binder.clearCallingIdentity()
        try {
            val file = PerfectIcons.verifiedFile(app, name)
            if (file != null) return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            if (uri.getQueryParameter(REQUEST) == "1") PerfectIcons.request(app, name)
            throw FileNotFoundException("Perfect Icons pair unavailable")
        } finally { Binder.restoreCallingIdentity(identity) }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val app = context ?: return Bundle.EMPTY
        checkCaller(app)
        require(method == READY && arg == PerfectIcons.UPSTREAM_COMMIT)
        val candidates = requireNotNull(extras?.getStringArrayList(PACKAGES))
        require(candidates.size <= BATCH)
        val identity = Binder.clearCallingIdentity()
        try {
            return Bundle().apply {
                putStringArrayList(PACKAGES, candidates.filterTo(ArrayList()) { PerfectIcons.verifiedFile(app, it) != null })
            }
        } finally { Binder.restoreCallingIdentity(identity) }
    }

    private fun checkCaller(app: Context) {
        val caller = Binder.getCallingUid()
        if (caller == Process.myUid()) return
        val host = callingPackage
        val allowed = caller / 100_000 == Process.myUid() / 100_000 && host != null && host in hosts &&
            runCatching {
                val info = app.packageManager.getApplicationInfo(host, 0)
                info.uid == caller && (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            }.getOrDefault(false)
        if (!allowed) throw SecurityException("Unknown Perfect Icons reader")
    }

    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    companion object {
        private const val AUTHORITY = BuildConfig.APPLICATION_ID + ".perfect.icons"
        private const val REQUEST = "request"
        private const val READY = "ready"
        private const val PACKAGES = "packages"
        private const val BATCH = 128
        private val hosts = listOf("com.miui.home", "com.android.systemui")
        internal val base: Uri = Uri.Builder().scheme("content").authority(AUTHORITY)
            .appendPath(PerfectIcons.UPSTREAM_COMMIT).build()

        internal fun uri(name: String, requestMissing: Boolean = false): Uri = base.buildUpon().appendPath(name)
            .apply { if (requestMissing) appendQueryParameter(REQUEST, "1") }.build()

        internal fun packageFrom(uri: Uri): String? {
            if (uri.scheme != "content" || uri.authority != AUTHORITY || uri.fragment != null) return null
            val segments = uri.pathSegments
            return segments.getOrNull(1)?.takeIf {
                segments.size == 2 && segments[0] == PerfectIcons.UPSTREAM_COMMIT && PerfectIconStore.validPackage(it)
            }
        }

        internal fun ready(context: Context, names: List<String>): List<String> {
            requireTrustedProvider(context)
            return names.chunked(BATCH).flatMap { batch ->
                val args = Bundle().apply { putStringArrayList(PACKAGES, ArrayList(batch)) }
                context.contentResolver.call(base, READY, PerfectIcons.UPSTREAM_COMMIT, args)
                    ?.getStringArrayList(PACKAGES).orEmpty()
            }
        }

        internal fun requireTrustedProvider(context: Context) {
            val pm = context.packageManager
            val provider = pm.resolveContentProvider(AUTHORITY, 0)
            val owner = pm.getApplicationInfo(BuildConfig.APPLICATION_ID, 0)
            if (provider == null || provider.packageName != BuildConfig.APPLICATION_ID ||
                provider.applicationInfo.uid != owner.uid ||
                owner.uid / 100_000 != Process.myUid() / 100_000) {
                throw SecurityException("Untrusted Perfect Icons provider")
            }
        }
    }
}
