package app.cruise.drivelog

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withClip
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * An A4 report of drives, made on the phone: the figures, then what was asked for of a map of
 * every drive, distance by tag and by day, then the list, fuel and odometer, and lines to sign.
 */
object ReportPdf {
    private const val W = 595
    private const val H = 842
    private const val LEFT = 40f
    private const val RIGHT = 555f
    private const val ROW = 21f
    private const val REST_TOP = 74f
    private const val BOTTOM = 786f
    private const val DARK = 0xFF14171A.toInt()
    private const val GREY = 0xFF505C64.toInt()
    private const val LINE = 0xFFDDE3E5.toInt()
    private const val YELLOW = 0xFFFFC629.toInt()
    private const val PANEL = 0xFFF4F6F5.toInt()
    private const val ROAD = 0xFFE4E8E6.toInt()

    fun number(v: Double): String = String.format(Locale.US, "%,.1f", v)

    /** To the last paisa or cent, because it is a claim. */
    fun claim(total: Double, rate: Double, currency: String): String = currency + String.format(Locale.US, "%,.2f", total * rate)

    class Fuel(val fills: Int, val paid: Double, val mileage: String?)

    class Odometer(val fromAt: Long, val from: Double, val toAt: Long, val to: Double)

    /** The parts beyond the list. A null part is left out. */
    class Extras(
        val routes: Map<Long, List<TrackPoint>>? = null,
        val places: List<Place> = emptyList(),
        val chart: Pair<String, List<Logbook.Bucket>>? = null,
        val fuel: Fuel? = null,
        val odometer: Odometer? = null,
        val sign: Boolean = false,
    )

    fun make(
        context: Context, drives: List<Drive>, about: String, units: Units, rate: Double?, currency: String, showTags: Boolean,
        extras: Extras = Extras(),
    ): OutFile {
        val bold = ResourcesCompat.getFont(context, R.font.overpass_bold)
        val plain = ResourcesCompat.getFont(context, R.font.overpass_regular)
        val figure = ResourcesCompat.getFont(context, R.font.barlow_condensed_bold)
        val zone = ZoneId.systemDefault()
        val oneYear = drives.map { dateOf(it.startedAt, zone).year }.distinct().size <= 1
        val date = DateTimeFormatter.ofPattern(if (oneYear) "EEE d MMM" else "d MMM yyyy", Locale.ENGLISH)
        val total = Logbook.total(drives, units)
        val tags = Logbook.byTag(drives, units)
        val order = tags.map { it.first }
        val tagged = tags.any { it.first != null }
        val made = "Made with Cruise from GPS on ${longDate(System.currentTimeMillis())}. Distances add up as printed."

        /** Lays the report out, onto [doc] or, without one, only to count its pages. */
        fun lay(doc: PdfDocument?, of: Int): Int {
            var n = 0
            var page = doc?.startPage(PdfDocument.PageInfo.Builder(W, H, 1).create())
            var pen = Pen(page?.canvas)

            // The head of the first page.
            pen.box(LEFT, 40f, LEFT + 34f, 45f, YELLOW)
            pen.text("Drive report", LEFT, 76f, 24f, DARK, bold)
            pen.text(pen.fit(about, RIGHT - LEFT, 12f, plain), LEFT, 97f, 12f, GREY, plain)
            pen.figure("Drives", drives.size.toString(), "", LEFT, plain, figure)
            pen.figure("Distance", number(total), units.label, LEFT + 70f, plain, figure)
            pen.figure("Time driving", duration(drives.sumOf { it.activeMs }), "", LEFT + 170f, plain, figure)
            drives.maxOfOrNull { Logbook.length(it, units) }?.let { pen.figure("Longest", number(it), units.label, LEFT + 270f, plain, figure) }
            if (rate != null) {
                pen.text("Claim at ${Garage.money(rate, currency)} per ${units.label}", RIGHT, 124f, 9.5f, GREY, plain, right = true)
                pen.text(claim(total, rate, currency), RIGHT, 148f, 22f, DARK, figure, right = true)
            }
            pen.box(LEFT, 162f, RIGHT, 162.5f, LINE)
            var y = 178f

            val routes = extras.routes?.filterValues { it.size > 1 }?.takeIf { it.isNotEmpty() }
            val visited = Logbook.places(drives)
            if (routes != null) {
                pen.label("EVERY DRIVE", LEFT, y + 8f, bold)
                pen.map(RectF(LEFT, y + 16f, LEFT + 300f, y + 186f), drives, routes, visited.mapNotNull { v -> extras.places.firstOrNull { it.name == v.first } }, order, bold)
                if (tagged) pen.tags(tags, order, 360f, RIGHT, y, units, drives, bold, plain)
                if (visited.isNotEmpty()) {
                    val top = y + if (tagged) 40f + tags.size * 20f else 8f
                    pen.label("PLACES", 360f, top, bold)
                    pen.text(pen.fit(visited.joinToString("  ·  ") { "${it.first} ${it.second}" }, RIGHT - 360f, 9.5f, plain), 360f, top + 16f, 9.5f, DARK, plain)
                }
                y += 206f
            } else if (tagged) {
                pen.tags(tags, order, LEFT, RIGHT, y, units, drives, bold, plain)
                y += 40f + tags.size * 20f
            }

            extras.chart?.takeIf { c -> c.second.any { it.value > 0 } }?.let { (kind, buckets) ->
                pen.label("${units.label.uppercase()} BY ${kind.uppercase()}", LEFT, y + 8f, bold)
                pen.bars(buckets, RectF(LEFT, y + 16f, RIGHT, y + 70f), plain)
                y += 96f
            }

            // The list. The header sits above each page's first row.
            val dateX = LEFT
            val startX = LEFT + 66f
            val nameX = LEFT + 128f
            val tagX = 372f
            val kmX = 470f
            val nameW = (if (showTags && tagged) tagX else kmX - 40f) - nameX - 10f
            fun header(top: Float) {
                pen.text("Date", dateX, top - 26f, 9f, GREY, bold)
                pen.text("Start", startX, top - 26f, 9f, GREY, bold)
                pen.text("Drive", nameX, top - 26f, 9f, GREY, bold)
                if (showTags && tagged) pen.text("Tag", tagX, top - 26f, 9f, GREY, bold)
                pen.text(units.label, kmX, top - 26f, 9f, GREY, bold, right = true)
                pen.text("Time", RIGHT, top - 26f, 9f, GREY, bold, right = true)
                pen.box(LEFT, top - 18f, RIGHT, top - 17f, DARK)
            }
            fun next(): Float {
                pen.footer(made, n + 1, of, plain)
                page?.let { doc?.finishPage(it) }
                n++
                page = doc?.startPage(PdfDocument.PageInfo.Builder(W, H, n + 1).create())
                pen = Pen(page?.canvas)
                pen.text("Drive report", LEFT, 46f, 9f, DARK, bold)
                pen.text(pen.fit(about, 300f, 9f, plain), RIGHT, 46f, 9f, GREY, plain, right = true)
                return REST_TOP
            }
            y += 30f
            header(y)
            for (d in drives) {
                if (y > BOTTOM) { y = next() + 30f; header(y) }
                pen.text(Instant.ofEpochMilli(d.startedAt).atZone(zone).format(date), dateX, y, 10f, DARK, plain)
                pen.text(time(d.startedAt), startX, y, 10f, DARK, plain)
                val tag = if (showTags && !tagged && d.tag != null) " (${d.tag})" else ""
                pen.text(pen.fit(d.name, nameW, 10f, plain, tag), nameX, y, 10f, DARK, plain)
                if (showTags && tagged && d.tag != null) {
                    pen.dot(tagX + 3f, y - 3.5f, 3f, Logbook.tagColor(d.tag, order))
                    pen.text(pen.fit(d.tag, kmX - tagX - 50f, 10f, plain), tagX + 10f, y, 10f, DARK, plain)
                }
                pen.text(number(Logbook.length(d, units)), kmX, y, 10f, DARK, plain, right = true)
                pen.text(duration(d.activeMs), RIGHT, y, 10f, DARK, plain, right = true)
                pen.box(LEFT, y + 6.5f, RIGHT, y + 7f, LINE)
                y += ROW
            }
            // The total, which adds up the printed rows.
            if (y > BOTTOM) y = next() + 10f
            pen.box(LEFT, y - 8f, RIGHT, y - 7f, DARK)
            pen.text("${drives.size} ${if (drives.size == 1) "drive" else "drives"}", LEFT, y + 8f, 10.5f, DARK, bold)
            pen.text(number(total), kmX, y + 8f, 10.5f, DARK, bold, right = true)
            pen.text(duration(drives.sumOf { it.activeMs }), RIGHT, y + 8f, 10.5f, DARK, bold, right = true)
            y += 26f

            val fuel = extras.fuel
            val odo = extras.odometer
            if (fuel != null || odo != null) {
                if (y + 62f > 798f) y = next()
                val half = (RIGHT - LEFT - 16f) / 2
                var x = LEFT
                val day = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
                if (fuel != null) {
                    pen.panel(x, y, x + half, y + 62f)
                    pen.label("FUEL IN THESE DAYS", x + 12f, y + 16f, bold)
                    pen.small("Fill-ups", fuel.fills.toString(), "", x + 12f, y + 30f, plain, figure)
                    pen.small("Spent", Garage.money(fuel.paid, currency), "", x + 70f, y + 30f, plain, figure)
                    fuel.mileage?.let { pen.small("Mileage", it, "", x + 150f, y + 30f, plain, figure) }
                    x += half + 16f
                }
                if (odo != null) {
                    pen.panel(x, y, x + half, y + 62f)
                    pen.label("ODOMETER, FROM GPS", x + 12f, y + 16f, bold)
                    pen.small(Instant.ofEpochMilli(odo.fromAt).atZone(zone).format(day), Garage.whole(odo.from, units).removeSuffix(" ${units.label}"), "", x + 12f, y + 30f, plain, figure)
                    pen.small(Instant.ofEpochMilli(odo.toAt).atZone(zone).format(day), Garage.whole(odo.to, units).removeSuffix(" ${units.label}"), units.label, x + 100f, y + 30f, plain, figure)
                }
                y += 74f
            }
            if (extras.sign) {
                if (y + 56f > 798f) y = next()
                val line = y + 40f
                val cols = listOf(LEFT to 220f, 240f + 10f to 440f, 460f to RIGHT)
                listOf("Driver", "Approved by", "Date").forEachIndexed { i, s ->
                    val (a, b) = cols[i]
                    pen.box(a, line, b, line + 0.75f, DARK)
                    pen.text(s, a, line + 13f, 9f, GREY, plain)
                }
            }
            pen.footer(made, n + 1, of, plain)
            page?.let { doc?.finishPage(it) }
            return n + 1
        }

        // A finished page cannot be drawn on again, so the pages are counted first for "Page 1 of 3".
        val count = lay(null, 0)
        val doc = PdfDocument()
        try {
            lay(doc, count)
            val out = ByteArrayOutputStream()
            doc.writeTo(out)
            return OutFile(Share.reportName(), "application/pdf", out.toByteArray())
        } finally {
            doc.close()
        }
    }

    /** Draws on [canvas], or with none only measures, for counting pages. */
    private class Pen(private val canvas: Canvas?) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun text(s: String, x: Float, y: Float, size: Float, color: Int, face: Typeface?, right: Boolean = false) {
            paint.style = Paint.Style.FILL
            paint.typeface = face
            paint.textSize = size
            paint.color = color
            paint.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
            canvas?.drawText(s, x, y, paint)
        }

        fun width(s: String, size: Float, face: Typeface?): Float {
            paint.typeface = face
            paint.textSize = size
            return paint.measureText(s)
        }

        /** Cut to fit, so that a long name cannot run into the figures. */
        fun fit(s: String, width: Float, size: Float, face: Typeface?, ending: String = ""): String {
            paint.typeface = face
            paint.textSize = size
            if (paint.measureText(s + ending) <= width) return s + ending
            var end = s.length
            while (end > 0 && paint.measureText(s.take(end).trimEnd() + "…" + ending) > width) end--
            return s.take(end).trimEnd() + "…" + ending
        }

        fun footer(made: String, n: Int, of: Int, plain: Typeface?) {
            box(LEFT, 806f, RIGHT, 806.5f, LINE)
            text(made, LEFT, 820f, 8.5f, GREY, plain)
            text("Page $n of $of", RIGHT, 820f, 8.5f, GREY, plain, right = true)
        }

        fun label(s: String, x: Float, y: Float, bold: Typeface?) = text(s, x, y, 8f, GREY, bold)

        fun figure(label: String, value: String, unit: String, x: Float, plain: Typeface?, figure: Typeface?) {
            text(label, x, 124f, 9.5f, GREY, plain)
            text(value, x, 148f, 22f, DARK, figure)
            if (unit.isNotEmpty()) text(unit, x + width(value, 22f, figure) + 3f, 148f, 10f, GREY, plain)
        }

        fun small(label: String, value: String, unit: String, x: Float, y: Float, plain: Typeface?, figure: Typeface?) {
            text(label, x, y, 8.5f, GREY, plain)
            text(value, x, y + 20f, 17f, DARK, figure)
            if (unit.isNotEmpty()) text(unit, x + width(value, 17f, figure) + 3f, y + 20f, 9f, GREY, plain)
        }

        fun box(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas?.drawRect(left, top, right, bottom, paint)
        }

        fun panel(left: Float, top: Float, right: Float, bottom: Float) {
            paint.style = Paint.Style.FILL
            paint.color = PANEL
            canvas?.drawRoundRect(RectF(left, top, right, bottom), 8f, 8f, paint)
        }

        fun dot(x: Float, y: Float, r: Float, color: Int) {
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas?.drawRoundRect(RectF(x - r, y - r, x + r, y + r), r * 0.6f, r * 0.6f, paint)
        }

        /** Kilometres by tag: one bar split by tag, then a row for each. */
        fun tags(
            tags: List<Pair<String?, Double>>, order: List<String?>, left: Float, right: Float, top: Float, units: Units,
            drives: List<Drive>, bold: Typeface?, plain: Typeface?,
        ) {
            label("BY TAG", left, top + 8f, bold)
            val sum = tags.sumOf { it.second }.takeIf { it > 0 } ?: return
            val gap = 2f
            var x = left
            val w = right - left - gap * (tags.size - 1)
            paint.style = Paint.Style.FILL
            tags.forEach { (t, v) ->
                val seg = (w * v / sum).toFloat()
                paint.color = Logbook.tagColor(t, order)
                canvas?.drawRoundRect(RectF(x, top + 16f, x + seg, top + 22f), 3f, 3f, paint)
                x += seg + gap
            }
            tags.forEachIndexed { i, (t, v) ->
                val y = top + 40f + i * 20f
                dot(left + 3f, y - 3.5f, 3f, Logbook.tagColor(t, order))
                text(t ?: "No tag", left + 11f, y, 10f, DARK, plain)
                val count = drives.count { it.tag == t }
                text("${number(v)} ${units.label}  ·  $count", right, y, 10f, DARK, plain, right = true)
                box(left, y + 6f, right, y + 6.5f, LINE)
            }
        }

        /** One bar for each day, month or year. Bars with nothing stay as a faint stub. */
        fun bars(buckets: List<Logbook.Bucket>, r: RectF, plain: Typeface?) {
            val top = buckets.maxOf { it.value }.takeIf { it > 0 } ?: return
            val step = r.width() / buckets.size
            val bw = max(1f, step - min(3f, step * 0.25f))
            val chart = r.height() - 12f
            val every = when {
                buckets.size <= 13 -> 1
                buckets.size <= 40 -> 7
                else -> 12
            }
            buckets.forEachIndexed { i, b ->
                val x = r.left + i * step
                val h = if (b.value > 0) max(2f, (b.value / top * chart).toFloat()) else 1f
                paint.style = Paint.Style.FILL
                paint.color = if (b.value > 0) YELLOW else LINE
                canvas?.drawRoundRect(RectF(x, r.top + chart - h, x + bw, r.top + chart), 1.5f, 1.5f, paint)
                if (b.value > 0) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 0.6f
                    paint.color = DARK
                    canvas?.drawRoundRect(RectF(x, r.top + chart - h, x + bw, r.top + chart), 1.5f, 1.5f, paint)
                }
                if (i % every == 0) text(b.label, x, r.bottom, 7f, GREY, plain)
            }
        }

        /** Every drive drawn from its own GPS points on a plain ground, with the saved places on it. No map tiles. */
        fun map(r: RectF, drives: List<Drive>, routes: Map<Long, List<TrackPoint>>, places: List<Place>, order: List<String?>, bold: Typeface?) {
            paint.style = Paint.Style.FILL
            paint.color = PANEL
            canvas?.drawRoundRect(r, 6f, 6f, paint)
            val all = routes.values.flatten()
            val minLat = all.minOf { it.lat }
            val maxLat = all.maxOf { it.lat }
            val minLon = all.minOf { it.lon }
            val maxLon = all.maxOf { it.lon }
            val k = cos(Math.toRadians((minLat + maxLat) / 2))
            val spanX = max((maxLon - minLon) * k, 1e-4)
            val spanY = max(maxLat - minLat, 1e-4)
            val pad = 16f
            val scale = min((r.width() - pad * 2) / spanX, (r.height() - pad * 2) / spanY)
            val ox = r.left + (r.width() - spanX * scale).toFloat() / 2
            val oy = r.top + (r.height() - spanY * scale).toFloat() / 2
            fun x(lon: Double) = ox + ((lon - minLon) * k * scale).toFloat()
            fun y(lat: Double) = oy + ((maxLat - lat) * scale).toFloat()
            val draw = {
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                paint.strokeWidth = 1.8f
                drives.forEach { d ->
                    val pts = routes[d.id] ?: return@forEach
                    val path = Path()
                    val stride = max(1, pts.size / 600)
                    pts.forEachIndexed { i, p ->
                        if (i % stride != 0 && i != pts.lastIndex) return@forEachIndexed
                        if (i == 0) path.moveTo(x(p.lon), y(p.lat)) else path.lineTo(x(p.lon), y(p.lat))
                    }
                    paint.color = Logbook.tagColor(d.tag, order)
                    paint.alpha = 190
                    canvas?.drawPath(path, paint)
                }
                paint.alpha = 255
                // Busiest first, so that where names would overlap, the busier place keeps its name.
                val taken = mutableListOf<RectF>()
                places.forEach { p ->
                    val px = x(p.lon)
                    val py = y(p.lat)
                    if (!r.contains(px, py)) return@forEach
                    paint.style = Paint.Style.FILL
                    paint.color = YELLOW
                    canvas?.drawCircle(px, py, 4f, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.4f
                    paint.color = DARK
                    canvas?.drawCircle(px, py, 4f, paint)
                    val w = width(p.name, 8.5f, bold)
                    val spot = listOf(
                        RectF(px + 7f, py - 13f, px + 7f + w, py - 3f), RectF(px - 7f - w, py - 13f, px - 7f, py - 3f),
                        RectF(px + 7f, py + 3f, px + 7f + w, py + 13f), RectF(px - 7f - w, py + 3f, px - 7f, py + 13f),
                    ).firstOrNull { c -> c.left >= r.left + 2f && c.right <= r.right - 2f && taken.none { RectF.intersects(it, c) } }
                    if (spot != null) {
                        taken += spot
                        text(p.name, spot.left, spot.bottom - 2f, 8.5f, DARK, bold)
                    }
                }
            }
            canvas?.withClip(r) { draw() } ?: draw()
        }
    }
}
