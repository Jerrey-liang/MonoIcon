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
    /** A later manual request owns the pending status. A safety interlock still applies to all jobs. */
    fun canPublish(request: String?, pending: String?): Boolean {
        if (pending == null) return true
        return when (state) {
            // A successful job removes its matching request before publishing.
            "active", "inactive" -> false
            "conflict", "rejected" -> true
            // Delivery errors can occur before a batch and its request can be read.
            else -> stage == ThemeSyncStage.DELIVER_JOB || pending == request
        }
    }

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

/** Only terminal results survive process death. Progress belongs to the current job. */
internal data class ThemeSyncSnapshot(
    val report: ThemeSyncReport = ThemeSyncReport("waiting"),
    val recordedAt: Long = 0L,
    val archiveOnly: Boolean = false,
    val historical: Boolean = false,
) {
    // A rename seen by system_server is not proof that a failed render or large-icon sync recovered.
    fun acceptsInspection(userRequested: Boolean, repairedMode: Boolean): Boolean =
        userRequested || report.stage == ThemeSyncStage.CHECK_ARCHIVE ||
            (repairedMode && report.stage == ThemeSyncStage.REFRESH_ICONS) ||
            report.state !in setOf("error", "refresh", "interrupted")

    companion object {
        fun restore(
            message: String, recordedAt: Long, savedInstall: Long, currentInstall: Long,
            archiveOnly: Boolean, conflict: Boolean, paused: Boolean,
        ): ThemeSyncSnapshot {
            val report = ThemeSyncReport.parse(message)
            val current = currentInstall > 0 && savedInstall == currentInstall && recordedAt > 0
            // An update invalidates the old message, never the rollback/validation interlock.
            val state = when {
                paused -> "rejected"
                conflict -> "conflict"
                else -> "waiting"
            }
            if (!current || (state != "waiting" && report.state != state) ||
                (report.state in setOf("error", "refresh") && report.stage == null)
            ) return ThemeSyncSnapshot(ThemeSyncReport(state))
            return ThemeSyncSnapshot(report, recordedAt, archiveOnly, historical = true)
        }
    }
}
