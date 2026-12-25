package com.jerrey.monoicon.theme.archive

import java.io.IOException

internal enum class ThemeArchiveFailureKind {
    ROOT_UNAVAILABLE, ROOT_DENIED, ROOT_TIMEOUT, ROOT_SESSION, ARCHIVE,
}

internal class ThemeArchiveOperationException(
    val kind: ThemeArchiveFailureKind,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/** Line protocol shared by the app process and the privileged archive helper. */
internal object ThemeArchiveProtocol {
    const val ENTERED = "MONOICON_THEME_ROOT_ENTERED"
    const val MARKER = "MONOICON_THEME_V1 "
    const val TRACE = "MONOICON_THEME_TRACE "
    const val WARNING = "MONOICON_THEME_WARNING "
    const val ASSET = "MONOICON_LARGE_ASSET "
    const val ROOT_DENIED = "ROOT_DENIED "
    const val ERROR = "ERROR "
    private const val REFRESH_SENT = "refreshed"

    private val denied = Regex(
        """(?ix)\b(?:permission\s+denied|access\s+denied|not\s+(?:authorized|allowed)|operation\s+not\s+permitted|
            su:\s*(?:denied|rejected)|(?:request|root(?:\s+access)?|superuser(?:\s+access)?)\s+(?:was\s+)?(?:denied|rejected)|
            denied\s+(?:by|for))\b"""
    )

    fun reply(exitCode: Int, output: String, entered: Boolean): String {
        val reply = output.lineSequence().lastOrNull { it.startsWith(MARKER) }?.removePrefix(MARKER)
        if (reply == "EXTERNAL") throw ThemeArchiveConflictException()
        if (reply != null && reply.startsWith(ERROR)) {
            throw ThemeArchiveOperationException(ThemeArchiveFailureKind.ARCHIVE, reply.removePrefix(ERROR))
        }
        if (reply != null && reply.startsWith(ROOT_DENIED)) {
            throw ThemeArchiveOperationException(ThemeArchiveFailureKind.ROOT_DENIED, reply.removePrefix(ROOT_DENIED))
        }
        if (exitCode == 0 && !reply.isNullOrBlank()) return reply

        val detail = detail(output)
        val mountGuardFailed = !entered && exitCode == 69 && ThemeRootMount.FAILURE in detail
        if (!entered && !mountGuardFailed && denied.containsMatchIn(detail)) {
            throw ThemeArchiveOperationException(
                ThemeArchiveFailureKind.ROOT_DENIED, "Root access denied (su exit $exitCode). $detail".trimEnd(),
            )
        }
        val operation = when {
            entered && exitCode == 68 -> "Cannot verify that Android user 0 is active"
            mountGuardFailed -> "Cannot verify the global root mount namespace"
            entered -> "Root theme helper did not complete"
            else -> "Could not start a root shell"
        }
        throw ThemeArchiveOperationException(
            ThemeArchiveFailureKind.ROOT_SESSION, "$operation (exit $exitCode). $detail".trimEnd(),
        )
    }

    fun detail(output: String): String = output.lineSequence()
        .map(String::trim)
        .filterNot {
            it == ENTERED || it.startsWith(MARKER) || it.startsWith(ASSET) || it.startsWith(WARNING) ||
                it.startsWith(TRACE) || it.startsWith("at ") || (it.startsWith("... ") && it.endsWith(" more"))
        }
        .filter(String::isNotEmpty)
        .joinToString(" ") { line -> line.filterNot(Char::isISOControl) }
        .takeLast(400)

    fun encode(result: ThemeArchiveResult): String {
        val flags = "${if (result.changed) 1 else 0} ${if (result.refreshSucceeded) 1 else 0}"
        val failure = result.refreshFailure?.let(::singleLine)
        return when {
            result.refreshSucceeded && result.refreshSent -> "$flags $REFRESH_SENT"
            !result.refreshSucceeded && !failure.isNullOrEmpty() -> "$flags $failure"
            else -> flags
        }
    }

    fun result(value: String): ThemeArchiveResult {
        val parts = value.split(' ', limit = 3)
        val flag = setOf("0", "1")
        val detail = parts.getOrNull(2)
        if (parts.size < 2 || parts[0] !in flag || parts[1] !in flag ||
            parts[1] == "1" && detail != null && detail != REFRESH_SENT) {
            throw ThemeArchiveOperationException(ThemeArchiveFailureKind.ROOT_SESSION, "Invalid root theme helper result")
        }
        val succeeded = parts[1] == "1"
        return ThemeArchiveResult(
            changed = parts[0] == "1",
            refreshSucceeded = succeeded,
            refreshFailure = detail?.takeUnless { succeeded || it.isBlank() },
            refreshSent = succeeded && detail == REFRESH_SENT,
        )
    }

    fun exceptionDetail(error: Throwable): String {
        val parts = generateSequence(error, Throwable::cause).take(4).map {
            val message = it.message?.let(::singleLine).orEmpty()
            if (message.isEmpty()) it.javaClass.simpleName else "${it.javaClass.simpleName}: $message"
        }.distinct().toList()
        return parts.joinToString(" — ").take(400)
    }

    private fun singleLine(value: String): String = value.lineSequence()
        .joinToString(" ") { line -> line.trim().filterNot(Char::isISOControl) }.trim().take(400)
}
