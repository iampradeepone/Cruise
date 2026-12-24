package app.cruise.drivelog

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/*
 * The Garage's tiles, two to a row: mileage, fuel this month, where the vehicle is parked and what
 * is due next. With large text they stand one under another.
 */

/** Mileage tank by tank, oldest first, for the line on the mileage tile. */
fun tankLine(fills: List<FillUp>): List<Economy> {
    val tanks = Garage.tanks(fills)
    return fills.sortedBy { it.odometerM }.mapNotNull { tanks[it.id] }
}

/** The four tiles. Parked shows only when the vehicle has been parked; then Next up has the row to itself. */
@Composable
fun GarageTiles(
    db: DriveDb, v: Vehicle, fills: List<FillUp>, reminders: List<Reminder>, odometer: Double, options: Options,
    onAddFill: () -> Unit, onFills: () -> Unit, onReminder: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val large = LocalDensity.current.fontScale > LARGE_TEXT
    val mileage = @Composable { m: Modifier -> MileageTile(v, fills, m) }
    val fuel = @Composable { m: Modifier -> FuelTile(v, fills, options.currency, m, onAddFill, onFills) }
    val parked = v.parking?.let { p -> @Composable { m: Modifier -> ParkedTile(p, v.name, options.showMap, m) { scope.launch(Dispatchers.IO) { db.park(v.id, null) } } } }
    val next = @Composable { m: Modifier -> NextUpTile(db, reminders, odometer, m, onReminder) }
    if (large) Column(verticalArrangement = Arrangement.spacedBy(Space.Gap)) {
        mileage(Modifier.fillMaxWidth())
        fuel(Modifier.fillMaxWidth())
        parked?.invoke(Modifier.fillMaxWidth())
        next(Modifier.fillMaxWidth())
    } else Column(verticalArrangement = Arrangement.spacedBy(Space.Gap)) {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.Gap)) {
            mileage(Modifier.weight(1f).fillMaxHeight())
            fuel(Modifier.weight(1f).fillMaxHeight())
        }
        if (parked != null) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.Gap)) {
            parked(Modifier.weight(1f).fillMaxHeight())
            next(Modifier.weight(1f).fillMaxHeight())
        } else next(Modifier.fillMaxWidth())
    }
}

@Composable
private fun TileLabel(text: String, color: androidx.compose.ui.graphics.Color = C.muted) =
    Text(text, color = color, style = Type.LabelStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Mileage on the last full tank, how it moved from the one before, and a line of the last few tanks. */
@Composable
private fun MileageTile(v: Vehicle, fills: List<FillUp>, modifier: Modifier) = Card(modifier, padding = Space.x3) {
    val units = LocalUnits.current
    val line = remember(fills) { tankLine(fills).takeLast(8) }
    val charging = v.fuel == Fuel.Electric
    TileLabel(stringResource(R.string.mileage))
    val last = line.lastOrNull()
    if (last == null) {
        Muted(
            stringResource(
                if (fills.isEmpty()) { if (charging) R.string.fuel_none_charge else R.string.fuel_none }
                else { if (charging) R.string.fuel_one_charge else R.string.fuel_one }
            ),
            Modifier.padding(top = Space.x2),
        )
        return@Card
    }
    Figure(Garage.perUnit(last, units), "${units.label}/${v.fuel.unit}", NumSize.Stat, Modifier.padding(top = Space.x1))
    if (line.size >= 2) {
        val before = line[line.size - 2]
        val change = (last.metresPerUnit - before.metresPerUnit) / units.metres
        if (kotlin.math.abs(change) >= 0.05) Text(
            stringResource(
                if (change > 0) R.string.garage_mileage_up else R.string.garage_mileage_down,
                String.format(java.util.Locale.US, "%.1f", kotlin.math.abs(change)),
            ),
            color = if (change > 0) C.good else C.warn, style = Type.LabelStrong,
        )
    }
    Spacer(Modifier.weight(1f))
    if (line.size >= 2) Spark(line.map { it.metresPerUnit }, Modifier.padding(top = Space.x2).fillMaxWidth().height(32.dp))
}

/** A small line of numbers, the last one marked. */
@Composable
private fun Spark(values: List<Double>, modifier: Modifier) {
    val ink = Highway
    val dot = C.text
    Canvas(modifier.clearAndSetSemantics {}) {
        val lo = values.min()
        val hi = values.max().let { if (it - lo < 1e-6) lo + 1 else it }
        val pad = 4.dp.toPx()
        val at = values.mapIndexed { i, v ->
            Offset(pad + i * (size.width - 2 * pad) / (values.size - 1), size.height - pad - ((v - lo) / (hi - lo)).toFloat() * (size.height - 2 * pad))
        }
        val path = Path().apply { at.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        drawPath(path, ink, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(dot, 3.5.dp.toPx(), at.last())
    }
}

/** What fuel cost this month, what a kilometre costs, and the button to add a fill-up. */
@Composable
private fun FuelTile(v: Vehicle, fills: List<FillUp>, currency: String, modifier: Modifier, onAdd: () -> Unit, onAll: () -> Unit) =
    Card(modifier, padding = Space.x3, onClick = if (fills.isNotEmpty()) onAll else null, onClickLabel = stringResource(R.string.see_all)) {
        val units = LocalUnits.current
        val zone = ZoneId.systemDefault()
        val month = remember(fills) { fills.filter { YearMonth.from(dateOf(it.at, zone)) == YearMonth.now(zone) } }
        val economy = remember(fills) { Garage.economy(fills) }
        val charging = v.fuel == Fuel.Electric
        TileLabel(stringResource(if (charging) R.string.garage_charge_month else R.string.garage_fuel_month))
        Figure(if (month.isEmpty()) "${currency}0" else Garage.money(month.sumOf { it.paid }, currency), "", NumSize.Stat, Modifier.padding(top = Space.x1))
        if (economy != null) Muted(stringResource(R.string.garage_per_km, Garage.money(economy.costPerMetre * units.metres, currency), units.label), maxLines = 1)
        Muted(
            if (month.isEmpty()) stringResource(R.string.garage_fuel_none_month)
            else pluralStringResource(if (charging) R.plurals.charges_count else R.plurals.fills_count, month.size, month.size),
            maxLines = 2, // "None yet this month" needs two lines on a narrow phone
        )
        Spacer(Modifier.weight(1f))
        Button(
            stringResource(if (charging) R.string.charge_add else R.string.fill_add), Modifier.padding(top = Space.x3),
            Kind.Main, Height.Control, onClick = onAdd,
        )
    }

/** Where the vehicle stands, on a small map, and how far away. Tapping opens it in a maps app. */
@Composable
private fun ParkedTile(p: Parking, name: String, showMap: Boolean, modifier: Modifier, onForget: () -> Unit) {
    val context = LocalContext.current
    val units = LocalUnits.current
    val say = rememberSay()
    val here = rememberLocation()
    val noMaps = stringResource(R.string.problem_no_maps)
    val away = here?.let { TrackFilter.distanceM(it.latitude, it.longitude, p.lat, p.lon) }
    val far = when {
        away == null -> "${day(p.at)}, ${time(p.at)}"
        away < 1000 && units == Units.Km -> "${(away / 10).toInt() * 10} m"
        else -> "${distance(away, units)} ${units.label}"
    }
    val open = { if (!openMap(context, p, name)) say(noMaps, null, null, null) }
    Box(modifier.heightIn(min = 150.dp).clip(Corner.L).background(C.card)) {
        if (showMap) {
            CruiseMap(stringResource(R.string.parked_map_label), Modifier.matchParentSize(), pin = Spot(p.lat, p.lon), credit = false)
            // Over the map, so a tap opens the maps app rather than moving the map.
            Box(Modifier.matchParentSize().clickable(role = Role.Button, onClickLabel = stringResource(R.string.parked_show), onClick = open)
                .semantics { contentDescription = "${context.getString(R.string.parked_title)}, $far" })
        } else Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = stringResource(R.string.parked_show), onClick = open).padding(Space.x3),
        ) {
            IconTile(R.drawable.ic_parking)
            Text(stringResource(R.string.parked_title), Modifier.padding(top = Space.x2), style = Type.BodyStrong)
            Muted("${day(p.at)}, ${time(p.at)}")
        }
        if (showMap) Row(
            Modifier.align(Alignment.BottomStart).padding(Space.x2).background(C.card, Corner.Full).padding(horizontal = Space.x3, vertical = 6.dp)
                .clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.garage_parked), style = Type.LabelStrong)
            Muted("$SEP$far")
        }
        Box(
            Modifier.align(Alignment.TopEnd).size(Height.Touch)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.parked_forget), onClick = onForget)
                .semantics { contentDescription = context.getString(R.string.parked_forget_label) },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(28.dp).background(C.card, CircleShape), contentAlignment = Alignment.Center) { Ico(R.drawable.ic_close, IconSize.Small, C.muted) }
        }
    }
}

/** The reminder most worth knowing about: the most overdue, or else the next one ahead. */
@Composable
private fun NextUpTile(db: DriveDb, reminders: List<Reminder>, odometer: Double, modifier: Modifier, onOpen: (String) -> Unit) {
    val units = LocalUnits.current
    val today = LocalDate.now()
    val a = remember(reminders, odometer) { ahead(reminders, odometer, today, 1) }
    val r = a.due ?: a.next.firstOrNull()
    val status = r?.let { Garage.status(it, odometer, today) }
    val due = status?.stage == Stage.Due
    var doing by remember { mutableStateOf<Reminder?>(null) }
    Card(
        modifier, padding = Space.x3, tint = if (due) C.warn.copy(alpha = 0.12f) else null,
        onClick = { onOpen(r?.id ?: "") }, onClickLabel = stringResource(if (r == null) R.string.reminder_add else R.string.reminder_edit),
    ) {
        TileLabel(stringResource(if (due) R.string.garage_overdue else R.string.garage_next_up), if (due) C.warn else C.muted)
        if (r == null || status == null) {
            // No button here: the Reminders card below has the one "Add reminder" (the tile still opens it).
            Text(stringResource(R.string.road_clear), Modifier.padding(top = Space.x2), style = Type.BodyStrong)
            return@Card
        }
        Text(r.title, Modifier.padding(top = Space.x2), style = Type.Heading, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(Garage.text(status, units), color = if (due) C.warn else if (status.stage == Stage.Soon) C.link else C.muted, style = Type.LabelStrong)
        if (a.dueCount > 1) Muted(pluralStringResource(R.plurals.garage_more_due, a.dueCount - 1, a.dueCount - 1))
        Spacer(Modifier.weight(1f))
        Button(stringResource(R.string.garage_mark_done), Modifier.padding(top = Space.x3), Kind.Second, Height.Control) { doing = r }
    }
    doing?.let { DoneDialog(db, it, odometer) { doing = null } }
}

/** Asks before marking a reminder done; a repeating one moves on to its next time. */
@Composable
fun DoneDialog(db: DriveDb, r: Reminder, odometer: Double, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val units = LocalUnits.current
    val today = LocalDate.now()
    val next = Garage.next(r, odometer, today)
    ConfirmDialog(
        stringResource(R.string.reminder_done_title, r.title),
        if (next == null) stringResource(R.string.reminder_done_once)
        else stringResource(R.string.reminder_done_next, Garage.text(Garage.status(next, odometer, today), units).replaceFirstChar { it.lowercase() }),
        stringResource(R.string.done), onClose, danger = false,
    ) {
        scope.launch(Dispatchers.IO) { if (next == null) db.deleteReminder(r.id) else db.save(next) }
    }
}
