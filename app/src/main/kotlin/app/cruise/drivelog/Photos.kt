package app.cruise.drivelog

import android.content.Context
import java.io.File

/**
 * Where pictures of vehicles were kept, when Cruise could show them. They are still carried in and
 * out of backups so that nothing is lost, and removed with their vehicle.
 */
object Photos {
    fun file(context: Context, vehicleId: String): File =
        File(File(context.filesDir, "garage").apply { mkdirs() }, "$vehicleId.png")
}
