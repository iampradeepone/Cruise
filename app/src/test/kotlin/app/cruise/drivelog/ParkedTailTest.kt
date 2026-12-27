package app.cruise.drivelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Cutting off the end of a drive that was left recording in a parked car. */
class ParkedTailTest {
    private val min = 60_000L

    /** One reading a second from [from] for [ms], all at [speed]. */
    private fun run(from: Long, ms: Long, speed: Float?, segment: Int = 0) =
        (0 until ms / 1000).map { TrackPoint(from + it * 1000, 13.0, 77.0, null, speed, 4f, segment, true) }

    @Test
    fun aDriveLeftRecordingWhileParkedEndsWhereTheCarStopped() {
        // As a real one: 27 minutes of driving, then an hour standing still before Finish.
        val points = run(0, 27 * min, 12f) + run(27 * min, 67 * min, 0f)
        val end = 94 * min
        val cut = ParkedTail.find(points, end, end)!!
        assertEquals(27 * min - 1000, cut.endedAt)
        assertEquals(27 * min, cut.activeMs, 2000.0)
    }

    @Test
    fun aShortStopAtTheEndIsPartOfArriving() {
        val points = run(0, 20 * min, 12f) + run(20 * min, 4 * min, 0f)
        assertNull(ParkedTail.find(points, 24 * min, 24 * min))
    }

    @Test
    fun aStopOnTheWayIsKept() {
        // Twenty minutes at a crossing, then driving on to the end.
        val points = run(0, 10 * min, 12f) + run(10 * min, 20 * min, 0f) + run(30 * min, 10 * min, 12f)
        assertNull(ParkedTail.find(points, 40 * min, 40 * min))
    }

    @Test
    fun aPauseInTheTailIsNotTakenOffTheTimeTwice() {
        // Parked: five minutes standing, an automatic pause of an hour (no readings), then Finish.
        val points = run(0, 20 * min, 12f) + run(20 * min, 5 * min, 0f)
        val cut = ParkedTail.find(points, 85 * min, 25 * min)!!
        assertEquals(20 * min, cut.activeMs, 2000.0)
    }

    @Test
    fun aGlimmerOfSpeedFromAnUnusedReadingDoesNotCount() {
        val wild = TrackPoint(30 * min, 13.0, 77.0, null, 30f, 80f, 0, false)
        val points = run(0, 20 * min, 12f) + run(20 * min, 10 * min, 0f) + wild + run(30 * min + 1000, 10 * min, 0f)
        assertEquals(20 * min - 1000, ParkedTail.find(points, 40 * min, 40 * min)!!.endedAt)
    }

    @Test
    fun aDriveThatNeverMovedIsLeftAlone() = assertNull(ParkedTail.find(run(0, 10 * min, 0f), 10 * min, 10 * min))

    private fun assertEquals(expected: Long, actual: Long, within: Double) =
        assertEquals(expected.toDouble(), actual.toDouble(), within)
}
