package com.jerrey.monoicon.theme.wallpaper

enum class WallpaperColorMode(val id: String) {
    SYSTEM_FIRST("system_first"),
    SYSTEM_ONLY("system_only"),
    ROOT_ONLY("root_only"),
    CUSTOM("custom");

    internal fun needsRoot(systemColor: Int?): Boolean =
        this == ROOT_ONLY || (this == SYSTEM_FIRST && systemColor == null)

    internal fun <T> select(system: T?, root: T?): T? = when (this) {
        SYSTEM_FIRST -> system ?: root
        SYSTEM_ONLY -> system
        ROOT_ONLY -> root
        CUSTOM -> null
    }

    companion object {
        val DEFAULT = SYSTEM_ONLY

        fun fromId(id: String?): WallpaperColorMode = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
