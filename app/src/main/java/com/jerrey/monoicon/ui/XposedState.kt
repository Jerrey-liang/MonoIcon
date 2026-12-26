package com.jerrey.monoicon.ui

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import io.github.libxposed.service.XposedService
import java.util.Locale

internal const val UNAVAILABLE_VERSION = "—"

/** LSPosed status as reported by the framework service bound to this module. */
internal data class XposedState(
    val active: Boolean,
    val frameworkVersion: String,
) {
    companion object {
        val UNAVAILABLE = XposedState(active = false, frameworkVersion = UNAVAILABLE_VERSION)

        /** Reads the current status from the bound framework service. */
        fun snapshot(service: XposedService?): XposedState {
            if (service == null) return UNAVAILABLE
            return try {
                XposedState(
                    active = true,
                    frameworkVersion = formatVersion(service.frameworkVersion, service.frameworkVersionCode),
                )
            } catch (_: Exception) {
                UNAVAILABLE
            }
        }
    }
}

internal fun formatVersion(versionName: String?, versionCode: Long): String {
    val name = versionName?.trim()?.takeIf { it.isNotEmpty() }
    val code = versionCode.takeIf { it > 0L }
    return when {
        name != null && code != null -> "$name ($code)"
        name != null -> name
        else -> code?.toString() ?: UNAVAILABLE_VERSION
    }
}

/** Wraps [base] with the locale of [languageId] (`system` keeps the device locale). */
fun wrapLocale(base: Context, languageId: String): Context {
    val language = AppLanguage.fromId(languageId)
    if (language == AppLanguage.SYSTEM) return base
    val locale = when (language) {
        AppLanguage.CHINESE -> Locale.SIMPLIFIED_CHINESE
        AppLanguage.ENGLISH -> Locale.ENGLISH
        AppLanguage.JAPANESE -> Locale.JAPANESE
        AppLanguage.SYSTEM -> return base
    }
    val configuration = Configuration(base.resources.configuration).apply {
        setLocales(LocaleList(locale))
    }
    return base.createConfigurationContext(configuration)
}

/** True when the device locale is Chinese (used to resolve [AppLanguage.SYSTEM]). */
fun systemPrefersChinese(context: Context): Boolean {
    // The settings activity can override its locale. The application retains the device locale.
    val locales = context.applicationContext.resources.configuration.locales
    val tag = if (locales.isEmpty) Locale.getDefault().language else locales.get(0).language
    return tag.startsWith("zh")
}

/** True when the device locale is Japanese (used to resolve [AppLanguage.SYSTEM]). */
fun systemPrefersJapanese(context: Context): Boolean {
    val locales = context.applicationContext.resources.configuration.locales
    val tag = if (locales.isEmpty) Locale.getDefault().language else locales.get(0).language
    return tag.startsWith("ja")
}
