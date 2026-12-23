package com.jerrey.monoicon.theme.archive

import android.content.Context
import android.os.Process
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.archive.ThemeArchiveProtocol.ASSET
import com.jerrey.monoicon.theme.archive.ThemeArchiveProtocol.ENTERED
import com.jerrey.monoicon.theme.archive.ThemeArchiveProtocol.TRACE
import com.jerrey.monoicon.theme.archive.ThemeArchiveProtocol.WARNING
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/** Blocking module-process API. Only the installed APK path and fixed verb enter the root
 * command. Rendered images are passed as a ZIP on stdin, never as root-readable filenames. */
object ThemeArchiveInstaller {
    private const val TAG = "MonoIcon.Theme"

    fun apply(context: Context, icons: Map<String, Map<String, File>>, full: Boolean): ThemeArchiveResult {
        val patch = File.createTempFile("monoicon-theme-", ".zip", context.cacheDir)
        return try {
            logd(TAG) { "Writing patch full=$full packages=${icons.size} entries=${icons.values.sumOf { it.size }}" }
            ThemeIconZip.writePatch(patch, icons)
            ThemeArchiveProtocol.result(call(context, if (full) "full" else "update", patch))
        } finally {
            patch.delete()
        }
    }

    fun restore(context: Context): ThemeArchiveResult = ThemeArchiveProtocol.result(call(context, "restore"))
    fun status(context: Context) = ThemeArchiveStatus.valueOf(call(context, "status"))
    internal fun reconcileIconMode(context: Context, forceRefresh: Boolean): ThemeArchiveResult =
        ThemeArchiveProtocol.result(call(context, if (forceRefresh) "refresh-icons" else "reconcile-icon-mode"))
    fun acceptCurrentTheme(context: Context) { call(context, "accept") }
    fun canRecoverMissingOriginal(context: Context): Boolean = call(context, "recoverable") == "1"
    fun recoverMissingOriginal(context: Context): ThemeArchiveResult = ThemeArchiveProtocol.result(call(context, "recover"))

    internal fun largeIconCatalog(context: Context): List<LargeIconResources.Asset> {
        val assets = mutableListOf<LargeIconResources.Asset>()
        val count = call(context, "large-list", inspect = { file ->
            check(file.length() <= 4L * 1024 * 1024) { "Large-icon catalog output exceeds the size limit" }
            file.useLines { lines -> lines.filter { it.startsWith(ASSET) }.forEach {
                check(assets.size < LargeIconResources.MAX_FILES) { "Large-icon catalog contains too many files" }
                assets += LargeIconPatch.parse(it.removePrefix(ASSET))
            } }
        }).toInt()
        check(count == assets.size) { "Large-icon catalog is incomplete" }
        return assets
    }

    internal fun applyLargeIcons(context: Context, patch: File) =
        ThemeArchiveProtocol.result(call(context, "large-apply", patch))

    internal fun restoreLargeIcons(context: Context) = ThemeArchiveProtocol.result(call(context, "large-restore"))

    private fun call(context: Context, verb: String, patch: File? = null, inspect: ((File) -> Unit)? = null): String {
        val start = System.nanoTime()
        logd(TAG) { "Root request verb=$verb patchBytes=${patch?.length() ?: 0}" }
        if (Process.myUid() / 100000 != 0) {
            throw ThemeArchiveOperationException(
                ThemeArchiveFailureKind.ROOT_SESSION, "The global system theme belongs to Android user 0",
            )
        }
        val apk = context.applicationInfo.sourceDir
        require(apk.startsWith("/data/app/") && apk.endsWith("/base.apk") && File(apk).canonicalPath == apk) {
            "Cannot locate the installed MonoIcon APK for the root helper"
        }
        val quotedApk = "'" + apk.replace("'", "'\\''") + "'"
        val command = """echo $ENTERED
            current_user="$(/system/bin/am get-current-user)" || exit 68
            [ "${'$'}current_user" = "0" ] || {
                echo "Current Android user: ${'$'}current_user"
                exit 68
            }
            exec env CLASSPATH=$quotedApk /system/bin/app_process /system/bin com.jerrey.monoicon.theme.archive.RootThemeArchive $verb
        """.trimIndent()
        val output = File.createTempFile("theme-result-", ".txt", context.cacheDir)
        try {
            var run = invokeRoot(listOf("su", "-M", "-c", command), patch, output)
            if (output.length() <= 4096 && ThemeRootMount.unsupportedOption(run.first, run.second, ENTERED)) {
                logd(TAG) { "su -M unsupported, retrying with mount namespace guard" }
                run = invokeRoot(listOf("su", "-c", ThemeRootMount.guard + "\n" + command), patch, output)
            }
            val (code, lines) = run
            logHelperMessages(verb, lines)
            val entered = enteredRootShell(output, lines)
            logd(TAG) { "Root response verb=$verb entered=$entered exit=$code outputBytes=${output.length()}" }
            val reply = ThemeArchiveProtocol.reply(code, lines, entered)
            inspect?.invoke(output)
            logd(TAG) { "Root complete verb=$verb result=${reply.take(80)} elapsedMs=${(System.nanoTime() - start) / 1_000_000}" }
            return reply
        } catch (error: Exception) {
            if (error is ThemeArchiveOperationException && error.kind == ThemeArchiveFailureKind.ROOT_TIMEOUT) {
                runCatching { logHelperMessages(verb, readOutput(output, tail = true)) }
            }
            logw(TAG, "Root operation failed verb=$verb elapsedMs=${(System.nanoTime() - start) / 1_000_000}", error)
            throw error
        } finally {
            output.delete()
        }
    }

    private fun logHelperMessages(verb: String, output: String) {
        output.lineSequence().forEach { line ->
            when {
                line.startsWith(TRACE) -> logd(TAG) { "Root[$verb] ${line.removePrefix(TRACE)}" }
                line.startsWith(WARNING) -> logw(TAG, "Root[$verb] ${line.removePrefix(WARNING)}")
            }
        }
    }

    private fun invokeRoot(args: List<String>, patch: File?, output: File): Pair<Int, String> {
        val builder = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(output)
        patch?.let(builder::redirectInput)
        val child = try {
            builder.start()
        } catch (error: IOException) {
            throw ThemeArchiveOperationException(ThemeArchiveFailureKind.ROOT_UNAVAILABLE, "Cannot start the su executable", error)
        }
        try {
            if (patch == null) child.outputStream.close()
            if (!child.waitFor(180, TimeUnit.SECONDS)) {
                val lines = runCatching { readOutput(output, tail = true) }.getOrDefault("")
                val entered = runCatching { enteredRootShell(output, lines) }.getOrDefault(false)
                val operation = if (entered) "Root theme helper" else "Root shell startup"
                val detail = ThemeArchiveProtocol.detail(lines)
                throw ThemeArchiveOperationException(
                    ThemeArchiveFailureKind.ROOT_TIMEOUT, "$operation timed out after 180 s. $detail".trimEnd(),
                )
            }
            return child.exitValue() to readOutput(output, tail = true)
        } finally {
            if (child.isAlive) child.destroyForcibly()
        }
    }

    private fun readOutput(output: File, tail: Boolean): String = RandomAccessFile(output, "r").use { log ->
        val size = log.length()
        val length = minOf(4096L, size).toInt()
        if (tail) log.seek(size - length)
        ByteArray(length).also(log::readFully).decodeToString()
    }

    private fun enteredRootShell(output: File, tail: String): Boolean =
        tail.lineSequence().any { it == ENTERED || it.startsWith(ASSET) || it.startsWith(WARNING) } ||
            output.length() > 4096 && readOutput(output, tail = false).lineSequence().any { it == ENTERED }
}
