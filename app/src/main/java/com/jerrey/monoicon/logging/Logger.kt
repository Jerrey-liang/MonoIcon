package com.jerrey.monoicon.logging

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Unified logging interface used by all MonoIcon components.
 *
 * Implementation must never throw — a failed log statement
 * must silently fall through rather than crash the caller.
 */
interface Logger {

    /** Whether debug-level logging is currently active. */
    val isDebugEnabled: Boolean

    /** Log a debug message when the detailed logging preference is enabled. */
    fun d(tag: String, message: String)

    /** Log an informational message. */
    fun i(tag: String, message: String)

    /** Log a warning, optionally with an associated throwable. */
    fun w(tag: String, message: String, throwable: Throwable? = null)

    /** Log an error, optionally with an associated throwable. */
    fun e(tag: String, message: String, throwable: Throwable? = null)
}

/** The app persists its own entries. Hooks only append to a bounded in-memory buffer. */
object LogcatLogger : Logger {
    private val enabled = MutableStateFlow(false)
    val verbose = enabled.asStateFlow()

    @Volatile internal var hookBuffer: HookLogBuffer? = null
    private val scope = ThreadLocal<String>()

    /** Scope synchronous work only, never across a coroutine suspension. */
    internal fun <T> scoped(label: String, block: () -> T): T {
        val previous = scope.get()
        scope.set(label)
        return try {
            block()
        } finally {
            if (previous == null) scope.remove() else scope.set(previous)
        }
    }

    private fun scopedMessage(message: String): String = scope.get()?.let { "[$it] $message" } ?: message

    fun setDebugEnabled(value: Boolean) {
        enabled.value = value
    }

    override val isDebugEnabled: Boolean get() = enabled.value

    private fun record(level: String, tag: String, message: String, error: Throwable? = null) {
        runCatching {
            if (LogStore.isInstalled) LogStore.record(level, tag, message, error)
            else hookBuffer?.add(level, tag, message, error)
        }
    }

    override fun d(tag: String, message: String) {
        if (!isDebugEnabled) return
        val text = scopedMessage(message)
        runCatching { Log.d(tag, text) }
        record(LogStore.LEVEL_DEBUG, tag, text)
    }

    override fun i(tag: String, message: String) {
        val text = scopedMessage(message)
        runCatching { Log.i(tag, text) }
        record(LogStore.LEVEL_INFO, tag, text)
    }

    override fun w(tag: String, message: String, throwable: Throwable?) {
        val text = scopedMessage(message)
        runCatching { if (throwable != null) Log.w(tag, text, throwable) else Log.w(tag, text) }
        record(LogStore.LEVEL_WARN, tag, text, throwable)
    }

    override fun e(tag: String, message: String, throwable: Throwable?) {
        val text = scopedMessage(message)
        runCatching { if (throwable != null) Log.e(tag, text, throwable) else Log.e(tag, text) }
        record(LogStore.LEVEL_ERROR, tag, text, throwable)
    }
}

// ── Top-level convenience functions ────────────────────────────────

/** Log a debug message using the default [LogcatLogger]. */
fun logd(tag: String, message: String) = LogcatLogger.d(tag, message)

/** Build hot-path debug messages only when logging is enabled. */
inline fun logd(tag: String, message: () -> String) {
    if (LogcatLogger.isDebugEnabled) runCatching { LogcatLogger.d(tag, message()) }
}

/** Log an informational message using the default [LogcatLogger]. */
fun logi(tag: String, message: String) = LogcatLogger.i(tag, message)

/** Log a warning using the default [LogcatLogger]. */
fun logw(tag: String, message: String, t: Throwable? = null) = LogcatLogger.w(tag, message, t)

/** Log an error using the default [LogcatLogger]. */
fun loge(tag: String, message: String, t: Throwable? = null) = LogcatLogger.e(tag, message, t)
