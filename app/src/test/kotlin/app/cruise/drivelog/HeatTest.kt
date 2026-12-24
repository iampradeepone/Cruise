package app.cruise.drivelog

import java.util.Random
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeatTest {
    private val rnd = Random(3)
    private val lat0 = 12.97
    private val lon0 = 77.59

    /** A drive through corners given in metres, at 12 m/s, with the slow wander real GPS has. */
    private fun drive(vararg corners: Pair<Double, Double>, wander: Double = 4.0, segmentFrom: Int = Int.MAX_VALUE): List<TrackPoint> {
        val out = mutableListOf<TrackPoint>()
        var dx = rnd.nextGaussian() * wander
        var dy = rnd.nextGaussian() * wander
        for ((a, b) in corners.toList().zipWithNext()) {
            val n = (Math.hypot(b.first - a.first, b.second - a.second) / 12).toInt()
            for (i in 0 until n) {
                dx = dx * 0.95 + rnd.nextGaussian() * wander * 0.3
                dy = dy * 0.95 + rnd.nextGaussian() * wander * 0.3
                val x = a.first + (b.first - a.first) * i / n + dx
                val y = a.second + (b.second - a.second) * i / n + dy
                out += TrackPoint(
                    out.size * 1000L, lat0 + y / 111_195, lon0 + x / (111_195 * cos(Math.toRadians(lat0))),
                    null, 12f, 5f, if (out.size >= segmentFrom) 1 else 0, true,
                )
            }
        }
        return out
    }

    private fun near(expected: Double, actual: Double, percent: Double) =
        assertEquals(expected, actual, expected * percent / 100)

    private fun length(l: HeatLine) = l.points.zipWithNext { a, b -> TrackFilter.distanceM(a.lat, a.lon, b.lat, b.lon) }.sum()

    @Test fun theSameRoadIsCountedOnce() {
        val h = Heat()
        near(5000.0, h.add(drive(0.0 to 0.0, 5000.0 to 0.0)), 4.0)
        repeat(20) { assertTrue(h.add(drive(0.0 to 0.0, 5000.0 to 0.0)) < 250) }
        near(5000.0, h.roadM, 8.0)
    }

    @Test fun comingBackTheSameWayIsNotNew() {
        val h = Heat()
        h.add(drive(0.0 to 0.0, 3000.0 to 0.0, 0.0 to 0.0))
        near(3000.0, h.roadM, 6.0)
    }

    @Test fun roadsApartStayApart() {
        val h = Heat()
        h.add(drive(0.0 to 0.0, 2000.0 to 0.0))
        near(2000.0, h.add(drive(0.0 to 120.0, 2000.0 to 120.0)), 5.0)
        assertTrue(h.lines().all { it.level == 0 })
    }

    @Test fun busyRoadsAreBrighter() {
        val h = Heat()
        repeat(30) { h.add(drive(0.0 to 0.0, 2000.0 to 0.0)) }
        h.add(drive(2000.0 to 0.0, 2000.0 to 2000.0))
        val lines = h.lines()
        assertEquals(0, lines.first().level)
        assertEquals(4, lines.last().level)
        val top = lines.filter { it.level == 4 }.sumOf { length(it) }
        val once = lines.filter { it.level == 0 }.sumOf { length(it) }
        assertTrue("busy $top", top > 1700)
        assertTrue("quiet $once", once in 1700.0..2400.0)
    }

    @Test fun nothingIsDrawnAcrossPauses() {
        val h = Heat()
        val points = drive(0.0 to 0.0, 1000.0 to 0.0) +
            drive(4000.0 to 0.0, 5000.0 to 0.0).map { it.copy(segment = 1) }
        h.add(points)
        near(2000.0, h.roadM, 6.0)
        val longest = h.lines().flatMap { it.points.zipWithNext { a, b -> TrackFilter.distanceM(a.lat, a.lon, b.lat, b.lon) } }.max()
        assertTrue("gap $longest", longest < 80)
    }

    @Test fun mapDataIsWellFormed() {
        val h = Heat()
        repeat(3) { h.add(drive(0.0 to 0.0, 500.0 to 0.0, 500.0 to 500.0, 0.0 to 500.0, 0.0 to 0.0)) }
        val json = Heat.geoJson(h.lines(), listOf(1, 2, 3, 4, 5))
        assertEquals(json.count { it == '[' }, json.count { it == ']' })
        assertEquals(json.count { it == '{' }, json.count { it == '}' })
        assertTrue(json.contains("\"w\":3.3"))
        assertEquals(Route.EMPTY, Heat.geoJson(Heat().lines(), listOf(1, 2, 3, 4, 5)))
    }

    @Test fun levelsBeginWhereTheLegendSays() {
        assertEquals(listOf(0, 0, 1, 1, 2, 3, 4, 4), listOf(0, 1, 2, 4, 5, 10, 25, 400).map { Heat.level(it) })
    }
}
