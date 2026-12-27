package app.cruise.drivelog

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultTest {
    private val header = Vault.Header(1_766_542_000_000, 41, 2, 3)

    /** A low work factor keeps the tests quick; the format is the same. */
    private fun lock(body: ByteArray, password: String = "long enough words") = ByteArrayOutputStream().also { out ->
        Vault.write(out, password.toCharArray(), header, work = 1_000) { it.write(body); it.close() }
    }.toByteArray()

    @Test fun opensWithItsPassword() {
        val body = ByteArray(100_000) { (it % 251).toByte() }
        val file = lock(body)
        assertEquals(header, Vault.header(ByteArrayInputStream(file)))
        assertTrue(body.contentEquals(Vault.open(ByteArrayInputStream(file), "long enough words".toCharArray()).readBytes()))
    }

    @Test fun theBackupIsNotReadableInTheFile() {
        val body = "drive_1.csv 5,9,1,1,2.0,3.0,Tea".toByteArray()
        val file = lock(body)
        assertFalse(String(file, Charsets.ISO_8859_1).contains("drive_1.csv"))
    }

    @Test fun aWrongPasswordSaysSo() {
        val file = lock("x".toByteArray())
        assertThrows(WrongPassword::class.java) { Vault.open(ByteArrayInputStream(file), "long enough wordz".toCharArray()) }
    }

    @Test fun aChangedHeaderFailsTheCheck() {
        val file = lock("x".toByteArray())
        // The drive count, written as ASCII after the mark: change 41 to 51.
        val at = String(file, Charsets.ISO_8859_1).indexOf(",41,")
        file[at + 1] = '5'.code.toByte()
        assertEquals(51, Vault.header(ByteArrayInputStream(file)).drives)
        assertThrows(WrongPassword::class.java) { Vault.open(ByteArrayInputStream(file), "long enough words".toCharArray()) }
    }

    @Test fun aCutFileIsNotOpened() {
        val file = lock(ByteArray(5_000) { 7 })
        assertThrows(WrongPassword::class.java) { Vault.open(ByteArrayInputStream(file.copyOf(file.size - 40)), "long enough words".toCharArray()) }
        val problem = assertThrows(NotABackup::class.java) { Vault.header(ByteArrayInputStream(file.copyOf(20))) }
        assertEquals(BackupProblem.NotCruise, problem.problem)
    }

    @Test fun otherFilesAreNotBackups() {
        for (other in listOf("PK\u0003\u0004 an old zip backup", "<?xml version=\"1.0\"?><gpx>", "")) {
            val problem = assertThrows(NotABackup::class.java) { Vault.header(ByteArrayInputStream(other.toByteArray())) }
            assertEquals(BackupProblem.NotCruise, problem.problem)
        }
    }

    @Test fun aNewerFormatAsksForAnUpdate() {
        val file = lock("x".toByteArray())
        file["CRUISE-BACKUP".length] = 9
        assertEquals(BackupProblem.Newer, assertThrows(NotABackup::class.java) { Vault.header(ByteArrayInputStream(file)) }.problem)
    }

    @Test fun aWholeBackupGoesThroughLocked() {
        val drives = listOf(Drive(1, 1000, 61_000, saved = true, activeMs = 60_000, totals = Totals(2000.0, 60_000, 20.0)))
        val file = lock(ByteArrayOutputStream().also { Backup.write(it, drives) { emptyList() } }.toByteArray())
        val back = mutableListOf<Drive>()
        Backup.read(Vault.open(ByteArrayInputStream(file), "long enough words".toCharArray())) { d, _ -> back += d }
        assertEquals(1, back.size)
        assertEquals(1000L, back[0].startedAt)
    }

    @Test fun strength() {
        assertEquals(0, Vault.strength("short"))
        assertEquals(1, Vault.strength("mangoesx"))
        assertEquals(2, Vault.strength("mangoriveted"))
        assertEquals(4, Vault.strength("tea at the hill fort 9"))
    }

    /** Long and mixed, but among the first passwords anyone tries: weak, though still allowed. */
    @Test fun commonPasswordsAreWeak() {
        listOf(
            "password2468", "Password2468!", "P@ssw0rd2024", "qwerty123456", "iloveyou2025", "mypassword1",
            "12345678", "abcdefghijkl", "987654321", "aaaaaaaaaa", "abababab", "11111111", "Cruise@2026",
        ).forEach { assertEquals(it, 1, Vault.strength(it)) }
    }

    @Test fun ordinaryWordsAreNotMistakenForCommonOnes() {
        assertEquals(4, Vault.strength("Passing Monsoon Clouds 7"))
        assertEquals(3, Vault.strength("mango river 42"))
    }
}
