package com.jerrey.monoicon.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeQueueTest {
    private val scheduled = ArrayDeque<Runnable>()
    private val queue = ThemeModeQueue { scheduled.addLast(it) }
    private val warmups = ThemePrewarmQueue({ queue.waiting }) { scheduled.addLast(it) }

    @Test fun interruptedPrewarmCanResumeOnceAfterAnArchiveNotification() {
        var attempts = 0
        warmups.submit { idle ->
            attempts++
            assertTrue(idle())
            warmups.interrupt()
            assertFalse(idle())
        }
        scheduled.removeFirst().run()
        assertEquals(1, scheduled.size)
        scheduled.removeFirst().run()
        assertEquals(2, attempts)
        assertTrue(scheduled.isEmpty())
    }

    @Test fun newerPaletteDiscardsAnInterruptedPrewarmAndItsPendingRetry() {
        val trace = mutableListOf<String>()
        warmups.submit { trace += "old"; warmups.interrupt() }
        scheduled.removeFirst().run()
        warmups.submit { trace += "new" }
        while (scheduled.isNotEmpty()) scheduled.removeFirst().run()
        assertEquals(listOf("old", "new"), trace)
    }

    @Test fun aWaitingModeSwitchHasPriorityOverBothCacheFills() {
        val trace = mutableListOf<String>()
        warmups.submit { trace += "cache" }
        queue.submit { trace += "mode" }
        while (scheduled.isNotEmpty()) scheduled.removeFirst().run()
        assertEquals(listOf("mode", "cache"), trace)
    }

    @Test fun incomingModePreemptsScanAndTheOriginalBatchResumesOnce() {
        val trace = mutableListOf<String>()
        val result = queue.runBatch({ true }) { current ->
            assertTrue(current())
            if (trace.isEmpty()) {
                trace += "start"
                queue.submit { trace += "mode" }
                assertFalse(current())
                false
            } else {
                trace += "resume"
                true
            }
        }
        assertTrue(result)
        scheduled.forEach { it.run() }
        assertEquals(listOf("start", "mode", "resume"), trace)
    }

    @Test fun stoppedJobNeverAcknowledgesOrRestartsItsBatch() {
        var active = true
        var calls = 0
        queue.submit { active = false }
        assertFalse(queue.runBatch({ active }) { calls++; true })
        assertEquals(0, calls)
        assertFalse(queue.waiting)
    }

    @Test fun failureWithoutAPendingModeKeepsTheNormalRetryPolicy() {
        var attempts = 0
        assertFalse(queue.runBatch({ true }) { attempts++; false })
        assertEquals(1, attempts)
    }

    @Test fun priorityWorkAlsoRunsWhenNoJobIsStarted() {
        val trace = mutableListOf<Boolean>()
        queue.submit { trace += true }
        queue.submit { trace += false }
        scheduled.forEach { it.run() }
        assertEquals(listOf(true, false), trace)
    }
}
