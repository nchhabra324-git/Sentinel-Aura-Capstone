package com.auraband.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "aura_settings")

/**
 * Saves the wearer name and the emergency contacts on the phone (Jetpack DataStore).
 * The screens collect the Flows, so they update by themselves whenever something is saved.
 */
class SettingsRepository(context: Context) {

    private val store = context.applicationContext.dataStore

    val wearerName: Flow<String> = store.data.map { it[KEY_WEARER_NAME] ?: "" }

    val contacts: Flow<List<Contact>> = store.data.map { prefs ->
        parseContacts(prefs[KEY_CONTACTS])
    }

    suspend fun setWearerName(name: String) {
        store.edit { it[KEY_WEARER_NAME] = name.trim() }
    }

    /** Minutes between live-location SMS while an alert is active. */
    val liveUpdateIntervalMin: Flow<Int> = store.data.map { it[KEY_LIVE_INTERVAL] ?: DEFAULT_LIVE_INTERVAL_MIN }

    /** How long (minutes) live-location SMS keep coming after the alert. */
    val liveUpdateDurationMin: Flow<Int> = store.data.map { it[KEY_LIVE_DURATION] ?: DEFAULT_LIVE_DURATION_MIN }

    suspend fun setLiveUpdateIntervalMin(minutes: Int) {
        store.edit { it[KEY_LIVE_INTERVAL] = minutes }
    }

    suspend fun setLiveUpdateDurationMin(minutes: Int) {
        store.edit { it[KEY_LIVE_DURATION] = minutes }
    }

    /** The user ticked "I did the Autostart / lock steps for my phone brand". */
    val oemSetupDone: Flow<Boolean> = store.data.map { it[KEY_OEM_DONE] ?: false }

    suspend fun setOemSetupDone(done: Boolean) {
        store.edit { it[KEY_OEM_DONE] = done }
    }

    /** Bluetooth address of "my" band, so we never connect to somebody else's band. null = not chosen yet. */
    val bandAddress: Flow<String?> = store.data.map { it[KEY_BAND_ADDRESS] }

    suspend fun setBandAddress(address: String?) {
        store.edit { prefs ->
            if (address == null) prefs.remove(KEY_BAND_ADDRESS) else prefs[KEY_BAND_ADDRESS] = address
        }
    }

    /** Adds a new contact, or replaces the one with the same id. Returns false if the 5-contact limit is hit. */
    suspend fun saveContact(contact: Contact): Boolean {
        var saved = true
        store.edit { prefs ->
            val list = parseContacts(prefs[KEY_CONTACTS]).toMutableList()
            val index = list.indexOfFirst { it.id == contact.id }
            if (index >= 0) {
                list[index] = contact
            } else if (list.size >= MAX_CONTACTS) {
                saved = false
            } else {
                list.add(contact)
            }
            prefs[KEY_CONTACTS] = toJson(list)
        }
        return saved
    }

    suspend fun deleteContact(id: String) {
        store.edit { prefs ->
            val list = parseContacts(prefs[KEY_CONTACTS]).filterNot { it.id == id }
            prefs[KEY_CONTACTS] = toJson(list)
        }
    }

    private fun parseContacts(json: String?): List<Contact> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                Contact(o.getString("id"), o.getString("name"), o.getString("phone"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun toJson(list: List<Contact>): String {
        val array = JSONArray()
        list.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone))
        }
        return array.toString()
    }

    companion object {
        const val MAX_CONTACTS = 5
        const val DEFAULT_LIVE_INTERVAL_MIN = 2
        const val DEFAULT_LIVE_DURATION_MIN = 20
        private val KEY_LIVE_INTERVAL = intPreferencesKey("live_interval_min")
        private val KEY_LIVE_DURATION = intPreferencesKey("live_duration_min")
        private val KEY_BAND_ADDRESS = stringPreferencesKey("band_address")
        private val KEY_OEM_DONE = booleanPreferencesKey("oem_setup_done")
        private val KEY_WEARER_NAME = stringPreferencesKey("wearer_name")
        private val KEY_CONTACTS = stringPreferencesKey("contacts_json")

        fun newId(): String = UUID.randomUUID().toString()
    }
}
