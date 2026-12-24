package app.cruise.drivelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings says "Ready to drive" only when nothing would spoil a recording, and names the first thing to fix. */
class ReadinessTest {
    private val all = Readiness(gpsOn = true, precise = true, saverStopsGps = false, batteryFree = true, notify = true)

    @Test fun readyWhenAllIsSet() {
        assertTrue(all.ready)
        assertNull(all.problem)
    }

    @Test fun locationOffComesFirst() {
        val r = all.copy(gpsOn = false, notify = false)
        assertFalse(r.ready)
        assertFalse(r.location)
        assertEquals(R.string.ready_gps_off, r.problem)
    }

    @Test fun batterySaverSpoilsTheBatteryBadge() {
        val r = all.copy(saverStopsGps = true)
        assertFalse(r.battery)
        assertEquals(R.string.ready_saver, r.problem)
    }

    @Test fun notificationsOffIsNotReady() = assertEquals(R.string.problem_notifications_text, all.copy(notify = false).problem)
}
