package app.cruise.drivelog

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class Period(val label: String) { Week("Week"), Month("Month"), Year("Year") }

data class Bar(val label: String, val spoken: String, val metres: Double)

data class Report(
    val title: String,
    val bars: List<Bar>,
    val current: Int,
    val metres: Double,
    val drives: Int,
    val activeMs: Long,
    val longestM: Double,
    val topMps: Double,
)

data class Stop(val atMs: Long, val lengthMs: Long)

data class DriveGroup(val title: String, val metres: Double, val drives: List<Drive>)

object Insights {
    fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun within(all: List<Drive>, period: Period, today: LocalDate, zone: ZoneId): List<Drive> = all.filter {
        val d = dateOf(it.startedAt, zone)
        when (period) {
            Period.Week -> weekStart(d) == weekStart(today)
            Period.Month -> YearMonth.from(d) == YearMonth.from(today)
            Period.Year -> d.year == today.year
        }
    }

    fun report(all: List<Drive>, period: Period, today: LocalDate, zone: ZoneId): Report {
        val dated = all.map { dateOf(it.startedAt, zone) to it }
        val monday = weekStart(today)
        val inside = dated.filter { (d, _) ->
            when (period) {
                Period.Week -> !d.isBefore(monday) && d.isBefore(monday.plusWeeks(1))
                Period.Month -> YearMonth.from(d) == YearMonth.from(today)
                Period.Year -> d.year == today.year
            }
        }
        fun sum(match: (LocalDate) -> Boolean) = inside.filter { match(it.first) }.sumOf { it.second.totals.distanceM }

        val bars = when (period) {
            Period.Week -> (0L..6L).map { n ->
                val d = monday.plusDays(n)
                Bar(d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), full(d), sum { it == d })
            }
            Period.Month -> {
                val end = today.lengthOfMonth()
                listOf(1..7, 8..14, 15..21, 22..end).map { r ->
                    Bar("${r.first}–${r.last}", "${r.first} to ${r.last}", sum { it.dayOfMonth in r })
                }
            }
            Period.Year -> (1..12).map { m ->
                val month = java.time.Month.of(m)
                Bar(
                    month.getDisplayName(TextStyle.NARROW, Locale.ENGLISH),
                    month.getDisplayName(TextStyle.FULL, Locale.ENGLISH),
                    sum { it.monthValue == m },
                )
            }
        }
        val drives = inside.map { it.second }
        return Report(
            title = when (period) {
                Period.Week -> "This week"
                Period.Month -> monthName(today)
                Period.Year -> today.year.toString()
            },
            bars = bars,
            current = when (period) {
                Period.Week -> today.dayOfWeek.value - 1
                Period.Month -> minOf((today.dayOfMonth - 1) / 7, 3)
                Period.Year -> today.monthValue - 1
            },
            metres = drives.sumOf { it.totals.distanceM },
            drives = drives.size,
            activeMs = drives.sumOf { it.activeMs },
            longestM = drives.maxOfOrNull { it.totals.distanceM } ?: 0.0,
            topMps = drives.maxOfOrNull { it.totals.maxSpeedMps } ?: 0.0,
        )
    }

    /**
     * This period against the one before it, up to the same point, so a week, month or year that has only
     * just begun is not compared with a whole one. Null when the one before has nothing to compare with.
     */
    fun difference(all: List<Drive>, period: Period, today: LocalDate, zone: ZoneId): Double? {
        if (period == Period.Month) return monthDifference(all, today, zone)
        val start = if (period == Period.Week) weekStart(today) else today.withDayOfYear(1)
        val back: (LocalDate) -> LocalDate = if (period == Period.Week) { d -> d.minusWeeks(1) } else { d -> d.minusYears(1) }
        fun total(from: LocalDate, to: LocalDate) = all.filter {
            val d = dateOf(it.startedAt, zone)
            !d.isBefore(from) && !d.isAfter(to)
        }.sumOf { it.totals.distanceM }
        val then = total(back(start), back(today))
        return if (then <= 0.0) null else total(start, today) - then
    }

    /** How many drives started in each hour of each day of the week: [Monday is 0][hour]. */
    fun whenDriven(drives: List<Drive>, zone: ZoneId): List<IntArray> {
        val grid = List(7) { IntArray(24) }
        for (d in drives) {
            val at = java.time.Instant.ofEpochMilli(d.startedAt).atZone(zone)
            grid[at.dayOfWeek.value - 1][at.hour]++
        }
        return grid
    }

    /** The day and hour when most drives start, or null with none. The earliest wins a tie. */
    fun busiest(grid: List<IntArray>): Pair<DayOfWeek, Int>? {
        var best: Pair<DayOfWeek, Int>? = null
        var most = 0
        for (day in 0 until 7) for (hour in 0 until 24) if (grid[day][hour] > most) {
            most = grid[day][hour]
            best = DayOfWeek.of(day + 1) to hour
        }
        return best
    }

    /** Distance by [key], the most first. */
    fun <K> shares(drives: List<Drive>, key: (Drive) -> K): List<Pair<K, Double>> =
        drives.groupBy(key).map { (k, v) -> k to v.sumOf { it.totals.distanceM } }.filter { it.second > 0 }.sortedByDescending { it.second }

    /**
     * This month against last month up to the same day, so a month that has only just begun
     * is not compared with a whole one. Null when last month has nothing to compare with.
     */
    fun monthDifference(all: List<Drive>, today: LocalDate, zone: ZoneId): Double? {
        val before = today.minusMonths(1)
        val upTo = if (today.dayOfMonth == today.lengthOfMonth()) before.lengthOfMonth() else before.dayOfMonth
        fun total(m: YearMonth, day: Int) = all.filter {
            val d = dateOf(it.startedAt, zone)
            YearMonth.from(d) == m && d.dayOfMonth <= day
        }.sumOf { it.totals.distanceM }
        val then = total(YearMonth.from(before), upTo)
        return if (then <= 0.0) null else total(YearMonth.from(today), today.dayOfMonth) - then
    }

    /** Metres driven on each day of [month], by day of the month. Days with no drive are left out. */
    fun byDay(all: List<Drive>, month: YearMonth, zone: ZoneId): Map<Int, Double> =
        all.map { dateOf(it.startedAt, zone) to it.totals.distanceM }
            .filter { YearMonth.from(it.first) == month }
            .groupBy({ it.first.dayOfMonth }, { it.second })
            .mapValues { it.value.sum() }

    /**
     * How brightly a day shows on the calendar: 0 with no driving, then 1 to 4 as it nears the month's longest day.
     * On a square-root scale, so one long trip does not leave every ordinary day at the faintest level.
     */
    fun heat(metres: Double, most: Double): Int =
        if (metres <= 0 || most <= 0) 0 else Math.ceil(4 * Math.sqrt(metres / most)).toInt().coerceIn(1, 4)

    fun byWeek(all: List<Drive>, today: LocalDate, zone: ZoneId): List<DriveGroup> {
        val monday = weekStart(today)
        return all.sortedByDescending { it.startedAt }
            .groupBy { weekStart(dateOf(it.startedAt, zone)) }
            .map { (start, drives) ->
                val title = when (start) {
                    monday -> "This week"
                    monday.minusWeeks(1) -> "Last week"
                    else -> "Week of " + start.format(
                        DateTimeFormatter.ofPattern(if (start.year == today.year) "d MMMM" else "d MMMM yyyy", Locale.ENGLISH)
                    )
                }
                DriveGroup(title, drives.sumOf { it.totals.distanceM }, drives)
            }
    }

    /** Places where the car stood still for at least [minMs]. Pauses are not stops. */
    fun stops(points: List<TrackPoint>, minMs: Long = 60_000): List<Stop> {
        val out = mutableListOf<Stop>()
        var since: TrackPoint? = null
        var last: TrackPoint? = null
        fun close(at: Long) {
            since?.let { if (at - it.timeMs >= minMs) out += Stop(it.timeMs, at - it.timeMs) }
            since = null
        }
        for (p in points) {
            if (!p.used) continue
            val before = last
            if (before != null && before.segment != p.segment) close(before.timeMs)
            val v = p.speedMps?.toDouble() ?: 0.0
            if (since == null) {
                if (v < TrackFilter.STOP_BELOW_MPS) since = p
            } else if (v >= TrackFilter.START_ABOVE_MPS) close(p.timeMs)
            last = p
        }
        last?.let { close(it.timeMs) }
        return out
    }

    /**
     * Speed over the drive in at most [count] steps, each the average of its stretch of time.
     * Speeds are smoothed first, as on the map, so GPS jitter doesn't draw a zigzag.
     */
    fun speedSeries(points: List<TrackPoint>, count: Int = 160): List<Double> {
        val p = Route.smoothed(points).filter { it.speedMps != null }
        if (p.size < 2) return emptyList()
        val start = p.first().timeMs
        val span = (p.last().timeMs - start).coerceAtLeast(1)
        val n = minOf(count, p.size)
        val sum = DoubleArray(n)
        val hits = IntArray(n)
        p.forEach {
            val i = ((it.timeMs - start) * n / (span + 1)).toInt().coerceIn(0, n - 1)
            sum[i] += it.speedMps!!.toDouble()
            hits[i]++
        }
        var held = 0.0
        return List(n) { i ->
            if (hits[i] > 0) held = sum[i] / hits[i]
            held
        }
    }

    fun monthName(d: LocalDate): String = d.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    private fun full(d: LocalDate) = d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
}
