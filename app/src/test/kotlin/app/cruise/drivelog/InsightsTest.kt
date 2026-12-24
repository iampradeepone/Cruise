package app.cruise.drivelog

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 22)

    private fun drive(month: Int, day: Int, km: Double, hour: Int = 9, year: Int = 2026, name: String? = null) = Drive(
        id = month * 100L + day, startedAt = LocalDateTime.of(year, month, day, hour, 0).atZone(zone).toInstant().toEpochMilli(),
        endedAt = null, saved = true, activeMs = 1_800_000, totals = Totals(km * 1000, 1_500_000, 20.0), customName = name,
    )

    private fun p(sec: Int, speed: Double?, seg: Int = 0, used: Boolean = true) =
        TrackPoint(sec * 1000L, 12.9 + sec * 1e-4, 77.5, null, speed?.toFloat(), 5f, seg, used)

    private val drives = listOf(
        drive(12, 22, 18.4), drive(12, 21, 37.1), drive(12, 20, 5.0), drive(12, 2, 10.0),
        drive(11, 10, 40.0), drive(11, 28, 100.0), drive(12, 22, 7.0, year = 2025),
    )

    @Test fun weekStartsOnMonday() {
        val r = Insights.report(drives, Period.Week, today, zone)
        assertEquals(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"), r.bars.map { it.label })
        assertEquals(55_500.0, r.metres, 0.1)
        assertEquals(1, r.current)
        assertEquals(37_100.0, r.bars[0].metres, 0.1)
    }

    @Test fun monthAndYearAddUp() {
        val m = Insights.report(drives, Period.Month, today, zone)
        assertEquals(70_500.0, m.metres, 0.1)
        assertEquals(m.metres, m.bars.sumOf { it.metres }, 0.1)
        assertEquals(3, m.current)
        val y = Insights.report(drives, Period.Year, today, zone)
        assertEquals(210_500.0, y.metres, 0.1)
        assertEquals(12, y.bars.size)
        assertEquals(6, y.drives)
    }

    @Test fun lateNightDriveCountsForItsOwnDay() {
        val r = Insights.report(listOf(drive(12, 21, 5.0, hour = 0)), Period.Week, today, zone)
        assertEquals(5000.0, r.bars[0].metres, 0.1)
    }

    @Test fun monthsAreComparedToTheSameDay() {
        // November counts only up to the 22nd: 40 km, not 140
        assertEquals(30_500.0, Insights.monthDifference(drives, today, zone)!!, 0.1)
        assertEquals(null, Insights.monthDifference(emptyList(), today, zone))
    }

    @Test fun groupsByWeek() {
        val g = Insights.byWeek(drives, today, zone)
        assertEquals(listOf("This week", "Last week", "Week of 30 November"), g.take(3).map { it.title })
        assertEquals("Week of 22 December 2025", g.last().title)
        assertEquals(drives.size, g.sumOf { it.drives.size })
    }

    @Test fun findsStopsButNotPauses() {
        val points = (0..99).map { p(it, 12.0) } + (100..229).map { p(it, 0.1) } + (230..300).map { p(it, 12.0) } +
            (301..330).map { p(it, 0.0) } + (331..400).map { p(it, 9.0) } + (900..950).map { p(it, 9.0, seg = 1) }
        val s = Insights.stops(points)
        assertEquals(1, s.size)
        assertEquals(100_000L, s[0].atMs)
        assertEquals(130_000L, s[0].lengthMs)
    }

    @Test fun speedSeriesKeepsItsShape() {
        val s = Insights.speedSeries((0..999).map { p(it, if (it < 500) 10.0 else 20.0) }, 100)
        assertEquals(100, s.size)
        assertEquals(10.0, s[10], 0.01)
        assertEquals(20.0, s[90], 0.01)
        assertEquals(0, Insights.speedSeries(emptyList()).size)
    }

    @Test fun routeLinesAreJoinedAndSplitAtPauses() {
        val c = RouteColors(0x4D8BF0, 0x9FD0F2, 0xFFC629)
        assertEquals("#4D8BF0", Route.hex(Route.color(0.0, c)))
        assertEquals("#FFC629", Route.hex(Route.color(90.0, c)))
        val json = Route.geoJson((0..9).map { p(it, 1.0) } + (20..29).map { p(it, 1.0, seg = 1) }, c)
        assertEquals(2, Regex("LineString").findAll(json).count())
        assertEquals(json.count { it == '[' }, json.count { it == ']' })
        assertEquals(json.count { it == '{' }, json.count { it == '}' })
        assertEquals(Route.EMPTY, Route.geoJson(listOf(p(0, 1.0)), c))
        val long = (0..9999).map { p(it, 10.0, seg = it / 5000) }
        val thin = Route.thin(long, 900)
        assertTrue(thin.size < 1000)
        assertTrue(thin.contains(long[4999]) && thin.contains(long[5000]) && thin.last() == long.last())
    }

    @Test fun backupComesBackTheSame() {
        val d = drive(12, 22, 18.437, name = "Tea, \"home\" & हिंदी\nline")
        val points = listOf(p(0, 1.25), p(1, null, seg = 1, used = false))
        val file = ByteArrayOutputStream().also { Backup.write(it, listOf(d, drives[1])) { points } }.toByteArray()
        val back = mutableListOf<Pair<Drive, List<TrackPoint>>>()
        Backup.read(ByteArrayInputStream(file)) { a, b -> back += a to b }
        assertEquals(2, back.size)
        assertEquals(d.copy(id = 0), back[0].first)
        assertEquals(points, back[0].second)
    }

    @Test fun badBackupsAreRefused() {
        val good = ByteArrayOutputStream().also { Backup.write(it, drives) { listOf(p(0, 1.0)) } }.toByteArray()
        listOf(ByteArray(0), "hello".toByteArray(), good.copyOf(good.size / 2)).forEach { bytes ->
            var refused = false
            try {
                Backup.read(ByteArrayInputStream(bytes)) { _, _ -> }
            } catch (e: NotABackup) {
                refused = true
            }
            assertTrue(refused)
        }
    }

    @Test fun numbersReadWell() {
        assertEquals("18.4", distance(18_437.0, Units.Km))
        assertEquals("642", distance(642_100.0, Units.Km, short = true))
        assertEquals("11.5", distance(18_437.0, Units.Miles))
        assertEquals("72", speed(20.0, Units.Km))
        assertEquals("45", speed(20.0, Units.Miles))
        assertEquals("17 h 50 min", duration(64_200_000))
        assertEquals("1 h", duration(3_599_000))
        assertEquals("1:02:45", clock(3_765_000))
        val list = Export.list(listOf(drive(12, 22, 18.4, name = "=cmd \"x\"")))
        assertTrue(list.contains("\"'=cmd \"\"x\"\"\",2026-12-22T03:30:00Z,,18.40,30.0,25.0,44.2,72.0"))
    }
}
