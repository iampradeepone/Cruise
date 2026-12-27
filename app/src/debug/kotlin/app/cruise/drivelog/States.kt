package app.cruise.drivelog

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Debug builds only: shows one state that is hard to cause on an emulator, using the app's own
 * screens and parts with made-up data. Nothing here is saved.
 *
 *   adb -s emulator-5554 shell am start -n app.cruise.drivelog.test/app.cruise.drivelog.StatesActivity --es state live-lost
 *
 * States: live-weak, live-lost, live-autopaused, home-pills, busy, loading, roads-empty, tag-empty,
 * garage-bare, one-drive, extremes, summary (the newest saved drive's after-drive summary; read only,
 * so do not tap Keep recording), and msg-storage, msg-damaged, msg-newer,
 * msg-incomplete, msg-not-cruise, msg-export, msg-no-app, msg-no-maps, msg-backup, msg-undo, msg-too-short.
 * First run, with nothing saved: empty-home (do not tap Start drive), empty-history, empty-stats,
 * empty-garage and empty-places.
 */
class StatesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val state = intent.getStringExtra("state") ?: "home-pills"
        val prefs = Prefs.get(this)
        setContent {
            val options by prefs.now.collectAsStateWithLifecycle()
            CruiseTheme(options) {
                val scope = rememberCoroutineScope()
                val messages = remember { Messages(scope) }
                CompositionLocalProvider(LocalMessages provides messages, LocalNav provides remember { Nav(listOf(Screen.Tabs(Tab.Drive))) }) {
                    Box(Modifier.fillMaxSize().background(C.bg)) {
                        Show(state, prefs, options, messages)
                        MessageBar(messages, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp))
                    }
                }
            }
        }
    }
}

private const val DAY = 86_400_000L

private fun drive(id: Long, km: Double, name: String? = null, tag: String? = null, daysAgo: Int = 0) = Drive(
    id, System.currentTimeMillis() - daysAgo * DAY - 3_600_000, System.currentTimeMillis() - daysAgo * DAY - 3_000_000, true,
    600_000, Totals(km * 1000, 540_000, 14.0), customName = name, tag = tag,
)

@Composable
private fun Show(state: String, prefs: Prefs, options: Options, messages: Messages) {
    val context = LocalContext.current
    val db = remember { DriveDb.get(context) }
    val now = SystemClock.elapsedRealtime()
    val words = Words(context)
    val empty = Library(emptyList(), null, GarageData(), emptyList())
    @Composable fun live(r: Recording) = DrivePage(db, prefs, empty, options, 0, r, 0L) {}
    val moving = Recording(1, System.currentTimeMillis() - 600_000, totals = Totals(5_300.0, 500_000, 16.0), speedMps = 9.0,
        accuracyM = 6f, activeBeforeMs = 0, runningSince = now - 600_000, lastFixAt = now - 500, lat = 13.0358, lon = 77.5970, bearing = 40f)
    when {
        state == "summary" -> {
            val newest by androidx.compose.runtime.produceState(0L) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { db.drives().firstOrNull()?.id ?: 0L } }
            if (newest != 0L) DrivePage(db, prefs, empty, options, 0, null, newest) {}
        }
        state == "live-weak" -> live(moving.copy(accuracyM = 42f))
        state == "live-lost" -> live(moving.copy(lastFixAt = now - 45_000))
        state == "live-autopaused" -> live(moving.copy(paused = true, autoPaused = true, runningSince = null, activeBeforeMs = 600_000, speedMps = 0.0))
        state == "loading" -> DriveLoading(now = true)
        state == "garage-bare" -> GarageScreen(
            db, prefs,
            Library(emptyList(), null, GarageData(listOf(Vehicle("v", "Scooter", VehicleKind.Scooter, Fuel.Petrol, 2_400_000.0, System.currentTimeMillis()))), emptyList()),
            options.copy(vehicle = "v"),
        )
        state == "empty-home" -> DrivePage(db, prefs, empty, options, 0, null, 0L) {}
        state == "empty-history" -> HistoryScreen(db, emptyList())
        state == "empty-stats" -> StatsScreen(emptyList(), GarageData())
        state == "empty-garage" -> GarageScreen(db, prefs, empty, options)
        state == "empty-places" -> PlacesScreen(db, empty, options)
        state == "one-drive" -> HistoryScreen(db, listOf(drive(1, 0.1, "To the corner shop")))
        state.startsWith("msg-") -> {
            val text = when (state) {
                "msg-storage" -> words.s(R.string.backup_failed, words.s(R.string.problem_storage_full))
                "msg-damaged" -> words.s(R.string.restore_damaged)
                "msg-newer" -> words.s(R.string.restore_newer)
                "msg-incomplete" -> words.s(R.string.restore_incomplete)
                "msg-not-cruise" -> words.s(R.string.restore_not_cruise)
                "msg-export" -> words.s(R.string.export_failed, words.s(R.string.problem_file))
                "msg-no-app" -> words.s(R.string.problem_no_app)
                "msg-no-maps" -> words.s(R.string.problem_no_maps)
                "msg-backup" -> words.p(R.plurals.backup_done, 40, 40)
                "msg-undo" -> words.s(R.string.drive_deleted)
                else -> words.s(R.string.drive_too_short)
            }
            val undo = state == "msg-undo"
            LaunchedEffect(Unit) { messages.show(Message(text, if (undo) words.s(R.string.undo) else null, if (undo) ({}) else null)) }
            Column(Modifier.statusBarsPadding()) { TopBar(words.s(R.string.tab_settings)) }
        }
        else -> Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(Space.Edge),
            verticalArrangement = Arrangement.spacedBy(Space.Gap),
        ) {
            when (state) {
                "home-pills" -> {
                    StatusPill(C.warn, words.s(R.string.gps_off))
                    StatusPill(C.muted, words.s(R.string.gps_finding), pulse = true)
                    StatusPill(C.warn, words.s(R.string.gps_weak), words.s(R.string.gps_within, 48), pulse = true)
                    StatusPill(C.good, words.s(R.string.gps_ready), words.s(R.string.gps_within, 4))
                    Notice(R.drawable.ic_pin, words.s(R.string.problem_location_off), words.s(R.string.problem_location_off_text), words.s(R.string.action_turn_on)) {}
                    Notice(R.drawable.ic_battery, words.s(R.string.problem_battery), words.s(R.string.problem_battery_text), words.s(R.string.action_allow)) {}
                    Notice(R.drawable.ic_bell, words.s(R.string.problem_notifications), words.s(R.string.problem_notifications_text), words.s(R.string.action_turn_on), tone = C.muted) {}
                }
                "busy" -> {
                    Title(words.s(R.string.export_title))
                    Button(words.s(R.string.share), icon = R.drawable.ic_share, busy = true, height = Height.Main) {}
                    Button(words.s(R.string.save_to_phone), kind = Kind.Second, busy = true) {}
                    Field(words.s(R.string.odometer), "12a", unit = "km", error = words.s(R.string.error_odometer)) {}
                    Field(words.s(R.string.fill_amount), "", unit = "L", error = words.s(R.string.error_amount, "L")) {}
                    Field(words.s(R.string.name), "Home", error = words.s(R.string.error_place_taken, "Home")) {}
                }
                "roads-empty" -> Card { StateView(R.drawable.ic_map, words.s(R.string.roads_empty_title), words.s(R.string.roads_empty_text)) }
                "tag-empty" -> StateView(R.drawable.ic_history, words.s(R.string.empty_tag_title), words.s(R.string.empty_tag_text), action = words.s(R.string.show_all)) {}
                "extremes" -> {
                    Row2 { KmStone(100.0, 88.dp); KmStone(124_800_000.0, 88.dp) }
                    DriveRow(db, drive(-1, 0.1, "A"), onOpen = null)
                    DriveRow(db, drive(-2, 1248.0, "A very long drive name that keeps going past sixty letters here"), onOpen = null)
                    Card { Stat(words.s(R.string.odometer), distance(124_800_000.0, Units.Km, short = true), "km") }
                }
            }
        }
    }
}

@Composable
private fun Row2(content: @Composable () -> Unit) =
    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(Space.x6)) { content() }
