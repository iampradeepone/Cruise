package app.cruise.drivelog

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun Logo(size: Int) = Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.28f).dp)).background(Color.Black), contentAlignment = Alignment.Center) {
    // The launcher icon keeps a wide empty edge, so it is drawn larger than its frame.
    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize((size * 1.5f).dp))
}

private enum class Check { Done, Now, Later, Skipped }

/**
 * First run, as one checklist: location, notifications, and running with the screen off. Each
 * is ticked off as it is allowed, only the next one has a button, and the last screen says
 * Cruise is ready to drive.
 */
@Composable
fun SetupScreen(allowed: Boolean, visits: Int, onChanged: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    fun has(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(context, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val notifyNeeded = Build.VERSION.SDK_INT >= 33
    val notified = remember(visits) { !notifyNeeded || has(Manifest.permission.POST_NOTIFICATIONS) }
    val free = remember(visits) { batteryIsFree(context) }
    // Approximate location alone is shown at once, as it is already a choice the driver made.
    var refused by rememberSaveable { mutableStateOf(has(Manifest.permission.ACCESS_COARSE_LOCATION)) }
    val approximate = refused && has(Manifest.permission.ACCESS_COARSE_LOCATION)
    var notifyAsked by rememberSaveable { mutableStateOf(false) }
    var notifySkipped by rememberSaveable { mutableStateOf(false) }
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refused = !RecordingService.canUseLocation(context)
        onChanged()
    }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifyAsked = true
        tick++
        onChanged()
    }
    val notifyOk = notified || (notifyNeeded && remember(tick, visits) { has(Manifest.permission.POST_NOTIFICATIONS) })

    val location = if (allowed) Check.Done else Check.Now
    val notify = when {
        notifyOk -> Check.Done
        notifySkipped -> Check.Skipped
        location == Check.Done -> Check.Now
        else -> Check.Later
    }
    val battery = when {
        free -> Check.Done
        notify == Check.Done || notify == Check.Skipped -> Check.Now
        else -> Check.Later
    }
    val ready = listOf(location, notify, battery).count { it == Check.Done || it == Check.Skipped }
    val all = ready == 3

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = Space.Edge).padding(top = Space.x4, bottom = Space.Edge),
        verticalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        // At a large font size the count moves under the bar, so the name keeps its line.
        val large = LocalDensity.current.fontScale > LARGE_TEXT
        val count = @Composable {
            Text(pluralStringResource(R.plurals.setup_count, 3, ready, 3), style = Type.LabelStrong, color = if (all) C.good else C.muted)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
            Logo(40)
            Heading(stringResource(R.string.app_name), Modifier.weight(1f), maxLines = 1)
            if (!large) count()
        }
        val progress by animateFloatAsState(ready / 3f, Motion.change(LocalReduceMotion.current), label = "setup")
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(C.raised)) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape).background(if (all) C.good else C.text))
        }
        if (large) count()
        if (all) ReadyCard() else {
            Title(stringResource(R.string.setup_ready_title), Modifier.padding(top = Space.x2), maxLines = 3)
            Muted(stringResource(R.string.setup_ready_text), style = Type.Body)
        }
        Item(
            1, R.drawable.ic_pin, stringResource(R.string.setup_location_title), location,
            when {
                location == Check.Done -> stringResource(R.string.setup_location_done)
                refused -> stringResource(if (approximate) R.string.problem_approximate_text else R.string.problem_location_denied_text)
                else -> stringResource(R.string.setup_location_now)
            },
            problem = location != Check.Done && refused,
        ) {
            Button(stringResource(R.string.setup_location_allow), height = Height.Button) {
                askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            if (refused) Button(stringResource(R.string.open_settings), kind = Kind.Second) { openAppSettings(context) }
        }
        Item(
            2, R.drawable.ic_bell, stringResource(R.string.access_notifications), notify,
            stringResource(
                when (notify) {
                    Check.Done -> R.string.setup_notify_done
                    Check.Skipped -> R.string.setup_notify_skipped
                    else -> if (notifyAsked) R.string.setup_notify_refused else R.string.setup_notify_now
                }
            ),
        ) {
            // Asked twice and refused, Android stops showing its question; only settings can change it.
            if (notifyAsked) Button(stringResource(R.string.open_settings), height = Height.Button) { openAppSettings(context) }
            // Only shown from Android 13, where notifications must be asked for.
            else Button(stringResource(R.string.setup_notify_allow), height = Height.Button) { @SuppressLint("InlinedApi") askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
            Button(stringResource(R.string.setup_later), kind = Kind.Quiet, height = Height.Touch) { notifySkipped = true }
        }
        Item(
            3, R.drawable.ic_battery, stringResource(R.string.setup_battery_title), battery,
            stringResource(if (battery == Check.Done) R.string.setup_battery_done else R.string.setup_battery_now),
        ) {
            listOf(R.string.setup_battery_2, R.string.setup_battery_3).forEach {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                    Box(Modifier.padding(top = 8.dp).size(5.dp).background(C.muted, CircleShape))
                    Muted(stringResource(it))
                }
            }
            Button(stringResource(R.string.setup_battery_allow), height = Height.Button) {
                askForBattery(context)
            }
            Button(stringResource(R.string.setup_later), kind = Kind.Quiet, height = Height.Touch, onClick = onDone)
        }
        if (all) {
            Spacer(Modifier.height(Space.x2))
            Button(stringResource(R.string.setup_start), height = Height.Main, onClick = onDone)
        }
    }
}

/** One thing to allow: ticked when done, open with its buttons when it is next, numbered when later. */
@Composable
private fun Item(n: Int, icon: Int, title: String, state: Check, detail: String, problem: Boolean = false, actions: @Composable ColumnScope.() -> Unit) {
    val now = state == Check.Now
    Column(
        Modifier.fillMaxWidth().raised(Corner.L)
            .then(if (now) Modifier.border(2.dp, Highway, Corner.L) else Modifier)
            .padding(Space.Card).animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(Space.x3),
    ) {
        Row(
            Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.x3),
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(
                    when (state) {
                        Check.Done -> C.good
                        Check.Now -> Highway
                        else -> Color.Transparent
                    }
                ).then(if (state == Check.Later || state == Check.Skipped) Modifier.border(2.dp, C.bar, CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                when (state) {
                    Check.Done -> Ico(R.drawable.ic_check, IconSize.Small, Color.White)
                    Check.Now -> Ico(icon, IconSize.Small, Ink)
                    Check.Skipped -> Text("–", style = Type.BodyStrong, color = C.muted)
                    Check.Later -> Num("$n", NumSize.Small, color = C.muted)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Type.BodyStrong, color = if (state == Check.Later) C.muted else C.text)
                Text(
                    detail, style = Type.Label,
                    color = when {
                        problem -> C.warn
                        state == Check.Done -> C.good
                        else -> C.muted
                    },
                )
            }
        }
        if (now) actions()
    }
}

/** Shown once all three are allowed. */
@Composable
private fun ReadyCard() = Row(
    Modifier.fillMaxWidth().padding(top = Space.x2).clip(Corner.L).background(Highway).padding(Space.Card)
        .semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x4),
) {
    KmStone(0.0, 52.dp, shown = "0")
    Column {
        Text(stringResource(R.string.setup_all_set), color = ON_YELLOW, style = Type.LabelStrong)
        Text(stringResource(R.string.settings_ready), color = Ink, style = Type.Title)
    }
}

/**
 * True when Battery Saver turns GPS off, or slows it, while the screen is off. Android then sends
 * no readings while the phone is locked, so the drive bridges the gap with a straight line.
 */
fun gpsSleepsWithScreen(context: Context): Boolean {
    val power = context.getSystemService(PowerManager::class.java)
    return power.isPowerSaveMode && power.locationPowerSaveMode in listOf(
        PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF,
        PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF,
        PowerManager.LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF,
    )
}

/** [gpsSleepsWithScreen], kept up to date as Battery Saver is turned on and off. */
@Composable
fun rememberGpsSleeps(): Boolean {
    val context = LocalContext.current
    var sleeps by remember { mutableStateOf(gpsSleepsWithScreen(context)) }
    androidx.compose.runtime.DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { sleeps = gpsSleepsWithScreen(context) }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context, receiver, android.content.IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    return sleeps
}

fun openBatterySaver(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
        .onFailure { runCatching { context.startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) } }
}

fun batteryIsFree(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

@SuppressLint("BatteryLife") // Recording a drive with the screen off is what this app is for.
fun askForBattery(context: Context) {
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null))
    runCatching { context.startActivity(direct) }.onFailure {
        runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }
}

fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
}
