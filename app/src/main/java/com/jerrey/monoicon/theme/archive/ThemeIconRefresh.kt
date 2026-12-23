package com.jerrey.monoicon.theme.archive

import java.lang.reflect.InvocationTargetException

internal object ThemeIconRefresh {
    fun request(
        broadcast: () -> Unit,
        warn: (String, Throwable) -> Unit,
        resolve: (String) -> Class<*> = { Class.forName(it) },
        trace: (String) -> Unit = {},
    ): String? {
        fun attempt(operation: String, action: () -> Unit): Throwable? =
            runCatching(action).onSuccess {
                runCatching { trace("$operation succeeded") }
            }.exceptionOrNull()?.let { error ->
                val cause = (error as? InvocationTargetException)?.targetException ?: error
                warn(operation, cause)
                cause
            }

        attempt("IconCustomizer.clearCustomizedIcons") {
            resolve("miui.content.res.IconCustomizer").getMethod("clearCustomizedIcons", String::class.java)
                .invoke(null, null as String?)
        }
        fun reset(type: String) = attempt("$type.getSystem().resetIcons") {
            val resources = checkNotNull(resolve("miui.content.res.$type").getMethod("getSystem").invoke(null)) {
                "$type.getSystem() returned no theme resources"
            }
            resources.javaClass.getMethod("resetIcons").invoke(resources)
        }
        if (reset("ThemeResources") != null) reset("ThemeResourcesSystem")
        val configurationChange = "MiuiConfiguration.sendThemeConfigurationChangeMsg(8)"
        val failure = attempt(configurationChange) {
            resolve("android.content.res.MiuiConfiguration")
                .getMethod("sendThemeConfigurationChangeMsg", Long::class.javaPrimitiveType).invoke(null, 8L)
        }
        attempt("ACTION_THEME_CHANGED broadcast", broadcast)
        return failure?.let { "$configurationChange: ${ThemeArchiveProtocol.exceptionDetail(it)}" }
    }
}
