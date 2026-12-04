package com.auraband.app.ble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/**
 * Which permissions BLE needs depends on the Android version:
 *  - Android 12+ (API 31+): BLUETOOTH_SCAN and BLUETOOTH_CONNECT ("Nearby devices")
 *  - Android 11 and older : ACCESS_FINE_LOCATION (and the phone's Location switch must be on)
 */
object BlePermissions {

    fun required(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasAll(context: Context): Boolean = required().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** On Android 11 and older, BLE scans return nothing while the Location switch is off. */
    fun locationSwitchNeededButOff(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return false
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
        return !LocationManagerCompat.isLocationEnabled(lm)
    }

    /** Short, plain-language explanation shown before we ask. */
    fun explanation(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "Aura Band talks to your phone over Bluetooth. Android calls this \"Nearby devices\": " +
                "it lets the app find the band and connect to it."
        } else {
            "Aura Band talks to your phone over Bluetooth. On this Android version, Bluetooth " +
                "scanning is part of the Location permission. The app does not track you here; " +
                "Android simply requires it to look for nearby Bluetooth devices."
        }
}
