package app.cruise.drivelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A map that frames a route opens close to the route, never on the whole world. */
class StartZoomTest {
    @Test fun aCityDriveOpensAtStreetLevel() {
        // About 4 km by 3 km in Bengaluru, on a 360 × 400 dp map.
        val z = startZoom(12.95, 12.92, 77.63, 77.59, 360f, 400f)
        assertTrue("was $z", z in 12.0..14.0)
    }

    @Test fun aLongTripOpensWider() {
        // Bengaluru to Mysuru.
        val city = startZoom(12.95, 12.92, 77.63, 77.59, 360f, 400f)
        val trip = startZoom(12.97, 12.30, 77.59, 76.64, 360f, 400f)
        assertTrue(trip < city - 3)
    }

    @Test fun aTinyBoxStopsAtStreetLevel() {
        assertEquals(16.0, startZoom(12.9100001, 12.91, 77.6000001, 77.6, 360f, 400f), 0.0)
    }

    @Test fun theNarrowerSideDecides() {
        // The same box on a short, wide map fits by its height.
        val tall = startZoom(12.95, 12.92, 77.61, 77.60, 360f, 600f)
        val short = startZoom(12.95, 12.92, 77.61, 77.60, 360f, 200f)
        assertTrue(short < tall)
    }
}
