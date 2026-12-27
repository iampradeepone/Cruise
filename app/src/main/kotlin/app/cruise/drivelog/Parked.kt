package app.cruise.drivelog

/**
 * The end of a drive where the car stood parked while recording ran on, because Finish was
 * forgotten. Saving cuts it off: the drive ends where the car stopped, its total time is the
 * driving and the stops on the way, and its speed chart is not mostly a flat line. The parked
 * readings are kept, marked as not used, as the wrong first readings of a stretch are.
 */
object ParkedTail {
    /** A stop at the end shorter than this is left alone: it is part of arriving. */
    const val MIN_MS = 5 * 60 * 1000L

    /** The drive as it should be saved: ending at [endedAt], with [activeMs] recorded. */
    data class Cut(val endedAt: Long, val activeMs: Long)

    /** Where to cut [points], in the order they were recorded, or null when nothing should change. */
    fun find(points: List<TrackPoint>, endedAt: Long, activeMs: Long): Cut? {
        val last = points.indexOfLast { it.used && (it.speedMps ?: 0f) >= TrackFilter.START_ABOVE_MPS }
        if (last < 0) return null
        val stop = points[last].timeMs
        if (endedAt - stop < MIN_MS) return null
        // The time recorded after the stop is the gaps between readings of one stretch. A gap
        // between stretches was a pause, and after the last reading the drive was paused or ended.
        var parked = 0L
        for (i in last + 1 until points.size) {
            if (points[i].segment == points[i - 1].segment) parked += points[i].timeMs - points[i - 1].timeMs
        }
        return Cut(stop, (activeMs - parked).coerceAtLeast(0))
    }
}
