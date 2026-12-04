package com.auraband.app.sms

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/** Outcome of sending one SMS to one phone number. */
data class SmsResult(val success: Boolean, val error: String? = null, val retryable: Boolean = false)

/**
 * Sends text messages directly (no user tap) and reports whether Android's radio accepted them.
 *
 * Long messages are split into parts (divideMessage). We ask Android to tell us the result of
 * EVERY part through a "sent" PendingIntent, and we only report success if all parts went out.
 */
class SmsSender(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    suspend fun send(phone: String, text: String, allowRetry: Boolean = true): SmsResult {
        if (!hasPermission()) return SmsResult(false, "SMS permission not granted")
        if (!allowRetry) return sendVia(defaultSmsManager(), phone, text) // used by the diagnostics button
        Log.d("AuraSms", "send to $phone, ${text.length} chars: ${text.replace("\n", " | ")}")

        // A radio hiccup (e.g. error 101) is often gone a few seconds later, so try again a couple of times.
        var first = sendVia(defaultSmsManager(), phone, text)
        var attempt = 0
        while (!first.success && first.retryable && attempt < MAX_RADIO_RETRIES) {
            attempt++
            delay(RETRY_DELAY_MS)
            first = sendVia(defaultSmsManager(), phone, text)
        }
        if (first.success) return first

        // Dual-SIM phones: if the first attempt failed, retry on the default SMS SIM.
        return try {
            val subId = SmsManager.getDefaultSmsSubscriptionId()
            if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                first
            } else {
                @Suppress("DEPRECATION")
                val retry = sendVia(SmsManager.getSmsManagerForSubscriptionId(subId), phone, text)
                if (retry.success) retry else retry.copy(error = "${first.error}; retry: ${retry.error}")
            }
        } catch (e: Exception) {
            first
        }
    }

    private fun defaultSmsManager(): SmsManager =
        appContext.getSystemService(SmsManager::class.java)
            ?: @Suppress("DEPRECATION") SmsManager.getDefault()

    private suspend fun sendVia(sms: SmsManager, phone: String, text: String): SmsResult =
        suspendCancellableCoroutine { cont ->
            val parts = sms.divideMessage(text)
            val action = "com.auraband.app.SMS_SENT." + UUID.randomUUID()
            val remaining = AtomicInteger(parts.size)
            val firstError = AtomicReference<String?>(null)
            val firstCode = AtomicInteger(Activity.RESULT_OK)
            val finished = AtomicBoolean(false)
            lateinit var receiver: BroadcastReceiver
            lateinit var timeout: Runnable

            fun finish(result: SmsResult) {
                if (!finished.compareAndSet(false, true)) return
                mainHandler.removeCallbacks(timeout)
                try {
                    appContext.unregisterReceiver(receiver)
                } catch (_: Exception) {
                }
                if (cont.isActive) cont.resume(result)
            }

            receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    Log.d("AuraSms", "part result code $resultCode (remaining ${remaining.get() - 1})")
                    if (resultCode != Activity.RESULT_OK && firstError.compareAndSet(null, describe(resultCode))) {
                        firstCode.set(resultCode)
                    }
                    if (remaining.decrementAndGet() == 0) {
                        val error = firstError.get()
                        finish(
                            if (error == null) SmsResult(true)
                            else SmsResult(false, error, retryable = firstCode.get() in RETRYABLE_CODES)
                        )
                    }
                }
            }
            ContextCompat.registerReceiver(
                appContext, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED
            )
            cont.invokeOnCancellation { finish(SmsResult(false, "Cancelled")) }

            // Give up waiting after 60 s so the UI never hangs.
            timeout = Runnable { finish(SmsResult(false, "Timed out waiting for the network")) }
            mainHandler.postDelayed(timeout, 60_000)

            val sentIntents = ArrayList<PendingIntent>()
            for (i in parts.indices) {
                sentIntents.add(
                    PendingIntent.getBroadcast(
                        appContext, i, Intent(action).setPackage(appContext.packageName),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
                    )
                )
            }
            try {
                sms.sendMultipartTextMessage(phone, null, parts, sentIntents, null)
            } catch (e: Exception) {
                finish(SmsResult(false, e.message ?: e.javaClass.simpleName))
            }
        }

    private fun describe(code: Int): String = when (code) {
        SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "Generic failure (check SIM, balance or MIUI SMS permission)"
        SmsManager.RESULT_ERROR_RADIO_OFF -> "Radio off (airplane mode?)"
        SmsManager.RESULT_ERROR_NULL_PDU -> "Invalid message"
        SmsManager.RESULT_ERROR_NO_SERVICE -> "No mobile service"
        // Codes 100+ come from the phone's radio layer ("RIL").
        100 -> "Radio not available (code 100)"
        101 -> "Radio/network send failure, will retry (code 101)"
        102 -> "Network rejected the SMS (code 102)"
        103 -> "Radio in invalid state (code 103)"
        106 -> "Rate limited by the phone (code 106)"
        116 -> "Network not ready (code 116)"
        else -> "Error code $code"
    }

    companion object {
        private const val MAX_RADIO_RETRIES = 2
        private const val RETRY_DELAY_MS = 3_000L

        /** Failures that are usually temporary: worth sending the same SMS again. */
        private val RETRYABLE_CODES = setOf(
            SmsManager.RESULT_ERROR_GENERIC_FAILURE,
            SmsManager.RESULT_ERROR_NO_SERVICE,
            100, 101, 116,
        )
    }
}
