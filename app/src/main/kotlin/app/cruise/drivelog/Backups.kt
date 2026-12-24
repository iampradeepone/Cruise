package app.cruise.drivelog

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.IOException
import java.security.KeyStore
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How backing up is set up on this phone, and how the last one went. */
data class BackupSetup(
    /** The folder backups go to, as Android's folder picker gave it. */
    val folder: Uri? = null,
    val nightly: Boolean = false,
    val hasPassword: Boolean = false,
    /** When the last backup finished and passed its check. */
    val lastAt: Long = 0,
    /** Why the last try failed, or null when it worked. */
    val lastProblem: String? = null,
) {
    val ready get() = folder != null && hasPassword
}

/** A backup in the folder: one this app made and checked. */
data class KeptBackup(val uri: Uri, val name: String, val madeAt: Long, val bytes: Long, val header: Vault.Header?)

/**
 * Locked backups in a folder the driver picks: made on request or each night while charging,
 * each read back and checked before the oldest is let go, three kept.
 *
 * The password is needed at night with nobody there to type it, so it is kept on the phone,
 * itself locked with a key that never leaves Android's key store.
 */
object Backups {
    const val KEEP = 3
    private const val PREFIX = "Cruise backup "
    private const val STORE = "backup"
    private const val ALIAS = "cruise-backup-password"
    private const val WORK = "nightly-backup"
    private const val CHANNEL = "backups"
    private const val HOUR = 2

    private var state: MutableStateFlow<BackupSetup>? = null

    fun setup(context: Context): StateFlow<BackupSetup> = state ?: synchronized(this) {
        state ?: MutableStateFlow(read(context)).also { state = it }
    }

    private fun store(context: Context) = context.applicationContext.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    private fun read(context: Context): BackupSetup {
        val s = store(context)
        return BackupSetup(
            folder = s.getString("folder", null)?.let(Uri::parse),
            nightly = s.getBoolean("nightly", false),
            hasPassword = s.contains("secret"),
            lastAt = s.getLong("lastAt", 0),
            lastProblem = s.getString("lastProblem", null),
        )
    }

    private fun changed(context: Context) {
        setup(context)
        state!!.value = read(context)
    }

    /** Keeps the folder Android's picker returned, with lasting permission to write to it. */
    fun setFolder(context: Context, tree: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val resolver = context.contentResolver
        // Let go of the folder used before, so the app does not keep rights it no longer needs.
        setup(context).value.folder?.takeIf { it != tree }?.let { old -> runCatching { resolver.releasePersistableUriPermission(old, flags) } }
        resolver.takePersistableUriPermission(tree, flags)
        store(context).edit { putString("folder", tree.toString()) }
        changed(context)
    }

    fun setNightly(context: Context, on: Boolean) {
        store(context).edit { putBoolean("nightly", on) }
        changed(context)
        schedule(context)
    }

    /** The folder's name as a person reads it, such as "Documents › Cruise". */
    fun folderName(tree: Uri): String {
        val id = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return tree.lastPathSegment.orEmpty()
        val path = id.substringAfter(':', id).trim('/')
        val volume = id.substringBefore(':', "")
        val parts = path.split('/').filter { it.isNotEmpty() }
        return when {
            parts.isNotEmpty() -> parts.joinToString(" › ")
            volume == "primary" -> "Phone storage"
            else -> volume.ifEmpty { id }
        }
    }

    /* ---------- The password, kept locked by the key store ---------- */

    private fun storeKey(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val maker = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        maker.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return maker.generateKey()
    }

    fun setPassword(context: Context, password: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, storeKey()) }
        val sealed = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        store(context).edit {
            putString("secret", Base64.encodeToString(sealed, Base64.NO_WRAP))
            putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
        }
        changed(context)
    }

    /** The saved password, or null when none is set or the key store has lost its key. */
    fun password(context: Context): CharArray? = runCatching {
        val s = store(context)
        val sealed = Base64.decode(s.getString("secret", null) ?: return null, Base64.NO_WRAP)
        val iv = Base64.decode(s.getString("iv", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, storeKey(), GCMParameterSpec(128, iv)) }
        cipher.doFinal(sealed).toString(Charsets.UTF_8).toCharArray()
    }.getOrNull()

    /* ---------- Making, checking and keeping ---------- */

    /**
     * Writes a backup into the folder, reads it back with the password and checks every drive is
     * there, then keeps the newest [KEEP]. A backup that fails its check is deleted, so it never
     * pushes out a good one. Returns how many drives it holds. Call away from the main thread.
     */
    fun make(context: Context): Int {
        val setup = setup(context).value
        val folder = setup.folder ?: throw IOException("no folder")
        val password = password(context) ?: throw IOException("no password")
        val resolver = context.contentResolver
        val db = DriveDb.get(context)
        try {
            val drives = db.drives()
            val garage = db.garage()
            val places = db.places()
            val now = System.currentTimeMillis()
            val dir = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            val file = DocumentsContract.createDocument(resolver, dir, "application/octet-stream", name(now))
                ?: throw IOException("create")
            try {
                (resolver.openOutputStream(file, "wt") ?: throw IOException("open")).use { out ->
                    Vault.write(out, password, Vault.Header(now, drives.size, garage.vehicles.size, places.size)) { inner ->
                        Backup.write(inner, drives, garage, { Photos.file(context, it.id).takeIf { f -> f.exists() }?.readBytes() }, places, db::points)
                    }
                }
                // The check: unlock it and read every drive, as a restore would.
                (resolver.openInputStream(file) ?: throw IOException("open")).use { input ->
                    var count = 0
                    Backup.read(Vault.open(input, password)) { _, _ -> count++ }
                    if (count != drives.size) throw NotABackup(BackupProblem.Incomplete)
                }
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, file) }
                throw e
            }
            kept(context).drop(KEEP).forEach { runCatching { DocumentsContract.deleteDocument(resolver, it.uri) } }
            store(context).edit { putLong("lastAt", now); remove("lastProblem") }
            Prefs.get(context).change { it.copy(lastBackup = now) }
            changed(context)
            return drives.size
        } catch (e: Exception) {
            store(context).edit { putString("lastProblem", Words(context).problem(e)) }
            changed(context)
            throw e
        } finally {
            password.fill(' ')
        }
    }

    /** The backups this app made in the folder, newest first. */
    fun kept(context: Context): List<KeptBackup> {
        val folder = setup(context).value.folder ?: return emptyList()
        val resolver = context.contentResolver
        return runCatching {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            val found = mutableListOf<KeptBackup>()
            resolver.query(
                children,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (!name.startsWith(PREFIX) || !name.endsWith(".${Vault.EXTENSION}")) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(folder, c.getString(0))
                    found += KeptBackup(uri, name, c.getLong(2), c.getLong(3), null)
                }
            }
            found.map { k ->
                k.copy(header = runCatching { resolver.openInputStream(k.uri)?.use { Vault.header(it) } }.getOrNull())
            }.sortedByDescending { it.header?.madeAt ?: it.madeAt }
        }.getOrDefault(emptyList())
    }

    /** "Cruise backup 2026-12-24 0204.cruise": sorts by time, and says what it is. */
    private fun name(at: Long) = PREFIX + Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm", Locale.US)) + "." + Vault.EXTENSION

    /* ---------- Nightly ---------- */

    /** Each night around 2 AM, only while charging and with enough battery. Off unless set up. */
    fun schedule(context: Context) {
        val manager = WorkManager.getInstance(context)
        val s = setup(context).value
        if (!s.nightly || !s.ready) {
            manager.cancelUniqueWork(WORK)
            return
        }
        val now = LocalDateTime.now()
        var first = now.toLocalDate().atTime(HOUR, 0)
        if (!first.isAfter(now)) first = first.plusDays(1)
        val nightly = PeriodicWorkRequest.Builder(Nightly::class.java, 24, TimeUnit.HOURS)
            .setInitialDelay(Duration.between(now, first).toMinutes(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiresCharging(true).setRequiresBatteryNotLow(true).build())
            .build()
        manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, nightly)
    }

    class Nightly(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            val context = applicationContext
            val s = setup(context).value
            if (!s.nightly || !s.ready) return Result.success()
            // Nothing new since the last good one: no need for another copy.
            val db = DriveDb.get(context)
            if (db.drives().isEmpty() && db.garage().vehicles.isEmpty()) return Result.success()
            return try {
                make(context)
                Result.success()
            } catch (e: Exception) {
                tell(context, Words(context).problem(e))
                Result.success()
            }
        }
    }

    /** A notification when a nightly backup failed, so the driver finds out before needing it. */
    private fun tell(context: Context, problem: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_backups), NotificationManager.IMPORTANCE_DEFAULT)
        )
        manager.notify(CHANNEL, 3, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_save)
            .setContentTitle(context.getString(R.string.backup_night_failed))
            .setContentText(problem)
            .setStyle(NotificationCompat.BigTextStyle().bigText(problem))
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, 3, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build())
    }
}
