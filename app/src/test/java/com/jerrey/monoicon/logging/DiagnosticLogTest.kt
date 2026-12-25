package com.jerrey.monoicon.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DiagnosticLogTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun rotatesDuringASessionAndExportsCompleteRecordsAfterReopening() {
        val file = File(temp.root, "events")
        RotatingLog(file, 10).use {
            it.append("first")
            it.append("中文")
            assertEquals("first\n中文\n", it.text())
            it.append("latest")
            assertEquals("中文\nlatest\n", it.text())
        }
        RotatingLog(file, 10).use {
            assertEquals("中文\nlatest\n", it.text())
            it.append("x")
            assertEquals("中文\nlatest\nx\n", it.text())
        }
    }

    @Test fun longEventsAreBoundedOnScreenButExportRetainsTheirDetails() {
        repeat(50) { LogStore.record("D", "Preview", "event-$it\n" + "x".repeat(1500) + " details-$it") }
        val lines = LogStore.visibleLines()
        assertTrue(lines.joinToString("\n").length <= LogStore.MAX_VISIBLE_CHARS)
        assertTrue(lines.all { '\n' !in it && it.length <= 1024 })
        assertTrue("event-49" in lines.last())
        assertTrue(lines.last().endsWith("…"))
        assertTrue("details-49" in LogStore.exportText())
    }

    @Test fun hostReportAcknowledgesOnlyWhatWasInTheAcceptedBatch() {
        val queue = HookLogBuffer(2)
        for (n in 1..3) queue.add("D", "hook", "item-$n")
        val batch = queue.snapshot()
        assertTrue(batch.lines.first().contains("Omitted 1"))
        assertTrue(batch.lines.last().endsWith("item-3"))
        assertEquals(batch, queue.snapshot())
        queue.add("I", "hook", "after\nsnapshot")
        queue.acknowledge(batch)
        assertTrue(queue.snapshot().lines.single().endsWith("after snapshot"))
        queue.acknowledge(queue.snapshot())
        assertTrue(queue.snapshot().lines.isEmpty())
    }

    @Test fun nestedSyncLabelsDoNotLeakAcrossJobsOrFailingDiagnostics() {
        val old = LogcatLogger.isDebugEnabled
        val previous = LogcatLogger.hookBuffer
        val buffer = HookLogBuffer()
        try {
            LogcatLogger.hookBuffer = buffer
            LogcatLogger.setDebugEnabled(true)
            LogcatLogger.scoped("first") {
                runCatching { LogcatLogger.scoped("child") {
                    logd("test") { "started" }
                    error("interrupted")
                } }
                logd("test") { error("bad diagnostic") }
                logd("test") { "finished" }
            }
            logd("test") { "unscoped" }
            assertEquals(listOf("[child] started", "[first] finished", "unscoped"),
                buffer.snapshot().lines.map { it.substringAfter("D test ") })
        } finally {
            LogcatLogger.setDebugEnabled(old)
            LogcatLogger.hookBuffer = previous
        }
    }

    @Test fun diagnosticPayloadIsBoundedAndLazyWhenOff() {
        val queue = HookLogBuffer()
        repeat(200) { queue.add("D", "hook", "x".repeat(2048)) }
        assertTrue(queue.snapshot().lines.sumOf { it.length } <= HookLogBuffer.MAX_CHARS)
        val old = LogcatLogger.isDebugEnabled
        try {
            LogcatLogger.setDebugEnabled(false)
            var called = false
            logd("test") { called = true; "not needed" }
            assertFalse(called)
            LogcatLogger.setDebugEnabled(true)
            logd("test") { called = true; "enabled" }
            assertTrue(called)
        } finally {
            LogcatLogger.setDebugEnabled(old)
        }
    }
}
