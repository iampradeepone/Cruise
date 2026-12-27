package app.cruise.drivelog

import androidx.compose.foundation.layout.FlowRow

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import kotlin.math.roundToLong
import java.time.format.TextStyle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.semantics.heading
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

/** Which sheet is open, as text so that it survives the app being closed in the background. */
private const val NONE = ""
private const val VEHICLE = "vehicle:"
private const val FILL = "fill:"
private const val REMINDER = "reminder:"

/** The road's height at the 360 dp design width; it follows the phone, see [Sizing]. */
/** The header's height, and where its road starts and its centre line runs, as shares of it. */
private val HERO = 264.dp
private const val HERO_ROAD = 0.62f
private const val HERO_LINE = 0.70f

/** The empty garage's road. */
private val ROAD = 200.dp

@Composable
fun GarageScreen(db: DriveDb, prefs: Prefs, library: Library, options: Options) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reduce = LocalReduceMotion.current
    val say = rememberSay()
    val nav = LocalNav.current
    val garage = library.garage
    var sheet by rememberSaveable { mutableStateOf(NONE) }
    val pager = rememberPagerState(
        initialPage = garage.vehicles.indexOf(garage.inUse(options.vehicle)).coerceAtLeast(0),
    ) { garage.vehicles.size }
    val v = garage.vehicles.getOrNull(pager.currentPage) ?: garage.vehicles.lastOrNull()

    // Show a vehicle that has just been added.
    var count by rememberSaveable { mutableStateOf(garage.vehicles.size) }
    LaunchedEffect(garage.vehicles.size) {
        if (garage.vehicles.size > count) pager.animateScrollToPage(garage.vehicles.size - 1)
        count = garage.vehicles.size
    }

    val entrance = remember { Entrance(reduce) }
    LaunchedEffect(Unit) { entrance.play() }

    if (v == null) EmptyGarage { sheet = VEHICLE } else {
        val fills = remember(garage, v.id) { garage.fills.filter { it.vehicleId == v.id } }
        val odometer = remember(library, v.id) { Garage.odometer(v, garage.fills, library.drives) }
        val reminders = remember(garage, v.id) { garage.reminders.filter { it.vehicleId == v.id } }
        val today = LocalDate.now()

        // Taller with a larger font, so the name and the odometer never meet the vehicle.
        val font = LocalDensity.current.fontScale
        val hero = HERO.shown + 120.dp * (font - 1f).coerceIn(0f, 1f)
        val many = garage.vehicles.size > 1
        val inUse = garage.inUse(options.vehicle)?.id == v.id
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().statusBarsPadding().height(hero).skipOnTouch(entrance, scope)) {
                RoadSurface(
                    null, entrance.lights.value, pager.currentPage + pager.currentPageOffsetFraction,
                    roadTop = HERO_ROAD, roadLine = HERO_LINE, roadBottom = 1f,
                )
                HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                    val shown = garage.vehicles.getOrNull(page) ?: return@HorizontalPager
                    HeroPage(shown, entrance, pager.offsetOf(page))
                }
                // The name, the vehicles and the buttons, in the air above the road.
                Column(Modifier.fillMaxWidth().padding(start = Space.Edge, end = Space.Edge, top = Space.x3)) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                        Column(Modifier.weight(1f).padding(top = Space.x1)) {
                            Title(v.name, maxLines = 1)
                            Muted(
                                listOfNotNull(
                                    stringResource(R.string.vehicle_kind, stringResource(v.fuel.label()), stringResource(v.kind.label()).lowercase(Locale.getDefault())),
                                    if (many && inUse) stringResource(R.string.garage_in_use) else null,
                                ).joinToString(SEP),
                                maxLines = 2,
                            )
                        }
                        RoundButton(R.drawable.ic_edit, stringResource(R.string.vehicle_edit, v.name)) { sheet = VEHICLE + v.id }
                        RoundButton(R.drawable.ic_plus, stringResource(R.string.vehicle_add)) { sheet = VEHICLE }
                    }
                    if (many) {
                        val row = rememberSideRow()
                        Row(
                            // Edge to edge, like the other chip rows, so a chip scrolled aside isn't cut at the margin.
                            Modifier.fillMaxWidth().padding(top = Space.x3).bleed(Space.Edge).sideRow(row).padding(horizontal = Space.Edge),
                            horizontalArrangement = Arrangement.spacedBy(Space.x2),
                        ) {
                            garage.vehicles.forEachIndexed { n, it ->
                                val on = n == pager.currentPage
                                Chip(it.name, on, Modifier.keptInView(row, on, Space.Edge), icon = it.kind.icon()) {
                                    scope.launch { if (reduce) pager.scrollToPage(n) else pager.animateScrollToPage(n) }
                                }
                            }
                        }
                    }
                }
                // The odometer stands on the road.
                Column(Modifier.align(Alignment.BottomStart).padding(start = Space.Edge, bottom = Space.x3)) {
                    Text(stringResource(R.string.odometer), color = Color.White.copy(alpha = 0.72f), style = Type.LabelStrong)
                    val units = LocalUnits.current
                    Figure(
                        String.format(Locale.US, "%,d", Math.round(odometer * entrance.count.value / units.metres)), units.label, NumSize.Stat,
                        color = Color.White, unitColor = Color.White.copy(alpha = 0.72f), spoken = Garage.whole(odometer, units),
                    )
                }
            }
            Column(
                Modifier.padding(horizontal = Space.Edge).padding(top = Space.x3, bottom = Space.Section),
                verticalArrangement = Arrangement.spacedBy(Space.Gap),
            ) {
                if (many && !inUse) Button(stringResource(R.string.vehicle_use), kind = Kind.Second, height = Height.Control) { prefs.change { it.copy(vehicle = v.id) } }
                GarageTiles(
                    db, v, fills, reminders, odometer, options,
                    onAddFill = { sheet = FILL }, onFills = { nav.go(Screen.Fills(v.id)) }, onReminder = { sheet = REMINDER + it },
                )
                ReminderCard(db, v.kind, reminders, odometer) { sheet = REMINDER + it }
            }
        }

        val editing = sheet.substringAfter(':')
        when {
            sheet.startsWith(FILL) -> FillSheet(db, v, fills.firstOrNull { it.id == editing }, fills, odometer, options.currency) { sheet = NONE }
            sheet.startsWith(REMINDER) -> ReminderSheet(db, v, garage.reminders.firstOrNull { it.id == editing }, odometer) { sheet = NONE }
        }
    }
    if (sheet.startsWith(VEHICLE)) VehicleSheet(
        db, garage.vehicles.firstOrNull { it.id == sheet.substringAfter(':') }, garage, library.drives,
    ) { sheet = NONE }
}

fun VehicleKind.label() = when (this) {
    VehicleKind.Car -> R.string.kind_car
    VehicleKind.Bike -> R.string.kind_bike
    VehicleKind.Scooter -> R.string.kind_scooter
}

fun VehicleKind.icon() = when (this) {
    VehicleKind.Car -> R.drawable.ic_car
    VehicleKind.Bike -> R.drawable.ic_bike
    VehicleKind.Scooter -> R.drawable.ic_scooter
}

fun Fuel.label() = when (this) {
    Fuel.Petrol -> R.string.fuel_petrol
    Fuel.Diesel -> R.string.fuel_diesel
    Fuel.Cng -> R.string.fuel_cng
    Fuel.Electric -> R.string.fuel_electric
}

@Composable
private fun EmptyGarage(onAdd: () -> Unit) {
    val reduce = LocalReduceMotion.current
    val entrance = remember { Entrance(reduce) }
    LaunchedEffect(Unit) { entrance.play() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(stringResource(R.string.tab_garage))
        Box(Modifier.fillMaxWidth().height(ROAD.shown)) {
            RoadSurface(null, entrance.lights.value, 0f)
            // An empty road, with a faint vehicle where yours will stand.
            Box(Modifier.fillMaxHeight().fillMaxWidth(VEHICLE_SHARE).graphicsLayer { alpha = 0.35f }) {
                RoadVehicle(VehicleKind.Car, entrance.settle.value, 0f)
            }
        }
        StateView(
            R.drawable.ic_garage, stringResource(R.string.empty_garage_title), stringResource(R.string.empty_garage_text),
            action = stringResource(R.string.vehicle_add), onAction = onAdd,
        )
    }
}

/** Shows where a vehicle was parked in the phone's maps app. False when there is none. */
fun openMap(context: Context, p: Parking, name: String): Boolean {
    val spot = String.format(Locale.US, "%.6f,%.6f", p.lat, p.lon)
    val label = Uri.encode(context.getString(R.string.parked_map_pin, name))
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$spot?q=$spot($label)")))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

/**
 * Every fill-up of one vehicle, as a ledger: what the tanks so far add up to, then each month's
 * fill-ups with that month's total, and how far each fill-up took the car.
 */
@Composable
fun FillsScreen(db: DriveDb, library: Library, vehicleId: String, options: Options) {
    val nav = LocalNav.current
    val v = library.garage.vehicles.firstOrNull { it.id == vehicleId }
    if (v == null) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }
    val fills = remember(library.garage) {
        library.garage.fills.filter { it.vehicleId == v.id }.sortedWith(compareByDescending<FillUp> { it.at }.thenByDescending { it.odometerM })
    }
    val odometer = remember(library) { Garage.odometer(v, library.garage.fills, library.drives) }
    val tanks = remember(fills) { Garage.tanks(fills) }
    val economy = remember(fills) { Garage.economy(fills) }
    // How far the car went before each fill-up, from the one before it on the odometer.
    val driven = remember(fills) {
        val up = fills.sortedBy { it.odometerM }
        up.zipWithNext().associate { (a, b) -> b.id to b.odometerM - a.odometerM }.filterValues { it > 0 }
    }
    val zone = ZoneId.systemDefault()
    val months = remember(fills) { fills.groupBy { YearMonth.from(dateOf(it.at, zone)) }.toList() }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val charging = v.fuel == Fuel.Electric
    val add = stringResource(if (charging) R.string.charge_add else R.string.fill_add)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(stringResource(if (charging) R.string.charges else R.string.fills), onBack = { nav.back() })
            if (fills.isEmpty()) StateView(
                R.drawable.ic_fuel, stringResource(R.string.fills_empty_title), stringResource(R.string.fills_empty_text),
                action = add,
            ) { editing = "" }
            else LazyColumn(
                Modifier.fillMaxSize(),
                // Room under the last row for the add button.
                contentPadding = PaddingValues(start = Space.Edge, end = Space.Edge, bottom = Space.Section + Height.Button + Space.x4 + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            ) {
                item(key = "ledger") { LedgerCard(v, fills, economy, charging, options.currency) }
                months.forEach { (month, list) ->
                    item(key = "m-$month") {
                        MonthHeading(month, list, v, options.currency, Modifier.animateItem())
                    }
                    item(key = "c-$month") {
                        Column(Modifier.animateItem().fillMaxWidth().raised()) {
                            list.forEachIndexed { i, f ->
                                if (i > 0) Rule(if (LocalDensity.current.fontScale > LARGE_TEXT) Space.Card else Space.Card + 40.dp + Space.x3)
                                FillRow(f, v, tanks[f.id], economy, driven[f.id], options.currency) { editing = f.id }
                            }
                        }
                    }
                }
            }
        }
        if (fills.isNotEmpty()) Button(
            add, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(Space.Edge).shadow(6.dp, Corner.M),
            Kind.Main, Height.Button, R.drawable.ic_plus, fill = false,
        ) { editing = "" }
    }
    editing?.let { id -> FillSheet(db, v, fills.firstOrNull { it.id == id }, fills, odometer, options.currency) { editing = null } }
}

/** The yellow card at the top: mileage and cost per distance over every full tank, then the totals. */
@Composable
private fun LedgerCard(v: Vehicle, fills: List<FillUp>, economy: Economy?, charging: Boolean, currency: String) {
    val units = LocalUnits.current
    val far = (fills.maxOf { it.odometerM } - fills.minOf { it.odometerM }).coerceAtLeast(0.0)
    Column(
        Modifier.fillMaxWidth().padding(top = Space.x1).clip(Corner.L).background(Highway).padding(Space.Card),
        verticalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        CompositionLocalProvider(LocalContentColor provides Ink) {
            if (economy != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    Text(stringResource(R.string.fills_mileage), color = ON_YELLOW, style = Type.Label)
                    Figure(Garage.perUnit(economy, units), "${units.label}/${v.fuel.unit}", 48.dp, unitColor = ON_YELLOW)
                }
                Column(Modifier.padding(start = Space.x3).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.fills_per, units.label), color = ON_YELLOW, style = Type.Label)
                    Figure(Garage.money(economy.costPerMetre * units.metres, currency), "", NumSize.Stat)
                }
            } else Text(
                stringResource(
                    if (fills.count { it.full } == 1) { if (charging) R.string.fuel_one_charge else R.string.fuel_one }
                    else { if (charging) R.string.fuel_none_charge else R.string.fuel_none },
                ),
                color = Ink, style = Type.BodyStrong,
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.copy(alpha = 0.15f)))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                LedgerStat(stringResource(R.string.fills_spent), Garage.money(fills.sumOf { it.paid }, currency), "", Modifier.weight(1f))
                LedgerStat(stringResource(if (charging) R.string.fills_energy else R.string.fills_fuel), whole(fills.sumOf { it.amount }), v.fuel.unit, Modifier.weight(1f))
                LedgerStat(stringResource(R.string.fills_driven), whole(far / units.metres), units.label, Modifier.weight(1f))
            }
            Text(
                stringResource(R.string.fills_since, day(fills.minOf { it.at }), pluralStringResource(if (charging) R.plurals.charges_count else R.plurals.fills_count, fills.size, fills.size)),
                color = ON_YELLOW, style = Type.Label,
            )
        }
    }
}

@Composable
private fun LedgerStat(label: String, value: String, unit: String, modifier: Modifier) = Column(
    modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp),
) {
    FitText(label, ON_YELLOW, Type.Label)
    Figure(value, unit, NumSize.Row, unitColor = ON_YELLOW)
}

private fun whole(v: Double) = String.format(Locale.US, "%,d", v.roundToLong())

/** A month's name, with the year when it is not this year, and what was spent in it. */
@Composable
private fun MonthHeading(month: YearMonth, list: List<FillUp>, v: Vehicle, currency: String, modifier: Modifier) {
    val name = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + if (month.year != YearMonth.now().year) " ${month.year}" else ""
    val total = stringResource(R.string.fill_line, Garage.money(list.sumOf { it.paid }, currency), String.format(Locale.US, "%.1f", list.sumOf { it.amount }), v.fuel.unit)
    val m = modifier.fillMaxWidth().padding(start = Space.x1, end = Space.x1, top = Space.x4 + Space.x1, bottom = Space.x2).semantics(mergeDescendants = true) { heading() }
    // With large text the total goes under the name, so neither breaks mid-word.
    if (LocalDensity.current.fontScale > LARGE_TEXT) Column(m) {
        Text(name, style = Type.BodyStrong)
        Muted(total)
    } else Row(m, verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = Type.BodyStrong)
        Muted(total, maxLines = 1)
    }
}

/**
 * One fill-up: what it cost and how much went in, when, and how far the car had gone since the
 * one before. The mileage of the tank it ended sits on the right, coloured against the average.
 */
@Composable
private fun FillRow(f: FillUp, v: Vehicle, tank: Economy?, average: Economy?, drivenM: Double?, currency: String, onClick: () -> Unit) {
    val units = LocalUnits.current
    val source = remember { MutableInteractionSource() }
    // With large text there is no room side by side: the icon goes and the mileage moves under the price.
    val large = LocalDensity.current.fontScale > LARGE_TEXT
    val mileage = @Composable { align: Alignment.Horizontal ->
        // The mileage of the tank this fill-up ended, over the distance it was measured on.
        Column(horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            when {
                tank != null -> {
                    // Colour only adds to the number, which says it all by itself.
                    val tone = when {
                        average == null -> C.text
                        tank.metresPerUnit >= average.metresPerUnit -> C.good
                        tank.metresPerUnit < average.metresPerUnit * 0.9 -> C.warn
                        else -> C.text
                    }
                    Figure(Garage.perUnit(tank, units), "${units.label}/${v.fuel.unit}", NumSize.Row, color = tone)
                }
                !f.full -> Muted(stringResource(R.string.fill_part), style = Type.LabelStrong)
                drivenM == null -> Muted(stringResource(R.string.fills_first), style = Type.LabelStrong)
            }
            if (drivenM != null) Muted(stringResource(if (tank != null) R.string.fills_row_driven else R.string.fills_row_part, Garage.whole(drivenM, units)))
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(source, null, onClickLabel = stringResource(R.string.edit), role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.Card, vertical = Space.x3),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        if (!large) Box(Modifier.size(40.dp).background(Highway.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
            Ico(R.drawable.ic_fuel, IconSize.Small, if (C.dark) Highway else Ink)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // The amount and its unit are kept together on one line.
            Text(
                buildAnnotatedString {
                    append(Garage.money(f.paid, currency))
                    withStyle(SpanStyle(color = C.muted, fontWeight = FontWeight.Normal)) { append("  ·  ${amount(f.amount)}\u00A0${v.fuel.unit}") }
                },
                style = Type.BodyStrong,
            )
            Muted(if (drivenM != null) day(f.at) else stringResource(R.string.fill_at, day(f.at), Garage.whole(f.odometerM, units)))
            if (large) Box(Modifier.padding(top = Space.x1)) { mileage(Alignment.Start) }
        }
        if (!large) mileage(Alignment.End)
    }
}

@Composable
private fun ReminderCard(db: DriveDb, kind: VehicleKind, reminders: List<Reminder>, odometer: Double, onOpen: (String) -> Unit) = Card(padding = 0.dp) {
    val units = LocalUnits.current
    val today = LocalDate.now()
    var doing by remember { mutableStateOf<Reminder?>(null) }
    Heading(stringResource(R.string.reminders), Modifier.padding(start = Space.Card, end = Space.Card, top = Space.Card, bottom = Space.x1))
    if (reminders.isEmpty()) Muted(stringResource(if (kind.twoWheeler) R.string.reminders_empty_two_wheeler else R.string.reminders_empty), Modifier.padding(horizontal = Space.Card, vertical = Space.x2), style = Type.Body)
    Garage.order(reminders, odometer, today).forEachIndexed { i, r ->
        val status = Garage.status(r, odometer, today)
        if (i > 0) Rule(Space.Card)
        val tone = when (status.stage) {
            Stage.Due -> C.warn
            Stage.Soon -> C.link
            Stage.Later -> C.muted
        }
        // Words as well as colour, so the state never depends on colour alone.
        val word = when (status.stage) {
            // "5 days overdue" already says it.
            Stage.Due -> null
            Stage.Soon -> stringResource(R.string.reminder_soon)
            Stage.Later -> null
        }
        ListRow(
            r.title, detail = listOfNotNull(word, Garage.text(status, units)).joinToString(SEP), detailColor = tone,
            onClick = { onOpen(r.id) }, onClickLabel = stringResource(R.string.edit),
        ) {
            Box(
                Modifier.size(Height.Touch).clickable(onClickLabel = stringResource(R.string.reminder_mark_done, r.title), role = Role.Button) { doing = r }
                    .semantics { contentDescription = r.title },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(32.dp).background(tone.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
                    Ico(R.drawable.ic_check, IconSize.Small, tone)
                }
            }
        }
    }
    Button(stringResource(R.string.reminder_add), Modifier.padding(Space.Card), Kind.Second, Height.Control, R.drawable.ic_bell) { onOpen("") }

    doing?.let { DoneDialog(db, it, odometer) { doing = null } }
}
