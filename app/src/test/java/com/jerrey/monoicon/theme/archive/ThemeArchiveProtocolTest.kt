package com.jerrey.monoicon.theme.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeArchiveProtocolTest {
    @Test fun classifiesRootDenialWithoutConfusingItWithHelperStderr() {
        val denied = assertThrows(ThemeArchiveOperationException::class.java) {
            ThemeArchiveProtocol.reply(1, "su: permission denied", entered = false)
        }
        assertEquals(ThemeArchiveFailureKind.ROOT_DENIED, denied.kind)
        assertTrue(denied.message.orEmpty().contains("su: permission denied"))

        val helperFailed = assertThrows(ThemeArchiveOperationException::class.java) {
            ThemeArchiveProtocol.reply(126, "app_process: permission denied", entered = true)
        }
        assertEquals(ThemeArchiveFailureKind.ROOT_SESSION, helperFailed.kind)
        assertTrue(helperFailed.message.orEmpty().contains("app_process: permission denied"))
    }

    @Test fun preservesArchiveErrorsAndConflictAsDistinctResults() {
        val marker = ThemeArchiveProtocol.MARKER
        val archive = assertThrows(ThemeArchiveOperationException::class.java) {
            ThemeArchiveProtocol.reply(0, "${marker}ERROR Original theme backup checksum mismatch", entered = true)
        }
        assertEquals(ThemeArchiveFailureKind.ARCHIVE, archive.kind)
        assertEquals("Original theme backup checksum mismatch", archive.message)
        assertThrows(ThemeArchiveConflictException::class.java) {
            ThemeArchiveProtocol.reply(0, "${marker}EXTERNAL", entered = true)
        }
    }

    @Test fun reportsTheMountGuardAlongsideItsSubprocessError() {
        val error = assertThrows(ThemeArchiveOperationException::class.java) {
            ThemeArchiveProtocol.reply(69, "readlink: permission denied\n${ThemeRootMount.FAILURE}", entered = false)
        }
        assertEquals(ThemeArchiveFailureKind.ROOT_SESSION, error.kind)
        assertTrue(error.message.orEmpty().contains("global root mount namespace"))
        assertTrue(error.message.orEmpty().contains("readlink: permission denied"))
    }

    @Test fun retainsTheHelperErrorWhenStderrIncludesALongStackTrace() {
        val stderr = "java.lang.ClassNotFoundException: RootThemeArchive\n" +
            "    at com.android.internal.os.RuntimeInit.main(RuntimeInit.java:1)\n".repeat(30)
        val error = assertThrows(ThemeArchiveOperationException::class.java) {
            ThemeArchiveProtocol.reply(1, stderr, entered = true)
        }
        assertTrue(error.message.orEmpty().contains("ClassNotFoundException: RootThemeArchive"))
    }

    @Test fun distinguishesSendingARefreshFromHavingNothingToRefresh() {
        val sent = ThemeArchiveResult(changed = false, refreshSucceeded = true, refreshSent = true)
        assertEquals(sent, ThemeArchiveProtocol.result(ThemeArchiveProtocol.encode(sent)))
        val failure = ThemeArchiveResult(true, false, "Configuration notification failed")
        assertEquals(failure, ThemeArchiveProtocol.result(ThemeArchiveProtocol.encode(failure)))
        assertEquals(ThemeArchiveResult(false, false), ThemeArchiveProtocol.result("0 0"))
        assertEquals(ThemeArchiveResult(true, true), ThemeArchiveProtocol.result("1 1"))
    }
}
