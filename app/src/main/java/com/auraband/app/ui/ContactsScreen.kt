package com.auraband.app.ui

import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.auraband.app.data.Contact
import com.auraband.app.data.PhoneNumbers
import com.auraband.app.data.SettingsRepository
import kotlinx.coroutines.launch

/** Emergency contacts: list, add, edit, delete (1 to 5 contacts). */
@Composable
fun ContactsScreen(settings: SettingsRepository, modifier: Modifier = Modifier) {
    val contacts by settings.contacts.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // State of the add/edit dialog. editingId == null means "adding a new contact".
    var dialogOpen by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var draftName by remember { mutableStateOf("") }
    var draftPhone by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Contact?>(null) }

    fun openDialog(contact: Contact?) {
        editingId = contact?.id
        draftName = contact?.name ?: ""
        draftPhone = contact?.phone ?: ""
        error = null
        dialogOpen = true
    }

    // Pick a number from the phone's contacts. Android hands us only the row the user tapped,
    // so the app does not need the "read contacts" permission.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        val columns = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                if (draftName.isBlank()) draftName = c.getString(0) ?: ""
                draftPhone = c.getString(1) ?: ""
            }
        }
    }

    val canAdd = contacts.size < SettingsRepository.MAX_CONTACTS

    ScreenColumn(
        title = "Emergency contacts",
        subtitle = "${contacts.size} of ${SettingsRepository.MAX_CONTACTS} - they get an SMS with your location when the band raises an alert.",
        modifier = modifier,
    ) {
        Button(onClick = { openDialog(null) }, enabled = canAdd, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(if (canAdd) "  Add contact" else "  Maximum contacts reached")
        }

        if (contacts.isEmpty()) {
            SectionCard {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.Contacts, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
                    Text("No contacts yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Without a contact, nobody can be told when you need help.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        contacts.forEach { contact ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Avatar(contact.name)
                    Column(Modifier.weight(1f)) {
                        Text(contact.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(contact.phone, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { openDialog(contact) }) { Icon(Icons.Filled.Edit, contentDescription = "Edit ${contact.name}") }
                    IconButton(onClick = { deleting = contact }) { Icon(Icons.Filled.Delete, contentDescription = "Delete ${contact.name}") }
                }
            }
        }
    }

    deleting?.let { contact ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${contact.name}?") },
            text = { Text("They will no longer receive alerts.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { settings.deleteContact(contact.id) }
                    deleting = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } },
        )
    }

    if (dialogOpen) {
        AlertDialog(
            onDismissRequest = { dialogOpen = false },
            title = { Text(if (editingId == null) "Add contact" else "Edit contact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            picker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Pick from phone contacts") }
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        label = { Text("Name") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = draftPhone,
                        onValueChange = { draftPhone = it },
                        label = { Text("Phone number") },
                        placeholder = { Text("e.g. 98765 43210") },
                        singleLine = true,
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val phone = PhoneNumbers.normalize(draftPhone)
                    when {
                        draftName.isBlank() -> error = "Please enter a name."
                        phone == null -> error = "That phone number does not look valid."
                        else -> scope.launch {
                            val saved = settings.saveContact(
                                Contact(editingId ?: SettingsRepository.newId(), draftName.trim(), phone)
                            )
                            if (saved) dialogOpen = false else error = "You can only save ${SettingsRepository.MAX_CONTACTS} contacts."
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { dialogOpen = false }) { Text("Cancel") } },
        )
    }
}
