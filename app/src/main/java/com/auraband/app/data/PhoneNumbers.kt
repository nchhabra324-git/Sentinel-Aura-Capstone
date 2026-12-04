package com.auraband.app.data

/** Cleans up phone numbers typed by the user into international (E.164-style) format. */
object PhoneNumbers {

    /** Added in front of 10-digit numbers that have no country code. Change this if you leave India. */
    const val DEFAULT_COUNTRY_CODE = "+91"

    /**
     * Returns the number as "+<country code><number>", or null if it does not look valid.
     *
     *   "98765 43210"      -> +919876543210   (10 digits: default country code added)
     *   "09876543210"      -> +919876543210   (leading 0 removed)
     *   "+91 98765-43210"  -> +919876543210
     *   "0091 9876543210"  -> +919876543210
     *   "919876543210"     -> +919876543210
     */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return null

        val result = when {
            trimmed.startsWith("+") -> "+$digits"
            digits.startsWith("00") -> "+" + digits.removePrefix("00")
            digits.length == 11 && digits.startsWith("0") -> DEFAULT_COUNTRY_CODE + digits.drop(1)
            digits.length == 10 -> DEFAULT_COUNTRY_CODE + digits
            digits.length in 11..15 -> "+$digits"
            else -> return null
        }
        // International numbers have at most 15 digits (plus the "+").
        val digitCount = result.length - 1
        return if (digitCount in 8..15) result else null
    }
}
