package app.cruise.drivelog

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the wheels stand, as a share of the road scene's height. */
const val FLOOR = 0.70f

/**
 * Where a picture stands: as large as fits, on the floor and in the middle. Wide pictures are
 * held by the width, tall ones by the height, and tiny ones are brought up to a sensible size.
 */
fun fitted(picture: Size, s: Size, cutOut: Boolean): Rect {
    val own = picture.takeIf { it.isSpecified && it.width > 0 && it.height > 0 } ?: Size(16f, 9f)
    val maxW = s.width * (if (cutOut) 0.82f else 0.74f)
    val maxH = s.height * (if (cutOut) 0.44f else 0.48f)
    // Large pictures are fitted. Small ones grow no more than four times, or to about half the
    // stage's width, so a thumbnail is not blown up into a blur.
    val k = minOf(maxW / own.width, maxH / own.height, maxOf(4f, s.width * 0.45f / own.width))
    val fit = Size(own.width * k, own.height * k)
    val floor = s.height * FLOOR
    // A framed photo stands on a small foot, a cut-out on its wheels.
    val bottom = if (cutOut) floor else floor - s.height * 0.015f
    return Rect(Offset((s.width - fit.width) / 2, bottom - fit.height), fit)
}

/**
 * The entrance, once per visit: the lights come up, the vehicle settles, a light sweeps across it
 * and the odometer counts up. Under 900 ms, and a touch skips to the end.
 */
class Entrance(reduce: Boolean) {
    val lights = Animatable(if (reduce) 1f else 0f)
    val settle = Animatable(if (reduce) 1f else 0f)
    val sweep = Animatable(if (reduce) 1f else 0f)
    val count = Animatable(if (reduce) 1f else 0f)
    val running get() = count.value < 1f || sweep.value < 1f

    suspend fun play() = kotlinx.coroutines.coroutineScope {
        launch { lights.animateTo(1f, tween(340, easing = Motion.Ease)) }
        launch {
            delay(120)
            settle.animateTo(1f, tween(460, easing = Motion.Ease))
        }
        launch {
            delay(320)
            sweep.animateTo(1f, tween(520, easing = Motion.Ease))
        }
        launch {
            delay(140)
            count.animateTo(1f, tween(700, easing = Motion.Ease))
        }
    }

    suspend fun skip() = kotlinx.coroutines.coroutineScope {
        listOf(lights, settle, sweep, count).forEach { launch { it.snapTo(1f) } }
    }
}

/** A touch during the entrance skips it, and is not passed on. */
fun Modifier.skipOnTouch(entrance: Entrance, scope: kotlinx.coroutines.CoroutineScope): Modifier = pointerInput(entrance) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (entrance.running) {
            down.consume()
            scope.launch { entrance.skip() }
        }
    }
}

/** How far a page is from the middle, for parallax: 0 in place, -1 or 1 one page away. */
fun PagerState.offsetOf(page: Int): Float = ((currentPage - page) + currentPageOffsetFraction).coerceIn(-1f, 1f)

/** Chips to pick the vehicle a drive is for. */
@Composable
fun VehiclePick(garage: GarageData, picked: Vehicle?, inset: Boolean = true, onPick: (Vehicle) -> Unit) = Row(
    Modifier.fillMaxWidth().then(if (inset) Modifier else Modifier.bleed(Space.Edge)).horizontalScroll(rememberScrollState()).padding(horizontal = Space.Edge),
    horizontalArrangement = Arrangement.spacedBy(Space.x2),
) {
    garage.vehicles.forEach { v ->
        Chip(v.name, v.id == picked?.id, icon = v.kind.icon()) { onPick(v) }
    }
}
