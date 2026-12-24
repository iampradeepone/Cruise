package app.cruise.drivelog

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.pow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Which place is open, as text so that it survives the app being closed in the background. */
private fun key(p: Place?, s: Spot) = "${p?.id ?: ""}|${s.lat}|${s.lon}"

/** How tall the map of places is, its top under the status bar. */
private val PLACES_MAP = 340.dp

/**
 * Every saved place on one map, each with how many drives ended there, then the same places as a
 * list with their share of all drives, and spots that are often stopped at but have no name yet.
 */
@Composable
fun PlacesScreen(db: DriveDb, library: Library, options: Options) {
    val nav = LocalNav.current
    val often = remember(library) { Places.often(library.drives, library.places) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val visits = remember(library) {
        library.places.associate { p -> p.id to library.drives.filter { it.to?.id == p.id } }
    }
    val ordered = remember(library) { library.places.sortedWith(compareByDescending<Place> { visits[it.id]?.size ?: 0 }.thenBy { it.name }) }
    val empty = library.places.isEmpty() && often.isEmpty()
    val withMap = options.showMap && !empty
    Box(Modifier.fillMaxSize()) {
        val scroll = rememberScrollState()
        // Once the map has scrolled away, the bar gets a ground of its own so the list never runs under it.
        val solid = with(LocalDensity.current) { scroll.value > (PLACES_MAP - 96.dp).toPx() }
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            if (withMap) Box(Modifier.fillMaxWidth().height(PLACES_MAP)) {
                val marks = remember(ordered, often, visits) {
                    ordered.map { MapPlace(Spot(it.lat, it.lon), it.name, visits[it.id]?.size ?: 0) } +
                        often.map { MapPlace(it.spot, null, it.visits) }
                }
                // Framed as a route through every mark, so they all show.
                val frame = remember(marks) { marks.map { TrackPoint(0, it.spot.lat, it.spot.lon, null, null, 0f, 0, true) } }
                CruiseMap(
                    stringResource(R.string.places_map_label), Modifier.fillMaxSize(), fitTo = frame, places = marks,
                    // The marks stand above their places, so the top keeps room for the tallest one under the bar.
                    pin = marks.singleOrNull()?.spot, top = 150.dp, bottom = 48.dp, credit = false,
                )
                Fades(top = 96.dp, bottom = 0.dp)
                // Above the list's rounded top, which covers the map's last 24 dp.
                MapOffline(Modifier.align(Alignment.BottomStart).padding(bottom = 24.dp))
            } else Spacer(Modifier.statusBarsPadding().height(64.dp))
            Column(
                Modifier.fillMaxWidth()
                    .then(if (withMap) Modifier.offset(y = (-24).dp).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.bg) else Modifier)
                    .padding(start = Space.Edge, end = Space.Edge, top = Space.x4, bottom = Space.Section)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(Space.Gap),
            ) {
                if (empty) {
                    StateView(R.drawable.ic_pin, stringResource(R.string.places_empty_title), stringResource(R.string.places_empty_text), Modifier.padding(top = 80.dp))
                    return@Column
                }
                if (ordered.isNotEmpty()) {
                    val ended = visits.values.sumOf { it.size }
                    // Side by side; with large text the count goes under the heading instead of squeezing it.
                    val share = pluralStringResource(R.plurals.places_share, library.drives.size, ended, library.drives.size)
                    if (LocalDensity.current.fontScale > LARGE_TEXT) Column(Modifier.fillMaxWidth().padding(horizontal = Space.x1).semantics(mergeDescendants = true) { heading() }) {
                        Text(stringResource(R.string.places_where), style = Type.BodyStrong)
                        Muted(share)
                    } else Row(Modifier.fillMaxWidth().padding(horizontal = Space.x1).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.places_where), Modifier.weight(1f), style = Type.BodyStrong)
                        Muted(share, maxLines = 1)
                    }
                    Column(Modifier.fillMaxWidth().raised()) {
                        val most = ordered.maxOf { visits[it.id]?.size ?: 0 }.coerceAtLeast(1)
                        ordered.forEachIndexed { i, p ->
                            if (i > 0) Rule()
                            PlaceRow(p, visits[p.id].orEmpty(), most) { editing = key(p, Spot(p.lat, p.lon)) }
                        }
                    }
                }
                often.forEach { o ->
                    Card(padding = 0.dp) {
                        ListRow(
                            stringResource(R.string.places_often), icon = R.drawable.ic_plus,
                            detail = pluralStringResource(R.plurals.places_often_line, o.visits, o.visits, longDate(o.lastAt)) + "  ·  " + stringResource(R.string.place_name_this),
                            onClick = { editing = key(null, o.spot) },
                        ) { RowValue() }
                    }
                }
                Muted(stringResource(R.string.places_about), Modifier.padding(horizontal = Space.x1, vertical = Space.x2), style = Type.Label)
            }
        }
        TopBar(if (withMap) null else stringResource(R.string.places_title), Modifier.background(if (solid || !withMap) C.bg else Color.Transparent), onBack = { nav.back() }) {
            if (withMap) StatusPill(Highway, stringResource(R.string.places_title), pluralStringResource(R.plurals.places_named, library.places.size, library.places.size))
        }
    }
    editing?.let { k ->
        val (id, lat, lon) = k.split("|")
        PlaceSheet(db, library.places.firstOrNull { it.id == id }, Spot(lat.toDouble(), lon.toDouble()), library.places, options) { editing = null }
    }
}

/** One saved place: its name, how many drives ended there as a bar against the busiest, and when last. */
@Composable
private fun PlaceRow(p: Place, ended: List<Drive>, most: Int, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val share = ended.size.toFloat() / most
    Row(
        Modifier.fillMaxWidth().clickable(source, null, onClickLabel = stringResource(R.string.edit), role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.Card, vertical = Space.x3),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        Box(Modifier.size(40.dp).background(Highway.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
            Ico(R.drawable.ic_pin, IconSize.Small, if (C.dark) Highway else Ink)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.x1)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f), style = Type.BodyStrong, maxLines = 2)
                Figure(ended.size.toString(), "", grown(NumSize.Small), Modifier.padding(start = Space.x2))
            }
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(C.raised)) {
                if (ended.isNotEmpty()) Box(Modifier.fillMaxWidth(share).height(6.dp).clip(CircleShape).background(Highway))
            }
            val last = ended.maxOfOrNull { it.endedAt ?: it.startedAt }
            Muted(
                if (last == null) stringResource(R.string.places_no_visits)
                else stringResource(R.string.places_last, day(last)),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaceSheet(db: DriveDb, old: Place?, spot: Spot, places: List<Place>, options: Options, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val w = Words(context)
    val deleted = stringResource(R.string.place_deleted)
    val undoWord = stringResource(R.string.undo)
    val second: (@Composable (() -> Unit) -> Unit)? = if (old == null) null else { close ->
        Button(stringResource(R.string.delete), kind = Kind.Danger, height = Height.Button, icon = R.drawable.ic_trash) {
            close()
            undo?.delete("place:${old.id}", deleted, undoWord) { db.deletePlace(old.id) }
        }
    }
    Sheet(stringResource(if (old == null) R.string.place_name_this else R.string.place_edit), onClose, stringResource(R.string.save), busy = busy, second = second, onButton = { close ->
        val called = name.trim()
        problem = when {
            called.isEmpty() -> w.s(R.string.error_name)
            places.any { it.id != old?.id && it.name.equals(called, ignoreCase = true) } -> w.s(R.string.error_place_taken, called)
            else -> null
        }
        if (problem == null) {
            busy = true
            scope.launch {
                withContext(Dispatchers.IO) { db.save(Place(old?.id ?: UUID.randomUUID().toString(), called, spot.lat, spot.lon)) }
                close()
            }
        }
    }) {
        if (options.showMap) PlaceMap(spot, name.trim())
        val reach = Places.REACH_M.toInt()
        Field(
            stringResource(R.string.name), name, error = problem, type = KeyboardType.Text,
            note = if (name.isBlank()) stringResource(R.string.place_reach, reach) else stringResource(R.string.place_reach_named, reach, name.trim()),
        ) { name = it; problem = null }
        val kinds = listOf(
            R.string.place_home to R.drawable.ic_home, R.string.place_office to R.drawable.ic_work, R.string.place_parents to R.drawable.ic_heart,
            R.string.place_school to R.drawable.ic_school, R.string.place_gym to R.drawable.ic_gym,
        ).map { (s, i) -> stringResource(s) to i }.filter { (n, _) -> places.none { it.id != old?.id && it.name == n } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.x2), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
            kinds.forEach { (n, i) -> Chip(n, n == name, icon = i) { name = n; problem = null } }
        }
    }
}

/** How close the place sheet's map is: near enough to read streets, far enough to show the whole reach. */
private const val PLACE_ZOOM = 15.0

/** The pin, the ground the place covers, and its name as a label over the pin. */
@Composable
private fun PlaceMap(spot: Spot, name: String) {
    val reach = Color(0xFFE0A800)
    // Shorter at large text sizes, so the name and buttons keep their room.
    val tall = if (LocalDensity.current.fontScale > LARGE_TEXT) 200.dp else 280.dp
    Box(Modifier.fillMaxWidth().height(tall).clip(Corner.L)) {
        CruiseMap(stringResource(R.string.place_map_label), Modifier.fillMaxSize(), pin = spot, pinZoom = PLACE_ZOOM)
        // Metres per dp at this zoom, on MapLibre's 512-dp tiles.
        val radius = (Places.REACH_M / (40_075_016.686 * kotlin.math.cos(Math.toRadians(spot.lat)) / (512 * 2.0.pow(PLACE_ZOOM)))).toFloat()
        Canvas(Modifier.fillMaxSize()) {
            val r = radius.dp.toPx()
            drawCircle(reach.copy(alpha = 0.16f), r, center)
            drawCircle(
                reach, r, center,
                style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
            )
        }
        if (name.isNotEmpty()) Column(
            // The pin is 44 dp tall and stands on the spot; the label sits just above its head.
            Modifier.align(Alignment.Center).offset(y = (-80).dp).clearAndSetSemantics {},
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                name.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = Type.LabelStrong, color = Highway,
                modifier = Modifier.widthIn(max = 240.dp).background(Ink, RoundedCornerShape(10.dp)).padding(horizontal = Space.x3, vertical = 6.dp),
            )
            Canvas(Modifier.size(12.dp, 6.dp)) {
                drawPath(Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height); close() }, Ink)
            }
        }
    }
}
