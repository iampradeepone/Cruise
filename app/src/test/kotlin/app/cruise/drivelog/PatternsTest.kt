package app.cruise.drivelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/** The Stats page's patterns: when you drive, what for, and against the period before. */
class PatternsTest {
    private val zone = ZoneOffset.UTC
    private fun at(t: LocalDateTime) = t.toInstant(zone).toEpochMilli()
    private fun drive(id: Long, t: LocalDateTime, metres: Double, tag: String? = null) =
        Drive(id, at(t), null, true, 60_000, Totals(distanceM = metres), tag = tag)

    @Test fun countsDrivesByDayAndHour() {
        val grid = Insights.whenDriven(
            listOf(
                drive(1, LocalDateTime.of(2026, 12, 21, 8, 10), 1.0),
                drive(2, LocalDateTime.of(2026, 12, 14, 8, 50), 1.0),
                drive(3, LocalDateTime.of(2026, 12, 19, 18, 0), 1.0),
            ), zone,
        )
        assertEquals(2, grid[0][8])
        assertEquals(1, grid[5][18])
        assertEquals(DayOfWeek.MONDAY to 8, Insights.busiest(grid))
    }

    @Test fun nothingIsBusiestWithNoDrives() = assertNull(Insights.busiest(Insights.whenDriven(emptyList(), zone)))

    @Test fun sharesAreByDistanceMostFirst() {
        val shares = Insights.shares(
            listOf(
                drive(1, LocalDateTime.of(2026, 12, 1, 9, 0), 5_000.0, "Work"),
                drive(2, LocalDateTime.of(2026, 12, 2, 9, 0), 9_000.0, "Trip"),
                drive(3, LocalDateTime.of(2026, 12, 3, 9, 0), 6_000.0, "Work"),
            ),
        ) { it.tag }
        assertEquals(listOf("Work" to 11_000.0, "Trip" to 9_000.0), shares)
    }

    @Test fun aWeekIsComparedUpToTheSameDay() {
        val today = LocalDate.of(2026, 12, 23) // a Wednesday
        val drives = listOf(
            drive(1, LocalDateTime.of(2026, 12, 21, 9, 0), 20_000.0), // this Monday
            drive(2, LocalDateTime.of(2026, 12, 14, 9, 0), 5_000.0), // last Monday
            drive(3, LocalDateTime.of(2026, 12, 18, 9, 0), 50_000.0), // last Friday: after the same day, left out
        )
        assertEquals(15_000.0, Insights.difference(drives, Period.Week, today, zone)!!, 0.1)
    }

    @Test fun hourRangesReadNaturally() {
        assertEquals("8–9 AM", hourRange(8))
        assertEquals("11 AM–12 PM", hourRange(11))
        assertEquals("12–1 AM", hourRange(0))
        assertEquals("6–7 PM", hourRange(18))
    }
}
