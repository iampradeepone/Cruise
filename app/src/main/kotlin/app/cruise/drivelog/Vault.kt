package app.cruise.drivelog

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** The password does not open this backup, or the file was changed after it was made. */
class WrongPassword : Exception("password")

/**
 * A `.cruise` file: a backup locked with a password.
 *
 * It starts with a mark, then a short plain header that says when it was made and what it holds,
 * so it can be shown before it is unlocked. Then the salt, the key's work factor and the nonce,
 * then the backup itself (the zip of [Backup]) sealed with AES-256-GCM under a key made from the
 * password with PBKDF2. Everything before the sealed part is checked with it, so a changed header
 * fails like a wrong password.
 */
object Vault {
    const val EXTENSION = "cruise"
    private val MARK = "CRUISE-BACKUP".toByteArray(Charsets.US_ASCII)
    private const val FORMAT = 1

    /** About a third of a second on a recent phone, per try. */
    const val WORK = 210_000
    private const val SALT = 16
    private const val NONCE = 12

    /** What a backup holds, readable without its password. */
    data class Header(val madeAt: Long, val drives: Int, val vehicles: Int, val places: Int)

    /** Writes a locked backup: [body] writes the backup into the stream it is given. */
    fun write(out: OutputStream, password: CharArray, header: Header, work: Int = WORK, body: (OutputStream) -> Unit) {
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val nonce = ByteArray(NONCE).also(random::nextBytes)
        val head = java.io.ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).run {
                write(MARK)
                writeByte(FORMAT)
                val about = "${header.madeAt},${header.drives},${header.vehicles},${header.places}".toByteArray(Charsets.US_ASCII)
                writeShort(about.size)
                write(about)
                write(salt)
                writeInt(work)
                write(nonce)
            }
        }.toByteArray()
        out.write(head)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, work), GCMParameterSpec(128, nonce))
        cipher.updateAAD(head)
        // The body may close what it writes to (a zip does); the seal is finished here either way.
        val sealed = CipherOutputStream(object : FilterOutputStream(out) {
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun close() = flush()
        }, cipher)
        body(object : FilterOutputStream(sealed) {
            override fun write(b: ByteArray, off: Int, len: Int) = sealed.write(b, off, len)
            override fun close() = flush()
        })
        sealed.close()
        out.flush()
    }

    /** The header alone. Throws [NotABackup] when the file is not a `.cruise` backup. */
    fun header(input: InputStream): Header = readHead(DataInputStream(input)).header

    /**
     * Unlocks a backup and returns what [Backup.read] reads. Throws [NotABackup] when it is not a
     * `.cruise` file, and [WrongPassword] when the password does not open it.
     */
    fun open(input: InputStream, password: CharArray): InputStream {
        val data = DataInputStream(input)
        val head = readHead(data)
        val sealed = data.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, head.salt, head.work), GCMParameterSpec(128, head.nonce))
        cipher.updateAAD(head.raw)
        return try {
            ByteArrayInputStream(cipher.doFinal(sealed))
        } catch (e: AEADBadTagException) {
            throw WrongPassword()
        }
    }

    private class Head(val header: Header, val salt: ByteArray, val work: Int, val nonce: ByteArray, val raw: ByteArray)

    private fun readHead(data: DataInputStream): Head = try {
        val raw = java.io.ByteArrayOutputStream()
        fun take(n: Int) = ByteArray(n).also { data.readFully(it); raw.write(it) }
        if (!take(MARK.size).contentEquals(MARK)) throw NotABackup(BackupProblem.NotCruise)
        val format = take(1)[0].toInt()
        if (format > FORMAT) throw NotABackup(BackupProblem.Newer)
        if (format < 1) throw NotABackup(BackupProblem.Damaged)
        val length = take(2).let { ((it[0].toInt() and 0xFF) shl 8) or (it[1].toInt() and 0xFF) }
        if (length > 200) throw NotABackup(BackupProblem.Damaged)
        val f = take(length).toString(Charsets.US_ASCII).split(',')
        val header = Header(f[0].toLong(), f[1].toInt(), f[2].toInt(), f[3].toInt())
        val salt = take(SALT)
        val work = take(4).fold(0) { a, b -> (a shl 8) or (b.toInt() and 0xFF) }
        if (work !in 1_000..10_000_000) throw NotABackup(BackupProblem.Damaged)
        val nonce = take(NONCE)
        Head(header, salt, work, nonce, raw.toByteArray())
    } catch (e: EOFException) {
        throw NotABackup(BackupProblem.NotCruise)
    } catch (e: NumberFormatException) {
        throw NotABackup(BackupProblem.Damaged)
    } catch (e: IndexOutOfBoundsException) {
        throw NotABackup(BackupProblem.Damaged)
    }

    private fun key(password: CharArray, salt: ByteArray, work: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, work, 256)
        return try {
            SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * How strong a password looks, from 0 to 4: length counts most, then a mix of kinds. One that is
     * among the first anyone would try is weak however long it is, but may still be used.
     */
    fun strength(password: String): Int {
        if (password.length < MIN_LENGTH) return 0
        if (guessable(password)) return 1
        val kinds = listOf(
            password.any { it.isLowerCase() }, password.any { it.isUpperCase() },
            password.any { it.isDigit() }, password.any { !it.isLetterOrDigit() },
        ).count { it }
        var score = 1
        if (password.length >= 12) score++
        if (password.length >= 16) score++
        if (kinds >= 3 || (kinds >= 2 && password.length >= 12)) score++
        return score.coerceAtMost(4)
    }

    const val MIN_LENGTH = 8

    /**
     * A common word or keyboard run, perhaps with digits or symbols around it and letters swapped
     * for look-alikes ("P@ssw0rd123!"), or one character repeated, or a run such as "12345678".
     */
    internal fun guessable(password: String): Boolean {
        val p = password.lowercase()
        if (p.toSet().size <= 2 || run(p)) return true
        val core = p.trim { !it.isLetter() }.map { LOOKALIKE[it] ?: it }.joinToString("").filter { it.isLetter() }
        if (core.length <= 3 || run(core)) return true
        return COMMON.any { it in core && core.length - it.length <= 3 }
    }

    /** Each character one after the one before, up or down: "abcdef", "987654". */
    private fun run(s: String) = s.length >= 4 && s.zipWithNext { a, b -> b - a }.toSet().let { it == setOf(1) || it == setOf(-1) }

    private val LOOKALIKE = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '@' to 'a', '$' to 's', '!' to 'i')

    private val COMMON = listOf(
        "password", "passwort", "qwerty", "qwertz", "azerty", "asdfgh", "zxcvbn", "iloveyou", "welcome", "letmein",
        "admin", "login", "secret", "master", "monkey", "dragon", "sunshine", "princess", "football", "baseball",
        "cricket", "superman", "batman", "trustno", "whatever", "freedom", "shadow", "michael", "charlie", "india",
        "cruise", "backup", "changeme", "default", "computer", "internet", "android", "google", "samsung",
    )
}
