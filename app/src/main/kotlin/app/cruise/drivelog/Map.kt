package app.cruise.drivelog

import androidx.compose.foundation.layout.heightIn
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.painterResource

import androidx.compose.ui.layout.onSizeChanged

import org.json.JSONArray

import org.json.JSONObject

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.location.Location
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import androidx.core.view.doOnLayout
import androidx.compose.ui.platform.LocalWindowInfo
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.OnLocationCameraTransitionListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource

/** Used only if Cruise's own style cannot be read. Both must be MapLibre styles. */
private const val HOSTED_DARK = "https://tiles.openfreemap.org/styles/dark"
private const val HOSTED_LIGHT = "https://tiles.openfreemap.org/styles/positron"

data class Here(val lat: Double, val lon: Double, val bearing: Float = 0f)

enum class MapMode {
    /** Shows the whole route, or the pin. */
    Fit,
    /** Settles slowly onto where the phone is, north up. */
    Locate,
    /** Tilted and heading-up, the car in the lower third, zooming out as speed rises. */
    Drive,
}

/**
 * The one street map, for every screen. Its OpenStreetMap credit is on the map preview in Settings.
 *
 * [route] is drawn coloured by speed, with a casing. [faint] is drawn quietly underneath, for a
 * recent drive nearby. In [MapMode.Locate] and [MapMode.Drive] the position mark follows [here]
 * until the map is dragged, when [onDragged] is told.
 */
@Composable
fun CruiseMap(
    label: String,
    modifier: Modifier = Modifier,
    route: List<TrackPoint> = emptyList(),
    faint: List<TrackPoint> = emptyList(),
    mode: MapMode = MapMode.Fit,
    here: Location? = null,
    finding: Boolean = false,
    follow: Boolean = true,
    onDragged: () -> Unit = {},
    interactive: Boolean = false,
    /** Room at the edges that other things cover. */
    top: Dp = 0.dp,
    bottom: Dp = 0.dp,
    northUp: Boolean = false,
    speedMps: Double = 0.0,
    /** A car moving along the route without the map following it, for replays. */
    car: Here? = null,
    pin: Spot? = null,
    /** How close a lone [pin] is shown. */
    pinZoom: Double = 16.0,
    /** Saved places, each a labelled mark, in place of [pin]. */
    places: List<MapPlace> = emptyList(),
    /** Grows the newest part of the route behind the car instead of in steps. */
    growing: Boolean = false,
    /** False when the screen draws [MapOffline] itself. */
    credit: Boolean = true,
    /** In [MapMode.Fit], what to frame and where the end mark goes, when [route] is still being drawn. */
    fitTo: List<TrackPoint>? = null,
    /** A short line from the end of [route] to here, redrawn as often as it changes, for replays. */
    trail: Here? = null,
    /** Opens on the whole world and flies down to [here], the first time in each launch of the app. */
    intro: Boolean = false,
    /** Told when the map has drawn [route] and settled: what shows is the finished map. */
    onReady: () -> Unit = {},
) {
    val palette = C
    val density = LocalDensity.current
    val context = LocalContext.current
    // A map that frames a route starts over it, never over the whole world while it is laid out.
    val window = LocalWindowInfo.current.containerSize
    val start = remember(mode) {
        if (mode != MapMode.Fit) null
        else startOver((fitTo ?: route).filter { it.used }, pin, window.width / density.density, (window.height / density.density - top.value - bottom.value), pinZoom)
            ?.let { CameraPosition.Builder(it).padding(0.0, with(density) { top.toPx() }.toDouble(), 0.0, with(density) { bottom.toPx() }.toDouble()).build() }
    }
    val host = rememberMapHost(interactive, onDragged, routeLayers(palette), { addImages(it, context) }, start) { addLayers(it, palette, context) }
    val map = host.map
    val style = host.style
    val view = host.view

    val colors = RouteColors(palette.slow.toArgb(), palette.mid.toArgb(), palette.fast.toArgb())
    // While growing, the line stops at the reading before last; the tail covers the rest smoothly.
    val drawn = if (growing && route.size > 1) route.subList(0, route.size - 1) else route
    val json by produceState(Route.EMPTY, drawn, colors) {
        value = withContext(Dispatchers.Default) { Route.geoJson(drawn, colors) }
    }
    val ready by rememberUpdatedState(onReady)
    LaunchedEffect(style, json) {
        val s = style ?: return@LaunchedEffect
        s.put("route", json)
        // The route is still being turned into map data: it is not drawn yet.
        if (json == Route.EMPTY && route.count { it.used } > 1) return@LaunchedEffect
        // Idle: its pictures loaded, the route drawn and the camera still.
        val idle = MapView.OnDidBecomeIdleListener { ready() }
        view.addOnDidBecomeIdleListener(idle)
        try { awaitCancellation() } finally { view.removeOnDidBecomeIdleListener(idle) }
    }
    val faintJson by produceState(Route.EMPTY, faint) {
        value = withContext(Dispatchers.Default) { Route.geoJson(faint, RouteColors(0, 0, 0), 400) }
    }
    LaunchedEffect(style, faintJson) { style?.put("faint", faintJson) }

    val first = route.firstOrNull { it.used }
    val last = route.lastOrNull { it.used }
    val goal = (fitTo ?: route).lastOrNull { it.used }
    LaunchedEffect(style, first, if (mode == MapMode.Fit) goal else null, places.isEmpty()) {
        val s = style ?: return@LaunchedEffect
        s.put("start", if (first != null) Route.point(first.lat, first.lon) else Route.EMPTY)
        s.put("end", if (mode == MapMode.Fit && goal != null && places.isEmpty()) Route.point(goal.lat, goal.lon) else Route.EMPTY)
    }
    LaunchedEffect(style, car) { style?.put("car", car?.let { Route.point(it.lat, it.lon, it.bearing) } ?: Route.EMPTY) }
    LaunchedEffect(style, pin, places, palette) {
        val s = style ?: return@LaunchedEffect
        if (places.isEmpty()) {
            s.put("pin", pin?.let { Route.point(it.lat, it.lon) } ?: Route.EMPTY)
            return@LaunchedEffect
        }
        // Each place is its own picture, its name over a yellow disc with its count. The busiest
        // go last and the layer draws in that order ("k"), so where two marks overlap the one with
        // more drives is on top. (By default the map draws the lower mark on top instead.)
        val features = places.withIndex().sortedBy { it.value.count }.mapIndexed { k, (i, p) ->
            val image = "place-$i"
            s.addImage(image, placeMark(context, p, palette))
            "{\"type\":\"Feature\",\"properties\":{\"i\":\"$image\",\"k\":$k},\"geometry\":{\"type\":\"Point\",\"coordinates\":[${p.spot.lon},${p.spot.lat}]}}"
        }
        s.put("pin", "{\"type\":\"FeatureCollection\",\"features\":[${features.joinToString(",")}]}")
    }

    // A replay's trail: from the end of the drawn route to the car, so the line always reaches it.
    if (trail != null) LaunchedEffect(style, trail, last) {
        val s = style ?: return@LaunchedEffect
        val a = last ?: return@LaunchedEffect s.put("tail", Route.EMPTY)
        // Shorter than a metre is not worth drawing, and a line of no length upset the emulator's renderer.
        if (TrackFilter.distanceM(a.lat, a.lon, trail.lat, trail.lon) < 1.0) return@LaunchedEffect s.put("tail", Route.EMPTY)
        s.put("tail", Route.line(a.lat, a.lon, trail.lat, trail.lon, Route.hex(Route.shade(endSpeed(route), colors))))
    }

    // The tail: from the reading before last to where the arrow is now, in step with its glide.
    val reduce = LocalReduceMotion.current
    LaunchedEffect(style, if (growing) last else null) {
        val s = style ?: return@LaunchedEffect
        val a = route.getOrNull(route.size - 2)
        val b = last
        if (!growing || a == null || b == null || a.segment != b.segment) return@LaunchedEffect s.put("tail", Route.EMPTY)
        val color = Route.hex(Route.shade(endSpeed(route), colors))
        // Shorter than a metre is not worth drawing.
        val metres = TrackFilter.distanceM(a.lat, a.lon, b.lat, b.lon)
        if (metres < 1.0) return@LaunchedEffect s.put("tail", Route.EMPTY)
        val first = 1.0 / metres
        val start = withFrameNanos { it }
        val length = 1_100_000_000L
        // Five steps a second. Replacing map data every frame crashed the emulator's renderer and
        // costs battery for a change the eye barely sees.
        do {
            val now = withFrameNanos { it }
            val k = if (reduce) 1.0 else ((now - start).toDouble() / length).coerceIn(first.coerceAtMost(1.0), 1.0)
            s.put("tail", Route.line(a.lat, a.lon, a.lat + (b.lat - a.lat) * k, a.lon + (b.lon - a.lon) * k, color))
            if (k < 1.0) kotlinx.coroutines.delay(200)
        } while (k < 1.0)
    }

    val topPx = with(density) { top.toPx() }
    val bottomPx = with(density) { bottom.toPx() }
    val edgePx = with(density) { 40.dp.roundToPx() }

    // The position mark and the camera that follows it.
    val dragged by rememberUpdatedState(onDragged)
    var placed by remember { mutableStateOf(false) }
    // How far this phone's map differs from the design size, so every phone shows the same stretch of road.
    var shift by remember { mutableStateOf(0.0) }
    LaunchedEffect(style, mode) {
        val s = style ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        if (mode == MapMode.Fit) return@LaunchedEffect
        activatePosition(context, m, s, mode) { dragged() }
    }
    LaunchedEffect(style, mode, finding) {
        val m = map ?: return@LaunchedEffect
        if (style == null || mode == MapMode.Fit || !m.locationComponent.isLocationComponentActivated) return@LaunchedEffect
        m.locationComponent.applyStyle(positionLook(context, mode, finding && !reduce))
    }
    LaunchedEffect(style, here?.latitude, here?.longitude, here?.bearing, here?.accuracy) {
        val m = map ?: return@LaunchedEffect
        val h = here ?: return@LaunchedEffect
        if (style == null || mode == MapMode.Fit || !m.locationComponent.isLocationComponentActivated) return@LaunchedEffect
        m.locationComponent.forceLocationUpdate(h)
    }
    var flying by remember { mutableStateOf(false) }
    LaunchedEffect(style, mode, follow, northUp, here != null, topPx, bottomPx, view.height, flying) {
        if (flying) return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        if (style == null || mode == MapMode.Fit || here == null || !m.locationComponent.isLocationComponentActivated) return@LaunchedEffect
        val lc = m.locationComponent
        if (!follow) {
            lc.cameraMode = CameraMode.NONE
            return@LaunchedEffect
        }
        val driving = mode == MapMode.Drive
        // In the lower third while driving, so more of the road ahead shows.
        val h = view.height.toDouble()
        // The mark sits about two thirds down the part of the map that shows.
        val visible = h - topPx - bottomPx
        val padTop = if (driving && visible > 0) topPx + visible * 0.34 else topPx.toDouble()
        val padding = doubleArrayOf(0.0, padTop, 0.0, bottomPx.toDouble())
        // Driving, the road ahead is what matters, so the map's visible height decides; otherwise its width.
        shift = if (driving) zoomShift(visible / density.density, LIVE_VISIBLE_DP) else zoomShift(view.width / density.density.toDouble(), Sizing.BASE.toDouble())
        val zoom = (if (driving) zoomFor(speedMps) else 15.8) + shift
        val tilt = if (driving && !northUp) 50.0 else 0.0
        val camera = if (driving && !northUp) CameraMode.TRACKING_GPS else if (driving) CameraMode.TRACKING_GPS_NORTH else CameraMode.TRACKING
        if (!placed && !driving && !reduce && intro && !flownIn) {
            // The first look of each launch: the whole world, then down to where you are.
            flownIn = true
            placed = true
            flying = true
            val target = LatLng(here.latitude, here.longitude)
            m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(target).zoom(1.2).padding(padding).build()))
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(target).zoom(zoom).padding(padding).build()), INTRO_MS,
                object : MapLibreMap.CancelableCallback {
                    // Then this effect runs again, as placed, and hands the camera to the position mark.
                    override fun onFinish() { flying = false }
                    override fun onCancel() { flying = false }
                },
            )
            return@LaunchedEffect
        }
        if (!placed && !driving && !reduce) {
            // Starts wide and settles in, which is easier on the eye than a jump.
            m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(here.latitude, here.longitude)).zoom(12.6).build()))
        }
        // Padding is ignored while the camera is changing mode, so it is set before and again after.
        if (!placed || reduce) m.moveCamera(CameraUpdateFactory.paddingTo(padding[0], padding[1], padding[2], padding[3]))
        lc.setCameraMode(camera, if (reduce) 0L else if (placed) 900L else 1800L, zoom, null, tilt, object : OnLocationCameraTransitionListener {
            override fun onLocationCameraTransitionFinished(cameraMode: Int) {
                if (lc.isLocationComponentActivated) lc.paddingWhileTracking(padding, if (reduce) 0L else 600L)
            }
            override fun onLocationCameraTransitionCanceled(cameraMode: Int) = Unit
        })
        placed = true
    }
    // Wider when faster, changed gently and only when it matters.
    var zoomed by remember { mutableStateOf(0.0) }
    LaunchedEffect(style, mode, follow, speedMps, shift) {
        val m = map ?: return@LaunchedEffect
        if (style == null || mode != MapMode.Drive || !follow || !m.locationComponent.isLocationComponentActivated) return@LaunchedEffect
        val z = zoomFor(speedMps) + shift
        if (kotlin.math.abs(z - zoomed) >= 0.2) {
            zoomed = z
            m.locationComponent.zoomWhileTracking(z, if (reduce) 0L else 1600L)
        }
    }

    // Fitting a whole route, or centring on a pin.
    val framed = fitTo ?: route
    LaunchedEffect(map, style, framed, mode, pin, pinZoom, topPx, bottomPx) {
        val m = map ?: return@LaunchedEffect
        if (mode != MapMode.Fit) return@LaunchedEffect
        val used = framed.filter { it.used }
        fun frame() {
            if (view.width == 0 || view.isDestroyed) return
            // While the map is still small, as when a drive's page grows out of its row, the edges
            // leave no room and the route would be framed far too close. The next size frames it.
            if (view.height <= topPx + bottomPx + 2 * edgePx || view.width <= 2 * edgePx) return
            if (pin != null && used.size < 2) {
                m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(pin.lat, pin.lon)).zoom(pinZoom)
                    .padding(0.0, topPx.toDouble(), 0.0, bottomPx.toDouble()).build()))
                return
            }
            if (used.size < 2) return
            val north = used.maxOf { it.lat }
            val south = used.minOf { it.lat }
            val east = used.maxOf { it.lon }
            val west = used.minOf { it.lon }
            if (north - south < 0.0008 && east - west < 0.0008) {
                m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng((north + south) / 2, (east + west) / 2), 16.0))
            } else {
                val box = LatLngBounds.Builder().include(LatLng(north, east)).include(LatLng(south, west)).build()
                m.moveCamera(CameraUpdateFactory.newLatLngBounds(box, edgePx, topPx.toInt() + edgePx, edgePx, bottomPx.toInt() + edgePx))
            }
        }
        // Before the map has its size, the framing waits for it rather than giving up.
        view.post { if (view.width == 0) view.doOnLayout { frame() } else frame() }
        // On a cold start the map can take the first framing before its drawing surface has a size,
        // and keep the rough starting view. Once it has drawn a whole frame, frame the route again.
        var once: MapView.OnDidFinishRenderingMapListener? = null
        once = MapView.OnDidFinishRenderingMapListener { _ ->
            once?.let { view.removeOnDidFinishRenderingMapListener(it) }
            frame()
        }
        view.addOnDidFinishRenderingMapListener(once)
        // When the map changes size (the page growing, the phone turning), frame the route again.
        val resized = android.view.View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) view.post { frame() }
        }
        view.addOnLayoutChangeListener(resized)
        try { awaitCancellation() } finally {
            view.removeOnDidFinishRenderingMapListener(once)
            view.removeOnLayoutChangeListener(resized)
        }
    }

    MapFrame(host, modifier, interactive, bottom, label, credit)
}

/**
 * Roughly where a map framing [points] (or centred on [pin]) ends up, for its first frame. The real
 * framing follows once the map has its size; this only keeps the world map from showing first.
 */
fun startOver(points: List<TrackPoint>, pin: Spot?, widthDp: Float, heightDp: Float, pinZoom: Double = 16.0): CameraPosition? {
    if (points.size < 2) return pin?.let { CameraPosition.Builder().target(LatLng(it.lat, it.lon)).zoom(pinZoom).build() }
    val north = points.maxOf { it.lat }
    val south = points.minOf { it.lat }
    val east = points.maxOf { it.lon }
    val west = points.minOf { it.lon }
    val zoom = startZoom(north, south, east, west, widthDp, heightDp)
    return CameraPosition.Builder().target(LatLng((north + south) / 2, (east + west) / 2)).zoom(zoom).build()
}

/** The zoom at which a box of latitudes and longitudes fits [widthDp] by [heightDp], less 40 dp at each edge. */
fun startZoom(north: Double, south: Double, east: Double, west: Double, widthDp: Float, heightDp: Float): Double {
    fun y(lat: Double) = kotlin.math.ln(kotlin.math.tan(Math.PI / 4 + Math.toRadians(lat) / 2)) / (2 * Math.PI)
    val across = ((east - west) / 360).coerceAtLeast(1e-9)
    val down = (y(north) - y(south)).coerceAtLeast(1e-9)
    // At zoom z the whole world is 512 × 2^z dp across.
    val z = minOf(kotlin.math.log2((widthDp - 80).coerceAtLeast(40f) / (512 * across)), kotlin.math.log2((heightDp - 80).coerceAtLeast(40f) / (512 * down)))
    return z.coerceIn(2.0, 16.0)
}

/** The visible height of the live map on the 360 × 780 dp design screen, below the top bar and above the panel. */
const val LIVE_VISIBLE_DP = 316.0

/**
 * The zoom change that makes a map [shownDp] across show what a [baseDp] map shows: each step of
 * zoom halves the ground covered. Kept within half a step, so a very tall or very small phone still
 * gets streets drawn at a readable size.
 */
fun zoomShift(shownDp: Double, baseDp: Double): Double =
    if (shownDp <= 0.0 || baseDp <= 0.0) 0.0 else kotlin.math.log2(shownDp / baseDp).coerceIn(-0.5, 0.5)

/** 17 standing still, out to about 15 at motorway speed. */
fun zoomFor(mps: Double): Double {
    val kmh = mps * 3.6
    return (17.0 - (kmh / 100.0) * 2.0).coerceIn(15.0, 17.0)
}

@SuppressLint("MissingPermission")
private fun activatePosition(context: Context, m: MapLibreMap, style: Style, mode: MapMode, onDragged: () -> Unit) {
    if (!RecordingService.canUseLocation(context)) return
    val lc = m.locationComponent
    lc.activateLocationComponent(
        LocationComponentActivationOptions.Builder(context, style)
            .locationComponentOptions(positionLook(context, mode, false))
            .useDefaultLocationEngine(false)
            .useSpecializedLocationLayer(true)
            .build()
    )
    lc.isLocationComponentEnabled = true
    lc.renderMode = if (mode == MapMode.Drive) RenderMode.GPS else RenderMode.NORMAL
    lc.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
        override fun onCameraTrackingDismissed() = onDragged()
        override fun onCameraTrackingChanged(currentMode: Int) = Unit
    })
}

/** A soft accuracy ring, a gentle pulse while finding GPS, and a crisp arrow with a soft shadow. */
private fun positionLook(context: Context, mode: MapMode, pulse: Boolean): LocationComponentOptions =
    LocationComponentOptions.builder(context)
        .foregroundDrawable(R.drawable.loc_dot)
        .foregroundDrawableStale(R.drawable.loc_dot_stale)
        .gpsDrawable(R.drawable.loc_arrow)
        .backgroundDrawable(R.drawable.loc_disc)
        .backgroundDrawableStale(R.drawable.loc_disc)
        .bearingDrawable(R.drawable.loc_disc)
        .elevation(if (mode == MapMode.Drive) 6f else 4f)
        .accuracyColor(Highway.toArgb())
        .accuracyAlpha(if (mode == MapMode.Drive) 0f else 0.14f)
        .accuracyAnimationEnabled(true)
        .pulseEnabled(pulse)
        .pulseFadeEnabled(true)
        .pulseColor(Highway.toArgb())
        .pulseAlpha(0.45f)
        .pulseMaxRadius(42f)
        .pulseSingleDuration(1800f)
        .enableStaleState(true)
        .staleStateTimeout(12_000)
        .trackingGesturesManagement(true)
        .trackingInitialMoveThreshold(24f)
        .build()

private class MapHost(val view: MapView) {
    var frame: StillFrame? = null
    var map by mutableStateOf<MapLibreMap?>(null)
    var style by mutableStateOf<Style?>(null)
}

@Composable
private fun MapFrame(host: MapHost, modifier: Modifier, movable: Boolean, bottom: Dp, label: String, credit: Boolean) = Box(modifier.background(C.bg)) {
    val context = LocalContext.current
    AndroidView(
        factory = { StillFrame(it).apply { addView(host.view); host.frame = this } },
        modifier = Modifier.fillMaxSize().semantics { contentDescription = label },
    )
    LaunchedEffect(host.map, movable) {
        host.frame?.passThrough = !movable
        host.map?.uiSettings?.apply {
            setAllGesturesEnabled(movable)
            isRotateGesturesEnabled = false
            isTiltGesturesEnabled = false
        }
    }
    if (credit) MapOffline(Modifier.align(Alignment.BottomStart).padding(bottom = bottom))
}

/**
 * A note when the map cannot load: for want of the internet, or because OpenFreeMap is not
 * answering. Screens that fade the map into the page draw it themselves, above the fade. The map's
 * credit is on the map preview in Settings.
 */
@Composable
fun MapOffline(modifier: Modifier = Modifier, onHeight: (Int) -> Unit = {}) {
    val online = rememberOnline(LocalContext.current)
    val down by MapService.down.collectAsState()
    LaunchedEffect(online) {
        while (online) {
            MapService.check()
            kotlinx.coroutines.delay(15_000)
        }
    }
    // The last note stays while it fades out.
    var note by remember { mutableIntStateOf(R.string.map_offline) }
    if (!online) note = R.string.map_offline else if (down) note = R.string.map_down
    // It follows the font setting up to 130 %, then stops: past that it would cover the map.
    val font = LocalDensity.current.fontScale
    val k = 0.82f * (minOf(font, 1.3f) / font)
    val small = Type.Label.copy(fontSize = Type.Label.fontSize * k, lineHeight = Type.Label.lineHeight * k)
    Box(modifier.padding(start = Space.x3, end = Space.x3, bottom = Space.x2).onSizeChanged { onHeight(it.height) }) {
        AnimatedVisibility(!online || down, enter = fadeIn(), exit = fadeOut()) {
            Text(
                stringResource(note),
                Modifier.background(C.bg.copy(alpha = 0.72f), Corner.Full).padding(horizontal = Space.x2, vertical = 2.dp),
                color = C.warn, style = small.copy(fontWeight = Type.LabelStrong.fontWeight), maxLines = 1,
            )
        }
    }
}

/** The smoothed speed at the end of [route], so a line drawn on from there matches its colour. */
private fun endSpeed(route: List<TrackPoint>): Float? =
    Route.smoothed(route.takeLast(64)).lastOrNull()?.speedMps

/** OpenStreetMap's licence page, opened from the map credit in Settings. */

/** Whether the phone has the internet, for the map's pictures. Rechecked every few seconds. */
@Composable
private fun rememberOnline(context: Context): Boolean = produceState(true) {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    while (true) {
        value = cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        kotlinx.coroutines.delay(4000)
    }
}.value

/**
 * A map that lives and sleeps with the screen it is on. [extra] is what Cruise draws on top. It is
 * written into Cruise's own style before it loads, so no layer objects are made in Kotlin: the
 * emulator showed those being freed twice by the finalizer after the look changed. [onImages] then
 * adds the pictures they use. Only with the hosted style, if Cruise's cannot be read, does [onStyle]
 * add the layers the old way.
 */
@Composable
private fun rememberMapHost(
    movable: Boolean, onDragged: () -> Unit, extra: Extra, onImages: (Style) -> Unit, start: CameraPosition? = null, onStyle: (Style) -> Unit,
): MapHost {
    val context = LocalContext.current
    val back = C.bg
    val dark = LocalDark.current
    val owner = LocalLifecycleOwner.current
    val dragged by rememberUpdatedState(onDragged)
    val styled by rememberUpdatedState(onStyle)
    val pictures by rememberUpdatedState(onImages)
    val added by rememberUpdatedState(extra)
    val host = remember { MapHost(newMapView(context, back, start)) }
    val view = host.view

    DisposableEffect(owner, view) {
        var alive = true
        // Added to a running screen, the observer is told of every step up to now. A stopped map
        // draws nothing, so a hidden app or a dark screen costs no battery here.
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        view.getMapAsync { m ->
            if (!alive) return@getMapAsync
            m.uiSettings.setAllGesturesEnabled(movable)
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.uiSettings.isLogoEnabled = false
            m.uiSettings.isAttributionEnabled = false
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) dragged()
            }
            host.map = m
        }
        onDispose {
            alive = false
            owner.lifecycle.removeObserver(observer)
            val state = owner.lifecycle.currentState
            if (state.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (state.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }

    DisposableEffect(host.map, dark) {
        val m = host.map ?: return@DisposableEffect onDispose {}
        host.style = null
        var fellBack = false
        val ready = Style.OnStyleLoaded { loaded ->
            if (fellBack) styled(loaded) else pictures(loaded)
            host.style = loaded
        }
        // Cruise's own style first; the hosted one if it cannot be read.
        val failed = MapView.OnDidFailLoadingMapListener {
            if (!fellBack && host.style == null) {
                fellBack = true
                m.setStyle(Style.Builder().fromUri(if (dark) HOSTED_DARK else HOSTED_LIGHT), ready)
            }
        }
        view.addOnDidFailLoadingMapListener(failed)
        val own = runCatching {
            added.into(context.assets.open(if (dark) "map/cruise-dark.json" else "map/cruise-light.json").bufferedReader().use { it.readText() })
        }.getOrNull()
        if (own != null) m.setStyle(Style.Builder().fromJson(own), ready)
        else {
            fellBack = true
            m.setStyle(Style.Builder().fromUri(if (dark) HOSTED_DARK else HOSTED_LIGHT), ready)
        }
        onDispose { view.removeOnDidFailLoadingMapListener(failed) }
    }
    return host
}

/** Every road driven, brightest where driven most. */
@Composable
fun HeatMap(lines: List<HeatLine>, colors: List<Int>, modifier: Modifier = Modifier, top: Dp = 0.dp, bottom: Dp = 0.dp) {
    val density = LocalDensity.current
    val host = rememberMapHost(movable = true, onDragged = {}, heatLayers(), {}) { style ->
        style.addSource(GeoJsonSource("roads", Route.EMPTY))
        val round = arrayOf(
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.lineColor(Expression.toColor(Expression.get("c"))),
        )
        style.addLayer(
            LineLayer("roads-glow", "roads").withProperties(
                *round, PropertyFactory.lineWidth(12f), PropertyFactory.lineBlur(8f), PropertyFactory.lineOpacity(0.4f),
            )
        )
        style.addLayer(LineLayer("roads-line", "roads").withProperties(*round, PropertyFactory.lineWidth(Expression.get("w"))))
    }
    val json by produceState(Route.EMPTY, lines, colors) {
        value = withContext(Dispatchers.Default) { Heat.geoJson(lines, colors) }
    }
    LaunchedEffect(host.style, json) { host.style?.put("roads", json) }

    val topPx = with(density) { top.roundToPx() }
    val bottomPx = with(density) { bottom.roundToPx() }
    val edgePx = with(density) { 28.dp.roundToPx() }
    LaunchedEffect(host.map, lines) {
        val m = host.map ?: return@LaunchedEffect
        val all = lines.flatMap { it.points }
        if (all.size < 2) return@LaunchedEffect
        val north = all.maxOf { it.lat }
        val south = all.minOf { it.lat }
        val east = all.maxOf { it.lon }
        val west = all.minOf { it.lon }
        host.view.post {
            if (host.view.width == 0 || host.view.isDestroyed) return@post
            val box = LatLngBounds.Builder().include(LatLng(north, east)).include(LatLng(south, west)).build()
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(box, edgePx, topPx + edgePx, edgePx, bottomPx + edgePx))
        }
    }
    MapFrame(host, modifier, movable = true, bottom = bottom, label = stringResource(R.string.roads_map_label), credit = true)
}

/**
 * Can let touches through, so a page can be scrolled with a finger on the map. A map that moves
 * keeps every drag that starts on it: otherwise a page it sits in takes any drag with a little
 * up or down in it, and the map seems stuck after the first.
 */
private class StillFrame(context: Context) : FrameLayout(context) {
    var passThrough = true
    override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
        if (passThrough) return false
        if (event?.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(event)
    }
}

private fun newMapView(context: Context, back: androidx.compose.ui.graphics.Color, start: CameraPosition? = null): MapView {
    MapLibre.getInstance(context.applicationContext)
    val options = MapLibreMapOptions.createFromAttributes(context)
        .apply { if (start != null) camera(start) }
        .textureMode(true) // so the map can fade and scroll with the screen around it
        .logoEnabled(false)
        .attributionEnabled(false)
        .compassEnabled(false)
        .foregroundLoadColor(back.toArgb())
    return MapView(context, options).apply { onCreate(null) }
}

private fun Style.put(source: String, json: String) {
    if (isFullyLoaded) getSourceAs<GeoJsonSource>(source)?.setGeoJson(json)
}

/** Where the map data licence is explained. */
const val OSM_COPYRIGHT = "https://www.openstreetmap.org/copyright"

/** Whether the home map has flown in from the whole world in this launch of the app. */
private var flownIn = false
private const val INTRO_MS = 2800

/** Sources and layers to write into a style: [below] goes under the labels, [top] above everything. */
private class Extra(val sources: List<String>, val below: List<JSONObject>, val top: List<JSONObject>) {
    fun into(style: String): String {
        val json = JSONObject(style)
        val all = json.getJSONObject("sources")
        // Unsimplified: a route is many short lines, one per colour, and the default tolerance drops
        // the shortest of them when the map is zoomed out, leaving the route dotted.
        sources.forEach { all.put(it, JSONObject().put("type", "geojson").put("data", JSONObject(Route.EMPTY)).put("tolerance", 0)) }
        val old = json.getJSONArray("layers")
        val layers = JSONArray()
        var placed = false
        for (i in 0 until old.length()) {
            val layer = old.getJSONObject(i)
            if (!placed && layer.optString("id") == FIRST_LABEL) {
                below.forEach { layers.put(it) }
                placed = true
            }
            layers.put(layer)
        }
        if (!placed) below.forEach { layers.put(it) }
        top.forEach { layers.put(it) }
        json.put("layers", layers)
        return json.toString()
    }
}

private fun hex(c: Int) = String.format(java.util.Locale.US, "#%06X", c and 0xFFFFFF)
private fun JSONObject.with(vararg pairs: Pair<String, Any>) = apply { pairs.forEach { (k, v) -> put(k, v) } }
private fun arr(vararg v: Any) = JSONArray(v.toList())
private fun zoomed(a: Number, b: Number) = arr("interpolate", arr("linear"), arr("zoom"), 10, a, 17, b)
private fun line(id: String, source: String, vararg paint: Pair<String, Any>) = JSONObject().with(
    "id" to id, "type" to "line", "source" to source,
    "layout" to JSONObject().with("line-cap" to "round", "line-join" to "round"),
    "paint" to JSONObject().with(*paint),
)
private fun symbol(id: String, source: String, vararg layout: Pair<String, Any>) =
    JSONObject().with("id" to id, "type" to "symbol", "source" to source, "layout" to JSONObject().with(*layout))

/** The same layers as [addLayers], as style JSON. */
private fun routeLayers(p: Palette): Extra {
    val casing = if (p.dark) 0xFF07090B.toInt() else 0xFFFFFFFF.toInt()
    val below = mutableListOf(line("faint-line", "faint", "line-color" to hex(p.muted.toArgb()), "line-opacity" to 0.38, "line-width" to zoomed(2, 6)))
    listOf("route", "tail").forEach { src ->
        below += line("$src-edge", src, "line-color" to hex(casing), "line-width" to zoomed(6, 11))
        below += line("$src-line", src, "line-color" to arr("to-color", arr("get", "c")), "line-width" to zoomed(3, 7))
    }
    val top = listOf("start", "end").map { src ->
        symbol("$src-dot", src, "icon-image" to src, "icon-allow-overlap" to true, "icon-ignore-placement" to false, "icon-padding" to 6)
    } + symbol(
        "car-arrow", "car", "icon-image" to "arrow", "icon-rotate" to arr("get", "b"), "icon-rotation-alignment" to "map",
        "icon-allow-overlap" to true, "icon-ignore-placement" to true,
    ) + symbol("pin-mark", "pin", "icon-image" to arr("coalesce", arr("get", "i"), "pin"), "icon-anchor" to "bottom", "icon-allow-overlap" to true, "icon-ignore-placement" to false, "symbol-z-order" to "source", "symbol-sort-key" to arr("coalesce", arr("get", "k"), 0))
    return Extra(listOf("faint", "route", "tail", "start", "end", "car", "pin"), below, top)
}

/** The roads-driven layers, as style JSON. */
private fun heatLayers(): Extra {
    val c = "line-color" to arr("to-color", arr("get", "c"))
    return Extra(
        listOf("roads"), emptyList(),
        listOf(
            line("roads-glow", "roads", c, "line-width" to 12, "line-blur" to 8, "line-opacity" to 0.4),
            line("roads-line", "roads", c, "line-width" to arr("get", "w")),
        ),
    )
}

/** The pictures the route layers use. */
private fun addImages(style: Style, context: Context) {
    val dp = context.resources.displayMetrics.density
    val ink = Ink.toArgb()
    style.addImage("arrow", drawable(context, R.drawable.loc_arrow, R.drawable.loc_disc))
    style.addImage("pin", drawable(context, R.drawable.ic_map_pin, null))
    style.addImage("start", ring(5f * dp, 3f * dp, 0xFFFFFFFF.toInt(), ink))
    style.addImage("end", ring(7f * dp, 3f * dp, Highway.toArgb(), ink))
}

/** The lowest label layer in cruise-dark.json and cruise-light.json. */
private const val FIRST_LABEL = "water-name"

private fun addLayers(style: Style, p: Palette, context: Context) {
    listOf("faint", "route", "tail", "start", "end", "car", "pin").forEach { style.addSource(GeoJsonSource(it, Route.EMPTY, GeoJsonOptions().withTolerance(0f))) }
    style.addImage("arrow", drawable(context, R.drawable.loc_arrow, R.drawable.loc_disc))
    style.addImage("pin", drawable(context, R.drawable.ic_map_pin, null))
    val round = arrayOf(
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    val ink = Ink.toArgb()
    // Under the labels, so street names stay readable over a route. Asking the style for its
    // layers makes a Java object for each one, which the emulator's finalizer tripped over, so the
    // first label layer of Cruise's own styles is named here instead.
    val below = FIRST_LABEL.takeIf { style.json.contains("\"$it\"") }
    fun add(layer: org.maplibre.android.style.layers.Layer) = if (below != null) style.addLayerBelow(layer, below) else style.addLayer(layer)
    add(
        LineLayer("faint-line", "faint").withProperties(
            *round, PropertyFactory.lineColor(p.muted.toArgb()), PropertyFactory.lineOpacity(0.38f),
            PropertyFactory.lineWidth(Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10, 2f), Expression.stop(17, 6f))),
        )
    )
    val casing = if (p.dark) 0xFF07090B.toInt() else 0xFFFFFFFF.toInt()
    val width = Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10, 3f), Expression.stop(17, 7f))
    val edge = Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10, 6f), Expression.stop(17, 11f))
    listOf("route", "tail").forEach { src ->
        add(LineLayer("$src-edge", src).withProperties(*round, PropertyFactory.lineColor(casing), PropertyFactory.lineWidth(edge)))
        add(LineLayer("$src-line", src).withProperties(*round, PropertyFactory.lineColor(Expression.toColor(Expression.get("c"))), PropertyFactory.lineWidth(width)))
    }
    // The ends sit above everything and keep place names from landing on them.
    val dp = context.resources.displayMetrics.density
    style.addImage("start", ring(5f * dp, 3f * dp, 0xFFFFFFFF.toInt(), ink))
    style.addImage("end", ring(7f * dp, 3f * dp, Highway.toArgb(), ink))
    listOf("start", "end").forEach { src ->
        style.addLayer(
            SymbolLayer("$src-dot", src).withProperties(
                PropertyFactory.iconImage(src),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(false),
                PropertyFactory.iconPadding(6f),
            )
        )
    }
    style.addLayer(
        SymbolLayer("car-arrow", "car").withProperties(
            PropertyFactory.iconImage("arrow"),
            PropertyFactory.iconRotate(Expression.get("b")),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        )
    )
    style.addLayer(
        SymbolLayer("pin-mark", "pin").withProperties(
            PropertyFactory.iconImage(Expression.coalesce(Expression.get("i"), Expression.literal("pin"))),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(false),
            PropertyFactory.symbolZOrder(Property.SYMBOL_Z_ORDER_SOURCE),
            PropertyFactory.symbolSortKey(Expression.coalesce(Expression.get("k"), Expression.literal(0))),
        )
    )
}

/** A filled circle with an edge, as a picture for the map. */
private fun ring(radius: Float, edge: Float, fill: Int, edgeColor: Int): Bitmap {
    val size = ((radius + edge) * 2).toInt() + 2
    val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(b)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.color = edgeColor
    c.drawCircle(size / 2f, size / 2f, radius + edge, paint)
    paint.color = fill
    c.drawCircle(size / 2f, size / 2f, radius, paint)
    return b
}

/** A saved place on a map: [label] is its name, or null for a spot that has none yet. */
data class MapPlace(val spot: Spot, val label: String?, val count: Int)

/**
 * A place's mark: its name on a small card, over a yellow disc holding how many drives ended
 * there. A spot with no name yet is a dashed disc with a question mark. The bottom of the disc
 * sits on the place.
 */
private fun placeMark(context: Context, p: MapPlace, palette: Palette): Bitmap {
    val dp = context.resources.displayMetrics.density
    val sp = dp * context.resources.configuration.fontScale.coerceAtMost(1.3f)
    val name = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.overpass_bold)
        textSize = 12f * sp
        color = palette.text.toArgb()
    }
    val num = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.barlow_condensed_bold)
        textSize = 15f * sp
        textAlign = android.graphics.Paint.Align.CENTER
    }
    val r = 13f * dp
    val edge = 2.5f * dp
    val halo = 2f * dp
    val disc = (r + edge + halo) * 2
    val label = p.label
    val textW = if (label != null) name.measureText(label) else 0f
    val pillH = if (label != null) 20f * sp else 0f
    val pillW = if (label != null) textW + 16f * dp else 0f
    val gap = if (label != null) 3f * dp else 0f
    val w = maxOf(disc, pillW) + 2
    val h = pillH + gap + disc + 2
    val b = androidx.core.graphics.createBitmap(w.toInt(), h.toInt())
    val c = Canvas(b)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    if (label != null) {
        paint.color = palette.card.toArgb()
        c.drawRoundRect((w - pillW) / 2, 0f, (w + pillW) / 2, pillH, pillH / 2, pillH / 2, paint)
        val base = pillH / 2 - (name.descent() + name.ascent()) / 2
        c.drawText(label, (w - textW) / 2, base, name)
    }
    val cx = w / 2
    val cy = pillH + gap + disc / 2
    paint.color = palette.card.toArgb()
    c.drawCircle(cx, cy, r + edge + halo, paint)
    if (label != null) {
        paint.color = Ink.toArgb()
        c.drawCircle(cx, cy, r + edge, paint)
        paint.color = Highway.toArgb()
        c.drawCircle(cx, cy, r, paint)
        num.color = Ink.toArgb()
        c.drawText(p.count.toString(), cx, cy - (num.descent() + num.ascent()) / 2, num)
    } else {
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = edge
        paint.color = palette.muted.toArgb()
        paint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(3f * dp, 3f * dp), 0f)
        c.drawCircle(cx, cy, r, paint)
        num.color = palette.muted.toArgb()
        c.drawText("?", cx, cy - (num.descent() + num.ascent()) / 2, num)
    }
    return b
}

/** A drawable as a picture the map can use, with [under] drawn first. */
private fun drawable(context: Context, id: Int, under: Int?): Bitmap {
    val top = ContextCompat.getDrawable(context, id)!!
    val w = top.intrinsicWidth
    val h = top.intrinsicHeight
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    under?.let { ContextCompat.getDrawable(context, it)!!.apply { setBounds(0, 0, w, h) }.draw(canvas) }
    top.setBounds(0, 0, w, h)
    top.draw(canvas)
    return bitmap
}

/** A [Location] for the map's position mark. */
fun locationOf(lat: Double, lon: Double, bearing: Float, speedMps: Float, accuracyM: Float): Location = Location("cruise").apply {
    latitude = lat
    longitude = lon
    this.bearing = bearing
    speed = speedMps
    accuracy = accuracyM
    time = System.currentTimeMillis()
    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
}
