package app.cruise.drivelog

import android.content.ActivityNotFoundException
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

fun LogSpan.text() = when (this) {
    LogSpan.Month -> R.string.span_month
    LogSpan.LastMonth -> R.string.span_last_month
    LogSpan.Year -> R.string.span_year
    LogSpan.All -> R.string.span_all
}

private enum class Ask { Tag, Vehicle, Rate }

/** Picks drives for a PDF, for an expense claim or a logbook, and what goes in it besides. */
@Composable
fun ReportScreen(prefs: Prefs, library: Library, options: Options, db: DriveDb) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val units = LocalUnits.current
    val nav = LocalNav.current
    val say = rememberSay()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    val tags = remember(library) { Tags.used(library.drives) }
    val vehicles = library.garage.vehicles
    var span by rememberSaveable { mutableStateOf(LogSpan.Month) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var vehicleId by rememberSaveable { mutableStateOf<String?>(null) }
    var rate by rememberSaveable { mutableStateOf(options.rate) }
    var busy by remember { mutableStateOf<String?>(null) }
    var ask by rememberSaveable { mutableStateOf<Ask?>(null) }
    // Drives left out by hand. They stay left out if the period changes and they come back.
    var left by rememberSaveable(saver = listSaver<androidx.compose.runtime.MutableState<Set<Long>>, Long>({ it.value.toList() }, { mutableStateOf(it.toSet()) })) {
        mutableStateOf(emptySet())
    }
    val w = Words(context)

    val picked = remember(library, span, tag, vehicleId, today) { Logbook.pick(library.drives, span, tag, vehicleId, today, zone) }
    val chosen = remember(picked, left) { picked.filter { it.id !in left } }
    val total = Logbook.total(chosen, units)
    val perUnit = Garage.number(rate)?.takeIf { it > 0 }
    val vehicle = vehicles.firstOrNull { it.id == vehicleId }

    fun attempt(which: String, work: suspend (OutFile) -> Unit) {
        if (busy != null || chosen.isEmpty()) return
        busy = which
        val about = listOfNotNull(Logbook.title(span, picked, today, zone), tag, vehicle?.name).joinToString(" · ")
        val range = Logbook.range(span, picked, today, zone)
        val o = options
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val extras = ReportPdf.Extras(
                        routes = if (o.reportMap) chosen.associate { it.id to db.route(it.id) } else null,
                        places = library.places,
                        chart = if (o.reportDays) Logbook.buckets(chosen, units, range, zone) else null,
                        fuel = if (o.reportFuel) fuelOf(library.garage, vehicle, range, zone, units) else null,
                        odometer = if (o.reportFuel) odometerOf(library, vehicle, chosen) else null,
                        sign = o.reportSign,
                    )
                    ReportPdf.make(context, chosen, about, units, perUnit, o.currency, tag == null, extras)
                }
                work(file)
            } catch (e: ActivityNotFoundException) {
                say(w.s(R.string.problem_no_app), null, null, null)
            } catch (e: Exception) {
                say(w.s(R.string.export_failed, w.problem(e)), null, null, null)
            } finally {
                busy = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.report_title), onBack = { nav.back() })
        Box(Modifier.weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Space.Edge, end = Space.Edge, top = Space.x1, bottom = if (chosen.isEmpty()) Space.Section else 120.dp),
                            ) {
                item("card") { Box(Modifier.padding(bottom = Space.Gap)) { ReportCard(Logbook.title(span, picked, today, zone), chosen, total, perUnit, options.currency) } }
                item("span") { Box(Modifier.padding(bottom = Space.x2)) { Pick(LogSpan.entries, span, { stringResource(it.text()) }) { span = it } } }
                item("filters") {
                    // Side by side, or one under another when large text would cut them short.
                    val boxes: @Composable (Modifier) -> Unit = { m ->
                        if (tags.isNotEmpty()) FilterBox(stringResource(R.string.tag), tag ?: stringResource(R.string.any), m) { ask = Ask.Tag }
                        if (vehicles.size > 1) FilterBox(stringResource(R.string.vehicle), vehicle?.name ?: stringResource(R.string.any), m) { ask = Ask.Vehicle }
                        FilterBox(
                            stringResource(R.string.report_rate_box),
                            perUnit?.let { Garage.money(it, options.currency) } ?: stringResource(R.string.report_rate_none),
                            m,
                        ) { ask = Ask.Rate }
                    }
                    if (LocalDensity.current.fontScale > LARGE_TEXT) Column(Modifier.fillMaxWidth().padding(bottom = Space.Gap), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                        boxes(Modifier.fillMaxWidth())
                    } else Row(Modifier.fillMaxWidth().padding(bottom = Space.Gap), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                        boxes(Modifier.weight(1f))
                    }
                }
                if (picked.isEmpty()) item("empty") {
                    StateView(R.drawable.ic_report, stringResource(R.string.report_empty_title), stringResource(R.string.report_empty_text))
                } else {
                    item("parts") {
                        Column(Modifier.padding(bottom = Space.Gap), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                            SectionLabel(stringResource(R.string.report_in_pdf), Modifier.padding(top = Space.x2))
                            Column(Modifier.fillMaxWidth().raised()) {
                                SwitchRow(stringResource(R.string.report_part_map), options.reportMap, detail = stringResource(R.string.report_part_map_note)) { on -> prefs.change { it.copy(reportMap = on) } }
                                Rule(Space.Card)
                                SwitchRow(stringResource(R.string.report_part_days), options.reportDays, detail = stringResource(R.string.report_part_days_note)) { on -> prefs.change { it.copy(reportDays = on) } }
                                Rule(Space.Card)
                                SwitchRow(stringResource(R.string.report_part_fuel), options.reportFuel, detail = stringResource(R.string.report_part_fuel_note)) { on -> prefs.change { it.copy(reportFuel = on) } }
                                Rule(Space.Card)
                                SwitchRow(stringResource(R.string.report_part_sign), options.reportSign, detail = stringResource(R.string.report_part_sign_note)) { on -> prefs.change { it.copy(reportSign = on) } }
                            }
                        }
                    }
                    item("drives") {
                        Row(Modifier.fillMaxWidth().padding(top = Space.x2, bottom = Space.x1), verticalAlignment = Alignment.Bottom) {
                            Column(Modifier.weight(1f)) {
                                SectionLabel(stringResource(R.string.report_drives_title))
                                Muted(pluralStringResource(R.plurals.report_drives_count, picked.size, chosen.size, picked.size), Modifier.padding(start = Space.x1))
                            }
                            val all = chosen.size == picked.size
                            Text(
                                stringResource(if (all) R.string.report_clear_all else R.string.report_select_all),
                                color = C.link, style = Type.LabelStrong,
                                modifier = Modifier.clip(Corner.S)
                                    .clickable(role = Role.Button) { left = if (all) left + picked.map { it.id } else left - picked.map { it.id }.toSet() }
                                    .heightIn(min = Height.Touch).padding(horizontal = Space.x2).wrapContentHeight(),
                            )
                        }
                    }
                    itemsIndexed(picked, key = { _, d -> d.id }) { i, d ->
                        val shape = when {
                            picked.size == 1 -> Corner.L
                            i == 0 -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                            i == picked.lastIndex -> RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
                            else -> RoundedCornerShape(0.dp)
                        }
                        Column(Modifier.fillMaxWidth().clip(shape).background(C.card)) {
                            if (i > 0) Rule(Space.Card + 36.dp)
                            DriveTick(d, d.id !in left, tag == null, Logbook.byTag(chosen, units).map { it.first }) { on ->
                                left = if (on) left - d.id else left + d.id
                            }
                        }
                    }
                }
            }
            if (chosen.isNotEmpty()) Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(C.bg).navigationBarsPadding()
                    .padding(horizontal = Space.Edge, vertical = Space.x3),
                horizontalArrangement = Arrangement.spacedBy(Space.x3), verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(stringResource(R.string.report_share), Modifier.weight(1f), icon = R.drawable.ic_share, busy = busy == "share", height = Height.Button) {
                    attempt("share") { file -> Share.open(context, withContext(Dispatchers.IO) { Share.write(context, listOf(file)) }) }
                }
                Box(
                    Modifier.size(Height.Button).clip(Corner.M).background(C.raised)
                        .clickable(enabled = busy == null, onClickLabel = null, role = Role.Button) {
                            attempt("save") { file ->
                                withContext(Dispatchers.IO) { Share.saveToDownloads(context, listOf(file)) }
                                say(w.s(R.string.saved_downloads), null, null, null)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy == "save") Working(C.text) else Ico(R.drawable.ic_save, label = stringResource(R.string.save_to_phone))
                }
            }
        }
    }

    when (ask) {
        Ask.Tag -> Sheet(stringResource(R.string.tag), { ask = null }) {
            (listOf<String?>(null) + tags).forEach { t ->
                PickRow(t ?: stringResource(R.string.any), t == tag) { tag = t; ask = null }
            }
        }
        Ask.Vehicle -> Sheet(stringResource(R.string.vehicle), { ask = null }) {
            (listOf<Vehicle?>(null) + vehicles).forEach { v ->
                PickRow(v?.name ?: stringResource(R.string.any), v?.id == vehicleId) { vehicleId = v?.id; ask = null }
            }
        }
        Ask.Rate -> {
            var typed by rememberSaveable { mutableStateOf(rate) }
            var problem by remember { mutableStateOf<String?>(null) }
            Sheet(stringResource(R.string.report_rate, units.label), { ask = null }, button = stringResource(R.string.done), onButton = { close ->
                if (typed.isNotBlank() && Garage.number(typed) == null) problem = w.s(R.string.error_number)
                else {
                    rate = typed.trim()
                    prefs.change { it.copy(rate = typed.trim()) }
                    close()
                }
            }) {
                Field(stringResource(R.string.report_rate, units.label), typed, unit = options.currency, error = problem, note = stringResource(R.string.report_rate_note), focus = true) {
                    typed = it
                    problem = null
                }
            }
        }
        null -> Unit
    }
}

/** The yellow card: distance, the claim, and how the distance splits by tag. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportCard(title: String, chosen: List<Drive>, total: Double, rate: Double?, currency: String) {
    val units = LocalUnits.current
    val split = Logbook.byTag(chosen, units)
    val order = split.map { it.first }
    Column(
        Modifier.fillMaxWidth().clip(Corner.L).background(Highway).padding(Space.Card),
        verticalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        CompositionLocalProvider(LocalContentColor provides Ink) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, color = ON_YELLOW, style = Type.LabelStrong)
                Text(
                    pluralStringResource(R.plurals.report_drives, chosen.size, chosen.size) + " · " + shownDuration(chosen.sumOf { it.activeMs }),
                    color = ON_YELLOW, style = Type.LabelStrong,
                )
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                Figure(ReportPdf.number(total), units.label, 48.dp, unitColor = ON_YELLOW, modifier = Modifier.align(Alignment.Bottom))
                if (rate != null) Column(Modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.report_claim_at, Garage.money(rate, currency), units.label), color = ON_YELLOW, style = Type.Label)
                    Figure(ReportPdf.claim(total, rate, currency), "", NumSize.Stat)
                }
            }
            if (split.any { it.first != null } && total > 0) {
                Row(
                    Modifier.fillMaxWidth().height(14.dp).clip(Corner.Full).background(Color.White.copy(alpha = 0.5f)).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    split.filter { it.second > 0 }.forEach { (t, v) ->
                        Box(Modifier.weight(v.toFloat()).fillMaxSize().clip(Corner.Full).background(Color(Logbook.tagColor(t, order))))
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x4), verticalArrangement = Arrangement.spacedBy(Space.x1)) {
                    split.forEach { (t, v) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(Color(Logbook.tagColor(t, order))))
                            Text(t ?: stringResource(R.string.report_no_tag), color = ON_YELLOW, style = Type.Label)
                            Text(ReportPdf.number(v), style = Type.LabelStrong)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterBox(label: String, value: String, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.heightIn(min = Height.Button).clip(Corner.M).background(C.card)
        .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
        .padding(horizontal = Space.x3, vertical = Space.x2),
    verticalArrangement = Arrangement.Center,
) {
    Muted(label, maxLines = 1)
    Text(value, style = Type.BodyStrong, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PickRow(text: String, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = Height.Control).clip(Corner.M)
        .background(if (on) Highway.copy(alpha = 0.25f) else Color.Transparent)
        .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = Space.x4),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, style = Type.BodyStrong, color = C.text, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (on) Ico(R.drawable.ic_check)
}

/** One drive with a box to tick it in or out of the report. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DriveTick(d: Drive, on: Boolean, showTag: Boolean, order: List<String?>, onChange: (Boolean) -> Unit) {
    val units = LocalUnits.current
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = 64.dp).padding(horizontal = Space.Card, vertical = Space.x2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        // Ink with a yellow tick; on the dark theme an ink box would vanish, so it turns yellow with an ink tick.
        val box = if (C.dark) Highway else Ink
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(if (on) box else Color.Transparent)
                .border(2.dp, if (on) box else C.bar, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center,
        ) { if (on) Ico(R.drawable.ic_check, 16.dp, if (C.dark) Ink else Highway) }
        Column(Modifier.weight(1f).alpha(if (on) 1f else 0.55f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Two lines with large text, where the name shares the row with a larger distance.
            val lines = if (LocalDensity.current.fontScale > LARGE_TEXT) 2 else 1
            Text(d.name, style = Type.BodyStrong, color = C.text, maxLines = lines, overflow = TextOverflow.Ellipsis)
            FlowRow(verticalArrangement = Arrangement.Center) {
                Muted(day(d.startedAt) + " · " + time(d.startedAt))
                if (showTag && d.tag != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(Space.x2))
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(Color(Logbook.tagColor(d.tag, order))))
                    Spacer(Modifier.width(4.dp))
                    Muted(d.tag, maxLines = 1)
                }
            }
        }
        Figure(ReportPdf.number(Logbook.length(d, units)), "", grown(NumSize.Small), Modifier.alpha(if (on) 1f else 0.55f))
    }
}

/** Fill-ups in the report's days, for one vehicle or all. Null when there were none. */
private fun fuelOf(garage: GarageData, v: Vehicle?, range: ClosedRange<LocalDate>, zone: ZoneId, units: Units): ReportPdf.Fuel? {
    val from = range.start.atStartOfDay(zone).toInstant().toEpochMilli()
    val to = range.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val fills = garage.fills.filter { it.at in from until to && (v == null || it.vehicleId == v.id) }
    if (fills.isEmpty()) return null
    val one = v ?: garage.vehicles.singleOrNull()
    val mileage = one?.let { Garage.economy(fills.filter { f -> f.vehicleId == it.id }) }?.let { "${Garage.perUnit(it, units)} ${units.label}/${one.fuel.unit}" }
    return ReportPdf.Fuel(fills.size, fills.sumOf { it.paid }, mileage)
}

/** Odometer readings at the first and last drive, only when every drive was in the same vehicle. */
private fun odometerOf(library: Library, v: Vehicle?, chosen: List<Drive>): ReportPdf.Odometer? {
    val car = v ?: library.garage.vehicles.singleOrNull() ?: return null
    if (chosen.isEmpty() || chosen.any { it.vehicleId != car.id }) return null
    // A vehicle whose odometer was never typed in has nothing to count from.
    if (car.odometerM <= 0 && library.garage.fills.none { it.vehicleId == car.id }) return null
    val first = chosen.first()
    val last = chosen.last()
    val end = (last.endedAt ?: last.startedAt) + 1
    val fills = library.garage.fills
    return ReportPdf.Odometer(
        first.startedAt, Logbook.odometerAt(car, fills, library.drives, first.startedAt),
        end, Logbook.odometerAt(car, fills, library.drives, end),
    )
}

@Composable
fun <T> Pick(all: List<T>, picked: T, label: @Composable (T) -> String, onPick: (T) -> Unit) = ChipRow { all.forEach { t -> Chip(label(t), t == picked) { onPick(t) } } }
