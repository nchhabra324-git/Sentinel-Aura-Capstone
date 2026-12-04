package com.auraband.app.alert

import android.content.Context
import android.location.Location
import android.os.PowerManager
import android.util.Log
import com.auraband.app.ble.BandStatus
import com.auraband.app.ble.BleConstants
import com.auraband.app.ble.BleManager
import com.auraband.app.data.Contact
import com.auraband.app.data.SettingsRepository
import com.auraband.app.data.db.AlertDao
import com.auraband.app.data.db.AlertEntity
import com.auraband.app.data.db.SmsLogEntity
import com.auraband.app.location.LocationHelper
import com.auraband.app.sms.SmsSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the Home screen shows about the current / latest alert episode. */
data class EpisodeUi(
    val startedAt: Long,
    val source: String,
    val status: String,
    val active: Boolean,
    val lines: List<String>,
    val mapUrl: String? = null,
)

/**
 * The brain of the app. It listens to the band's STATUS and decides what to do.
 *
 * An ALERT EPISODE starts at the first PENDING or ALERT and ends at CANCELLED or IDLE.
 * The band repeats "ALERT:..." every 5 s, so we must act ONCE per episode:
 *
 *   PENDING:<src>  -> loud notification with a Cancel button. NO SMS yet.
 *   ALERT:<src>    -> first time: emergency flow (location -> SMS to all contacts -> ACK to band,
 *                     then live location updates). Same source again: ignored.
 *                     Different source: one short update SMS.
 *   CANCELLED      -> if the SMS was already sent: send an "I'm OK" SMS. Close the episode.
 *   IDLE           -> close the episode quietly.
 *
 * Every episode and every SMS is saved in the Room database (the History screen).
 * Everything here runs on the main thread (one thing at a time), so there are no race conditions.
 */
class AlertCoordinator(
    context: Context,
    private val ble: BleManager,
    private val location: LocationHelper,
    private val sms: SmsSender,
    private val settings: SettingsRepository,
    private val notifier: AlertNotifier,
    private val dao: AlertDao,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dbMutex = Mutex() // database writes happen one after another, in order

    private val _state = MutableStateFlow<EpisodeUi?>(null)
    val state: StateFlow<EpisodeUi?> = _state

    private class Episode(val startedAt: Long, var source: String) {
        var dbId = 0L                   // row id in the alerts table (0 = not saved yet)
        var alertStarted = false        // the first full SMS round has been started
        var smsOk = false               // at least one SMS was sent successfully
        var cancelled = false           // the wearer cancelled (or the band went back to idle)
        var contacts: List<Contact> = emptyList()
        var loc: Location? = null       // best position we know
        var endedAt: Long? = null
        var status = ""
        var active = true
        val lines = mutableListOf<String>()
        var job: Job? = null            // the running emergency flow / update
        var followUpJob: Job? = null    // waits for a GPS fix when the first SMS had none
        var liveJob: Job? = null        // periodic live-location SMS
    }

    private var episode: Episode? = null

    fun start() {
        scope.launch { ble.status.collect { onStatus(it) } }
    }

    /** For the "Simulate alert" debug buttons: pretend the band sent this status. */
    fun simulate(status: BandStatus) = onStatus(status)

    /**
     * The user tapped Cancel in the app or in the notification. We tell the band, AND close the episode
     * right away ourselves - so it works even if the Bluetooth link is down at that moment.
     */
    fun cancelByUser() {
        ble.sendCommand(BleConstants.CMD_CANCEL)
        onStatus(BandStatus.Cancelled)
    }

    // =====================================================================
    //  Reacting to the band
    // =====================================================================

    private fun onStatus(status: BandStatus) {
        Log.d(TAG, "onStatus: $status (episode active: ${episode != null})")
        when (status) {
            BandStatus.Unknown, is BandStatus.Other -> Unit // e.g. disconnected: the episode simply continues
            BandStatus.Idle -> onIdle()
            BandStatus.Cancelled -> onCancelled()
            is BandStatus.Pending -> onPending(status.source)
            is BandStatus.Alert -> onAlert(status.source)
        }
    }

    private fun currentOrNewEpisode(source: String): Episode =
        episode ?: Episode(System.currentTimeMillis(), source).also { episode = it }

    private fun onPending(source: String) {
        val ep = currentOrNewEpisode(source)
        ep.source = source
        if (ep.alertStarted) return // too late to cancel; the alert is already out
        publish(ep, "Pending - waiting to see if the wearer cancels", active = true)
        notifier.showPending(BandStatus.sourceText(source))
    }

    private fun onAlert(source: String) {
        val ep = currentOrNewEpisode(source)
        if (!ep.alertStarted) {
            ep.alertStarted = true
            ep.source = source
            notifier.cancelPending()
            ep.job = scope.launch { withWakeLock { runEmergencyFlow(ep) } }
        } else if (source != ep.source) {
            // Same episode, new source (e.g. FALL then SOS): one short update, no second full round.
            ep.source = source
            val previous = ep.job
            ep.job = scope.launch {
                previous?.join()
                withWakeLock { sendSourceUpdate(ep) }
            }
        }
        // same source repeated by the band every 5 s -> ignore (de-duplication)
    }

    private fun onCancelled() {
        val ep = episode
        if (ep == null) {
            notifier.cancelAlertNotifications()
            return
        }
        episode = null // a brand new alert after this starts a new episode
        ep.cancelled = true
        ep.followUpJob?.cancel()
        ep.liveJob?.cancel()
        notifier.cancelPending()
        scope.launch {
            ep.job?.join() // if SMS sending is still in progress, let it finish first
            if (ep.smsOk) {
                withWakeLock {
                    val ok = sendToAll(ep, ep.contacts, Messages.imOk(wearerName()), "I'm OK")
                    finish(ep, if (ok > 0) "Cancelled - \"I'm OK\" message sent" else "Cancelled - could not send \"I'm OK\"")
                    notifier.showInfo("Alert cancelled", "\"I'm OK\" message sent to $ok contacts.")
                }
            } else {
                finish(ep, "Cancelled before any SMS was sent (false alarm)")
                notifier.cancelAlertNotifications()
            }
        }
    }

    private fun onIdle() {
        val ep = episode ?: return
        episode = null
        ep.cancelled = true // stops follow-ups
        ep.followUpJob?.cancel()
        ep.liveJob?.cancel()
        notifier.cancelAlertNotifications()
        finish(ep, if (ep.alertStarted) "Ended (band is idle again)" else "Ended without an alert")
    }

    // =====================================================================
    //  The emergency flow
    // =====================================================================

    private suspend fun runEmergencyFlow(ep: Episode) {
        val contacts = settings.contacts.first()
        ep.contacts = contacts
        if (contacts.isEmpty()) {
            log(ep, "No emergency contacts saved - nobody can be told!")
            publish(ep, "FAILED - no emergency contacts", active = true)
            notifier.showInfo("Alert NOT sent", "You have no emergency contacts saved. Add them in the Contacts tab.")
            return
        }

        publish(ep, "Getting location...", active = true)
        val loc = location.getBestLocation()
        ep.loc = loc
        log(ep, if (loc != null) "Location found (accuracy ${loc.accuracy.toInt()} m)" else "No location fix")

        if (ep.cancelled) { // the wearer cancelled while we were looking for GPS
            log(ep, "Cancelled before sending - no SMS sent")
            return
        }

        val text = Messages.alert(wearerName(), ep.source, loc, System.currentTimeMillis())
        publish(ep, "Sending SMS to ${contacts.size} contact(s)...", active = true)
        val okCount = sendToAll(ep, contacts, text, "Alert")
        ep.smsOk = okCount > 0

        if (okCount > 0) {
            ble.sendCommand(BleConstants.CMD_ACK) // band double-buzzes: "help is on the way"
            publish(ep, "Alert sent to $okCount of ${contacts.size} contacts", active = true)
            notifier.showActive("Alert sent to $okCount contacts")
            // The Maps link is a second, separate SMS (see Messages.mapLinkSms for why).
            if (loc != null) sendToAll(ep, contacts, Messages.mapLinkSms(loc), "Map link")
            if (!ep.cancelled) ep.liveJob = scope.launch { liveUpdates(ep) }
        } else {
            publish(ep, "FAILED - no SMS could be sent", active = true)
            notifier.showInfo("Alert NOT sent", "No SMS could be sent. Check SMS permission, SIM and signal.")
        }

        if (loc == null && !ep.cancelled) {
            ep.followUpJob = scope.launch { followUpWhenFixArrives(ep) }
        }
    }

    /** The first SMS had no link. Keep trying for a GPS fix and send a follow-up SMS when we get one. */
    private suspend fun followUpWhenFixArrives(ep: Episode) {
        repeat(MAX_FIX_ATTEMPTS) {
            delay(FIX_RETRY_DELAY_MS)
            if (ep.cancelled) return
            val loc = withWakeLock { location.getBestLocation() }
            if (loc != null) {
                if (ep.cancelled) return
                ep.loc = loc
                withWakeLock {
                    sendToAll(ep, ep.contacts, Messages.locationUpdate(wearerName(), loc), "Location follow-up")
                    sendToAll(ep, ep.contacts, Messages.mapLinkSms(loc), "Map link")
                }
                save(ep)
                return
            }
        }
        log(ep, "Gave up waiting for a location fix")
    }

    /**
     * Live location updates: every [interval] minutes, for up to [duration] minutes, send the new
     * position - but only if the wearer moved more than 25 m, or if 3 intervals passed without a
     * message (so contacts still know the wearer is stationary). Stops on CANCELLED/IDLE.
     */
    private suspend fun liveUpdates(ep: Episode) {
        val intervalMs = settings.liveUpdateIntervalMin.first().coerceAtLeast(1) * 60_000L
        val durationMs = settings.liveUpdateDurationMin.first() * 60_000L
        if (durationMs <= 0) return
        val endAt = System.currentTimeMillis() + durationMs
        var lastSent: Location? = ep.loc
        var intervalsSinceSend = 0
        log(ep, "Live updates on: every ${intervalMs / 60_000} min for ${durationMs / 60_000} min")

        while (!ep.cancelled && System.currentTimeMillis() + intervalMs <= endAt) {
            delay(intervalMs)
            if (ep.cancelled) return
            intervalsSinceSend++
            val loc = withWakeLock { location.getBestLocation() } ?: continue
            val moved = lastSent == null || loc.distanceTo(lastSent) > MOVED_METRES
            if (moved || intervalsSinceSend >= 3) {
                withWakeLock { sendToAll(ep, ep.contacts, Messages.mapLinkSms(loc), "Live update") }
                lastSent = loc
                ep.loc = loc
                intervalsSinceSend = 0
                save(ep)
            }
        }
        if (!ep.cancelled) log(ep, "Live updates finished")
    }

    private suspend fun sendSourceUpdate(ep: Episode) {
        if (ep.cancelled || ep.contacts.isEmpty()) return
        sendToAll(ep, ep.contacts, Messages.sourceUpdate(wearerName(), ep.source), "Update")
        save(ep)
    }

    /** Sends [text] to every contact, one after another, logging each result. Returns how many succeeded. */
    private suspend fun sendToAll(ep: Episode, contacts: List<Contact>, text: String, kind: String): Int {
        var ok = 0
        for (c in contacts) {
            val r = sms.send(c.phone, text)
            if (r.success) {
                ok++
                log(ep, "$kind SMS to ${c.name}: sent")
            } else {
                log(ep, "$kind SMS to ${c.name}: FAILED (${r.error})")
            }
            logSms(ep, kind, c, r.success, r.error)
        }
        return ok
    }

    // =====================================================================
    //  Helpers: wake lock, state, history database
    // =====================================================================

    /** Keep the CPU awake while we work, so a locked/sleeping phone still finishes the SMS. */
    private suspend fun <T> withWakeLock(block: suspend () -> T): T {
        val pm = appContext.getSystemService(PowerManager::class.java)
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AuraBand:alert")
        lock.acquire(WAKE_LOCK_MS)
        try {
            return block()
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private suspend fun wearerName(): String = settings.wearerName.first()

    private fun log(ep: Episode, line: String) {
        Log.d(TAG, line)
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        ep.lines += "$time  $line"
        publish(ep, ep.status, ep.active)
    }

    private fun publish(ep: Episode, status: String, active: Boolean) {
        Log.d(TAG, "status: $status")
        ep.status = status
        ep.active = active
        _state.value = EpisodeUi(ep.startedAt, ep.source, status, active, ep.lines.toList(), ep.loc?.let { Messages.mapsLink(it) })
        scope.launch { save(ep) }
    }

    /** Episode is over: remember when, and show it as "last alert". */
    private fun finish(ep: Episode, status: String) {
        ep.endedAt = System.currentTimeMillis()
        publish(ep, status, active = false)
    }

    private suspend fun save(ep: Episode) = dbMutex.withLock { saveLocked(ep) }

    private suspend fun saveLocked(ep: Episode) {
        val entity = AlertEntity(
            id = ep.dbId,
            startedAt = ep.startedAt,
            source = ep.source,
            outcome = ep.status,
            latitude = ep.loc?.latitude,
            longitude = ep.loc?.longitude,
            accuracyM = ep.loc?.accuracy,
            endedAt = ep.endedAt,
        )
        try {
            if (ep.dbId == 0L) ep.dbId = dao.insertAlert(entity) else dao.updateAlert(entity)
        } catch (e: Exception) {
            Log.w(TAG, "Could not save alert history", e)
        }
    }

    private suspend fun logSms(ep: Episode, kind: String, contact: Contact, success: Boolean, error: String?) =
        dbMutex.withLock {
            if (ep.dbId == 0L) saveLocked(ep)
            if (ep.dbId == 0L) return@withLock
            try {
                dao.insertSms(
                    SmsLogEntity(
                        alertId = ep.dbId, time = System.currentTimeMillis(), kind = kind,
                        contactName = contact.name, phone = contact.phone, success = success, error = error,
                    )
                )
            } catch (e: Exception) {
                Log.w(TAG, "Could not save SMS log", e)
            }
        }

    companion object {
        private const val TAG = "AuraAlert"
        private const val FIX_RETRY_DELAY_MS = 15_000L
        private const val MAX_FIX_ATTEMPTS = 20 // 20 x 15 s = about 5 minutes
        private const val MOVED_METRES = 25f
        private const val WAKE_LOCK_MS = 3 * 60_000L
    }
}
