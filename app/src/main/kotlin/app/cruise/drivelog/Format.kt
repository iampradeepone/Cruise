package app.cruise.drivelog

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Units(val label: String, val speed: String, val spoken: String, val metres: Double) {
    Km("km", "km/h", "kilometres", 1000.0),
    Miles("mi", "mph", "miles", 1609.344),
}

/** 18.4, or 642 once there is no room for the decimal. */
fun distance(metres: Double, u: Units, short: Boolean = false): String {
    val v = metres / u.metres
    return if (short && v >= 99.95) String.format(Locale.US, "%,d", Math.round(v))
    else String.format(Locale.US, "%,.1f", v)
}

fun speed(mps: Double, u: Units): String = Math.round(mps * 3600 / u.metres).toString()

/** 32:10, or 1:02:45 once past an hour. */
fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/** 32 min, or 17 h 50 min. */
fun duration(ms: Long): String {
    val m = Math.round(ms / 60_000.0)
    return when {
        m < 60 -> "$m min"
        m % 60 == 0L -> "${m / 60} h"
        else -> "${m / 60} h ${m % 60} min"
    }
}

/** [duration] for the screen: each number held to its unit, so a line never ends between "6 h" or "1 min". */
fun shownDuration(ms: Long): String = duration(ms).replace(" h", "\u00A0h").replace(" min", "\u00A0min")

fun dateOf(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

/** Fri 25 Dec, or 25 Dec when [short]; Today and Yesterday by name; the year once it isn't this one. */
fun day(ms: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault(), short: Boolean = false): String {
    val date = dateOf(ms, zone)
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(
            DateTimeFormatter.ofPattern(if (date.year != today.year) "d MMM yyyy" else if (short) "d MMM" else "EEE d MMM", Locale.ENGLISH)
        )
    }
}

fun longDate(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    dateOf(ms, zone).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))

fun time(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
        .uppercase(Locale.ENGLISH)

/** What a drive is called until you rename it. */
fun defaultName(startedAt: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    when (Instant.ofEpochMilli(startedAt).atZone(zone).hour) {
        in 5..11 -> "Morning drive"
        in 12..16 -> "Afternoon drive"
        in 17..20 -> "Evening drive"
        else -> "Night drive"
    }
