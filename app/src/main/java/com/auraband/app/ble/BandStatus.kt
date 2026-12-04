package com.auraband.app.ble

/** What the band tells us through the STATUS characteristic. */
sealed interface BandStatus {
    /** Nothing received yet (not connected). */
    data object Unknown : BandStatus

    /** IDLE - monitoring, all fine. */
    data object Idle : BandStatus

    /** PENDING:<SRC> - detected something, wearer has a cancel window. */
    data class Pending(val source: String) : BandStatus

    /** ALERT:<SRC> - help needed. */
    data class Alert(val source: String) : BandStatus

    /** CANCELLED - wearer pressed cancel. */
    data object Cancelled : BandStatus

    /** Anything we do not recognise (kept so we can see it on screen). */
    data class Other(val raw: String) : BandStatus

    companion object {
        fun parse(raw: String): BandStatus {
            val text = raw.trim()
            return when {
                text == "IDLE" -> Idle
                text == "CANCELLED" -> Cancelled
                text.startsWith("PENDING:") -> Pending(text.removePrefix("PENDING:"))
                text.startsWith("ALERT:") -> Alert(text.removePrefix("ALERT:"))
                else -> Other(text)
            }
        }

        /** Human-readable text for a <SRC> value (FALL, SOS, SCREAM, FALL+SCREAM). */
        fun sourceText(source: String): String = when (source) {
            "FALL" -> "Fall detected"
            "SOS" -> "SOS button pressed"
            "SCREAM" -> "Scream detected"
            "FALL+SCREAM" -> "Fall and scream detected"
            else -> source
        }
    }
}
