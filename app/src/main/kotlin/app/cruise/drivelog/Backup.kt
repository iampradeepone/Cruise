package app.cruise.drivelog

import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Why a file could not be restored. */
enum class BackupProblem { NotCruise, Newer, Damaged, Incomplete }

class NotABackup(val problem: BackupProblem) : Exception(problem.name)

/** What a backup holds besides the drives. */
data class BackupExtras(val garage: GarageData, val photos: Map<String, ByteArray>, val places: List<Place>)

/** One zip file: a line that says what it is, the garage, its pictures, then a small table for every drive. */
object Backup {
    private const val MARK = "cruise-backup"
    private const val VERSION = 3
    private const val PHOTO = "photo_"

    fun write(
        out: OutputStream,
        drives: List<Drive>,
        garage: GarageData = GarageData(),
        photo: (Vehicle) -> ByteArray? = { null },
        places: List<Place> = emptyList(),
        points: (Long) -> List<TrackPoint>,
    ) {
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry("about.txt", "$MARK $VERSION ${drives.size}\n".toByteArray())
            entry("garage.csv", (garageTable(garage) + placeTable(places)).toByteArray())
            garage.vehicles.forEach { v -> photo(v)?.let { entry("$PHOTO${v.id}.png", it) } }
            drives.forEachIndexed { n, d -> entry("drive_${n + 1}.csv", table(d, points(d.id)).toByteArray()) }
        }
    }

    /**
     * Calls [onDrive] for each drive and returns the rest. Throws [NotABackup] if the file is
     * something else or is damaged.
     */
    fun read(input: InputStream, onDrive: (Drive, List<TrackPoint>) -> Unit): BackupExtras {
        var expected = -1
        var count = 0
        var garage = GarageData()
        var places = emptyList<Place>()
        val photos = HashMap<String, ByteArray>()
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val bytes = zip.readBytes()
                    if (entry.name == "about.txt") {
                        val about = bytes.toString(Charsets.UTF_8).trim().split(' ')
                        if (about.size != 3 || about[0] != MARK) throw NotABackup(BackupProblem.NotCruise)
                        if (about[1].toInt() > VERSION) throw NotABackup(BackupProblem.Newer)
                        expected = about[2].toInt()
                        continue
                    }
                    if (expected < 0) throw NotABackup(BackupProblem.NotCruise)
                    if (entry.name.startsWith(PHOTO)) {
                        photos[entry.name.removePrefix(PHOTO).removeSuffix(".png")] = bytes
                        continue
                    }
                    val lines = bytes.toString(Charsets.UTF_8).lines().filter { it.isNotEmpty() }
                    if (entry.name == "garage.csv") {
                        garage = readGarage(lines)
                        places = readPlaces(lines)
                    } else {
                        onDrive(drive(lines[0]), lines.drop(1).map(::point))
                        count++
                    }
                }
            }
        } catch (e: NotABackup) {
            throw e
        } catch (e: java.io.IOException) {
            throw NotABackup(BackupProblem.Damaged)
        } catch (e: RuntimeException) {
            throw NotABackup(BackupProblem.Damaged)
        }
        if (expected < 0) throw NotABackup(BackupProblem.NotCruise)
        if (count != expected) throw NotABackup(BackupProblem.Incomplete)
        return BackupExtras(garage, photos, places)
    }

    private fun garageTable(g: GarageData) = buildString {
        fun line(vararg f: Any?) {
            append(f.joinToString(",") { it?.toString() ?: "" }).append('\n')
        }
        g.vehicles.forEach { v ->
            line("V", id(v.id), enc(v.name), v.kind.name, v.fuel.name, v.odometerM, v.odometerAt, v.photoAt,
                v.parking?.lat, v.parking?.lon, v.parking?.at)
        }
        g.fills.forEach { line("F", id(it.id), id(it.vehicleId), it.at, it.odometerM, it.amount, it.paid, if (it.full) 1 else 0) }
        g.reminders.forEach {
            line("R", id(it.id), id(it.vehicleId), enc(it.title), it.dueDay, it.dueM, it.repeatMonths, it.repeatM, it.told)
        }
    }

    private fun readGarage(lines: List<String>): GarageData {
        val rows = lines.map { it.split(',') }.groupBy { it[0] }
        fun String.orNull() = ifEmpty { null }
        return GarageData(
            vehicles = rows["V"].orEmpty().map { f ->
                Vehicle(
                    id(f[1]), dec(f[2]), VehicleKind.of(f[3]), Fuel.valueOf(f[4]), f[5].toDouble(), f[6].toLong(), f[7].toLong(),
                    if (f[8].isEmpty()) null else Parking(f[8].toDouble(), f[9].toDouble(), f[10].toLong()),
                )
            },
            fills = rows["F"].orEmpty().map { f ->
                FillUp(id(f[1]), id(f[2]), f[3].toLong(), f[4].toDouble(), f[5].toDouble(), f[6].toDouble(), f[7] == "1")
            },
            reminders = rows["R"].orEmpty().map { f ->
                Reminder(
                    id(f[1]), id(f[2]), dec(f[3]), f[4].orNull()?.toLong(), f[5].orNull()?.toDouble(),
                    f[6].orNull()?.toInt(), f[7].orNull()?.toDouble(), f[8].toInt(),
                )
            },
        )
    }

    private fun placeTable(places: List<Place>) =
        places.joinToString("") { "P,${id(it.id)},${enc(it.name)},${it.lat},${it.lon}\n" }

    private fun readPlaces(lines: List<String>) = lines.map { it.split(',') }.filter { it[0] == "P" }
        .map { f -> Place(id(f[1]), dec(f[2]), f[3].toDouble(), f[4].toDouble()) }

    /** Ids become file names, so nothing but the letters, digits and dashes of a real one is let through. */
    private fun id(s: String): String {
        require(s.isNotEmpty() && s.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' })
        return s
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun dec(s: String): String = URLDecoder.decode(s, "UTF-8")

    private fun table(d: Drive, points: List<TrackPoint>) = buildString {
        append(d.startedAt).append(',').append(d.endedAt ?: "").append(',').append(d.activeMs).append(',')
        append(d.totals.movingMs).append(',').append(d.totals.distanceM).append(',').append(d.totals.maxSpeedMps).append(',')
        append(enc(d.customName ?: "")).append(',').append(d.vehicleId ?: "").append(',')
        append(enc(d.tag ?: "")).append('\n')
        points.forEach { p ->
            append(p.timeMs).append(',').append(p.lat).append(',').append(p.lon).append(',')
            append(p.altitudeM ?: "").append(',').append(p.speedMps ?: "").append(',').append(p.accuracyM).append(',')
            append(p.segment).append(',').append(if (p.used) 1 else 0).append('\n')
        }
    }

    private fun drive(line: String): Drive {
        val f = line.split(',')
        return Drive(
            id = 0,
            startedAt = f[0].toLong(),
            endedAt = f[1].ifEmpty { null }?.toLong(),
            saved = true,
            activeMs = f[2].toLong(),
            totals = Totals(movingMs = f[3].toLong(), distanceM = f[4].toDouble(), maxSpeedMps = f[5].toDouble()),
            customName = dec(f[6]).ifEmpty { null },
            vehicleId = f.getOrNull(7)?.ifEmpty { null }?.let(::id), // not in the first version
            tag = f.getOrNull(8)?.let(::dec)?.ifEmpty { null }, // nor the second
        )
    }

    private fun point(line: String): TrackPoint {
        val f = line.split(',')
        return TrackPoint(
            f[0].toLong(), f[1].toDouble(), f[2].toDouble(), f[3].ifEmpty { null }?.toDouble(),
            f[4].ifEmpty { null }?.toFloat(), f[5].toFloat(), f[6].toInt(), f[7] == "1",
        )
    }
}
