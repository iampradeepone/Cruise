package app.cruise.drivelog

import java.time.Instant
import java.util.Locale

/** One stored GPS reading. [segment] goes up by one each time a drive is paused and resumed. */
data class TrackPoint(
    val timeMs: Long,
    val lat: Double,
    val lon: Double,
    val altitudeM: Double?,
    val speedMps: Float?,
    val accuracyM: Float,
    val segment: Int,
    val used: Boolean,
)

object Export {
    /** The route, for map and fitness apps. Only readings that counted are included. */
    fun gpx(name: String, points: List<TrackPoint>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"Cruise\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("<trk><name>").append(escape(name)).append("</name>\n")
        points.filter { it.used }.groupBy { it.segment }.toSortedMap().values.forEach { segment ->
            append("<trkseg>\n")
            segment.forEach { p ->
                append("<trkpt lat=\"").append(num(p.lat, 7)).append("\" lon=\"").append(num(p.lon, 7)).append("\">")
                p.altitudeM?.let { append("<ele>").append(num(it, 1)).append("</ele>") }
                append("<time>").append(Instant.ofEpochMilli(p.timeMs)).append("</time></trkpt>\n")
            }
            append("</trkseg>\n")
        }
        append("</trk></gpx>\n")
    }

    /** Every reading, including the ones that were ignored, for checking accuracy. */
    fun csv(points: List<TrackPoint>): String = buildString {
        append("time,latitude,longitude,altitude_m,speed_kmh,accuracy_m,segment,used\n")
        points.forEach { p ->
            append(Instant.ofEpochMilli(p.timeMs)).append(',')
            append(num(p.lat, 7)).append(',').append(num(p.lon, 7)).append(',')
            append(p.altitudeM?.let { num(it, 1) } ?: "").append(',')
            append(p.speedMps?.let { num(it * 3.6, 1) } ?: "").append(',')
            append(num(p.accuracyM.toDouble(), 1)).append(',')
            append(p.segment).append(',').append(if (p.used) 1 else 0).append('\n')
        }
    }

    /** One line per drive. */
    fun list(drives: List<Drive>): String = buildString {
        append("name,started,ended,distance_km,total_minutes,moving_minutes,average_kmh,top_kmh,tag\n")
        drives.forEach { d ->
            append('"').append(cell(d.name)).append("\",")
            append(Instant.ofEpochMilli(d.startedAt)).append(',')
            append(d.endedAt?.let { Instant.ofEpochMilli(it).toString() } ?: "").append(',')
            append(num(d.totals.distanceM / 1000, 2)).append(',')
            append(num(d.activeMs / 60_000.0, 1)).append(',').append(num(d.totals.movingMs / 60_000.0, 1)).append(',')
            append(num(d.averageMps * 3.6, 1)).append(',').append(num(d.totals.maxSpeedMps * 3.6, 1)).append(',')
            append('"').append(cell(d.tag ?: "")).append("\"\n")
        }
    }

    /** Quotes doubled, and no leading sign that a spreadsheet would run as a formula. */
    private fun cell(s: String) = s.replace("\"", "\"\"").let { if (it.firstOrNull() in listOf('=', '+', '-', '@')) "'$it" else it }

    // Locale.US keeps the decimal point a point in every language
    private fun num(v: Double, places: Int) = String.format(Locale.US, "%.${places}f", v)

    private fun escape(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
