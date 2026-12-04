package com.auraband.app.alert

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.auraband.app.MainActivity
import com.auraband.app.R

/** Creates and shows every notification the app uses. */
class AlertNotifier(context: Context) {

    private val ctx = context.applicationContext
    private val manager = NotificationManagerCompat.from(ctx)

    fun createChannels() {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val alarmAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PENDING, "Alert about to be sent", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Sounds when the band detects a fall or scream, so you can cancel it."
                setSound(alarmSound, alarmAttrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 300, 500, 300, 500)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ACTIVE, "Alert status", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Shows that an emergency alert was sent."
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVICE, "Aura Band is running", NotificationManager.IMPORTANCE_LOW).apply {
                description = "The quiet notification that keeps Aura Band connected in the background."
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_INFO, "Band connection", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tells you when the band has been disconnected for a while."
            }
        )
    }

    // ---------- the always-on foreground-service notification ----------

    fun buildServiceNotification(text: String, alert: Boolean = false): Notification =
        NotificationCompat.Builder(ctx, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_aura)
            .setContentTitle(if (alert) "Aura Band: ALERT" else "Aura Band is protecting you")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent())
            .build()

    fun updateService(text: String, alert: Boolean) = notify(ID_SERVICE, buildServiceNotification(text, alert))

    // ---------- alerts ----------

    /** PENDING: the wearer has a short window to cancel. NOTHING has been sent yet. */
    fun showPending(sourceText: String) {
        notify(
            ID_PENDING,
            NotificationCompat.Builder(ctx, CHANNEL_PENDING)
                .setSmallIcon(R.drawable.ic_stat_aura)
                .setContentTitle("Aura Band: $sourceText")
                .setContentText("Alert will be sent in a few seconds. Tap Cancel if you are OK.")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setOngoing(true)
                .setContentIntent(openAppIntent())
                .addAction(0, "CANCEL - I am OK", cancelIntent())
                .build()
        )
    }

    /** Ongoing notification while the alert is active, e.g. "Alert sent to 2 contacts". */
    fun showActive(text: String) {
        manager.cancel(ID_PENDING)
        notify(
            ID_ACTIVE,
            NotificationCompat.Builder(ctx, CHANNEL_ACTIVE)
                .setSmallIcon(R.drawable.ic_stat_aura)
                .setContentTitle("Aura Band alert")
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOngoing(true)
                .setContentIntent(openAppIntent())
                .addAction(0, "CANCEL - I am OK", cancelIntent())
                .build()
        )
    }

    /** A normal (swipe-away) notification, used for problems and for "alert cancelled". */
    fun showInfo(title: String, text: String) {
        manager.cancel(ID_PENDING)
        manager.cancel(ID_ACTIVE)
        notify(
            ID_INFO,
            NotificationCompat.Builder(ctx, CHANNEL_ACTIVE)
                .setSmallIcon(R.drawable.ic_stat_aura)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build()
        )
    }

    // ---------- band disconnected ----------

    fun showDisconnected() {
        notify(
            ID_DISCONNECTED,
            NotificationCompat.Builder(ctx, CHANNEL_INFO)
                .setSmallIcon(R.drawable.ic_stat_aura)
                .setContentTitle("Band disconnected")
                .setContentText("Your Aura Band is not connected. Keep it close to the phone; the app keeps trying.")
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText("Your Aura Band is not connected, so alerts cannot reach your contacts. Keep it close to the phone; the app keeps trying to reconnect.")
                )
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build()
        )
    }

    fun cancelDisconnected() = manager.cancel(ID_DISCONNECTED)

    fun cancelPending() = manager.cancel(ID_PENDING)

    fun cancelAlertNotifications() {
        manager.cancel(ID_PENDING)
        manager.cancel(ID_ACTIVE)
    }

    private fun notify(id: Int, notification: Notification) {
        try {
            if (manager.areNotificationsEnabled()) manager.notify(id, notification)
        } catch (_: SecurityException) {
            // Notification permission not granted yet - the Home screen asks for it.
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun cancelIntent(): PendingIntent = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, NotificationActionReceiver::class.java).setAction(NotificationActionReceiver.ACTION_CANCEL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    companion object {
        const val CHANNEL_PENDING = "alert_pending"
        const val CHANNEL_ACTIVE = "alert_active"
        const val CHANNEL_SERVICE = "service"
        const val CHANNEL_INFO = "band_connection"
        const val ID_SERVICE = 10
        private const val ID_PENDING = 1
        private const val ID_ACTIVE = 2
        private const val ID_INFO = 3
        private const val ID_DISCONNECTED = 4
    }
}
