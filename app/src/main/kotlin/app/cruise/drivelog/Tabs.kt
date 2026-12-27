package app.cruise.drivelog

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.sp

import androidx.compose.ui.semantics.heading

import androidx.compose.runtime.DisposableEffect

import androidx.compose.foundation.interaction.MutableInteractionSource

import androidx.compose.foundation.shape.CircleShape

import androidx.compose.foundation.layout.IntrinsicSize

import androidx.compose.foundation.layout.windowInsetsTopHeight

import androidx.compose.foundation.layout.statusBars

import androidx.compose.foundation.layout.WindowInsets

import kotlin.math.abs

import androidx.compose.ui.platform.LocalDensity

import androidx.compose.foundation.layout.widthIn

import androidx.compose.foundation.layout.width

import androidx.compose.foundation.layout.fillMaxHeight

import androidx.compose.foundation.layout.FlowRow

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput

import androidx.compose.ui.graphics.lerp

import java.util.Locale

import java.time.format.DateTimeFormatter

import java.time.YearMonth

import java.time.DayOfWeek

import androidx.compose.ui.text.style.TextAlign

import androidx.compose.ui.semantics.clearAndSetSemantics

import androidx.compose.ui.semantics.contentDescription

import androidx.compose.ui.semantics.semantics

import androidx.compose.ui.semantics.Role

import androidx.compose.ui.graphics.Color

import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.foundation.selection.selectable

import androidx.compose.foundation.clickable

import androidx.compose.foundation.border

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

/* ---------- History ---------- */

@Composable
fun HistoryScreen(db: DriveDb, drives: List<Drive>) {
    val units = LocalUnits.current
    val nav = LocalNav.current
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now()
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val tags = remember(drives) { Tags.used(drives) }
    if (tag != null && tag !in tags) tag = null
    val shown = remember(drives, tag) { if (tag == null) drives else drives.filter { it.tag == tag } }
    // The months you can step through: from the first drive to this one.
    val last = YearMonth.from(today)
    val first = drives.minOfOrNull { it.startedAt }?.let { YearMonth.from(dateOf(it, zone)) }?.coerceAtMost(last) ?: last
    var monthText by rememberSaveable { mutableStateOf((drives.maxOfOrNull { it.startedAt }?.let { YearMonth.from(dateOf(it, zone)) } ?: last).toString()) }
    val month = YearMonth.parse(monthText).coerceIn(first, last)
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    fun go(m: YearMonth) { monthText = m.toString(); picked = null }
    val inMonth = remember(shown, month) { shown.filter { YearMonth.from(dateOf(it.startedAt, zone)) == month } }
    val days = remember(inMonth, month) { Insights.byDay(inMonth, month, zone) }
    if (picked != null && picked !in days) picked = null
    val list = remember(inMonth, picked) { if (picked == null) inMonth else inMonth.filter { dateOf(it.startedAt, zone).dayOfMonth == picked } }
    val groups = remember(list) { Insights.byWeek(list, today, zone) }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.tab_history)) {
            if (drives.isNotEmpty()) RoundButton(R.drawable.ic_report, stringResource(R.string.report_open)) { nav.go(Screen.Report) }
        }
        if (drives.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                StateView(
                    R.drawable.ic_history, stringResource(R.string.empty_drives_title), stringResource(R.string.empty_history_text),
                    Modifier.padding(bottom = 80.dp), art = { KmStone(0.0, 72.dp) },
                    action = stringResource(R.string.empty_history_action),
                ) { nav.tab(Tab.Drive) }
            }
            return
        }
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Space.Edge, end = Space.Edge, bottom = Space.Section),
            verticalArrangement = Arrangement.spacedBy(Space.Gap),
        ) {
            if (tags.isNotEmpty()) item(key = "tags") {
                ChipRow {
                    Chip(stringResource(R.string.all), tag == null) { tag = null }
                    tags.forEach { t -> Chip(t, t == tag) { tag = t } }
                }
            }
            item(key = "calendar") {
                HeatCalendar(
                    month, inMonth, days, picked, today,
                    before = if (month > first) ({ go(month.minusMonths(1)) }) else null,
                    after = if (month < last) ({ go(month.plusMonths(1)) }) else null,
                ) { d -> picked = if (picked == d) null else d }
            }
            if (inMonth.isEmpty()) item(key = "none") {
                if (shown.isEmpty()) StateView(R.drawable.ic_history, stringResource(R.string.empty_tag_title), stringResource(R.string.empty_tag_text),
                    action = stringResource(R.string.show_all)) { tag = null }
                else Muted(stringResource(R.string.history_month_none), Modifier.padding(horizontal = Space.x1), style = Type.Body)
            }
            val day = picked
            if (day != null) item(key = "day") {
                Row(Modifier.animateItem().padding(top = Space.x2, start = Space.x1), verticalAlignment = Alignment.CenterVertically) {
                    Heading(month.atDay(day).format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)), Modifier.weight(1f))
                    Text(
                        stringResource(R.string.history_whole_month), Modifier.clip(Corner.Full).clickable(role = Role.Button) { picked = null }
                            .padding(horizontal = Space.x2, vertical = Space.x3),
                        color = C.link, style = Type.LabelStrong,
                    )
                }
            }
            groups.forEach { g ->
                if (day == null) item(key = "week:" + g.title) {
                    Row(Modifier.animateItem().padding(top = Space.x3, start = Space.x1, end = Space.x1), verticalAlignment = Alignment.Bottom) {
                        Heading(g.title, Modifier.weight(1f))
                        Figure(distance(g.metres, units), units.label, grown(NumSize.Small))
                    }
                }
                items(g.drives, key = { it.id }) { d -> Box(Modifier.animateItem()) { DriveRow(db, d) { nav.go(Screen.DriveDetail(it)) } } }
            }
        }
    }
}

/**
 * A month as a calendar: each day tinted highway yellow by how far you drove, brighter for more.
 * Tapping a day with drives picks it; tapping it again lets it go.
 */
@Composable
private fun HeatCalendar(
    month: YearMonth, drives: List<Drive>, days: Map<Int, Double>, picked: Int?, today: LocalDate,
    before: (() -> Unit)?, after: (() -> Unit)?, onPick: (Int) -> Unit,
) {
    val units = LocalUnits.current
    val most = days.values.maxOrNull() ?: 0.0
    val name = month.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
    // A sideways swipe across the calendar turns the month, as the arrows do.
    val swipe = Modifier.pointerInput(before != null, after != null) {
        var moved = 0f
        detectHorizontalDragGestures(
            onDragStart = { moved = 0f },
            onDragEnd = {
                val far = 56.dp.toPx()
                if (moved > far) before?.invoke() else if (moved < -far) after?.invoke()
            },
        ) { _, dx -> moved += dx }
    }
    Card(swipe, padding = Space.x3) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_back, stringResource(R.string.month_before), enabled = before != null) { before?.invoke() }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$name ${month.year}", style = Type.Heading, textAlign = TextAlign.Center)
                Muted(
                    if (drives.isEmpty()) stringResource(R.string.home_month_none)
                    else "${driveCount(drives.size)}$SEP${distance(drives.sumOf { it.totals.distanceM }, units, short = true)} ${units.label}",
                    align = TextAlign.Center,
                )
            }
            RoundButton(R.drawable.ic_next, stringResource(R.string.month_after), enabled = after != null) { after?.invoke() }
        }
        Spacer(Modifier.height(Space.x3))
        Row {
            DayOfWeek.entries.forEach { d ->
                Text(d.getDisplayName(java.time.format.TextStyle.NARROW, Locale.ENGLISH), Modifier.weight(1f), color = C.muted, style = Type.LabelStrong, textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.height(Space.x1))
        val lead = month.atDay(1).dayOfWeek.value - 1
        val cells = lead + month.lengthOfMonth()
        val spoken = stringResource(R.string.history_day_spoken)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (week in 0 until (cells + 6) / 7) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (col in 0 until 7) {
                    val n = week * 7 + col - lead + 1
                    Box(Modifier.weight(1f).height(40.dp.shown)) {
                        if (n in 1..month.lengthOfMonth()) {
                            val date = month.atDay(n)
                            val metres = days[n] ?: 0.0
                            val level = Insights.heat(metres, most)
                            val on = n == picked
                            val back = when {
                                on -> C.text
                                level > 0 -> lerp(C.raised, Highway, HEAT[level])
                                date.isAfter(today) -> Color.Transparent
                                else -> C.raised
                            }
                            val ink = when {
                                on -> C.bg
                                level >= 3 -> Ink
                                level > 0 -> C.text
                                date.isAfter(today) -> C.muted.copy(alpha = 0.6f)
                                else -> C.muted
                            }
                            Box(
                                Modifier.fillMaxSize().clip(Corner.S).background(back)
                                    .then(if (date == today && !on) Modifier.border(1.5.dp, C.text, Corner.S) else Modifier)
                                    .then(if (level > 0) Modifier.selectable(on, role = Role.RadioButton) { onPick(n) } else Modifier)
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = if (level > 0) "${date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH))}, " +
                                            spoken.format(distance(metres, units), units.spoken) else date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH))
                                    },
                                contentAlignment = Alignment.Center,
                            ) { FitText(n.toString(), ink, Type.LabelStrong) }
                        }
                    }
                }
            }
        }
        // Less … more, so the tint reads as a scale and not as a mark.
        Row(Modifier.padding(top = Space.x3).clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Muted(stringResource(R.string.history_less))
            Box(Modifier.size(14.dp).background(C.raised, RoundedCornerShape(4.dp)))
            for (l in 1..4) Box(Modifier.size(14.dp).background(lerp(C.raised, Highway, HEAT[l]), RoundedCornerShape(4.dp)))
            Muted(stringResource(R.string.history_more))
        }
    }
}

/** The tint of each heat level on the calendar, from none to the month's longest day. */
private val HEAT = floatArrayOf(0f, 0.35f, 0.6f, 0.82f, 1f)

/** One drive in a list: its route, name, when, and how far. */
@Composable
fun DriveRow(db: DriveDb, d: Drive, shared: Boolean = true, onOpen: ((Long) -> Unit)?) {
    val units = LocalUnits.current
    val points by produceState(Thumbs.get(d.id) ?: emptyList(), d.id) {
        if (value.isEmpty()) value = withContext(Dispatchers.IO) { db.samplePoints(d.id) }.also { Thumbs.put(d.id, it) }
    }
    Card(padding = Space.x3, onClick = onOpen?.let { { it(d.id) } }, onClickLabel = stringResource(R.string.open)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
            Box(Modifier.size(64.dp).then(if (shared) Modifier.shared("route-${d.id}") else Modifier).clip(Corner.S).background(C.bg)) {
                if (points.isEmpty()) Placeholder(Modifier.fillMaxSize())
                else RouteSketch(points, Modifier.fillMaxSize(), small = true)
            }
            val big = LocalDensity.current.fontScale > LARGE_TEXT
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(d.name, style = Type.BodyStrong, maxLines = if (big) 3 else 2, overflow = TextOverflow.Ellipsis)
                // Short of room the weekday goes first, and the parts never break inside. On a narrow
                // phone the tag takes its own line, so it is never cut off or left after a stray dot.
                val sizing = LocalSizing.current
                val nb = { t: String -> t.replace(' ', '\u00A0') }
                Muted(
                    listOfNotNull("${nb(day(d.startedAt, short = sizing.compact))},\u00A0${nb(time(d.startedAt))}", d.tag?.let(nb))
                        .joinToString(if (sizing.narrow) "\n" else SEP),
                    maxLines = if (big) Int.MAX_VALUE else 2,
                )
                // With large text the distance and time go under the name, which then has the row's width.
                if (big) Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    Figure(distance(d.totals.distanceM, units), units.label, grown(NumSize.Row), (if (shared) Modifier.shared("dist-${d.id}") else Modifier))
                    Muted(shownDuration(d.activeMs), maxLines = 1)
                }
            }
            if (!big) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Figure(distance(d.totals.distanceM, units), units.label, grown(NumSize.Row), (if (shared) Modifier.shared("dist-${d.id}") else Modifier))
                Muted(shownDuration(d.activeMs), maxLines = 1)
            }
        }
    }
}

/** Small route pictures already read from storage. A finished route never changes. */
internal object Thumbs {
    private val kept = android.util.LruCache<Long, List<TrackPoint>>(200)
    fun get(id: Long): List<TrackPoint>? = kept.get(id)
    fun put(id: Long, points: List<TrackPoint>) {
        if (points.isNotEmpty()) kept.put(id, points)
    }
}

/* ---------- Stats ---------- */

@Composable
fun StatsScreen(drives: List<Drive>, garage: GarageData) {
    val units = LocalUnits.current
    val nav = LocalNav.current
    var period by rememberSaveable { mutableStateOf(Period.Month) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    val report = remember(drives, period, today) { Insights.report(drives, period, today, zone) }
    val inside = remember(drives, period, today) { Insights.within(drives, period, today, zone) }
    val difference = remember(drives, period, today) { Insights.difference(drives, period, today, zone) }

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.tab_stats))
        if (drives.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                StateView(R.drawable.ic_stats, stringResource(R.string.empty_stats_title), stringResource(R.string.empty_stats_text), Modifier.padding(bottom = 80.dp))
            }
            return
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.Edge).padding(bottom = Space.Section),
            verticalArrangement = Arrangement.spacedBy(Space.Gap),
        ) {
            Choices(Period.entries, period, { stringResource(it.label()) }) { period = it }
            PeriodSummary(report, period, difference)
            if (inside.isNotEmpty()) {
                Card { WhenYouDrive(remember(inside) { Insights.whenDriven(inside, zone) }) }
                val tags = remember(inside) { Insights.shares(inside) { it.tag } }
                if (tags.any { it.first != null }) Card {
                    Heading(stringResource(R.string.stats_what_for), Modifier.padding(bottom = Space.x3))
                    val none = stringResource(R.string.stats_no_tag)
                    // Each tag in its own colour, the same as on the report, the PDF and the tag picker.
                    val order = remember(drives) { drives.map { it.tag }.distinct() }
                    Split(tags.map { (it.first ?: none) to it.second }, tags.map { Color(Logbook.tagColor(it.first, order)) })
                }
                val vehicles = remember(inside) { Insights.shares(inside) { it.vehicleId } }
                if (vehicles.size > 1) Card {
                    Heading(stringResource(R.string.stats_which_vehicle), Modifier.padding(bottom = Space.x3))
                    val other = stringResource(R.string.stats_no_vehicle)
                    Split(vehicles.map { (id, m) -> (garage.vehicles.firstOrNull { it.id == id }?.name ?: other) to m })
                }
            }
            Card(padding = 0.dp) {
                ListRow(
                    stringResource(R.string.roads_title), icon = R.drawable.ic_map, detail = stringResource(R.string.roads_detail),
                    onClick = { nav.go(Screen.Roads) },
                ) { RowValue() }
            }
        }
    }
}

/** The period at a glance: its stone, how many drives and how long, the longest and fastest, and the change. */
@Composable
private fun PeriodSummary(report: Report, period: Period, difference: Double?) {
    val units = LocalUnits.current
    Row(
        Modifier.padding(horizontal = Space.x1, vertical = Space.x2),
        verticalAlignment = if (LocalDensity.current.fontScale > LARGE_TEXT) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.x4),
    ) {
        KmStone(report.metres, 64.dp.shown, shown = distance(rolling(report.metres, key = report.title to report.metres), units, short = true))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(report.title, style = Type.Heading)
            if (report.drives == 0) Muted(stringResource(R.string.empty_period))
            else {
                Muted("${driveCount(report.drives)}$SEP${shownDuration(report.activeMs)}")
                Muted(stringResource(R.string.stats_longest_top, distance(report.longestM, units), units.label, speed(report.topMps, units), units.speed))
            }
            if (difference != null && abs(difference) >= 1000) Text(
                stringResource(
                    if (difference > 0) R.string.stats_more else R.string.stats_less,
                    distance(abs(difference), units, short = true), units.label,
                    stringResource(when (period) { Period.Week -> R.string.stats_last_week; Period.Month -> R.string.stats_last_month; Period.Year -> R.string.stats_last_year }),
                ),
                color = C.link, style = Type.LabelStrong,
            )
        }
    }
}

/** A row for each day of the week and a cell for each hour, brighter where more drives start. */
@Composable
private fun WhenYouDrive(grid: List<IntArray>) {
    val most = grid.maxOf { it.max() }
    val busiest = Insights.busiest(grid)
    val said = busiest?.let { (day, hour) ->
        stringResource(R.string.stats_busiest, day.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH), hourRange(hour))
    }
    Heading(stringResource(R.string.stats_when))
    if (said != null) Muted(said, Modifier.padding(top = 2.dp, bottom = Space.x3))
    // The day names grow with the text size, so large text is not cut to "Mo".
    val names = (36.dp * LocalDensity.current.fontScale).coerceAtMost(64.dp)
    Column(Modifier.clearAndSetSemantics { if (said != null) contentDescription = said }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        DayOfWeek.entries.forEachIndexed { i, day ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(day.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH), Modifier.width(names), color = C.muted, style = Type.Label, maxLines = 1)
                for (h in 0 until 24) {
                    val level = Insights.heat(grid[i][h].toDouble(), most.toDouble())
                    Box(Modifier.weight(1f).height(14.dp).background(if (level == 0) C.raised else lerp(C.raised, Highway, HEAT[level]), RoundedCornerShape(3.dp)))
                }
            }
        }
        Row(Modifier.padding(start = names + 2.dp, top = 2.dp)) {
            listOf("12 AM", "6 AM", "12 PM", "6 PM").forEach { FitText(it, C.muted, Type.Label, Modifier.weight(1f).padding(end = 4.dp)) }
        }
    }
}

/** "8–9 AM", "11 AM–12 PM": the hour a drive starts in. */
fun hourRange(hour: Int): String {
    fun h(x: Int) = if (x % 12 == 0) 12 else x % 12
    fun half(x: Int) = if (x % 24 < 12) "AM" else "PM"
    val next = hour + 1
    return if (half(hour) == half(next)) "${h(hour)}–${h(next)} ${half(next)}" else "${h(hour)} ${half(hour)}–${h(next)} ${half(next)}"
}

/** One bar split by share of distance, and a key with each share's name and percentage. */
@Composable
private fun Split(parts: List<Pair<String, Double>>, own: List<Color>? = null) {
    val shown = if (parts.size <= SPLIT_MOST) parts
    else parts.take(SPLIT_MOST - 1) + (stringResource(R.string.stats_other) to parts.drop(SPLIT_MOST - 1).sumOf { it.second })
    val total = shown.sumOf { it.second }
    val colors = own?.let { o -> shown.indices.map { if (it < SPLIT_MOST - 1 || parts.size <= SPLIT_MOST) o[it] else C.bar } } ?: listOf(C.text, Highway, C.slow, C.mid, C.bar)
    Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        shown.forEachIndexed { i, (_, m) -> Box(Modifier.weight((m / total).toFloat().coerceAtLeast(0.01f)).fillMaxHeight().background(colors[i])) }
    }
    FlowRow(Modifier.padding(top = Space.x3), horizontalArrangement = Arrangement.spacedBy(Space.x4), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        shown.forEachIndexed { i, (name, m) ->
            val pct = Math.round(100 * m / total)
            Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(10.dp).background(colors[i], RoundedCornerShape(3.dp)))
                Text(name, style = Type.LabelStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                Muted("$pct%")
            }
        }
    }
}

private const val SPLIT_MOST = 5

fun Period.label() = when (this) {
    Period.Week -> R.string.period_week
    Period.Month -> R.string.period_month
    Period.Year -> R.string.period_year
}

/* ---------- Settings ---------- */

@Composable
fun SettingsScreen(db: DriveDb, prefs: Prefs, o: Options, library: Library, visits: Int) {
    val drives = library.drives
    val nothing = drives.isEmpty() && library.garage.vehicles.isEmpty() && library.places.isEmpty()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val nav = LocalNav.current
    val say = rememberSay()
    val batteryOk = remember(visits) { batteryIsFree(context) }
    val precise = remember(visits) { RecordingService.canUseLocation(context) }
    val notifyOk = remember(visits) { context.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled() }
    val words = Words(context)
    var sheet by remember { mutableStateOf<DataSheet?>(null) }
    val backups by Backups.setup(context).collectAsState()
    DataSheets(sheet, db) { sheet = it }

    val gpsOn = remember(visits) { context.getSystemService(android.location.LocationManager::class.java).isLocationEnabled }
    val saver = rememberGpsSleeps()
    val ready = Readiness(gpsOn, precise, saver, batteryOk, notifyOk)
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.x2),
        ) {
            TopBar(stringResource(R.string.tab_settings))
            Column(Modifier.padding(horizontal = Space.Edge), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            ReadyCheck(ready)
            // The map: what it shows and which way it turns, with a picture of the choice.
            SectionLabel(stringResource(R.string.settings_group_map), Modifier.padding(top = Space.x4))
            Card(padding = 0.dp) {
                MapPreview(o.showMap, o.northUp)
                // When OpenFreeMap has stopped answering, the row says so, since turning the map off is the way round it.
                val mapDown by MapService.down.collectAsState()
                SwitchRow(
                    stringResource(R.string.settings_map), o.showMap, R.drawable.ic_map,
                    stringResource(if (mapDown && o.showMap) R.string.settings_map_down else R.string.settings_map_detail),
                ) { v ->
                    prefs.change { it.copy(showMap = v) }
                }
                Rule()
                SwitchRow(stringResource(R.string.settings_north_up), o.northUp, R.drawable.ic_compass_north, stringResource(R.string.settings_north_up_detail)) { v ->
                    prefs.change { it.copy(northUp = v) }
                }
            }
            SectionLabel(stringResource(R.string.settings_group_drive), Modifier.padding(top = Space.x4))
            Card(padding = 0.dp) {
                SwitchRow(stringResource(R.string.settings_screen_on), o.keepScreenOn, R.drawable.ic_screen) { v -> prefs.change { it.copy(keepScreenOn = v) } }
                Rule()
                SwitchRow(stringResource(R.string.settings_sound), o.startSound, R.drawable.ic_sound) { v -> prefs.change { it.copy(startSound = v) } }
                Rule()
                SwitchRow(stringResource(R.string.settings_auto_pause), o.autoPause, R.drawable.ic_halt, stringResource(R.string.settings_auto_pause_detail)) { v ->
                    prefs.change { it.copy(autoPause = v) }
                }
            }
            SectionLabel(stringResource(R.string.settings_group_look), Modifier.padding(top = Space.x4))
            Card {
                Column(verticalArrangement = Arrangement.spacedBy(Space.x3)) {
                    // A sample of how figures read with these choices.
                    val sample = distance(SAMPLE_M, o.units) + " " + o.units.label + SEP + speed(SAMPLE_MPS, o.units) + " " + o.units.speed + SEP + Garage.money(SAMPLE_COST, o.currency)
                    // Side by side; with large text the sample goes under its label and may wrap.
                    if (LocalDensity.current.fontScale > LARGE_TEXT) Column(Modifier.semantics(mergeDescendants = true) {}) {
                        Muted(stringResource(R.string.settings_reads_as), style = Type.LabelStrong)
                        Text(sample, style = Type.BodyStrong)
                    } else Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                        Muted(stringResource(R.string.settings_reads_as), Modifier.weight(1f), style = Type.LabelStrong)
                        Text(sample, style = Type.BodyStrong, maxLines = 1, softWrap = false)
                    }
                    LookRow(stringResource(R.string.settings_units)) { Choices(Units.entries, o.units, { "${it.label}, ${it.speed}" }, it) { u -> prefs.change { c -> c.copy(units = u) } } }
                    LookRow(stringResource(R.string.settings_money)) { Choices(Currencies, o.currency, { c -> c }, it) { c -> prefs.change { x -> x.copy(currency = c) } } }
                    LookRow(stringResource(R.string.settings_theme)) { Choices(Look.entries, o.look, { l -> stringResource(l.label()) }, it) { l -> prefs.change { x -> x.copy(look = l) } } }
                }
            }
            SectionLabel(stringResource(R.string.settings_data), Modifier.padding(top = Space.x4))
            // Android's own backup is off for privacy, so a new phone starts empty without this.
            PrivateNote()
            val exportAll = {
                    if (drives.isEmpty()) say(words.s(R.string.export_all_none), null, null, null)
                    else scope.launch {
                        try {
                            val files = withContext(Dispatchers.IO) { Share.write(context, listOf(Share.list(drives))) }
                            Share.open(context, files)
                        } catch (e: ActivityNotFoundException) {
                            say(words.s(R.string.problem_no_app), null, null, null)
                        } catch (e: IOException) {
                            say(words.problem(e), null, null, null)
                        }
                    }
            }
            val tiles = @Composable { m: Modifier, row: Int ->
                if (row == 0) {
                    DataTile(
                        stringResource(R.string.backup),
                        when {
                            !backups.ready -> stringResource(R.string.backup_tile_set_up)
                            backups.lastAt == 0L -> stringResource(R.string.backup_detail)
                            else -> stringResource(R.string.backup_tile_last, "${day(backups.lastAt)}, ${time(backups.lastAt)}")
                        },
                        R.drawable.ic_save,
                        // Dark, the page's main action, only while the drives are on this phone alone.
                        if (backups.nightly && backups.ready) stringResource(R.string.backup_nightly_badge) else "", m, dark = !backups.ready,
                    ) { sheet = DataSheet.Backup }
                    DataTile(stringResource(R.string.restore), stringResource(R.string.restore_detail), R.drawable.ic_restore, "", m) {
                        sheet = DataSheet.Restore
                    }
                } else {
                    DataTile(
                        stringResource(R.string.places_title), stringResource(R.string.places_detail), R.drawable.ic_pin,
                        library.places.size.takeIf { it > 0 }?.toString() ?: "", m,
                    ) { nav.go(Screen.Places) }
                    DataTile(stringResource(R.string.export_all_short), stringResource(R.string.export_all_detail), R.drawable.ic_table, "CSV", m) { exportAll() }
                }
            }
            // Two by two; with large text, one under another.
            if (LocalDensity.current.fontScale > LARGE_TEXT) Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                tiles(Modifier.fillMaxWidth(), 0)
                tiles(Modifier.fillMaxWidth(), 1)
            } else Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x2)) { tiles(Modifier.weight(1f).fillMaxHeight(), 0) }
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x2)) { tiles(Modifier.weight(1f).fillMaxHeight(), 1) }
            }
            // The mark above the name and version, and the way to About and the licences.
            Column(
                Modifier.fillMaxWidth().padding(top = Space.x8, bottom = Space.x6),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.x1),
            ) {
                Logo(56)
                Spacer(Modifier.height(Space.x2))
                Text(stringResource(R.string.app_version, BuildConfig.VERSION_NAME), style = Type.Brand, textAlign = TextAlign.Center)
                Muted(stringResource(R.string.about_line), align = TextAlign.Center)
                Spacer(Modifier.height(Space.x1))
                // A small pill: a way on, not an action, so quieter than the page's buttons.
                Row(
                    Modifier.minimumInteractiveComponentSize()
                        .clip(CircleShape).background(C.raised)
                        .clickable(role = Role.Button) { nav.go(Screen.About) }
                        .heightIn(min = 36.dp).padding(start = Space.x4, end = Space.x3),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x1),
                ) {
                    Text(stringResource(R.string.about_open_hint), style = Type.LabelStrong, color = C.text)
                    Ico(R.drawable.ic_next, 16.dp, C.muted)
                }
            }
            }
        }
    }
}

/** The figures the "Reads as" line shows: a short drive's distance, a town speed and its fuel. */
private const val SAMPLE_M = 5300.0
private const val SAMPLE_MPS = 32 / 3.6
private const val SAMPLE_COST = 41.14

/** A label and its choices side by side; with large text the label goes above. */
@Composable
private fun LookRow(label: String, choices: @Composable (Modifier) -> Unit) {
    if (LocalDensity.current.fontScale > LARGE_TEXT) Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        Text(label, style = Type.BodyStrong)
        choices(Modifier)
    } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
        Text(label, Modifier.width(64.dp), style = Type.BodyStrong)
        choices(Modifier.weight(1f))
    }
}

/** One of the four things to do with your data: a tile with what it is and where it stands. */
@Composable
private fun DataTile(
    title: String, detail: String, icon: Int, value: String, modifier: Modifier,
    dark: Boolean = false, busy: Boolean = false, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val ground = if (dark) Ink else C.card
    val text = if (dark) Color.White else C.text
    val soft = if (dark) Color(0xFFC9D1D4) else C.muted
    Column(
        modifier.pressScale(source).clip(Corner.L).background(ground)
            .clickable(source, null, role = Role.Button, onClick = onClick).padding(Space.x4),
        verticalArrangement = Arrangement.spacedBy(Space.x2),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Ico(icon, IconSize.Regular, if (dark) Highway else C.text)
            Spacer(Modifier.weight(1f))
            if (busy) Working(soft) else if (value.isNotEmpty()) Text(value, style = Type.LabelStrong, color = if (dark) Highway else C.muted)
        }
        Text(title, style = Type.BodyStrong, color = text)
        Text(detail, style = Type.Label, color = soft)
    }
}

/** Says the drives live only here, and how to take them to a new phone. */
@Composable
private fun PrivateNote() {
    val dark = LocalDark.current
    Row(
        Modifier.fillMaxWidth().clip(Corner.L).background(if (dark) Highway.copy(alpha = 0.12f) else Color(0xFFFFF3C4))
            .semantics(mergeDescendants = true) {}.padding(Space.x4),
        horizontalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        Box(Modifier.size(36.dp).background(Highway, CircleShape), contentAlignment = Alignment.Center) {
            Ico(R.drawable.ic_shield, IconSize.Small, Ink)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.data_private_title), style = Type.BodyStrong, color = C.text)
            Text(stringResource(R.string.data_private_text), style = Type.Label, color = if (dark) C.muted else Color(0xFF3D3418))
        }
    }
}

/**
 * A small drawn map, not a real one, so Settings fetches nothing: north up, or turned the way you
 * drive. Faded when the street map is off.
 */
@Composable
private fun MapPreview(showMap: Boolean, northUp: Boolean) {
    val reduce = LocalReduceMotion.current
    val turn by animateFloatAsState(if (northUp) 0f else -28f, Motion.screen(reduce), label = "map turn")
    val faded by animateFloatAsState(if (showMap) 1f else 0.35f, Motion.change(reduce), label = "map off")
    val ground = C.raised
    val block = C.line
    val road = C.card
    val big = Color(0xFFF3D98A)
    val fade = C.card
    Box(Modifier.fillMaxWidth().height(150.dp).clipToBounds().background(ground)) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = turn; scaleX = 1.5f; scaleY = 1.5f; alpha = faded }) {
            val w = size.width
            val h = size.height
            listOf(Offset(0.06f, 0.1f) to Size(0.2f, 0.26f), Offset(0.66f, 0.16f) to Size(0.26f, 0.3f), Offset(0.1f, 0.64f) to Size(0.22f, 0.26f), Offset(0.7f, 0.66f) to Size(0.2f, 0.26f))
                .forEach { (o, z) -> drawRoundRect(block, Offset(o.x * w, o.y * h), Size(z.width * w, z.height * h), CornerRadius(4.dp.toPx())) }
            drawLine(road, Offset(-w * 0.2f, h * 0.52f), Offset(w * 1.2f, h * 0.42f), 12.dp.toPx())
            drawLine(road, Offset(w * 0.46f, -h * 0.2f), Offset(w * 0.53f, h * 1.2f), 9.dp.toPx())
            val curve = Path().apply { moveTo(-w * 0.2f, h * 0.86f); cubicTo(w * 0.3f, h * 0.78f, w * 0.65f, h * 0.95f, w * 1.2f, h * 0.8f) }
            drawPath(curve, big, style = Stroke(7.dp.toPx()))
        }
        // The car, always pointing up the screen.
        Box(Modifier.align(Alignment.Center).size(34.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
            Ico(R.drawable.ic_compass_heading, 20.dp, Ink)
        }
        Text(
            stringResource(if (!showMap) R.string.settings_map_off else if (northUp) R.string.settings_north_up else R.string.settings_turns),
            Modifier.align(Alignment.TopEnd).padding(Space.x3).background(C.card.copy(alpha = 0.92f), Corner.Full).padding(horizontal = Space.x3, vertical = 4.dp),
            style = Type.LabelStrong,
        )
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(40.dp).background(Brush.verticalGradient(listOf(Color.Transparent, fade))))
        // The credit OpenStreetMap's licence asks for, small in the corner; tapped, it opens the licence.
        val context = LocalContext.current
        // At least 48 dp tall to tap, the words kept at the bottom.
        Box(
            Modifier.align(Alignment.BottomStart)
                .clickable(onClickLabel = stringResource(R.string.map_credit_licence), role = Role.Button) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, OSM_COPYRIGHT.toUri())) }
                }
                .heightIn(min = 48.dp).padding(horizontal = Space.x3, vertical = Space.x2),
            contentAlignment = Alignment.BottomStart,
        ) { FitText(stringResource(R.string.map_credit), C.muted, Type.Label.copy(fontSize = 11.sp, lineHeight = 14.sp)) } // whole even with large text
    }
}

/** What stands between Cruise and a well-recorded drive, from the phone's settings. */
data class Readiness(val gpsOn: Boolean, val precise: Boolean, val saverStopsGps: Boolean, val batteryFree: Boolean, val notify: Boolean) {
    val location get() = gpsOn && precise
    val battery get() = batteryFree && !saverStopsGps
    val ready get() = location && battery && notify

    /** The first thing to fix, as a string resource, or null when all is well. */
    val problem: Int? get() = when {
        !gpsOn -> R.string.ready_gps_off
        !precise -> R.string.access_location_fix
        saverStopsGps -> R.string.ready_saver
        !batteryFree -> R.string.problem_battery_text
        !notify -> R.string.problem_notifications_text
        else -> null
    }
}

/**
 * The top of Settings: a highway-yellow card when Cruise is ready to drive, a soft orange one with
 * the first thing to fix when not, and a badge each for location, battery and alerts.
 */
@Composable
private fun ReadyCheck(r: Readiness) {
    val context = LocalContext.current
    val ok = r.ready
    val ground = if (ok) Highway else C.warn.copy(alpha = if (LocalDark.current) 0.18f else 0.12f)
    Column(Modifier.fillMaxWidth().clip(Corner.L).background(ground).padding(Space.Card)) {
        Column(Modifier.padding(start = Space.x1, bottom = Space.x3).semantics(mergeDescendants = true) {}) {
            Text(
                stringResource(if (ok) R.string.settings_ready else R.string.settings_not_ready),
                color = if (ok) Ink else C.warn, style = Type.Heading,
            )
            Text(stringResource(r.problem ?: R.string.settings_ready_text), color = if (ok) ON_YELLOW else C.text, style = Type.Label)
        }
        // Three across; with large text, one under another so the words keep their size.
        val wide = LocalDensity.current.fontScale > LARGE_TEXT
        val badges = @Composable { m: Modifier ->
            Badge(
                stringResource(R.string.access_location),
                stringResource(when { !r.gpsOn -> R.string.off; r.precise -> R.string.access_precise; else -> R.string.access_approximate }),
                r.location, ok, m,
            ) { if (!r.gpsOn) context.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) else openAppSettings(context) }
            Badge(
                stringResource(R.string.access_battery),
                stringResource(when { r.saverStopsGps -> R.string.access_saver; r.batteryFree -> R.string.access_unrestricted; else -> R.string.access_restricted }),
                r.battery, ok, m,
            ) { when { r.saverStopsGps -> openBatterySaver(context); !r.batteryFree -> askForBattery(context); else -> openAppSettings(context) } }
            Badge(
                stringResource(R.string.access_alerts), stringResource(if (r.notify) R.string.on else R.string.off),
                r.notify, ok, m,
            ) { openNotificationSettings(context) }
        }
        if (wide) Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) { badges(Modifier.fillMaxWidth()) }
        else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x2)) { badges(Modifier.weight(1f)) }
    }
}

/** A tick when it is right, a "!" when not; ink on the yellow card. */
@Composable
private fun Mark(ok: Boolean, onYellow: Boolean) =
    Box(Modifier.size(20.dp).background(if (!ok) C.warn else if (onYellow) Ink else C.good, CircleShape), contentAlignment = Alignment.Center) {
        if (ok) Ico(R.drawable.ic_check, 14.dp, if (onYellow) Highway else C.card)
        // A mark, not words: it keeps its size inside the circle whatever the font setting.
        else Text("!", color = C.card, style = Type.LabelStrong.copy(fontSize = (13f / LocalDensity.current.fontScale).sp, lineHeight = (14f / LocalDensity.current.fontScale).sp))
    }

/** One permission: its name and state, marked right or not. Tapping opens where to change it. */
@Composable
private fun Badge(name: String, state: String, ok: Boolean, onYellow: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val ground = if (onYellow) Color.White.copy(alpha = 0.55f) else C.card
    val nameColor = if (onYellow) ON_YELLOW else C.muted
    val stateColor = if (onYellow) Ink else if (ok) C.text else C.warn
    val base = modifier.pressScale(source).clip(RoundedCornerShape(16.dp)).background(ground)
        .clickable(source, null, role = Role.Button, onClickLabel = stringResource(R.string.action_settings), onClick = onClick)
        .semantics(mergeDescendants = true) {}
    if (LocalDensity.current.fontScale > LARGE_TEXT) {
        Row(base.padding(Space.x3), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
            Mark(ok, onYellow)
            Column(Modifier.weight(1f)) {
                Text(name, color = nameColor, style = Type.Label)
                Text(state, color = stateColor, style = Type.LabelStrong)
            }
        }
        return
    }
    Column(base.fillMaxHeight().padding(horizontal = Space.x2 + 2.dp, vertical = Space.x3), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Mark(ok, onYellow)
        Text(name, color = nameColor, style = Type.Label, maxLines = 2)
        // One line that shrinks as far as it must, so "Unrestricted" is neither broken in two nor cut.
        androidx.compose.foundation.text.BasicText(
            state, style = Type.LabelStrong.copy(color = stateColor), maxLines = 1,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = Type.LabelStrong.fontSize, stepSize = 0.25.sp),
        )
    }
}

/** Quieter words on the highway-yellow card: a dark olive that keeps well over 7:1 on it. */
val ON_YELLOW = Color(0xFF3B3000)

fun Look.label() = when (this) {
    Look.Phone -> R.string.theme_auto
    Look.Light -> R.string.theme_light
    Look.Dark -> R.string.theme_dark
}

/** Text for places that are not in a composable, such as work finished in the background. */
class Words(private val context: Context) {
    fun s(id: Int, vararg args: Any): String = context.getString(id, *args)
    fun p(id: Int, n: Int, vararg args: Any): String = context.resources.getQuantityString(id, n, *args)

    /** What went wrong with a file, and what to do. */
    fun problem(e: Exception): String = when {
        e is NotABackup -> s(
            when (e.problem) {
                BackupProblem.NotCruise -> R.string.restore_not_cruise
                BackupProblem.Newer -> R.string.restore_newer
                BackupProblem.Damaged -> R.string.restore_damaged
                BackupProblem.Incomplete -> R.string.restore_incomplete
            }
        )
        e is WrongPassword -> s(R.string.restore_wrong_password)
        e is ActivityNotFoundException -> s(R.string.problem_no_app)
        (e.message ?: "").contains("ENOSPC") || (e.message ?: "").contains("No space", true) -> s(R.string.problem_storage_full)
        else -> s(R.string.problem_file)
    }
}

