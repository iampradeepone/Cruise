package app.cruise.drivelog

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/*
 * The Garage's road: the vehicle on a short stretch of road at the top of the page. The road is drawn
 * once under the pager, and its centre line runs on as you swipe from one vehicle to the next.
 */

/** Where the road runs, as shares of the scene's height. The wheels stand at [FLOOR], in the near lane. */
const val ROAD_TOP = 0.50f
const val ROAD_LINE = 0.61f
const val ROAD_BOTTOM = 0.80f

/** The share of the width the vehicle stands in, at the start of the road. */
const val VEHICLE_SHARE = 0.48f

/** How many reminders ahead [ahead] gives; the Reminders card lists every one. */
const val STONES = 2

/**
 * Past this font scale the app uses its large-text layouts: tiles one under another, labels over
 * their values, rows that wrap. Android's 130 % step is 1.3 exactly, so it is included.
 */
const val LARGE_TEXT = 1.25f

/** For one vehicle: the most urgent overdue reminder, and the next ones ahead. */
data class Ahead(val due: Reminder?, val dueCount: Int, val next: List<Reminder>)

fun ahead(all: List<Reminder>, odometerM: Double, today: LocalDate, stones: Int = STONES): Ahead {
    val ordered = Garage.order(all, odometerM, today)
    val (due, later) = ordered.partition { Garage.status(it, odometerM, today).stage == Stage.Due }
    return Ahead(due.firstOrNull(), due.size, later.take(stones))
}

/** The road surface, drawn once under the pager. [travel] is how far the pages have moved, in pages. */
@Composable
fun RoadSurface(
    tint: Color?, lights: Float, travel: Float, modifier: Modifier = Modifier,
    roadTop: Float = ROAD_TOP, roadLine: Float = ROAD_LINE, roadBottom: Float = ROAD_BOTTOM,
) {
    val dark = C.dark
    val base = C.bg
    Canvas(modifier.fillMaxSize()) {
        val h = size.height
        // A breath of the vehicle's own colour in the air above the road, never enough to hurt the text.
        val air = if (tint == null) base else lerp(base, tint, if (dark) 0.10f else 0.08f)
        drawRect(Brush.verticalGradient(0f to base, roadTop to air, 1f to base))
        val top = h * roadTop
        val bottom = h * roadBottom
        val asphalt = if (dark) Color(0xFF2A3136) else Color(0xFF3C444A)
        val alpha = 0.4f + 0.6f * lights
        drawRect(asphalt, Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, bottom - top), alpha = alpha)
        val edge = 1.5.dp.toPx()
        val inset = 3.dp.toPx()
        listOfNotNull(top + inset, if (roadBottom < 1f) bottom - inset else null).forEach { y ->
            drawLine(Color.White.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), edge, alpha = alpha)
        }
        // The centre line moves a third as fast as the pages, so the road seems to run on.
        val dash = 18.dp.toPx()
        val gap = 14.dp.toPx()
        val phase = -travel * size.width * 0.33f
        drawLine(
            Highway, Offset(-dash - gap, h * roadLine), Offset(size.width + dash + gap, h * roadLine), 3.dp.toPx(),
            cap = StrokeCap.Butt, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap), ((phase % (dash + gap)) + (dash + gap)) % (dash + gap)),
            alpha = lights,
        )
    }
}

/**
 * One vehicle on the road, as Cruise draws it. [settle] runs from 0 to 1 as it drives
 * in; [leaving] from 0 in the middle to 1 a whole page away, when it has faded a little.
 */
@Composable
fun RoadVehicle(kind: VehicleKind, settle: Float, leaving: Float, modifier: Modifier = Modifier) {
    val dark = C.dark
    val stand = painterResource(
        when (kind) {
            VehicleKind.Car -> R.drawable.stage_car
            VehicleKind.Bike -> R.drawable.stage_bike
            VehicleKind.Scooter -> R.drawable.stage_scooter
        }
    )
    val painter = stand
    val cutOut = true
    Box(
        modifier.fillMaxSize().graphicsLayer {
            val away = kotlin.math.abs(leaving).coerceIn(0f, 1f)
            alpha = (1f - 0.5f * away) * settle.coerceIn(0f, 1f)
            // It drives in from behind, along the road.
            translationX = -(1f - settle) * size.width * 0.7f
        }
    ) {
        // A soft shadow on the road under the wheels.
        Canvas(Modifier.fillMaxSize().blur(4.dp)) {
            val r = fitted(painter.intrinsicSize, size, cutOut)
            val floor = size.height * FLOOR
            val w = r.width * 0.92f
            scale(1f, 0.09f, Offset(r.center.x, floor)) {
                drawCircle(Color.Black.copy(alpha = if (dark) 0.6f else 0.45f), w / 2, Offset(r.center.x, floor))
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val r = fitted(painter.intrinsicSize, size, cutOut)
            translate(r.left, r.top) { with(painter) { draw(r.size) } }
        }
    }
}

/** One vehicle's page of the Garage's header: the vehicle standing on the right of the road, so its odometer can sit on the road at the left. */
@Composable
fun HeroPage(vehicle: Vehicle, entrance: Entrance, leaving: Float) = BoxWithConstraints(Modifier.fillMaxSize()) {
    Box(Modifier.align(Alignment.TopEnd).fillMaxHeight().width(maxWidth * VEHICLE_SHARE).offset(x = -Space.x2)) {
        RoadVehicle(vehicle.kind, entrance.settle.value, leaving)
    }
}
