package app.cruise.drivelog

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** The History calendar: kilometres per day, and how brightly each day shows. */
class HeatCalendarTest {
    private val zone = ZoneOffset.UTC

    private fun drive(id: Long, date: LocalDate, hour: Int, metres: Double) = Drive(
        id, date.atTime(hour, 0).toInstant(zone).toEpochMilli(), null, true, 60_000, Totals(distanceM = metres),
    )

    @Test fun addsUpEachDayOfTheMonthOnly() {
        val drives = listOf(
            drive(1, LocalDate.of(2026, 12, 21), 9, 18_000.0),
            drive(2, LocalDate.of(2026, 12, 21), 19, 17_000.0),
            drive(3, LocalDate.of(2026, 12, 5), 10, 90_000.0),
            drive(4, LocalDate.of(2026, 11, 30), 10, 5_000.0),
        )
        assertEquals(mapOf(21 to 35_000.0, 5 to 90_000.0), Insights.byDay(drives, YearMonth.of(2026, 12), zone))
    }

    @Test fun noDrivingIsDark() = assertEquals(0, Insights.heat(0.0, 90_000.0))

    @Test fun theLongestDayIsBrightest() = assertEquals(4, Insights.heat(90_000.0, 90_000.0))

    @Test fun aShortDayStillShows() = assertEquals(1, Insights.heat(400.0, 90_000.0))

    @Test fun anOrdinaryDayIsNotDrownedByOneLongTrip() = assertEquals(2, Insights.heat(18_000.0, 90_000.0))
}
