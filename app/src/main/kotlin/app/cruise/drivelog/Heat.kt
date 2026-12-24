package app.cruise.drivelog

import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.tan

/** One stretch of road. [level] runs from 0 (driven once) to 4 (driven most). */
data class HeatLine(val level: Int, val points: List<Spot>)

/**
 * Every road driven, and how many drives used it.
 *
 * GPS never draws the same road twice in exactly the same place, so the ground is divided into
 * squares of about 25 metres. Drives that pass through the same or a neighbouring square used
 * the same road. Each square remembers the average position, which also smooths the line.
 */
class Heat {
    private class Cell {
        var lat = 0.0
        var lon = 0.0
        var hits = 0
        var drives = IntArray(2)
        var count = 0
        var lastStep = 0

        fun visit(drive: Int, p: Spot) {
            lat += p.lat
            lon += p.lon
            hits++
            if (count == 0 || drives[count - 1] != drive) {
                if (count == drives.size) drives = drives.copyOf(count * 2)
                drives[count++] = drive
            }
        }
    }

    private val cells = HashMap<Long, Cell>()
    private val edges = HashSet<Pair<Long, Long>>()
    private var drives = 0

    /** Length of all different roads, each counted once however often it was driven. */
    var roadM = 0.0
        private set

    /** Adds a drive and returns how much of it was on roads not driven before. */
    fun add(points: List<TrackPoint>): Double {
        val drive = drives++
        var fresh = 0.0
        var step = 0
        var from: Long? = null
        var before: TrackPoint? = null
        for (p in points) {
            if (!p.used) continue
            val b = before
            before = p
            val length = if (b != null && b.segment == p.segment) TrackFilter.distanceM(b.lat, b.lon, p.lat, p.lon) else -1.0
            if (b == null || length < 0 || length > MAX_GAP_M) {
                // A pause, or a tunnel: the road between is not known, so no line is drawn.
                from = visit(drive, ++step, Spot(p.lat, p.lon))
                continue
            }
            if (length < 1) continue
            val parts = max(1, ceil(length / STEP_M).toInt())
            for (i in 1..parts) {
                val t = i.toDouble() / parts
                val place = Spot(b.lat + (p.lat - b.lat) * t, b.lon + (p.lon - b.lon) * t)
                val key = key(place)
                step++
                if (!known(key, drive, step)) fresh += length / parts
                visit(drive, step, place)
                val f = from
                if (f != null && f != key) edges.add(if (f < key) f to key else key to f)
                from = key
            }
        }
        roadM += fresh
        return fresh
    }

    /** The roads as lines, least driven first, so that the busiest are drawn on top. */
    fun lines(): List<HeatLine> {
        val seen = HashMap<Long, Int>(cells.size * 2)
        cells.keys.forEach { seen[it] = around(it) }
        val byLevel = edges.groupBy { (a, b) -> level(minOf(seen.getValue(a), seen.getValue(b))) }
        return byLevel.toSortedMap().flatMap { (level, list) -> join(list).map { HeatLine(level, it) } }
    }

    private fun visit(drive: Int, step: Int, p: Spot): Long {
        val key = key(p)
        val cell = cells.getOrPut(key) { Cell() }
        cell.visit(drive, p)
        cell.lastStep = step
        return key
    }

    /** Whether an earlier drive, or an earlier part of this one, was already here. */
    private fun known(key: Long, drive: Int, step: Int): Boolean {
        neighbours(key) { c ->
            if (c.drives[0] != drive || step - c.lastStep > RECENT_STEPS) return true
        }
        return false
    }

    /** How many different drives passed through this square or one touching it. */
    private fun around(key: Long): Int {
        var most = 0
        val all = HashSet<Int>()
        neighbours(key) { c ->
            most = max(most, c.count)
            for (i in 0 until c.count) all.add(c.drives[i])
        }
        return max(most, all.size)
    }

    private inline fun neighbours(key: Long, each: (Cell) -> Unit) {
        val x = (key shr 32).toInt()
        val y = key.toInt()
        for (dx in -1..1) for (dy in -1..1) cells[pack(x + dx, y + dy)]?.let(each)
    }

    /** Joins short edges end to end, which makes the map data much smaller. */
    private fun join(list: List<Pair<Long, Long>>): List<List<Spot>> {
        val next = HashMap<Long, ArrayList<Long>>()
        list.forEach { (a, b) ->
            next.getOrPut(a) { ArrayList(2) }.add(b)
            next.getOrPut(b) { ArrayList(2) }.add(a)
        }
        val out = ArrayList<List<Spot>>()
        // Ends and junctions first, then whatever loops are left.
        val starts = next.keys.sortedBy { if (next.getValue(it).size == 2) 1 else 0 }
        for (start in starts) {
            while (next.getValue(start).isNotEmpty()) {
                val line = arrayListOf(place(start))
                var at = start
                while (true) {
                    val ways = next.getValue(at)
                    if (ways.isEmpty()) break
                    val to = ways.removeAt(ways.lastIndex)
                    next.getValue(to).remove(at)
                    line.add(place(to))
                    at = to
                }
                out.add(line)
            }
        }
        return out
    }

    private fun place(key: Long): Spot {
        val c = cells.getValue(key)
        return Spot(c.lat / c.hits, c.lon / c.hits)
    }

    companion object {
        private const val CELL_M = 26.0
        private const val STEP_M = 13.0
        private const val MAX_GAP_M = 300.0
        /** Steps back that still belong to the bit of road being driven right now. */
        private const val RECENT_STEPS = 12
        private const val EARTH_M = 6_378_137.0

        /** From how many drives each level begins. */
        val LEVELS = listOf(1, 2, 5, 10, 25)

        fun level(drives: Int): Int = LEVELS.indexOfLast { drives >= it }.coerceAtLeast(0)

        private fun key(p: Spot): Long = pack(
            floor(Math.toRadians(p.lon) * EARTH_M / CELL_M).toInt(),
            floor(ln(tan(PI / 4 + Math.toRadians(p.lat.coerceIn(-85.0, 85.0)) / 2)) * EARTH_M / CELL_M).toInt(),
        )

        private fun pack(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)

        /** Map data with a colour [c] and width [w] on every line. */
        fun geoJson(lines: List<HeatLine>, colors: List<Int>): String {
            val out = StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[")
            lines.groupBy { it.level }.toSortedMap().entries.forEachIndexed { n, (level, group) ->
                if (n > 0) out.append(',')
                out.append("{\"type\":\"Feature\",\"properties\":{\"c\":\"").append(Route.hex(colors[level]))
                    .append("\",\"w\":").append(String.format(Locale.US, "%.1f", 2.4 + level * 0.9))
                    .append("},\"geometry\":{\"type\":\"MultiLineString\",\"coordinates\":[")
                group.forEachIndexed { i, line ->
                    if (i > 0) out.append(',')
                    out.append('[')
                    line.points.forEachIndexed { k, p ->
                        if (k > 0) out.append(',')
                        out.append(String.format(Locale.US, "[%.5f,%.5f]", p.lon, p.lat))
                    }
                    out.append(']')
                }
                out.append("]}}")
            }
            return out.append("]}").toString()
        }
    }
}
