package app.cruise.drivelog

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GarageTest {
    private val today = LocalDate.of(2026, 12, 23)
    private val car = Vehicle("car-1", "Seltos", VehicleKind.Car, Fuel.Petrol, 12_000_000.0, 1000)
    private val bike = Vehicle("bike-1", "Bike, \"red\"", VehicleKind.Bike, Fuel.Petrol, 5_000_000.0, 1000, 77, Parking(12.9, 77.5, 9))

    private fun fill(n: Int, km: Double, litres: Double, paid: Double, full: Boolean = true) =
        FillUp("f$n", "car-1", n * 10_000L, km * 1000, litres, paid, full)

    private fun drive(at: Long, km: Double, vehicle: String?) =
        Drive(at, at, null, true, 1000, Totals(km * 1000, 1000, 10.0), vehicleId = vehicle)

    private fun reminder(day: LocalDate? = null, km: Double? = null, months: Int? = null, every: Double? = null) =
        Reminder("r1", "car-1", "Service", day?.toEpochDay(), km?.times(1000), months, every?.times(1000), 2)

    @Test fun odometerCountsOnlyThisVehicleSinceTheLastReading() {
        val drives = listOf(drive(500, 99.0, "car-1"), drive(2000, 10.0, "car-1"), drive(3000, 7.0, "bike-1"), drive(4000, 3.0, null))
        assertEquals(12_010_000.0, Garage.odometer(car, emptyList(), drives), 0.1)
        assertEquals(12_500_000.0, Garage.odometer(car, listOf(fill(1, 12_500.0, 30.0, 3000.0)), drives), 0.1)
    }

    @Test fun mileageRunsFromFullTankToFullTank() {
        val fills = listOf(fill(1, 12_000.0, 40.0, 4000.0), fill(2, 12_300.0, 10.0, 1000.0, full = false), fill(3, 12_600.0, 30.0, 3200.0))
        val e = Garage.economy(fills)!!
        assertEquals(15_000.0, e.metresPerUnit, 0.01) // 600 km on 40 litres; the first 40 are not counted
        assertEquals(7.0, e.costPerMetre * 1000, 0.001)
        assertEquals("15.0", Garage.perUnit(e, Units.Km))
        assertEquals(setOf("f3"), Garage.tanks(fills).keys)
        assertEquals(null, Garage.economy(fills.take(2)))
        assertEquals(null, Garage.economy(emptyList()))
    }

    @Test fun wrongReadingsAreCaught() {
        val fills = listOf(fill(1, 12_000.0, 40.0, 4000.0), fill(3, 12_600.0, 30.0, 3200.0))
        assertEquals(null, Garage.problem(12_300_000.0, 20_000, car, fills, Units.Km))
        assertTrue(Garage.problem(11_900_000.0, 20_000, car, fills, Units.Km)!!.contains("12,000 km"))
        assertTrue(Garage.problem(12_700_000.0, 20_000, car, fills, Units.Km)!!.contains("12,600 km"))
        assertEquals(null, Garage.problem(1.0, 1, car, emptyList(), Units.Km))
        assertEquals(null, Garage.problem(12_000_000.0, 2000, car, emptyList(), Units.Km))
        assertTrue(Garage.problem(1_200_000.0, 2000, car, emptyList(), Units.Km) != null)
    }

    @Test fun remindersWarnByDateOrDistance() {
        val odo = 12_000_000.0
        assertEquals(Stage.Later, Garage.status(reminder(today.plusDays(15)), odo, today).stage)
        assertEquals(Stage.Soon, Garage.status(reminder(today.plusDays(14)), odo, today).stage)
        assertEquals(Stage.Due, Garage.status(reminder(today), odo, today).stage)
        assertEquals(Stage.Soon, Garage.status(reminder(today.plusDays(200), 12_400.0), odo, today).stage)
        val late = Garage.status(reminder(today.plusDays(200), 11_900.0), odo, today)
        assertEquals(Stage.Due, late.stage)
        assertEquals("In 7 months or 100 km overdue", Garage.text(late, Units.Km))
        assertEquals("3 days overdue", Garage.text(Garage.status(reminder(today.minusDays(3)), odo, today), Units.Km))
    }

    @Test fun repeatingRemindersMoveOn() {
        assertEquals(null, Garage.next(reminder(today), 0.0, today))
        val early = Garage.next(reminder(LocalDate.of(2027, 1, 10), months = 12), 0.0, today)!!
        assertEquals(LocalDate.of(2028, 1, 10).toEpochDay(), early.dueDay)
        assertEquals(0, early.told)
        val service = Garage.next(reminder(LocalDate.of(2026, 11, 1), 12_000.0, 12, 10_000.0), 12_150_000.0, today)!!
        assertEquals(LocalDate.of(2027, 12, 23).toEpochDay(), service.dueDay)
        assertEquals(22_150_000.0, service.dueM!!, 0.1)
    }

    @Test fun mostUrgentReminderComesFirst() {
        val far = reminder(today.plusDays(90)).copy(id = "far")
        val near = reminder(km = 12_100.0).copy(id = "near")
        assertEquals(listOf("near", "far"), Garage.order(listOf(far, near), 12_000_000.0, today).map { it.id })
    }

    @Test fun typedNumbersAreUnderstood() {
        assertEquals(12480.0, Garage.number("12,480")!!, 0.0)
        assertEquals(124800.0, Garage.number("1,24,800")!!, 0.0)
        assertEquals(42.5, Garage.number(" 42.5 ")!!, 0.0)
        assertEquals(42.5, Garage.number("42,5")!!, 0.0)
        assertEquals(1234.5, Garage.number("1,234.5")!!, 0.0)
        listOf("", "abc", "-3", "NaN", "1.2.3").forEach { assertEquals(null, Garage.number(it)) }
    }

    @Test fun emptyEdgesOfAPictureAreFound() {
        val box = Garage.visible({ x, y -> if (x in 10..29 && y in 5..14) 255 else 3 }, 40, 30)!!
        assertEquals(listOf(10, 5, 30, 15), box.toList())
        assertEquals(null, Garage.visible({ _, _ -> 0 }, 4, 4))
        assertEquals(listOf(0, 0, 4, 4), Garage.visible({ _, _ -> 255 }, 4, 4)!!.toList())
    }

    @Test fun garageSurvivesABackup() {
        val g = GarageData(listOf(car, bike), listOf(fill(1, 12_000.0, 40.5, 4123.0, false)), listOf(reminder(today, 12_500.0, 6, 10_000.0), reminder(km = 1.0).copy(id = "r2", title = "Tyres, हिंदी")))
        val file = ByteArrayOutputStream().also { out ->
            Backup.write(out, listOf(drive(5, 2.0, "bike-1")), g, { if (it.photoAt > 0) byteArrayOf(1, 2, 3) else null }) { emptyList() }
        }.toByteArray()
        val drives = mutableListOf<Drive>()
        val back = Backup.read(ByteArrayInputStream(file)) { d, _ -> drives += d }
        assertEquals(g, back.garage)
        assertEquals(setOf("bike-1"), back.photos.keys)
        assertEquals("bike-1", drives.single().vehicleId)
    }

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> entries.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    @Test fun olderBackupsStillOpenAndOddNamesDoNot() {
        val drives = mutableListOf<Drive>()
        Backup.read(ByteArrayInputStream(zip("about.txt" to "cruise-backup 1 1\n", "drive_1.csv" to "5,9,1,1,2.0,3.0,Tea\n"))) { d, _ -> drives += d }
        assertEquals("Tea", drives.single().customName)
        assertEquals(null, drives.single().vehicleId)
        var refused = false
        try {
            Backup.read(ByteArrayInputStream(zip("about.txt" to "cruise-backup 2 0\n", "garage.csv" to "V,../x,A,Car,Petrol,1,1,0,,,\n"))) { _, _ -> }
        } catch (e: NotABackup) {
            refused = true
        }
        assertTrue(refused)
    }

    @Test fun aScooterSurvivesABackup() {
        val scooter = Vehicle("sc-1", "Activa", VehicleKind.Scooter, Fuel.Petrol, 800_000.0, 1000)
        val file = ByteArrayOutputStream().also { Backup.write(it, emptyList(), GarageData(listOf(scooter)), { null }) { emptyList() } }.toByteArray()
        assertEquals(listOf(scooter), Backup.read(ByteArrayInputStream(file)) { _, _ -> }.garage.vehicles)
    }

    @Test fun aKindFromANewerCruiseOpensAsACar() {
        assertEquals(VehicleKind.Car, VehicleKind.of("Tractor"))
        assertEquals(VehicleKind.Car, VehicleKind.of(null))
        assertEquals(VehicleKind.Scooter, VehicleKind.of("Scooter"))
        val back = Backup.read(ByteArrayInputStream(zip("about.txt" to "cruise-backup 3 0\n", "garage.csv" to "V,v1,A,Tractor,Petrol,1,1,0,,,\n"))) { _, _ -> }
        assertEquals(VehicleKind.Car, back.garage.vehicles.single().kind)
    }

    @Test fun fastagIsOfferedOnlyForFourWheelers() {
        assertTrue(Usual.Fastag in Usual.forKind(VehicleKind.Car))
        assertTrue(Usual.Fastag !in Usual.forKind(VehicleKind.Bike))
        assertTrue(Usual.Fastag !in Usual.forKind(VehicleKind.Scooter))
        assertEquals(Usual.entries.size - 1, Usual.forKind(VehicleKind.Scooter).size)
        assertTrue(VehicleKind.Bike.twoWheeler && VehicleKind.Scooter.twoWheeler && !VehicleKind.Car.twoWheeler)
    }
}
