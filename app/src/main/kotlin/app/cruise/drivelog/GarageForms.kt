package app.cruise.drivelog

import androidx.compose.foundation.background
import java.time.temporal.ChronoUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToLong

private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** 40 or 40.52, with no needless zeros. */
fun amount(v: Double): String = String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')

private fun units(metres: Double, u: Units) = (metres / u.metres).roundToLong().toString()

/** True when the phone's text is large enough that side-by-side choices must wrap. */
@Composable
private fun large() = LocalDensity.current.fontScale > LARGE_TEXT

/** A big choice with a picture: vehicle kind, fuel, or what a reminder is for. */
@Composable
private fun PickTile(label: String, icon: Int, on: Boolean, modifier: Modifier = Modifier, height: Dp = 76.dp, onClick: () -> Unit) {
    val reduce = LocalReduceMotion.current
    val back by animateColorAsState(if (on) Highway else C.raised, Motion.change(reduce), label = "tile")
    val ink = if (on) Ink else C.text
    Column(
        modifier.heightIn(min = height).clip(Corner.M).background(back).selectable(on, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = Space.x1, vertical = Space.x2),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Ico(icon, IconSize.Regular, ink)
        // One word shrinks to fit rather than breaking, as "Scoote / r" did at 200 % on 320 dp.
        if (' ' in label.trim()) Text(label, color = ink, style = Type.LabelStrong, textAlign = TextAlign.Center)
        else FitText(label, ink, Type.LabelStrong.copy(textAlign = TextAlign.Center))
    }
}

/** Tiles in rows of [per], all of a row the same height. */
@Composable
private fun <T> Tiles(all: List<T>, picked: T?, per: Int, label: @Composable (T) -> String, icon: (T) -> Int, height: Dp = 76.dp, onPick: (T) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        all.chunked(per).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                row.forEach { PickTile(label(it), icon(it), it == picked, Modifier.weight(1f).fillMaxHeight(), height) { onPick(it) } }
                repeat(per - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

fun Fuel.icon() = when (this) {
    Fuel.Petrol, Fuel.Diesel -> R.drawable.ic_fuel
    Fuel.Cng -> R.drawable.ic_cylinder
    Fuel.Electric -> R.drawable.ic_bolt
}

@Composable
fun VehicleSheet(
    db: DriveDb, old: Vehicle?, garage: GarageData, drives: List<Drive>,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val u = LocalUnits.current
    val before = remember { old?.let { units(Garage.odometer(it, garage.fills, drives), u) } ?: "" }
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: VehicleKind.Car) }
    var fuel by rememberSaveable { mutableStateOf(old?.fuel ?: Fuel.Petrol) }
    var odometer by rememberSaveable { mutableStateOf(before) }
    var nameProblem by remember { mutableStateOf<String?>(null) }
    var odoProblem by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val w = Words(context)
    val large = large()

    Sheet(
        stringResource(if (old == null) R.string.vehicle_add else R.string.vehicle_edit_title), onClose,
        stringResource(if (old == null) R.string.vehicle_add_button else R.string.save), busy = busy,
        onButton = { close ->
            val now = System.currentTimeMillis()
            val reading = Garage.number(odometer)?.times(u.metres)
            val called = name.trim()
            val fills = garage.fills.filter { it.vehicleId == old?.id }
            nameProblem = if (called.isEmpty()) w.s(R.string.error_name) else null
            odoProblem = when {
                reading == null -> w.s(R.string.error_odometer)
                // Lower is allowed here, since this is where a wrong estimate is put right.
                fills.any { it.odometerM > reading + u.metres / 2 } -> w.s(R.string.error_odometer_fill, Garage.whole(fills.maxOf { it.odometerM }, u))
                else -> null
            }
            if (nameProblem == null && odoProblem == null && reading != null) {
                busy = true
                val v = (old ?: Vehicle(UUID.randomUUID().toString(), called, kind, fuel, reading, now)).copy(name = called, kind = kind, fuel = fuel)
                val changed = if (odometer != before) v.copy(odometerM = reading, odometerAt = now) else v
                scope.launch {
                    withContext(Dispatchers.IO) { db.save(changed) }
                    close()
                }
            }
        },
    ) {
        Tiles(VehicleKind.entries, kind, 3, { stringResource(it.label()) }, { it.icon() }, 92.dp) { kind = it }
        Field(stringResource(R.string.name), name, error = nameProblem, note = stringResource(R.string.vehicle_name_hint), type = KeyboardType.Text) {
            name = it
            nameProblem = null
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.vehicle_runs_on), style = Type.LabelStrong, color = C.muted)
            Tiles(Fuel.entries, fuel, if (large) 2 else 4, { stringResource(it.label()) }, { it.icon() }) { fuel = it }
        }
        Field(stringResource(R.string.odometer_now), odometer, unit = u.label, error = odoProblem, note = stringResource(R.string.odometer_hint), big = true) {
            odometer = it
            odoProblem = null
        }
        if (garage.vehicles.isEmpty() && drives.isNotEmpty()) Muted(pluralStringResource(R.plurals.vehicle_first_drives, drives.size, drives.size))
        if (old != null) Button(stringResource(R.string.vehicle_remove), kind = Kind.Danger, height = Height.Control) { asking = true }
    }
    if (asking && old != null) ConfirmDialog(
        stringResource(R.string.vehicle_remove_title, old.name), stringResource(R.string.vehicle_remove_text),
        stringResource(R.string.remove), { asking = false },
    ) {
        scope.launch {
            withContext(Dispatchers.IO) {
                db.deleteVehicle(old.id)
                Photos.file(context, old.id).delete()
            }
            onClose()
        }
    }
}

private val PUMP_MUTED = Color(0xFFA7B2BA)
private val PUMP_FOCUS = Color(0xFF262D31)
private val PUMP_GOOD = Color(0xFF7FD3A6)

/** One figure on the pump display, typed straight into. */
@Composable
private fun PumpField(label: String, value: String, unit: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    // Long figures step down a size so they stay on one line in half the width.
    val sp = with(density) { (if (value.length > 6) 32.dp else 44.dp).toSp() }
    val style = androidx.compose.ui.text.TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Bold, fontSize = sp, lineHeight = sp, fontFeatureSettings = "tnum")
    BasicTextField(
        value, { onChange(it.take(10)) },
        modifier.onFocusChanged { focused = it.isFocused }.semantics { contentDescription = "$label, $unit" },
        singleLine = true,
        textStyle = style.copy(color = Highway),
        cursorBrush = SolidColor(Highway),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        decorationBox = { inner ->
            Column(
                Modifier.fillMaxWidth().background(if (focused) PUMP_FOCUS else Color.Transparent, Corner.M)
                    .border(2.dp, if (focused) Highway else Color.Transparent, Corner.M).padding(horizontal = Space.x3, vertical = Space.x2),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                    Text(label.uppercase(Locale.getDefault()), Modifier.weight(1f), style = Type.LabelStrong.copy(letterSpacing = 1.sp), color = PUMP_MUTED, maxLines = 1)
                    Text(unit, style = Type.LabelStrong, color = PUMP_MUTED, maxLines = 1)
                }
                Box {
                    if (value.isEmpty()) Text("0", style = style, color = PUMP_MUTED.copy(alpha = 0.4f), maxLines = 1)
                    inner()
                }
            }
        },
    )
}

/** Today, Yesterday, or any day from the calendar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayChoice(day: Long, today: Long, error: String?, onPick: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.date)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Type.LabelStrong, color = C.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            Chip(stringResource(R.string.form_today), day == today) { onPick(today) }
            Chip(stringResource(R.string.form_yesterday), day == today - 1) { onPick(today - 1) }
            val other = day != today && day != today - 1
            Chip(if (other) LocalDate.ofEpochDay(day).format(DATE) else stringResource(R.string.form_pick_day), other, icon = R.drawable.ic_calendar) { open = true }
        }
        if (error != null) Text(error, style = Type.LabelStrong, color = C.warn)
    }
    if (open) DateSheet(label, day, { open = false }, onPick)
}

/** Which vehicle a form is for, beside its title. */
@Composable
private fun VehicleTag(v: Vehicle) = Row(
    Modifier.background(Highway.copy(alpha = 0.28f), Corner.Full).padding(horizontal = Space.x3, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Ico(v.kind.icon(), IconSize.Small, C.text)
    Text(v.name, style = Type.LabelStrong, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FillSheet(db: DriveDb, v: Vehicle, old: FillUp?, all: List<FillUp>, odometerNow: Double, currency: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val u = LocalUnits.current
    val zone = ZoneId.systemDefault()
    val undo = LocalUndo.current
    val charging = v.fuel == Fuel.Electric
    val today = LocalDate.now().toEpochDay()
    var odometer by rememberSaveable { mutableStateOf(old?.let { units(it.odometerM, u) } ?: "") }
    var litres by rememberSaveable { mutableStateOf(old?.let { amount(it.amount) } ?: "") }
    var paid by rememberSaveable { mutableStateOf(old?.let { amount(it.paid) } ?: "") }
    var full by rememberSaveable { mutableStateOf(old?.full ?: true) }
    var day by rememberSaveable { mutableLongStateOf(old?.let { dateOf(it.at, zone).toEpochDay() } ?: today) }
    var odoProblem by remember { mutableStateOf<String?>(null) }
    var amountProblem by remember { mutableStateOf<String?>(null) }
    var paidProblem by remember { mutableStateOf<String?>(null) }
    var dayProblem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val w = Words(context)
    val deleted = stringResource(if (charging) R.string.charge_deleted else R.string.fill_deleted)
    val undoWord = stringResource(R.string.undo)
    val large = large()
    fun when_(): Long = when {
        old != null && dateOf(old.at, zone).toEpochDay() == day -> old.at
        day == today -> System.currentTimeMillis()
        else -> LocalDate.ofEpochDay(day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    Sheet(
        stringResource(if (old == null) (if (charging) R.string.charge_add else R.string.fill_add) else (if (charging) R.string.charge_edit else R.string.fill_edit)),
        onClose, stringResource(R.string.save), busy = busy, head = { VehicleTag(v) },
        onButton = { close ->
            val reading = Garage.number(odometer)?.times(u.metres)
            val a = Garage.number(litres)
            val p = Garage.number(paid)
            val at = when_()
            odoProblem = if (reading == null) w.s(R.string.error_odometer) else Garage.problem(reading, at, v, all.filter { it.id != old?.id }, u)
            amountProblem = if (a == null || a <= 0) w.s(R.string.error_amount, v.fuel.unit) else null
            paidProblem = if (p == null) w.s(R.string.error_paid) else null
            dayProblem = if (day > today) w.s(R.string.error_future) else null
            if (listOf(odoProblem, amountProblem, paidProblem, dayProblem).all { it == null } && reading != null && a != null && p != null) {
                busy = true
                scope.launch {
                    withContext(Dispatchers.IO) { db.save(FillUp(old?.id ?: UUID.randomUUID().toString(), v.id, at, reading, a, p, full)) }
                    close()
                }
            }
        },
    ) {
        val a = Garage.number(litres)
        val p = Garage.number(paid)
        val reading = Garage.number(odometer)?.times(u.metres)
        // What this tank works out to, if it ends one: as the Fill-ups list will show it.
        val tank = if (full && a != null && a > 0 && reading != null && Garage.problem(reading, when_(), v, all.filter { it.id != old?.id }, u) == null) {
            val id = old?.id ?: "new"
            Garage.tanks(all.filter { it.id != id } + FillUp(id, v.id, when_(), reading, a, p ?: 0.0, true))[id]
        } else null
        Column(
            Modifier.fillMaxWidth().background(Ink, Corner.L)
                .then(if (C.dark) Modifier.border(1.dp, C.bar, Corner.L) else Modifier).padding(Space.x2),
        ) {
            val amountField = @Composable { m: Modifier -> PumpField(stringResource(v.fuel.amountWord()), litres, v.fuel.unit, m) { litres = it; amountProblem = null } }
            val paidField = @Composable { m: Modifier -> PumpField(stringResource(R.string.fill_paid), paid, currency, m) { paid = it; paidProblem = null } }
            if (large) {
                amountField(Modifier.fillMaxWidth())
                paidField(Modifier.fillMaxWidth())
            } else Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                amountField(Modifier.weight(1f))
                paidField(Modifier.weight(1f))
            }
            if (a != null && p != null && a > 0 || tank != null) FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = Space.x3).padding(top = Space.x2, bottom = Space.x1),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (a != null && p != null && a > 0) Text(stringResource(R.string.fill_price, Garage.money(p / a, currency), v.fuel.unit), style = Type.LabelStrong, color = Color.White)
                if (tank != null) Text(
                    stringResource(R.string.fill_tank_works_out, Garage.perUnit(tank, u), "${u.label}/${v.fuel.unit}"),
                    style = Type.LabelStrong, color = PUMP_GOOD,
                )
            }
        }
        (amountProblem ?: paidProblem)?.let { Text(it, style = Type.LabelStrong, color = C.warn, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        Field(
            stringResource(R.string.odometer), odometer, unit = u.label, error = odoProblem, big = true,
            note = if (old == null) stringResource(R.string.fill_odometer_hint, Garage.whole(odometerNow, u)) else null,
        ) { odometer = it; odoProblem = null }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val word = @Composable { f: Boolean ->
                stringResource(if (f) (if (charging) R.string.fill_full_charge else R.string.fill_full) else (if (charging) R.string.fill_part_charge else R.string.fill_part))
            }
            if (large) FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                listOf(true, false).forEach { f -> Chip(word(f), full == f) { full = f } }
            } else Choices(listOf(true, false), full, { word(it) }) { full = it }
            Muted(stringResource(if (charging) R.string.fill_full_charge_detail else R.string.fill_full_detail))
        }
        DayChoice(day, today, dayProblem) { day = it; dayProblem = null }
        if (old != null) Button(stringResource(if (charging) R.string.charge_delete else R.string.fill_delete), kind = Kind.Danger, height = Height.Control) {
            onClose()
            undo?.delete("fill:${old.id}", deleted, undoWord) { db.deleteFill(old.id) }
        }
    }
}

private fun Fuel.amountWord() = when (this) {
    Fuel.Petrol, Fuel.Diesel -> R.string.fill_litres
    Fuel.Cng -> R.string.fill_kilos
    Fuel.Electric -> R.string.fill_energy
}

/** Starting points only. The owner's manual decides. */
internal enum class Usual(val label: Int, val icon: Int, val months: Int?, val km: Int?) {
    Service(R.string.usual_service, R.drawable.ic_wrench, 12, 10_000), Oil(R.string.usual_oil, R.drawable.ic_drop, 12, 10_000),
    Tyres(R.string.usual_tyres, R.drawable.ic_tyre, null, 40_000), Insurance(R.string.usual_insurance, R.drawable.ic_shield, 12, null),
    Puc(R.string.usual_puc, R.drawable.ic_leaf, 12, null), Fastag(R.string.usual_fastag, R.drawable.ic_tag, 1, null),
    Other(R.string.usual_other, R.drawable.ic_plus, null, null);

    companion object {
        /** FASTag is only for four-wheelers, so bikes and scooters are not offered it. */
        fun forKind(kind: VehicleKind) = entries.filter { it != Fastag || !kind.twoWheeler }
    }
}

/** How far off a day is, in the words a person would use. */
@Composable
private fun away(day: Long, today: LocalDate): String {
    val d = (day - today.toEpochDay()).toInt()
    val months = ChronoUnit.MONTHS.between(today, LocalDate.ofEpochDay(day)).toInt()
    return when {
        d < 0 -> pluralStringResource(R.plurals.form_days_ago, -d, -d)
        d == 0 -> stringResource(R.string.form_today)
        d < 60 -> pluralStringResource(R.plurals.form_in_days, d, d)
        else -> pluralStringResource(R.plurals.form_in_months, months, months)
    }
}

/** A card for one way a reminder comes due, its figure large. */
@Composable
private fun DueCard(label: String, icon: Int, error: Boolean, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}, body: @Composable ColumnScope.() -> Unit) = Column(
    modifier.background(C.raised, Corner.M).border(2.dp, if (error) C.warn else Color.Transparent, Corner.M).padding(start = Space.x3, end = Space.x1, top = Space.x1, bottom = Space.x3),
    verticalArrangement = Arrangement.spacedBy(2.dp),
) {
    Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Ico(icon, IconSize.Small, C.muted)
        Text(label, Modifier.weight(1f), style = Type.LabelStrong, color = C.muted)
        end()
    }
    body()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReminderSheet(db: DriveDb, v: Vehicle, old: Reminder?, odometerNow: Double, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val u = LocalUnits.current
    val undo = LocalUndo.current
    val today = LocalDate.now()
    var usual by rememberSaveable { mutableStateOf<Usual?>(null) }
    var title by rememberSaveable { mutableStateOf(old?.title ?: "") }
    var day by rememberSaveable { mutableStateOf(old?.dueDay) }
    var at by rememberSaveable { mutableStateOf(old?.dueM?.let { units(it, u) } ?: "") }
    var months by rememberSaveable { mutableStateOf(old?.repeatMonths?.toString() ?: "") }
    var every by rememberSaveable { mutableStateOf(old?.repeatM?.let { units(it, u) } ?: "") }
    var custom by rememberSaveable { mutableStateOf(old != null && (old.repeatMonths !in listOf(null, 6, 12) || old.repeatMonths == null && old.repeatM != null)) }
    var titleProblem by remember { mutableStateOf<String?>(null) }
    var whenProblem by remember { mutableStateOf<String?>(null) }
    var atProblem by remember { mutableStateOf<String?>(null) }
    var monthsProblem by remember { mutableStateOf<String?>(null) }
    var everyProblem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val w = Words(context)
    val deleted = stringResource(R.string.reminder_deleted)
    val undoWord = stringResource(R.string.undo)
    val chosen = old != null || usual != null
    val large = large()

    Sheet(
        stringResource(if (old == null) R.string.reminder_add else R.string.reminder_edit), onClose,
        if (chosen) stringResource(R.string.save) else null, busy = busy, head = { VehicleTag(v) },
        onButton = { close ->
            fun wrong(s: String) = s.isNotBlank() && Garage.number(s) == null
            val dueM = Garage.number(at)?.times(u.metres)
            val again = Garage.number(months)?.toInt()?.takeIf { it > 0 }
            val apart = Garage.number(every)?.takeIf { it > 0 }?.times(u.metres)
            titleProblem = if (title.isBlank()) w.s(R.string.error_name) else null
            atProblem = if (wrong(at)) w.s(R.string.error_number) else null
            monthsProblem = when {
                wrong(months) -> w.s(R.string.error_number)
                again != null && again > 240 -> w.s(R.string.error_months)
                else -> null
            }
            everyProblem = if (wrong(every)) w.s(R.string.error_number) else null
            whenProblem = if (day == null && dueM == null && atProblem == null) w.s(R.string.error_when) else null
            if (listOf(titleProblem, atProblem, monthsProblem, everyProblem, whenProblem).all { it == null }) {
                busy = true
                scope.launch {
                    val r = Reminder(old?.id ?: UUID.randomUUID().toString(), v.id, title.trim(), day, dueM, again, apart)
                    // Do not announce again what is already shown as due here.
                    val told = Garage.status(r, odometerNow, today).stage.ordinal
                    withContext(Dispatchers.IO) { db.save(r.copy(told = told)) }
                    close()
                }
            }
        },
    ) {
        if (old == null) Tiles(Usual.forKind(v.kind), usual, if (large) 2 else 4, { stringResource(it.label) }, { it.icon }, 72.dp) { k ->
            usual = k
            title = if (k == Usual.Other) "" else context.getString(k.label)
            day = k.months?.let { today.plusMonths(it.toLong()).toEpochDay() }
            val far = k.km?.let { (it * 1000 / u.metres / 1000).roundToLong() * 1000 }
            at = far?.let { units(odometerNow + it * u.metres, u) } ?: ""
            months = k.months?.toString() ?: ""
            every = far?.toString() ?: ""
            custom = k.months !in listOf(null, 6, 12) || k.months == null && far != null
            titleProblem = null
            whenProblem = null
        }
        if (!chosen) Muted(stringResource(R.string.reminder_pick), style = Type.Body)
        if (chosen) {
            when (usual) {
                Usual.Service, Usual.Oil, Usual.Tyres -> Notice(R.drawable.ic_wrench, stringResource(R.string.reminder_manual_title), stringResource(R.string.reminder_manual), null, tone = C.link)
                Usual.Insurance, Usual.Puc -> Muted(stringResource(R.string.reminder_paper))
                Usual.Fastag -> Notice(R.drawable.ic_bell, stringResource(R.string.reminder_fastag_title), stringResource(R.string.reminder_fastag), null, tone = C.link)
                else -> Unit
            }
            Field(stringResource(R.string.name), title, error = titleProblem, type = KeyboardType.Text) { title = it; titleProblem = null }
            val dueOn = stringResource(R.string.reminder_due_on)
            val dateCard = @Composable { m: Modifier ->
                DueCard(
                    dueOn, R.drawable.ic_calendar, whenProblem != null,
                    m.clickable(onClickLabel = dueOn, role = Role.Button) { picking = true },
                    end = {
                        if (day != null) Box(
                            Modifier.size(Height.Touch).clip(CircleShape).clickable(onClickLabel = stringResource(R.string.clear), role = Role.Button) { day = null },
                            contentAlignment = Alignment.Center,
                        ) { Ico(R.drawable.ic_close, IconSize.Small, C.muted, stringResource(R.string.clear)) }
                    },
                ) {
                    Num(day?.let { LocalDate.ofEpochDay(it).format(DATE) } ?: "—", 24.dp, color = if (day == null) C.muted else C.text, bold = true)
                    Muted(day?.let { away(it, today) } ?: stringResource(R.string.no_date))
                }
            }
            val odoCard = @Composable { m: Modifier ->
                val label = stringResource(R.string.reminder_due_at)
                val sp = with(LocalDensity.current) { 24.dp.toSp() }
                BasicTextField(
                    at, { at = it.take(12); atProblem = null; whenProblem = null },
                    m.semantics { contentDescription = label },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Bold, fontSize = sp, lineHeight = sp, color = C.text, fontFeatureSettings = "tnum"),
                    cursorBrush = SolidColor(C.link),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    decorationBox = { inner ->
                        DueCard(label, R.drawable.ic_gauge, atProblem != null || whenProblem != null, Modifier.fillMaxSize()) {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                                Box(Modifier.weight(1f, fill = false)) {
                                    if (at.isEmpty()) Num("—", 24.dp, color = C.muted, bold = true)
                                    inner()
                                }
                                Text(u.label, style = Type.LabelStrong, color = C.muted, modifier = Modifier.padding(end = Space.x2))
                            }
                            Muted(stringResource(R.string.form_now, Garage.whole(odometerNow, u)))
                        }
                    },
                )
            }
            if (large) {
                dateCard(Modifier.fillMaxWidth())
                odoCard(Modifier.fillMaxWidth())
            } else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                dateCard(Modifier.weight(1f).fillMaxHeight())
                odoCard(Modifier.weight(1f).fillMaxHeight())
            }
            (atProblem ?: whenProblem)?.let { Text(it, style = Type.LabelStrong, color = C.warn) }
            val repeat = when {
                custom -> 3
                months.isBlank() && every.isBlank() -> 0
                months == "6" -> 1
                months == "12" -> 2
                else -> 3
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.reminder_repeat), style = Type.LabelStrong, color = C.muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    Chip(stringResource(R.string.reminder_once), repeat == 0) { months = ""; every = ""; custom = false; monthsProblem = null; everyProblem = null }
                    Chip(stringResource(R.string.reminder_half_year), repeat == 1) { months = "6"; custom = false; monthsProblem = null }
                    Chip(stringResource(R.string.reminder_yearly), repeat == 2) { months = "12"; custom = false; monthsProblem = null }
                    Chip(stringResource(R.string.reminder_custom), repeat == 3) { custom = true }
                }
            }
            if (repeat == 3) Row(horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                Field(stringResource(R.string.reminder_every), months, Modifier.weight(1f), pluralStringResource(R.plurals.months_unit, months.trim().toIntOrNull() ?: 2), error = monthsProblem, type = KeyboardType.Number) { months = it; monthsProblem = null }
                Field(stringResource(R.string.reminder_or_every), every, Modifier.weight(1f), u.label, error = everyProblem) { every = it; everyProblem = null }
            } else if (repeat != 0) Field(stringResource(R.string.reminder_or_every), every, unit = u.label, error = everyProblem) { every = it; everyProblem = null }
            if (old != null) Button(stringResource(R.string.reminder_delete), kind = Kind.Danger, height = Height.Control) {
                onClose()
                undo?.delete("reminder:${old.id}", deleted, undoWord) { db.deleteReminder(old.id) }
            }
        }
    }
    if (picking) DateSheet(stringResource(R.string.reminder_due_on), day ?: today.toEpochDay(), { picking = false }) { day = it; whenProblem = null }
}

/** A date in a form. It opens Cruise's own calendar. */
@Composable
fun DateField(label: String, day: Long?, error: String? = null, onClear: (() -> Unit)? = null, onPick: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Type.LabelStrong, color = C.muted)
        Row(
            Modifier.fillMaxWidth().height(Height.Button).background(C.raised, Corner.M)
                .border(2.dp, if (error != null) C.warn else Color.Transparent, Corner.M)
                .clickable(onClickLabel = label, role = Role.Button) { open = true }.padding(start = Space.x4, end = Space.x1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ico(R.drawable.ic_calendar, IconSize.Regular, C.muted)
            Text(
                day?.let { LocalDate.ofEpochDay(it).format(DATE) } ?: stringResource(R.string.no_date),
                Modifier.weight(1f).padding(start = Space.x3), style = Type.Body, color = if (day == null) C.muted else C.text,
            )
            if (day != null && onClear != null) Box(
                Modifier.height(Height.Touch).clickable(role = Role.Button, onClick = onClear).padding(horizontal = Space.x3),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.clear), color = C.link, style = Type.LabelStrong) }
        }
        if (error != null) Text(error, style = Type.LabelStrong, color = C.warn)
    }
    if (open) DateSheet(label, day ?: LocalDate.now().toEpochDay(), { open = false }, onPick)
}

/** Cruise's calendar: a month at a time, today marked, the chosen day in highway yellow. */
@Composable
fun DateSheet(title: String, start: Long, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    var picked by rememberSaveable { mutableLongStateOf(start) }
    var month by rememberSaveable { mutableStateOf(YearMonth.from(LocalDate.ofEpochDay(start)).toString()) }
    val shown = YearMonth.parse(month)
    val today = LocalDate.now()
    Sheet(title, onDismiss, stringResource(R.string.choose), onButton = { close ->
        onPick(picked)
        close()
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_back, stringResource(R.string.month_before)) { month = shown.minusMonths(1).toString() }
            Text(
                "${shown.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${shown.year}",
                Modifier.weight(1f), style = Type.Heading, textAlign = TextAlign.Center,
            )
            RoundButton(R.drawable.ic_next, stringResource(R.string.month_after)) { month = shown.plusMonths(1).toString() }
        }
        Row {
            DayOfWeek.entries.forEach { d ->
                Text(d.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), Modifier.weight(1f), color = C.muted, style = Type.LabelStrong, textAlign = TextAlign.Center)
            }
        }
        val first = shown.atDay(1)
        val lead = first.dayOfWeek.value - 1
        val cells = lead + shown.lengthOfMonth()
        Column(verticalArrangement = Arrangement.spacedBy(Space.x1)) {
            for (week in 0 until (cells + 6) / 7) Row {
                for (col in 0 until 7) {
                    val n = week * 7 + col - lead + 1
                    Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (n in 1..shown.lengthOfMonth()) {
                            val date = shown.atDay(n)
                            val on = date.toEpochDay() == picked
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f).background(if (on) Highway else Color.Transparent, CircleShape)
                                    .border(if (date == today && !on) 1.5.dp else 0.dp, if (date == today && !on) C.link else Color.Transparent, CircleShape)
                                    .clickable(role = Role.RadioButton) { picked = date.toEpochDay() }
                                    .semantics { contentDescription = date.format(DATE); selected = on },
                                contentAlignment = Alignment.Center,
                            ) { Num(n.toString(), NumSize.Small, color = if (on) Ink else C.text) }
                        }
                    }
                }
            }
        }
    }
}
