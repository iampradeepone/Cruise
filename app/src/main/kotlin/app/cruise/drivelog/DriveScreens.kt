package app.cruise.drivelog

import java.util.Locale
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.Image
import androidx.compose.animation.animateColorAsState
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Offset

import androidx.compose.ui.draw.drawBehind

import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.animation.core.animateFloatAsState

import androidx.compose.runtime.derivedStateOf

import androidx.compose.ui.platform.LocalDensity

import android.content.ActivityNotFoundException
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Detail(val drive: Drive, val points: List<TrackPoint>) {
    val stops = Insights.stops(points)
    val series = Insights.speedSeries(points)
    val replay = Replay(points, drive.totals.distanceM)
    /** The clock times the speed chart runs between: its first and last reading with a speed. */
    private val timed = points.filter { it.used && it.speedMps != null }
    val chartFrom = timed.firstOrNull()?.timeMs ?: drive.startedAt
    val chartTo = timed.lastOrNull()?.timeMs ?: drive.startedAt

    /** The speed the chart draws at [mark], from 0 to 1 along it. */
    fun speedAt(mark: Float): Double {
        val k = mark.coerceIn(0f, 1f) * series.lastIndex
        val i = k.toInt().coerceAtMost(series.lastIndex - 1)
        return series[i] + (series[i + 1] - series[i]) * (k - i)
    }
}

/** The map's height on the drive screen. */
private val MAP = 400.dp

/** What covers the map at its top and bottom (the buttons, the legend), and the room the map leaves round a route. */
private val MAP_BAR = 72.dp
private val MAP_EDGE = 40.dp

/** How long the map may take to draw before it is shown anyway. */
private const val MAP_WAIT_MS = 1500L

@Composable
fun DriveScreen(db: DriveDb, id: Long, library: Library, options: Options) {
    val scope = rememberCoroutineScope()
    val units = LocalUnits.current
    val nav = LocalNav.current
    val undo = LocalUndo.current
    val haptics = rememberHaptics()
    val changes by db.changes.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    var place by remember { mutableStateOf<Spot?>(null) }
    val data by produceState<Detail?>(null, id, changes) {
        val found = withContext(Dispatchers.Default) { db.drive(id)?.let { Detail(it, value?.points ?: db.points(id)) } }
        if (found == null) nav.back() else value = found
    }
    val detail = data
    if (detail == null) {
        DriveLoading()
        return
    }
    val d = detail.drive
    val garage = library.garage
    val deleted = stringResource(R.string.drive_deleted)
    val undoWord = stringResource(R.string.undo)

    val scroll = rememberScrollState()
    val large = LocalDensity.current.fontScale > LARGE_TEXT
    // A moment picked on the speed chart, from 0 to 1 along it; the car on the map shows where it was.
    var mark by rememberSaveable(id) { mutableStateOf<Float?>(null) }
    val moment = mark?.takeIf { detail.replay.playable }?.let { detail.replay.atTime(detail.chartFrom + ((detail.chartTo - detail.chartFrom) * it).toLong()) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth().height(MAP).shared("route-$id")) {
                // While the drive grows out of its row, the map would be drawn tiny and zoomed far into the
                // route, a thick blue bar for a moment. The sketch stands in until the movement ends.
                val growing = LocalAnimated.current?.transition?.isRunning == true
                // The map fades in once it has drawn the route, over a sketch drawn just as it will
                // draw it, so the route holds still and the streets appear beneath it. Without the
                // internet the map never settles, so after a moment it comes anyway.
                var mapReady by remember(id) { mutableStateOf(false) }
                LaunchedEffect(id) {
                    kotlinx.coroutines.delay(MAP_WAIT_MS)
                    mapReady = true
                }
                val mapAlpha by animateFloatAsState(if (growing || !mapReady) 0f else 1f, Motion.change(LocalReduceMotion.current), label = "map in")
                if (!options.showMap) RouteSketch(detail.points, Modifier.fillMaxSize().statusBarsPadding().padding(top = 48.dp, bottom = 40.dp))
                else if (mapAlpha < 1f) RouteSketch(detail.points, Modifier.fillMaxSize(), asMap = MapEdges(MAP_EDGE, MAP_BAR + MAP_EDGE, MAP_EDGE, MAP_BAR + MAP_EDGE))
                if (options.showMap) CruiseMap(
                    stringResource(R.string.map_route_label), Modifier.fillMaxSize().graphicsLayer { alpha = mapAlpha }, route = detail.points, top = MAP_BAR, bottom = MAP_BAR,
                    credit = false, car = moment?.let { Here(it.lat, it.lon, it.bearing) }, onReady = { mapReady = true },
                )
                Fades(top = 96.dp, bottom = 0.dp)
                if (options.showMap) {
                    MapOffline(Modifier.align(Alignment.BottomStart).padding(bottom = 72.dp))
                    MapLegend(Modifier.align(Alignment.BottomStart).padding(start = Space.Edge, end = Space.Edge + 56.dp + Space.x3, bottom = Space.x4))
                }
                // Replay plays on the map, or on the drawn route when the map is off.
                if (detail.points.count { it.used } > 1) ReplayButton(Modifier.align(Alignment.BottomEnd).padding(end = Space.Edge, bottom = Space.x3)) {
                    nav.go(Screen.Replay(id))
                }
            }
            // The speed through the drive, right under the route: sliding along it finds that moment on the map.
            if (detail.series.size > 1) Column(
                Modifier.fillMaxWidth().background(C.card).padding(horizontal = Space.Edge, vertical = Space.x3),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                    val m = mark
                    if (m == null) Muted(stringResource(R.string.detail_scrub_hint), Modifier.weight(1f))
                    else {
                        Spacer(Modifier.weight(1f))
                        Text(
                            stringResource(R.string.detail_scrub_at, time(detail.chartFrom + ((detail.chartTo - detail.chartFrom) * m).toLong()), speed(detail.speedAt(m), units), units.speed),
                            style = Type.LabelStrong,
                        )
                    }
                }
                val point = stringResource(R.string.replay_point)
                Box(
                    Modifier.fillMaxWidth().height(88.dp).padding(top = Space.x2)
                        .pointerInput(detail.series) { detectTapGestures { mark = (it.x / size.width).coerceIn(0f, 1f) } }
                        .pointerInput(detail.series) {
                            detectHorizontalDragGestures(onDragStart = { mark = (it.x / size.width).coerceIn(0f, 1f) }) { change, _ ->
                                mark = (change.position.x / size.width).coerceIn(0f, 1f)
                            }
                        }
                        .semantics {
                            contentDescription = point
                            progressBarRangeInfo = ProgressBarRangeInfo(mark ?: 0f, 0f..1f)
                            setProgress { mark = it.coerceIn(0f, 1f); true }
                        },
                ) { SpeedChart(detail.series, d.totals.maxSpeedMps, Modifier.fillMaxSize(), mark) }
                Row(Modifier.fillMaxWidth().padding(top = Space.x1), horizontalArrangement = Arrangement.SpaceBetween) {
                    Muted(time(d.startedAt))
                    d.endedAt?.let { Muted(time(it)) }
                }
            }
            Column(
                Modifier.padding(horizontal = Space.Edge).padding(top = Space.Gap).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(Space.Gap),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x4)) {
                    KmStone(d.totals.distanceM, 72.dp.shown, Modifier.shared("dist-$id"))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.x1)) {
                        Title(d.name, maxLines = 3)
                        Muted("${day(d.startedAt)}, ${time(d.startedAt)}", style = Type.Body)
                    }
                }
                TagPick(library.drives, d.tag) { t -> scope.launch(Dispatchers.IO) { db.setTag(id, t) } }
                Card {
                    val total = stringResource(R.string.stat_total)
                    val moving = stringResource(R.string.stat_moving)
                    val average = stringResource(R.string.stat_average)
                    val top = stringResource(R.string.stat_top)
                    if (large) {
                        Row {
                            Stat(total, clock(d.activeMs), modifier = Modifier.weight(1f))
                            Stat(moving, clock(d.totals.movingMs), modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(Space.x4))
                        Row {
                            Stat(average, speed(d.averageMps, units), units.speed, Modifier.weight(1f))
                            Stat(top, speed(d.totals.maxSpeedMps, units), units.speed, Modifier.weight(1f))
                        }
                    } else Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                        Stat(total, clock(d.activeMs), modifier = Modifier.weight(1f), size = NumSize.Row)
                        Stat(moving, clock(d.totals.movingMs), modifier = Modifier.weight(1f), size = NumSize.Row)
                        Stat(average, speed(d.averageMps, units), units.speed, Modifier.weight(1f), size = NumSize.Row)
                        Stat(top, speed(d.totals.maxSpeedMps, units), units.speed, Modifier.weight(1f), size = NumSize.Row)
                    }
                }
                val vehicle = garage.vehicles.firstOrNull { it.id == d.vehicleId }
                val economy = vehicle?.let { v -> Garage.economy(garage.fills.filter { it.vehicleId == v.id }) }
                if (vehicle != null && economy != null) Card {
                    Row {
                        Stat(stringResource(R.string.fuel_cost), Garage.money(economy.costPerMetre * d.totals.distanceM, options.currency), modifier = Modifier.weight(1f))
                        Stat(stringResource(R.string.fuel_used), String.format(java.util.Locale.US, "%.1f", d.totals.distanceM / economy.metresPerUnit), vehicle.fuel.unit, Modifier.weight(1f))
                    }
                    Muted(stringResource(R.string.fuel_estimate, vehicle.name), Modifier.padding(top = Space.x3))
                }
                if (garage.vehicles.size > 1 || garage.vehicles.isNotEmpty() && vehicle == null) VehiclePick(garage, vehicle, inset = false) { v ->
                    scope.launch(Dispatchers.IO) { db.setVehicle(id, v.id) }
                }
                val still = (d.activeMs - d.totals.movingMs).coerceAtLeast(0)
                // Waits under a minute (traffic lights, junctions) are too short to list as stops.
                val waits = (still - detail.stops.sumOf { it.lengthMs }).coerceAtLeast(0)
                Card {
                    Row(Modifier.padding(bottom = Space.x3), verticalAlignment = Alignment.CenterVertically) {
                        Heading(stringResource(R.string.along_the_way), Modifier.weight(1f))
                        // All the time not moving, so it adds up with Total time and Moving above.
                        if (still >= 60_000) Muted(stringResource(R.string.stopped_for, clock(still)))
                    }
                    Moment(d.from?.let { stringResource(R.string.left_place, it.name) } ?: stringResource(R.string.set_off), d.startedAt, C.text, last = false,
                        onName = d.start?.takeIf { d.from == null }?.let { { place = it } })
                    detail.stops.forEach { Moment(stringResource(R.string.stopped, clock(it.lengthMs)), it.atMs, C.slow, last = false) }
                    Moment(d.to?.let { stringResource(R.string.arrived_place, it.name) } ?: stringResource(R.string.arrived), d.endedAt ?: d.startedAt, C.fast, last = true,
                        onName = d.end?.takeIf { d.to == null }?.let { { place = it } })
                    if (waits >= 30_000) Muted(
                        stringResource(if (detail.stops.isEmpty()) R.string.short_waits else R.string.short_waits_more, clock(waits)),
                        Modifier.padding(top = Space.x3),
                    )
                }
                val export = @Composable { m: Modifier -> Button(stringResource(R.string.export), m, kind = Kind.Second, icon = R.drawable.ic_share) { nav.go(Screen.Export(id)) } }
                val delete = @Composable { m: Modifier ->
                    Button(stringResource(R.string.delete_drive), m, kind = Kind.Danger) {
                        haptics(HapticFeedbackType.LongPress)
                        nav.back()
                        undo?.delete("drive:$id", deleted, undoWord) { db.delete(id) }
                    }
                }
                // One above the other: side by side, "Export drive" no longer fits on most phones.
                export(Modifier.padding(top = Space.x3))
                delete(Modifier)
                Spacer(Modifier.height(Space.Section))
            }
        }
        // Over the map the buttons float. Once the map has scrolled away, the bar turns solid and
        // names the drive, so the buttons never sit on top of the numbers.
        val past = with(LocalDensity.current) { (MAP - 140.dp).toPx() }
        val solid by remember { derivedStateOf { scroll.value > past } }
        val shade by animateFloatAsState(if (solid) 1f else 0f, Motion.change(LocalReduceMotion.current), label = "bar")
        val line = C.line
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier.matchParentSize().graphicsLayer { alpha = shade }.background(C.bg)
                    .drawBehind { drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            )
            TopBar(d.name.takeIf { solid }, onBack = { nav.back() }) {
                RoundButton(R.drawable.ic_edit, stringResource(R.string.rename)) { naming = true }
            }
        }
    }

    if (naming) RenameSheet(d, detail.points, library.drives, onDismiss = { naming = false }) { name ->
        val chosen = name.trim().ifEmpty { null }
        scope.launch(Dispatchers.IO) { db.rename(id, if (chosen == d.usualName) null else chosen) }
    }
    place?.let { spot -> PlaceSheet(db, null, spot, library.places, options) { place = null } }
}

/** The key to the route's colours, small enough to sit on the map. */
@Composable
private fun MapLegend(modifier: Modifier = Modifier) {
    val units = LocalUnits.current
    val c = C
    Row(
        modifier.raised(Corner.Full).padding(horizontal = Space.x3, vertical = Space.x2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x2),
    ) {
        // Like the offline note, it follows the font setting up to 130 % and then stops, so beside the
        // replay button "Over 65 km/h" stays whole instead of shortening to "Ov…".
        val font = LocalDensity.current.fontScale
        val k = minOf(font, 1.3f) / font
        val label = Type.Label.copy(fontSize = Type.Label.fontSize * k, lineHeight = Type.Label.lineHeight * k)
        Muted(stringResource(R.string.legend_slow), style = label, maxLines = 1)
        Box(Modifier.width(if (font > LARGE_TEXT) 32.dp else 56.dp).height(6.dp).background(Brush.horizontalGradient(0f to c.slow, 0.55f to c.mid, 0.85f to c.fast), Corner.Full))
        FitText(stringResource(R.string.legend_fast, speed(65 / 3.6, units), units.speed), C.muted, label, Modifier.weight(1f, fill = false))
    }
}

/** Replay, as a round highway-yellow button on the map. */
@Composable
private fun ReplayButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier.size(56.dp).pressScale(source).shadow(4.dp, CircleShape).background(Highway, CircleShape)
            .clickable(source, null, role = Role.Button, onClick = onClick)
        ,
        contentAlignment = Alignment.Center,
    ) { Ico(R.drawable.ic_play, IconSize.Regular, Ink, label = stringResource(R.string.replay)) }
}

/** Shaped like the drive screen, shown only if reading the drive takes a moment. */
@Composable
internal fun DriveLoading(now: Boolean = false) {
    if (!now && !waited()) return
    Column(Modifier.fillMaxSize()) {
        Placeholder(Modifier.fillMaxWidth().height(MAP), Corner.S)
        Column(Modifier.padding(Space.Edge), verticalArrangement = Arrangement.spacedBy(Space.Gap)) {
            Placeholder(Modifier.fillMaxWidth(0.7f).height(32.dp))
            Placeholder(Modifier.fillMaxWidth(0.4f).height(20.dp))
            Placeholder(Modifier.fillMaxWidth().height(140.dp), Corner.L)
        }
    }
}

/** Lets a map melt into the screen at the top and bottom. */
@Composable
fun Fades(top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp) = Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxWidth().height(top).background(Brush.verticalGradient(listOf(C.bg.copy(alpha = 0.8f), Color.Transparent))))
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottom).background(Brush.verticalGradient(listOf(Color.Transparent, C.bg))))
}

@Composable
private fun Moment(text: String, at: Long, color: Color, last: Boolean, onName: (() -> Unit)? = null) = Row(
    Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x3),
) {
    Column(Modifier.fillMaxHeight().padding(top = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(12.dp).border(3.dp, color, CircleShape))
        if (!last) Box(Modifier.width(2.dp).weight(1f).background(C.line))
    }
    Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else Space.x4)) {
        Text(text, style = Type.BodyStrong)
        if (onName != null) NameLink(onName)
    }
    Muted(time(at), style = Type.Body)
}

/** A sheet with one text field, for naming things. [onSave] returns a problem to show, or null when done. */
@Composable
fun NameSheet(title: String, start: String, button: String, max: Int = 40, label: String = stringResource(R.string.name), onDismiss: () -> Unit, onSave: (String) -> String?) {
    var text by rememberSaveable { mutableStateOf(start) }
    var problem by remember { mutableStateOf<String?>(null) }
    Sheet(title, onDismiss, button, onButton = { close ->
        problem = onSave(text)
        if (problem == null) close()
    }) {
        Field(label, text, error = problem, type = KeyboardType.Text, max = max) {
            text = it
            problem = null
        }
    }
}

private enum class Format(val icon: Int, val title: Int, val detail: Int) {
    Picture(R.drawable.ic_image, R.string.export_picture, R.string.export_picture_for),
    Gpx(R.drawable.ic_history, R.string.export_gpx_short, R.string.export_gpx_for),
    Csv(R.drawable.ic_table, R.string.export_csv_short, R.string.export_csv_for),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(db: DriveDb, id: Long, options: Options) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val units = LocalUnits.current
    val nav = LocalNav.current
    val say = rememberSay()
    var picked by rememberSaveable { mutableStateOf(listOf(Format.Gpx.name)) }
    var shown by rememberSaveable { mutableStateOf(Format.Gpx.name) }
    var busy by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val drive by produceState<Drive?>(null, id) { value = withContext(Dispatchers.IO) { db.drive(id) } }
    // Every format is made once, up front, so the preview and the sizes are the real files.
    val made by produceState<Map<Format, OutFile>?>(null, drive) {
        val d = drive ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val points = db.points(id)
            mapOf(Format.Picture to Share.picture(context, d, points, units, options.showMap), Format.Gpx to Share.gpx(d, points), Format.Csv to Share.csv(d, points))
        }
    }
    val words = Words(context)
    val chosen = Format.entries.filter { it.name in picked }
    val large = LocalDensity.current.fontScale > LARGE_TEXT

    fun attempt(which: String, work: suspend (List<OutFile>) -> Unit) {
        val files = made ?: return
        if (busy != null) return
        if (chosen.isEmpty()) {
            problem = words.s(R.string.export_choose)
            return
        }
        busy = which
        scope.launch {
            try {
                work(chosen.map { files.getValue(it) })
            } catch (e: Exception) {
                say(words.s(R.string.export_failed, words.problem(e)), null, null, null)
            } finally {
                busy = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.export_title), onBack = { nav.back() })
        val d = drive ?: return
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.Edge).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.Gap),
        ) {
            Muted("${d.name} · ${distance(d.totals.distanceM, units)} ${units.label}", style = Type.Body)
            val tile = @Composable { f: Format, m: Modifier ->
                FormatTile(f, f in chosen, m) {
                    picked = if (f in chosen) picked - f.name else picked + f.name
                    if (f !in chosen) shown = f.name
                    else if (shown == f.name) shown = (chosen - f).firstOrNull()?.name ?: shown
                    problem = null
                }
            }
            if (large) Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) { Format.entries.forEach { tile(it, Modifier.fillMaxWidth()) } }
            else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                Format.entries.forEach { tile(it, Modifier.weight(1f).fillMaxHeight()) }
            }
            problem?.let { Text(it, color = C.warn, style = Type.LabelStrong, modifier = Modifier.padding(start = Space.x1)) }
            val files = made
            val preview = chosen.firstOrNull { it.name == shown } ?: chosen.firstOrNull()
            if (files == null) Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { Muted(stringResource(R.string.export_making)) }
            else if (preview != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                    chosen.forEach { f ->
                        val file = files.getValue(f)
                        Chip("${file.name.substringAfterLast('.').uppercase(Locale.ROOT)} · ${size(file.bytes.size)}", f == preview) { shown = f.name }
                    }
                }
                Preview(files.getValue(preview))
            }
            if (Format.Gpx in chosen || Format.Csv in chosen || Format.Picture in chosen && options.showMap) Notice(R.drawable.ic_pin, stringResource(R.string.export_privacy_title), stringResource(R.string.export_privacy), null, tone = C.muted)
            Spacer(Modifier.height(Space.x2))
            val shareButton = @Composable { m: Modifier ->
                Button(stringResource(R.string.share), m, icon = R.drawable.ic_share, busy = busy == "share", height = Height.Main) {
                    attempt("share") { out ->
                        val written = withContext(Dispatchers.IO) { Share.write(context, out) }
                        try {
                            Share.open(context, written)
                        } catch (_: ActivityNotFoundException) {
                            say(words.s(R.string.problem_no_app), null, null, null)
                        }
                    }
                }
            }
            val saveButton = @Composable { m: Modifier ->
                Button(stringResource(R.string.save), m, kind = Kind.Second, icon = R.drawable.ic_save, busy = busy == "save", height = Height.Main) {
                    attempt("save") { out ->
                        withContext(Dispatchers.IO) { Share.saveToDownloads(context, out) }
                        say(words.s(R.string.saved_downloads), null, null, null)
                    }
                }
            }
            if (large) {
                shareButton(Modifier.fillMaxWidth())
                saveButton(Modifier.fillMaxWidth())
            } else Row(horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                shareButton(Modifier.weight(1f))
                saveButton(Modifier.weight(1f))
            }
            Spacer(Modifier.height(Space.Section))
        }
    }
}

private fun size(bytes: Int) = if (bytes < 1024) "$bytes B" else "${(bytes + 512) / 1024} KB"

/** One kind of file to send, ticked when it goes. */
@Composable
private fun FormatTile(f: Format, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val reduce = LocalReduceMotion.current
    val back by animateColorAsState(if (on) Highway else C.card, Motion.change(reduce), label = "format")
    Box(
        modifier.clip(Corner.M).background(back).border(1.dp, if (on) Color.Transparent else C.bar, Corner.M)
            .toggleable(on, role = Role.Checkbox) { onClick() }.padding(Space.x3),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.x1)) {
            Ico(f.icon, IconSize.Regular, if (on) Ink else C.text)
            Text(stringResource(f.title), style = Type.BodyStrong, color = if (on) Ink else C.text)
            Text(stringResource(f.detail), style = Type.Label, color = if (on) ON_YELLOW else C.muted)
        }
        Box(
            Modifier.align(Alignment.TopEnd).size(22.dp).background(if (on) Ink else Color.Transparent, CircleShape)
                .border(2.dp, if (on) Ink else C.bar, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (on) Ico(R.drawable.ic_check, 14.dp, Highway) }
    }
}

/** What the file holds: the picture itself, or the first lines of a text file. */
@Composable
private fun Preview(file: OutFile) {
    if (file.mime.startsWith("image/")) {
        val image = remember(file) { BitmapFactory.decodeByteArray(file.bytes, 0, file.bytes.size)?.asImageBitmap() }
        if (image != null) Image(
            image, stringResource(R.string.export_picture),
            Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height).clip(Corner.L),
        )
        return
    }
    val lines = remember(file) { String(file.bytes).lines() }
    Column(
        Modifier.fillMaxWidth().clip(Corner.L).background(C.card).padding(Space.x4),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(file.name, style = Type.LabelStrong, color = C.muted, modifier = Modifier.padding(bottom = Space.x2))
        lines.take(7).forEach {
            Text(
                it, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                style = Type.Label.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp), color = C.text,
            )
        }
        if (lines.size > 7) Muted(pluralStringResource(R.plurals.export_more_lines, lines.size - 7, lines.size - 7), Modifier.padding(top = Space.x1))
    }
}

/**
 * Tags as luggage labels, each in the colour it has in reports. Tapping the one that is on takes it
 * off. Under them, what the picked tag adds up to.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagPick(drives: List<Drive>, picked: String?, onPick: (String?) -> Unit) {
    val units = LocalUnits.current
    var asking by remember { mutableStateOf(false) }
    val tags = remember(drives, picked) { (Tags.all(drives) + listOfNotNull(picked)).distinct() }
    Column(verticalArrangement = Arrangement.spacedBy(Space.x3)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            tags.forEach { t -> Luggage(t, Color(Logbook.tagColor(t, tags)), t == picked) { onPick(if (t == picked) null else t) } }
            NewTag { asking = true }
        }
        if (picked != null) {
            val month = remember(drives, picked) {
                val now = java.time.YearMonth.now()
                val zone = java.time.ZoneId.systemDefault()
                drives.filter { it.tag == picked && java.time.YearMonth.from(dateOf(it.startedAt, zone)) == now }
            }
            val all = drives.count { it.tag == picked }.coerceAtLeast(1)
            val count = pluralStringResource(R.plurals.tag_drives, all, all)
            val line = picked + SEP + count
            val more = listOfNotNull(
                if (month.isEmpty()) null else stringResource(R.string.tag_this_month, distance(month.sumOf { it.totals.distanceM }, units), units.label),
                stringResource(R.string.tag_report_hint),
            ).joinToString(SEP)
            Row(
                Modifier.fillMaxWidth().clip(Corner.L).background(C.raised).padding(Space.x4),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
            ) {
                Ico(R.drawable.ic_tag, IconSize.Regular, C.text)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(line, style = Type.BodyStrong)
                    Muted(more)
                }
            }
        }
    }
    if (asking) NameSheet(stringResource(R.string.tag_new), "", stringResource(R.string.add), max = 24, label = stringResource(R.string.tag), onDismiss = { asking = false }) { text ->
        Tags.clean(text, tags)?.let(onPick)
        null
    }
}

/** A luggage label: square at the hole end, round at the other. */
private val LUGGAGE = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 24.dp, bottomEnd = 24.dp)

@Composable
private fun Luggage(tag: String, color: Color, on: Boolean, onClick: () -> Unit) {
    val reduce = LocalReduceMotion.current
    val back by animateColorAsState(if (on) Highway else color.copy(alpha = 0.14f).compositeOver(C.card), Motion.change(reduce), label = "tag")
    Row(
        Modifier.height(Height.Touch).clip(LUGGAGE).background(back).border(2.dp, if (on) Ink else Color.Transparent, LUGGAGE)
            .toggleable(on, role = Role.Checkbox) { onClick() }.padding(start = Space.x3, end = Space.x4),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x2),
    ) {
        // The hole, ringed in the tag's colour.
        Box(Modifier.size(12.dp).background(C.card, CircleShape).border(2.5.dp, color, CircleShape))
        Text(tag, style = Type.BodyStrong, color = if (on) Ink else C.text)
    }
}

@Composable
private fun NewTag(onClick: () -> Unit) {
    val edge = C.bar
    Row(
        Modifier.height(Height.Touch).clip(Corner.Full)
            .drawBehind {
                val w = 2.dp.toPx()
                drawRoundRect(
                    edge, topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(w, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = Space.x4),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Ico(R.drawable.ic_plus, 16.dp, C.muted)
        Text(stringResource(R.string.tag_new_short), style = Type.BodyStrong, color = C.muted)
    }
}

/**
 * Renaming a drive: which drive it is, the name, and quick picks: the name Cruise gives it, and
 * names already given to drives between the same places.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RenameSheet(d: Drive, points: List<TrackPoint>, drives: List<Drive>, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val units = LocalUnits.current
    var text by rememberSaveable { mutableStateOf(d.name) }
    val picks = remember(d, drives) {
        val same = drives.filter { it.id != d.id && it.customName != null && it.from?.name == d.from?.name && it.to?.name == d.to?.name && d.from != null }
            .mapNotNull { it.customName }
        (listOfNotNull(d.customName) + same).distinct().filter { it != d.usualName }.take(3)
    }
    Sheet(stringResource(R.string.rename_title), onDismiss, stringResource(R.string.save), onButton = { close ->
        onSave(text)
        close()
    }) {
        Row(
            Modifier.fillMaxWidth().clip(Corner.L).background(C.raised).padding(Space.x3),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
        ) {
            Box(Modifier.size(56.dp).clip(Corner.M).background(C.card)) { RouteSketch(points, Modifier.fillMaxSize().padding(6.dp), small = true) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text.ifBlank { d.usualName }, style = Type.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Muted(day(d.startedAt) + SEP + time(d.startedAt) + SEP + distance(d.totals.distanceM, units) + " " + units.label)
            }
        }
        Field(stringResource(R.string.name), text, type = KeyboardType.Text, max = 60, trailing = if (text.isEmpty()) null else {
            {
                val clear = stringResource(R.string.name_clear)
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(C.bar.copy(alpha = 0.5f))
                        .clickable(role = Role.Button) { text = "" }
                        .semantics { contentDescription = clear },
                    contentAlignment = Alignment.Center,
                ) { Ico(R.drawable.ic_close, 16.dp, C.text) }
            }
        }) { text = it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            Chip(d.usualName, text.trim() == d.usualName, icon = R.drawable.ic_spark) { text = d.usualName }
            picks.forEach { n -> Chip(n, text.trim() == n) { text = n } }
        }
        Muted(stringResource(R.string.rename_usual_note, d.usualName))
    }
}

/** Where a drive began or ended, with a way to name it. */
@Composable
fun NameLink(onClick: () -> Unit) = Text(
    stringResource(R.string.place_name_this),
    Modifier.padding(top = 2.dp).height(Height.Touch).then(Modifier.tap(onClick)).padding(vertical = Space.x3),
    color = C.link, style = Type.LabelStrong,
)
