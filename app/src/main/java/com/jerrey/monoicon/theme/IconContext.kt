package com.jerrey.monoicon.theme

/** Selects the mask strategy and cache policy for the current launcher surface. */
enum class IconContext {
    /** Workspace icons (ShortcutIcon.setIconDrawable). */
    DESKTOP,

    /** Exact profile-aware APK drawable. The launcher caches the resulting recipe. */
    CAPTURED_DESKTOP,

    /** Folder preview icons (FolderPreviewIconView.refreshIconDrawable). */
    FOLDER_PREVIEW,
}
