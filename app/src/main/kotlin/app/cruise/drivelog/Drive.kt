package app.cruise.drivelog

data class Drive(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long?,
    val saved: Boolean,
    val activeMs: Long,
    val totals: Totals,
    val customName: String? = null,
    val vehicleId: String? = null,
    val tag: String? = null,
    val start: Spot? = null,
    val end: Spot? = null,
    /** Filled in from the saved places when a drive is read, and never stored. */
    val from: Place? = null,
    val to: Place? = null,
) {
    /** What it is called unless the driver has renamed it. */
    val usualName: String get() = Places.title(from, to) ?: defaultName(startedAt)
    val name: String get() = customName ?: usualName
    val averageMps: Double get() = averageOf(totals)
}

/** Average while moving, so waiting at signals does not pull it down. */
fun averageOf(t: Totals) = if (t.movingMs > 0) t.distanceM / (t.movingMs / 1000.0) else 0.0
