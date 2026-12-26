package com.jerrey.monoicon.ui.liquid

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuMotionTest {
    @Test fun capsuleTransfersItsStraightSpanToTheOpeningMenu() {
        val origin = MenuOrigin(Size(240f, 300f), Size(120f, 32f), Offset(60f, -174f))
        val start = origin.frame(0f, 0f, true, 1f)
        assertEquals(origin.offset, start.center)
        assertEquals(origin.button, start.dropSize)
        assertEquals(88f, start.size.width - start.size.height, 0.001f)
        assertEquals(0f, start.contentAlpha, 0f)
        val open = origin.frame(1f, 0.45f, true, 1f)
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
                val p = if (opening) menuOpen.transform(t) else 1f - menuReturn.transform(t)
                val seconds = t * if (opening) 0.45f else 0.5f
                val a = down.frame(p, seconds, opening, 1f)
                val b = up.frame(p, seconds, opening, 1f)
                assertEquals(-a.center.y, b.center.y, 0.001f)
                assertTrue(a.size.minDimension > 0f && a.radius <= a.size.minDimension / 2f)
                assertTrue(a.glassAlpha in 0f..1f && a.contentAlpha in 0f..1f)
            }
        }
        val closed = down.frame(0f, 0.5f, false, 1f)
        assertEquals(down.offset.y, closed.dropCenter.y, 0.5f)
        assertEquals(0f, closed.glassAlpha, 0f)
    }
}
