package com.auraband.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Finds the phone's position using Google's Fused Location Provider (GPS + Wi-Fi + mobile network).
 *
 * Strategy from the project brief:
 *   1. Ask for a fresh high-accuracy fix, but give up after ~10 seconds.
 *   2. If that fails, use the last position Android remembers.
 *   3. If there is nothing at all, return null (the caller sends the SMS without a link).
 */
@SuppressLint("MissingPermission") // hasPermission() is checked before every request
class LocationHelper(context: Context) {

    private val appContext = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(appContext)

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    suspend fun getBestLocation(timeoutMs: Long = 10_000): Location? {
        if (!hasPermission()) return null
        return getFreshLocation(timeoutMs) ?: getLastLocation()
    }

    private suspend fun getFreshLocation(timeoutMs: Long): Location? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine<Location?> { cont ->
            val cancelSource = CancellationTokenSource()
            cont.invokeOnCancellation { cancelSource.cancel() } // also runs when the timeout hits
            try {
                client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancelSource.token)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            } catch (e: SecurityException) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private suspend fun getLastLocation(): Location? = suspendCancellableCoroutine { cont ->
        try {
            client.lastLocation
                .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        } catch (e: SecurityException) {
            if (cont.isActive) cont.resume(null)
        }
    }
}
