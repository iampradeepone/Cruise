package app.cruise.drivelog

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Cruise fits phones from about 320 to 430 dp wide. */
class SizingTest {
    @Test fun theDesignWidthIsUnchanged() {
        assertEquals(1f, showScale(360f), 0.0001f)
    }

    @Test fun mostPhonesGetSlightlyTighterSpacing() {
        for (w in listOf(360f, 384f, 393f)) {
            val s = Sizing(w)
            assertFalse(s.narrow)
            assertTrue(s.compact)
            assertEquals(16.dp, s.edge)
            assertEquals(16.dp, s.card)
            assertEquals(8.dp, s.gap)
            assertEquals(20.dp, s.section)
        }
    }

    @Test fun widePhonesKeepTheRoomySpacing() {
        val s = Sizing(412f)
        assertFalse(s.compact)
        assertEquals(20.dp, s.edge)
        assertEquals(16.dp, s.card)
        assertEquals(12.dp, s.gap)
        assertEquals(24.dp, s.section)
    }

    @Test fun showpiecesFollowTheWidthInProportion() {
        assertEquals(320f / 360f, showScale(320f), 0.0001f)
        assertEquals(411f / 360f, showScale(411f), 0.0001f)
    }

    @Test fun showpiecesStayWithinLimits() {
        assertEquals(0.85f, showScale(240f), 0.0001f)
        assertEquals(1.2f, showScale(599f), 0.0001f)
        assertEquals(0.85f, showScale(0f), 0.0001f)
    }

    @Test fun narrowPhonesGetTighterSpacingOnTheGrid() {
        val s = Sizing(320f)
        assertTrue(s.narrow)
        assertEquals(16.dp, s.edge)
        assertEquals(12.dp, s.card)
        assertEquals(8.dp, s.gap)
        assertEquals(20.dp, s.section)
        listOf(s.edge, s.card, s.gap, s.section).forEach { assertEquals(0f, it.value % 4f, 0f) }
    }

    @Test fun theMapShowsTheSameStretchOfRoadOnAnyPhone() {
        // Each step of zoom halves the ground covered, so ground shown = size / 2^shift.
        for (visible in listOf(260.0, 300.0, 340.0, 380.0)) {
            val shift = zoomShift(visible, LIVE_VISIBLE_DP)
            assertEquals(LIVE_VISIBLE_DP, visible / 2.0.pow(shift), 0.001)
        }
        assertEquals(0.0, zoomShift(LIVE_VISIBLE_DP, LIVE_VISIBLE_DP), 0.0)
    }

    @Test fun theMapZoomChangesByAtMostHalfAStep() {
        assertEquals(-0.5, zoomShift(100.0, LIVE_VISIBLE_DP), 0.0)
        assertEquals(0.5, zoomShift(900.0, LIVE_VISIBLE_DP), 0.0)
        assertEquals(0.0, zoomShift(0.0, LIVE_VISIBLE_DP), 0.0)
        assertEquals(0.0, zoomShift(300.0, 0.0), 0.0)
    }
}
