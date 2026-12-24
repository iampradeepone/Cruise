package app.cruise.drivelog

import org.junit.Assert.assertEquals
import org.junit.Test

/** The mileage tile's line: one point a full tank, oldest first, whatever order the fill-ups come in. */
class GarageTilesTest {
    private fun fill(id: String, km: Double, litres: Double, full: Boolean = true) = FillUp(id, "car-1", 0L, km * 1000, litres, 100.0 * litres, full)

    @Test fun onePointForEachTankOldestFirst() {
        // Newest first, as the Garage keeps them.
        val fills = listOf(fill("d", 1_360.0, 20.0), fill("c", 1_120.0, 20.0), fill("b", 1_000.0, 10.0), fill("a", 900.0, 30.0))
        val line = tankLine(fills).map { it.metresPerUnit / 1000 }
        assertEquals(listOf(10.0, 6.0, 12.0), line)
    }

    @Test fun aPartFillJoinsTheTankItEnds() {
        val fills = listOf(fill("a", 900.0, 30.0), fill("b", 1_000.0, 5.0, full = false), fill("c", 1_050.0, 10.0))
        assertEquals(listOf(10.0), tankLine(fills).map { it.metresPerUnit / 1000 })
    }

    @Test fun noLineUntilTwoFullTanks() {
        assertEquals(emptyList<Economy>(), tankLine(listOf(fill("a", 900.0, 30.0))))
        assertEquals(emptyList<Economy>(), tankLine(emptyList()))
    }
}
