package app.cruise.drivelog

data class Spot(val lat: Double, val lon: Double)

/** Somewhere the driver has named, such as Home. */
data class Place(val id: String, val name: String, val lat: Double, val lon: Double)

/** Somewhere drives often end that has no name yet. */
data class Often(val spot: Spot, val visits: Int, val lastAt: Long)

object Places {
    /** Wide enough for different parking spots and a slow first GPS fix. */
    const val REACH_M = 250.0

    private const val OFTEN = 3

    fun at(spot: Spot?, places: List<Place>): Place? {
        if (spot == null) return null
        return places.map { it to TrackFilter.distanceM(spot.lat, spot.lon, it.lat, it.lon) }
            .filter { it.second <= REACH_M }.minByOrNull { it.second }?.first
    }

    /** "Home to Office", or null when neither end is known. */
    fun title(from: Place?, to: Place?): String? = when {
        from != null && to != null -> if (from.id == to.id) "Round trip from ${from.name}" else "${from.name} to ${to.name}"
        to != null -> "To ${to.name}"
        from != null -> "From ${from.name}"
        else -> null
    }

    /** Unnamed places where at least three drives ended, busiest first. */
    fun often(drives: List<Drive>, places: List<Place>): List<Often> {
        val groups = mutableListOf<MutableList<Pair<Spot, Long>>>()
        drives.forEach { d ->
            val end = d.end ?: return@forEach
            if (at(end, places) != null) return@forEach
            // Compared with the first of each group, so that a group cannot creep along a road.
            val near = groups.firstOrNull { TrackFilter.distanceM(it[0].first.lat, it[0].first.lon, end.lat, end.lon) <= REACH_M }
            if (near != null) near += end to d.startedAt else groups += mutableListOf(end to d.startedAt)
        }
        return groups.filter { it.size >= OFTEN }.map { g ->
            Often(Spot(g.map { it.first.lat }.average(), g.map { it.first.lon }.average()), g.size, g.maxOf { it.second })
        }.sortedByDescending { it.visits }
    }
}

object Tags {
    val usual = listOf("Work", "Personal", "Trip")

    /** The usual ones, then any the driver has made up. */
    fun all(drives: List<Drive>): List<String> = (usual + drives.mapNotNull { it.tag }.sorted()).distinct()

    /** Only those in use, for filters. */
    fun used(drives: List<Drive>): List<String> = all(drives).filter { t -> drives.any { it.tag == t } }

    /** Tidies what was typed. "work" becomes the "Work" that is already there. */
    fun clean(text: String, known: List<String>): String? {
        val t = text.trim().replace(Regex("\\s+"), " ").take(24).ifEmpty { return null }
        return known.firstOrNull { it.equals(t, ignoreCase = true) } ?: t
    }
}
