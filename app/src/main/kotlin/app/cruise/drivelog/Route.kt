package app.cruise.drivelog

import java.util.Locale
import kotlin.math.roundToInt

/** The colours of the route line, as 0xRRGGBB. */
data class RouteColors(val slow: Int, val mid: Int, val fast: Int)

object Route {
    const val EMPTY = "{\"type\":\"FeatureCollection\",\"features\":[]}"

    /** Blue when slow, light blue around 45 km/h, yellow from 65 km/h. */
    fun color(kmh: Double, c: RouteColors): Int =
        if (kmh < 45) mix(c.slow, c.mid, (kmh - 15) / 30) else mix(c.mid, c.fast, (kmh - 45) / 20)

    /**
     * The colour a route is drawn in at [speedMps]: [color], in steps of [STEP_KMH], so neighbouring
     * readings share a colour and the line changes colour in clean steps, not every few metres.
     */
    fun shade(speedMps: Float?, c: RouteColors): Int =
        color(kotlin.math.round((speedMps ?: 0f) * 3.6 / STEP_KMH) * STEP_KMH, c)

    /**
     * The used readings, each with its speed averaged over the readings up to [SMOOTH_MS] either side
     * in its stretch. GPS speed jumps about from second to second; coloured as it comes, a route
     * would flicker between colours and look dotted.
     */
    fun smoothed(points: List<TrackPoint>): List<TrackPoint> {
        val used = points.filter { it.used }
        val out = ArrayList<TrackPoint>(used.size)
        var from = 0
        while (from < used.size) {
            var to = from
            while (to + 1 < used.size && used[to + 1].segment == used[from].segment) to++
            // A window sliding over one stretch: [lo, hi) holds the readings near reading i.
            var lo = from
            var hi = from
            var sum = 0.0
            var count = 0
            for (i in from..to) {
                val t = used[i].timeMs
                while (hi <= to && used[hi].timeMs <= t + SMOOTH_MS) {
                    used[hi].speedMps?.let { sum += it; count++ }
                    hi++
                }
                while (used[lo].timeMs < t - SMOOTH_MS) {
                    used[lo].speedMps?.let { sum -= it; count-- }
                    lo++
                }
                out += used[i].copy(speedMps = if (count > 0) (sum / count).toFloat() else used[i].speedMps)
            }
            from = to + 1
        }
        return out
    }

    /** How far either side a reading's speed is averaged, for its colour. */
    const val SMOOTH_MS = 10_000L

    /** The colour steps, in km/h. */
    const val STEP_KMH = 5.0

    private fun mix(a: Int, b: Int, part: Double): Int {
        val t = part.coerceIn(0.0, 1.0)
        fun one(shift: Int): Int {
            val x = a shr shift and 0xFF
            val y = b shr shift and 0xFF
            return (x + (y - x) * t).roundToInt() shl shift
        }
        return one(16) or one(8) or one(0)
    }

    /** At most about [max] points, always keeping the ends of every stretch. */
    fun thin(points: List<TrackPoint>, max: Int): List<TrackPoint> {
        val used = points.filter { it.used }
        if (used.size <= max) return used
        val step = (used.size + max - 1) / max
        return used.filterIndexed { i, p ->
            i % step == 0 || i == used.lastIndex ||
                used[i - 1].segment != p.segment || used[i + 1].segment != p.segment
        }
    }

    /** The route as map data: lines, each in one colour, joined end to end within a stretch. */
    fun geoJson(points: List<TrackPoint>, colors: RouteColors, max: Int = 900): String {
        val p = thin(smoothed(points), max)
        if (p.size < 2) return EMPTY
        val out = StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        var i = 0
        while (i < p.lastIndex) {
            if (p[i].segment != p[i + 1].segment) {
                i++
                continue
            }
            val color = shade(p[i + 1].speedMps, colors)
            // neighbours with the same colour share one line
            var end = i + 1
            while (end < p.lastIndex && p[end + 1].segment == p[i].segment &&
                shade(p[end + 1].speedMps, colors) == color
            ) end++
            // Readings at the same spot would make a line of no length, which some phones' map
            // renderers cannot draw, so repeats are left out and lines with one point skipped.
            val coords = (i..end).map { "[" + num(p[it].lon) + "," + num(p[it].lat) + "]" }.dedupe()
            if (coords.size >= 2) {
                if (!first) out.append(',')
                first = false
                out.append("{\"type\":\"Feature\",\"properties\":{\"c\":\"").append(hex(color))
                    .append("\"},\"geometry\":{\"type\":\"LineString\",\"coordinates\":[")
                coords.joinTo(out, ",")
                out.append("]}}")
            }
            i = end
        }
        return out.append("]}").toString()
    }

    fun point(lat: Double, lon: Double, bearing: Float = 0f): String =
        "{\"type\":\"Feature\",\"properties\":{\"b\":${String.format(Locale.US, "%.1f", bearing)}}," +
            "\"geometry\":{\"type\":\"Point\",\"coordinates\":[${num(lon)},${num(lat)}]}}"

    /** A straight line in one colour, such as the newest bit of a route. */
    fun line(lat1: Double, lon1: Double, lat2: Double, lon2: Double, color: String): String {
        // A line of no length is left out, as above.
        if (num(lat1) == num(lat2) && num(lon1) == num(lon2)) return EMPTY
        return "{\"type\":\"Feature\",\"properties\":{\"c\":\"$color\"},\"geometry\":{\"type\":\"LineString\"," +
            "\"coordinates\":[[${num(lon1)},${num(lat1)}],[${num(lon2)},${num(lat2)}]]}}"
    }

    /** Without neighbours that repeat. */
    private fun List<String>.dedupe(): List<String> = filterIndexed { n, c -> n == 0 || c != this[n - 1] }

    fun hex(rgb: Int): String = String.format(Locale.US, "#%06X", rgb and 0xFFFFFF)

    private fun num(v: Double) = String.format(Locale.US, "%.6f", v)
}
