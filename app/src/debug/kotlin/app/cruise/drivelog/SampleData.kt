package app.cruise.drivelog

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Debug builds only: fills the app with realistic sample data, and takes it away again.
 *
 *   adb -s emulator-5554 shell am broadcast -n app.cruise.drivelog.test/app.cruise.drivelog.SampleData --es do load
 *   adb -s emulator-5554 shell am broadcast -n app.cruise.drivelog.test/app.cruise.drivelog.SampleData --es do clear
 *
 * Other values of "do", for the states and extremes the design has to survive:
 *   cutoff   a drive that was cut off part way
 *   many     500 extra short drives
 *   names    a drive and a place with 1-letter and 60-letter names
 *   wipe     everything in the app, sample or not (debug builds only)
 *   picture  gives the first vehicle a test picture through the app's own import, chosen with
 *            --es shape wide|tall|tiny|huge|photo|none
 *            (adb -s emulator-5554 shell am broadcast -n app.cruise.drivelog.test/app.cruise.drivelog.SampleData --es do picture --es shape wide)
 *
 * Drives follow real Bengaluru roads stored in assets/sample_routes.json, and are fed through the
 * app's own [TrackFilter], so their totals are what recording would have produced.
 * Only rows this receiver made are removed by "clear"; their ids are kept in sample.xml.
 */
class SampleData : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        val what = intent.getStringExtra("do") ?: "load"
        Thread {
            try {
                when (what) {
                    "load" -> load(app)
                    "clear" -> clear(app)
                    "cutoff" -> cutOff(app)
                    "many" -> many(app)
                    "names" -> names(app)
                    "wipe" -> wipe(app)
                    else -> Log.w(TAG, "Unknown: $what")
                }
                Log.i(TAG, "Sample data: $what done")
                pending.resultData = "done: $what"
            } catch (e: Exception) {
                Log.e(TAG, "Sample data: $what failed", e)
                pending.resultData = "failed: ${e.message}"
            } finally {
                pending.finish()
            }
        }.start()
    }

    private class Route(val from: String, val to: String, val coords: List<DoubleArray>)

    private class Plan(val route: String, val day: Int, val hour: Int, val minute: Int, val vehicle: Int, val tag: String?, val pauseMin: Int = 0)

    private fun routes(context: Context): Map<String, Route> {
        val json = JSONObject(context.assets.open("sample_routes.json").bufferedReader().readText())
        val list = json.getJSONArray("routes")
        return (0 until list.length()).associate { i ->
            val r = list.getJSONObject(i)
            val c = r.getJSONArray("coords")
            val coords = (0 until c.length()).map { k -> c.getJSONArray(k).let { doubleArrayOf(it.getDouble(1), it.getDouble(0)) } }
            "${r.getString("from")}-${r.getString("to")}" to Route(r.getString("from"), r.getString("to"), coords)
        }
    }

    /** About 40 drives over the last three months, four places, two vehicles, fill-ups and reminders. */
    private fun load(context: Context) {
        val db = DriveDb.get(context)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val random = Random(6)
        val routes = routes(context)
        val ids = ids(context)
        val now = System.currentTimeMillis()
        val firstDay = today.minusDays(92)
        val dayMs = { day: Int, h: Int, m: Int -> firstDay.plusDays(day.toLong()).atTime(h, 0).plusMinutes(m.toLong()).atZone(zone).toInstant().toEpochMilli() }

        // Vehicles first, so the drives can name them.
        val car = Vehicle(UUID.randomUUID().toString(), "Family car", VehicleKind.Car, Fuel.Petrol, 123_400_000.0, dayMs(0, 8, 0))
        val bike = Vehicle(UUID.randomUUID().toString(), "Bike", VehicleKind.Bike, Fuel.Petrol, 18_250_000.0, dayMs(0, 8, 0))
        db.save(car)
        db.save(bike)
        ids.edit().putStringSet("vehicles", setOf(car.id, bike.id)).apply()

        // Commutes on about ten weekdays, the last two in this week, plus errands and two trips.
        val plans = buildList {
            val weekdays = (0..91).filter { firstDay.plusDays(it.toLong()).dayOfWeek.value <= 5 }
            val commuteDays = (weekdays.shuffled(random).take(8) + weekdays.takeLast(2)).distinct().sorted()
            commuteDays.forEach { d ->
                add(Plan("home-office", d, 8, 40 + random.nextInt(30), 0, "Work"))
                add(Plan("office-home", d, 18, random.nextInt(50), 0, "Work"))
            }
            listOf(12, 40, 77).forEach { d ->
                add(Plan("home-gym", d, 6, 30, 1, "Personal"))
                add(Plan("gym-home", d, 7, 45, 1, "Personal"))
            }
            listOf(20, 62).forEach { d ->
                add(Plan("home-parents", d, 11, 0, 0, "Personal"))
                add(Plan("parents-home", d, 16, 30, 0, "Personal"))
            }
            add(Plan("office-indiranagar", 33, 19, 10, 0, null))
            add(Plan("indiranagar-home", 33, 21, 30, 0, null))
            add(Plan("home-mgroad", 47, 10, 15, 0, null))
            add(Plan("mgroad-home", 47, 14, 5, 0, null))
            add(Plan("home-whitefield", 55, 9, 50, 0, null))
            add(Plan("home-ecity", 68, 15, 20, 1, null))
            add(Plan("office-lalbagh", 81, 17, 45, 0, null))
            add(Plan("home-malleshwaram", 86, 12, 10, 0, null))
            add(Plan("home-bellandur", 89, 20, 5, 1, null))
            add(Plan("home-airport", 26, 4, 40, 0, "Trip"))
            add(Plan("home-nandi", 74, 5, 15, 0, "Trip", pauseMin = 18))
            add(Plan("nandi-home", 74, 13, 30, 0, "Trip"))
        }.filter { firstDay.plusDays(it.day.toLong()) < today }.sortedBy { dayMs(it.day, it.hour, it.minute) }

        val vehicles = listOf(car, bike)
        val made = mutableListOf<Long>()
        var lastCarEnd: DoubleArray? = null
        var lastCarAt = 0L
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            plans.forEach { plan ->
                val route = routes.getValue(plan.route)
                val start = dayMs(plan.day, plan.hour, plan.minute)
                val drive = drive(route, start, random, plan.pauseMin)
                val id = insert(w, drive, vehicles[plan.vehicle].id, plan.tag)
                made += id
                if (plan.vehicle == 0) {
                    lastCarEnd = route.coords.last()
                    lastCarAt = drive.endedAt
                }
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        ids.edit().putStringSet("drives", made.map { it.toString() }.toSet()).apply()

        // Fill-ups that agree with the drives: about 11 km a day that was not recorded, 14 km a litre.
        val drives = db.drives().filter { it.id in made }
        var tank = car.odometerM
        val fills = mutableListOf<FillUp>()
        listOf(9, 24, 38, 52, 67, 83).forEachIndexed { n, day ->
            val at = dayMs(day, 19, 20)
            val reading = car.odometerM + drives.filter { it.vehicleId == car.id && it.startedAt < at }.sumOf { it.totals.distanceM } + day * 11_000.0
            val litres = ((reading - tank) / 1000 / (13.6 + random.nextDouble() * 1.4) * 100).toInt() / 100.0
            val full = n != 3 // one partial fill, as happens
            fills += FillUp(UUID.randomUUID().toString(), car.id, at, Math.round(reading / 1000) * 1000.0, litres, Math.round(litres * 104.6 * 100) / 100.0, full)
            if (full) tank = reading
        }
        // The bike has exactly one, so the "one fill-up so far" state can be seen.
        fills += FillUp(UUID.randomUUID().toString(), bike.id, dayMs(66, 18, 0), 18_900_000.0, 4.2, 445.0, true)
        fills.forEach { db.save(it) }
        ids.edit().putStringSet("fills", fills.map { it.id }.toSet()).apply()

        // Correct the car so it reads about 1,24,800 km today.
        val garage = db.garage()
        val carNow = Garage.odometer(garage.vehicles.first { it.id == car.id }, garage.fills, db.drives())
        val bikeNow = Garage.odometer(garage.vehicles.first { it.id == bike.id }, garage.fills, db.drives())
        val epochDay = today.toEpochDay()
        val reminders = listOf(
            Reminder(UUID.randomUUID().toString(), car.id, "Service", epochDay + 190, carNow + 320_000, 12, 10_000_000.0),
            Reminder(UUID.randomUUID().toString(), car.id, "Insurance", epochDay + 140, null, 12, null),
            Reminder(UUID.randomUUID().toString(), car.id, "PUC", epochDay - 5, null, 12, null),
            Reminder(UUID.randomUUID().toString(), car.id, "FASTag recharge", epochDay + 4, null, 1, null),
            Reminder(UUID.randomUUID().toString(), bike.id, "Engine oil", epochDay + 75, bikeNow + 2_400_000, 6, 3_000_000.0),
        )
        reminders.forEach { db.save(it) }
        ids.edit().putStringSet("reminders", reminders.map { it.id }.toSet()).apply()
        lastCarEnd?.let { db.park(car.id, Parking(it[0] + 0.00012, it[1] - 0.00008, lastCarAt + 60_000)) }

        val places = listOf(
            "Home" to "home", "Office" to "office", "Gym" to "gym", "Parents" to "parents",
        ).map { (name, key) ->
            val c = routes.values.first { it.from == key }.coords.first()
            Place(UUID.randomUUID().toString(), name, c[0], c[1])
        }
        places.forEach { db.save(it) }
        ids.edit().putStringSet("places", places.map { it.id }.toSet()).apply()

        Prefs.get(context).change { it.copy(setupDone = true, vehicle = car.id) }
    }

    private class Made(val startedAt: Long, val endedAt: Long, val activeMs: Long, val totals: Totals, val points: List<TrackPoint>)

    /**
     * Drives [route] once a second: speeds up and slows down, waits at some signals, and wanders a
     * few metres as real GPS does. The app's own filter decides which readings count.
     */
    private fun drive(route: Route, start: Long, random: Random, pauseMin: Int): Made {
        val c = route.coords
        val along = DoubleArray(c.size)
        for (i in 1 until c.size) along[i] = along[i - 1] + TrackFilter.distanceM(c[i - 1][0], c[i - 1][1], c[i][0], c[i][1])
        val length = along.last()
        val highway = length > 30_000
        val filter = TrackFilter()
        val points = ArrayList<TrackPoint>()
        var t = start
        var at = 0.0
        var v = 0.0
        var segment = 0
        var nextSignal = 300.0 + random.nextDouble() * 700
        var waiting = 0
        var paused = pauseMin == 0
        var activeMs = 0L
        var k = 0
        while (at < length) {
            val cruise = when {
                highway && at > 6_000 && at < length - 6_000 -> 19.0 + random.nextDouble() * 3 // about 72 km/h
                else -> 8.5 + random.nextDouble() * 3.5 // 30 to 43 km/h
            }
            val toSignal = nextSignal - at
            val target = when {
                waiting > 0 -> 0.0
                toSignal < 60 -> 3.0
                at > length - 80 -> 3.0
                else -> cruise
            }
            v = if (waiting > 0) 0.0 else v + (target - v).coerceIn(-2.2, 1.6)
            if (waiting > 0) waiting--
            else if (toSignal <= 0) {
                // Red half the time.
                if (random.nextBoolean()) waiting = 15 + random.nextInt(75)
                nextSignal = at + 400 + random.nextDouble() * 900
            }
            at = min(length, at + v)
            while (k < c.size - 2 && along[k + 1] < at) k++
            val part = if (along[k + 1] > along[k]) (at - along[k]) / (along[k + 1] - along[k]) else 0.0
            val lat = c[k][0] + (c[k + 1][0] - c[k][0]) * part
            val lon = c[k][1] + (c[k + 1][1] - c[k][1]) * part
            // A few metres of GPS wander, more when slow.
            val wander = gauss(random) * 2.2
            val angle = random.nextDouble() * 2 * PI
            val noisyLat = lat + wander * cos(angle) / 111_320.0
            val noisyLon = lon + wander * kotlin.math.sin(angle) / (111_320.0 * cos(Math.toRadians(lat)))
            val accuracy = (3.5 + random.nextDouble() * 6).toFloat()
            val speed = (v + gauss(random) * 0.25).coerceAtLeast(0.0).toFloat()
            val used = filter.add(Fix(t, noisyLat, noisyLon, accuracy, speed, 0.6f))
            points += TrackPoint(t, noisyLat, noisyLon, 900.0 + random.nextDouble() * 4, speed, accuracy, segment, used)
            t += 1000
            activeMs += 1000
            // A break half way, as on a long trip. Paused time is neither active nor counted.
            if (!paused && at > length / 2) {
                paused = true
                filter.breakTrack()
                segment++
                t += pauseMin * 60_000L
            }
        }
        return Made(start, t, activeMs, filter.totals, points)
    }

    private fun gauss(r: Random): Double {
        val u = 1 - r.nextDouble()
        val w = r.nextDouble()
        return sqrt(-2 * kotlin.math.ln(u)) * cos(2 * PI * w)
    }

    private fun insert(w: android.database.sqlite.SQLiteDatabase, d: Made, vehicleId: String?, tag: String?, name: String? = null, saved: Boolean = true): Long {
        val first = d.points.first { it.used }
        val last = d.points.last { it.used }
        val id = w.insertOrThrow("drive", null, ContentValues().apply {
            put("started_at", d.startedAt)
            if (saved) put("ended_at", d.endedAt)
            put("saved", if (saved) 1 else 0)
            put("active_ms", d.activeMs)
            put("moving_ms", d.totals.movingMs)
            put("distance_m", d.totals.distanceM)
            put("max_speed", d.totals.maxSpeedMps)
            put("vehicle_id", vehicleId)
            put("tag", tag)
            put("name", name)
            if (saved) {
                put("start_lat", first.lat)
                put("start_lon", first.lon)
                put("end_lat", last.lat)
                put("end_lon", last.lon)
            }
        })
        val s = w.compileStatement(
            "INSERT INTO point (drive_id, time_ms, lat, lon, altitude, speed, accuracy, segment, used) VALUES (?,?,?,?,?,?,?,?,?)"
        )
        d.points.forEach { p ->
            s.clearBindings()
            s.bindLong(1, id)
            s.bindLong(2, p.timeMs)
            s.bindDouble(3, p.lat)
            s.bindDouble(4, p.lon)
            p.altitudeM?.let { s.bindDouble(5, it) } ?: s.bindNull(5)
            p.speedMps?.let { s.bindDouble(6, it.toDouble()) } ?: s.bindNull(6)
            s.bindDouble(7, p.accuracyM.toDouble())
            s.bindLong(8, p.segment.toLong())
            s.bindLong(9, if (p.used) 1 else 0)
            s.executeInsert()
        }
        s.close()
        return id
    }

    private fun cutOff(context: Context) {
        val db = DriveDb.get(context)
        val route = routes(context).getValue("home-office")
        val start = System.currentTimeMillis() - 40 * 60_000
        val made = drive(route, start, Random(9), 0).let { m ->
            // Stops part way, as when the phone closed the app.
            val keep = m.points.take(m.points.size * 3 / 5)
            val f = TrackFilter()
            val pts = keep.map { it.copy(used = f.add(Fix(it.timeMs, it.lat, it.lon, it.accuracyM, it.speedMps, 0.6f))) }
            Made(m.startedAt, keep.last().timeMs, keep.size * 1000L, f.totals, pts)
        }
        val id = db.writableDatabase.let { w -> insert(w, made, db.garage().vehicles.firstOrNull()?.id, null, saved = false) }
        add(context, "drives", id.toString())
        db.rename(id, null) // tells the screens
    }

    private fun many(context: Context) {
        val db = DriveDb.get(context)
        val route = routes(context).getValue("home-gym")
        val random = Random(500)
        val w = db.writableDatabase
        val made = mutableListOf<String>()
        w.beginTransaction()
        try {
            val start = System.currentTimeMillis() - 400L * 86_400_000
            repeat(500) { n ->
                val d = drive(route, start + n * 19L * 3_600_000, random, 0)
                made += insert(w, d, db.garage().vehicles.firstOrNull()?.id, null).toString()
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        made.forEach { add(context, "drives", it) }
        db.rename(made.last().toLong(), null)
    }

    private fun names(context: Context) {
        val db = DriveDb.get(context)
        val routes = routes(context)
        val w = db.writableDatabase
        val long = "Very long drive name that goes on and on past sixty letters"
        val a = insert(w, drive(routes.getValue("home-gym"), System.currentTimeMillis() - 3_600_000, Random(1), 0), null, null, long.take(60))
        val b = insert(w, drive(routes.getValue("gym-home"), System.currentTimeMillis() - 1_800_000, Random(2), 0), null, null, "A")
        add(context, "drives", a.toString())
        add(context, "drives", b.toString())
        // A tiny drive of about 100 metres, for the smallest numbers.
        val tiny = drive(Route("x", "y", routes.getValue("home-gym").coords.take(4)), System.currentTimeMillis() - 600_000, Random(3), 0)
        val c = insert(w, tiny, null, null, "B")
        add(context, "drives", c.toString())
        val p = Place(UUID.randomUUID().toString(), "Grandmother's house in the old town, beyond the river and hill", 12.95, 77.60)
        db.save(p.copy(name = p.name.take(60)))
        add(context, "places", p.id)
        db.rename(a, long.take(60))
    }

    private fun clear(context: Context) {
        val db = DriveDb.get(context)
        val ids = ids(context)
        ids.getStringSet("drives", emptySet())!!.forEach { db.writableDatabase.delete("drive", "id = ?", arrayOf(it)) }
        ids.getStringSet("vehicles", emptySet())!!.forEach {
            db.deleteVehicle(it)
            Photos.file(context, it).delete()
        }
        ids.getStringSet("places", emptySet())!!.forEach { db.deletePlace(it) }
        ids.edit().clear().apply()
        Prefs.get(context).change { it.copy(vehicle = null) }
    }

    private fun wipe(context: Context) {
        val db = DriveDb.get(context)
        val w = db.writableDatabase
        listOf("point", "drive", "fill", "reminder", "vehicle", "place").forEach { w.delete(it, null, null) }
        java.io.File(context.filesDir, "garage").deleteRecursively()
        ids(context).edit().clear().apply()
        Prefs.get(context).change { it.copy(vehicle = null) }
        db.places().let { db.deletePlace("none") } // tells the screens
    }

    private fun ids(context: Context) = context.getSharedPreferences("sample", Context.MODE_PRIVATE)

    private fun add(context: Context, key: String, id: String) {
        val p = ids(context)
        p.edit().putStringSet(key, p.getStringSet(key, emptySet())!! + id).apply()
    }

    private companion object {
        const val TAG = "CruiseSample"
    }
}
