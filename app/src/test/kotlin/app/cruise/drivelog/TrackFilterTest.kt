package app.cruise.drivelog

import java.util.Random
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackFilterTest {
    private val lat0 = 12.97
    private val lon0 = 77.59
    private val rnd = Random(7)

    /** A reading [x] metres east and [y] metres north of the start, with [noise] metres of wander. */
    private fun fix(sec: Double, x: Double, y: Double, speed: Double?, noise: Double = 0.0, acc: Float = 6f) = Fix(
        timeMs = (sec * 1000).toLong(),
        lat = lat0 + (y + rnd.nextGaussian() * noise) / 111_195.0,
        lon = lon0 + (x + rnd.nextGaussian() * noise) / (111_195.0 * cos(Math.toRadians(lat0))),
        accuracyM = acc,
        speedMps = speed?.toFloat(),
        speedAccuracyMps = 0.5f,
    )

    private fun near(expected: Double, actual: Double, percent: Double) =
        assertEquals(expected, actual, expected * percent / 100)

    @Test fun steadyDriveMeasuresTheRightDistance() {
        val f = TrackFilter()
        for (s in 0..600) f.add(fix(s.toDouble(), s * 15.0, 0.0, 15.0, noise = 1.0))
        near(9000.0, f.totals.distanceM, 1.0)
        near(600_000.0, f.totals.movingMs.toDouble(), 1.0)
        near(15.0, f.totals.maxSpeedMps, 1.0)
    }

    @Test fun parkedCarCollectsNoDistance() {
        val f = TrackFilter()
        for (s in 0..1800) f.add(fix(s.toDouble(), 0.0, 0.0, rnd.nextDouble() * 0.6, noise = 5.0))
        assertEquals(0.0, f.totals.distanceM, 0.0)
        assertEquals(0L, f.totals.movingMs)
    }

    @Test fun trafficStopsAreNotCountedAsMoving() {
        val f = TrackFilter()
        var x = 0.0
        var s = 0
        repeat(5) {
            repeat(60) { x += 10.0; s++; f.add(fix(s.toDouble(), x, 0.0, 10.0, noise = 1.0)) }
            repeat(60) { s++; f.add(fix(s.toDouble(), x, 0.0, 0.1, noise = 2.0)) }
        }
        near(3000.0, f.totals.distanceM, 2.0)
        near(300_000.0, f.totals.movingMs.toDouble(), 2.0)
    }

    @Test fun oneWildReadingIsIgnored() {
        val f = TrackFilter()
        for (s in 0..100) {
            if (s == 50) assertFalse(f.add(fix(50.0, 750.0, 4000.0, 15.0)))
            else f.add(fix(s.toDouble(), s * 15.0, 0.0, 15.0))
        }
        near(1500.0, f.totals.distanceM, 0.5)
    }

    @Test fun wrongFirstReadingDoesNotGetStuck() {
        val f = TrackFilter()
        f.add(fix(0.0, 50_000.0, 0.0, 0.0))
        for (s in 1..200) f.add(fix(s.toDouble(), s * 15.0, 0.0, 15.0))
        near(3000.0, f.totals.distanceM, 4.0)
    }

    @Test fun oldPositionAtTheStartIsDropped() {
        // An old position, 8 km away, is reported for a few seconds before the real one.
        val f = TrackFilter()
        for (s in 0..2) assertTrue(f.add(fix(s.toDouble(), 8000.0, 0.0, 0.0)))
        assertFalse(f.startedOver)
        var over = -1
        for (s in 3..100) {
            f.add(fix(s.toDouble(), (s - 3) * 15.0, 0.0, 15.0))
            if (f.startedOver) { assertEquals(-1, over); over = s }
        }
        assertEquals(3 + TrackFilter.CONFIRM_JUMP - 1, over)
        near(1400.0, f.totals.distanceM, 5.0)
    }

    @Test fun jumpAfterDrivingDoesNotDropTheDrive() {
        val f = TrackFilter()
        for (s in 0..60) f.add(fix(s.toDouble(), s * 15.0, 0.0, 15.0))
        // Then the GPS insists on somewhere 20 km away.
        for (s in 61..70) {
            f.add(fix(s.toDouble(), 20_000.0 + s * 15.0, 0.0, 15.0))
            assertFalse(f.startedOver)
        }
    }

    @Test fun startOverAppliesAfterAPauseToo() {
        val f = TrackFilter()
        for (s in 0..60) f.add(fix(s.toDouble(), s * 15.0, 0.0, 15.0))
        f.breakTrack()
        f.add(fix(100.0, 30_000.0, 0.0, 0.0))
        var seen = false
        for (s in 101..110) { f.add(fix(s.toDouble(), 900.0 + (s - 101) * 15.0, 0.0, 15.0)); seen = seen || f.startedOver }
        assertTrue(seen)
    }

    @Test fun vagueReadingsAreIgnored() {
        val f = TrackFilter()
        assertFalse(f.add(fix(0.0, 0.0, 0.0, 5.0, acc = 80f)))
    }

    @Test fun tunnelIsBridged() {
        val f = TrackFilter()
        for (s in 0..200) if (s !in 80..140) f.add(fix(s.toDouble(), s * 20.0, 0.0, 20.0))
        near(4000.0, f.totals.distanceM, 0.5)
        near(200_000.0, f.totals.movingMs.toDouble(), 0.5)
    }

    @Test fun movingWhilePausedIsNotCounted() {
        val f = TrackFilter()
        for (s in 0..100) f.add(fix(s.toDouble(), s * 10.0, 0.0, 10.0))
        f.breakTrack()
        for (s in 200..300) f.add(fix(s.toDouble(), 5000 + (s - 200) * 10.0, 0.0, 10.0))
        near(2000.0, f.totals.distanceM, 0.5)
        near(200_000.0, f.totals.movingMs.toDouble(), 0.5)
    }

    @Test fun oneSpeedSpikeIsNotTheTopSpeed() {
        val f = TrackFilter()
        for (s in 0..100) f.add(fix(s.toDouble(), s * 15.0, 0.0, if (s == 50) 45.0 else 15.0))
        near(15.0, f.totals.maxSpeedMps, 0.1)
    }

    @Test fun continuesFromSavedTotals() {
        val f = TrackFilter(Totals(5000.0, 400_000, 20.0))
        for (s in 0..100) f.add(fix(s.toDouble(), s * 10.0, 0.0, 10.0))
        near(6000.0, f.totals.distanceM, 0.5)
        assertEquals(20.0, f.totals.maxSpeedMps, 0.0)
    }

    @Test fun gpxIsWellFormedAndSkipsIgnoredReadings() {
        val p = { t: Long, seg: Int, used: Boolean -> TrackPoint(t, 12.5, 77.25, 900.0, 10f, 5f, seg, used) }
        val points = listOf(p(0, 0, true), p(1000, 0, false), p(2000, 1, true))
        val gpx = Export.gpx("Tea & <snacks>", points)
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(gpx.byteInputStream())
        assertEquals(2, doc.getElementsByTagName("trkpt").length)
        assertEquals(2, doc.getElementsByTagName("trkseg").length)
        assertTrue(Export.csv(points).lines()[2].endsWith(",0,0"))
    }
}
