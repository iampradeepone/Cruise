package app.cruise.drivelog

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Look { Phone, Light, Dark }

data class Options(
    val keepScreenOn: Boolean = true,
    val startSound: Boolean = true,
    val autoPause: Boolean = false,
    val showMap: Boolean = true,
    val units: Units = Units.Km,
    val look: Look = Look.Phone,
    val setupDone: Boolean = false,
    val lastBackup: Long = 0,
    /** The vehicle new drives are for. Null means the first one in the garage. */
    val vehicle: String? = null,
    val currency: String = homeCurrency(),
    /** What a report claims for each kilometre or mile, as typed. */
    val rate: String = "",
    /** The live map keeps north at the top instead of turning with the car. */
    val northUp: Boolean = false,
    /** What a report adds to its list of drives. */
    val reportMap: Boolean = true,
    val reportDays: Boolean = true,
    val reportFuel: Boolean = false,
    val reportSign: Boolean = false,
)

val Currencies = listOf("₹", "$", "€", "£")

/** Many phones in India are set to US English, so the time zone is asked first. */
private fun homeCurrency(): String {
    if (java.util.TimeZone.getDefault().id in listOf("Asia/Kolkata", "Asia/Calcutta")) return "₹"
    val symbol = runCatching { java.util.Currency.getInstance(java.util.Locale.getDefault()).symbol }.getOrDefault("$")
    return if (symbol in Currencies) symbol else "$"
}

class Prefs private constructor(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _now = MutableStateFlow(read())
    val now: StateFlow<Options> = _now

    fun change(edit: (Options) -> Options) {
        val s = edit(_now.value)
        store.edit()
            .putBoolean("keepScreenOn", s.keepScreenOn)
            .putBoolean("startSound", s.startSound)
            .putBoolean("autoPause", s.autoPause)
            .putBoolean("showMap", s.showMap)
            .putString("units", s.units.name)
            .putString("look", s.look.name)
            .putBoolean("setupDone", s.setupDone)
            .putLong("lastBackup", s.lastBackup)
            .putString("vehicle", s.vehicle)
            .putString("currency", s.currency)
            .putString("rate", s.rate)
            .putBoolean("northUp", s.northUp)
            .putBoolean("reportMap", s.reportMap)
            .putBoolean("reportDays", s.reportDays)
            .putBoolean("reportFuel", s.reportFuel)
            .putBoolean("reportSign", s.reportSign)
            .apply()
        _now.value = s
    }

    private fun read(): Options {
        val d = Options()
        return Options(
            keepScreenOn = store.getBoolean("keepScreenOn", d.keepScreenOn),
            startSound = store.getBoolean("startSound", d.startSound),
            autoPause = store.getBoolean("autoPause", d.autoPause),
            showMap = store.getBoolean("showMap", d.showMap),
            units = Units.entries.firstOrNull { it.name == store.getString("units", null) } ?: d.units,
            look = Look.entries.firstOrNull { it.name == store.getString("look", null) } ?: d.look,
            setupDone = store.getBoolean("setupDone", d.setupDone),
            lastBackup = store.getLong("lastBackup", d.lastBackup),
            vehicle = store.getString("vehicle", null),
            currency = store.getString("currency", null) ?: d.currency,
            rate = store.getString("rate", null) ?: d.rate,
            northUp = store.getBoolean("northUp", d.northUp),
            reportMap = store.getBoolean("reportMap", d.reportMap),
            reportDays = store.getBoolean("reportDays", d.reportDays),
            reportFuel = store.getBoolean("reportFuel", d.reportFuel),
            reportSign = store.getBoolean("reportSign", d.reportSign),
        )
    }

    companion object {
        @Volatile private var instance: Prefs? = null

        fun get(context: Context): Prefs = instance ?: synchronized(this) {
            instance ?: Prefs(context.applicationContext).also { instance = it }
        }
    }
}
