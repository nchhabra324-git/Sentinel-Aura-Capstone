package com.auraband.app.alert

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.auraband.app.AuraApp

/** Receives taps on the "CANCEL - I am OK" button in the notification. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_CANCEL) {
            val app = context.applicationContext as AuraApp
            app.coordinator.cancelByUser()
        }
    }

    companion object {
        const val ACTION_CANCEL = "com.auraband.app.ACTION_CANCEL"
    }
}
