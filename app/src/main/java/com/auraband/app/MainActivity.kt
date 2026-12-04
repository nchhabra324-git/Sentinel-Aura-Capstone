package com.auraband.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.auraband.app.ble.BlePermissions
import com.auraband.app.service.AuraService
import com.auraband.app.ui.AuraAppUi

class MainActivity : ComponentActivity() {

    /** Bumped whenever permissions may have changed, so the screens re-check them. */
    private var permissionTick by mutableIntStateOf(0)
    private var deniedOnce by mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            if (results.values.any { !it }) deniedOnce = true
            permissionTick++
            // As soon as Bluetooth is allowed, start protecting (and connect).
            startServiceIfAllowed(connect = true)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as AuraApp

        setContent {
            AuraAppUi(
                app = app,
                permissionTick = permissionTick,
                permissionsDeniedOnce = deniedOnce,
                onRequestPermission = { permissionLauncher.launch(it.permissions.toTypedArray()) },
                onOpenAppSettings = {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                    )
                },
            )
        }

        // Opening the app starts the background service and connects to the band.
        startServiceIfAllowed(connect = true)
    }

    override fun onResume() {
        super.onResume()
        // The user may have changed permissions in system settings. Do not force a reconnect here:
        // they may have pressed "Disconnect" on purpose.
        permissionTick++
        startServiceIfAllowed(connect = false)
    }

    /** The service may only be started from the foreground (here), and only once Bluetooth is allowed. */
    private fun startServiceIfAllowed(connect: Boolean) {
        if (BlePermissions.hasAll(this)) AuraService.start(this, connect)
    }
}
