package com.jerrey.monoicon.theme.archive

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

enum class ThemeArchiveStatus { INACTIVE, ACTIVE, CONFLICT }
data class ThemeArchiveResult(
    val changed: Boolean,
    val refreshSucceeded: Boolean,
    val refreshFailure: String? = null,
    val refreshSent: Boolean = false,
)
class ThemeArchiveConflictException : IOException("The active icon theme changed outside MonoIcon")

/** All calls are serialized by the root helper's process-wide file lock. The write-ahead record
 * and original live outside the theme directory, which Theme Manager may replace as a unit. */
internal class ThemeArchiveStore(
    private val target: File,
    private val stateDir: File,
    private val preserveAttributes: (reference: File, staged: File) -> Unit,
    private val syncDirectory: (File) -> Unit,
    private val refresh: () -> String?,
    private val readDefaultIcon: () -> String?,
    private val writeDefaultIcon: (String?) -> Unit,
    private val onTrace: (String) -> Unit = {},
) {
    private fun trace(message: String) {
        // Diagnostics must never affect the transaction or its recovery.
        runCatching { onTrace(message) }
    }

    private val journal = File(stateDir, "state-v1")
    private val original = File(stateDir, "original.icons")

    // A dash identifies a missing icons module, including on a stock theme.
    // A legacy four-line record has no setting backup. ABSENT records a verified missing key.
    // A retried restoration notification skips the completed setting operation.
    private data class Record(
        val original: String, val before: String, val after: String, val refresh: Boolean,
        val originalSetting: String? = null, val settingPending: Boolean = false,
    )
    private data class Snapshot(val live: String, val record: Record?, val status: ThemeArchiveStatus)

    fun status() = snapshot().status

    fun reconcileIconMode(forceRefresh: Boolean = false): ThemeArchiveResult {
        val current = snapshot()
        return when (current.status) {
            ThemeArchiveStatus.ACTIVE -> finish(checkNotNull(current.record), changed = false, forceRefresh = forceRefresh)
            ThemeArchiveStatus.INACTIVE -> ThemeArchiveResult(false, true)
            ThemeArchiveStatus.CONFLICT -> throw ThemeArchiveConflictException()
        }
    }

    /** Called under the root lock, before this invocation creates its own patch. */
    fun cleanInterruptedWork() {
        val files = stateDir.listFiles() ?: throw IOException("Cannot inspect private theme workspace")
        var removed = false
        for (file in files) {
            if (TEMPORARY.matches(file.name) && Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) {
                Files.delete(file.toPath())
                removed = true
            }
        }
        if (removed) syncDirectory(stateDir)
    }

    fun canRecoverMissingOriginal(): Boolean = recoverable(snapshot())

    /** Used only after explicit user selection. A theme service may have deleted the managed
     * archive. An external replacement, including a concurrent create, must always win. */
    fun recoverMissingOriginal(): ThemeArchiveResult {
        val current = snapshot()
        if (current.status == ThemeArchiveStatus.INACTIVE && current.record?.refresh == true) {
            return finish(current.record, false)
        }
        if (!recoverable(current)) throw ThemeArchiveConflictException()
        return put(current, original, original)
    }

    private fun recoverable(current: Snapshot): Boolean {
        val record = current.record ?: return false
        return current.status == ThemeArchiveStatus.CONFLICT && current.live == ABSENT &&
            record.original != ABSENT && runCatching { fingerprint(original) == record.original }.getOrDefault(false)
    }

    /** Acknowledge an external theme selection without writing anything to its directory. */
    fun acceptCurrentTheme() {
        val current = snapshot()
        if (current.status != ThemeArchiveStatus.CONFLICT) return
        if (current.record == null || (current.live != ABSENT && ThemeIconZip.isManaged(target))) {
            throw ThemeArchiveConflictException()
        }
        // Keep one complete previous backup for recovery when explicitly starting a new theme.
        if (current.record.original != ABSENT && Files.isRegularFile(original.toPath(), NOFOLLOW_LINKS)) {
            val verified = fingerprint(original) == current.record.original
            val saved = File(stateDir, if (verified) "previous-original.icons" else "previous-damaged.icons")
            val temp = File.createTempFile("save-", ".tmp", stateDir)
            try {
                copySynced(original, temp)
                atomicReplace(temp, saved)
            } finally {
                temp.delete()
            }
        }
        if (fingerprint(target) != current.live) throw ThemeArchiveConflictException()
        clearRecord()
    }

    fun apply(patch: File, full: Boolean): ThemeArchiveResult {
        val current = snapshot()
        if (current.status == ThemeArchiveStatus.CONFLICT) throw ThemeArchiveConflictException()
        val active = current.record?.takeIf { current.status == ThemeArchiveStatus.ACTIVE }
        val baseline = if (active != null) verifyOriginal(active) else target.takeIf(File::exists)
        val candidate = File.createTempFile("merge-", ".zip", stateDir)
        try {
            trace("Merging status=${current.status} full=$full baseline=${baseline != null}")
            val change = ThemeIconZip.merge(baseline, target.takeIf { active != null }, patch, full, candidate)
            trace("Merge change=$change bytes=${candidate.length()}")
            return when (change) {
                ThemeIconZip.Change.NONE -> finish(current.record, false)
                ThemeIconZip.Change.RESTORE -> restore(current)
                ThemeIconZip.Change.INSTALL -> {
                    if (active == null && baseline != null) {
                        val backup = File.createTempFile("original-", ".tmp", stateDir)
                        try {
                            copySynced(baseline, backup)
                            if (fingerprint(backup) != current.live) throw ThemeArchiveConflictException()
                            preserveAttributes(baseline, backup)
                            FileOutputStream(backup, true).use { it.fd.sync() }
                            atomicReplace(backup, original)
                            syncDirectory(stateDir)
                            trace("Verified and saved original archive")
                        } finally {
                            backup.delete()
                        }
                    }
                    put(current, candidate)
                }
            }
        } finally {
            candidate.delete()
        }
    }

    fun restore(): ThemeArchiveResult = restore(snapshot())

    private fun restore(current: Snapshot): ThemeArchiveResult = when (current.status) {
        ThemeArchiveStatus.CONFLICT -> {
            val record = current.record ?: throw ThemeArchiveConflictException()
            if (current.live != record.original) throw ThemeArchiveConflictException()
            // The original ZIP is already back. Only release a setting we changed and
            // that still has our value. Preserve another theme's choice and the live inode.
            val restoreSetting = record.originalSetting != null && record.originalSetting != THIRD_PARTY &&
                readDefaultIcon() == THIRD_PARTY
            verifyLive(current.live)
            if (restoreSetting) {
                // Record the notification before a setter can succeed and its process exit.
                // snapshot() retains this inactive record until finish delivers the refresh.
                val pending = record.copy(before = current.live, after = current.live,
                    settingPending = true, refresh = true)
                writeRecord(pending)
                finish(pending, false)
            } else {
                clearRecord()
                ThemeArchiveResult(false, true)
            }
        }
        ThemeArchiveStatus.INACTIVE -> finish(current.record, false)
        ThemeArchiveStatus.ACTIVE -> {
            val backup = verifyOriginal(checkNotNull(current.record))
            put(current, backup, backup)
        }
    }

    private fun verifyOriginal(record: Record): File? {
        if (record.original == ABSENT) return null
        if (fingerprint(original) != record.original) throw IOException("Original theme backup checksum mismatch")
        return original
    }

    private fun put(current: Snapshot, contents: File?, attributes: File? = null): ThemeArchiveResult {
        val parent = checkNotNull(target.parentFile)
        val desired = contents?.let(::fingerprint) ?: ABSENT
        // After an interrupted explicit recovery, absence must still be a conflict until the
        // original was actually linked into place.
        val before = if (current.status == ThemeArchiveStatus.CONFLICT) checkNotNull(current.record).before else current.live
        val previous = current.record
        val originalHash = previous?.original ?: current.live
        val installing = desired != originalHash
        val originalSetting = previous?.originalSetting ?: if (installing) captureSetting() else null
        val settingPending = originalSetting != null && (previous?.settingPending == true ||
            !installing || current.status != ThemeArchiveStatus.ACTIVE || previous?.originalSetting == null)
        val record = Record(originalHash, before, desired, previous?.refresh == true, originalSetting, settingPending)
        // Theme Manager scans the live directory. Only the completed, labelled inode belongs
        // there. link/ATOMIC_MOVE fail without copying if the directories span mounts.
        // A merged ZIP is already a disposable, private file in stateDir. Only
        // restoration needs a separate copy so publication never consumes the backup.
        val stage = if (contents == original) File.createTempFile("stage-", ".tmp", stateDir) else contents
        try {
            if (stage != null) {
                if (contents == original) copySynced(original, stage)
                preserveAttributes(attributes ?: (if (current.live == ABSENT) parent else target), stage)
                FileOutputStream(stage, true).use { it.fd.sync() }
            }
            if (fingerprint(target) != current.live) throw ThemeArchiveConflictException()
            writeRecord(record)
            trace("Journal saved installing=$installing delete=${stage == null} settingPending=$settingPending")
            // Theme Manager doesn't use our lock. Check again immediately before publication.
            if (fingerprint(target) != current.live) throw ThemeArchiveConflictException()
            try {
                when {
                    stage == null -> Files.delete(target.toPath())
                    current.live == ABSENT -> {
                        try {
                            Files.createLink(target.toPath(), stage.toPath())
                        } catch (_: java.nio.file.FileAlreadyExistsException) {
                            throw ThemeArchiveConflictException()
                        }
                    }
                    else -> Files.move(stage.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                }
            } catch (e: ThemeArchiveConflictException) {
                throw e
            } catch (e: IOException) {
                throw IOException("Could not publish the system theme icon archive", e)
            }
            syncDirectory(parent)
            if (stage != null) {
                // link() retained the private name; rename() already removed it. Persist the
                // source directory too before marking this cross-directory commit complete.
                Files.deleteIfExists(stage.toPath())
                syncDirectory(stateDir)
            }
            val committed = record.copy(before = desired, refresh = true)
            writeRecord(committed)
            trace("Published archive and committed journal")
            return finish(committed, true)
        } finally {
            stage?.delete()
        }
    }

    private fun finish(pending: Record?, changed: Boolean, forceRefresh: Boolean = false): ThemeArchiveResult {
        var record = pending ?: return ThemeArchiveResult(changed, true)
        val managed = record.after != record.original
        trace("Finalize managed=$managed changed=$changed pendingRefresh=${record.refresh} force=$forceRefresh")
        if (managed) {
            val observed = captureSetting()
            val needsIconMode = observed != THIRD_PARTY
            trace("is_default_icon=$observed needsRepair=$needsIconMode")
            val next = record.copy(
                originalSetting = record.originalSetting ?: observed,
                settingPending = record.settingPending || needsIconMode,
                refresh = record.refresh || needsIconMode || forceRefresh,
            )
            if (next != record) {
                // Persist the repair before changing the setting, even when the ZIP is unchanged.
                verifyLive(record.after)
                writeRecord(next)
                record = next
            }
        }
        var settingChanged = false
        if (record.settingPending) {
            settingChanged = reconcileSetting(record)
            trace("Reconciled icon mode changed=$settingChanged")
            record = record.copy(settingPending = false, refresh = record.refresh || settingChanged)
            verifyLive(record.after)
            writeRecord(record)
        }
        if (record.refresh) {
            verifyLive(record.after)
            trace("Live archive verified, requesting system refresh")
            val failure = refresh()
            // Theme services may reject or replace a module while handling its notification.
            verifyLive(record.after)
            trace("Verified live archive after refresh delivered=${failure == null}")
            if (failure != null) return ThemeArchiveResult(changed || settingChanged, false, failure)
            if (managed && readDefaultIcon() != THIRD_PARTY) {
                return ThemeArchiveResult(changed || settingChanged, false, "Third-party icon mode changed during the theme refresh")
            }
        }
        if (record.after == record.original) {
            clearRecord()
        } else if (record.refresh) {
            writeRecord(record.copy(refresh = false))
        }
        trace("Finalized settingChanged=$settingChanged refreshSent=${record.refresh}")
        return ThemeArchiveResult(changed || settingChanged, true, refreshSent = record.refresh)
    }

    private fun captureSetting(): String = when (val value = readDefaultIcon()) {
        null -> ABSENT
        "0", THIRD_PARTY -> value
        else -> throw IOException("Unrecognized global icon theme setting")
    }

    private fun reconcileSetting(record: Record): Boolean {
        val baseline = checkNotNull(record.originalSetting).takeUnless { it == ABSENT }
        val installing = record.after != record.original
        val desired = if (installing) THIRD_PARTY else baseline
        val observed = captureSetting().takeUnless { it == ABSENT }
        if (observed == desired) return false
        // A confirmed managed ZIP needs third-party mode. Restoration only replaces the
        // value MonoIcon applied, preserving any setting already chosen by another theme.
        if (!installing && observed != THIRD_PARTY) return false
        verifyLive(record.after)
        writeDefaultIcon(desired)
        if (readDefaultIcon() != desired) throw IOException("Could not verify global icon theme setting")
        return true
    }

    private fun verifyLive(expected: String) {
        if (fingerprint(target) != expected) throw ThemeArchiveConflictException()
    }

    private fun snapshot(): Snapshot {
        val live = fingerprint(target)
        if (!Files.exists(journal.toPath(), NOFOLLOW_LINKS)) {
            val unmanaged = live == ABSENT || !ThemeIconZip.isManaged(target)
            return Snapshot(live, null, if (unmanaged) ThemeArchiveStatus.INACTIVE else ThemeArchiveStatus.CONFLICT)
        }
        require(Files.isRegularFile(journal.toPath(), NOFOLLOW_LINKS) && journal.length() in 1..256) {
            "MonoIcon theme journal is not a regular file of the expected size"
        }
        val fields = journal.readText().trimEnd().split('\n')
        require((fields.size == 4 || fields.size == 6) && fields.take(3).all { it == ABSENT || HASH.matches(it) } &&
            fields[3] in setOf("0", "1") && (fields.size == 4 ||
            (fields[4] in setOf(ABSENT, "0", THIRD_PARTY) && fields[5] in setOf("0", "1")))) {
            "Invalid MonoIcon theme journal"
        }
        var record = Record(fields[0], fields[1], fields[2], fields[3] == "1",
            fields.getOrNull(4), fields.getOrNull(5) == "1")
        if (live != record.before && live != record.after) {
            return Snapshot(live, record, ThemeArchiveStatus.CONFLICT)
        }
        if (record.before != record.after) {
            // An interrupted update can leave the *old* managed ZIP in place during a
            // four-line upgrade. Its pending setting may still change. Queue the notification
            // before a retried setter can succeed and its process exit before recording success.
            val needsRefresh = live == record.after || record.refresh ||
                (record.settingPending && live != record.original)
            record = record.copy(before = live, after = live, refresh = needsRefresh)
            writeRecord(record)
        }
        if (live == record.original && !record.refresh) {
            clearRecord()
            return Snapshot(live, null, ThemeArchiveStatus.INACTIVE)
        }
        return Snapshot(live, record,
            if (live == record.original) ThemeArchiveStatus.INACTIVE else ThemeArchiveStatus.ACTIVE)
    }

    private fun clearRecord() {
        Files.deleteIfExists(journal.toPath())
        syncDirectory(stateDir)
        Files.deleteIfExists(original.toPath())
        syncDirectory(stateDir)
    }

    private fun writeRecord(record: Record) {
        val temp = File.createTempFile("state-", ".tmp", stateDir)
        try {
            FileOutputStream(temp).use { out ->
                val flag = if (record.refresh) "1" else "0"
                val fields = mutableListOf(record.original, record.before, record.after, flag)
                if (record.originalSetting != null) {
                    fields += record.originalSetting
                    fields += if (record.settingPending) "1" else "0"
                }
                out.write(fields.joinToString("\n").toByteArray())
                out.fd.sync()
            }
            atomicReplace(temp, journal)
            syncDirectory(stateDir)
        } finally {
            temp.delete()
        }
    }

    private fun fingerprint(file: File): String {
        if (!Files.exists(file.toPath(), NOFOLLOW_LINKS)) return ABSENT
        require(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() <= ThemeIconZip.MAX_ARCHIVE) {
            "Theme file is not a regular file of the expected size: ${file.name}"
        }
        val sha = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                total += count
                require(total <= ThemeIconZip.MAX_ARCHIVE) { "Theme file exceeds the size limit: ${file.name}" }
                sha.update(buffer, 0, count)
            }
        }
        return ThemeIconZip.hex(sha.digest())
    }

    private fun copySynced(source: File, dest: File) {
        FileOutputStream(dest).use { out ->
            source.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    total += count
                    require(total <= ThemeIconZip.MAX_ARCHIVE) { "Theme file exceeds the size limit: ${source.name}" }
                    out.write(buffer, 0, count)
                }
            }
            out.fd.sync()
        }
    }

    private fun atomicReplace(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (e: IOException) {
            throw IOException("Could not replace theme state file ${to.name}", e)
        }
    }

    private companion object {
        const val ABSENT = "-"
        const val THIRD_PARTY = "1"
        val HASH = Regex("[0-9a-f]{64}")
        val TEMPORARY = Regex("""(?:(?:stage|original|state|save)-[A-Za-z0-9_-]+\.tmp|(?:merge|patch)-[A-Za-z0-9_-]+\.zip|broadcast-[A-Za-z0-9_-]+\.txt)""")
    }
}
