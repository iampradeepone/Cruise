package app.cruise.drivelog

import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.clipToBounds

import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.foundation.layout.fillMaxHeight

import androidx.compose.foundation.layout.IntrinsicSize

import androidx.compose.foundation.layout.statusBars

import androidx.compose.foundation.layout.asPaddingValues

import androidx.compose.foundation.layout.WindowInsets


import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

import androidx.compose.ui.layout.onSizeChanged

import androidx.compose.foundation.layout.heightIn

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** Until the tiles have been measured, the map before a drive takes this share of the page. */
private const val HOME_CARD_SHARE = 0.34f

/** How tall the fade is where the home map melts into the page. */
private val FADE = 96.dp

/** The map before a drive is never shorter than this, nor taller than [MAX_MAP]. */
val MIN_MAP = 160.dp
val MAX_MAP = 520.dp

/** The map's height on a page [full] tall before its tiles are measured: a third of it, within limits. */
fun homeCard(full: Dp): Dp = (full * HOME_CARD_SHARE).coerceIn(200.dp, 340.dp)

/**
 * The map's height once the tiles are measured: of the [space] the map and the tiles share, what the
 * tiles [content] leave, within limits.
 */
fun homeMap(space: Dp, content: Dp): Dp = (space - content).coerceIn(MIN_MAP, MAX_MAP)

/** True when tiles [content] tall fit under the smallest map; otherwise the compact tiles are shown. */
fun tilesFit(space: Dp, content: Dp): Boolean = content <= space - MIN_MAP

/** The map's last measured height, so it opens at its right size next time. */
private var lastHomeMap: Dp? = null

private enum class Page { Home, Live, Summary }

/**
 * The Drive tab. Before a drive it shows where you are and how the month is going; during a drive
 * it becomes the live screen; after it, the summary. One map stays underneath throughout, so each
 * change is one continuous movement.
 */
@Composable
fun DrivePage(
    db: DriveDb, prefs: Prefs, library: Library, options: Options, visits: Int,
    recording: Recording?, summary: Long, onSummaryDone: () -> Unit,
) {
    val context = LocalContext.current
    val reduce = LocalReduceMotion.current
    val stage = when {
        recording != null -> Page.Live
        summary != 0L -> Page.Summary
        else -> Page.Home
    }
    val location = if (stage == Page.Home) rememberLocation() else null
    val track by RecordingService.track.collectAsStateWithLifecycle()
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(stage) { follow = true }

    // A recent drive that passed nearby is shown faintly, so the map feels like yours.
    val nearby = remember(library.drives, location?.let { (it.latitude * 100).toInt() to (it.longitude * 100).toInt() }) {
        location?.let { l ->
            library.drives.take(30).firstOrNull { d ->
                listOfNotNull(d.start, d.end).any { TrackFilter.distanceM(it.lat, it.lon, l.latitude, l.longitude) < 3000 }
            }
        }
    }
    val faint by produceState(emptyList<TrackPoint>(), nearby?.id) {
        value = nearby?.let { withContext(Dispatchers.IO) { db.route(it.id) } } ?: emptyList()
    }

    // Movement of the map's covered edges between the stages.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = maxHeight
        // The live panel's real height, measured; 392 dp until it has been drawn once.
        var livePanel by remember { mutableStateOf(392.dp) }
        val mapBottom by animateDpAsState(
            when (stage) {
                Page.Home -> 0.dp
                Page.Live -> livePanel
                Page.Summary -> full
            }, Motion.screen(reduce), label = "map edge",
        )
        // Before a drive the map is a card at the top; for the drive it opens out to the whole screen.
        val card by animateFloatAsState(if (stage == Page.Home) 1f else 0f, Motion.screen(reduce), label = "map card")
        val cardTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Space.x2
        // The map takes what the tiles leave, once they have been measured.
        var homeMapHeight by remember { mutableStateOf(lastHomeMap) }
        val cardHeight by animateDpAsState(
            homeMapHeight ?: homeCard(full), Motion.change(reduce), label = "map height",
        )
        val mapAlpha by animateFloatAsState(if (stage == Page.Summary) 0f else 1f, Motion.screen(reduce), label = "map fade")
        val r = recording
        val now by produceState(SystemClock.elapsedRealtime(), r != null) {
            while (r != null) {
                value = SystemClock.elapsedRealtime()
                delay(500)
            }
        }
        val fresh = r?.lastFixAt != null && now - r.lastFixAt < 6000
        val here = when {
            r?.lat != null && r.lon != null -> locationOf(r.lat, r.lon, r.bearing, if (fresh) r.speedMps.toFloat() else 0f, r.accuracyM ?: 10f)
            location != null -> location
            else -> null
        }

        var creditPx by remember { mutableStateOf(0) }
        // Before a drive the map runs edge to edge from the top of the screen and fades into the page
        // just above the first card; for a drive it opens out to the whole screen.
        val homeMap = cardTop + cardHeight + Space.Gap
        // How far above the fade's foot the map's content and its notes stay: all of it before a
        // drive, half during one, where the fade is shallower to keep more road in view.
        val lift = FADE * (0.5f + 0.5f * card)
        if (options.showMap) Box(
            Modifier.fillMaxWidth().height(full + (homeMap - full) * card).graphicsLayer { alpha = mapAlpha },
        ) {
        CruiseMap(
            stringResource(if (stage == Page.Live) R.string.map_live_label else R.string.map_here_label),
            Modifier.fillMaxSize(),
            route = if (stage == Page.Live) track else emptyList(),
            faint = if (stage == Page.Home) faint else emptyList(),
            mode = if (stage == Page.Live) MapMode.Drive else MapMode.Locate,
            here = here,
            finding = stage == Page.Home && (location == null || location.accuracy > 30f),
            follow = follow, onDragged = { if (stage == Page.Live) follow = false },
            interactive = stage == Page.Live,
            top = 72.dp + (cardTop + 40.dp - 72.dp) * card, bottom = mapBottom + lift,
            intro = stage == Page.Home,
            northUp = options.northUp,
            speedMps = if (fresh) r?.speedMps ?: 0.0 else 0.0,
            growing = stage == Page.Live && !reduce,
            credit = false,
        )
            // The fades that melt the map into the page: under the status bar, and into the page or the
            // live panel below. The same at every stage, so the map never shows a hard edge.
            val bg = C.bg
            Box(
                Modifier.fillMaxWidth().height(cardTop + 48.dp)
                    .background(Brush.verticalGradient(listOf(bg.copy(alpha = 0.92f), bg.copy(alpha = 0.5f), Color.Transparent))),
            )
            val fadeShare = FADE.value / (mapBottom.value + FADE.value)
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(mapBottom + FADE)
                    .background(Brush.verticalGradient(0f to Color.Transparent, fadeShare * 0.55f to bg.copy(alpha = 0.75f), fadeShare to bg, 1f to bg)),
            )
            if (stage != Page.Summary) MapOffline(Modifier.align(Alignment.BottomStart).padding(bottom = mapBottom + lift)) { creditPx = maxOf(creditPx, it) }
        } else if (stage == Page.Live) RouteSketch(track, Modifier.fillMaxWidth().height(full - livePanel).statusBarsPadding().padding(top = 56.dp))

        val creditHeight = with(LocalDensity.current) { creditPx.toDp() }

        // The screen-to-screen movement, so a recent drive's route picture can grow into its page.
        val screen = LocalAnimated.current
        AnimatedContent(
            stage,
            transitionSpec = {
                if (reduce) fadeIn(Motion.press(true)) togetherWith fadeOut(Motion.press(true))
                else (fadeIn(Motion.screen(false)) + slideInVertically(Motion.screen(false)) { it / 6 }) togetherWith
                    (fadeOut(Motion.change(false)) + slideOutVertically(Motion.screen(false)) { it / 8 })
            },
            label = "drive stage",
        ) { s ->
            // The kilometre stone travels from the live screen to the summary, so those two share this
            // movement. Before a drive the page keeps the screen's own, or a recent drive's picture
            // would belong to the wrong movement and stay behind, drawn over the drive's page.
            CompositionLocalProvider(LocalAnimated provides if (s == Page.Home) screen else this) {
            when (s) {
                Page.Home -> Home(db, prefs, library, options, visits, location, cardHeight) {
                    if (it != homeMapHeight) {
                        homeMapHeight = it
                        lastHomeMap = it
                    }
                }
                Page.Live -> recording?.let { Live(it, options, now, fresh, follow, creditHeight + FADE * 0.5f, { livePanel = it }, { follow = true }) { v -> prefs.change { it.copy(northUp = v) } } }
                    ?: Box(Modifier.fillMaxSize())
                Page.Summary -> Summary(db, summary, library.drives, options.showMap, onSummaryDone)
            }
            }
        }
    }
}

/* ---------- Before a drive ---------- */

@Composable
private fun Home(
    db: DriveDb, prefs: Prefs, library: Library, options: Options, visits: Int, location: android.location.Location?,
    cardHeight: Dp, onMap: (Dp) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val units = LocalUnits.current
    val nav = LocalNav.current
    val haptics = rememberHaptics()
    val today = remember(visits) { LocalDate.now() }
    val zone = ZoneId.systemDefault()
    val month = remember(library.drives, today) { Insights.report(library.drives, Period.Month, today, zone) }
    val week = remember(library.drives, today) { Insights.report(library.drives, Period.Week, today, zone) }
    val difference = remember(library.drives, today) { Insights.monthDifference(library.drives, today, zone) }
    val gpsOn = remember(visits) { context.getSystemService(LocationManager::class.java).isLocationEnabled }
    val batteryOk = remember(visits) { batteryIsFree(context) }
    val gpsSleeps = rememberGpsSleeps()
    val notifyOk = remember(visits) { context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() }
    val cutOff = library.cutOff
    var starting by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
    // On the map card's top corner, or at the top of the page when the map is off.
    HomeStatus(
        location,
        Modifier.statusBarsPadding().padding(start = Space.Edge, top = Space.x2 + Space.x3),
        visits,
    )
    Column(Modifier.fillMaxSize()) {
        // Room for the map card, or just for the GPS pill when the map is turned off. The card stays
        // put; only what is under it scrolls, so nothing slides over the map.
        val cardTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Space.x2
        Spacer(Modifier.height(if (options.showMap) cardTop + cardHeight else cardTop + 56.dp))
        BoxWithConstraints(Modifier.weight(1f)) {
            // The room the map and the tiles share: the map's own and this window under it.
            val space = cardHeight + maxHeight
            // The full tiles if they fit above the smallest map, else the compact ones. The full ones are
            // first measured unplaced (without shared movement), and the map takes what the chosen ones leave.
            val page = @Composable { compact: Boolean, probe: Boolean ->
                Column(Modifier.padding(top = Space.Gap)) {
                    Column(Modifier.padding(horizontal = Space.Edge), verticalArrangement = Arrangement.spacedBy(Space.Gap)) {
                        if (!gpsOn) Notice(
                            R.drawable.ic_pin, stringResource(R.string.problem_location_off), stringResource(R.string.problem_location_off_text),
                            stringResource(R.string.action_turn_on),
                        ) { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                        if (cutOff != null) Notice(
                            R.drawable.ic_halt, stringResource(R.string.cutoff_title),
                            stringResource(R.string.cutoff_text, distance(cutOff.totals.distanceM, units), units.label, time(cutOff.startedAt)),
                            stringResource(R.string.cutoff_save), tone = C.link,
                        ) { scope.launch(Dispatchers.IO) { db.saveUnfinished(cutOff) } }
                        if (gpsSleeps) Notice(
                            R.drawable.ic_battery, stringResource(R.string.problem_saver), stringResource(R.string.problem_saver_text),
                            stringResource(R.string.action_settings),
                        ) { openBatterySaver(context) }
                        if (!batteryOk) Notice(
                            R.drawable.ic_battery, stringResource(R.string.problem_battery), stringResource(R.string.problem_battery_text),
                            stringResource(R.string.action_allow),
                        ) { askForBattery(context) }
                        if (!notifyOk) Notice(
                            R.drawable.ic_bell, stringResource(R.string.problem_notifications), stringResource(R.string.problem_notifications_text),
                            stringResource(R.string.action_turn_on), tone = C.muted,
                        ) { openNotificationSettings(context) }
                        if (library.drives.isEmpty()) Card {
                            StateView(
                                R.drawable.ic_drive, stringResource(R.string.empty_drives_title), stringResource(R.string.empty_drives_text),
                                art = { KmStone(0.0, 56.dp) },
                            )
                        } else if (compact) {
                            // A short page: the month and week in one strip, the last drive and parking side by side.
                            GlanceStrip(month, week)
                            val spot = parked(library.garage, options)
                            val large = LocalDensity.current.fontScale > LARGE_TEXT
                            val last = @Composable { m: Modifier -> LastDriveTile(db, library.drives.first(), m) { nav.go(Screen.DriveDetail(it)) } }
                            if (spot == null) last(Modifier.fillMaxWidth())
                            else if (large) {
                                last(Modifier.fillMaxWidth())
                                ParkedTile(spot.first, spot.second, location, Modifier.fillMaxWidth())
                            } else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                                last(Modifier.weight(1f).fillMaxHeight())
                                ParkedTile(spot.first, spot.second, location, Modifier.weight(1f).fillMaxHeight())
                            }
                        } else {
                            // The month and the week side by side; with large text the week goes under the month.
                            val large = LocalDensity.current.fontScale > LARGE_TEXT
                            val monthTile = @Composable { m: Modifier -> MonthTile(month, difference, m) }
                            val weekTile = @Composable { m: Modifier -> WeekTile(week, m) }
                            if (large) {
                                monthTile(Modifier)
                                weekTile(Modifier)
                            } else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.Gap)) {
                                monthTile(Modifier.weight(1f).fillMaxHeight())
                                weekTile(Modifier.weight(1f).fillMaxHeight())
                            }
                            DriveRow(db, library.drives.first(), shared = !probe) { nav.go(Screen.DriveDetail(it)) }
                        }
                        if (!compact || library.drives.isEmpty()) parked(library.garage, options)?.let { (v, p) -> ParkedRow(v, p, location) }
                    }
                }
            }
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxSize().clipToBounds().verticalScroll(scroll)) {
                SubcomposeLayout(Modifier.fillMaxWidth()) { c ->
                    val loose = c.copy(minHeight = 0, maxHeight = Constraints.Infinity)
                    val wide = subcompose("probe") { page(false, true) }.maxOfOrNull { it.measure(loose).height } ?: 0
                    val fits = tilesFit(space, wide.toDp())
                    val shown = subcompose(if (fits) "wide" else "compact") { page(!fits, false) }.map { it.measure(loose) }
                    val h = shown.maxOfOrNull { it.height } ?: 0
                    val map = homeMap(space, h.toDp())
                    onMap(map)
                    // Where even the tallest map leaves room, the tiles still sit just above Start.
                    val above = (space - map - h.toDp()).coerceAtLeast(0.dp).roundToPx()
                    layout(c.maxWidth, h + above) { shown.forEach { it.place(0, above) } }
                }
            }

            // Content scrolling under the start button fades instead of being cut.
            if (scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(Space.x6).background(Brush.verticalGradient(listOf(Color.Transparent, C.bg))))
        }
        Column(Modifier.background(C.bg)) {
            val garage = library.garage
            val inUse = garage.inUse(options.vehicle)
            val start = {
                starting = true
                haptics(HapticFeedbackType.Confirm)
                RecordingService.start(context)
            }
            // The same gap above Start as between the tiles.
            val edges = Modifier.padding(start = Space.Edge, end = Space.Edge, top = Space.Gap, bottom = Space.x3)
            // With more than one vehicle, Start shares a dark bar with the one in use, which opens the others.
            if (garage.vehicles.size > 1 && cutOff == null && inUse != null) {
                val odometer = remember(library, inUse.id) { Garage.odometer(inUse, garage.fills, library.drives) }
                IgnitionBar(inUse, odometer, starting, edges, onVehicle = { picking = true }, onStart = start)
            } else Button(
                stringResource(if (cutOff != null) R.string.continue_drive else R.string.start_drive),
                edges.fillMaxWidth(), height = Height.Main, icon = R.drawable.ic_play,
                busy = starting, onClick = start,
            )
        }
    }
    }
    if (picking) Sheet(stringResource(R.string.drive_with), onDismiss = { picking = false }) {
        val inUse = library.garage.inUse(options.vehicle)
        Muted(stringResource(R.string.drive_with_text), Modifier.padding(horizontal = Space.x1))
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            library.garage.vehicles.forEach { v ->
                val odometer = remember(library, v.id) { Garage.odometer(v, library.garage.fills, library.drives) }
                VehicleChoice(v, odometer, picked = v.id == inUse?.id) {
                    prefs.change { it.copy(vehicle = v.id) }
                    picking = false
                }
            }
        }
        Spacer(Modifier.height(Space.x2))
    }
    // If Android refused to start, the button must not stay busy.
    LaunchedEffect(starting) {
        if (starting) {
            delay(4000)
            starting = false
        }
    }
}

/** This month: its stone, how many drives, how long, and how it compares with last month. */
@Composable
private fun MonthTile(month: Report, difference: Double?, modifier: Modifier) = Card(modifier, padding = Space.x3) {
    val units = LocalUnits.current
    Text(month.title, Modifier.padding(bottom = Space.x2), style = Type.LabelStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
        KmStone(month.metres, 46.dp.shown, shown = distance(rolling(month.metres, key = month.metres), units, short = true))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Muted(if (month.drives == 0) stringResource(R.string.home_month_none) else driveCount(month.drives), maxLines = 2)
            if (month.drives > 0) Muted(shownDuration(month.activeMs), maxLines = 2)
            if (difference != null && abs(difference) >= 1000) {
                val said = stringResource(
                    if (difference > 0) R.string.home_month_more else R.string.home_month_less,
                    distance(abs(difference), units, short = true), units.label,
                )
                Text(
                    "${if (difference > 0) "+" else "−"}${distance(abs(difference), units, short = true)} ${units.label}",
                    Modifier.semantics { contentDescription = said },
                    color = C.link, style = Type.LabelStrong, maxLines = 1,
                )
            }
        }
    }
}

/** This week, a bar a day. */
@Composable
private fun WeekTile(week: Report, modifier: Modifier) = Card(modifier, padding = Space.x3) {
    val units = LocalUnits.current
    Row(Modifier.padding(bottom = Space.x2), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.this_week), Modifier.weight(1f), style = Type.LabelStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Figure(distance(week.metres, units), units.label, NumSize.Small)
    }
    Spacer(Modifier.weight(1f))
    Bars(week, picked = week.current, height = 32.dp, labelAll = false, initials = true)
}

/**
 * The vehicle in use and Start, on one dark bar like a dashboard: the vehicle's picture, name,
 * fuel and odometer open the list of vehicles; the yellow button starts the drive.
 */
@Composable
private fun IgnitionBar(
    v: Vehicle, odometer: Double, starting: Boolean, modifier: Modifier, onVehicle: () -> Unit, onStart: () -> Unit,
) {
    val units = LocalUnits.current
    val dark = LocalDark.current
    val source = remember { MutableInteractionSource() }
    val said = stringResource(R.string.vehicle_change, v.name)
    val kind = stringResource(v.kind.label()).lowercase(java.util.Locale.getDefault())
    val read = String.format(java.util.Locale.US, "%,d", Math.round(odometer / units.metres))
    val soft = Color(0xFFC3CBD0)
    // On a narrow screen or with large text, the name gets the room: no picture, just the odometer.
    val large = LocalDensity.current.fontScale > LARGE_TEXT
    val narrow = LocalWindowInfo.current.containerSize.width / LocalDensity.current.density < 360
    val compact = large || narrow
    Row(
        modifier.fillMaxWidth().clip(Corner.L).background(if (dark) C.card else Ink).padding(Space.x2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x2),
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = Height.Main).pressScale(source).clip(Corner.M)
                .clickable(source, null, role = Role.Button, onClick = onVehicle)
                .semantics(mergeDescendants = true) { contentDescription = said }.padding(start = Space.x1, end = Space.x1),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
        ) {
            if (!compact) Box(Modifier.size(48.dp).background(Highway.copy(alpha = 0.16f), Corner.M), contentAlignment = Alignment.Center) {
                Ico(v.kind.icon(), IconSize.Regular, Highway)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                    Text(v.name, Modifier.weight(1f, fill = false), style = Type.BodyStrong, color = Color.White, maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.rotate(90f)) { Ico(R.drawable.ic_next, 14.dp, soft) }
                }
                Text(
                    // The reading first: when the line runs short, the kind is what gets cut.
                    if (compact) "$read\u00A0${units.label}" else "$read\u00A0${units.label}" + SEP + stringResource(R.string.vehicle_kind, stringResource(v.fuel.label()), kind),
                    style = Type.Label, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Button(
            stringResource(R.string.start_short), Modifier.widthIn(min = 120.dp), height = Height.Main, icon = R.drawable.ic_play,
            busy = starting, fill = false, onClick = onStart,
        )
    }
}

/**
 * One vehicle in the sheet that picks which one a drive is saved to: its picture in a tile, its
 * name, fuel and odometer, and a round mark. The one in use is outlined and tinted in highway yellow.
 */
@Composable
private fun VehicleChoice(v: Vehicle, odometer: Double, picked: Boolean, onPick: () -> Unit) {
    val units = LocalUnits.current
    val dark = LocalDark.current
    val reduce = LocalReduceMotion.current
    val back by animateColorAsState(
        if (!picked) C.bg else if (dark) Highway.copy(alpha = 0.12f) else Color(0xFFFFF3C4), Motion.change(reduce), label = "choice",
    )
    val edge by animateColorAsState(if (picked) Highway else Color.Transparent, Motion.change(reduce), label = "choice edge")
    val source = remember { MutableInteractionSource() }
    val kind = stringResource(v.kind.label()).lowercase(java.util.Locale.getDefault())
    val read = String.format(java.util.Locale.US, "%,d", Math.round(odometer / units.metres))
    Row(
        Modifier.fillMaxWidth().pressScale(source).clip(Corner.L).background(back).border(2.dp, edge, Corner.L)
            .selectable(picked, source, null, role = Role.RadioButton, onClick = onPick)
            .heightIn(min = 76.dp).padding(horizontal = Space.x3, vertical = Space.x3),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        Box(
            Modifier.size(52.dp).background(if (picked) Highway else C.raised, Corner.M), contentAlignment = Alignment.Center,
        ) { Ico(v.kind.icon(), 28.dp, if (picked) Ink else C.text) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(v.name, style = Type.BodyStrong, color = C.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Muted(stringResource(R.string.vehicle_kind, stringResource(v.fuel.label()), kind) + SEP + "$read\u00A0${units.label}", maxLines = 2)
        }
        // A radio mark: a ring, filled with a tick when picked.
        Box(
            Modifier.size(26.dp).then(if (picked) Modifier.background(Highway, CircleShape) else Modifier.border(2.dp, C.line, CircleShape)),
            contentAlignment = Alignment.Center,
        ) { if (picked) Ico(R.drawable.ic_check, 16.dp, Ink) }
    }
}

/** The month and the week in one strip, for a short page; with large text, one above the other. */
@Composable
private fun GlanceStrip(month: Report, week: Report) = Card(padding = Space.x3) {
    val units = LocalUnits.current
    val large = LocalDensity.current.fontScale > LARGE_TEXT
    val monthPart = @Composable { m: Modifier ->
        Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
            KmStone(month.metres, 30.dp, shown = distance(rolling(month.metres, key = month.metres), units, short = true))
            Column(Modifier.weight(1f)) {
                Muted(month.title, maxLines = 1)
                Text(if (month.drives == 0) stringResource(R.string.home_month_none) else driveCount(month.drives), style = Type.LabelStrong, maxLines = 2)
                if (month.drives > 0) Muted(shownDuration(month.activeMs), maxLines = 1)
            }
        }
    }
    val weekPart = @Composable { m: Modifier ->
        Column(m, verticalArrangement = Arrangement.spacedBy(Space.x1)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Muted(stringResource(R.string.week_short), Modifier.weight(1f), maxLines = 1)
                Figure(distance(week.metres, units), units.label, NumSize.Small)
            }
            MiniBars(week)
        }
    }
    if (large) Column(verticalArrangement = Arrangement.spacedBy(Space.x3)) {
        monthPart(Modifier.fillMaxWidth())
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
        weekPart(Modifier.fillMaxWidth())
    } else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
        monthPart(Modifier.weight(1f))
        Box(Modifier.width(1.dp).fillMaxHeight().background(C.line))
        weekPart(Modifier.width(96.dp).align(Alignment.CenterVertically))
    }
}

/** The week as seven small bars without labels; today's in highway yellow. */
@Composable
private fun MiniBars(week: Report) {
    val units = LocalUnits.current
    val high = week.bars.maxOf { it.metres }.coerceAtLeast(1.0)
    val said = stringResource(R.string.this_week) + ", " + distance(week.metres, units) + " " + units.spoken
    Row(
        Modifier.fillMaxWidth().height(18.dp).clearAndSetSemantics { contentDescription = said },
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom,
    ) {
        week.bars.forEachIndexed { i, bar ->
            val color = if (bar.metres <= 0) C.raised else if (i == week.current) Highway else C.bar
            Box(Modifier.weight(1f).height(maxOf(3.dp, 18.dp * (bar.metres / high).toFloat())).background(color, RoundedCornerShape(2.dp)))
        }
    }
}

/** The last drive in half a row: a small route, its name, distance and day. */
@Composable
private fun LastDriveTile(db: DriveDb, d: Drive, modifier: Modifier, onOpen: (Long) -> Unit) {
    val units = LocalUnits.current
    val points by produceState(Thumbs.get(d.id) ?: emptyList(), d.id) {
        if (value.isEmpty()) value = withContext(Dispatchers.IO) { db.samplePoints(d.id) }.also { Thumbs.put(d.id, it) }
    }
    Card(modifier, padding = Space.x3, onClick = { onOpen(d.id) }, onClickLabel = stringResource(R.string.open)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted(stringResource(R.string.last_drive), Modifier.weight(1f), maxLines = 1)
            if (points.isNotEmpty()) RouteSketch(points, Modifier.size(28.dp, 20.dp), small = true)
        }
        Text(d.name, style = Type.LabelStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Muted("${distance(d.totals.distanceM, units)} ${units.label}$SEP${shownDuration(d.activeMs)}", maxLines = 2)
    }
}

/** Where a vehicle was left, in half a row. Opens it in a maps app. */
@Composable
private fun ParkedTile(v: Vehicle, p: Parking, here: android.location.Location?, modifier: Modifier) {
    val context = LocalContext.current
    val units = LocalUnits.current
    val say = rememberSay()
    val noMaps = stringResource(R.string.problem_no_maps)
    Card(modifier, padding = Space.x3, onClick = { if (!openMap(context, p, v.name)) say(noMaps, null, null, null) }, onClickLabel = stringResource(R.string.parked_show)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted(stringResource(R.string.home_parked), Modifier.weight(1f), maxLines = 1)
            Ico(R.drawable.ic_parking, IconSize.Small, C.muted)
        }
        val away = here?.let { TrackFilter.distanceM(it.latitude, it.longitude, p.lat, p.lon) }
        val shown = away?.let {
            if (it < 1000 && units == Units.Km) stringResource(R.string.parked_away, ((it / 10).toInt() * 10).toString(), "m")
            else stringResource(R.string.parked_away, distance(it, units), units.label)
        } ?: v.name
        Text(shown, style = Type.LabelStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Today's time, or the day for an older one, so it stays on one line in half a row.
        val today = java.time.Instant.ofEpochMilli(p.at).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
        Muted(if (today) time(p.at) else day(p.at), maxLines = 2)
    }
}

/** The vehicle in use if it is parked, else the one parked most recently. */
private fun parked(garage: GarageData, options: Options): Pair<Vehicle, Parking>? {
    val inUse = garage.inUse(options.vehicle)
    inUse?.parking?.let { return inUse to it }
    return garage.vehicles.filter { it.parking != null }.maxByOrNull { it.parking!!.at }?.let { it to it.parking!! }
}

/** Where a vehicle was left, and how far away that is. Opens it in a maps app. */
@Composable
private fun ParkedRow(v: Vehicle, p: Parking, here: android.location.Location?) {
    val context = LocalContext.current
    val units = LocalUnits.current
    val say = rememberSay()
    val noMaps = stringResource(R.string.problem_no_maps)
    Card(padding = Space.x3, onClick = { if (!openMap(context, p, v.name)) say(noMaps, null, null, null) }, onClickLabel = stringResource(R.string.parked_show)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
            IconTile(R.drawable.ic_parking)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Muted("${stringResource(R.string.home_parked)}$SEP${v.name}", maxLines = 1)
                Text("${day(p.at)}, ${time(p.at)}", style = Type.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            here?.let { TrackFilter.distanceM(it.latitude, it.longitude, p.lat, p.lon) }?.let { away ->
                if (away < 1000 && units == Units.Km) Figure(((away / 10).toInt() * 10).toString(), "m", NumSize.Row)
                else Figure(distance(away, units), units.label, NumSize.Row)
            }
        }
    }
}

@Composable
private fun HomeStatus(location: android.location.Location?, modifier: Modifier, visits: Int) {
    val context = LocalContext.current
    val gpsOn = remember(visits) { context.getSystemService(LocationManager::class.java).isLocationEnabled }
    when {
        !gpsOn -> StatusPill(C.warn, stringResource(R.string.gps_off), modifier = modifier)
        location == null -> StatusPill(C.muted, stringResource(R.string.gps_finding), modifier = modifier, pulse = true)
        location.accuracy > 25f -> StatusPill(C.warn, stringResource(R.string.gps_weak), stringResource(R.string.gps_within, Math.round(location.accuracy)), modifier, pulse = true)
        else -> StatusPill(C.good, stringResource(R.string.gps_ready), stringResource(R.string.gps_within, Math.round(location.accuracy)), modifier)
    }
}

/* ---------- During a drive ---------- */

/** Shorter than finishing, as a pause is easily undone. */
const val HOLD_TO_PAUSE_MS = 600

@Composable
private fun Live(
    r: Recording, options: Options, now: Long, fresh: Boolean, follow: Boolean,
    /** The offline note's height, so the map's buttons sit above it and never cover it. */
    credit: Dp,
    /** Told the panel's height from the bottom of the screen, which is where the map stops. */
    onPanel: (Dp) -> Unit,
    onFollow: () -> Unit, onNorthUp: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val units = LocalUnits.current
    val haptics = rememberHaptics()
    DisposableEffect(options.keepScreenOn) {
        view.keepScreenOn = options.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    val send = { action: String -> RecordingService.send(context, action) }
    val lost = !r.paused && r.lastFixAt != null && !fresh
    // Battery Saver stops GPS while the phone is locked, which leaves straight lines in the route.
    val gpsSleeps = rememberGpsSleeps()
    val waiting = !r.paused && r.lastFixAt == null

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            val pill = Modifier.statusBarsPadding().padding(start = Space.Edge, end = Space.Edge, top = Space.x3)
            when {
                r.autoPaused -> StatusPill(C.muted, stringResource(R.string.live_auto_paused), modifier = pill)
                r.paused -> StatusPill(C.muted, stringResource(R.string.live_paused), modifier = pill)
                gpsSleeps -> StatusPill(C.warn, stringResource(R.string.live_recording), stringResource(R.string.live_saver_detail), pill, pulse = true)
                lost -> StatusPill(C.warn, stringResource(R.string.live_gps_lost), stringResource(R.string.live_gps_lost_detail), pill, pulse = true)
                waiting -> StatusPill(C.warn, stringResource(R.string.live_recording), stringResource(R.string.gps_finding), pill, pulse = true)
                (r.accuracyM ?: 0f) > 25f -> StatusPill(C.warn, stringResource(R.string.live_recording), stringResource(R.string.gps_weak_within, Math.round(r.accuracyM ?: 0f)), pill, pulse = true)
                else -> StatusPill(Color(0xFFFF6B3D), stringResource(R.string.live_recording), stringResource(R.string.gps_within, Math.round(r.accuracyM ?: 0f)), pill, pulse = true)
            }
            if (options.showMap) Column(
                Modifier.align(Alignment.BottomEnd).padding(end = Space.Edge, bottom = credit + Space.x2),
                verticalArrangement = Arrangement.spacedBy(Space.x3), horizontalAlignment = Alignment.End,
            ) {
                MapButton(
                    if (options.northUp) R.drawable.ic_compass_north else R.drawable.ic_compass_heading,
                    stringResource(if (options.northUp) R.string.live_heading_up else R.string.live_north_up),
                ) { onNorthUp(!options.northUp) }
                AnimatedVisibility(!follow, enter = fadeIn(Motion.change(false)), exit = fadeOut(Motion.change(false))) {
                    MapButton(R.drawable.ic_centre, stringResource(R.string.live_recentre), wide = true, onClick = onFollow)
                }
            }
        }
        // The panel keeps the tallest height it has had,
        // so pausing does not move the map or its buttons.
        val density = LocalDensity.current
        var tallest by remember { mutableStateOf(0.dp) }
        Column(
            Modifier.onSizeChanged { with(density) { onPanel(it.height.toDp()) } }
                // Flat on the page, which the map fades into above it, rather than a card floating over the map.
                .background(C.bg).navigationBarsPadding()
                .heightIn(min = tallest).onSizeChanged { with(density) { if (it.height.toDp() > tallest) tallest = it.height.toDp() } }
                .padding(start = Space.Edge, end = Space.Edge, top = Space.x2, bottom = Space.x3),
            verticalArrangement = Arrangement.spacedBy(Space.x3, Alignment.Bottom),
        ) {
            val time = clock(r.activeMs(maxOf(now, r.runningSince ?: now)))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (r.paused) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.x1)) {
                    Text(stringResource(if (r.autoPaused) R.string.live_auto_paused else R.string.live_paused), style = Type.Title)
                    Muted(stringResource(if (r.autoPaused) R.string.live_auto_paused_text else R.string.live_paused_text), style = Type.Body)
                } else {
                    val shown = if (fresh) speed(r.speedMps, units) else "–"
                    // The largest thing on screen. Three digits are drawn smaller so the unit still fits.
                    val size = (if (shown.length > 2) NumSize.Big * 0.85f else NumSize.Big * 1.1f).shown
                    Figure(
                        shown, units.speed, size, Modifier.weight(1f),
                        unitSize = size * 0.3f,
                        spoken = stringResource(R.string.live_speed_spoken, shown, units.speed),
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Space.x2)) {
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.semantics(mergeDescendants = true) {}) {
                        Muted(stringResource(R.string.stat_distance), style = Type.Label)
                        Figure(distance(r.totals.distanceM, units), units.label, NumSize.Stat)
                    }
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.semantics(mergeDescendants = true) {}) {
                        Muted(stringResource(R.string.stat_time), style = Type.Label)
                        Figure(time, "", NumSize.Row)
                    }
                }
            }
            if (!r.paused) SpeedBar(if (fresh) r.speedMps else 0.0)
            // The unit is kept whole: a line may break before "km/h" but not inside it.
            Muted(
                stringResource(R.string.live_avg_top, speed(averageOf(r.totals), units), speed(r.totals.maxSpeedMps, units), units.speed.replace("/", "/\u2060")),
                style = Type.Label, maxLines = 2,
            )
            // Side by side; with large text one above the other, so each says in full what it does.
            val stacked = LocalDensity.current.fontScale > LARGE_TEXT
            val buttons = @Composable { content: @Composable (Modifier) -> Unit ->
                if (stacked) Column(verticalArrangement = Arrangement.spacedBy(Space.x3)) { content(Modifier.fillMaxWidth()) }
                else Row(horizontalArrangement = Arrangement.spacedBy(Space.x3)) { content(Modifier.weight(1f)) }
            }
            if (r.paused) buttons { m ->
                Button(stringResource(R.string.live_resume), m, height = Height.Drive, icon = R.drawable.ic_play) {
                    haptics(HapticFeedbackType.Confirm)
                    send(RecordingService.RESUME)
                }
                HoldButton(stringResource(R.string.live_finish), stringResource(R.string.live_keep_holding), m, main = false) {
                    send(RecordingService.FINISH)
                }
            } else buttons { m ->
                // Held too, so a touch in a pocket or a bump cannot stop the route being traced.
                HoldButton(stringResource(R.string.live_hold_pause), stringResource(R.string.live_keep_holding), m, main = false,
                    icon = R.drawable.ic_pause, holdMs = HOLD_TO_PAUSE_MS) {
                    send(RecordingService.PAUSE)
                }
                HoldButton(stringResource(R.string.live_finish), stringResource(R.string.live_keep_holding), m) {
                    send(RecordingService.FINISH)
                }
            }
        }
    }
}

/** A map control big enough to hit while driving. */
@Composable
private fun MapButton(icon: Int, label: String, wide: Boolean = false, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        Modifier.height(64.dp).then(if (wide) Modifier else Modifier.width(64.dp)).pressScale(source).raised(Corner.Full)
            .clickable(source, null, onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }.padding(horizontal = if (wide) Space.x6 else 0.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x2, Alignment.CenterHorizontally),
    ) {
        Ico(icon, IconSize.Nav)
        if (wide) Text(label, style = Type.Button)
    }
}

/* ---------- After a drive ---------- */

/**
 * Shown once, right after a drive: the route just driven fills the screen behind one card, as the
 * drive itself was shown. Finishing by mistake can be taken back here.
 */
@Composable
private fun Summary(db: DriveDb, id: Long, drives: List<Drive>, showMap: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val units = LocalUnits.current
    val nav = LocalNav.current
    val density = LocalDensity.current
    val data by produceState<Triple<Drive, List<TrackPoint>, Int>?>(null, id) {
        val found = withContext(Dispatchers.IO) {
            db.drive(id)?.let { d -> val points = db.points(id); Triple(d, points, Insights.stops(points).size) }
        }
        if (found == null) onDone() else value = found
    }
    BackHandler(onBack = onDone)
    val (d, points, stops) = data ?: return Box(Modifier.fillMaxSize())
    var tag by remember(d.id) { mutableStateOf(d.tag) }
    var reopening by remember { mutableStateOf(false) }
    var cardHeight by remember { mutableStateOf(0.dp) }
    val topBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp

    BoxWithConstraints(Modifier.fillMaxSize().background(C.bg)) {
        if (showMap) CruiseMap(
            stringResource(R.string.map_route_label), Modifier.fillMaxSize(), route = points,
            top = topBar, bottom = cardHeight, credit = false,
        ) else RouteSketch(points, Modifier.fillMaxWidth().height((maxHeight - cardHeight).coerceAtLeast(0.dp)).padding(top = topBar, bottom = Space.x3))

        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = Space.Edge, end = Space.Edge, top = Space.x3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            StatusPill(C.good, stringResource(R.string.summary_title), modifier = Modifier.weight(1f, fill = false).padding(end = Space.x3))
            RoundButton(R.drawable.ic_close, stringResource(R.string.done), onClick = onDone)
        }

        Column(
            Modifier.align(Alignment.BottomCenter)
                .onSizeChanged { with(density) { cardHeight = it.height.toDp() } }
                .navigationBarsPadding().padding(start = Space.x2, end = Space.x2, bottom = Space.x2)
                // On a short screen or with large text the card scrolls rather than cover the buttons above.
                .heightIn(max = maxHeight - topBar)
                .raised(RoundedCornerShape(28.dp))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.x3, vertical = Space.Card),
            verticalArrangement = Arrangement.spacedBy(Space.x3),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                KmStone(d.totals.distanceM, 78.dp.shown, Modifier.shared("stone"), shown = distance(rolling(d.totals.distanceM, 900), units, short = true))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.x1)) {
                    Heading(Places.title(d.from, d.to) ?: defaultName(d.startedAt))
                    Muted(
                        time(d.startedAt) + SEP + shownDuration(d.activeMs) +
                            if (stops == 0) "" else SEP + pluralStringResource(R.plurals.stops, stops, stops),
                    )
                }
            }
            Row {
                Stat(stringResource(R.string.stat_moving), clock(d.totals.movingMs), modifier = Modifier.weight(1f))
                Stat(stringResource(R.string.stat_average), speed(d.averageMps, units), units.speed, Modifier.weight(1f))
                Stat(stringResource(R.string.stat_top), speed(d.totals.maxSpeedMps, units), units.speed, Modifier.weight(1f))
            }
            TagPick(drives, tag) { t ->
                tag = t
                scope.launch(Dispatchers.IO) { db.setTag(id, t) }
            }
            Column {
                Button(stringResource(R.string.summary_see), height = Height.Main) {
                    onDone()
                    nav.go(Screen.DriveDetail(id))
                }
                Button(stringResource(R.string.summary_keep_recording), kind = Kind.Quiet, height = Height.Touch, busy = reopening) {
                    reopening = true
                    scope.launch {
                        withContext(Dispatchers.IO) { db.reopen(id) }
                        RecordingService.start(context)
                    }
                }
            }
        }
    }
}

fun openNotificationSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
}
