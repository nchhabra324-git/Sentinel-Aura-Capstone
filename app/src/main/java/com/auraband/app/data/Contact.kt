package com.auraband.app.data

/** One emergency contact. [phone] is always stored in international format, e.g. +919876543210. */
data class Contact(
    val id: String,
    val name: String,
    val phone: String,
)
