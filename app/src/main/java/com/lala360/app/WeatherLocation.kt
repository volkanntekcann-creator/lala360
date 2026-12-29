package com.lala360.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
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

private fun Location.toApproximateCoordinates() = ApproximateCoordinates(
    latitude = round(latitude * 100.0) / 100.0,
    longitude = round(longitude * 100.0) / 100.0
)
