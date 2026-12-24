package app.cruise.drivelog

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToLong

enum class LogSpan(val label: String) { Month("This month"), LastMonth("Last month"), Year("This year"), All("All") }

/** What goes in a report. */
object Logbook {
    /** Oldest first. A null [tag] or [vehicleId] means any. */
    fun pick(all: List<Drive>, span: LogSpan, tag: String?, vehicleId: String?, today: LocalDate, zone: ZoneId): List<Drive> {
        val month = YearMonth.from(today)
        return all.filter { d ->
            val date = dateOf(d.startedAt, zone)
            val inside = when (span) {
                LogSpan.Month -> YearMonth.from(date) == month
                LogSpan.LastMonth -> YearMonth.from(date) == month.minusMonths(1)
                LogSpan.Year -> date.year == today.year
                LogSpan.All -> true
            }
            inside && (tag == null || d.tag == tag) && (vehicleId == null || d.vehicleId == vehicleId)
        }.sortedBy { it.startedAt }
    }

    fun title(span: LogSpan, picked: List<Drive>, today: LocalDate, zone: ZoneId): String = when (span) {
        LogSpan.Month -> monthOf(today)
        LogSpan.LastMonth -> monthOf(today.minusMonths(1))
        LogSpan.Year -> today.year.toString()
        LogSpan.All -> if (picked.isEmpty()) "All drives"
        else "${longDate(picked.first().startedAt, zone)} to ${longDate(picked.last().startedAt, zone)}"
    }

    /** One drive as it is printed, to one decimal place. */
    fun length(d: Drive, u: Units): Double = (d.totals.distanceM / u.metres * 10).roundToLong() / 10.0

    /** Adds up the printed figures, so that anyone checking the page by hand gets the same total. */
    fun total(picked: List<Drive>, u: Units): Double = picked.sumOf { (length(it, u) * 10).roundToLong() } / 10.0

    /** How many rows go on each page. The first has room for fewer, and there is always one page. */
    fun pages(rows: Int, first: Int, rest: Int): List<IntRange> {
        if (rows <= first) return listOf(0 until rows)
        return listOf(0 until first) + (first until rows step rest).map { it until minOf(it + rest, rows) }
    }

    /** Kilometres for each tag, most first, as printed. Drives without a tag come under null. */
    fun byTag(picked: List<Drive>, u: Units): List<Pair<String?, Double>> =
        picked.groupBy { it.tag }.map { (t, ds) -> t to total(ds, u) }.sortedWith(compareByDescending<Pair<String?, Double>> { it.second }.thenBy { it.first ?: "\uFFFF" })

    /** The same colour for a tag on the screen and on paper. The usual tags always keep theirs. */
    fun tagColor(tag: String?, order: List<String?>): Int {
        if (tag == null) return NO_TAG
        val known = Tags.usual + order.filterNotNull().filter { it !in Tags.usual }.sorted()
        return TAG_COLORS[known.indexOf(tag).coerceAtLeast(0) % TAG_COLORS.size]
    }

    val TAG_COLORS = listOf(0xFF2F6FD0.toInt(), 0xFF7A4FD0.toInt(), 0xFF1E8A5A.toInt(), 0xFFB8580A.toInt(), 0xFF14171A.toInt(), 0xFFC2185B.toInt())
    val NO_TAG = 0xFF9AA5AB.toInt()

    /** Saved places the drives started or ended at, with how many drives touched each, busiest first. */
    fun places(picked: List<Drive>): List<Pair<String, Int>> =
        picked.flatMap { listOfNotNull(it.from?.name, it.to?.name).distinct() }
            .groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }

    /** The days a span covers, for its chart. All runs from the first drive to the last. */
    fun range(span: LogSpan, picked: List<Drive>, today: LocalDate, zone: ZoneId): ClosedRange<LocalDate> = when (span) {
        LogSpan.Month -> YearMonth.from(today).let { it.atDay(1)..it.atEndOfMonth() }
        LogSpan.LastMonth -> YearMonth.from(today).minusMonths(1).let { it.atDay(1)..it.atEndOfMonth() }
        LogSpan.Year -> LocalDate.of(today.year, 1, 1)..LocalDate.of(today.year, 12, 31)
        LogSpan.All -> if (picked.isEmpty()) today..today else dateOf(picked.first().startedAt, zone)..dateOf(picked.last().startedAt, zone)
    }

    class Bucket(val label: String, val value: Double)

    /** Distance for each day of up to two months, otherwise for each month, or each year past three. */
    fun buckets(picked: List<Drive>, u: Units, days: ClosedRange<LocalDate>, zone: ZoneId): Pair<String, List<Bucket>> {
        val start = days.start
        val count = java.time.temporal.ChronoUnit.DAYS.between(start, days.endInclusive) + 1
        val months = java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(days.endInclusive)) + 1
        fun sum(keyOf: (LocalDate) -> Long, n: Long, label: (Long) -> String): List<Bucket> {
            val by = picked.groupBy { keyOf(dateOf(it.startedAt, zone)) }
            return (0 until n).map { i -> Bucket(label(i), by[i]?.let { total(it, u) } ?: 0.0) }
        }
        return when {
            count <= 62 -> "day" to sum({ java.time.temporal.ChronoUnit.DAYS.between(start, it) }, count) { start.plusDays(it).dayOfMonth.toString() }
            months <= 36 -> "month" to sum({ java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(it)) }, months) {
                YearMonth.from(start).plusMonths(it).month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)
            }
            else -> "year" to sum({ (it.year - start.year).toLong() }, (days.endInclusive.year - start.year + 1).toLong()) { (start.year + it).toString() }
        }
    }

    /**
     * What the odometer showed at [at]: the last reading typed in before it plus what was recorded
     * since, or with none before it, the first one after less what was recorded in between.
     */
    fun odometerAt(v: Vehicle, fills: List<FillUp>, drives: List<Drive>, at: Long): Double {
        val readings = fills.filter { it.vehicleId == v.id }.map { it.at to it.odometerM } + (v.odometerAt to v.odometerM)
        val mine = drives.filter { it.vehicleId == v.id }
        val before = readings.filter { it.first <= at }.maxByOrNull { it.first }
        if (before != null) return before.second + mine.filter { it.startedAt >= before.first && it.startedAt < at }.sumOf { it.totals.distanceM }
        val after = readings.minBy { it.first }
        return after.second - mine.filter { it.startedAt >= at && it.startedAt < after.first }.sumOf { it.totals.distanceM }
    }

    private fun monthOf(d: LocalDate) = "${Insights.monthName(d)} ${d.year}"
}
