package de.bauphoto.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import de.bauphoto.domain.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** "Hauptstr 12, München"; missing parts are left out; null if nothing is known. */
fun formatAddress(street: String?, number: String?, city: String?): String? {
    val s = street?.takeIf { it.isNotBlank() }?.trim()
    val n = number?.takeIf { it.isNotBlank() }?.trim()
    val c = city?.takeIf { it.isNotBlank() }?.trim()
    val streetPart = s?.let { if (n != null) "$it $n" else it }
    return listOfNotNull(streetPart, c).joinToString(", ").ifEmpty { null }
}

fun interface AddressSource {
    suspend fun lookup(p: GeoPoint): String?
}

/** Reverse geocoding via the platform Geocoder. Offline or on error: null. */
class AddressLookup(private val context: Context) : AddressSource {
    override suspend fun lookup(p: GeoPoint): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.GERMANY)
        val address: Address? = withTimeoutOrNull(8_000) {
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(p.lat, p.lon, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(list: MutableList<Address>) = cont.resume(list.firstOrNull())
                            override fun onError(errorMessage: String?) = cont.resume(null)
                        })
                    }
                } else {
                    withContext(Dispatchers.IO) {
                        @Suppress("DEPRECATION")
                        geocoder.getFromLocation(p.lat, p.lon, 1)?.firstOrNull()
                    }
                }
            } catch (_: Exception) {
                null
            }
        }
        return address?.let { formatAddress(it.thoroughfare, it.subThoroughfare, it.locality ?: it.subAdminArea) }
    }
}
