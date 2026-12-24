package app.cruise.drivelog

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivesTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 23)
    private val home = Place("h", "Home", 12.9000, 77.5000)
    private val office = Place("o", "Office", 12.9500, 77.6000)

    private fun drive(day: LocalDate, km: Double = 10.0, tag: String? = null, vehicle: String? = null, end: Spot? = null) = Drive(
        1, day.atTime(9, 0).toInstant(zone).toEpochMilli(), null, true, 1000, Totals(km * 1000, 1000, 10.0),
        vehicleId = vehicle, tag = tag, end = end,
    )

    private fun p(s: Int, lat: Double, lon: Double, speed: Float = 10f, segment: Int = 0) =
        TrackPoint(s * 1000L, lat, lon, null, speed, 5f, segment, true)

    @Test fun drivesAreNamedFromTheirPlaces() {
        assertEquals("Home to Office", Places.title(home, office))
        assertEquals("Round trip from Home", Places.title(home, home))
        assertEquals("To Office", Places.title(null, office))
        assertEquals("From Home", Places.title(home, null))
        assertEquals(null, Places.title(null, null))
        val d = drive(today).copy(from = home, to = office)
        assertEquals("Home to Office", d.name)
        assertEquals("Tea run", d.copy(customName = "Tea run").name)
        assertEquals(defaultName(d.startedAt), drive(today).name)
    }

    @Test fun nearestPlaceWinsAndFarOnesDoNotCount() {
        val gate = Place("g", "Gate", 12.9015, 77.5000) // about 167 m north of home
        assertEquals("Home", Places.at(Spot(12.9003, 77.5), listOf(gate, home))?.name)
        assertEquals("Gate", Places.at(Spot(12.9012, 77.5), listOf(gate, home))?.name)
        assertEquals(null, Places.at(Spot(12.9050, 77.5), listOf(gate, home)))
        assertEquals(null, Places.at(null, listOf(home)))
    }

    @Test fun oftenVisitedPlacesAreSuggestedOnce() {
        val gym = List(3) { drive(today.minusDays(it.toLong()), end = Spot(12.93 + it * 0.0002, 77.55)) }
        val once = drive(today, end = Spot(13.5, 77.0))
        val atHome = List(5) { drive(today, end = Spot(12.9, 77.5)) }
        val found = Places.often(gym + once + atHome, listOf(home))
        assertEquals(1, found.size)
        assertEquals(3, found[0].visits)
        assertEquals(12.9302, found[0].spot.lat, 1e-6)
        assertEquals(gym[0].startedAt, found[0].lastAt)
    }

    @Test fun tagsAreTidied() {
        val known = Tags.all(listOf(drive(today, tag = "School"), drive(today, tag = "Work")))
        assertEquals(listOf("Work", "Personal", "Trip", "School"), known)
        assertEquals("School", Tags.clean("  school ", known))
        assertEquals("Client visit", Tags.clean("Client   visit", known))
        assertEquals(null, Tags.clean("   ", known))
        assertEquals(listOf("Work"), Tags.used(listOf(drive(today, tag = "Work"), drive(today))))
    }

    @Test fun reportsPickTheRightDrives() {
        val all = listOf(
            drive(today, tag = "Work", vehicle = "a"), drive(today.minusDays(10), vehicle = "a"),
            drive(today.minusMonths(1), tag = "Work", vehicle = "b"), drive(today.minusYears(1), tag = "Work"),
        )
        fun count(s: LogSpan, tag: String? = null, v: String? = null) = Logbook.pick(all, s, tag, v, today, zone).size
        assertEquals(2, count(LogSpan.Month))
        assertEquals(1, count(LogSpan.Month, "Work"))
        assertEquals(1, count(LogSpan.LastMonth))
        assertEquals(3, count(LogSpan.Year))
        assertEquals(4, count(LogSpan.All))
        assertEquals(1, count(LogSpan.All, "Work", "b"))
        assertEquals(1, Logbook.pick(listOf(drive(LocalDate.of(2025, 12, 31))), LogSpan.LastMonth, null, null, LocalDate.of(2026, 1, 5), zone).size)
        val order = Logbook.pick(all, LogSpan.All, null, null, today, zone).map { it.startedAt }
        assertEquals(order.sorted(), order)
        assertEquals("November 2026", Logbook.title(LogSpan.LastMonth, all, today, zone))
    }

    @Test fun reportTotalMatchesItsRows() {
        val all = List(3) { drive(today, 1.04) } // prints as 1.0 each
        assertEquals(3.0, Logbook.total(all, Units.Km), 1e-9)
        assertEquals(0.0, Logbook.total(emptyList(), Units.Km), 0.0)
    }

    @Test fun reportSplitsDistanceByTagAsPrinted() {
        val all = listOf(drive(today, 1.04, "Work"), drive(today, 2.0, "Work"), drive(today, 5.0, "Trip"), drive(today, 0.5))
        val split = Logbook.byTag(all, Units.Km)
        assertEquals(listOf("Trip", "Work", null), split.map { it.first })
        assertEquals(3.0, split[1].second, 1e-9)
        assertEquals(Logbook.total(all, Units.Km), split.sumOf { it.second }, 1e-9)
        // A tag keeps its colour wherever it is drawn, and drives without one are grey.
        val order = split.map { it.first }
        assertEquals(Logbook.TAG_COLORS[0], Logbook.tagColor("Work", order))
        assertEquals(Logbook.NO_TAG, Logbook.tagColor(null, order))
    }

    @Test fun reportChartsDaysForAMonthAndMonthsForAYear() {
        val day = LocalDate.of(2026, 12, 5)
        val all = listOf(drive(day, 3.0), drive(day, 2.0), drive(LocalDate.of(2026, 12, 31), 1.0))
        val month = Logbook.range(LogSpan.Month, all, LocalDate.of(2026, 12, 23), zone)
        val (kind, days) = Logbook.buckets(all, Units.Km, month, zone)
        assertEquals("day", kind)
        assertEquals(31, days.size)
        assertEquals(5.0, days[4].value, 1e-9)
        assertEquals("31", days[30].label)
        val (kind2, months) = Logbook.buckets(all, Units.Km, Logbook.range(LogSpan.Year, all, day, zone), zone)
        assertEquals("month", kind2)
        assertEquals(12, months.size)
        assertEquals(6.0, months[11].value, 1e-9)
        assertEquals("Dec", months[11].label)
    }

    @Test fun reportOdometerCountsFromTheNearestReading() {
        val car = Vehicle("c", "Car", VehicleKind.entries.first(), Fuel.entries.first(), 10_000_000.0, at(LocalDate.of(2026, 12, 10)))
        val drives = listOf(drive(LocalDate.of(2026, 12, 5), 7.0, vehicle = "c"), drive(LocalDate.of(2026, 12, 12), 3.0, vehicle = "c"), drive(LocalDate.of(2026, 12, 12), 50.0, vehicle = "other"))
        // After the reading: the reading plus what was driven since.
        assertEquals(10_003_000.0, Logbook.odometerAt(car, emptyList(), drives, at(LocalDate.of(2026, 12, 20))), 1e-6)
        // Before it: the reading less what was driven in between.
        assertEquals(9_993_000.0, Logbook.odometerAt(car, emptyList(), drives, at(LocalDate.of(2026, 12, 1))), 1e-6)
        // A fill-up reading is nearer, so it wins.
        val fill = FillUp("f", "c", at(LocalDate.of(2026, 12, 15)), 10_100_000.0, 30.0, 3000.0, true)
        assertEquals(10_100_000.0, Logbook.odometerAt(car, listOf(fill), drives, at(LocalDate.of(2026, 12, 20))), 1e-6)
    }

    @Test fun reportCountsDrivesAtEachPlace() {
        val home = Place("h", "Home", 0.0, 0.0)
        val office = Place("o", "Office", 1.0, 1.0)
        val all = listOf(drive(today).copy(from = home, to = office), drive(today).copy(from = office, to = home), drive(today).copy(from = home, to = home))
        assertEquals(listOf("Home" to 3, "Office" to 2), Logbook.places(all))
    }

    private fun at(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun everyRowIsPrintedOnce() {
        for (n in listOf(0, 1, 24, 25, 58, 59, 500)) {
            val pages = Logbook.pages(n, 24, 34)
            assertEquals((0 until n).toList(), pages.flatMap { it.toList() })
            assertTrue(pages.isNotEmpty() && pages.drop(1).all { !it.isEmpty() })
        }
    }

    @Test fun replayStartsAndEndsWhereTheDriveDid() {
        val pts = List(101) { p(it, 12.9 + it * 0.0001, 77.5) }
        val r = Replay(pts, 1200.0)
        assertEquals(12.9, r.frame(0f).lat, 1e-9)
        assertEquals(12.91, r.frame(1f).lat, 1e-9)
        assertEquals(1200.0, r.frame(1f).metres, 1e-6)
        assertEquals(600.0, r.frame(0.5f).metres, 1.0)
        assertEquals(0.0, r.frame(0.5f).bearing.toDouble(), 0.5)
        assertEquals(12_000L, r.lengthMs)
        var last = -1.0
        for (i in 0..1000) r.frame(i / 1000f).metres.let { assertTrue(it >= last); last = it }
    }

    @Test fun replayDrawsThePathDrivenSoFarEndingUnderTheCar() {
        val pts = List(101) { p(it, 12.9 + it * 0.0001, 77.5) }
        val r = Replay(pts, 1200.0)
        assertEquals(1, r.drivenUpTo(0f).size)
        assertEquals(pts, r.drivenUpTo(1f))
        for (k in listOf(0.13f, 0.5f, 0.77f)) {
            val drawn = r.drivenUpTo(k)
            val car = r.frame(k)
            // Only readings already passed, then the car's own place.
            assertEquals(car.lat, drawn.last().lat, 1e-12)
            assertEquals(car.lon, drawn.last().lon, 1e-12)
            assertEquals(pts.subList(0, drawn.size - 1), drawn.dropLast(1))
            assertTrue(drawn.dropLast(1).last().lat <= car.lat)
        }
        var size = 0
        for (i in 0..1000) r.drivenUpTo(i / 1000f).size.let { assertTrue(it >= size); size = it }
    }

    @Test fun replayHurriesThroughWaitingAndSkipsPauses() {
        val moving = List(11) { p(it, 12.9 + it * 0.0001, 77.5) }
        val waiting = List(100) { p(11 + it, 12.901, 77.5, 0f) }
        val later = List(11) { p(9000 + it, 12.95 + it * 0.0001, 77.5, segment = 1) }
        val r = Replay(moving + waiting + later, 220.0)
        // 10 s driving, 10 s for 100 s of waiting, 10 s driving
        assertEquals(12.901, r.frame(0.5f).lat, 1e-6)
        for (i in 0..2000) r.frame(i / 2000f).lat.let { assertTrue(it <= 12.9011 || it >= 12.9499) } // never in between
        assertEquals(false, Replay(moving.take(1), 0.0).playable)
        assertEquals(false, Replay(emptyList(), 0.0).playable)
    }

    @Test fun aMomentOnTheChartIsFoundOnTheRoute() {
        val moving = List(11) { p(it, 12.9 + it * 0.0001, 77.5) }
        val waiting = List(100) { p(11 + it, 12.901, 77.5, 0f) }
        val r = Replay(moving + waiting, 110.0)
        assertEquals(12.9, r.atTime(-5_000).lat, 1e-9)
        assertEquals(12.90055, r.atTime(5_500).lat, 1e-9)
        // Real time, not film time: halfway through the clock is during the wait.
        assertEquals(12.901, r.atTime(60_000).lat, 1e-9)
        assertEquals(0.0, r.atTime(60_000).speedMps, 1e-9)
        assertEquals(110_000L, r.atTime(999_000).timeMs)
    }

    @Test fun arrowTurnsTheShortWay() {
        val pts = listOf(p(0, 0.0, 0.0), p(10, 0.001, -0.0001), p(20, 0.002, 0.0), p(30, 0.003, 0.0001))
        val r = Replay(pts, 330.0)
        for (i in 0..100) r.frame(i / 100f).bearing.let { assertTrue("$it", it <= 10f || it >= 350f) }
    }

    @Test fun tagsAndPlacesSurviveABackup() {
        val d = drive(today, tag = "Café, work")
        val file = ByteArrayOutputStream().also { Backup.write(it, listOf(d, drive(today)), places = listOf(home, office)) { emptyList() } }.toByteArray()
        val back = mutableListOf<Drive>()
        val extra = Backup.read(ByteArrayInputStream(file)) { a, _ -> back += a }
        assertEquals(listOf(home, office), extra.places)
        assertEquals(listOf("Café, work", null), back.map { it.tag })
    }
}
