package io.github.trietphm.geostamp

import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Location from the platform [LocationManager] (GPS plus network), with no Google Play services,
 * so the app works on de-Googled phones and qualifies for F-Droid.
 */
class LocationTracker(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(LocationManager::class.java)

    /** Live fixes, best one first. Caller must hold a location permission before collecting. */
    @SuppressLint("MissingPermission")
    fun locations(): Flow<Location> = callbackFlow {
        var best: Location? = null
        fun offer(candidate: Location) {
            if (isBetter(candidate, best)) {
                best = candidate
                trySend(candidate)
            }
        }

        // All four methods are overridden on purpose: on Android 10 they have no default
        // implementation, and a missing one crashes when the provider is toggled.
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = offer(location)
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }

        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { it in manager.allProviders }
        for (provider in providers) {
            try {
                // Show the last known position right away while waiting for a fresh fix.
                manager.getLastKnownLocation(provider)?.let { offer(it) }
                manager.requestLocationUpdates(provider, 2_000L, 0f, listener, Looper.getMainLooper())
            } catch (e: SecurityException) {
                // Only coarse permission on an older Android: GPS is not allowed, keep the others.
            } catch (e: IllegalArgumentException) {
                // Provider vanished between the check and the request.
            }
        }
        awaitClose { manager.removeUpdates(listener) }
    }

    /** Reverse geocodes a fix into a one-line street address, or null if offline or unavailable. */
    suspend fun lookupAddress(location: Location): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(appContext, Locale.getDefault())
        return try {
            val results: List<Address> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(location.latitude, location.longitude, 1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) cont.resume(addresses)
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(emptyList())
                            }
                        })
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(location.latitude, location.longitude, 1).orEmpty()
                }
            }
            results.firstOrNull()?.getAddressLine(0)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Keeps a rough network fix from replacing a precise GPS fix. A fix wins if it is from the same
     * provider, noticeably more accurate, or the current one is getting stale.
     */
    private fun isBetter(candidate: Location, current: Location?): Boolean {
        if (current == null) return true
        val ageMs = (candidate.elapsedRealtimeNanos - current.elapsedRealtimeNanos) / 1_000_000
        if (ageMs > 15_000) return true
        if (ageMs < -15_000) return false
        if (candidate.provider == current.provider) return ageMs >= 0
        val candidateAccuracy = if (candidate.hasAccuracy()) candidate.accuracy else Float.MAX_VALUE
        val currentAccuracy = if (current.hasAccuracy()) current.accuracy else Float.MAX_VALUE
        return candidateAccuracy < currentAccuracy
    }
}
