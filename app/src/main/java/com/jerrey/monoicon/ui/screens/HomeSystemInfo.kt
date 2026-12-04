// Device/system fields mirror KernelSU HomeViewModel, GPL-3.0-or-later.
package com.jerrey.monoicon.ui.screens

import android.content.pm.PackageManager
import android.os.Build
import com.jerrey.monoicon.ui.UNAVAILABLE_VERSION
import com.jerrey.monoicon.ui.formatVersion
import java.util.concurrent.TimeUnit

internal data class HomeSystemInfo(
    val systemUiVersion: String = UNAVAILABLE_VERSION,
    val launcherVersion: String = UNAVAILABLE_VERSION,
    val systemFrameworkVersion: String = UNAVAILABLE_VERSION,
    val deviceModel: String = "—",
) {
    companion object {
        /** Read-only probes run on Dispatchers.IO; the home page never requests root. */
        fun load(packageManager: PackageManager) = HomeSystemInfo(
            systemUiVersion = installedVersion(packageManager, "com.android.systemui"),
            launcherVersion = installedVersion(packageManager, "com.miui.home"),
            systemFrameworkVersion = installedVersion(packageManager, "android"),
            deviceModel = resolveDeviceName(),
        )

        private fun installedVersion(packageManager: PackageManager, packageName: String): String = try {
            val info = packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            formatVersion(info.versionName, info.longVersionCode)
        } catch (_: PackageManager.NameNotFoundException) {
            UNAVAILABLE_VERSION
        } catch (_: SecurityException) {
            UNAVAILABLE_VERSION
        }

        private fun resolveDeviceName(): String {
            val property = when (Build.MANUFACTURER.orEmpty().lowercase()) {
                "xiaomi" -> "ro.product.marketname"
                "oppo", "oneplus", "realme", "oplus" -> "ro.vendor.oplus.market.name"
                "vivo" -> "ro.vivo.market.name"
                "honor", "huawei" -> "ro.config.marketing_name"
                "zte", "nubia" -> "ro.vendor.product.ztename"
                else -> null
            }
            val marketName = property?.let { commandOutput("/system/bin/getprop", it) }
                ?.takeIf { it.isNotBlank() && it != "unknown" }
            if (marketName != null) return marketName
            return buildString {
                append(Build.MANUFACTURER)
                if (!Build.BRAND.equals(Build.MANUFACTURER, ignoreCase = true)) append(" ").append(Build.BRAND)
                append(" ").append(Build.MODEL)
            }
        }

        private fun commandOutput(vararg command: String): String? = runCatching {
            val process = ProcessBuilder(*command).redirectErrorStream(true).start()
            try {
                if (!process.waitFor(2, TimeUnit.SECONDS)) return@runCatching null
                process.inputStream.bufferedReader().use { it.readText().trim() }.takeIf { process.exitValue() == 0 }
            } finally {
                process.inputStream.close()
                process.outputStream.close()
                process.errorStream.close()
                process.destroy()
            }
        }.getOrNull()
    }
}
