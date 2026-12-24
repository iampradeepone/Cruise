package app.cruise.drivelog

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One GPS reading. [timeMs] is a clock that never jumps (time since boot), not the time of day. */
data class Fix(
    val timeMs: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val speedMps: Float? = null,
    val speedAccuracyMps: Float? = null,
)

/** What a drive adds up to so far. */
data class Totals(
    val distanceM: Double = 0.0,
    val movingMs: Long = 0,
    val maxSpeedMps: Double = 0.0,
)

/**
 * Turns raw GPS readings into distance, moving time and top speed.
 *
 * It has no Android code in it, so it can be tested on a computer.
 *  - vague readings are ignored
 *  - impossible jumps are ignored, unless the new place turns out to be right; if nothing had been
 *    counted yet, the readings before the jump were the wrong place (an old position handed over as
 *    the drive began) and [startedOver] says so
 *  - a parked car does not collect distance while its position wanders
 *  - a tunnel is bridged with a straight line
 */
class TrackFilter(start: Totals = Totals()) {
    var totals = start
        private set
    var moving = false
        private set

    private var anchor: Fix? = null      // where distance was last counted up to
    private var last: Fix? = null        // the last reading that was accepted
    private var lastSpeed = 0.0
    private var jump: Fix? = null        // a far-away reading waiting to be confirmed
    private var jumpCount = 0
    private var trackFromM = start.distanceM  // the distance when this stretch of track began

    /**
     * True just after a reading that confirmed a jump when nothing had been counted in this stretch:
     * the readings used before it were the wrong place and should be dropped. Reset by the next [add].
     */
    var startedOver = false
        private set

    /** Returns true if the reading was used. */
    fun add(fix: Fix): Boolean {
        startedOver = false
        if (fix.accuracyM > MAX_ACCURACY_M) return false
        val prev = last
        if (prev == null) {
            accept(fix, 0.0)
            anchor = fix
            return true
        }
        val dt = fix.timeMs - prev.timeMs
        if (dt <= 0) return false

        val implied = distanceM(prev, fix) / (dt / 1000.0)
        if (implied > MAX_SPEED_MPS) return handleJump(fix)
        jump = null
        jumpCount = 0

        val gap = dt > GAP_MS
        val speed = if (gap) implied else fix.speedMps?.toDouble() ?: implied
        moving = if (moving) speed > STOP_BELOW_MPS else speed >= START_ABOVE_MPS

        var t = totals
        if (moving) {
            t = t.copy(
                distanceM = t.distanceM + distanceM(anchor ?: prev, fix),
                movingMs = t.movingMs + dt,
            )
            anchor = fix
        }
        // A top speed must be reported by the GPS, look trustworthy, and hold for two readings.
        val sure = fix.speedMps != null && (fix.speedAccuracyMps ?: 0f) <= MAX_SPEED_ERROR_MPS
        if (sure && !gap) t = t.copy(maxSpeedMps = maxOf(t.maxSpeedMps, min(speed, lastSpeed)))
        totals = t
        accept(fix, speed)
        return true
    }

    /** Call when paused, so the stretch until recording resumes is not counted. */
    fun breakTrack() {
        anchor = null
        last = null
        jump = null
        jumpCount = 0
        lastSpeed = 0.0
        moving = false
        trackFromM = totals.distanceM
    }

    private fun handleJump(fix: Fix): Boolean {
        val j = jump
        val agrees = j != null && fix.timeMs > j.timeMs &&
            distanceM(j, fix) / ((fix.timeMs - j.timeMs) / 1000.0) <= MAX_SPEED_MPS
        jumpCount = if (agrees) jumpCount + 1 else 1
        jump = fix
        if (jumpCount < CONFIRM_JUMP) return false
        // Several readings agree on the new place, so the old one was wrong. Carry on from here.
        startedOver = totals.distanceM == trackFromM
        jump = null
        jumpCount = 0
        anchor = fix
        accept(fix, 0.0)
        return true
    }

    private fun accept(fix: Fix, speed: Double) {
        last = fix
        lastSpeed = speed
    }

    companion object {
        const val MAX_ACCURACY_M = 35f
        const val MAX_SPEED_MPS = 70.0          // 252 km/h
        const val START_ABOVE_MPS = 1.5         // 5.4 km/h
        const val STOP_BELOW_MPS = 0.7          // 2.5 km/h
        const val MAX_SPEED_ERROR_MPS = 2.5f
        const val GAP_MS = 10_000L
        const val CONFIRM_JUMP = 4

        fun distanceM(a: Fix, b: Fix) = distanceM(a.lat, a.lon, b.lat, b.lon)

        fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val h = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            return 2 * 6_371_008.8 * asin(min(1.0, sqrt(h)))
        }
    }
}
