package com.jerrey.monoicon.hook

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import java.util.concurrent.TimeUnit

/** The theme archive is a system-wide resource owned by Android user 0. */
internal object HyperOs4Environment {
    private const val TAG = "MonoIcon.HyperOS"
    private val major = Regex("""^(?:OS|V)?(\d+)(?:\.|$)""", RegexOption.IGNORE_CASE)

    internal fun majorVersion(incremental: String, osVersion: String): Int? {
        val firmware = incremental.takeIf { it.startsWith("OS", ignoreCase = true) }
        val version = firmware ?: osVersion
        return major.find(version.trim())?.groupValues?.get(1)?.toIntOrNull()
    }

    internal fun isVersion4(incremental: String, osVersion: String): Boolean = majorVersion(incremental, osVersion) == 4

    private val deviceMajor by lazy {
        val incremental = Build.VERSION.INCREMENTAL
        val property = if (incremental.startsWith("OS", ignoreCase = true)) "" else runCatching {
            val process = ProcessBuilder("/system/bin/getprop", "ro.mi.os.version.name").start()
            try {
                if (process.waitFor(500, TimeUnit.MILLISECONDS) && process.exitValue() == 0) {
                    process.inputStream.bufferedReader().use { it.readLine().orEmpty() }
                } else {
                    logd(TAG) { "OS property unavailable timeout=${process.isAlive}" }
                    ""
                }
            } finally {
                if (process.isAlive) process.destroyForcibly()
                process.inputStream.close()
                process.outputStream.close()
                process.errorStream.close()
            }
        }.onFailure { logw(TAG, "Cannot read OS version property", it) }.getOrDefault("")
        majorVersion(incremental, property).also { detected ->
            logd(TAG) { "OS detection incremental=$incremental property=$property major=$detected" }
        }
    }

    fun isVersion4() = deviceMajor == 4
    fun isVersion3() = deviceMajor == 3

    fun isSupported(context: Context): Boolean {
        if (Process.myUserHandle() != UserHandle.getUserHandleForUid(Process.SYSTEM_UID)) {
            logd(TAG) { "Theme unavailable outside Android user 0" }
            return false
        }
        if (!isVersion4()) return false
        return runCatching {
            context.packageManager.getApplicationInfo("com.miui.home", PackageManager.ApplicationInfoFlags.of(0))
        }.onFailure { logw(TAG, "Cannot resolve the HyperOS launcher", it) }.isSuccess
    }
}
