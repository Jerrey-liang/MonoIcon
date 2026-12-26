package com.jerrey.monoicon.theme

import com.jerrey.monoicon.logging.logi

/** Keeps desktop and folder mask caches separate for the active launcher theme. */
object ThemeManager {
    private const val TAG = "MonoIcon.Theme"
    private val definition = BuiltinThemes.PIXEL_DEFAULT
    val currentTheme: IconTheme = BuiltinThemes.themeFor(definition)

    fun initForHooks() {
        definition.desktopMask.configureCache(definition.id, "desktop")
        definition.folderMask.configureCache(definition.id, "folder")
        logi(TAG, "initForHooks: theme=${definition.id}")
    }
}
