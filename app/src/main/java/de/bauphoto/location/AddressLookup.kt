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

/** A place found for a typed address; [label] is the cleaned-up address. */
data class Place(val point: GeoPoint, val label: String?)

/** Geocoding via the platform Geocoder (needs internet). Offline or on error: null. */
class AddressLookup(private val context: Context) : AddressSource {
    override suspend fun lookup(p: GeoPoint): String? =
        first(
            { g, l -> g.getFromLocation(p.lat, p.lon, 1, l) },
            { g -> @Suppress("DEPRECATION") g.getFromLocation(p.lat, p.lon, 1) },
        )?.label()

    /** Address text → position, e.g. "Hauptstr 5, Bochum". */
    suspend fun find(query: String): Place? =
        first(
            { g, l -> g.getFromLocationName(query, 1, l) },
            { g -> @Suppress("DEPRECATION") g.getFromLocationName(query, 1) },
        )?.takeIf { it.hasLatitude() && it.hasLongitude() }
            ?.let { Place(GeoPoint(it.latitude, it.longitude), it.label()) }

    private fun Address.label() = formatAddress(thoroughfare, subThoroughfare, locality ?: subAdminArea)

    private suspend fun first(
        async33: (Geocoder, Geocoder.GeocodeListener) -> Unit,
        legacy: (Geocoder) -> List<Address>?,
    ): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.GERMANY)
        return withTimeoutOrNull(8_000) {
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    suspendCancellableCoroutine { cont ->
                        async33(geocoder, object : Geocoder.GeocodeListener {
                            override fun onGeocode(list: MutableList<Address>) = cont.resume(list.firstOrNull())
                            override fun onError(errorMessage: String?) = cont.resume(null)
                        })
                    }
                } else {
                    withContext(Dispatchers.IO) { legacy(geocoder)?.firstOrNull() }
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
