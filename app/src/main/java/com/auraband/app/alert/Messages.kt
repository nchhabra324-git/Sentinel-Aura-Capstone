package com.auraband.app.alert

import android.location.Location
import com.auraband.app.ble.BandStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Builds the SMS texts. Only plain GSM-7 characters are used (NO emoji): one emoji would force
 * the whole SMS into a bigger encoding and split it into several parts.
 */
object Messages {

    private fun who(name: String) = name.ifBlank { "The wearer" }

    private fun time(millis: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(millis))

    /** Locale.US so the decimal separator is always "." (never "," on some phones). */
    fun coords(loc: Location): String = String.format(Locale.US, "%.6f,%.6f", loc.latitude, loc.longitude)

    fun mapsLink(loc: Location): String = "https://maps.google.com/?q=" + coords(loc)

    /**
     * The Maps link goes in its OWN short SMS. On the tested network (Vi India), one SMS that
     * contained both the alert wording and a link was rejected (radio error 101), but the same
     * words without a link, and a link on its own, were both delivered.
     */
    fun mapLinkSms(loc: Location): String = "Aura Band map: ${mapsLink(loc)}"

    /**
     * Kept under 160 characters so it is ONE SMS (longer texts are split into linked parts, and
     * some phones/carriers fail on those). The "Live updates will follow" line returns in Stage 5.
     */
    fun alert(name: String, source: String, loc: Location?, now: Long): String {
        val head = "AURA BAND ALERT: ${BandStatus.sourceText(source)} - ${who(name)} may need help."
        if (loc == null) {
            return "$head\nLocation: not available yet. Another SMS will follow when it is found.\nTime ${time(now)}."
        }
        val ageMin = ((now - loc.time) / 60_000).toInt()
        val stale = if (ageMin >= 2) " Last known position, $ageMin min old." else ""
        return "$head\nLocation: ${coords(loc)}\n" +
            "Accuracy ~${loc.accuracy.roundToInt()} m, ${time(now)}.$stale"
    }

    /** Sent when the first SMS had no position and a fix arrived later. */
    fun locationUpdate(name: String, loc: Location): String =
        "Aura Band update: ${who(name)} now at ${coords(loc)}"

    /** Sent when the source changes during one episode (e.g. FALL, then SOS). */
    fun sourceUpdate(name: String, source: String): String =
        "AURA BAND UPDATE: ${who(name)} - ${BandStatus.sourceText(source)}."

    fun imOk(name: String): String =
        "AURA BAND: ${who(name)} cancelled the alert and is OK. Sorry for the scare."

    fun test(name: String, loc: Location?, now: Long): String {
        val head = "AURA BAND TEST: This is only a test from ${who(name)}. No emergency, please ignore."
        return if (loc != null) "$head\nLocation: ${coords(loc)}\nAccuracy ~${loc.accuracy.roundToInt()} m, ${time(now)}."
        else "$head\nLocation not available."
    }
}
