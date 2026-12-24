package app.cruise.drivelog

import android.location.Location
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/**
 * Where the phone is, only while the home screen is open. It also wakes the GPS up, so a drive
 * starts with a good position.
 */
@Composable
fun rememberLocation(): Location? {
    val context = LocalContext.current
    var here by remember { mutableStateOf<Location?>(null) }
    LifecycleResumeEffect(Unit) {
        val client = LocationServices.getFusedLocationProviderClient(context)
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { here = it }
            }
        }
        if (RecordingService.canUseLocation(context)) try {
            client.lastLocation.addOnSuccessListener { l: Location? -> if (here == null && l != null) here = l }
            client.requestLocationUpdates(
                LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000).build(), callback, Looper.getMainLooper(),
            )
        } catch (e: SecurityException) {
            here = null
        }
        onPauseOrDispose { client.removeLocationUpdates(callback) }
    }
    return here
}
