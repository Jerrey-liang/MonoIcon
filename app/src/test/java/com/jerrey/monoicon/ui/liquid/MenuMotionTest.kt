package com.jerrey.monoicon.ui.liquid

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuMotionTest {
    @Test fun capsuleTransfersItsStraightSpanToTheOpeningMenu() {
        val origin = MenuOrigin(Size(240f, 300f), Size(120f, 32f), Offset(60f, -174f))
        val start = origin.frame(MenuPose.Closed, 1f)
        assertEquals(origin.offset, start.center)
        assertEquals(origin.button, start.dropSize)
        assertEquals(88f, start.size.width - start.size.height, 0.001f)
        assertEquals(0f, start.contentAlpha, 0f)
        val open = origin.frame(MenuPose.Closed.towards(true, 1f), 1f)
        assertEquals(Offset.Zero, open.center)
        assertEquals(origin.card, open.size)
        assertEquals(Size.Zero, open.dropSize)
        assertEquals(24f, open.radius, 0.25f)
        assertEquals(1f, open.contentAlpha, 0f)
    }

    @Test fun menuAboveAndBelowTheTriggerFollowMirroredPathsAndReturnCleanly() {
        val down = MenuOrigin(Size(180f, 480f), Size(42f, 42f), Offset(-69f, -269f))
        val up = down.copy(offset = Offset(-69f, 269f))
        for (opening in listOf(true, false)) {
            for (i in 0..100) {
                val t = i / 100f
                val start = if (opening) MenuPose.Closed else MenuPose.Open
                val pose = start.towards(opening, t)
                val a = down.frame(pose, 1f)
                val b = up.frame(pose, 1f)
                assertEquals(-a.center.y, b.center.y, 0.001f)
                assertTrue(a.size.minDimension > 0f && a.radius <= a.size.minDimension / 2f)
                assertTrue(a.glassAlpha in 0f..1f && a.contentAlpha in 0f..1f)
            }
        }
        val closed = down.frame(MenuPose.Open.towards(false, 1f), 1f)
        assertEquals(down.offset, closed.dropCenter)
        assertEquals(0f, closed.glassAlpha, 0f)
    }

    @Test fun reversingAtAnyStageKeepsThePaintedFrame() {
        val origin = MenuOrigin(Size(480f, 600f), Size(240f, 64f), Offset(120f, -348f))
        for (opening in listOf(true, false)) {
            val start = if (opening) MenuPose.Closed else MenuPose.Open
            for (i in 1..99) {
                val interrupted = start.towards(opening, i / 100f)
                val before = origin.frame(interrupted, 2f)
                val after = origin.frame(interrupted.towards(!opening, 0.00001f), 2f)
                assertEquals(before.center.x, after.center.x, 0.01f)
                assertEquals(before.center.y, after.center.y, 0.01f)
                assertEquals(before.dropCenter.y, after.dropCenter.y, 0.01f)
                assertEquals(before.size.height, after.size.height, 0.01f)
                assertEquals(before.radius, after.radius, 0.01f)
                assertEquals(before.glassAlpha, after.glassAlpha, 0.001f)
                assertEquals(before.contentAlpha, after.contentAlpha, 0.001f)
                assertEquals(before.blur, after.blur, 0.001f)
                assertEquals(start, interrupted.towards(!opening, 1f))
            }
        }
    }

    @Test fun cancellingDuringTheHandOffNeverFlashesAFullMenu() {
        val opening = MenuPose.Closed.towards(true, 0.06f)
        assertTrue(opening.glassAlpha in 0.3f..0.5f)
        assertEquals(0f, opening.contentAlpha, 0f)
        for (i in 0..100) {
            val closing = opening.towards(false, i / 100f)
            assertTrue(closing.glassAlpha in 0f..opening.glassAlpha)
            assertEquals(0f, closing.contentAlpha, 0f)
        }
    }
}
