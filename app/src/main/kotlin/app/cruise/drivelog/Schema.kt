package app.cruise.drivelog

/**
 * The database's tables, and how an older database is brought up to date. Kept apart from
 * [DriveDb] and written against [Sql], so the unit tests can run the same statements on a real
 * SQLite database outside Android.
 *
 * Versions:
 *  1. drives and their readings
 *  2. a drive's name
 *  3. a drive's vehicle; vehicles, fill-ups and reminders
 *  4. a drive's tag and where it began and ended; places
 *  5. nothing new: an upgrade from any version now ends by [repair]ing what is missing
 *  6. nothing new in the tables: saved drives left recording while parked end where the car
 *     stopped ([ParkedTail], done by [DriveDb] as it reads the readings)
 */
object Schema {
    const val VERSION = 6

    /** What the schema code needs from a database. */
    interface Sql {
        fun exec(sql: String)

        /** Each table's name and the statement that made it. */
        fun tables(): Map<String, String>

        fun columns(table: String): List<Column>
    }

    /** A column as SQLite's `PRAGMA table_info` gives it. */
    data class Column(val name: String, val type: String, val notNull: Boolean, val default: String?)

    fun create(db: Sql) {
        db.exec(
            """CREATE TABLE drive (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                saved INTEGER NOT NULL DEFAULT 0,
                active_ms INTEGER NOT NULL DEFAULT 0,
                moving_ms INTEGER NOT NULL DEFAULT 0,
                distance_m REAL NOT NULL DEFAULT 0,
                max_speed REAL NOT NULL DEFAULT 0,
                name TEXT,
                vehicle_id TEXT,
                tag TEXT,
                start_lat REAL,
                start_lon REAL,
                end_lat REAL,
                end_lon REAL)"""
        )
        db.exec(
            """CREATE TABLE point (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                drive_id INTEGER NOT NULL REFERENCES drive(id) ON DELETE CASCADE,
                time_ms INTEGER NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                altitude REAL,
                speed REAL,
                accuracy REAL NOT NULL,
                segment INTEGER NOT NULL,
                used INTEGER NOT NULL)"""
        )
        db.exec(POINT_INDEX)
        createGarage(db)
        createPlaces(db)
    }

    /**
     * Brings a database made by an older Cruise up to [VERSION], keeping everything in it. [fresh]
     * is an empty database made by [create], to compare against.
     */
    fun upgrade(db: Sql, from: Int, fresh: Sql) {
        if (from < 2) db.exec("ALTER TABLE drive ADD COLUMN name TEXT")
        if (from < 3) {
            db.exec("ALTER TABLE drive ADD COLUMN vehicle_id TEXT")
            createGarage(db)
        }
        if (from < 4) {
            db.exec("ALTER TABLE drive ADD COLUMN tag TEXT")
            listOf("start_lat", "start_lon", "end_lat", "end_lon").forEach { db.exec("ALTER TABLE drive ADD COLUMN $it REAL") }
            createPlaces(db)
            findEnds(db, "")
        }
        repair(db, fresh)
    }

    /**
     * Adds any table or column [db] lacks compared with [fresh]. The steps above make the tables as
     * they are today, but a table made by an older Cruise may predate a column added later (the
     * garage's parking spot, say), and reading it would then fail every time the app opened.
     */
    fun repair(db: Sql, fresh: Sql) {
        val have = db.tables()
        fresh.tables().forEach { (table, made) ->
            if (table !in have) {
                db.exec(made)
                return@forEach
            }
            val there = db.columns(table).map { it.name.lowercase() }.toSet()
            fresh.columns(table).filter { it.name.lowercase() !in there }.forEach { db.exec(addColumn(table, it)) }
        }
        db.exec("CREATE INDEX IF NOT EXISTS ${POINT_INDEX.removePrefix("CREATE INDEX ")}")
    }

    /** SQLite can only add a NOT NULL column with a default, so one is given where it has none. */
    fun addColumn(table: String, c: Column): String {
        val default = c.default ?: if (c.notNull) (if (c.type.uppercase() == "TEXT") "''" else "0") else null
        return "ALTER TABLE $table ADD COLUMN ${c.name} ${c.type}" +
            (if (c.notNull) " NOT NULL" else "") + (default?.let { " DEFAULT $it" } ?: "")
    }

    /** Notes where drives began and ended, so that lists do not have to read whole routes. */
    fun findEnds(db: Sql, which: String) {
        fun one(what: String, order: String) =
            "(SELECT $what FROM point WHERE point.drive_id = drive.id AND point.used = 1 ORDER BY point.id $order LIMIT 1)"
        db.exec(
            "UPDATE drive SET start_lat = ${one("lat", "ASC")}, start_lon = ${one("lon", "ASC")}, " +
                "end_lat = ${one("lat", "DESC")}, end_lon = ${one("lon", "DESC")} $which"
        )
    }

    private const val POINT_INDEX = "CREATE INDEX point_drive ON point(drive_id, id)"

    private fun createPlaces(db: Sql) = db.exec(
        "CREATE TABLE place (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL)"
    )

    private fun createGarage(db: Sql) {
        db.exec(
            """CREATE TABLE vehicle (
                id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                kind TEXT NOT NULL,
                fuel TEXT NOT NULL,
                odometer_m REAL NOT NULL,
                odometer_at INTEGER NOT NULL,
                photo_at INTEGER NOT NULL DEFAULT 0,
                park_lat REAL,
                park_lon REAL,
                park_at INTEGER)"""
        )
        db.exec(
            """CREATE TABLE fill (
                id TEXT PRIMARY KEY NOT NULL,
                vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
                at INTEGER NOT NULL,
                odometer_m REAL NOT NULL,
                amount REAL NOT NULL,
                paid REAL NOT NULL,
                is_full INTEGER NOT NULL)"""
        )
        db.exec(
            """CREATE TABLE reminder (
                id TEXT PRIMARY KEY NOT NULL,
                vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
                title TEXT NOT NULL,
                due_day INTEGER,
                due_m REAL,
                repeat_months INTEGER,
                repeat_m REAL,
                told INTEGER NOT NULL DEFAULT 0)"""
        )
    }
}
