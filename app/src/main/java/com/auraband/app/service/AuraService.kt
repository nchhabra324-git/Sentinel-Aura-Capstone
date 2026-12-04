package com.auraband.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.auraband.app.AuraApp
import com.auraband.app.alert.AlertNotifier
import com.auraband.app.ble.BandStatus
import com.auraband.app.ble.BlePermissions
import com.auraband.app.ble.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The foreground service. Its job is to keep the app process ALIVE while the phone is locked or the
 * app is closed, so the Bluetooth connection, GPS and SMS keep working.
 *
 * The real work is done by objects owned by AuraApp (BleManager, AlertCoordinator ...). The service:
 *   - shows the permanent "Aura Band is protecting you" notification (Android requires it),
 *   - starts / keeps the Bluetooth connection (auto-reconnect lives in BleManager),
 *   - shows "Band disconnected" if the band stays away for more than a minute.
 */
class AuraService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var disconnectedSinceMs: Long? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as AuraApp

        if (!started) {
            if (!BlePermissions.hasAll(this) || !enterForeground(app)) {
                stopSelf()
                return START_NOT_STICKY
            }
            started = true
            observeAndUpdateNotification(app)
            watchDisconnection(app)
        }

        // A null intent means Android restarted us after killing us: always reconnect then.
        if (intent == null || intent.getBooleanExtra(EXTRA_CONNECT, true)) app.bleManager.connect()
        return START_STICKY
    }

    /** Becomes a foreground service. The "type" must match the permissions we really hold (Android 14+). */
    private fun enterForeground(app: AuraApp): Boolean {
        val notification = app.notifier.buildServiceNotification("Starting...")
        var type = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (app.locationHelper.hasPermission()) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        return try {
            ServiceCompat.startForeground(this, AlertNotifier.ID_SERVICE, notification, type)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not start as a foreground service", e)
            false
        }
    }

    /** Keeps the permanent notification's text in step with the connection and alert state. */
    private fun observeAndUpdateNotification(app: AuraApp) {
        scope.launch {
            combine(
                app.bleManager.connection,
                app.bleManager.status,
                app.bleManager.wantConnected,
                app.coordinator.state,
            ) { connection, status, want, episode ->
                val alert = episode?.active == true
                val text = when {
                    alert -> episode?.status ?: "Alert in progress"
                    connection == ConnectionState.CONNECTED -> when (status) {
                        BandStatus.Idle -> "Band connected - all OK"
                        is BandStatus.Pending -> "Band: ${BandStatus.sourceText(status.source)}"
                        is BandStatus.Alert -> "Band: ${BandStatus.sourceText(status.source)}"
                        else -> "Band connected"
                    }
                    !want -> "Not connected - open the app to connect"
                    connection == ConnectionState.CONNECTING -> "Connecting to your band..."
                    else -> "Looking for your band..."
                }
                text to alert
            }.collect { (text, alert) -> app.notifier.updateService(text, alert) }
        }
    }

    /** "Band disconnected" notification if we want to be connected but have not been for over a minute. */
    private fun watchDisconnection(app: AuraApp) {
        var ticker: Job? = null
        scope.launch {
            combine(app.bleManager.connection, app.bleManager.wantConnected) { c, want -> c to want }
                .collect { (connection, want) ->
                    if (connection == ConnectionState.CONNECTED || !want) {
                        disconnectedSinceMs = null
                        app.notifier.cancelDisconnected()
                    } else if (disconnectedSinceMs == null) {
                        disconnectedSinceMs = System.currentTimeMillis()
                    }
                }
        }
        ticker = scope.launch {
            while (true) {
                delay(10_000)
                val since = disconnectedSinceMs
                if (since != null && System.currentTimeMillis() - since >= DISCONNECTED_NOTIFY_MS) {
                    app.notifier.showDisconnected()
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AuraService"
        const val EXTRA_CONNECT = "connect"
        private const val DISCONNECTED_NOTIFY_MS = 60_000L

        /** Start the service. Call this while the app is visible (or from the boot receiver). */
        fun start(context: Context, connect: Boolean = true) {
            try {
                ContextCompat.startForegroundService(
                    context, Intent(context, AuraService::class.java).putExtra(EXTRA_CONNECT, connect)
                )
            } catch (e: Exception) {
                Log.w(TAG, "Could not start the service", e)
            }
        }
    }
}
