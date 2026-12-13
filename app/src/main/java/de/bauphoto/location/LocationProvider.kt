package de.bauphoto.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import de.bauphoto.domain.GeoPoint
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

data class Fix(val point: GeoPoint, val accuracyM: Float)

class LocationProvider(private val context: Context) {
    private val client = LocationServices.getFusedLocationProviderClient(context)

    /** False when location is switched off system-wide (then no app gets a fix). */
    fun isEnabled(): Boolean =
        LocationManagerCompat.isLocationEnabled(context.getSystemService(Context.LOCATION_SERVICE) as LocationManager)

    /** Fresh high-accuracy fix; on timeout the last known location; null without permission or location. */
    @SuppressLint("MissingPermission") // callers request ACCESS_FINE_LOCATION first; SecurityException handled below
    suspend fun currentFix(timeoutMs: Long = 10_000): Fix? = try {
        val cts = CancellationTokenSource()
        val loc = withTimeoutOrNull(timeoutMs) {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
        }.also { if (it == null) cts.cancel() } ?: client.lastLocation.await()
        loc?.let { Fix(GeoPoint(it.latitude, it.longitude), it.accuracy) }
    } catch (_: SecurityException) {
        null
    } catch (_: Exception) {
        null
    }
}
