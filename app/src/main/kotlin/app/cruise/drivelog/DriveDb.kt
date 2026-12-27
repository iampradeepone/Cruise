package app.cruise.drivelog

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Restored(val drives: Int, val vehicles: Int, val places: Int)

/** Every reading is written the moment it arrives, so a crash can lose a second or two, not a drive. */
class DriveDb private constructor(context: Context) :
    SQLiteOpenHelper(context, "drives.db", null, Schema.VERSION) {

    private val _changes = MutableStateFlow(0)

    /** Goes up whenever the list of drives changes. */
    val changes: StateFlow<Int> = _changes

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) = Schema.create(AndroidSql(db))

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // An empty database made the way a new install makes it, to compare the old one against.
        val fresh = SQLiteDatabase.create(null)
        try {
            Schema.create(AndroidSql(fresh))
            Schema.upgrade(AndroidSql(db), oldVersion, AndroidSql(fresh))
        } finally {
            fresh.close()
        }
        if (oldVersion < 6) cutParkedTails(db)
    }

    /** Ends each saved drive that was left recording while parked where the car stopped. */
    private fun cutParkedTails(db: SQLiteDatabase) {
        // The number is written in: an argument would be text, and SQLite finds no number >= text.
        val drives = db.rawQuery(
            "SELECT id, ended_at, active_ms FROM drive WHERE saved = 1 AND ended_at IS NOT NULL " +
                "AND active_ms - moving_ms >= ${ParkedTail.MIN_MS}",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getLong(1), c.getLong(2))) } }
        drives.forEach { (id, endedAt, activeMs) -> cutParkedTail(db, id, endedAt, activeMs)?.let { saveCut(db, id, it) } }
    }

    /**
     * Marks the readings after the car stopped as not used, if the drive ran on while parked
     * (see [ParkedTail]), and returns when it ended and how long was recorded. Null if nothing changed.
     */
    private fun cutParkedTail(db: SQLiteDatabase, driveId: Long, endedAt: Long, activeMs: Long): ParkedTail.Cut? {
        val cut = ParkedTail.find(readPoints(driveId, 1, db), endedAt, activeMs) ?: return null
        db.update(
            "point", ContentValues().apply { put("used", 0) },
            "drive_id = ? AND time_ms > ? AND used = 1", arrayOf(driveId.toString(), cut.endedAt.toString()),
        )
        return cut
    }

    private fun saveCut(db: SQLiteDatabase, driveId: Long, cut: ParkedTail.Cut) {
        db.update("drive", ContentValues().apply {
            put("ended_at", cut.endedAt)
            put("active_ms", cut.activeMs)
        }, "id = ?", arrayOf(driveId.toString()))
        findEnds(db, "WHERE id = $driveId")
    }

    private fun findEnds(db: SQLiteDatabase, which: String) = Schema.findEnds(AndroidSql(db), which)

    fun start(now: Long, vehicleId: String?): Long {
        val id = writableDatabase.insertOrThrow("drive", null, ContentValues().apply {
            put("started_at", now)
            put("vehicle_id", vehicleId)
        })
        changed()
        return id
    }

    /** Marks one stretch of a drive's readings as not used: they turned out to be the wrong place. */
    fun dropSegment(driveId: Long, segment: Int) {
        writableDatabase.update(
            "point", ContentValues().apply { put("used", 0) },
            "drive_id = ? AND segment = ? AND used = 1", arrayOf(driveId.toString(), segment.toString()),
        )
    }

    /** Saves a reading together with the running totals, both or neither. */
    fun addPoint(driveId: Long, p: TrackPoint, activeMs: Long, totals: Totals) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            insertPoint(db, driveId, p)
            db.update("drive", totalsOf(activeMs, totals), "id = ?", arrayOf(driveId.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Saves a drive. One left recording while parked ends where the car stopped. */
    fun finish(driveId: Long, endedAt: Long, activeMs: Long, totals: Totals) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cut = cutParkedTail(db, driveId, endedAt, activeMs)
            db.update(
                "drive",
                totalsOf(cut?.activeMs ?: activeMs, totals).apply {
                    put("ended_at", cut?.endedAt ?: endedAt)
                    put("saved", 1)
                },
                "id = ?", arrayOf(driveId.toString()),
            )
            findEnds(db, "WHERE id = $driveId")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    /** Saves a drive that was cut off, ending it at its last reading. */
    fun saveUnfinished(drive: Drive) {
        val end = readableDatabase.rawQuery(
            "SELECT MAX(time_ms) FROM point WHERE drive_id = ?", arrayOf(drive.id.toString())
        ).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else drive.startedAt }
        finish(drive.id, end, drive.activeMs, drive.totals)
    }

    /** Takes back "finish", so recording can carry on. */
    fun reopen(driveId: Long) {
        writableDatabase.update("drive", ContentValues().apply {
            put("saved", 0)
            putNull("ended_at")
        }, "id = ?", arrayOf(driveId.toString()))
        changed()
    }

    fun rename(driveId: Long, name: String?) {
        writableDatabase.update("drive", ContentValues().apply { put("name", name) }, "id = ?", arrayOf(driveId.toString()))
        changed()
    }

    /**
     * Adds what is in a backup. Drives and vehicles already here are left alone. If anything is
     * wrong with the file, nothing at all is changed. [savePhoto] is given pictures of new vehicles.
     */
    fun restore(input: java.io.InputStream, savePhoto: (String, ByteArray) -> Unit): Restored {
        val db = writableDatabase
        var added = 0
        val newVehicles = mutableListOf<String>()
        val photos: Map<String, ByteArray>
        val newPlaces: Int
        db.beginTransaction()
        try {
            val extra = Backup.read(input) { d, points ->
                val known = db.rawQuery(
                    "SELECT 1 FROM drive WHERE started_at = ?", arrayOf(d.startedAt.toString())
                ).use { it.moveToFirst() }
                if (!known) {
                    val id = db.insertOrThrow("drive", null, totalsOf(d.activeMs, d.totals).apply {
                        put("started_at", d.startedAt)
                        put("ended_at", d.endedAt)
                        put("saved", 1)
                        put("name", d.customName)
                        put("vehicle_id", d.vehicleId)
                        put("tag", d.tag)
                    })
                    points.forEach { insertPoint(db, id, it) }
                    findEnds(db, "WHERE id = $id")
                    // A backup made by an older Cruise may hold a drive that ran on while parked.
                    d.endedAt?.let { end -> cutParkedTail(db, id, end, d.activeMs)?.let { saveCut(db, id, it) } }
                    added++
                }
            }
            photos = extra.photos
            extra.garage.vehicles.forEach { v ->
                val row = valuesOf(if (v.id in extra.photos) v else v.copy(photoAt = 0))
                if (addNew(db, "vehicle", row)) newVehicles += v.id
            }
            extra.garage.fills.forEach { addNew(db, "fill", valuesOf(it)) }
            extra.garage.reminders.forEach { addNew(db, "reminder", valuesOf(it)) }
            val here = readPlaces(db)
            newPlaces = extra.places.count { p ->
                // The same place may have been named afresh on this phone.
                here.none { it.id != p.id && TrackFilter.distanceM(it.lat, it.lon, p.lat, p.lon) < 100 } && addNew(db, "place", valuesOf(p))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        newVehicles.forEach { id -> photos[id]?.let { savePhoto(id, it) } }
        changed()
        return Restored(added, newVehicles.size, newPlaces)
    }

    private fun addNew(db: SQLiteDatabase, table: String, values: ContentValues) =
        db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L

    // Places and tags

    fun places(): List<Place> = readPlaces(readableDatabase)

    private fun readPlaces(db: SQLiteDatabase): List<Place> =
        db.rawQuery("SELECT id, name, lat, lon FROM place ORDER BY name COLLATE NOCASE", null).use { c ->
            buildList { while (c.moveToNext()) add(Place(c.getString(0), c.getString(1), c.getDouble(2), c.getDouble(3))) }
        }

    fun save(p: Place) = put("place", p.id, valuesOf(p))

    fun deletePlace(id: String) = remove("place", id)

    fun setTag(driveId: Long, tag: String?) {
        writableDatabase.update("drive", ContentValues().apply { put("tag", tag) }, "id = ?", arrayOf(driveId.toString()))
        changed()
    }

    private fun valuesOf(p: Place) = ContentValues().apply {
        put("id", p.id)
        put("name", p.name)
        put("lat", p.lat)
        put("lon", p.lon)
    }

    // The garage

    fun garage() = GarageData(
        vehicles = readableDatabase.rawQuery(
            "SELECT id, name, kind, fuel, odometer_m, odometer_at, photo_at, park_lat, park_lon, park_at FROM vehicle ORDER BY rowid", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Vehicle(
                        c.getString(0), c.getString(1), VehicleKind.of(c.getString(2)), Fuel.valueOf(c.getString(3)),
                        c.getDouble(4), c.getLong(5), c.getLong(6),
                        if (c.isNull(7)) null else Parking(c.getDouble(7), c.getDouble(8), c.getLong(9)),
                    )
                )
            }
        },
        fills = readableDatabase.rawQuery(
            "SELECT id, vehicle_id, at, odometer_m, amount, paid, is_full FROM fill ORDER BY at DESC", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    FillUp(c.getString(0), c.getString(1), c.getLong(2), c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getInt(6) == 1)
                )
            }
        },
        reminders = readableDatabase.rawQuery(
            "SELECT id, vehicle_id, title, due_day, due_m, repeat_months, repeat_m, told FROM reminder", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Reminder(
                        c.getString(0), c.getString(1), c.getString(2),
                        if (c.isNull(3)) null else c.getLong(3), if (c.isNull(4)) null else c.getDouble(4),
                        if (c.isNull(5)) null else c.getInt(5), if (c.isNull(6)) null else c.getDouble(6), c.getInt(7),
                    )
                )
            }
        },
    )

    /** Adds or changes a vehicle. The very first one is given the drives recorded before it. */
    fun save(v: Vehicle) {
        val db = writableDatabase
        val first = db.rawQuery("SELECT 1 FROM vehicle LIMIT 1", null).use { !it.moveToFirst() }
        if (!addNew(db, "vehicle", valuesOf(v))) db.update("vehicle", valuesOf(v), "id = ?", arrayOf(v.id))
        if (first) db.update("drive", ContentValues().apply { put("vehicle_id", v.id) }, "vehicle_id IS NULL", null)
        changed()
    }

    fun save(f: FillUp) = put("fill", f.id, valuesOf(f))

    fun save(r: Reminder) = put("reminder", r.id, valuesOf(r))

    fun deleteFill(id: String) = remove("fill", id)

    fun deleteReminder(id: String) = remove("reminder", id)

    /** Its fill-ups and reminders go too. Its drives stay. */
    fun deleteVehicle(id: String) {
        writableDatabase.update("drive", ContentValues().apply { putNull("vehicle_id") }, "vehicle_id = ?", arrayOf(id))
        remove("vehicle", id)
    }

    fun setVehicle(driveId: Long, vehicleId: String?) {
        writableDatabase.update("drive", ContentValues().apply { put("vehicle_id", vehicleId) }, "id = ?", arrayOf(driveId.toString()))
        changed()
    }

    fun park(vehicleId: String, p: Parking?) {
        writableDatabase.update("vehicle", ContentValues().apply {
            put("park_lat", p?.lat)
            put("park_lon", p?.lon)
            put("park_at", p?.at)
        }, "id = ?", arrayOf(vehicleId))
        changed()
    }

    private fun put(table: String, id: String, values: ContentValues) {
        val db = writableDatabase
        if (!addNew(db, table, values)) db.update(table, values, "id = ?", arrayOf(id))
        changed()
    }

    private fun remove(table: String, id: String) {
        writableDatabase.delete(table, "id = ?", arrayOf(id))
        changed()
    }

    private fun valuesOf(v: Vehicle) = ContentValues().apply {
        put("id", v.id)
        put("name", v.name)
        put("kind", v.kind.name)
        put("fuel", v.fuel.name)
        put("odometer_m", v.odometerM)
        put("odometer_at", v.odometerAt)
        put("photo_at", v.photoAt)
        put("park_lat", v.parking?.lat)
        put("park_lon", v.parking?.lon)
        put("park_at", v.parking?.at)
    }

    private fun valuesOf(f: FillUp) = ContentValues().apply {
        put("id", f.id)
        put("vehicle_id", f.vehicleId)
        put("at", f.at)
        put("odometer_m", f.odometerM)
        put("amount", f.amount)
        put("paid", f.paid)
        put("is_full", if (f.full) 1 else 0)
    }

    private fun valuesOf(r: Reminder) = ContentValues().apply {
        put("id", r.id)
        put("vehicle_id", r.vehicleId)
        put("title", r.title)
        put("due_day", r.dueDay)
        put("due_m", r.dueM)
        put("repeat_months", r.repeatMonths)
        put("repeat_m", r.repeatM)
        put("told", r.told)
    }

    private fun insertPoint(db: SQLiteDatabase, driveId: Long, p: TrackPoint) {
        db.insertOrThrow("point", null, ContentValues().apply {
            put("drive_id", driveId)
            put("time_ms", p.timeMs)
            put("lat", p.lat)
            put("lon", p.lon)
            put("altitude", p.altitudeM)
            put("speed", p.speedMps)
            put("accuracy", p.accuracyM)
            put("segment", p.segment)
            put("used", if (p.used) 1 else 0)
        })
    }

    fun delete(driveId: Long) {
        writableDatabase.delete("drive", "id = ?", arrayOf(driveId.toString()))
        changed()
    }

    fun drives(): List<Drive> = query("WHERE saved = 1 ORDER BY started_at DESC")

    /** The drive still being recorded, or the one that was cut off. */
    fun unfinished(): Drive? = query("WHERE saved = 0 ORDER BY id DESC LIMIT 1").firstOrNull()

    fun drive(id: Long): Drive? = query("WHERE id = $id").firstOrNull()

    fun lastSegment(driveId: Long): Int = readableDatabase.rawQuery(
        "SELECT COALESCE(MAX(segment), -1) FROM point WHERE drive_id = ?", arrayOf(driveId.toString())
    ).use { it.moveToFirst(); it.getInt(0) }

    fun points(driveId: Long): List<TrackPoint> = readPoints(driveId, 1)

    /** Only what is needed to draw a route, for reading many drives quickly. */
    fun route(driveId: Long): List<TrackPoint> = readableDatabase.rawQuery(
        "SELECT lat, lon, segment FROM point WHERE drive_id = ? AND used = 1 ORDER BY id", arrayOf(driveId.toString()),
    ).use { c ->
        buildList(c.count) {
            while (c.moveToNext()) add(TrackPoint(0, c.getDouble(0), c.getDouble(1), null, null, 0f, c.getInt(2), true))
        }
    }

    /** Roughly [count] points, enough to draw a small picture of the route. */
    fun samplePoints(driveId: Long, count: Int = 80): List<TrackPoint> {
        val all = readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM point WHERE drive_id = ?", arrayOf(driveId.toString())
        ).use { it.moveToFirst(); it.getInt(0) }
        return readPoints(driveId, maxOf(1, all / count))
    }

    private fun readPoints(driveId: Long, every: Int, db: SQLiteDatabase = readableDatabase): List<TrackPoint> = db.rawQuery(
        "SELECT time_ms, lat, lon, altitude, speed, accuracy, segment, used FROM point " +
            "WHERE drive_id = ? AND id % $every = 0 ORDER BY id",
        arrayOf(driveId.toString()),
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                TrackPoint(
                    timeMs = c.getLong(0),
                    lat = c.getDouble(1),
                    lon = c.getDouble(2),
                    altitudeM = if (c.isNull(3)) null else c.getDouble(3),
                    speedMps = if (c.isNull(4)) null else c.getFloat(4),
                    accuracyM = c.getFloat(5),
                    segment = c.getInt(6),
                    used = c.getInt(7) == 1,
                )
            )
        }
    }

    private fun query(tail: String): List<Drive> {
        val places = places()
        return readableDatabase.rawQuery(
            "SELECT id, started_at, ended_at, saved, active_ms, moving_ms, distance_m, max_speed, name, vehicle_id, " +
                "tag, start_lat, start_lon, end_lat, end_lon FROM drive $tail", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val d = read(c)
                    add(d.copy(from = Places.at(d.start, places), to = Places.at(d.end, places)))
                }
            }
        }
    }

    private fun read(c: Cursor) = Drive(
        id = c.getLong(0),
        startedAt = c.getLong(1),
        endedAt = if (c.isNull(2)) null else c.getLong(2),
        saved = c.getInt(3) == 1,
        activeMs = c.getLong(4),
        totals = Totals(movingMs = c.getLong(5), distanceM = c.getDouble(6), maxSpeedMps = c.getDouble(7)),
        customName = if (c.isNull(8)) null else c.getString(8),
        vehicleId = if (c.isNull(9)) null else c.getString(9),
        tag = if (c.isNull(10)) null else c.getString(10),
        start = if (c.isNull(11)) null else Spot(c.getDouble(11), c.getDouble(12)),
        end = if (c.isNull(13)) null else Spot(c.getDouble(13), c.getDouble(14)),
    )

    private fun totalsOf(activeMs: Long, t: Totals) = ContentValues().apply {
        put("active_ms", activeMs)
        put("moving_ms", t.movingMs)
        put("distance_m", t.distanceM)
        put("max_speed", t.maxSpeedMps)
    }

    private fun changed() {
        _changes.value += 1
    }

    companion object {
        @Volatile private var instance: DriveDb? = null

        fun get(context: Context): DriveDb = instance ?: synchronized(this) {
            instance ?: DriveDb(context.applicationContext).also { instance = it }
        }
    }
}

/** [Schema.Sql] on an Android database. */
private class AndroidSql(private val db: SQLiteDatabase) : Schema.Sql {
    override fun exec(sql: String) = db.execSQL(sql)

    override fun tables(): Map<String, String> = db.rawQuery(
        "SELECT name, sql FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata'", null,
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }

    override fun columns(table: String): List<Schema.Column> = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
        buildList {
            while (c.moveToNext()) add(Schema.Column(c.getString(1), c.getString(2), c.getInt(3) == 1, if (c.isNull(4)) null else c.getString(4)))
        }
    }
}
