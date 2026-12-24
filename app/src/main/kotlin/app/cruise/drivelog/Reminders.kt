package app.cruise.drivelog

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Looks at the reminders once a day, and after each drive. Android may run it some hours late. */
object Reminders {
    private const val CHANNEL = "reminders"
    private const val HOUR = 9

    fun schedule(context: Context) {
        val now = LocalDateTime.now()
        var first = now.toLocalDate().atTime(HOUR, 0)
        if (!first.isAfter(now)) first = first.plusDays(1)
        val daily = PeriodicWorkRequest.Builder(Daily::class.java, 24, TimeUnit.HOURS)
            .setInitialDelay(Duration.between(now, first).toMinutes(), TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("reminders", ExistingPeriodicWorkPolicy.KEEP, daily)
    }

    /** Tells the driver once when something is coming up, and once when it is due. */
    fun check(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val db = DriveDb.get(context)
        val garage = db.garage()
        if (garage.reminders.isEmpty()) return
        val drives = db.drives()
        val units = Prefs.get(context).now.value.units
        val today = LocalDate.now()
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT)
        )
        garage.vehicles.forEach { v ->
            val odometer = Garage.odometer(v, garage.fills, drives)
            garage.reminders.filter { it.vehicleId == v.id }.forEach { r ->
                val status = Garage.status(r, odometer, today)
                if (status.stage.ordinal > r.told) {
                    manager.notify(r.id, 2, NotificationCompat.Builder(context, CHANNEL)
                        .setSmallIcon(R.drawable.ic_wrench)
                        .setContentTitle(context.getString(R.string.notify_reminder, r.title, v.name))
                        .setContentText(Garage.text(status, units))
                        .setAutoCancel(true)
                        .setContentIntent(
                            PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                        )
                        .build())
                    db.save(r.copy(told = status.stage.ordinal))
                }
            }
        }
    }

    class Daily(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            check(applicationContext)
            return Result.success()
        }
    }
}
