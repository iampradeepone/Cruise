package app.cruise.drivelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The Garage picks what is overdue first, then what is next, for its Next up tile. */
class RoadTest {
    private val today = LocalDate.of(2026, 12, 23)
    private val odometer = 124_697_000.0
    private fun byDay(id: String, inDays: Long) = Reminder(id, "v", id, today.plusDays(inDays).toEpochDay(), null, null, null)
    private fun byKm(id: String, inKm: Double) = Reminder(id, "v", id, null, odometer + inKm * 1000, null, null)

    @Test fun overdueGoesAboveAndTheNextTwoStandAheadSoonestFirst() {
        val a = ahead(listOf(byKm("service", 320.0), byDay("insurance", 200), byDay("puc", -5), byDay("fastag", 4)), odometer, today)
        assertEquals("puc", a.due?.id)
        assertEquals(1, a.dueCount)
        assertEquals(listOf("fastag", "service"), a.next.map { it.id })
    }

    @Test fun theMostOverdueIsShownAndTheRestCounted() {
        val a = ahead(listOf(byDay("puc", -5), byDay("insurance", -40), byDay("fastag", 4)), odometer, today)
        assertEquals("insurance", a.due?.id)
        assertEquals(2, a.dueCount)
        assertEquals(listOf("fastag"), a.next.map { it.id })
    }

    @Test fun anEmptyRoad() {
        val a = ahead(emptyList(), odometer, today)
        assertNull(a.due)
        assertEquals(0, a.dueCount)
        assertEquals(emptyList<Reminder>(), a.next)
    }
}
