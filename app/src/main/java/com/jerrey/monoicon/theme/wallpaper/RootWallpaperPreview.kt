package com.jerrey.monoicon.theme.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import androidx.annotation.Keep
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.util.concurrent.TimeUnit

internal object RootWallpaperPreview {
    private const val TAG = "MonoIcon.Wallpaper"
    private const val PER_USER_RANGE = 100_000
    private const val TIMEOUT_SECONDS = 6L
    private const val RETRY_DELAY_MS = 5_000L
    private val installedApk = Regex("(?:/data/app/|/mnt/expand/[^/]+/app/).+/base\\.apk")
    private var retryAfter = 0L // The repository serializes Root reads.

    fun read(context: Context, liveWallpaper: Boolean): Bitmap? {
        if (SystemClock.elapsedRealtime() < retryAfter) {
            logd(TAG) { "Root wallpaper skipped during retry delay" }
            return null
        }
        val apk = context.applicationInfo.sourceDir
        val output = runCatching {
            // Only pass PackageManager's installed base APK to a root process.
            require(installedApk.matches(apk) && File(apk).canonicalPath == apk)
            File.createTempFile("wallpaper-preview-", ".png", context.cacheDir)
        }.onFailure { logw(TAG, "Cannot prepare Root wallpaper reader", it) }.getOrNull() ?: return null
        val quotedApk = "'" + apk.replace("'", "'\\''") + "'"
        val user = Process.myUid() / PER_USER_RANGE
        val mode = if (liveWallpaper) "live" else "auto"
        val entry = WallpaperPreviewRootProcess::class.java.name
        val command = "exec /system/bin/env CLASSPATH=$quotedApk /system/bin/app_process /system/bin $entry $user $mode"

        var child: java.lang.Process? = null
        return try {
            logd(TAG) { "Requesting Root wallpaper mode=$mode" }
            val devNull = File("/dev/null")
            val process = ProcessBuilder("su", "-c", command)
                .redirectInput(devNull).redirectError(devNull).redirectOutput(output).start()
            child = process
            val completed = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val exitCode = if (completed) process.exitValue() else null
            if (exitCode == 0) {
                WallpaperPreviewImages.decode(output).also {
                    logd(TAG) { "Root wallpaper bytes=${output.length()} decoded=${it != null}" }
                }
            } else {
                logw(TAG, "Root wallpaper failed timeout=${!completed} exit=$exitCode")
                retryAfter = SystemClock.elapsedRealtime() + RETRY_DELAY_MS
                null
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            logw(TAG, "Root wallpaper interrupted", error)
            null
        } catch (error: Exception) {
            logw(TAG, "Root wallpaper read failed", error)
            retryAfter = SystemClock.elapsedRealtime() + RETRY_DELAY_MS
            null
        } finally {
            child?.let { if (it.isAlive) it.destroyForcibly() }
            output.delete()
        }
    }
}

/** Reads a system wallpaper descriptor or the compositor's wallpaper layer as root. */
@Keep
internal object WallpaperPreviewRootProcess {
    private const val HOME = WallpaperManager.FLAG_SYSTEM
    private const val WALLPAPER = "android.app.IWallpaperManager"
    private const val WINDOW = "android.view.IWindowManager"
    private const val MAX_CAPTURE_PIXELS = 16_000_000L
    private const val CAPTURE_ATTEMPTS = 4

    @JvmStatic
    fun main(args: Array<String>) {
        if (Process.myUid() != 0 || args.size != 2) return
        val user = args[0].toIntOrNull()?.takeIf { it >= 0 } ?: return
        val mode = args[1]
        if (mode != "live" && mode != "auto") return

        val bitmap = runCatching {
            HiddenApiBypass.addHiddenApiExemptions(
                "Landroid/os/ServiceManager;", "Landroid/app/ActivityManager;->getCurrentUser",
                "Landroid/app/IWallpaperManager", "Landroid/view/IWindowManager",
            )
            val staticWallpaper = if (mode == "auto") runCatching { readStaticWallpaper(user) }.getOrNull() else null
            staticWallpaper ?: captureWallpaper(user)
        }.getOrNull() ?: return
        try {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, System.out)
            System.out.flush()
        } finally {
            bitmap.recycle()
        }
    }

    private fun readStaticWallpaper(user: Int): Bitmap? {
        val contract = Class.forName(WALLPAPER)
        val manager = service("wallpaper", contract) ?: return null
        // The service may still retain a static file after the user switches to a live wallpaper.
        if (contract.getMethod("getWallpaperInfo", Integer.TYPE).invoke(manager, user) != null) return null

        val callback = Class.forName("android.app.IWallpaperManagerCallback")
        val getter = runCatching {
            contract.getMethod("getWallpaperWithFeature", String::class.java, String::class.java,
                callback, Integer.TYPE, Bundle::class.java, Integer.TYPE, java.lang.Boolean.TYPE)
        }.getOrNull()
        if (getter == null) {
            val legacy = contract.getMethod("getWallpaper", String::class.java, callback,
                Integer.TYPE, Bundle::class.java, Integer.TYPE)
            val descriptor = legacy.invoke(manager, "android", null, HOME, Bundle(), user) as? ParcelFileDescriptor
            return descriptor?.use(WallpaperPreviewImages::decode)
        }
        for (cropped in listOf(true, false)) {
            val descriptor = runCatching {
                getter.invoke(manager, "android", null, null, HOME, Bundle(), user, cropped) as? ParcelFileDescriptor
            }.getOrNull() ?: continue
            runCatching { descriptor.use(WallpaperPreviewImages::decode) }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun captureWallpaper(user: Int): Bitmap? {
        val contract = Class.forName(WINDOW)
        val manager = service("window", contract) ?: return null
        val currentUser = Class.forName("android.app.ActivityManager").getMethod("getCurrentUser")
        val keyguardLocked = contract.getMethod("isKeyguardLocked")
        val screenshot = contract.getMethod("screenshotWallpaper")
        fun isHomeVisibleUser() = currentUser.invoke(null) == user && keyguardLocked.invoke(manager) == false

        for (attempt in 0 until CAPTURE_ATTEMPTS) {
            if (!isHomeVisibleUser()) return null
            val frame = screenshot.invoke(manager) as? Bitmap
            if (frame != null) {
                try {
                    if (!isHomeVisibleUser()) return null
                    return boundFrame(frame)
                } finally {
                    frame.recycle()
                }
            }
            if (attempt < CAPTURE_ATTEMPTS - 1) Thread.sleep(150L * (attempt + 1))
        }
        return null
    }

    private fun boundFrame(frame: Bitmap): Bitmap? {
        // Bound the software readback of the compositor buffer before creating a preview.
        if (frame.width.toLong() * frame.height > MAX_CAPTURE_PIXELS) return null
        val software = frame.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        val (width, height) = WallpaperImagePolicy.previewDimensions(software.width, software.height)
        val scaled = Bitmap.createScaledBitmap(software, width, height, true)
        if (scaled !== software) software.recycle()
        return scaled
    }

    private fun service(name: String, contract: Class<*>): Any? {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, name) as? IBinder ?: return null
        return Class.forName("${contract.name}\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
    }
}
