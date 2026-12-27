package app.cruise.drivelog

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the screen shows while a drive is being recorded. */
data class Recording(
    val driveId: Long,
    val startedAt: Long,
    val paused: Boolean = false,
    /** Paused by itself after a long stop. It starts again when the car moves. */
    val autoPaused: Boolean = false,
    val totals: Totals = Totals(),
    val speedMps: Double = 0.0,
    val accuracyM: Float? = null,
    /** Time recorded before the current stretch. */
    val activeBeforeMs: Long = 0,
    /** When the current stretch began, or null while paused. */
    val runningSince: Long? = null,
    val lastFixAt: Long? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val bearing: Float = 0f,
) {
    fun activeMs(now: Long = SystemClock.elapsedRealtime()) =
        activeBeforeMs + (runningSince?.let { now - it } ?: 0)
}

/**
 * Records the drive, also with the screen off. All recording work happens on one background
 * thread, so readings and button presses can never get in each other's way.
 */
class RecordingService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var client: FusedLocationProviderClient
    private lateinit var db: DriveDb
    private var wakeLock: PowerManager.WakeLock? = null

    private var filter = TrackFilter()
    private var segment = 0
    private var notifiedAt = 0L
    private var stillSince: Long? = null
    private var movingAgain = 0

    /** Named places, read once a drive begins, to say where it set off from. */
    private var places: List<Place> = emptyList()
    /** The start place's name; "" once looked up and not near one, null until the first reading. */
    private var from: String? = null
    /** When Finish was first tapped in the notification, or 0. A second tap within FINISH_ASK_MS finishes. */
    private var finishAskedAt = 0L
    /** What the notification last showed, so an unchanged one isn't sent again. */
    private var shown: String? = null
    /** "Still driving?" has been asked in this stop. */
    private var askedParked = false

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach(::onFix)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("recording").also { it.start() }
        handler = Handler(thread.looper)
        client = LocationServices.getFusedLocationProviderClient(this)
        db = DriveDb.get(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.channel_recording_detail)
                setShowBadge(false)
            }
        )
        // A question, so unlike the quiet recording notification it may make a sound.
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(PARKED_CHANNEL, getString(R.string.channel_parked), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = getString(R.string.channel_parked_detail)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> if (goForeground()) handler.post { begin() }
            PAUSE -> handler.post { pause() }
            RESUME -> handler.post { resume() }
            FINISH -> handler.post { finish() }
            FINISH_ASK -> handler.post { askFinish() }
            KEEP -> handler.post { keepGoing() }
            else -> if (state.value == null) stopSelf()
        }
        // Android does not let a restarted service use location from the background, so a drive
        // that was cut off is offered on the home screen instead.
        return START_NOT_STICKY
    }

    private fun goForeground(): Boolean = try {
        ServiceCompat.startForeground(
            this, NOTIFICATION, notification(state.value).first, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        )
        true
    } catch (e: Exception) {
        Log.e(TAG, "Android refused to start recording", e)
        stopSelf()
        false
    }

    private fun begin() {
        if (_state.value != null) return
        val old = db.unfinished()
        val now = SystemClock.elapsedRealtime()
        if (old != null) {
            filter = TrackFilter(old.totals)
            segment = db.lastSegment(old.id) + 1
            _track.value = db.points(old.id).filter { it.used }
            _state.value = Recording(old.id, old.startedAt, totals = old.totals, activeBeforeMs = old.activeMs, runningSince = now)
        } else {
            val startedAt = System.currentTimeMillis()
            filter = TrackFilter()
            segment = 0
            _track.value = emptyList()
            _state.value = Recording(db.start(startedAt, db.garage().inUse(Prefs.get(this).now.value.vehicle)?.id), startedAt, runningSince = now)
        }
        stillSince = null
        askedParked = false
        places = db.places()
        from = null
        finishAskedAt = 0
        listen()
        updateNotification(force = true)
        if (Prefs.get(this).now.value.startSound) beep()
    }

    private fun beep() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 200)
            handler.postDelayed({ tone.release() }, 600)
        } catch (e: RuntimeException) {
            Log.w(TAG, "No start sound", e)
        }
    }

    private fun pause() {
        val s = _state.value ?: return stopSelf()
        if (s.paused && !s.autoPaused) return
        client.removeLocationUpdates(callback)
        releaseWakeLock()
        hold(s, auto = false)
    }

    private fun hold(s: Recording, auto: Boolean) {
        filter.breakTrack()
        movingAgain = 0
        _state.value = s.copy(
            paused = true, autoPaused = auto, speedMps = 0.0, activeBeforeMs = s.activeMs(), runningSince = null,
        )
        updateNotification(force = true)
    }

    private fun resume() {
        val s = _state.value ?: return stopSelf()
        if (!s.paused) return
        segment++
        stillSince = null
        clearParked()
        _state.value = s.copy(
            paused = false, autoPaused = false, runningSince = SystemClock.elapsedRealtime(), lastFixAt = null,
        )
        if (!s.autoPaused) listen()
        updateNotification(force = true)
    }

    private fun finish() {
        val s = _state.value
        client.removeLocationUpdates(callback)
        releaseWakeLock()
        clearParked()
        if (s != null) {
            if (s.totals.distanceM < MIN_DISTANCE_M) {
                db.delete(s.driveId)
                _finished.value = Finished.TooShort
            } else {
                db.finish(s.driveId, System.currentTimeMillis(), s.activeMs(), s.totals)
                val vehicle = db.drive(s.driveId)?.vehicleId
                if (vehicle != null && s.lat != null && s.lon != null) {
                    db.park(vehicle, Parking(s.lat, s.lon, System.currentTimeMillis()))
                }
                // The distance just added may have brought a service closer.
                Reminders.check(this)
                _finished.value = Finished.Saved(s.driveId)
            }
        }
        _state.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun listen() {
        if (!canUseLocation(this)) {
            Log.e(TAG, "Location permission is missing")
            return
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)
            .setMinUpdateIntervalMillis(500)
            .setMaxUpdateDelayMillis(0)
            .build()
        try {
            client.requestLocationUpdates(request, callback, thread.looper)
        } catch (e: SecurityException) {
            Log.e(TAG, "Location was refused", e)
        }
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Cruise:recording")
                .apply { acquire(MAX_DRIVE_MS) }
        }
    }

    private fun onFix(l: Location) {
        val s = _state.value ?: return
        val at = l.elapsedRealtimeNanos / 1_000_000
        if (s.paused) {
            // After an automatic pause the GPS stays on, only to notice the car moving off.
            if (!s.autoPaused) return
            val off = l.hasSpeed() && l.speed >= 3f && l.hasAccuracy() && l.accuracy <= TrackFilter.MAX_ACCURACY_M
            movingAgain = if (off) movingAgain + 1 else 0
            if (movingAgain >= 2) resume() else checkParked(at)
            return
        }
        // The first reading can be an old one from before the drive began.
        if (at < (s.runningSince ?: return)) return

        val speed = if (l.hasSpeed()) l.speed else null
        val accuracy = if (l.hasAccuracy()) l.accuracy else UNKNOWN_ACCURACY
        val used = filter.add(
            Fix(at, l.latitude, l.longitude, accuracy, speed,
                if (l.hasSpeedAccuracy()) l.speedAccuracyMetersPerSecond else null)
        )
        // The readings so far in this stretch were an old position, not where the car is: drop them.
        val startedOver = filter.startedOver
        if (startedOver) db.dropSegment(s.driveId, segment)
        val point = TrackPoint(l.time, l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else null,
            speed, accuracy, segment, used)
        db.addPoint(s.driveId, point, s.activeMs(), filter.totals)
        // One update, so the live map never sees an empty route in between.
        if (startedOver) _track.value = _track.value.filter { it.segment != segment } + listOfNotNull(point.takeIf { used })
        else if (used) _track.value = _track.value + point
        val next = s.copy(
            totals = filter.totals,
            accuracyM = accuracy,
            speedMps = when {
                !used -> s.speedMps
                filter.moving -> speed?.toDouble() ?: s.speedMps
                else -> 0.0
            },
            lastFixAt = if (used) at else s.lastFixAt,
            lat = if (used) l.latitude else s.lat,
            lon = if (used) l.longitude else s.lon,
            bearing = if (used && filter.moving && l.hasBearing()) l.bearing else s.bearing,
        )
        _state.value = next

        if (filter.moving) {
            stillSince = null
            clearParked()
        } else if (used) {
            val since = stillSince ?: at.also { stillSince = it }
            if (checkParked(at)) return
            if (at - since >= LONG_STOP_MS && Prefs.get(this).now.value.autoPause) return hold(next, auto = true)
        }
        updateNotification()
    }

    /**
     * A long stop may be a forgotten Finish: after [ASK_PARKED_MS] standing still, ask; after
     * [GIVE_UP_MS], finish. Saving cuts off the parked time either way. True if the drive finished.
     */
    private fun checkParked(at: Long): Boolean {
        val still = at - (stillSince ?: return false)
        if (still >= GIVE_UP_MS) {
            finish()
            return true
        }
        if (still >= ASK_PARKED_MS && !askedParked) {
            askedParked = true
            askParked()
        }
        return false
    }

    private fun askParked() {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, PARKED_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFFC629.toInt())
            .setContentTitle(getString(R.string.notify_parked_title))
            .setContentText(getString(R.string.notify_parked_text, ASK_PARKED_MS / 60_000, (GIVE_UP_MS - ASK_PARKED_MS) / 60_000))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            // A plain question, so one tap is an answer: unlike the recording notification's Finish.
            .addAction(R.drawable.ic_stop, getString(R.string.notify_finish), press(FINISH, 3))
            .addAction(R.drawable.ic_play, getString(R.string.notify_parked_keep), press(KEEP, 4))
            .build()
        getSystemService(NotificationManager::class.java).notify(PARKED_NOTIFICATION, n)
    }

    /** "Keep recording": the stop starts counting again, and is asked about again later. */
    private fun keepGoing() {
        if (_state.value == null) return
        stillSince = stillSince?.let { SystemClock.elapsedRealtime() }
        clearParked()
    }

    private fun clearParked() {
        if (!askedParked) return
        askedParked = false
        getSystemService(NotificationManager::class.java).cancel(PARKED_NOTIFICATION)
    }

    private fun updateNotification(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - notifiedAt < 3000) return
        val n = notification(_state.value)
        // The clock ticks by itself, so only a new distance or line needs sending.
        if (!force && n.second == shown) return
        notifiedAt = now
        shown = n.second
        // Without the notification permission this does nothing, and recording carries on.
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, n.first)
    }

    /**
     * The drive as an Android Live Update: the distance in a chip in the status bar and at the top
     * of the lock screen, the time ticked by the system, and Pause and Finish. Older Android shows
     * the same notification without the chip. Also returns its words, to tell whether it changed.
     */
    private fun notification(s: Recording?): Pair<Notification, String> {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val units = Prefs.get(this).now.value.units
        if (s != null && from == null) _track.value.firstOrNull()?.let { from = Places.at(Spot(it.lat, it.lon), places)?.name ?: "" }
        val km = s?.let { "${distance(it.totals.distanceM, units)} ${units.label}" }
        // Paused, the clock stops, so the time recorded so far joins the distance.
        val title = km?.let { if (s.paused) it + SEP + clock(s.activeMs()) else it } ?: getString(R.string.gps_finding)
        val text = when {
            s == null -> getString(R.string.notify_recording)
            s.paused -> getString(R.string.notify_paused_text)
            else -> listOfNotNull(
                from?.takeIf { it.isNotEmpty() }?.let { getString(R.string.notify_from, it) },
                averageOf(s.totals).takeIf { s.totals.movingMs >= 60_000 }
                    ?.let { getString(R.string.notify_avg, speed(it, units), units.speed) },
            ).joinToString(SEP).ifEmpty { getString(R.string.notify_recording) }
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFFC629.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setRequestPromotedOngoing(true)
        if (s != null) {
            b.setShortCriticalText(if (s.paused) getString(R.string.live_paused) else km)
            // While driving the system ticks the time from when the drive would have begun.
            if (s.paused) b.setShowWhen(false)
            else b.setShowWhen(true).setUsesChronometer(true)
                .setWhen(System.currentTimeMillis() - s.activeMs())
            val action = if (s.paused) RESUME else PAUSE
            b.addAction(if (s.paused) R.drawable.ic_play else R.drawable.ic_pause,
                getString(if (s.paused) R.string.live_resume else R.string.live_pause), press(action, 1))
            val sure = finishAskedAt != 0L
            b.addAction(R.drawable.ic_stop, getString(if (sure) R.string.notify_finish_sure else R.string.notify_finish),
                press(if (sure) FINISH else FINISH_ASK, 2))
        } else b.setShowWhen(false)
        return b.build() to "$title|$text|${s?.paused}|${finishAskedAt != 0L}"
    }

    private fun press(action: String, code: Int) = PendingIntent.getService(this, code, intent(this, action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** A finish from the notification asks first: a stray tap there must not end the drive. */
    private fun askFinish() {
        if (_state.value == null) return
        finishAskedAt = SystemClock.elapsedRealtime()
        updateNotification(force = true)
        handler.postDelayed({
            if (finishAskedAt != 0L && SystemClock.elapsedRealtime() - finishAskedAt >= FINISH_ASK_MS) {
                finishAskedAt = 0
                updateNotification(force = true)
            }
        }, FINISH_ASK_MS)
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        client.removeLocationUpdates(callback)
        releaseWakeLock()
        getSystemService(NotificationManager::class.java).cancel(PARKED_NOTIFICATION)
        thread.quitSafely()
        // If Android stopped the service itself, the drive stays unfinished and can be continued.
        _state.value = null
        _track.value = emptyList()
        super.onDestroy()
    }

    sealed interface Finished {
        data class Saved(val driveId: Long) : Finished
        data object TooShort : Finished
    }

    companion object {
        private const val TAG = "Cruise"
        private const val CHANNEL = "recording"
        private const val NOTIFICATION = 1
        private const val MIN_DISTANCE_M = 50.0
        private const val UNKNOWN_ACCURACY = 9999f
        private const val LONG_STOP_MS = 5 * 60 * 1000L
        private const val PARKED_CHANNEL = "parked"
        private const val PARKED_NOTIFICATION = 3
        /** Standing still this long, the drive asks whether it is over. */
        private const val ASK_PARKED_MS = 10 * 60 * 1000L
        /** And this long, it finishes by itself. Long enough for a level crossing or a jam. */
        private const val GIVE_UP_MS = 30 * 60 * 1000L
        private const val MAX_DRIVE_MS = 24 * 60 * 60 * 1000L

        const val START = "app.cruise.START"
        const val PAUSE = "app.cruise.PAUSE"
        const val RESUME = "app.cruise.RESUME"
        const val FINISH = "app.cruise.FINISH"
        private const val FINISH_ASK = "app.cruise.FINISH_ASK"
        private const val KEEP = "app.cruise.KEEP"
        private const val FINISH_ASK_MS = 5000L

        private val _state = MutableStateFlow<Recording?>(null)
        val state: StateFlow<Recording?> = _state

        private val _track = MutableStateFlow<List<TrackPoint>>(emptyList())

        /** The route of the drive being recorded. */
        val track: StateFlow<List<TrackPoint>> = _track

        private val _finished = MutableStateFlow<Finished?>(null)
        val finished: StateFlow<Finished?> = _finished
        fun clearFinished() {
            _finished.value = null
        }

        private fun intent(context: Context, action: String) =
            Intent(context, RecordingService::class.java).setAction(action)

        /** Starts a new drive, or carries on with the one that was cut off. */
        fun start(context: Context) =
            ContextCompat.startForegroundService(context, intent(context, START))

        fun send(context: Context, action: String) {
            context.startService(intent(context, action))
        }

        fun canUseLocation(context: Context) = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }
}
