package com.auraband.app

import android.app.Application
import com.auraband.app.alert.AlertCoordinator
import com.auraband.app.alert.AlertNotifier
import com.auraband.app.ble.BleManager
import com.auraband.app.data.SettingsRepository
import com.auraband.app.data.db.AuraDatabase
import com.auraband.app.location.LocationHelper
import com.auraband.app.sms.SmsSender

/**
 * Holds the long-lived helpers so they live as long as the app process (not just one screen).
 * The foreground service keeps this process alive in the background.
 */
class AuraApp : Application() {
    val settings: SettingsRepository by lazy { SettingsRepository(this) }
    val bleManager: BleManager by lazy { BleManager(this, settings) }
    val smsSender: SmsSender by lazy { SmsSender(this) }
    val locationHelper: LocationHelper by lazy { LocationHelper(this) }
    val notifier: AlertNotifier by lazy { AlertNotifier(this) }
    val database: AuraDatabase by lazy { AuraDatabase.create(this) }
    val coordinator: AlertCoordinator by lazy {
        AlertCoordinator(this, bleManager, locationHelper, smsSender, settings, notifier, database.alertDao())
    }

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        coordinator.start() // starts listening to the band's STATUS
    }
}
