package com.jerrey.monoicon.hook

internal enum class ThemeSyncStage {
    SCHEDULE,
    DELIVER_JOB,
    CHECK_ARCHIVE,
    ADOPT_THEME,
    READ_WALLPAPER,
    PREPARE_RENDER,
    RENDER_ICONS,
    INSTALL_ICONS,
    REFRESH_ICONS,
    READ_LARGE_ICON_CATALOG,
    RENDER_LARGE_ICONS,
    INSTALL_LARGE_ICONS,
    REFRESH_LARGE_ICONS,
    RESTORE_ICONS,
    RESTORE_LARGE_ICONS,
    RECOVER_ORIGINAL,
    VERIFY_SYSTEM_THEME,
    SAVE_SYNC_STATE,
}

internal data class ThemeSyncReport(
    val state: String,
    val stage: ThemeSyncStage? = null,
    val cause: String = "",
) {
    fun encode(): String = listOfNotNull(state, stage?.let { "$STAGE_PREFIX${it.name}" },
        cause.takeIf(String::isNotBlank)).joinToString("\n")

    companion object {
        private const val STAGE_PREFIX = "stage="

        fun parse(value: String): ThemeSyncReport {
            val state = value.substringBefore('\n')
            val detail = value.substringAfter('\n', "")
            val stageLine = detail.substringBefore('\n')
            val stage = if (stageLine.startsWith(STAGE_PREFIX)) {
                ThemeSyncStage.entries.firstOrNull { it.name == stageLine.removePrefix(STAGE_PREFIX) }
            } else null
            return ThemeSyncReport(state, stage, if (stage == null) detail else detail.substringAfter('\n', ""))
        }
    }
}
