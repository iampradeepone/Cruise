package app.cruise.drivelog

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class VehicleKind(val label: String, val twoWheeler: Boolean) {
    Car("Car", false), Bike("Bike", true), Scooter("Scooter", true);

    companion object {
        /** Reads a stored kind. One this version does not know, from a newer Cruise, is shown as a car. */
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: Car
    }
}

enum class Fuel(val label: String, val unit: String) {
    Petrol("Petrol", "L"), Diesel("Diesel", "L"), Cng("CNG", "kg"), Electric("Electric", "kWh")
}

data class Parking(val lat: Double, val lon: Double, val at: Long)

data class Vehicle(
    val id: String,
    val name: String,
    val kind: VehicleKind,
    val fuel: Fuel,
    /** What the odometer showed at [odometerAt]. */
    val odometerM: Double,
    val odometerAt: Long,
    /** When its picture was chosen, or 0 without one. */
    val photoAt: Long = 0,
    val parking: Parking? = null,
)

data class FillUp(
    val id: String,
    val vehicleId: String,
    val at: Long,
    val odometerM: Double,
    val amount: Double,
    val paid: Double,
    /** Filled to the brim. Mileage can only be worked out between two of these. */
    val full: Boolean,
)

data class Reminder(
    val id: String,
    val vehicleId: String,
    val title: String,
    val dueDay: Long?,
    val dueM: Double?,
    val repeatMonths: Int?,
    val repeatM: Double?,
    /** The last stage a notification was shown for, so nobody is told the same thing daily. */
    val told: Int = 0,
)

data class GarageData(
    val vehicles: List<Vehicle> = emptyList(),
    val fills: List<FillUp> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
) {
    fun inUse(chosen: String?): Vehicle? = vehicles.firstOrNull { it.id == chosen } ?: vehicles.firstOrNull()
}

/** [metresPerUnit] is distance on one litre, kg or kWh. */
data class Economy(val metresPerUnit: Double, val costPerMetre: Double)

enum class Stage { Later, Soon, Due }

data class Status(val stage: Stage, val days: Long?, val metres: Double?)

object Garage {
    const val SOON_DAYS = 14L
    const val SOON_M = 500_000.0

    /** The latest reading typed in, plus everything recorded with this vehicle since. */
    fun odometer(v: Vehicle, fills: List<FillUp>, drives: List<Drive>): Double {
        val fill = fills.filter { it.vehicleId == v.id }.maxByOrNull { it.at }
        val (reading, at) = if (fill != null && fill.at > v.odometerAt) fill.odometerM to fill.at else v.odometerM to v.odometerAt
        return reading + drives.filter { it.vehicleId == v.id && it.startedAt >= at }.sumOf { it.totals.distanceM }
    }

    /** From the first full tank to the last. Null until there are two. */
    fun economy(fills: List<FillUp>): Economy? {
        val f = fills.sortedBy { it.odometerM }
        val first = f.indexOfFirst { it.full }
        val last = f.indexOfLast { it.full }
        return if (first < 0 || last <= first) null else between(f, first, last)
    }

    /** Economy of each tank, by the fill-up that ended it. */
    fun tanks(fills: List<FillUp>): Map<String, Economy> {
        val f = fills.sortedBy { it.odometerM }
        val full = f.indices.filter { f[it].full }
        return full.zipWithNext().mapNotNull { (a, b) -> between(f, a, b)?.let { f[b].id to it } }.toMap()
    }

    /** The first fill only marks the start: what went in then was burnt before it. */
    private fun between(f: List<FillUp>, first: Int, last: Int): Economy? {
        val far = f[last].odometerM - f[first].odometerM
        val used = f.subList(first + 1, last + 1)
        val amount = used.sumOf { it.amount }
        return if (far <= 0 || amount <= 0) null else Economy(far / amount, used.sumOf { it.paid } / far)
    }

    /** Why a new odometer reading cannot be right, or null if it can. */
    fun problem(odometerM: Double, at: Long, v: Vehicle, fills: List<FillUp>, units: Units): String? {
        val readings = fills.map { it.at to it.odometerM } + (v.odometerAt to v.odometerM)
        val before = readings.filter { it.first <= at }.maxOfOrNull { it.second }
        val after = readings.filter { it.first > at }.minOfOrNull { it.second }
        // Half a unit of room, because readings are typed as whole numbers.
        val room = units.metres / 2
        return when {
            before != null && odometerM < before - room -> "Earlier reading was ${whole(before, units)}. Enter a higher number."
            after != null && odometerM > after + room -> "Later reading was ${whole(after, units)}. Enter a lower number."
            else -> null
        }
    }

    fun status(r: Reminder, odometerM: Double, today: LocalDate): Status {
        val days = r.dueDay?.let { ChronoUnit.DAYS.between(today, LocalDate.ofEpochDay(it)) }
        val metres = r.dueM?.let { it - odometerM }
        val stage = when {
            days != null && days <= 0 || metres != null && metres <= 0 -> Stage.Due
            days != null && days <= SOON_DAYS || metres != null && metres <= SOON_M -> Stage.Soon
            else -> Stage.Later
        }
        return Status(stage, days, metres)
    }

    /** The next one after this is done, or null if it does not repeat. */
    fun next(r: Reminder, odometerM: Double, today: LocalDate): Reminder? {
        if (r.repeatMonths == null && r.repeatM == null) return null
        return r.copy(
            dueDay = r.repeatMonths?.let { months ->
                // Papers run from their expiry date, not from the day they were renewed early.
                val from = r.dueDay?.let(LocalDate::ofEpochDay)?.takeIf { it.isAfter(today) } ?: today
                from.plusMonths(months.toLong()).toEpochDay()
            },
            dueM = r.repeatM?.let { odometerM + it },
            told = 0,
        )
    }

    fun text(s: Status, units: Units): String {
        val parts = buildList {
            s.days?.let {
                add(
                    when {
                        it < -1 -> "${-it} days overdue"
                        it == -1L -> "1 day overdue"
                        it == 0L -> "due today"
                        it == 1L -> "due tomorrow"
                        it < 60 -> "in $it days"
                        else -> "in ${(it / 30.4).roundToInt()} months"
                    }
                )
            }
            s.metres?.let { add(if (it <= 0) "${whole(-it, units)} overdue" else "in ${whole(it, units)}") }
        }
        return parts.joinToString(" or ").replaceFirstChar { it.uppercase() }
    }

    /** Soonest first. */
    fun order(all: List<Reminder>, odometerM: Double, today: LocalDate): List<Reminder> = all.sortedBy { r ->
        val s = status(r, odometerM, today)
        // 40 km a day is only used to compare a distance with a date.
        minOf(s.days?.toDouble() ?: Double.MAX_VALUE, s.metres?.let { it / 40_000 } ?: Double.MAX_VALUE)
    }

    /** 12,480 km */
    fun whole(metres: Double, u: Units) = String.format(Locale.US, "%,d %s", (metres / u.metres).roundToLong(), u.label)

    fun perUnit(e: Economy, u: Units) = String.format(Locale.US, "%.1f", e.metresPerUnit / u.metres)

    fun money(v: Double, symbol: String): String =
        symbol + if (v >= 100) String.format(Locale.US, "%,d", v.roundToLong()) else String.format(Locale.US, "%.2f", v)

    /** Reads what people type: 12480, 12,480, 1,24,800, 42.5 or 42,5. */
    fun number(text: String): Double? {
        val s = text.trim().replace(" ", "")
        val plain = when {
            '.' in s -> s.replace(",", "")
            Regex("""\d{1,3}(,\d{2,3})*,\d{3}""").matches(s) -> s.replace(",", "")
            else -> s.replace(',', '.')
        }
        return plain.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    }

    /** The part of a picture that is not see-through, as left, top, right, bottom. Null if it is empty. */
    fun visible(alpha: (x: Int, y: Int) -> Int, w: Int, h: Int): IntArray? {
        fun row(y: Int) = (0 until w).any { alpha(it, y) > FAINT }
        val top = (0 until h).firstOrNull(::row) ?: return null
        val bottom = (h - 1 downTo top).first(::row)
        fun column(x: Int) = (top..bottom).any { alpha(x, it) > FAINT }
        val left = (0 until w).first(::column)
        val right = (w - 1 downTo left).first(::column)
        return intArrayOf(left, top, right + 1, bottom + 1)
    }

    /** Below this a pixel is taken as see-through, which also drops faint soft edges. */
    const val FAINT = 24
}
