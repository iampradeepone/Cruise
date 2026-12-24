package app.cruise.drivelog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How often a playing replay redraws its route, in film time. */
private const val DRAW_EVERY_MS = 200f

private enum class Pace(val label: String, val times: Float) { Slow("0.5×", 0.5f), Normal("1×", 1f), Fast("3×", 3f) }

private class Film(val drive: Drive, val points: List<TrackPoint>) {
    val replay = Replay(points, drive.totals.distanceM)
}

/** The drive played back on the map. */
@Composable
fun ReplayScreen(db: DriveDb, id: Long, options: Options) {
    val units = LocalUnits.current
    val nav = LocalNav.current
    val film by produceState<Film?>(null, id) {
        val found = withContext(Dispatchers.Default) { db.drive(id)?.let { Film(it, db.points(id)) } }
        if (found == null || !found.replay.playable) nav.back() else value = found
    }
    val f = film ?: return
    var progress by rememberSaveable { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(true) }
    var pace by rememberSaveable { mutableStateOf(Pace.Normal) }

    LaunchedEffect(playing, pace) {
        if (!playing) return@LaunchedEffect
        var before = withFrameNanos { it }
        while (progress < 1f) {
            val now = withFrameNanos { it }
            // A long hiccup must not make the car jump.
            val passed = ((now - before) / 1e6f).coerceAtMost(100f)
            progress = (progress + passed * pace.times / f.replay.lengthMs).coerceAtMost(1f)
            before = now
        }
        playing = false
    }
    val at = f.replay.frame(progress)
    // The route grows behind the car as it was driven. While playing it is redrawn five times a
    // second, and a short trail reaches the car in between; paused or dragged, it is exact.
    val step = if (playing) (progress * f.replay.lengthMs / DRAW_EVERY_MS).toInt() * DRAW_EVERY_MS / f.replay.lengthMs else progress
    val driven = remember(f, step) { f.replay.drivenUpTo(step) }

    // The speed over the whole drive, drawn as the scrub bar.
    val speeds = remember(f) { FloatArray(RIBBON + 1) { f.replay.frame(it / RIBBON.toFloat()).speedMps.toFloat() } }
    val start = remember(f) { f.replay.frame(0f).timeMs }
    val end = remember(f) { f.replay.frame(1f).timeMs }

    // The panel's height, so the drawn route stays above it at any text size.
    var panel by remember { mutableStateOf(330.dp) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize()) {
        // With the street map off, the same replay plays on the drawn route: no tiles are fetched.
        if (!options.showMap) RouteSketch(
            f.points, Modifier.fillMaxSize().background(C.bg).statusBarsPadding().padding(top = 64.dp, bottom = panel),
            driven = driven,
            car = Here(at.lat, at.lon, at.bearing),
        ) else CruiseMap(
            stringResource(R.string.map_replay_label), Modifier.fillMaxSize(), route = driven, faint = f.points,
            interactive = true, top = 72.dp, bottom = 330.dp,
            car = Here(at.lat, at.lon, at.bearing), fitTo = f.points, trail = Here(at.lat, at.lon, at.bearing),
        )
        TopBar(null, onBack = { nav.back() }) {
            StatusPill(Highway, f.drive.name, modifier = Modifier.widthIn(max = 260.dp))
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .onSizeChanged { panel = with(density) { it.height.toDp() } }
                .shadow(12.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(C.card, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .navigationBarsPadding().padding(horizontal = Space.Edge).padding(top = Space.x6, bottom = Space.x4),
            verticalArrangement = Arrangement.spacedBy(Space.x3),
        ) {
            // At a large text size the stone and the time take their own line, and the pace its own row.
            val large = LocalDensity.current.fontScale > LARGE_TEXT
            val where = @Composable {
                KmStone(at.metres, 48.dp)
                Column(horizontalAlignment = if (large) Alignment.Start else Alignment.End) {
                    Num(time(at.timeMs), NumSize.Row)
                    Muted(stringResource(R.string.replay_in, shownDuration((at.timeMs - start).coerceAtLeast(0))))
                }
            }
            if (large) {
                Figure(speed(at.speedMps, units), units.speed, NumSize.Big.shown)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.x3)) { where() }
            } else Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                Figure(speed(at.speedMps, units), units.speed, NumSize.Big.shown, Modifier.weight(1f))
                where()
            }
            val top = speeds.maxOrNull() ?: 0f
            Ribbon(
                speeds, progress, stringResource(R.string.replay_top, speed(top.toDouble(), units)),
                stringResource(R.string.replay_point),
            ) { progress = it }
            Row(Modifier.fillMaxWidth()) {
                Muted(time(start), Modifier.weight(1f))
                Muted(time(end))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
                val playWord = stringResource(if (playing) R.string.live_pause else if (progress >= 1f) R.string.replay_again else R.string.replay_play)
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(Highway)
                        .clickable(onClickLabel = playWord, role = Role.Button) {
                            if (!playing && progress >= 1f) progress = 0f
                            playing = !playing
                        }.semantics { contentDescription = playWord },
                    contentAlignment = Alignment.Center,
                ) { Ico(if (playing) R.drawable.ic_pause else R.drawable.ic_play, IconSize.Regular, Ink) }
                if (large) Spacer(Modifier.weight(1f)) else Box(Modifier.weight(1f)) { Choices(Pace.entries, pace, { it.label }) { pace = it } }
                val exportWord = stringResource(R.string.export)
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(C.raised)
                        .clickable(onClickLabel = exportWord, role = Role.Button) { nav.go(Screen.Export(id)) }
                        .semantics { contentDescription = exportWord },
                    contentAlignment = Alignment.Center,
                ) { Ico(R.drawable.ic_share, IconSize.Regular, C.text) }
            }
            if (large) Choices(Pace.entries, pace, { it.label }) { pace = it }
        }
    }
}

private const val RIBBON = 160

/**
 * The scrub bar: the drive's speed from start to end, filled in highway yellow up to where the
 * replay is. Tap or drag along it to move the car.
 */
@Composable
private fun Ribbon(speeds: FloatArray, progress: Float, topLabel: String, label: String, onSeek: (Float) -> Unit) {
    val seek by rememberUpdatedState(onSeek)
    val rest = C.raised
    val ink = C.text
    val most = (speeds.maxOrNull() ?: 0f).coerceAtLeast(1f)
    val peak = speeds.indices.maxByOrNull { speeds[it] } ?: 0
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(76.dp)
            .pointerInput(Unit) { detectTapGestures { seek((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> seek((change.position.x / size.width).coerceIn(0f, 1f)) } }
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                setProgress { seek(it.coerceIn(0f, 1f)); true }
            },
    ) {
        val share = peak / (speeds.size - 1f)
        Text(
            topLabel, style = Type.Label, color = C.muted, maxLines = 1,
            modifier = Modifier.offset(x = (maxWidth * share - 20.dp).coerceIn(0.dp, maxWidth - 64.dp)),
        )
        Canvas(Modifier.fillMaxSize().padding(top = 20.dp)) {
            val w = size.width
            val h = size.height
            val line = Path()
            speeds.forEachIndexed { i, v ->
                val x = w * i / (speeds.size - 1)
                val y = h - v / most * h * 0.92f
                if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
            }
            val area = Path().apply { addPath(line); lineTo(w, h); lineTo(0f, h); close() }
            drawPath(area, rest)
            clipRect(right = w * progress) { drawPath(area, Highway) }
            drawPath(line, ink.copy(alpha = 0.45f), style = Stroke(1.5.dp.toPx()))
            val x = w * progress
            drawLine(ink, Offset(x, -6.dp.toPx()), Offset(x, h), 3.dp.toPx(), StrokeCap.Round)
        }
    }
}
