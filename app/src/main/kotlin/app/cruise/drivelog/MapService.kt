package app.cruise.drivelog

import android.os.SystemClock
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Whether OpenFreeMap is answering. It is a free service with no promise of uptime. When it is down
 * the map is blank but everything Cruise draws (routes, places, the car) still shows, so all this
 * does is say why the map is empty.
 *
 * The check asks for the same small tile index the map itself loads first, from the same server,
 * so it tells OpenFreeMap nothing the map would not. It is made only while a map is on screen.
 */
object MapService {
    /** The tile index named in Cruise's map styles. */
    private const val INDEX = "https://tiles.openfreemap.org/planet"

    private val _down = MutableStateFlow(false)
    val down: StateFlow<Boolean> = _down.asStateFlow()

    @Volatile private var checkedAt = 0L

    /** Asks now and then: every few minutes while it works, every minute while it does not. */
    suspend fun check() {
        val now = SystemClock.elapsedRealtime()
        if (!due(now, checkedAt, _down.value)) return
        checkedAt = now
        _down.value = !answers()
    }

    /** Whether to ask again, [now] and [last] in milliseconds; never asked when [last] is 0. */
    fun due(now: Long, last: Long, down: Boolean): Boolean =
        last == 0L || now - last >= if (down) RETRY_MS else RECHECK_MS

    private suspend fun answers(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(INDEX).openConnection() as HttpURLConnection
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            try {
                c.responseCode in 200..299
            } finally {
                c.disconnect()
            }
        }.getOrDefault(false)
    }

    private const val RETRY_MS = 60_000L
    private const val RECHECK_MS = 10 * 60_000L
}
