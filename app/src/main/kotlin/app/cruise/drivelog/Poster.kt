package app.cruise.drivelog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.sinh
import kotlin.math.tan

/**
 * The picture to post: a story-sized poster with the real map behind the route, the kilometre
 * stone and the drive's figures on an ink band. Without the map (switched off, or no
 * connection) the route sits on highway yellow instead.
 */
object Poster {
    const val W = 1080
    const val H = 1920
    private const val MAP_H = 1440
    private const val BAND = 1380f
    /** The map is drawn at this scale, so its labels read at the poster's size. */
    private const val RATIO = 2.5f
    // Where the route is fitted, in poster pixels: under the title and above the band.
    private val BOX = RectF(110f, 400f, 970f, 1170f)

    private const val INK = 0xFF14171A.toInt()
    private const val YELLOW = 0xFFFFC629.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val PAPER = 0xFFF5F6F4.toInt()
    private const val GREY = 0xFFA7B2BA.toInt()
    private const val MUTED = 0xFF515D65.toInt()

    /** The camera that fits the route into [BOX]: centre in Web Mercator (0 to 1) and the world's width in poster pixels. */
    private class Frame(val cx: Double, val cy: Double, val world: Double) {
        fun x(lon: Double) = ((mx(lon) - cx) * world + W / 2.0).toFloat()
        fun y(lat: Double) = ((my(lat) - cy) * world + MAP_H / 2.0).toFloat()
        val zoom get() = log2(world / RATIO / 512.0)
        val centre get() = LatLng(Math.toDegrees(atan(sinh(PI * (1 - 2 * cy)))), cx * 360 - 180)
    }

    private fun mx(lon: Double) = (lon + 180) / 360
    private fun my(lat: Double): Double {
        val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        return (1 - ln(tan(r) + 1 / kotlin.math.cos(r)) / PI) / 2
    }

    private fun frame(p: List<TrackPoint>): Frame {
        val x0 = p.minOf { mx(it.lon) }
        val x1 = p.maxOf { mx(it.lon) }
        val y0 = p.minOf { my(it.lat) }
        val y1 = p.maxOf { my(it.lat) }
        // A short drive is still shown with some streets round it: no closer than zoom 16.
        val most = 512.0 * RATIO * (1 shl 16)
        val world = minOf(BOX.width() / maxOf(x1 - x0, 1e-9), BOX.height() / maxOf(y1 - y0, 1e-9), most)
        val cx = (x0 + x1) / 2 - (BOX.centerX() - W / 2.0) / world
        val cy = (y0 + y1) / 2 - (BOX.centerY() - MAP_H / 2.0) / world
        return Frame(cx, cy, world)
    }

    /** The map behind the route, or null when it cannot be had within a few seconds. */
    private suspend fun map(context: Context, f: Frame): Bitmap? = withTimeoutOrNull(15_000) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { done ->
                val style = runCatching { context.assets.open("map/cruise-light.json").bufferedReader().use { it.readText() } }.getOrNull()
                val builder = if (style != null) Style.Builder().fromJson(style) else Style.Builder().fromUri("https://tiles.openfreemap.org/styles/positron")
                val options = MapSnapshotter.Options((W / RATIO).toInt(), (MAP_H / RATIO).toInt())
                    .withStyleBuilder(builder)
                    .withCameraPosition(CameraPosition.Builder().target(f.centre).zoom(f.zoom).build())
                    .withPixelRatio(RATIO)
                    .withLogo(false)
                val shot = MapSnapshotter(context, options)
                shot.start({ s -> if (done.isActive) done.resume(s.bitmap.copy(Bitmap.Config.ARGB_8888, false)) }) { if (done.isActive) done.resume(null) }
                done.invokeOnCancellation { shot.cancel() }
            }
        }
    }

    suspend fun draw(context: Context, d: Drive, points: List<TrackPoint>, units: Units, withMap: Boolean): Bitmap {
        val p = Route.thin(points.filter { it.used }, 1500)
        val f = if (p.size >= 2) frame(p) else null
        val background = if (withMap && f != null) map(context, f) else null
        return withContext(Dispatchers.Default) { paint(context, d, p, f, background, units) }
    }

    private fun paint(context: Context, d: Drive, p: List<TrackPoint>, f: Frame?, background: Bitmap?, units: Units): Bitmap {
        val bitmap = createBitmap(W, H)
        val c = Canvas(bitmap)
        val bold = ResourcesCompat.getFont(context, R.font.overpass_bold)
        val number = ResourcesCompat.getFont(context, R.font.barlow_condensed_bold)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG)

        // The ground: the map, or highway yellow with a faint grid.
        if (background != null) {
            c.drawBitmap(background, null, RectF(0f, 0f, W.toFloat(), MAP_H.toFloat()), pen)
            background.recycle()
        } else {
            c.drawColor(YELLOW)
            pen.color = 0x1A14171A
            pen.strokeWidth = 2f
            for (x in 0..W step 96) c.drawLine(x.toFloat(), 0f, x.toFloat(), BAND, pen)
            for (y in 0..MAP_H step 96) c.drawLine(0f, y.toFloat(), W.toFloat(), y.toFloat(), pen)
        }
        // A light veil at the top keeps the title readable over any streets.
        pen.shader = LinearGradient(0f, 0f, 0f, 460f, intArrayOf(if (background != null) 0xF2FFFFFF.toInt() else 0x00FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), 460f, pen)
        pen.shader = null

        // The route: ink with a white edge, so it reads on streets and on yellow.
        if (f != null) {
            val path = Path()
            p.forEachIndexed { i, t ->
                val x = f.x(t.lon)
                val y = f.y(t.lat)
                if (i == 0 || t.segment != p[i - 1].segment) path.moveTo(x, y) else path.lineTo(x, y)
            }
            pen.style = Paint.Style.STROKE
            pen.strokeCap = Paint.Cap.ROUND
            pen.strokeJoin = Paint.Join.ROUND
            pen.color = WHITE
            pen.strokeWidth = 40f
            c.drawPath(path, pen)
            pen.color = INK
            pen.strokeWidth = 20f
            c.drawPath(path, pen)
            pen.style = Paint.Style.FILL
            val s = p.first()
            val e = p.last()
            pen.color = INK
            c.drawCircle(f.x(s.lon), f.y(s.lat), 30f, pen)
            pen.color = WHITE
            c.drawCircle(f.x(s.lon), f.y(s.lat), 17f, pen)
            pen.color = WHITE
            c.drawCircle(f.x(e.lon), f.y(e.lat), 36f, pen)
            pen.color = INK
            c.drawCircle(f.x(e.lon), f.y(e.lat), 26f, pen)
            pen.color = YELLOW
            c.drawCircle(f.x(e.lon), f.y(e.lat), 10f, pen)
        }

        fun text(s: String, x: Float, y: Float, size: Float, color: Int, face: Typeface?, right: Boolean = false, spacing: Float = 0f) {
            pen.style = Paint.Style.FILL
            pen.typeface = face
            pen.textSize = size
            pen.color = color
            pen.letterSpacing = spacing
            pen.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText(s, x, y, pen)
            pen.letterSpacing = 0f
        }

        // Header: the Cruise mark, the date, and the drive's name.
        pen.color = INK
        c.drawRoundRect(RectF(72f, 72f, 150f, 150f), 22f, 22f, pen)
        pen.style = Paint.Style.STROKE
        pen.strokeCap = Paint.Cap.ROUND
        pen.color = WHITE
        pen.strokeWidth = 5f
        c.drawLine(98f, 138f, 106f, 84f, pen)
        c.drawLine(124f, 138f, 116f, 84f, pen)
        pen.color = YELLOW
        pen.strokeWidth = 6f
        c.drawLine(111f, 132f, 111f, 124f, pen)
        c.drawLine(111f, 114f, 111f, 106f, pen)
        c.drawLine(111f, 96f, 111f, 90f, pen)
        text("Cruise", 172f, 126f, 44f, INK, bold)
        val day = dateOf(d.startedAt, java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)).uppercase(Locale.ENGLISH)
        text(day, W - 72f, 124f, 34f, MUTED, bold, right = true, spacing = 0.04f)
        text(short(d.name, 24), 72f, 262f, 80f, INK, bold)
        text("${time(d.startedAt)} – ${time(d.endedAt ?: d.startedAt)}", 72f, 330f, 38f, MUTED, bold)

        // Map credit, as OpenStreetMap's licence asks.
        if (background != null) {
            val credit = context.getString(R.string.map_credit)
            pen.typeface = bold
            pen.textSize = 24f
            val w = pen.measureText(credit)
            pen.color = 0xCCFFFFFF.toInt()
            c.drawRoundRect(RectF(W - 60f - w, BAND - 62f, W - 36f, BAND - 22f), 20f, 20f, pen)
            text(credit, W - 48f, BAND - 33f, 24f, MUTED, bold, right = true)
        }

        // The ink band, edged with a yellow line like a road's.
        pen.color = INK
        c.drawRect(0f, BAND, W.toFloat(), H.toFloat(), pen)
        pen.color = YELLOW
        c.drawRect(0f, BAND, W.toFloat(), BAND + 10f, pen)

        // The kilometre stone, standing on the band's edge.
        val sx = 72f
        val sw = 240f
        val top = BAND - 180f
        val sh = sw * 1.24f
        val stone = Path().apply { addRoundRect(RectF(sx, top, sx + sw, top + sh), floatArrayOf(sw / 2, sw / 2, sw / 2, sw / 2, 10f, 10f, 10f, 10f), Path.Direction.CW) }
        c.withClip(stone) {
            pen.shader = LinearGradient(sx, 0f, sx + sw, 0f, WHITE, 0xFFDDE3E5.toInt(), Shader.TileMode.CLAMP)
            drawRect(sx, top, sx + sw, top + sh, pen)
            pen.shader = LinearGradient(sx, 0f, sx + sw, 0f, 0xFFFFD54A.toInt(), 0xFFF2B705.toInt(), Shader.TileMode.CLAMP)
            drawRect(sx, top, sx + sw, top + sw * 0.46f, pen)
            pen.shader = null
        }
        pen.color = 0xFF3A4247.toInt()
        c.drawRoundRect(RectF(sx - 12f, top + sh, sx + sw + 12f, top + sh + 12f), 6f, 6f, pen)
        pen.textAlign = Paint.Align.CENTER
        pen.typeface = bold
        pen.textSize = 40f
        pen.color = INK
        c.drawText(units.label, sx + sw / 2, top + sw * 0.4f, pen)
        val far = distance(d.totals.distanceM, units, short = true)
        pen.typeface = number
        pen.textSize = if (far.length > 4) 100f else 128f
        c.drawText(far, sx + sw / 2, top + sh - 40f, pen)
        pen.textAlign = Paint.Align.LEFT

        text(units.spoken.uppercase(Locale.ENGLISH), sx + sw + 44f, BAND + 92f, 34f, YELLOW, bold, spacing = 0.12f)

        // The figures.
        val y = BAND + 290f
        val cols = listOf(
            Triple(duration(d.activeMs), "", "TIME") to PAPER,
            Triple(speed(d.averageMps, units), units.speed, "AVERAGE") to PAPER,
            Triple(speed(d.totals.maxSpeedMps, units), units.speed, "TOP") to YELLOW,
        )
        cols.forEachIndexed { i, (v, color) ->
            val x = 72f + i * 340f
            pen.typeface = number
            pen.textSize = 92f
            pen.color = color
            c.drawText(v.first, x, y, pen)
            if (v.second.isNotEmpty()) text(v.second, x + pen.apply { typeface = number; textSize = 92f }.measureText(v.first) + 10f, y, 38f, GREY, number)
            text(v.third, x, y + 56f, 30f, GREY, bold, spacing = 0.1f)
        }
        // The speed through the drive, as on the replay, along the foot of the band.
        val speeds = p.mapNotNull { it.speedMps }
        if (speeds.size >= 2) {
            val most = maxOf(speeds.max(), 1f)
            val left = 72f
            val right = W - 72f
            val base = H - 44f
            val tall = 96f
            val line = Path()
            speeds.forEachIndexed { i, v ->
                val x = left + (right - left) * i / (speeds.size - 1)
                val yy = base - v / most * tall
                if (i == 0) line.moveTo(x, yy) else line.lineTo(x, yy)
            }
            val area = Path(line).apply { lineTo(right, base); lineTo(left, base); close() }
            pen.style = Paint.Style.FILL
            pen.color = 0x33FFC629
            c.drawPath(area, pen)
            pen.style = Paint.Style.STROKE
            pen.strokeWidth = 4f
            pen.color = YELLOW
            c.drawPath(line, pen)
            pen.style = Paint.Style.FILL
        }
        return bitmap
    }

    private fun short(s: String, max: Int) = if (s.length <= max) s else s.take(max - 1).trimEnd() + "…"
}
