package app.cruise.drivelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Map data for routes. Lines of no length must never reach the map renderer. */
class RouteTest {
    private val colors = RouteColors(0x1F5FD0, 0x58AEE6, 0xF2A900)

    private fun p(s: Int, lat: Double, lon: Double, kmh: Float = 30f, segment: Int = 0) =
        TrackPoint(s * 1000L, lat, lon, null, kmh / 3.6f, 5f, segment, true)

    private fun lines(json: String) = Regex("\"coordinates\":\\[(.*?)]}").findAll(json).map { it.groupValues[1] }.toList()

    @Test fun standingStillMakesNoLine() {
        val still = (0..5).map { p(it, 13.0358, 77.5970) }
        assertEquals(0, lines(Route.geoJson(still, colors)).size)
    }

    @Test fun repeatedReadingsAreDroppedButTheLineStays() {
        val route = listOf(p(0, 12.9, 77.6), p(1, 12.9, 77.6), p(2, 12.9001, 77.6), p(3, 12.9001, 77.6), p(4, 12.9002, 77.6))
        val found = lines(Route.geoJson(route, colors))
        assertEquals(1, found.size)
        assertEquals(3, found[0].split("],[").size)
    }

    @Test fun everyLineHasTwoDifferentPoints() {
        // Speeds that change colour on every reading, with stops in between.
        val route = (0..40).map { i -> p(i, 12.9 + (i / 2) * 0.0001, 77.6, kmh = if (i % 2 == 0) 10f else 70f) }
        for (line in lines(Route.geoJson(route, colors))) {
            val points = line.split("],[")
            assertTrue(points.size >= 2)
            assertTrue(points.zipWithNext().all { (a, b) -> a != b })
        }
    }

    @Test fun aLineOfNoLengthIsEmpty() {
        assertEquals(Route.EMPTY, Route.line(12.9, 77.6, 12.9, 77.6, "#FFFFFF"))
        assertFalse(Route.line(12.9, 77.6, 12.9001, 77.6, "#FFFFFF") == Route.EMPTY)
    }

    @Test fun separateStretchesAreNotJoined() {
        val route = listOf(p(0, 12.9, 77.6), p(1, 12.9001, 77.6), p(2, 12.95, 77.65, segment = 1), p(3, 12.9501, 77.65, segment = 1))
        assertEquals(2, lines(Route.geoJson(route, colors)).size)
    }
}
