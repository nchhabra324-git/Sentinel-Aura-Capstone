package com.auraband.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.auraband.app.ble.BlePermissions

/** One permission the app needs, with a plain-language reason shown BEFORE we ask. */
data class AppPermission(
    val title: String,
    val why: String,
    val permissions: List<String>,
    /** Which of [permissions] must be granted for this item to count as "done". */
    val mustHave: List<String> = permissions,
    /** Android only lets us ask for this AFTER this other permission was granted. */
    val after: String? = null,
    /** Extra hint shown with the Allow button. */
    val hint: String? = null,
)

object AppPermissions {

    fun all(): List<AppPermission> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(
                AppPermission(
                    title = "Nearby devices (Bluetooth)",
                    why = "Lets the app find your Aura Band and stay connected to it.",
                    permissions = BlePermissions.required().toList(),
                )
            )
        }
        add(
            AppPermission(
                title = "Location",
                why = "When an alert happens, the app reads your GPS position so your contacts get a Google Maps link." +
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) " On this Android version it is also needed to scan for Bluetooth devices." else "",
                permissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                mustHave = listOf(Manifest.permission.ACCESS_FINE_LOCATION),
                hint = "Choose \"Precise\" and \"While using the app\".",
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(
                AppPermission(
                    title = "Location all the time",
                    why = "Your phone will be locked in a pocket when help is needed. This lets the app read your position then too.",
                    permissions = listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                    after = Manifest.permission.ACCESS_FINE_LOCATION,
                    hint = "Android opens a settings page: choose \"Allow all the time\".",
                )
            )
        }
        add(
            AppPermission(
                title = "Send SMS",
                why = "The app sends the alert SMS by itself, without you tapping anything. " +
                    "Messages go only to your emergency contacts.",
                permissions = listOf(Manifest.permission.SEND_SMS),
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(
                AppPermission(
                    title = "Notifications",
                    why = "Shows the \"Cancel\" notification when the band detects a fall, and keeps the app running in the background.",
                    permissions = listOf(Manifest.permission.POST_NOTIFICATIONS),
                )
            )
        }
    }

    private fun has(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun isGranted(context: Context, p: AppPermission): Boolean = p.mustHave.all { has(context, it) }

    /** Everything still to be allowed. "Location all the time" only shows up once plain Location is granted. */
    fun missing(context: Context): List<AppPermission> =
        all().filter { p -> !isGranted(context, p) && (p.after == null || has(context, p.after)) }

    fun allGranted(context: Context): Boolean = all().all { isGranted(context, it) }
}
