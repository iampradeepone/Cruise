package app.cruise.drivelog

import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.core.content.edit

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs.get(this)
        Reminders.schedule(this)
        setContent {
            val options by prefs.now.collectAsStateWithLifecycle()
            CruiseTheme(options) {
                val dark = LocalDark.current
                LaunchedEffect(dark) {
                    // Clock and battery icons stay readable when the look differs from the phone's.
                    val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    enableEdgeToEdge(bars, bars)
                }
                Box(Modifier.fillMaxSize().background(C.bg)) { App(prefs, options) }
            }
        }
    }
}

/** Everything the main screens show, read again whenever a drive is added, changed or removed. */
data class Library(val drives: List<Drive>, val cutOff: Drive?, val garage: GarageData, val places: List<Place>) {
    /** Leaves out what is waiting to be deleted, so Undo can bring it back. */
    fun without(hidden: Set<String>): Library = if (hidden.isEmpty()) this else copy(
        drives = drives.filter { "drive:${it.id}" !in hidden },
        garage = garage.copy(
            fills = garage.fills.filter { "fill:${it.id}" !in hidden },
            reminders = garage.reminders.filter { "reminder:${it.id}" !in hidden },
        ),
        places = places.filter { "place:${it.id}" !in hidden },
    )
}

/** Where the app is. The tabs are always at the bottom of the stack. */
sealed interface Screen {
    data class Tabs(val tab: Tab) : Screen
    data class DriveDetail(val id: Long) : Screen
    data class Export(val id: Long) : Screen
    data class Replay(val id: Long) : Screen
    data class Fills(val vehicleId: String) : Screen
    data object Roads : Screen
    data object Places : Screen
    data object Report : Screen
    data object About : Screen
    data class Notice(val name: String) : Screen

    fun code(): String = when (this) {
        is Tabs -> "tabs:${tab.name}"
        is DriveDetail -> "drive:$id"
        is Export -> "export:$id"
        is Replay -> "replay:$id"
        is Fills -> "fills:$vehicleId"
        Roads -> "roads"
        Places -> "places"
        Report -> "report"
        About -> "about"
        is Notice -> "notice:$name"
    }

    companion object {
        fun of(code: String): Screen {
            val v = code.substringAfter(':')
            return when (code.substringBefore(':')) {
                "drive" -> DriveDetail(v.toLong())
                "export" -> Export(v.toLong())
                "replay" -> Replay(v.toLong())
                "fills" -> Fills(v)
                "roads" -> Roads
                "places" -> Places
                "report" -> Report
                "about" -> About
                "notice" -> Notice(v)
                else -> Tabs(Tab.entries.firstOrNull { it.name == v } ?: Tab.Drive)
            }
        }
    }
}

/** Moves between screens. */
class Nav(initial: List<Screen>) {
    var stack by mutableStateOf(initial)
    val top: Screen get() = stack.last()
    fun go(s: Screen) {
        stack = stack + s
    }
    fun back() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }
    fun tab(t: Tab) {
        stack = listOf(Screen.Tabs(t))
    }
}

val LocalNav = staticCompositionLocalOf { Nav(listOf(Screen.Tabs(Tab.Drive))) }

/** Deletes that wait a few seconds, so they can be undone. */
class Undo(
    private val hide: (String, Boolean) -> Unit, private val messages: Messages,
    private val scope: kotlinx.coroutines.CoroutineScope, private val pending: PendingDeletes? = null,
) {
    fun delete(key: String, text: String, undo: String, commit: suspend () -> Unit) {
        hide(key, true)
        // Written down first, so the delete still happens if the app is closed or killed while it waits.
        pending?.add(key)
        messages.show(Message(text, undo, onAction = {
            hide(key, false)
            pending?.remove(key)
        }, onGone = {
            scope.launch {
                withContext(Dispatchers.IO) {
                    commit()
                    pending?.remove(key)
                }
                hide(key, false)
            }
        }), scope)
    }
}

/**
 * Deletes still waiting for their undo time, kept on the phone. If the app was closed or killed before
 * one became final, [settle] makes it final the next time the app starts, so a deleted drive stays deleted.
 */
class PendingDeletes(context: android.content.Context) {
    private val store = context.getSharedPreferences("pending_deletes", android.content.Context.MODE_PRIVATE)

    // commit(), not apply(): it must be on the phone before the process can be killed.
    @Synchronized fun add(key: String) = store.edit(commit = true) { putStringSet(KEYS, keys() + key) }

    @Synchronized fun remove(key: String) = store.edit(commit = true) { putStringSet(KEYS, keys() - key) }

    fun keys(): Set<String> = store.getStringSet(KEYS, emptySet())!!.toSet()

    /** Makes final every delete left waiting by an earlier run of the app. Once per process. */
    fun settle(db: DriveDb) {
        if (settled) return
        settled = true
        for (key in keys()) {
            runCatching { finish(db, key) }
            remove(key)
        }
    }

    companion object {
        private const val KEYS = "keys"
        @Volatile private var settled = false

        /** "drive:12", "fill:…", "reminder:…" or "place:…", as [Library.without] hides them. */
        fun finish(db: DriveDb, key: String) {
            val id = key.substringAfter(':')
            when (key.substringBefore(':')) {
                "drive" -> id.toLongOrNull()?.let { db.delete(it) }
                "fill" -> db.deleteFill(id)
                "reminder" -> db.deleteReminder(id)
                "place" -> db.deletePlace(id)
            }
        }
    }
}

val LocalUndo = staticCompositionLocalOf<Undo?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalAnimated = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Lets a part grow into its counterpart on the next screen, such as a route picture into the map. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.shared(key: String): Modifier {
    val shared = LocalShared.current ?: return this
    val animated = LocalAnimated.current ?: return this
    if (LocalReduceMotion.current) return this
    return with(shared) { this@shared.sharedBounds(rememberSharedContentState(key), animated, resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds) }
}

private val stackSaver = listSaver<Nav, String>({ n -> n.stack.map { it.code() } }, { Nav(it.map(Screen::of)) })

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun App(prefs: Prefs, options: Options) {
    val context = LocalContext.current
    val db = remember { DriveDb.get(context) }
    val scope = rememberCoroutineScope()
    val recording by RecordingService.state.collectAsStateWithLifecycle()
    val finished by RecordingService.finished.collectAsStateWithLifecycle()
    val changes by db.changes.collectAsStateWithLifecycle()
    val messages = remember { Messages() }
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    val pending = remember { PendingDeletes(context) }
    val undo = remember { Undo({ key, on -> hidden = if (on) hidden + key else hidden - key }, messages, scope, pending) }
    val nav = rememberSaveable(saver = stackSaver) { Nav(listOf(Screen.Tabs(Tab.Drive))) }

    // Permissions can change in the phone's settings, so look again each time the app is opened.
    var visits by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visits++ }
    // Leaving the app makes waiting deletes final.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { messages.settle() }
    val allowed = remember(visits) { RecordingService.canUseLocation(context) }
    var summary by rememberSaveable { mutableStateOf(0L) }

    val tooShort = stringResource(R.string.drive_too_short)
    LaunchedEffect(finished) {
        when (val f = finished) {
            is RecordingService.Finished.Saved -> summary = f.driveId
            RecordingService.Finished.TooShort -> messages.show(Message(tooShort), scope)
            null -> return@LaunchedEffect
        }
        RecordingService.clearFinished()
    }
    // A drive starting, from here or from the notification, brings the Drive page forward.
    LaunchedEffect(recording != null) {
        if (recording != null) {
            nav.tab(Tab.Drive)
            summary = 0L
        }
    }

    val library by produceState<Library?>(null, changes) {
        value = withContext(Dispatchers.IO) {
            pending.settle(db)
            Library(db.drives(), db.unfinished(), db.garage(), db.places())
        }
    }
    val lib = library?.without(hidden)

    CompositionLocalProvider(LocalNav provides nav, LocalMessages provides messages, LocalUndo provides undo) {
        Box(Modifier.fillMaxSize()) {
            when {
                recording == null && (!allowed || !options.setupDone) ->
                    SetupScreen(allowed, visits, { visits++ }) { prefs.change { it.copy(setupDone = true) } }
                lib == null -> Unit
                else -> SharedTransitionLayout {
                    CompositionLocalProvider(LocalShared provides this) { Screens(db, prefs, options, lib, visits, recording, summary) { summary = 0L } }
                }
            }
            // Whatever scrolls under the status bar fades out, so the clock stays readable.
            val bg = C.bg
            Box(
                Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars.add(WindowInsets(top = Space.x3)))
                    .background(Brush.verticalGradient(0f to bg.copy(alpha = 0.94f), 0.6f to bg.copy(alpha = 0.7f), 1f to bg.copy(alpha = 0f)))
            )
            MessageBar(messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().then(
                if (nav.top is Screen.Tabs && recording == null && summary == 0L) Modifier.padding(bottom = NavHeight) else Modifier
            ))
        }
    }
}

@Composable
private fun Screens(
    db: DriveDb, prefs: Prefs, options: Options, lib: Library, visits: Int,
    recording: Recording?, summary: Long, onSummaryDone: () -> Unit,
) {
    val nav = LocalNav.current
    val reduce = LocalReduceMotion.current
    val seek = remember { SeekableTransitionState(nav.top) }
    val top = nav.top
    // While the back gesture is under way, which edge it came from; -1 otherwise. The closing
    // screen then shrinks and moves with the finger over the screen under it, as Android does.
    var backEdge by remember { mutableIntStateOf(-1) }
    LaunchedEffect(top) {
        seek.animateTo(top)
        backEdge = -1
    }
    // Android's predictive back gesture plays the closing movement as the finger moves.
    PredictiveBackHandler(enabled = nav.stack.size > 1) { progress ->
        val previous = nav.stack[nav.stack.size - 2]
        try {
            progress.collect { e ->
                if (backEdge < 0) backEdge = e.swipeEdge
                seek.seekTo(e.progress, previous)
            }
            nav.back()
        } catch (e: CancellationException) {
            seek.animateTo(nav.top)
            backEdge = -1
            throw e
        }
    }
    val transition = rememberTransition(seek, label = "screens")
    // Each screen keeps its scroll position and choices while it is in the stack, so coming back
    // from a drive finds History where it was left. A screen that is closed is forgotten.
    val saved = rememberSaveableStateHolder()
    val open = remember { mutableSetOf<String>() }
    LaunchedEffect(nav.stack) {
        val now = nav.stack.map { screenKey(it) }.toSet()
        (open - now).forEach { saved.removeState(it) }
        open.retainAll(now)
        open.addAll(now)
    }
    transition.AnimatedContent(
        transitionSpec = { if (backEdge >= 0 && !reduce) backGesture(backEdge) else move(reduce) },
        contentKey = { screenKey(it) },
    ) { screen ->
        // Each screen on its own ground, so one shrinking under the back gesture never shows
        // the screen beneath through it; rounded while the gesture is under way.
        // Under the back gesture the page shrinks away whole: its parts don't fly back to their row.
        val animated = if (backEdge >= 0) null else this
        Box(Modifier.fillMaxSize().then(if (backEdge >= 0) Modifier.clip(Corner.L) else Modifier).background(C.bg)) {
        saved.SaveableStateProvider(screenKey(screen)) {
        CompositionLocalProvider(LocalAnimated provides animated) {
            when (screen) {
                is Screen.Tabs -> Tabs(db, prefs, options, lib, visits, recording, summary, onSummaryDone)
                is Screen.DriveDetail -> DriveScreen(db, screen.id, lib, options)
                is Screen.Export -> ExportScreen(db, screen.id, options)
                is Screen.Replay -> ReplayScreen(db, screen.id, options)
                is Screen.Fills -> FillsScreen(db, lib, screen.vehicleId, options)
                Screen.Roads -> RoadsScreen(db, lib.drives, lib.places, options)
                Screen.Places -> PlacesScreen(db, lib, options)
                Screen.Report -> ReportScreen(prefs, lib, options, db)
                Screen.About -> AboutScreen()
                is Screen.Notice -> NoticeScreen(screen.name)
            }
        }
        }
        }
    }
}

private fun screenKey(s: Screen) = if (s is Screen.Tabs) "tabs" else s.code()

/** Forward slides in from the right edge a little; back reverses it. Drives grow from their row instead. */
private fun AnimatedContentTransitionScope<Screen>.move(reduce: Boolean): ContentTransform {
    if (reduce) return fadeIn(Motion.press(true)) togetherWith fadeOut(Motion.press(true))
    val forward = depth(targetState) > depth(initialState)
    val grows = targetState is Screen.DriveDetail && initialState is Screen.Tabs || initialState is Screen.DriveDetail && targetState is Screen.Tabs
    if (grows) return fadeIn(Motion.screen(false)) togetherWith fadeOut(Motion.screen(false))
    val shift = { full: Int -> full / 8 }
    return if (forward) (slideInHorizontally(Motion.screen(false)) { shift(it) } + fadeIn(Motion.screen(false))) togetherWith
        (slideOutHorizontally(Motion.screen(false)) { -shift(it) / 2 } + fadeOut(Motion.change(false)))
    else (slideInHorizontally(Motion.screen(false)) { -shift(it) / 2 } + fadeIn(Motion.screen(false))) togetherWith
        (slideOutHorizontally(Motion.screen(false)) { shift(it) } + fadeOut(Motion.change(false)) + scaleOut(Motion.screen(false), 0.98f))
}

/**
 * The back gesture: the screen being closed shrinks a little and slides toward the far edge,
 * following the finger, while the screen under it waits whole and still. Linear, so the movement
 * keeps pace with the finger; letting go plays the rest.
 */
private fun backGesture(edge: Int): ContentTransform {
    val pace = androidx.compose.animation.core.tween<Float>(Motion.SCREEN, easing = androidx.compose.animation.core.LinearEasing)
    val slide = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(Motion.SCREEN, easing = androidx.compose.animation.core.LinearEasing)
    // From the left edge the screen moves right; from the right edge, left.
    val toward = if (edge == androidx.activity.BackEventCompat.EDGE_RIGHT) -1 else 1
    return (androidx.compose.animation.EnterTransition.None togetherWith
        (scaleOut(pace, 0.86f) + slideOutHorizontally(slide) { toward * it / 5 } +
            fadeOut(androidx.compose.animation.core.tween(Motion.SCREEN, easing = { f -> ((f - 0.6f) / 0.4f).coerceIn(0f, 1f) }))))
        .apply { targetContentZIndex = -1f }
}

private fun depth(s: Screen): Int = when (s) {
    is Screen.Tabs -> 0
    is Screen.DriveDetail, Screen.Roads, Screen.Places, Screen.Report, is Screen.Fills, Screen.About -> 1
    is Screen.Export, is Screen.Replay, is Screen.Notice -> 2
}

@Composable
private fun Tabs(
    db: DriveDb, prefs: Prefs, options: Options, lib: Library, visits: Int,
    recording: Recording?, summary: Long, onSummaryDone: () -> Unit,
) {
    val nav = LocalNav.current
    val reduce = LocalReduceMotion.current
    val tab = (nav.stack.first() as? Screen.Tabs)?.tab ?: Tab.Drive
    val driving = recording != null || summary != 0L
    // Back from another tab goes to Drive. The tab shrinks a little with the finger, then gives way.
    val pull = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(enabled = tab != Tab.Drive && nav.stack.size == 1) { progress ->
        try {
            progress.collect { e -> if (!reduce) pull.snapTo(e.progress) }
            nav.tab(Tab.Drive)
            scope.launch { pull.animateTo(0f, Motion.change(reduce)) }
        } catch (e: CancellationException) {
            scope.launch { pull.animateTo(0f, Motion.change(reduce)) }
            throw e
        }
    }
    // Each tab keeps where it was scrolled to while another is shown.
    val tabsSaved = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).graphicsLayer {
            val k = pull.value
            scaleX = 1f - 0.06f * k
            scaleY = 1f - 0.06f * k
            alpha = 1f - 0.3f * k
        }) {
            AnimatedContent(
                tab,
                transitionSpec = {
                    // A cross-fade with a slight shift towards the tab that was chosen.
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    if (reduce) fadeIn(Motion.press(true)) togetherWith fadeOut(Motion.press(true))
                    else (fadeIn(Motion.change(false)) + slideInHorizontally(Motion.change(false)) { dir * it / 20 }) togetherWith
                        (fadeOut(Motion.press(false)) + slideOutHorizontally(Motion.change(false)) { -dir * it / 20 })
                },
                label = "tabs",
            ) { t ->
                tabsSaved.SaveableStateProvider(t.name) { when (t) {
                    Tab.Drive -> DrivePage(db, prefs, lib, options, visits, recording, summary, onSummaryDone)
                    Tab.History -> HistoryScreen(db, lib.drives)
                    Tab.Stats -> StatsScreen(lib.drives, lib.garage)
                    Tab.Garage -> GarageScreen(db, prefs, lib, options)
                    Tab.Settings -> SettingsScreen(db, prefs, options, lib, visits)
                } }
            }
        }
        NavBar(tab, visible = !driving) { nav.tab(it) }
    }
}

@Composable
fun driveCount(n: Int) = pluralStringResource(R.plurals.drives, n, n)
