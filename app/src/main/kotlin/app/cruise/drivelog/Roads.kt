package app.cruise.drivelog

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import java.util.Locale
import java.time.YearMonth
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Text
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.cos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private enum class Span(val label: Int, val period: Period?) {
    All(R.string.span_all, null), Year(R.string.period_year, Period.Year), Month(R.string.period_month, Period.Month)
}

/** The roads of some drives, and how much of each drive was on roads new at the time, by drive id. */
private class Roads(val lines: List<HeatLine>, val metres: Double, val drives: Int, val fresh: Map<Long, Double>)

/** The last few maps worked out, so going back and forth is instant. */
private val recent = object : LinkedHashMap<List<Long>, Roads>() {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Long>, Roads>?) = size > 3
}

/** The roads of [ids], oldest first, from the cache when they were worked out lately. */
private suspend fun roadsOf(db: DriveDb, ids: List<Long>): Roads {
    synchronized(recent) { recent[ids] }?.let { return it }
    return withContext(Dispatchers.Default) {
        val heat = Heat()
        val fresh = HashMap<Long, Double>(ids.size)
        ids.forEach {
            ensureActive()
            fresh[it] = heat.add(db.route(it))
        }
        Roads(heat.lines(), heat.roadM, ids.size, fresh).also { synchronized(recent) { recent[ids] = it } }
    }
}

private val onDark = listOf(0x2F62B8, 0x4D8BF0, 0x9FD0F2, 0xFFC629, 0xFFF3C4)
private val onLight = listOf(0x8FB6E0, 0x1F5FD0, 0xF2A900, 0xE0640F, 0xB3210A)

/** How tall the map of roads is, its top under the status bar. */
private val ROADS_MAP = 420.dp

/**
 * Every road driven on one map, coloured by how often. Under it: how many different roads, how
 * many were new this month, new roads month by month, and the stretch driven most.
 */
@Composable
fun RoadsScreen(db: DriveDb, drives: List<Drive>, places: List<Place>, options: Options) {
    val units = LocalUnits.current
    val nav = LocalNav.current
    val colors = if (LocalDark.current) onDark else onLight
    var span by rememberSaveable { mutableStateOf(Span.All) }
    val zone = ZoneId.systemDefault()
    // Oldest first, so that "new" roads are new.
    val all = remember(drives) { drives.map { it.id }.sorted() }
    val chosen = remember(drives, span) {
        span.period?.let { p -> Insights.within(drives, p, LocalDate.now(), zone).map { it.id }.sorted() } ?: all
    }
    val roads by produceState<Roads?>(null, chosen) { value = roadsOf(db, chosen) }
    // New roads are new against every drive ever, whatever the period shown; worked out after the map.
    val ever by produceState<Roads?>(null, all, roads != null) { if (roads != null) value = roadsOf(db, all) }
    val r = roads
    val months = remember(ever, drives) {
        val e = ever ?: return@remember null
        val now = YearMonth.now(zone)
        val byMonth = drives.groupBy { YearMonth.from(dateOf(it.startedAt, zone)) }
        // Always the last six months, so the chart is there from the first month on.
        (5 downTo 0).map { now.minusMonths(it.toLong()) }.map { m ->
            m to byMonth[m].orEmpty().sumOf { e.fresh[it.id] ?: 0.0 }
        }
    }
    val stretch = remember(r, places) { r?.let { mostDriven(it.lines, places) } }

    Box(Modifier.fillMaxSize()) {
        val scroll = rememberScrollState()
        // Once the map has scrolled away, the bar gets a ground of its own so the list never runs under it.
        val solid = with(LocalDensity.current) { scroll.value > (ROADS_MAP - 96.dp).toPx() }
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth().height(ROADS_MAP)) {
                val lines = r?.lines ?: emptyList()
                if (options.showMap) HeatMap(lines, colors, Modifier.fillMaxSize(), top = 72.dp, bottom = 40.dp)
                else RoadSketch(lines, colors, Modifier.fillMaxSize().statusBarsPadding().padding(top = 72.dp, bottom = 40.dp))
            }
            Column(
                Modifier.fillMaxWidth().offset(y = (-24).dp).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.bg)
                    .padding(start = Space.Edge, end = Space.Edge, top = Space.x4, bottom = Space.Section).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(Space.Gap),
            ) {
                if (r != null && r.drives == 0) {
                    StateView(R.drawable.ic_map, stringResource(R.string.roads_empty_title), stringResource(R.string.roads_empty_text))
                } else {
                    // Side by side; with large text the month's figure goes under, so neither label is squeezed.
                    val stack = LocalDensity.current.fontScale > LARGE_TEXT
                    FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Bottom, itemVerticalAlignment = Alignment.Bottom) {
                        Column((if (stack) Modifier.fillMaxWidth() else Modifier.weight(1f)).semantics(mergeDescendants = true) {}) {
                            Muted(stringResource(R.string.roads_different))
                            Figure(if (r == null) "–" else distance(r.metres, units, short = true), units.label, NumSize.Big.shown)
                        }
                        val thisMonth = months?.lastOrNull()?.second
                        if (thisMonth != null) Column(
                            Modifier.padding(start = if (stack) 0.dp else Space.x3, bottom = Space.x2).semantics(mergeDescendants = true) {},
                            horizontalAlignment = if (stack) Alignment.Start else Alignment.End,
                        ) {
                            Muted(stringResource(R.string.roads_new_month))
                            Figure("+" + distance(thisMonth, units, short = true), units.label, NumSize.Stat, color = if (thisMonth > 0) C.link else C.text)
                        }
                    }
                    Legend(colors)
                }
                Choices(Span.entries, span, { stringResource(it.label) }) { span = it }
                months?.takeIf { m -> m.any { it.second > 0 } }?.let { NewRoads(it) }
                stretch?.let { StretchCard(it, colors) }
            }
        }
        TopBar(null, Modifier.background(if (solid) C.bg else Color.Transparent), onBack = { nav.back() }) {
            StatusPill(Highway, stringResource(R.string.roads_title), if (r == null) stringResource(R.string.roads_drawing) else driveCount(r.drives),
                Modifier.widthIn(max = 260.dp), pulse = r == null)
        }
    }
}

/** The busiest road, as one stretch: how long it is, how often driven, and the saved place it is near. */
internal class Stretch(val metres: Double, val level: Int, val near: String?)

/**
 * The longest stretch among the most-driven roads, named after a saved place within 1 km of it.
 * When the most-driven roads are all shorter than 100 m, as when only a few metres by home were
 * driven twice, the next level down is tried, down to roads driven once.
 */
internal fun mostDriven(lines: List<HeatLine>, places: List<Place>): Stretch? {
    fun length(l: HeatLine) = l.points.zipWithNext().sumOf { (a, b) -> TrackFilter.distanceM(a.lat, a.lon, b.lat, b.lon) }
    val (top, best, metres) = lines.map { it.level }.distinct().sortedDescending().firstNotNullOfOrNull { level ->
        lines.filter { it.level == level && it.points.size > 1 }.maxByOrNull { length(it) }
            ?.let { Triple(level, it, length(it)) }?.takeIf { it.third >= 100 }
    } ?: return null
    // The place closest to any part of it, within a kilometre.
    val near = places.map { p -> p to best.points.minOf { TrackFilter.distanceM(p.lat, p.lon, it.lat, it.lon) } }
        .filter { it.second <= 1000 }.minByOrNull { it.second }?.first?.name
    return Stretch(metres, top, near)
}

/** Kilometres of roads driven for the first time, in each of the last six months. */
@Composable
private fun NewRoads(months: List<Pair<YearMonth, Double>>) = Card {
    val units = LocalUnits.current
    val most = months.maxOf { it.second }.coerceAtLeast(1.0)
    Row(Modifier.fillMaxWidth().padding(bottom = Space.x3), verticalAlignment = Alignment.CenterVertically) {
        Heading(stringResource(R.string.roads_new_title), Modifier.weight(1f))
        Muted(units.label)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalAlignment = Alignment.Bottom) {
        months.forEachIndexed { i, (m, metres) ->
            val now = i == months.lastIndex
            val name = m.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())
            val km = if (metres < 50) "–" else distance(metres, units, short = true)
            Column(
                Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "$name: $km ${units.label}" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(km, style = Type.LabelStrong, maxLines = 1)
                Box(
                    Modifier.padding(vertical = Space.x1).fillMaxWidth().height((4 + 80 * metres / most).dp)
                        .clip(RoundedCornerShape(6.dp)).background(if (now) Highway else C.muted.copy(alpha = 0.35f))
                )
                Muted(name, maxLines = 1)
            }
        }
    }
}

@Composable
private fun StretchCard(s: Stretch, colors: List<Int>) = Card(padding = 0.dp) {
    val units = LocalUnits.current
    val from = Heat.LEVELS[s.level]
    val next = Heat.LEVELS.getOrNull(s.level + 1)
    val times = if (next == null) "$from+" else if (next - 1 == from) "$from" else "$from–${next - 1}"
    val length = "${distance(s.metres, units, short = true)} ${units.label}"
    Row(
        Modifier.fillMaxWidth().padding(Space.Card).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        Box(Modifier.size(40.dp).background(rgb(colors[s.level]).copy(alpha = 0.2f), CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(14.dp).background(rgb(colors[s.level]), CircleShape))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.roads_most), style = Type.BodyStrong)
            val once = s.level == 0
            Muted(
                when {
                    s.near != null && once -> stringResource(R.string.roads_most_near_once, length, s.near)
                    s.near != null -> stringResource(R.string.roads_most_near, length, s.near, times)
                    once -> stringResource(R.string.roads_most_line_once, length)
                    else -> stringResource(R.string.roads_most_line, length, times)
                },
            )
        }
    }
}

@Composable
private fun Legend(colors: List<Int>, spoken: String = pluralStringResource(R.plurals.roads_legend, Heat.LEVELS.last(), Heat.LEVELS.first(), Heat.LEVELS.last())) = Row(
    Modifier.fillMaxWidth().padding(vertical = Space.x4).semantics(mergeDescendants = true) { contentDescription = spoken },
    horizontalArrangement = Arrangement.spacedBy(Space.x1),
) {
    Heat.LEVELS.forEachIndexed { i, from ->
        val next = Heat.LEVELS.getOrNull(i + 1)
        Column(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth().height(8.dp).background(rgb(colors[i]), CircleShape))
            // One line each, shrinking toward the usual size if large text would break "10–24" in two.
            FitText(if (next == null) "$from+" else if (next - 1 == from) "$from" else "$from–${next - 1}", C.muted, Type.Label, Modifier.padding(top = Space.x1))
        }
    }
}

private fun rgb(value: Int) = Color(0xFF000000.toInt() or value)

/** The same roads without a street map under them. */
@Composable
private fun RoadSketch(lines: List<HeatLine>, colors: List<Int>, modifier: Modifier, label: String = stringResource(R.string.roads_map_label)) = Canvas(
    modifier.semantics { contentDescription = label }
) {
    val all = lines.flatMap { it.points }
    if (all.size < 2) return@Canvas
    val squash = cos(Math.toRadians(all[0].lat))
    val west = all.minOf { it.lon } * squash
    val east = all.maxOf { it.lon } * squash
    val south = all.minOf { it.lat }
    val north = all.maxOf { it.lat }
    val pad = 24.dp.toPx()
    val scale = minOf((size.width - 2 * pad) / maxOf(east - west, 1e-6), (size.height - 2 * pad) / maxOf(north - south, 1e-6))
    fun at(p: Spot) = Offset(
        (size.width / 2 + (p.lon * squash - (east + west) / 2) * scale).toFloat(),
        (size.height / 2 - (p.lat - (north + south) / 2) * scale).toFloat(),
    )
    lines.forEach { line ->
        val color = rgb(colors[line.level])
        val width = (2.4f + line.level * 0.9f).dp.toPx()
        for (i in 1 until line.points.size) drawLine(color, at(line.points[i - 1]), at(line.points[i]), width, StrokeCap.Round)
    }
}
