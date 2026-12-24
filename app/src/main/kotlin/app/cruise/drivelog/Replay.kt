package app.cruise.drivelog

import kotlin.math.atan2
import kotlin.math.cos

data class ReplayFrame(
    val lat: Double, val lon: Double, val bearing: Float, val speedMps: Double, val timeMs: Long, val metres: Double,
)

/** A drive as a short film. Waiting goes by ten times faster than driving, and pauses are skipped. */
class Replay(points: List<TrackPoint>, totalM: Double) {
    private val p = points.filter { it.used }
    private val at = LongArray(p.size)
    private val metres = DoubleArray(p.size)
    private val bearing = FloatArray(p.size)

    val playable = p.size >= 2

    /** How long it plays for at normal speed: a second for each minute driven, within reason. */
    val lengthMs: Long

    init {
        for (i in 1 until p.size) {
            val a = p[i - 1]
            val b = p[i]
            val gap = (b.timeMs - a.timeMs).coerceAtLeast(1)
            val joined = a.segment == b.segment
            val waiting = (b.speedMps ?: 1f) < TrackFilter.STOP_BELOW_MPS
            at[i] = at[i - 1] + if (!joined) 1 else if (waiting) maxOf(gap / 10, 1) else gap
            metres[i] = metres[i - 1] + if (joined) TrackFilter.distanceM(a.lat, a.lon, b.lat, b.lon) else 0.0
        }
        // The saved distance is the one shown everywhere else, so the film has to end on it.
        val sum = metres.lastOrNull() ?: 0.0
        if (sum > 0) for (i in metres.indices) metres[i] *= totalM / sum

        // Looks a little ahead, so that the arrow does not tremble with every reading.
        var ahead = 0
        for (i in p.indices) {
            ahead = maxOf(ahead, i)
            while (ahead < p.size - 1 && p[ahead + 1].segment == p[i].segment && far(i, ahead) < LOOK_AHEAD_M) ahead++
            bearing[i] = if (far(i, ahead) >= 3) towards(p[i], p[ahead]) else if (i > 0) bearing[i - 1] else 0f
        }
        lengthMs = ((at.lastOrNull() ?: 0L) / 60).coerceIn(12_000, 60_000)
    }

    /** [progress] runs from 0 to 1. */
    fun frame(progress: Float): ReplayFrame {
        val t = progress.coerceIn(0f, 1f).toDouble() * at.last()
        val found = at.binarySearch(t.toLong())
        val i = (if (found >= 0) found else -found - 2).coerceIn(0, p.size - 2)
        val a = p[i]
        val b = p[i + 1]
        if (a.segment != b.segment) return still(if (t < at[i + 1]) i else i + 1)
        val k = ((t - at[i]) / (at[i + 1] - at[i])).coerceIn(0.0, 1.0)
        fun mix(x: Double, y: Double) = x + (y - x) * k
        return ReplayFrame(
            mix(a.lat, b.lat), mix(a.lon, b.lon), turn(bearing[i], bearing[i + 1], k.toFloat()),
            mix((a.speedMps ?: 0f).toDouble(), (b.speedMps ?: 0f).toDouble()),
            a.timeMs + ((b.timeMs - a.timeMs) * k).toLong(), mix(metres[i], metres[i + 1]),
        )
    }

    /** Where the car was at the clock time [timeMs], as the speed chart reads it: real time, waits included. */
    fun atTime(timeMs: Long): ReplayFrame {
        val t = timeMs.coerceIn(p.first().timeMs, p.last().timeMs)
        val i = p.indexOfLast { it.timeMs <= t }.coerceIn(0, p.size - 2)
        val a = p[i]
        val b = p[i + 1]
        if (a.segment != b.segment || b.timeMs <= a.timeMs) return still(if (t < b.timeMs) i else i + 1)
        val k = (t - a.timeMs).toDouble() / (b.timeMs - a.timeMs)
        fun mix(x: Double, y: Double) = x + (y - x) * k
        return ReplayFrame(
            mix(a.lat, b.lat), mix(a.lon, b.lon), turn(bearing[i], bearing[i + 1], k.toFloat()),
            mix((a.speedMps ?: 0f).toDouble(), (b.speedMps ?: 0f).toDouble()), t, mix(metres[i], metres[i + 1]),
        )
    }

    /**
     * The route as driven up to [progress]: every reading already passed, then where the car is
     * now, so the line ends under it. Readings that did not count are left out, as on every map.
     */
    fun drivenUpTo(progress: Float): List<TrackPoint> {
        val t = progress.coerceIn(0f, 1f).toDouble() * at.last()
        val found = at.binarySearch(t.toLong())
        val i = (if (found >= 0) found else -found - 2).coerceIn(0, p.size - 1)
        val passed = p.subList(0, i + 1)
        if (i >= p.size - 1 || p[i].segment != p[i + 1].segment) return passed
        val f = frame(progress)
        // Standing on a reading, there is nothing more to draw.
        if (f.lat == p[i].lat && f.lon == p[i].lon) return passed
        return passed + p[i + 1].copy(lat = f.lat, lon = f.lon, timeMs = f.timeMs)
    }

    private fun still(i: Int) =
        ReplayFrame(p[i].lat, p[i].lon, bearing[i], (p[i].speedMps ?: 0f).toDouble(), p[i].timeMs, metres[i])

    private fun far(i: Int, j: Int) = TrackFilter.distanceM(p[i].lat, p[i].lon, p[j].lat, p[j].lon)

    private fun towards(a: TrackPoint, b: TrackPoint): Float {
        val east = (b.lon - a.lon) * cos(Math.toRadians(a.lat))
        return ((Math.toDegrees(atan2(east, b.lat - a.lat)) + 360) % 360).toFloat()
    }

    /** From one direction to another the short way round, through north if need be. */
    private fun turn(a: Float, b: Float, k: Float) = (a + ((b - a + 540) % 360 - 180) * k + 360) % 360

    private companion object {
        const val LOOK_AHEAD_M = 25.0
    }
}
