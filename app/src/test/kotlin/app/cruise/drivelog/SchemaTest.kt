package app.cruise.drivelog

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Runs [Schema]'s own statements on real SQLite databases, through the `sqlite3` program that
 * comes with macOS and most Linux systems (the test is skipped where there is none).
 *
 * Databases from versions 1 to 3 predate this repository, so their tables are rebuilt from what
 * each upgrade step adds. The version 3 garage is the oldest plausible one, made before the
 * parking spot, the photo and the reminder's "told" columns, to prove [Schema.repair] adds them.
 */
class SchemaTest {
    private lateinit var dir: File

    @Before
    fun setUp() {
        assumeTrue("sqlite3 is not installed", runCatching { ProcessBuilder("sqlite3", "-version").start().waitFor() == 0 }.getOrDefault(false))
        dir = Files.createTempDirectory("cruise-schema").toFile()
    }

    @After
    fun tearDown() {
        if (::dir.isInitialized) dir.deleteRecursively()
    }

    private fun db(name: String) = Cli(File(dir, "$name.db"))

    private fun fresh() = db("fresh").also { Schema.create(it) }

    @Test
    fun everyOldVersionEndsLikeANewInstall() {
        val fresh = fresh()
        for (from in 1..4) {
            val old = db("v$from")
            makeVersion(old, from)
            Schema.upgrade(old, from, fresh)
            assertEquals("tables after upgrading from $from", fresh.tables().keys, old.tables().keys)
            fresh.tables().keys.forEach { t ->
                assertEquals("$t after upgrading from $from", shape(fresh, t), shape(old, t))
            }
            assertEquals("index after upgrading from $from", listOf("point_drive"), old.rows("SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'point_drive'").map { it[0] })
        }
    }

    @Test
    fun drivesAndReadingsAreKept() {
        val fresh = fresh()
        for (from in 1..4) {
            val old = db("keep$from")
            makeVersion(old, from)
            val before = old.rows("SELECT id, started_at, ended_at, saved, active_ms, moving_ms, distance_m, max_speed FROM drive ORDER BY id")
            val points = old.rows("SELECT * FROM point ORDER BY id")
            Schema.upgrade(old, from, fresh)
            assertEquals("drives from $from", before, old.rows("SELECT id, started_at, ended_at, saved, active_ms, moving_ms, distance_m, max_speed FROM drive ORDER BY id"))
            assertEquals("readings from $from", points, old.rows("SELECT * FROM point ORDER BY id"))
        }
    }

    @Test
    fun endsComeFromTheUsedReadings() {
        val old = db("ends")
        makeVersion(old, 1)
        Schema.upgrade(old, 1, fresh())
        // Drive 1's first reading was set aside as a GPS jump; its start is the next one.
        assertEquals(
            listOf(listOf("1", "12.91", "77.61", "12.93", "77.63"), listOf("2", "", "", "", "")),
            old.rows("SELECT id, start_lat, start_lon, end_lat, end_lon FROM drive ORDER BY id"),
        )
    }

    @Test
    fun anOldGarageGetsItsMissingColumnsAndKeepsItsRows() {
        val old = db("garage")
        makeVersion(old, 3)
        Schema.upgrade(old, 3, fresh())
        // What DriveDb reads when the app opens: it must not fail.
        assertEquals(
            listOf(listOf("car1", "Family car", "Car", "Petrol", "12000.0", "1700000000000", "0", "", "", "")),
            old.rows("SELECT id, name, kind, fuel, odometer_m, odometer_at, photo_at, park_lat, park_lon, park_at FROM vehicle"),
        )
        assertEquals(listOf(listOf("r1", "Insurance", "0")), old.rows("SELECT id, title, told FROM reminder"))
        assertEquals(listOf(listOf("f1", "40.0", "1")), old.rows("SELECT id, amount, is_full FROM fill"))
        assertEquals(listOf(listOf("1", "car1"), listOf("2", "")), old.rows("SELECT id, vehicle_id FROM drive ORDER BY id"))
    }

    @Test
    fun upgradingTwiceChangesNothing() {
        val fresh = fresh()
        val old = db("twice")
        makeVersion(old, 2)
        Schema.upgrade(old, 2, fresh)
        val once = fresh.tables().keys.associateWith { shape(old, it) }
        Schema.repair(old, fresh)
        assertEquals(once, fresh.tables().keys.associateWith { shape(old, it) })
    }

    @Test
    fun notNullColumnsGetADefault() {
        assertEquals("ALTER TABLE t ADD COLUMN n INTEGER NOT NULL DEFAULT 0", Schema.addColumn("t", Schema.Column("n", "INTEGER", true, null)))
        assertEquals("ALTER TABLE t ADD COLUMN s TEXT NOT NULL DEFAULT ''", Schema.addColumn("t", Schema.Column("s", "TEXT", true, null)))
        assertEquals("ALTER TABLE t ADD COLUMN k INTEGER NOT NULL DEFAULT 7", Schema.addColumn("t", Schema.Column("k", "INTEGER", true, "7")))
        assertEquals("ALTER TABLE t ADD COLUMN p REAL", Schema.addColumn("t", Schema.Column("p", "REAL", false, null)))
    }

    /** A table's columns as name, type and NOT NULL, in any order: added columns come last. */
    private fun shape(db: Cli, table: String) = db.columns(table).map { Triple(it.name, it.type, it.notNull) }.toSet()

    /** Makes [db] as version [v] of Cruise left it, with two drives and, from 3, a garage. */
    private fun makeVersion(db: Cli, v: Int) {
        if (v == 4) {
            Schema.create(db)
        } else {
            val extra = listOfNotNull("name TEXT".takeIf { v >= 2 }, "vehicle_id TEXT".takeIf { v >= 3 })
            db.exec(
                "CREATE TABLE drive (id INTEGER PRIMARY KEY AUTOINCREMENT, started_at INTEGER NOT NULL, ended_at INTEGER, " +
                    "saved INTEGER NOT NULL DEFAULT 0, active_ms INTEGER NOT NULL DEFAULT 0, moving_ms INTEGER NOT NULL DEFAULT 0, " +
                    "distance_m REAL NOT NULL DEFAULT 0, max_speed REAL NOT NULL DEFAULT 0" + extra.joinToString("") { ", $it" } + ")"
            )
            db.exec(
                "CREATE TABLE point (id INTEGER PRIMARY KEY AUTOINCREMENT, drive_id INTEGER NOT NULL REFERENCES drive(id) ON DELETE CASCADE, " +
                    "time_ms INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, altitude REAL, speed REAL, accuracy REAL NOT NULL, " +
                    "segment INTEGER NOT NULL, used INTEGER NOT NULL)"
            )
            db.exec("CREATE INDEX point_drive ON point(drive_id, id)")
            if (v == 3) {
                db.exec("CREATE TABLE vehicle (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, kind TEXT NOT NULL, fuel TEXT NOT NULL, odometer_m REAL NOT NULL, odometer_at INTEGER NOT NULL)")
                db.exec("CREATE TABLE fill (id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, at INTEGER NOT NULL, odometer_m REAL NOT NULL, amount REAL NOT NULL, paid REAL NOT NULL, is_full INTEGER NOT NULL)")
                db.exec("CREATE TABLE reminder (id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, title TEXT NOT NULL, due_day INTEGER, due_m REAL, repeat_months INTEGER, repeat_m REAL)")
            }
        }
        val car = if (v >= 3) ", vehicle_id" else ""
        db.exec("INSERT INTO drive (id, started_at, ended_at, saved, active_ms, moving_ms, distance_m, max_speed$car) VALUES (1, 1700000000000, 1700000600000, 1, 600000, 540000, 4321.5, 16.2${if (v >= 3) ", 'car1'" else ""})")
        db.exec("INSERT INTO drive (id, started_at, saved) VALUES (2, 1700001000000, 0)")
        db.exec(
            "INSERT INTO point (drive_id, time_ms, lat, lon, altitude, speed, accuracy, segment, used) VALUES " +
                "(1, 1700000000000, 13.5, 78.5, NULL, NULL, 40, 0, 0), " +
                "(1, 1700000001000, 12.91, 77.61, 900, 3.5, 5, 0, 1), " +
                "(1, 1700000300000, 12.92, 77.62, 901, 15, 4, 0, 1), " +
                "(1, 1700000600000, 12.93, 77.63, 902, 0, 6, 1, 1)"
        )
        if (v >= 3) {
            db.exec("INSERT INTO vehicle (id, name, kind, fuel, odometer_m, odometer_at) VALUES ('car1', 'Family car', 'Car', 'Petrol', 12000, 1700000000000)")
            db.exec("INSERT INTO fill (id, vehicle_id, at, odometer_m, amount, paid, is_full) VALUES ('f1', 'car1', 1700000000000, 12000, 40, 4100, 1)")
            db.exec("INSERT INTO reminder (id, vehicle_id, title, due_day) VALUES ('r1', 'car1', 'Insurance', 20000)")
        }
    }

    /** [Schema.Sql] through the `sqlite3` program. NULL reads as an empty string. */
    private class Cli(private val file: File) : Schema.Sql {
        private fun run(sql: String): String {
            val p = ProcessBuilder("sqlite3", "-batch", "-bail", "-separator", US, "-newline", RS, file.path).start()
            p.outputStream.use { it.write(sql.toByteArray()) }
            val out = p.inputStream.readBytes().decodeToString()
            val err = p.errorStream.readBytes().decodeToString()
            check(p.waitFor() == 0 && err.isBlank()) { "sqlite3 failed on: $sql\n$err" }
            return out
        }

        fun rows(sql: String): List<List<String>> =
            run(if (sql.trimEnd().endsWith(";")) sql else "$sql;").split(RS).filter { it.isNotEmpty() }.map { it.split(US) }

        override fun exec(sql: String) {
            run(if (sql.trimEnd().endsWith(";")) sql else "$sql;")
        }

        override fun tables(): Map<String, String> =
            rows("SELECT name, sql FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'").associate { it[0] to it[1] }

        override fun columns(table: String): List<Schema.Column> =
            rows("PRAGMA table_info($table)").map { Schema.Column(it[1], it[2], it[3] == "1", it[4].ifEmpty { null }) }

        companion object {
            const val US = "\u001f"
            const val RS = "\u001e"
        }
    }
}
