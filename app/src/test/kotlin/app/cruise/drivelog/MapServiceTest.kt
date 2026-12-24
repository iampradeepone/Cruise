package app.cruise.drivelog

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapServiceTest {
    @Test
    fun asksAtOnceTheFirstTime() = assertTrue(MapService.due(now = 5_000, last = 0, down = false))

    @Test
    fun asksRarelyWhileItWorks() {
        assertFalse(MapService.due(now = 9 * 60_000L, last = 1, down = false))
        assertTrue(MapService.due(now = 10 * 60_000L + 1, last = 1, down = false))
    }

    @Test
    fun asksEveryMinuteWhileItIsDown() {
        assertFalse(MapService.due(now = 59_000, last = 1, down = true))
        assertTrue(MapService.due(now = 60_001, last = 1, down = true))
    }
}
