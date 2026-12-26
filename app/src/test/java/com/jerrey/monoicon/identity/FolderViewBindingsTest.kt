package com.jerrey.monoicon.identity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderViewBindingsTest {
    private var time = 0L
    private val views = FolderViewBindings { time }

    @Test fun rebindingRefreshesExpiryAndEachViewIsConsumedOnce() {
        views.bind(1, "old")
        views.bind(2, "expired")
        time = 1L
        views.bind(1, "new")
        time = 60_001L
        assertNull(views.consume(2))
        assertEquals("new", views.consume(1))
        assertNull(views.consume(1))
    }

    @Test fun overflowEvictsOldestEvenWhenAllBindsShareTimestamp() {
        repeat(512) { views.bind(it, it.toString()) }
        views.bind(0, "updated")
        views.bind(512, "last")
        assertEquals(512, views.size())
        assertNull(views.consume(1))
        assertEquals("updated", views.consume(0))
        views.clear()
        assertNull(views.consume(512))
    }
}
