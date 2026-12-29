package com.lala360.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import java.util.Locale
import kotlin.math.round

internal data class ApproximateCoordinates(
    val latitude: Double,
    val longitude: Double
)

internal suspend fun getApproximateCoordinates(context: Context): ApproximateCoordinates? {
    if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        return null
    }

    return withTimeoutOrNull(12_000L) {
        suspendCancellableCoroutine<ApproximateCoordinates?> { continuation ->
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (manager == null) {
                continuation.resume(null)
                return@suspendCancellableCoroutine
            }

            val provider = LocationManager.NETWORK_PROVIDER
            val providerEnabled = try {
                manager.isProviderEnabled(provider)
            } catch (_: Exception) {
                false
            }
            if (!providerEnabled) {
                continuation.resume(null)
                return@suspendCancellableCoroutine
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val cancellation = CancellationSignal()
                continuation.invokeOnCancellation { cancellation.cancel() }
                try {
                    manager.getCurrentLocation(provider, cancellation, context.mainExecutor) { location ->
                        if (continuation.isActive) {
                            continuation.resume(location?.toApproximateCoordinates())
                        }
                    }
                } catch (_: SecurityException) {
                    if (continuation.isActive) continuation.resume(null)
                } catch (_: RuntimeException) {
                    if (continuation.isActive) continuation.resume(null)
                }
            } else {
                val lastKnown = try {
                    manager.getLastKnownLocation(provider)
                } catch (_: SecurityException) {
                    null
                }
                val ageMillis = lastKnown?.let { System.currentTimeMillis() - it.time }
                if (lastKnown != null && ageMillis != null && ageMillis in 0..900_000L) {
                    continuation.resume(lastKnown.toApproximateCoordinates())
                } else {
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            manager.removeUpdates(this)
                            if (continuation.isActive) {
                                continuation.resume(location.toApproximateCoordinates())
                            }
                        }

                        override fun onProviderEnabled(providerName: String) = Unit
                        override fun onProviderDisabled(providerName: String) = Unit
                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(providerName: String?, status: Int, extras: Bundle?) = Unit
                    }
                    continuation.invokeOnCancellation { manager.removeUpdates(listener) }
                    try {
                        manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                    } catch (_: SecurityException) {
                        if (continuation.isActive) continuation.resume(null)
                    } catch (_: RuntimeException) {
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
            }
        }
    }
}

internal suspend fun getApproximateCity(
    context: Context,
    coordinates: ApproximateCoordinates
): String? = withTimeoutOrNull(8_000L) {
    if (!Geocoder.isPresent()) return@withTimeoutOrNull null
    val geocoder = Geocoder(context, Locale("tr", "TR"))
    if (Build.VERSION.SDK_INT >= 33) {
        suspendCancellableCoroutine<String?> { continuation ->
            try {
                geocoder.getFromLocation(
                    coordinates.latitude,
                    coordinates.longitude,
                    3,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (continuation.isActive) continuation.resume(resolveCity(addresses))
                        }

                        override fun onError(errorMessage: String?) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }
                )
            } catch (_: Exception) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
    } else {
        withContext(Dispatchers.IO) {
            try {
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(
                    coordinates.latitude,
                    coordinates.longitude,
                    3
                )
                resolveCity(addresses.orEmpty())
            } catch (_: Exception) {
                null
            }
        }
    }
}

private fun resolveCity(addresses: List<Address>): String? {
    val address = addresses.firstOrNull {
        !it.adminArea.isNullOrBlank() || !it.locality.isNullOrBlank()
    } ?: return null
    val adminArea = address.adminArea?.trim()?.takeIf {
        it.isNotEmpty() && !it.equals("Türkiye", ignoreCase = true) &&
            !it.equals("Turkey", ignoreCase = true)
    }
    val locality = address.locality?.trim()?.takeIf { it.isNotEmpty() }
    val subAdminArea = address.subAdminArea?.trim()?.takeIf { it.isNotEmpty() }
    return if (address.countryCode.equals("TR", ignoreCase = true)) {
        adminArea ?: locality ?: subAdminArea
    } else {
        locality ?: subAdminArea ?: adminArea
    }
}

private fun Location.toApproximateCoordinates() = ApproximateCoordinates(
    latitude = round(latitude * 100.0) / 100.0,
    longitude = round(longitude * 100.0) / 100.0
)
