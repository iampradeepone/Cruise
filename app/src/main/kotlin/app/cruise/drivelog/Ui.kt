package app.cruise.drivelog

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.clearAndSetSemantics

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.math.max

/** The height of the tab bar above the system's own bar. */
val NavHeight = 72.dp

enum class Tab(@StringRes val label: Int, val icon: Int) {
    Drive(R.string.tab_drive, R.drawable.ic_drive),
    History(R.string.tab_history, R.drawable.ic_history),
    Garage(R.string.tab_garage, R.drawable.ic_garage),
    Stats(R.string.tab_stats, R.drawable.ic_stats),
    Settings(R.string.tab_settings, R.drawable.ic_settings),
}

/** The tab bar. It slides away while driving, when nothing should pull the eye. */
@Composable
fun NavBar(on: Tab, visible: Boolean = true, onPick: (Tab) -> Unit) {
    val reduce = LocalReduceMotion.current
    AnimatedVisibility(
        visible,
        enter = expandVertically(Motion.screen(reduce), expandFrom = Alignment.Top),
        exit = shrinkVertically(Motion.screen(reduce), shrinkTowards = Alignment.Top),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        // One size for every label: the largest at which the longest still fits its tab, so with
        // large text the words do not each shrink by a different amount.
        val labels = Tab.entries.map { stringResource(it.label) }
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val each = with(density) { ((maxWidth - Space.x1 * 2) / Tab.entries.size - 4.dp).toPx() }
        val labelSize = remember(labels, each, density) {
            val top = Type.LabelStrong.fontSize.value
            val least = top / density.fontScale.coerceAtLeast(1f)
            var size = top
            while (size > least && labels.any { measurer.measure(it, Type.LabelStrong.copy(fontSize = size.sp), maxLines = 1, softWrap = false).size.width > each }) size -= 0.25f
            size.coerceAtLeast(least).sp
        }
        Column(Modifier.fillMaxWidth().background(C.card)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().height(NavHeight).padding(horizontal = Space.x1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tab.entries.forEach { tab ->
                    val chosen = tab == on
                    val pill by animateColorAsState(if (chosen) Highway else Highway.copy(alpha = 0f), Motion.change(reduce), label = "tab")
                    // On being picked, the pill stretches out from the icon and the icon gives a small spring.
                    val width by animateDpAsState(if (chosen || reduce) 56.dp else 32.dp, if (reduce) snap() else spring(0.6f, 500f), label = "tab width")
                    val pop = remember { Animatable(1f) }
                    var seen by remember { mutableStateOf(chosen) }
                    LaunchedEffect(chosen) {
                        if (chosen && !seen && !reduce) {
                            pop.snapTo(0.78f)
                            pop.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 520f))
                        }
                        seen = chosen
                    }
                    Column(
                        Modifier.weight(1f).fillMaxHeight()
                            .selectable(chosen, role = Role.Tab, interactionSource = null, indication = null) { onPick(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.x1, Alignment.CenterVertically),
                    ) {
                        Box(Modifier.size(56.dp, 32.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(width, 32.dp).background(pill, Corner.Full))
                            Box(Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }) { Ico(tab.icon, IconSize.Nav, if (chosen) Ink else C.muted) }
                        }
                        Text(
                            labels[tab.ordinal], color = if (chosen) C.text else C.muted,
                            style = (if (chosen) Type.LabelStrong else Type.Label).copy(fontSize = labelSize, lineHeight = labelSize * 1.25f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        }
    }
}

/** Must be held for [holdMs], 0.9 seconds unless said, so a bump in the road or a pocket cannot end or pause a drive. */
@Composable
fun HoldButton(
    text: String, holding: String, modifier: Modifier = Modifier, main: Boolean = true,
    icon: Int = R.drawable.ic_stop, holdMs: Int = 900, onDone: () -> Unit,
) {
    val done by rememberUpdatedState(onDone)
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val fill = if (main) Color(0xFFFFF0BC) else C.line
    Box(
        modifier.height(Height.Drive).clip(Corner.M).background(if (main) Highway else C.raised)
            .drawBehind { drawRect(fill, size = Size(size.width * progress.value, size.height)) }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                // Screen readers cannot hold, so for them a double tap finishes.
                onClick(label = text) { done(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val hold = scope.launch {
                        progress.animateTo(1f, tween(holdMs, easing = LinearEasing))
                        haptics(HapticFeedbackType.LongPress)
                        done()
                    }
                    tryAwaitRelease()
                    hold.cancel()
                    scope.launch { progress.animateTo(0f, tween(Motion.CHANGE)) }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (main) Ink else C.text
        Row(
            Modifier.padding(horizontal = Space.x3), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.x2, Alignment.CenterHorizontally),
        ) {
            Ico(icon, IconSize.Regular, ink)
            // Shrinks a little rather than cut a word, so "Hold to pause" reads in full on a narrow phone.
            androidx.compose.foundation.text.BasicText(
                if (progress.value > 0f) holding else text, Modifier.weight(1f, fill = false),
                style = Type.Button.copy(color = ink), maxLines = 1, softWrap = false,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
                    minFontSize = Type.Button.fontSize * 0.7f, maxFontSize = Type.Button.fontSize, stepSize = 0.5.sp,
                ),
            )
        }
    }
}

/** The scale runs to 120, in whichever units are chosen. */
@Composable
fun SpeedBar(mps: Double) {
    val c = C
    val reduce = LocalReduceMotion.current
    val shown = mps * 3600 / LocalUnits.current.metres
    val part by animateFloatAsState((shown / 120).coerceIn(0.0, 1.0).toFloat(), if (reduce) tween(0) else tween(900, easing = Motion.Ease), label = "speed")
    val end = routeColor(mps * 3.6, c)
    Canvas(Modifier.fillMaxWidth().height(6.dp).semantics { }) {
        val r = CornerRadius(3.dp.toPx())
        drawRoundRect(c.raised, cornerRadius = r)
        drawRoundRect(Brush.horizontalGradient(listOf(c.slow, end)), size = Size(size.width * part, size.height), cornerRadius = r)
    }
}

/** A route's colour at [speedMps], in the steps the map draws routes in ([Route.shade]). */
fun routeShade(speedMps: Float?, c: Palette): Color =
    Color(0xFF000000.toInt() or Route.shade(speedMps, RouteColors(c.slow.toArgb(), c.mid.toArgb(), c.fast.toArgb())))

fun routeColor(kmh: Double, c: Palette): Color {
    val rgb = Route.color(kmh, RouteColors(c.slow.toArgb(), c.mid.toArgb(), c.fast.toArgb()))
    return Color(0xFF000000.toInt() or rgb)
}

/** Room left clear at a map's edges, so a route drawn in place of the map sits where the map puts it. */
data class MapEdges(val left: Dp, val top: Dp, val right: Dp, val bottom: Dp)

/**
 * The shape of the route, coloured by speed. Used for small pictures, and when the map is turned off.
 * For a replay with the map off, [driven] is the part driven so far: the rest of the route is drawn
 * faint behind it, and [car] marks where the car is.
 *
 * With [asMap], it stands in for a map framing the route with those edges: drawn the way the map
 * draws it, the same size and in the same place, so the map can fade in over it without a jump.
 */
@Composable
fun RouteSketch(
    points: List<TrackPoint>, modifier: Modifier = Modifier, small: Boolean = false,
    driven: List<TrackPoint>? = null, car: Here? = null, asMap: MapEdges? = null,
) {
    val c = C
    val label = stringResource(R.string.route_shape)
    val used = remember(points) { Route.thin(Route.smoothed(points), if (small) 200 else 1200) }
    val sofar = remember(driven) { driven?.let { Route.thin(Route.smoothed(it), 1200) } }
    // A small sketch sits in a row that already says what the drive is, so it is not read out.
    Canvas(if (small) modifier.clearAndSetSemantics { } else modifier.semantics { contentDescription = label }) {
        if (used.size < 2) return@Canvas
        // As the map lays the world flat (Web Mercator), in its units: the whole world is 1 across.
        fun x(lon: Double) = lon / 360
        fun y(lat: Double) = -kotlin.math.ln(kotlin.math.tan(Math.PI / 4 + Math.toRadians(lat) / 2)) / (2 * Math.PI)
        val xs = used.map { x(it.lon) }
        val ys = used.map { y(it.lat) }
        val w = xs.max() - xs.min()
        val h = ys.max() - ys.min()
        val midX = (xs.max() + xs.min()) / 2
        val midY = (ys.max() + ys.min()) / 2
        val pad = (if (small) 10.dp else 36.dp).toPx()
        // The map's edges, kept in proportion while the space is still small (the page growing open).
        val k = asMap?.let { e -> minOf(1f, size.height * 0.6f / (e.top + e.bottom).toPx(), size.width * 0.6f / (e.left + e.right).toPx()) }
        val left = asMap?.let { it.left.toPx() * k!! } ?: pad
        val top = asMap?.let { it.top.toPx() * k!! } ?: pad
        val right = asMap?.let { it.right.toPx() * k!! } ?: pad
        val bottom = asMap?.let { it.bottom.toPx() * k!! } ?: pad
        // At zoom z the world is 512 × 2^z dp across. The map goes no closer than 16 for a tiny route.
        val closest = 512 * 2.0.pow(16) * density
        val scale = minOf((size.width - left - right) / max(w, 1e-12), (size.height - top - bottom) / max(h, 1e-12), if (asMap != null) closest else Double.MAX_VALUE)
        val cx = left + (size.width - left - right) / 2
        val cy = top + (size.height - top - bottom) / 2
        fun place(lat: Double, lon: Double) = Offset((cx + (x(lon) - midX) * scale).toFloat(), (cy + (y(lat) - midY) * scale).toFloat())
        val at = used.map { place(it.lat, it.lon) }
        // The map's line and casing widths, which grow with its zoom from 10 to 17.
        val zoom = kotlin.math.log2(scale / density / 512)
        fun byZoom(at10: Float, at17: Float) = (at10 + (at17 - at10) * ((zoom - 10) / 7).coerceIn(0.0, 1.0).toFloat()).dp.toPx()
        val width = if (asMap != null) byZoom(3f, 7f) else (if (small) 2.5.dp else 5.dp).toPx()
        val casing = if (asMap != null) byZoom(6f, 11f) else width + (if (small) 2.dp else 3.dp).toPx()
        val ground = if (asMap != null) (if (c.dark) Color(0xFF07090B) else Color.White) else c.bg.copy(alpha = 0.9f)
        // A dark casing under the colours, so the line reads on any background.
        for (i in 1 until at.size) {
            if (used[i].segment != used[i - 1].segment) continue
            drawLine(ground, at[i - 1], at[i], casing, StrokeCap.Round)
        }
        if (sofar != null) {
            // Replay: the whole route faint, the part driven so far in its speed colours.
            for (i in 1 until at.size) {
                if (used[i].segment != used[i - 1].segment) continue
                drawLine(c.muted.copy(alpha = 0.35f), at[i - 1], at[i], width, StrokeCap.Round)
            }
            val dr = sofar.map { place(it.lat, it.lon) }
            for (i in 1 until dr.size) {
                if (sofar[i].segment != sofar[i - 1].segment) continue
                drawLine(routeShade(sofar[i].speedMps, c), dr[i - 1], dr[i], width, StrokeCap.Round)
            }
            drawCircle(Ink, 7.dp.toPx(), at.first())
            drawCircle(Color.White, 5.dp.toPx(), at.first())
            if (car != null) {
                val p = place(car.lat, car.lon)
                // The short stretch from the last drawn reading to the car, between redraws.
                if (dr.isNotEmpty()) drawLine(routeShade(sofar.last().speedMps, c), dr.last(), p, width, StrokeCap.Round)
                drawCircle(Ink, 11.dp.toPx(), p)
                drawCircle(Highway, 8.dp.toPx(), p)
            }
            return@Canvas
        }
        for (i in 1 until at.size) {
            if (used[i].segment != used[i - 1].segment) continue
            drawLine(routeShade(used[i].speedMps, c), at[i - 1], at[i], width, StrokeCap.Round)
        }
        if (small) {
            drawCircle(c.text, 3.dp.toPx(), at.last())
        } else if (asMap != null) {
            // The map's start and end marks.
            drawCircle(Ink, 8.dp.toPx(), at.first())
            drawCircle(Color.White, 5.dp.toPx(), at.first())
            drawCircle(Ink, 10.dp.toPx(), at.last())
            drawCircle(Highway, 7.dp.toPx(), at.last())
        } else {
            drawCircle(Ink, 7.dp.toPx(), at.first())
            drawCircle(Color.White, 5.dp.toPx(), at.first())
            drawCircle(Ink, 10.dp.toPx(), at.last())
            drawCircle(Highway, 7.5.dp.toPx(), at.last())
        }
    }
}

/** Speed from start to finish, coloured like the route. It draws itself in from the left once. */
@Composable
fun SpeedChart(series: List<Double>, top: Double, modifier: Modifier = Modifier, mark: Float? = null) {
    val c = C
    val units = LocalUnits.current
    val reduce = LocalReduceMotion.current
    val drawn = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(series) { if (!reduce) drawn.animateTo(1f, tween(900, easing = Motion.Ease)) }
    val label = stringResource(R.string.speed_chart_label, speed(top, units), units.speed)
    Canvas(modifier.semantics { contentDescription = label }) {
        if (series.size < 2) return@Canvas
        val high = max(series.max(), 1.0) * 1.08
        val at = series.mapIndexed { i, v ->
            Offset(size.width * i / series.lastIndex, (size.height * (1 - v / high)).toFloat())
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 5.dp.toPx()))
        listOf(30, 60, 90).forEach {
            val y = (size.height * (1 - it * units.metres / 3600 / high)).toFloat()
            if (y > 0) drawLine(c.muted.copy(alpha = 0.35f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = dash)
        }
        clipRect(right = size.width * drawn.value) {
            val area = Path().apply {
                moveTo(0f, size.height)
                at.forEach { lineTo(it.x, it.y) }
                lineTo(size.width, size.height)
                close()
            }
            drawPath(area, c.mid.copy(alpha = 0.14f))
            for (i in 1 until at.size) drawLine(routeShade(series[i].toFloat(), c), at[i - 1], at[i], 3.dp.toPx(), StrokeCap.Round)
        }
        drawLine(c.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        // The moment picked on the chart: a line down to the axis and a stone-yellow dot on the curve.
        if (mark != null) {
            val x = size.width * mark.coerceIn(0f, 1f)
            val k = mark.coerceIn(0f, 1f) * series.lastIndex
            val i = k.toInt().coerceAtMost(series.lastIndex - 1)
            val v = series[i] + (series[i + 1] - series[i]) * (k - i)
            val y = (size.height * (1 - v / high)).toFloat()
            drawLine(c.text, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx(), pathEffect = dash)
            drawCircle(c.text, 7.dp.toPx(), Offset(x, y))
            drawCircle(Highway, 5.dp.toPx(), Offset(x, y))
        }
    }
}

/** A dp that grows a bar from nothing when first shown. */
@Composable
fun grown(key: Any?): Float {
    val reduce = LocalReduceMotion.current
    val a = remember(key) { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(key) { if (!reduce) a.animateTo(1f, tween(Motion.SCREEN + 200, easing = Motion.Ease)) }
    return a.value
}

/** Bars of distance, one per day, week or month. Tapping one picks it. */
@Composable
fun Bars(
    report: Report, picked: Int, height: Dp, labelAll: Boolean,
    /** Day labels cut to their first letter, for a narrow tile. */
    initials: Boolean = false, onPick: ((Int) -> Unit)? = null,
) {
    val units = LocalUnits.current
    val reduce = LocalReduceMotion.current
    val high = report.bars.maxOf { it.metres }.coerceAtLeast(1.0)
    val grow = grown(report.title)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        report.bars.forEachIndexed { i, bar ->
            val chosen = i == picked
            val color by animateColorAsState(if (bar.metres <= 0) C.raised else if (chosen) Highway else C.bar, Motion.change(reduce), label = "bar")
            Column(
                Modifier.weight(1f)
                    .then(if (onPick != null) Modifier.tap { onPick(i) } else Modifier)
                    .semantics(mergeDescendants = true) {
                        contentDescription = "${bar.spoken}, ${distance(bar.metres, units)} ${units.spoken}"
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val show = bar.metres > 0 && (labelAll || chosen)
                Num(if (show) Math.round(bar.metres / units.metres).toString() else " ", NumSize.Small, Modifier.padding(bottom = Space.x1), if (chosen) C.text else C.muted)
                Box(
                    Modifier.fillMaxWidth(0.6f).height(maxOf(4.dp, height * (bar.metres / high).toFloat() * grow))
                        .background(color, androidx.compose.foundation.shape.RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                )
                // Each bar has a fixed share of the width, so a long label shrinks rather than being cut.
                FitText(if (initials) bar.label.take(1) else bar.label, if (chosen) C.text else C.muted, if (chosen) Type.LabelStrong else Type.Label, Modifier.padding(top = Space.x2, start = 2.dp, end = 2.dp)
                    // A fixed height, so a shrunk label does not move its bar out of line with the others.
                    .height(with(androidx.compose.ui.platform.LocalDensity.current) { Type.Label.lineHeight.toDp() }))
            }
        }
    }
}
