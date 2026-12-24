package app.cruise.drivelog

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class OutFile(val name: String, val mime: String, val bytes: ByteArray)

object Share {
    private fun stamp(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm", Locale.US))

    fun gpx(d: Drive, points: List<TrackPoint>) =
        OutFile("cruise_${stamp(d.startedAt)}.gpx", "application/gpx+xml", Export.gpx(d.name, points).toByteArray())

    fun csv(d: Drive, points: List<TrackPoint>) =
        OutFile("cruise_${stamp(d.startedAt)}.csv", "text/csv", Export.csv(points).toByteArray())

    fun list(drives: List<Drive>) =
        OutFile("cruise_drives_${stamp(System.currentTimeMillis())}.csv", "text/csv", Export.list(drives).toByteArray())

    fun reportName() = "cruise_report_${stamp(System.currentTimeMillis())}.pdf"

    /** Opens Android's share sheet. Call [write] first, away from the main thread. */
    fun open(context: Context, files: List<File>) {
        val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }
        val mime = if (files.size == 1) mimeOf(files[0].name) else "*/*"
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
        }
        send.type = mime
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val clip = ClipData.newRawUri(null, uris[0])
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        send.clipData = clip
        context.startActivity(Intent.createChooser(send, null))
    }

    fun write(context: Context, files: List<OutFile>): List<File> {
        val folder = File(context.cacheDir, "exports")
        folder.deleteRecursively() // earlier exports hold routes, so they are not left lying about
        folder.mkdirs()
        return files.map { f -> File(folder, f.name).apply { writeBytes(f.bytes) } }
    }

    /** Puts the files in the phone's Downloads folder. */
    fun saveToDownloads(context: Context, files: List<OutFile>) {
        val resolver = context.contentResolver
        files.forEach { f ->
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                put(MediaStore.MediaColumns.MIME_TYPE, f.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Cruise")
            }) ?: throw IOException("Could not create ${f.name}")
            val out = resolver.openOutputStream(uri) ?: throw IOException("Could not write ${f.name}")
            out.use { it.write(f.bytes) }
        }
    }

    private fun mimeOf(name: String) = when (name.substringAfterLast('.')) {
        "gpx" -> "application/gpx+xml"
        "csv" -> "text/csv"
        "pdf" -> "application/pdf"
        else -> "image/png"
    }

    /** The poster to post: the route on the map, the kilometre stone and the figures. */
    suspend fun picture(context: Context, d: Drive, points: List<TrackPoint>, units: Units, withMap: Boolean): OutFile {
        val bitmap = Poster.draw(context, d, points, units, withMap)
        val out = java.io.ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return OutFile("cruise_${stamp(d.startedAt)}.png", "image/png", out.toByteArray())
    }
}
