package app.cruise.drivelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The most driven stretch on the Roads page. */
class StretchTest {
    /** A straight north-going line [metres] long, starting at [lat]. */
    private fun line(level: Int, metres: Double, lat: Double = 12.9) =
        HeatLine(level, (0..10).map { Spot(lat + metres / 111_195.0 * it / 10, 77.6) })

    @Test
    fun theMostDrivenRoadWhenItIsLongEnough() {
        val s = mostDriven(listOf(line(0, 3000.0), line(2, 400.0, 13.0)), emptyList())!!
        assertEquals(2, s.level)
        assertEquals(400.0, s.metres, 5.0)
    }

    @Test
    fun aFewMetresDrivenTwiceGiveWayToTheLongestRoadDrivenOnce() {
        // Three short drives: only the lane by home was driven twice.
        val s = mostDriven(listOf(line(1, 60.0), line(0, 2400.0, 13.0), line(0, 900.0, 13.1)), emptyList())!!
        assertEquals(0, s.level)
        assertEquals(2400.0, s.metres, 20.0)
    }

    @Test
    fun namedAfterASavedPlaceNearIt() {
        val s = mostDriven(listOf(line(1, 500.0)), listOf(Place("p", "Home", 12.9, 77.601)))!!
        assertEquals("Home", s.near)
    }

    @Test
    fun nothingWhenEveryRoadIsShort() = assertNull(mostDriven(listOf(line(1, 50.0), line(0, 80.0, 13.0)), emptyList()))
}
