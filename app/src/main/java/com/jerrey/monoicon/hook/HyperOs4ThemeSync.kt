package com.jerrey.monoicon.hook

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.job.JobWorkItem
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.edit
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.logging.LogStore
import com.jerrey.monoicon.logging.LogcatLogger
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logi
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.archive.ThemeArchiveConflictException
import com.jerrey.monoicon.theme.archive.ThemeArchiveInstaller
import com.jerrey.monoicon.theme.archive.ThemeArchiveResult
import com.jerrey.monoicon.theme.archive.ThemeArchiveStatus
import com.jerrey.monoicon.theme.NightModeWatch
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository
import com.jerrey.monoicon.theme.nightMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** App-process owner. Job work items survive process death and are acknowledged after commit. */
internal object HyperOs4ThemeSync {
    const val SCAN = "scan"
    const val STYLE = "style"
    const val REFRESH_ICONS = "refresh-icons"
    const val WALLPAPER = "wallpaper"
    const val PACKAGE = "package"
    const val VALIDATION = "validation"
    const val CHECK = "integrity"
    const val USER_CHECK = "inspect-theme"
    const val LARGE = "large-icons"
    const val VALIDATION_RESULT = "validation-result"
    private const val MODULE_SWITCH = "module-switch"
    private const val CUSTOM_COLORS = "custom-colors"
    private const val RECOVER = "recover"
    private const val ADOPT = "adopt"
    private const val PREFS = "hyperos4-theme-sync"
    private const val PENDING_ICON_REFRESH = "pendingIconRefresh"
    private const val JOB = 0x4d495448
    private const val TAG = "MonoIcon.Theme"
    private var installTime = 0L
    // Accessed only on the shared archive executor. Never treat an old installation
    // as an acknowledgement of a new mode event after process death.
    private var appliedDark: Boolean? = null
    private val mutableStatus = MutableStateFlow(ThemeSyncSnapshot())
    private val mutableProgress = MutableStateFlow<ThemeSyncStage?>(null)
    val progress = mutableProgress.asStateFlow()
    private val mutableConflict = MutableStateFlow(false)
    private val mutableRecoverable = MutableStateFlow(false)
    val canRecoverOriginal = mutableRecoverable.asStateFlow()
    val status = mutableStatus.asStateFlow()
    val conflict = mutableConflict.asStateFlow()

    fun init(app: Context) {
        if (!HyperOs4Environment.isSupported(app)) {
            logd(TAG) { "Theme sync unavailable in this user, OS or launcher" }
            return
        }
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Pre-bundle releases tracked downloaded packages. A new APK invalidates its own PNG keys.
        if (prefs.contains("appliedPerfectIcons")) prefs.edit { remove("appliedPerfectIcons") }
        installTime = runCatching {
            app.packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0)).lastUpdateTime
        }.getOrDefault(0L)
        val paused = prefs.getBoolean("pausedByValidation", false)
        mutableConflict.value = paused || prefs.getBoolean("conflict", false)
        mutableRecoverable.value = !paused && prefs.getBoolean("recoverable", false)
        val previous = prefs.getString("status", null)
        val snapshot = ThemeSyncSnapshot.restore(
            previous ?: "waiting", prefs.getLong("statusAt", 0L), prefs.getLong("statusInstall", 0L),
            installTime, prefs.getBoolean("statusArchiveOnly", false), mutableConflict.value, paused,
        )
        mutableStatus.value = snapshot
        logd(TAG) {
            "Restored status=${snapshot.report.state} previous=${previous?.substringBefore('\n')} " +
                "historical=${snapshot.historical} conflict=${mutableConflict.value} recoverable=${mutableRecoverable.value} " +
                "paused=$paused pending=${prefs.contains(PENDING_ICON_REFRESH)} reconcile=${needsReconcile(app)}"
        }
        if (previous != null && !snapshot.historical) {
            prefs.edit {
                putString("status", snapshot.report.encode())
                remove("statusAt")
                remove("statusInstall")
                remove("statusArchiveOnly")
            }
        }
        ConfigManager.addOnConfigChangedListener { key ->
            val moduleSwitch = key == "enabled"
            if (key != "ui_language" && key != "notification_icons" &&
                (ConfigManager.xposedService() != null || moduleSwitch && !ConfigManager.isEnabledFromUi())) {
                enqueue(app, when {
                    moduleSwitch -> MODULE_SWITCH
                    key == ConfigManager.KEY_CUSTOM_ICON_COLORS -> CUSTOM_COLORS
                    else -> STYLE
                })
            }
        }
        WallpaperSourceRepository.addListener {
            if (ConfigManager.xposedService() != null) enqueue(app, STYLE)
        }
        if (ConfigManager.xposedService() != null) enqueue(app, STYLE)
    }

    // After JobScheduler's bounded retry window, the next event (or return from a root
    // permission prompt) must reconcile all packages, including the failed batch.
    fun needsReconcile(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("needsScan", false)

    fun markForReconcile(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).save { putBoolean("needsScan", true) }
    }

    /** A signature is safe to reuse only after both icon sets have been installed. */
    internal fun finishReconcile(prefs: SharedPreferences, signature: String) {
        prefs.save {
            putString("signature", signature)
            remove("needsScan")
        }
    }

    fun acceptCurrentTheme(context: Context) {
        if (conflict.value) enqueue(context, ADOPT)
    }

    fun recoverOriginal(context: Context) {
        if (canRecoverOriginal.value) enqueue(context, RECOVER)
    }

    fun requestIconRefresh(context: Context): Boolean {
        val blocked = when {
            !HyperOs4Environment.isSupported(context) -> "unsupported environment"
            !ConfigManager.isEnabledFromUi() -> "module disabled"
            ConfigManager.xposedService() == null -> "service unavailable"
            conflict.value -> "theme conflict"
            else -> null
        }
        if (blocked != null) {
            logw(TAG, "Manual refresh rejected: $blocked")
            return false
        }
        logi(TAG, "Manual refresh requested")
        return enqueue(context, REFRESH_ICONS)
    }

    fun enqueue(context: Context, reason: String, packageName: String? = null, validationResult: String? = null): Boolean {
        var request: String? = null
        return try {
            logd(TAG) { "Schedule job=$JOB reason=$reason package=$packageName validation=$validationResult" }
            if (reason == REFRESH_ICONS) {
                request = UUID.randomUUID().toString()
                recordIconRefresh(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), request)
            }
            val intent = Intent(reason).putExtra("package", packageName).putExtra(VALIDATION_RESULT, validationResult)
            val info = JobInfo.Builder(JOB, ComponentName(context, HyperOs4ThemeJob::class.java))
                .setOverrideDeadline(1500).build()
            val scheduler = context.getSystemService(JobScheduler::class.java)
                ?: error("Android JobScheduler service unavailable")
            val result = scheduler.enqueue(info, JobWorkItem(intent))
            check(result == JobScheduler.RESULT_SUCCESS) { "Android JobScheduler rejected the $reason request (result $result)" }
            logd(TAG) { "Enqueued job=$JOB reason=$reason result=$result" }
            true
        } catch (failure: Exception) {
            reportException(context, ThemeSyncStage.SCHEDULE, failure, request = request)
            false
        }
    }

    @Synchronized
    fun reportDeliveryFailure(context: Context, failure: Exception) {
        if (mutableConflict.value) {
            logw(TAG, "Theme sync job delivery failed", failure)
        } else {
            reportException(context, ThemeSyncStage.DELIVER_JOB, failure)
        }
    }

    private fun reportException(
        context: Context, stage: ThemeSyncStage, failure: Exception, contextDetail: String = "", request: String? = null,
    ) {
        val cause = generateSequence<Throwable>(failure) { it.cause }.take(4).map {
            it.message?.takeIf(String::isNotBlank) ?: it.javaClass.simpleName
        }.distinct().joinToString("\n")
        report(context, "error", stage, listOf(contextDetail, cause).filter(String::isNotBlank).joinToString("\n"),
            failure, request = request)
    }

    private fun report(
        context: Context, state: String, stage: ThemeSyncStage? = null, cause: String = "", failure: Exception? = null,
        archiveOnly: Boolean = false, request: String? = null,
    ) {
        val result = ThemeSyncReport(state, stage, cause)
        if (stage != null && (failure != null || result != mutableStatus.value.report)) {
            logw(TAG, result.encode(), failure)
        }
        val recoverable = state == "conflict" && try {
            ThemeArchiveInstaller.canRecoverMissingOriginal(context)
        } catch (error: Exception) {
            logw(TAG, "Could not check the original theme backup", error)
            false
        }
        publish(context, result, state == "conflict" || state == "rejected", recoverable,
            keepRecoveryActions = stage == ThemeSyncStage.SCHEDULE || state == "interrupted",
            archiveOnly = archiveOnly, request = request)
    }

    @Synchronized
    private fun publish(
        context: Context, result: ThemeSyncReport, conflict: Boolean, recoverable: Boolean,
        keepRecoveryActions: Boolean, archiveOnly: Boolean, request: String?,
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pending = prefs.getString(PENDING_ICON_REFRESH, null)
        if (!result.canPublish(request, pending)) {
            logd(TAG) { "Retaining newer refresh id=${pending?.take(8)} ignored=${result.state} stage=${result.stage}" }
            return
        }
        if (!keepRecoveryActions) {
            mutableConflict.value = conflict
            mutableRecoverable.value = recoverable
        }
        val snapshot = ThemeSyncSnapshot(result, System.currentTimeMillis(), archiveOnly)
        mutableStatus.value = snapshot
        logi(TAG, "Published status=${result.state} stage=${result.stage} archiveOnly=$archiveOnly " +
            "conflict=${mutableConflict.value} recoverable=${mutableRecoverable.value}")
        prefs.edit {
            putString("status", result.encode())
            putLong("statusAt", snapshot.recordedAt)
            putLong("statusInstall", installTime)
            putBoolean("statusArchiveOnly", archiveOnly)
            putBoolean("conflict", mutableConflict.value)
            putBoolean("recoverable", mutableRecoverable.value)
        }
    }

    private fun reportRefresh(
        context: Context, icons: ThemeArchiveResult?, large: ThemeArchiveResult?, contextDetail: String = "",
        state: String = "refresh", request: String? = null,
    ): Boolean {
        logd(TAG) { "Refresh results icons=$icons large=$large" }
        val iconsFailed = icons?.takeUnless { it.refreshSucceeded }
        val largeFailed = large?.takeUnless { it.refreshSucceeded }
        if (iconsFailed == null && largeFailed == null) return true
        val stage = if (iconsFailed != null) ThemeSyncStage.REFRESH_ICONS else ThemeSyncStage.REFRESH_LARGE_ICONS
        val cause = listOfNotNull(
            contextDetail.takeIf(String::isNotBlank),
            iconsFailed?.let { "App icons: ${it.refreshFailure ?: "HyperOS did not confirm the icon refresh"}" },
            largeFailed?.let { "Large icons: ${it.refreshFailure ?: "HyperOS did not confirm the icon refresh"}" },
        ).joinToString("\n")
        report(context, state, stage, cause, request = request)
        return false
    }

    private inline fun SharedPreferences.save(update: SharedPreferences.Editor.() -> Unit) {
        check(edit().apply(update).commit()) { "Could not commit the theme sync state" }
    }

    @Synchronized
    private fun recordIconRefresh(prefs: SharedPreferences, id: String) {
        // Retain the request even if JobScheduler rejects or exhausts delivery.
        val queued = ThemeSyncSnapshot(ThemeSyncReport("waiting"), System.currentTimeMillis())
        prefs.save {
            putString(PENDING_ICON_REFRESH, id)
            if (!mutableConflict.value) {
                putString("status", queued.report.encode())
                putLong("statusAt", queued.recordedAt)
                putLong("statusInstall", installTime)
                putBoolean("statusArchiveOnly", false)
            }
        }
        if (!mutableConflict.value) mutableStatus.value = queued
        logd(TAG) { "Persisted refresh id=${id.take(8)}" }
    }

    @Synchronized
    private fun finishIconRefresh(prefs: SharedPreferences, request: String?) {
        if (request != null && prefs.getString(PENDING_ICON_REFRESH, null) == request) {
            prefs.save { remove(PENDING_ICON_REFRESH) }
            logd(TAG) { "Acknowledged refresh id=${request.take(8)}" }
        } else if (request != null) {
            logd(TAG) { "Newer refresh superseded id=${request.take(8)}" }
        }
    }

    private fun SharedPreferences.clearSyncState() = save {
        remove("signature")
        remove("needsScan")
        remove("pausedByValidation")
        remove(VALIDATION_RESULT)
    }

    private fun displayMode(context: Context) = HyperOs4ModeBridge.target.resolve(
        nightMode(NightModeWatch.current(context)), SystemClock.elapsedRealtime(),
    )

    /** Serialized by the JobService executor. Interrupted deliveries stay pending. */
    fun run(context: Context, intents: List<Intent>, active: () -> Boolean): Boolean {
        val start = System.nanoTime()
        return LogcatLogger.scoped("sync=${start.toString(36)}") {
            logd(TAG) { "Batch begin items=${intents.size} reasons=${intents.map { it.action }}" }
            var done = false
            try {
                done = runWithModeRetry(active, { displayMode(context) }) { modeCurrent ->
                    runBatch(context, intents, active, modeCurrent)
                }
                done
            } finally {
                logd(TAG) {
                    "Batch end acknowledged=$done status=${mutableStatus.value.report.state} " +
                        "elapsedMs=${(System.nanoTime() - start) / 1_000_000}"
                }
                LogStore.flushNow()
            }
        }
    }

    private fun runBatch(
        context: Context, intents: List<Intent>, active: () -> Boolean, modeCurrent: () -> Boolean,
    ): Boolean {
        var stage = ThemeSyncStage.CHECK_ARCHIVE
        var pendingRefresh: String? = null
        fun <T> at(nextStage: ThemeSyncStage, action: () -> T): T {
            stage = nextStage
            mutableProgress.value = stage
            val start = System.nanoTime()
            logd(TAG) { "Begin stage=$stage" }
            var completed = false
            try {
                return action().also { completed = true }
            } finally {
                logd(TAG) { "End stage=$stage completed=$completed elapsedMs=${(System.nanoTime() - start) / 1_000_000}" }
            }
        }
        var validationDetail = ""
        return try {
            if (!HyperOs4Environment.isSupported(context)) return true
            val requests = intents.mapNotNull { it.action }.toSet()
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val modeSwitch = HyperOs4ModeBridge.MODE in requests
            val displayOnly = modeSwitch && requests.size == 1
            // A priority delivery must not take ownership of a manual rebuild. Its JobWorkItem
            // is resumed separately and will still force a fresh render of every visible app.
            if (!displayOnly) pendingRefresh = prefs.getString(PENDING_ICON_REFRESH, null)
            fun alreadyApplied() = displayOnly && appliedDark != null && appliedDark == displayMode(context) &&
                mutableStatus.value.report.state == "active" && !needsReconcile(context) && ConfigManager.isEnabledFromUi()
            if (alreadyApplied()) {
                logd(TAG) { "Display mode already synchronized by another delivery" }
                return true
            }
            val state = at(ThemeSyncStage.CHECK_ARCHIVE) { ThemeArchiveInstaller.status(context) }
            fun interrupted(reason: String): Boolean {
                // A quick reversal before the first write leaves the original mode intact.
                // Publishing an interruption here would force a full ZIP rebuild on retry.
                // Once installation starts, needsScan prevents this shortcut until both commits.
                if (displayOnly && state == ThemeArchiveStatus.ACTIVE && active() && !modeCurrent() && alreadyApplied()) {
                    logd(TAG) { "Keeping the active theme after a display mode reversal" }
                    return true
                }
                report(context, "interrupted", stage, reason, request = pendingRefresh)
                return false
            }
            val forceRefresh = pendingRefresh != null
            val userCheck = USER_CHECK in requests
            val inspectOnly = !forceRefresh && requests.all { it == CHECK || it == VALIDATION || it == USER_CHECK }
            logd(TAG) {
                "Archive=$state request=${pendingRefresh?.take(8)} forceRefresh=$forceRefresh inspectOnly=$inspectOnly " +
                    "userCheck=$userCheck validationPaused=${prefs.getBoolean("pausedByValidation", false)}"
            }
            val checkIconMode = forceRefresh || MODULE_SWITCH in requests || CHECK in requests || userCheck
            fun shouldReconcileIconMode() =
                checkIconMode && state == ThemeArchiveStatus.ACTIVE && ConfigManager.isEnabledFromUi()
            fun reconcileIconMode(): Boolean {
                if (!active() || !ConfigManager.isEnabledFromUi()) return interrupted("Stopped before icon mode refresh")
                val result = at(ThemeSyncStage.REFRESH_ICONS) {
                    ThemeArchiveInstaller.reconcileIconMode(context, forceRefresh || modeSwitch)
                }
                return reportRefresh(context, result, null, request = pendingRefresh)
            }
            val recover = RECOVER in requests && state == ThemeArchiveStatus.CONFLICT &&
                at(ThemeSyncStage.RECOVER_ORIGINAL) { ThemeArchiveInstaller.canRecoverMissingOriginal(context) }
            if (recover || !inspectOnly && !ConfigManager.isEnabledFromUi()) {
                appliedDark = null
                logd(TAG) { "Restoring original icons recoverMissing=$recover" }
                if (recover) at(ThemeSyncStage.RECOVER_ORIGINAL) { ConfigManager.setEnabled(false) }
                val large = at(ThemeSyncStage.RESTORE_LARGE_ICONS) { ThemeArchiveInstaller.restoreLargeIcons(context) }
                val result = if (recover) {
                    at(ThemeSyncStage.RECOVER_ORIGINAL) { ThemeArchiveInstaller.recoverMissingOriginal(context) }
                } else at(ThemeSyncStage.RESTORE_ICONS) { ThemeArchiveInstaller.restore(context) }
                at(ThemeSyncStage.SAVE_SYNC_STATE) { prefs.clearSyncState() }
                if (!reportRefresh(context, result, large, request = pendingRefresh)) return false
                at(ThemeSyncStage.SAVE_SYNC_STATE) { finishIconRefresh(prefs, pendingRefresh) }
                report(context, "inactive")
                return true
            }
            if (ADOPT in requests) {
                if (state == ThemeArchiveStatus.CONFLICT) {
                    at(ThemeSyncStage.ADOPT_THEME) { ThemeArchiveInstaller.acceptCurrentTheme(context) }
                }
                at(ThemeSyncStage.SAVE_SYNC_STATE) {
                    prefs.save {
                        remove("signature")
                        remove("pausedByValidation")
                        remove(VALIDATION_RESULT)
                    }
                }
            } else if (state == ThemeArchiveStatus.CONFLICT && VALIDATION in requests) {
                // ThemeReceiver has already rejected our exact managed ZIP. Restore only a
                // verified, now-missing baseline (or relinquish an already-restored baseline).
                // Persist the pause first so a process death cannot reinstall the rejected ZIP.
                val result = intents.asReversed().firstNotNullOfOrNull {
                    if (it.action == VALIDATION) it.getStringExtra(VALIDATION_RESULT) else null
                } ?: prefs.getString(VALIDATION_RESULT, null)
                validationDetail = describeValidationFailure(result)
                at(ThemeSyncStage.SAVE_SYNC_STATE) {
                    prefs.save {
                        putBoolean("pausedByValidation", true)
                        putString(VALIDATION_RESULT, result)
                        remove("signature")
                    }
                }
                val large = at(ThemeSyncStage.RESTORE_LARGE_ICONS) { ThemeArchiveInstaller.restoreLargeIcons(context) }
                val rollback = if (at(ThemeSyncStage.RECOVER_ORIGINAL) { ThemeArchiveInstaller.canRecoverMissingOriginal(context) }) {
                    at(ThemeSyncStage.RECOVER_ORIGINAL) { ThemeArchiveInstaller.recoverMissingOriginal(context) }
                } else at(ThemeSyncStage.RESTORE_ICONS) { ThemeArchiveInstaller.restore(context) }
                if (!reportRefresh(context, rollback, large, validationDetail, state = "rejected")) return false
                report(context, "rejected", ThemeSyncStage.VERIFY_SYSTEM_THEME, validationDetail)
                return true
            } else if (state == ThemeArchiveStatus.CONFLICT) {
                val large = at(ThemeSyncStage.RESTORE_LARGE_ICONS) { ThemeArchiveInstaller.restoreLargeIcons(context) }
                val reason = "The active archive is missing, changed, or does not match MonoIcon's saved state"
                if (!reportRefresh(context, null, large, reason, state = "conflict")) return false
                val previous = mutableStatus.value.report
                if (previous.state == "conflict" && previous.stage != ThemeSyncStage.REFRESH_LARGE_ICONS) {
                    report(context, "conflict", previous.stage ?: ThemeSyncStage.CHECK_ARCHIVE, previous.cause.ifBlank { reason })
                } else {
                    report(context, "conflict", ThemeSyncStage.CHECK_ARCHIVE, reason)
                }
                return true
            } else if (prefs.getBoolean("pausedByValidation", false)) {
                // Finish any pending refresh from a recovered transaction. An external new
                // theme stays untouched until the user asks to apply MonoIcon to it.
                validationDetail = describeValidationFailure(prefs.getString(VALIDATION_RESULT, null))
                val large = at(ThemeSyncStage.RESTORE_LARGE_ICONS) { ThemeArchiveInstaller.restoreLargeIcons(context) }
                val icons = if (large.refreshSucceeded && state == ThemeArchiveStatus.INACTIVE) {
                    at(ThemeSyncStage.RESTORE_ICONS) { ThemeArchiveInstaller.restore(context) }
                } else null
                if (!reportRefresh(context, icons, large, validationDetail, state = "rejected")) return false
                report(context, "rejected", ThemeSyncStage.VERIFY_SYSTEM_THEME, validationDetail)
                return true
            }
            if (inspectOnly) {
                val checkMode = shouldReconcileIconMode()
                if (checkMode && !reconcileIconMode()) return false
                val previous = mutableStatus.value
                val observed = if (state == ThemeArchiveStatus.ACTIVE) "active" else "inactive"
                if (previous.acceptsInspection(userCheck, checkMode) &&
                    (userCheck || previous.historical || previous.report.state != observed)
                ) {
                    report(context, observed, archiveOnly = true)
                } else logd(TAG) { "Observer check observed=$observed retained=${previous.report.state}" }
                return true
            }
            if (!active() || !modeCurrent()) return interrupted("Superseded before reading wallpaper")
            if (ConfigManager.getWallpaperColorMode() != WallpaperColorMode.CUSTOM) {
                at(ThemeSyncStage.READ_WALLPAPER) {
                    WallpaperSourceRepository.refreshAndAwait(context, force = WALLPAPER in requests,
                        timeoutMs = if (modeSwitch) 3_000L else 12_000L,
                        keepWaiting = { active() && modeCurrent() })
                }
            }
            if (!active() || !modeCurrent()) return interrupted("Display mode changed during preparation")
            fun captureSettings() = HyperOs4RenderSettings.current(context, displayMode(context), awaitWallpaper = false)
            val settings = at(ThemeSyncStage.PREPARE_RENDER) { captureSettings() }
            val signature = HyperOs4ThemeRenderer.signature(context, settings)
            val previousSignature = prefs.getString("signature", null)
            val packages = intents.asSequence().filter { it.action == PACKAGE }
                .mapNotNull { it.getStringExtra("package") }.toSet()
            val fullScan = at(ThemeSyncStage.SAVE_SYNC_STATE) {
                needsReconcile(context) || state != ThemeArchiveStatus.ACTIVE || SCAN in requests ||
                    ADOPT in requests || previousSignature != signature ||
                    mutableStatus.value.report.state != "active"
            }
            val plan = ThemeRenderPlan(packages, fullScan, forceRefresh, modeSwitch)
            val updateArchive = plan.full || packages.isNotEmpty()
            logd(TAG) {
                "Plan full=${plan.full} force=$forceRefresh changed=${packages.size} " +
                    "signatureChanged=${previousSignature != signature} " +
                    "needsScan=${needsReconcile(context)} updateArchive=$updateArchive largeRequested=${LARGE in requests}"
            }
            if (!modeCurrent()) return interrupted("Display mode changed during render planning")
            if (!updateArchive && LARGE !in requests) {
                logd(TAG) { "No render needed, checking icon mode if requested" }
                if (shouldReconcileIconMode() && !reconcileIconMode()) return false
                at(ThemeSyncStage.SAVE_SYNC_STATE) { finishIconRefresh(prefs, pendingRefresh) }
                appliedDark = nightMode(settings.configuration.uiMode)
                // A user can edit only the inactive pair. Keep the live archive untouched
                // and prepare that pair even though the current signature is unchanged.
                if (CUSTOM_COLORS in requests) {
                    appliedDark?.let { prewarmOtherMode(context, it, previousSignature = null) }
                }
                return true
            }
            if (!active()) return interrupted("Job stopped before rendering")
            val directory = File(context.cacheDir, "theme-archive-render-" + UUID.randomUUID())
            try {
                at(ThemeSyncStage.PREPARE_RENDER) {
                    check(directory.mkdir()) { "Could not create the icon rendering workspace in the app cache" }
                }
                fun current() = active() && modeCurrent() && ConfigManager.isEnabledFromUi()
                var archiveRefreshed = false
                if (updateArchive) {
                    val icons = at(ThemeSyncStage.RENDER_ICONS) {
                        HyperOs4ThemeRenderer.render(context, directory, plan, ::current, settings)
                    } ?: return interrupted("Stopped during icon rendering")
                    if (!current()) return interrupted("Job stopped or module disabled before installation")
                    val latest = at(ThemeSyncStage.PREPARE_RENDER) {
                        HyperOs4ThemeRenderer.signature(context, captureSettings())
                    }
                    if (!current() || signature != latest) {
                        return interrupted("Icon settings or environment changed during rendering")
                    }
                    // The Root helper can finish even if Android kills this process. Invalidate
                    // the old signature durably before a different archive can become visible.
                    at(ThemeSyncStage.SAVE_SYNC_STATE) { markForReconcile(context) }
                    if (!current()) return interrupted("Render superseded before installation")
                    val applied = at(ThemeSyncStage.INSTALL_ICONS) { ThemeArchiveInstaller.apply(context, icons, plan.full) }
                    if (!reportRefresh(context, applied, null, request = pendingRefresh)) return false
                    archiveRefreshed = applied.refreshSent
                }
                if (!current()) return interrupted("Render superseded before large icon lookup")
                val catalog = at(ThemeSyncStage.READ_LARGE_ICON_CATALOG) { ThemeArchiveInstaller.largeIconCatalog(context) }
                logd(TAG) { "Large icon assets=${catalog.size}" }
                val patch = at(ThemeSyncStage.RENDER_LARGE_ICONS) {
                    HyperOs4ThemeLargeIcons.renderPatch(context, directory, catalog, settings, ::current)
                } ?: return interrupted("Stopped during large icon rendering")
                if (!current()) return interrupted("Job stopped or module disabled before large icon installation")
                val large = at(ThemeSyncStage.INSTALL_LARGE_ICONS) { ThemeArchiveInstaller.applyLargeIcons(context, patch) }
                if (!reportRefresh(context, null, large, request = pendingRefresh)) return false
                if (!current()) return interrupted("Render superseded before saving sync state")
                if ((forceRefresh || modeSwitch) && !archiveRefreshed && !large.refreshSent && !reconcileIconMode()) return false
                at(ThemeSyncStage.SAVE_SYNC_STATE) {
                    finishReconcile(prefs, signature)
                    finishIconRefresh(prefs, pendingRefresh)
                }
                report(context, "active")
                appliedDark = nightMode(settings.configuration.uiMode)
                if (CUSTOM_COLORS in requests || plan.full && (forceRefresh || previousSignature != signature)) {
                    appliedDark?.let { dark ->
                        prewarmOtherMode(context, dark, previousSignature.takeUnless { forceRefresh })
                    }
                }
                true
            } finally {
                val cleaned = directory.deleteRecursively()
                logd(TAG) { "Cleaned rendering workspace success=$cleaned" }
            }
        } catch (failure: ThemeArchiveConflictException) {
            val cause = listOf(validationDetail, failure.message.orEmpty()).filter(String::isNotBlank).joinToString("\n")
            report(context, "conflict", stage, cause, failure)
            true
        } catch (failure: Exception) {
            reportException(context, stage, failure, validationDetail, request = pendingRefresh)
            false
        } finally {
            mutableProgress.value = null
        }
    }

    /** The speculative batch only fills the PNG cache. It never installs an archive or changes status. */
    private fun prewarmOtherMode(context: Context, dark: Boolean, previousSignature: String?) {
        HyperOs4ThemeJob.prewarm { idle ->
            fun current() = idle() && !conflict.value && status.value.report.state == "active" &&
                displayMode(context) == dark && ConfigManager.isEnabledFromUi()
            if (!current()) return@prewarm
            val settings = HyperOs4RenderSettings.current(context, !dark, awaitWallpaper = false)
            // A switch back to the previous signature already has a complete cache.
            if (previousSignature == HyperOs4ThemeRenderer.signature(context, settings)) return@prewarm
            val directory = File(context.cacheDir, "theme-archive-prewarm")
            try {
                HyperOs4ThemeRenderer.render(context, directory, ThemeRenderPlan(emptySet(), fullScan = true),
                    ::current, settings)
            } finally {
                directory.deleteRecursively()
            }
        }
    }

    private fun describeValidationFailure(result: String?): String = if (result.isNullOrBlank()) {
        "HyperOS did not authorize the installed icon archive"
    } else "HyperOS DRM rejected the installed icon archive ($result)"
}

/**
 * Superseded renders need fresh colors immediately, without JobScheduler backoff.
 * Only a failed mode check opts into one retry. Root, validation and other failures
 * retain normal delivery semantics, and cancelled jobs cannot restart themselves.
 */
internal fun runWithModeRetry(
    active: () -> Boolean,
    readMode: () -> Boolean?,
    run: (modeCurrent: () -> Boolean) -> Boolean,
): Boolean {
    repeat(2) {
        if (!active()) return false
        val initial = readMode()
        val superseded = AtomicBoolean()
        val done = run {
            val now = readMode()
            if (now != null && now != initial) superseded.set(true)
            !superseded.get()
        }
        if (done || !superseded.get()) return done
    }
    return false
}
